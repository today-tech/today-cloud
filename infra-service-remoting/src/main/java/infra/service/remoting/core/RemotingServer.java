/*
 * Copyright 2021 - 2026 the TODAY authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package infra.service.remoting.core;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

import infra.service.remoting.Channel;
import infra.service.remoting.ChannelAcceptor;
import infra.service.remoting.Closeable;
import infra.service.remoting.Connection;
import infra.service.remoting.ConnectionSetupPayload;
import infra.service.remoting.Payload;
import infra.service.remoting.ProtocolErrorException;
import infra.service.remoting.error.InvalidSetupException;
import infra.service.remoting.error.RejectedSetupException;
import infra.service.remoting.frame.FrameHeaderCodec;
import infra.service.remoting.frame.SetupFrameCodec;
import infra.service.remoting.frame.decoder.PayloadDecoder;
import infra.service.remoting.lease.TrackingLeaseSender;
import infra.service.remoting.plugins.ConnectionDecorator;
import infra.service.remoting.plugins.InitializingInterceptorRegistry;
import infra.service.remoting.plugins.InterceptorRegistry;
import infra.service.remoting.plugins.RateLimitDecorator;
import infra.service.remoting.resume.SessionManager;
import infra.service.remoting.transport.ConnectionAcceptor;
import infra.service.remoting.transport.ServerTransport;
import infra.service.remoting.transport.Transport;
import io.netty.buffer.ByteBuf;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

import static infra.service.remoting.core.FragmentationUtils.assertMtu;
import static infra.service.remoting.core.PayloadValidationUtils.assertValidateSetup;
import static infra.service.remoting.core.ReassemblyUtils.assertInboundPayloadSize;
import static infra.service.remoting.frame.FrameLengthCodec.FRAME_LENGTH_MASK;

/**
 * The main class for starting a server.
 *
 * <p>For example:
 *
 * <pre>{@code
 * CloseableChannel closeable =
 *         RemotingServer.create(ChannelAcceptor.with(new Channel() {...}))
 *                 .bind(TcpServerTransport.create("localhost", 7000))
 *                 .block();
 * }</pre>
 */
public final class RemotingServer {

  private static final String SERVER_TAG = "server";

  private ChannelAcceptor acceptor = ChannelAcceptor.with(new Channel() { });

  private final InitializingInterceptorRegistry interceptors = new InitializingInterceptorRegistry();

  private @Nullable Resume resume;

  private @Nullable Consumer<LeaseSpec> leaseConfigurer = null;

  private int mtu = 0;

  private int maxInboundPayloadSize = Integer.MAX_VALUE;

  private PayloadDecoder payloadDecoder = PayloadDecoder.DEFAULT;

  private Duration timeout = Duration.ofMinutes(1);

  private RemotingServer() {
  }

  /**
   * Set the acceptor to handle incoming connections and handle requests.
   *
   * <p>An example with access to the {@code SETUP} frame and sending Channel for performing
   * requests back to the client if needed:
   *
   * <pre>{@code
   * RemotingServer.create((setup, sending) -> Mono.just(new Channel() {...}))
   *         .bind(TcpServerTransport.create("localhost", 7000))
   *         .subscribe();
   * }</pre>
   *
   * <p>A shortcut to provide the handling Channel only:
   *
   * <pre>{@code
   * RemotingServer.create(ChannelAcceptor.with(new Channel() {...}))
   *         .bind(TcpServerTransport.create("localhost", 7000))
   *         .subscribe();
   * }</pre>
   *
   * <p>A shortcut to handle request-response interactions only:
   *
   * <pre>{@code
   * RemotingServer.create(ChannelAcceptor.forRequestResponse(payload -> ...))
   *         .bind(TcpServerTransport.create("localhost", 7000))
   *         .subscribe();
   * }</pre>
   *
   * <p>By default, {@code new Channel(){}} is used for handling which rejects requests from the
   * client with {@link UnsupportedOperationException}.
   *
   * @param acceptor the acceptor to handle incoming connections and requests with
   * @return the same instance for method chaining
   */
  public RemotingServer acceptor(ChannelAcceptor acceptor) {
    Objects.requireNonNull(acceptor);
    this.acceptor = acceptor;
    return this;
  }

  /**
   * Configure interception at one of the following levels:
   *
   * <ul>
   *   <li>Transport level
   *   <li>At the level of accepting new connections
   *   <li>Performing requests
   *   <li>Responding to requests
   * </ul>
   *
   * @param configurer a configurer to customize interception with.
   * @return the same instance for method chaining
   * @see RateLimitDecorator
   */
  public RemotingServer interceptors(Consumer<InterceptorRegistry> configurer) {
    configurer.accept(this.interceptors);
    return this;
  }

  /**
   * Enables the Resume capability of the protocol where if the client gets disconnected,
   * the connection is re-acquired and any interrupted streams are transparently resumed. For this
   * to work clients must also support and request to enable this when connecting.
   *
   * <p>Use the {@link Resume} argument to customize the Resume session duration, storage, retry
   * logic, and others.
   *
   * <p>By default, this is not enabled.
   *
   * @param resume configuration for the Resume capability
   * @return the same instance for method chaining
   * @see <a
   * href="https://github.com/today-tech/infra-services/blob/master/infra-service-remoting/Protocol.md#resuming-operation">Resuming
   * Operation</a>
   */
  public RemotingServer resume(@Nullable Resume resume) {
    this.resume = resume;
    return this;
  }

  /**
   * Enables the Lease feature of the protocol where the number of requests that can be
   * performed from either side are rationed via {@code LEASE} frames from the responder side. For
   * this to work clients must also support and request to enable this when connecting.
   *
   * <p>Example usage:
   *
   * <pre>{@code
   * RemotingServer.create(ChannelAcceptor.with(new Channel() {...}))
   *         .lease(spec ->
   *            spec.sender(() -> Flux.interval(ofSeconds(1))
   *                                  .map(__ -> Lease.create(ofSeconds(1), 1)))
   *         )
   *         .bind(TcpServerTransport.create("localhost", 7000))
   *         .subscribe();
   * }</pre>
   *
   * <p>By default this is not enabled.
   *
   * @param leaseConfigurer consumer which accepts {@link LeaseSpec} and use it for configuring
   * @return the same instance for method chaining
   * @see <a href="https://github.com/today-tech/infra-services/blob/master/infra-service-remoting/Protocol.md#lease-semantics">Lease
   * Semantics</a>
   */
  public RemotingServer lease(@Nullable Consumer<LeaseSpec> leaseConfigurer) {
    this.leaseConfigurer = leaseConfigurer;
    return this;
  }

  /**
   * When this is set, frames reassembler control maximum payload size which can be reassembled.
   *
   * <p>By default this is not set in which case maximum reassembled payloads size is not
   * controlled.
   *
   * @param maxInboundPayloadSize the threshold size for reassembly, must no be less than 64 bytes.
   * Please note, {@code maxInboundPayloadSize} must always be greater or equal to {@link
   * Transport#getMaxFrameLength()}, otherwise inbound frame can exceed the
   * {@code maxInboundPayloadSize}
   * @return the same instance for method chaining
   * @see <a
   * href="https://github.com/today-tech/infra-services/blob/master/infra-service-remoting/Protocol.md#fragmentation-and-reassembly">Fragmentation
   * and Reassembly</a>
   */
  public RemotingServer maxInboundPayloadSize(int maxInboundPayloadSize) {
    this.maxInboundPayloadSize = assertInboundPayloadSize(maxInboundPayloadSize);
    return this;
  }

  /**
   * Specify the max time to wait for the first frame (e.g. {@code SETUP}) on an accepted
   * connection.
   *
   * <p>By default, this is set to 1 minute.
   *
   * @param timeout duration
   * @return the same instance for method chaining
   */
  public RemotingServer maxTimeToFirstFrame(Duration timeout) {
    if (timeout.isNegative() || timeout.isZero()) {
      throw new IllegalArgumentException("Setup Handling Timeout should be greater than zero");
    }
    this.timeout = timeout;
    return this;
  }

  /**
   * When this is set, frames larger than the given maximum transmission unit (mtu) size value are
   * fragmented.
   *
   * <p>By default, this is not set in which case payloads are sent whole up to the maximum frame
   * size of 16,777,215 bytes.
   *
   * @param mtu the threshold size for fragmentation, must be no less than 64
   * @return the same instance for method chaining
   * @see <a
   * href="https://github.com/today-tech/infra-services/blob/master/infra-service-remoting/Protocol.md#fragmentation-and-reassembly">Fragmentation
   * and Reassembly</a>
   */
  public RemotingServer fragment(int mtu) {
    this.mtu = assertMtu(mtu);
    return this;
  }

  /**
   * Configure the {@code PayloadDecoder} used to create {@link Payload}'s from incoming raw frame
   * buffers. The following decoders are available:
   *
   * <ul>
   *   <li>{@link PayloadDecoder#DEFAULT} -- the data and metadata are independent copies of the
   *       underlying frame {@link ByteBuf}
   *   <li>{@link PayloadDecoder#ZERO_COPY} -- the data and metadata are retained slices of the
   *       underlying {@link ByteBuf}. That's more efficient but requires careful tracking and
   *       {@link Payload#release() release} of the payload when no longer needed.
   * </ul>
   *
   * <p>By default this is set to {@link PayloadDecoder#DEFAULT} in which case data and metadata are
   * copied and do not need to be tracked and released.
   *
   * @param decoder the decoder to use
   * @return the same instance for method chaining
   */
  public RemotingServer payloadDecoder(PayloadDecoder decoder) {
    Objects.requireNonNull(decoder);
    this.payloadDecoder = decoder;
    return this;
  }

  /**
   * Start the server on the given transport.
   *
   * @param transport the transport of choice to connect with
   * @param <T> the type of {@code Closeable} for the given transport
   * @return a {@code Mono} with a {@code Closeable} that can be used to obtain information about
   * the server, stop it, or be notified of when it is stopped.
   */
  public <T extends Closeable> Mono<T> bind(ServerTransport<T> transport) {
    return Mono.defer(new Supplier<Mono<T>>() {
      private final ServerSetup serverSetup = createSetup(timeout);

      @Override
      public Mono<T> get() {
        int maxFrameLength = transport.getMaxFrameLength();
        assertValidateSetup(maxFrameLength, maxInboundPayloadSize, mtu);
        return transport
                .start(connection -> acceptor(serverSetup, connection, maxFrameLength))
                .publishOn(Schedulers.boundedElastic())
                .doOnNext(c -> c.onClose().doFinally(v -> serverSetup.dispose()).subscribe());
      }
    });
  }

  /**
   * Start the server on the given transport. Effectively is a shortcut for {@code
   * .bind(ServerTransport).block()}
   */
  public <T extends Closeable> T bindNow(ServerTransport<T> transport) {
    return bind(transport).block();
  }

  /**
   * An alternative to {@link #bind(ServerTransport)} that is useful for installing Channel on a
   * server that is started independently.
   */
  public ConnectionAcceptor asConnectionAcceptor() {
    return asConnectionAcceptor(FRAME_LENGTH_MASK);
  }

  /**
   * An alternative to {@link #bind(ServerTransport)} that is useful for installing Channel on a
   * server that is started independently.
   */
  public ConnectionAcceptor asConnectionAcceptor(int maxFrameLength) {
    assertValidateSetup(maxFrameLength, maxInboundPayloadSize, mtu);
    return new ConnectionAcceptor() {
      private final ServerSetup serverSetup = createSetup(timeout);

      @Override
      public Mono<Void> accept(Connection connection) {
        return acceptor(serverSetup, connection, maxFrameLength);
      }
    };
  }

  private Mono<Void> acceptor(ServerSetup serverSetup, Connection sourceConnection, int maxFrameLength) {
    final Connection interceptedConnection = interceptors.initConnection(ConnectionDecorator.Type.SOURCE, sourceConnection);
    return serverSetup
            .init(LoggingConnection.wrapIfEnabled(interceptedConnection))
            .flatMap(tuple2 -> {
              final ByteBuf startFrame = tuple2.getT1();
              final Connection clientServerConnection = tuple2.getT2();

              return accept(serverSetup, startFrame, clientServerConnection, maxFrameLength);
            });
  }

  private Mono<Void> acceptResume(ServerSetup serverSetup, ByteBuf resumeFrame, Connection clientServerConnection) {
    return serverSetup.acceptChannelResume(resumeFrame, clientServerConnection);
  }

  private Mono<Void> accept(ServerSetup serverSetup, ByteBuf startFrame, Connection clientServerConnection, int maxFrameLength) {
    return switch (FrameHeaderCodec.frameType(startFrame)) {
      case SETUP -> acceptSetup(serverSetup, startFrame, clientServerConnection, maxFrameLength);
      case RESUME -> acceptResume(serverSetup, startFrame, clientServerConnection);
      default -> {
        serverSetup.sendError(clientServerConnection, new InvalidSetupException("SETUP or RESUME frame must be received before any others"));
        yield clientServerConnection.onClose();
      }
    };
  }

  private Mono<Void> acceptSetup(ServerSetup serverSetup, ByteBuf setupFrame, Connection clientServerConnection, int maxFrameLength) {
    if (!SetupFrameCodec.isSupportedVersion(setupFrame)) {
      serverSetup.sendError(clientServerConnection, new InvalidSetupException(
              "Unsupported version: " + SetupFrameCodec.humanReadableVersion(setupFrame)));
      return clientServerConnection.onClose();
    }

    boolean leaseEnabled = leaseConfigurer != null;
    if (SetupFrameCodec.honorLease(setupFrame) && !leaseEnabled) {
      serverSetup.sendError(clientServerConnection, new InvalidSetupException("lease is not supported"));
      return clientServerConnection.onClose();
    }

    return serverSetup.acceptChannelSetup(setupFrame, clientServerConnection, (keepAliveHandler, wrappedConnection) -> {
      final InitializingInterceptorRegistry interceptors = this.interceptors;
      final ConnectionSetupPayload setupPayload = new DefaultConnectionSetupPayload(setupFrame.retain());
      final ClientServerInputMultiplexer multiplexer = new ClientServerInputMultiplexer(wrappedConnection, interceptors, false);
      final LeaseSpec leases;
      final RequesterLeaseTracker requesterLeaseTracker;
      if (leaseEnabled) {
        leases = new LeaseSpec();
        leaseConfigurer.accept(leases);
        requesterLeaseTracker = new RequesterLeaseTracker(SERVER_TAG, leases.maxPendingRequests);
      }
      else {
        leases = null;
        requesterLeaseTracker = null;
      }

      final Sinks.Empty<Void> requesterOnAllClosedSink = Sinks.unsafe().empty();
      final Sinks.Empty<Void> responderOnAllClosedSink = Sinks.unsafe().empty();

      Channel requesterChannel = new RequesterChannel(multiplexer.asServerConnection(), payloadDecoder, StreamIdProvider.forServer(),
              mtu, maxFrameLength, maxInboundPayloadSize, setupPayload.keepAliveInterval(), setupPayload.keepAliveMaxLifetime(),
              keepAliveHandler, interceptors::initRequesterRequestInterceptor, requesterLeaseTracker, requesterOnAllClosedSink,
              Mono.whenDelayError(responderOnAllClosedSink.asMono(), requesterOnAllClosedSink.asMono()));

      Channel wrappedChannelRequester = interceptors.decorateRequester(requesterChannel);

      return interceptors
              .decorateAcceptor(acceptor)
              .accept(setupPayload, wrappedChannelRequester)
              .onErrorResume(err -> Mono.fromRunnable(() -> serverSetup.sendError(wrappedConnection, rejectedSetupError(err)))
                      .then(wrappedConnection.onClose())
                      .then(Mono.error(err)))
              .doOnNext(channelHandler -> {
                Channel wrappedChannelHandler = interceptors.decorateResponder(channelHandler);
                Connection clientConnection = multiplexer.asClientConnection();

                ResponderLeaseTracker responderLeaseTracker = leaseEnabled
                        ? new ResponderLeaseTracker(SERVER_TAG, clientConnection, leases.sender)
                        : null;

                new ResponderChannel(clientConnection, wrappedChannelHandler, payloadDecoder, responderLeaseTracker,
                        mtu, maxFrameLength, maxInboundPayloadSize, leaseEnabled && leases.sender instanceof TrackingLeaseSender
                        ? channel -> interceptors.initResponderRequestInterceptor(channel, (TrackingLeaseSender) leases.sender)
                        : interceptors::initResponderRequestInterceptor, responderOnAllClosedSink);
              })
              .doFinally(signalType -> setupPayload.release())
              .then();
    });
  }

  private ServerSetup createSetup(Duration timeout) {
    if (resume == null) {
      return new ServerSetup.DefaultServerSetup(timeout);
    }
    return new ServerSetup.ResumableServerSetup(timeout, new SessionManager(), resume.sessionDuration,
            resume.streamTimeout, resume.getStoreFactory(SERVER_TAG), resume.cleanupStoreOnKeepAlive);
  }

  private ProtocolErrorException rejectedSetupError(Throwable err) {
    String msg = err.getMessage();
    return new RejectedSetupException(msg == null ? "rejected by server acceptor" : msg);
  }

  //---------------------------------------------------------------------
  // Static Factory Methods
  //---------------------------------------------------------------------

  /**
   * Static factory method to create an {@code RemotingServer}.
   */
  public static RemotingServer create() {
    return new RemotingServer();
  }

  /**
   * Static factory method to create an {@code RemotingServer} instance with the given {@code
   * ChannelAcceptor}. Effectively a shortcut for:
   *
   * <pre>{@code
   * RemotingServer.create().acceptor(...);
   * }</pre>
   *
   * @param acceptor the acceptor to handle connections with
   * @return the same instance for method chaining
   * @see #acceptor(ChannelAcceptor)
   */
  public static RemotingServer create(ChannelAcceptor acceptor) {
    return RemotingServer.create().acceptor(acceptor);
  }

}
