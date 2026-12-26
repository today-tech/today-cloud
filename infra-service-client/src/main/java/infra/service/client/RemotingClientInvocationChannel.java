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

package infra.service.client;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import infra.core.MethodParameter;
import infra.service.api.DefaultMetadataCodec;
import infra.service.api.InvocationType;
import infra.service.api.Metadata;
import infra.service.api.MetadataCodec;
import infra.service.api.StreamElementParameter;
import infra.service.client.codec.RequestSerializer;
import infra.service.client.codec.ResponseDeserializer;
import infra.service.codec.msgpack.MessagePackWriter;
import infra.service.remoting.Payload;
import infra.service.remoting.RemotingOperations;
import infra.service.remoting.util.ByteBufPayload;
import infra.util.Assert;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Default invocation factory backed by remoting. Connection acquisition, encoding
 * and response decoding occur only after start. Each call serializes listener
 * notifications without holding a monitor across transport or application code.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/10/8
 */
public class RemotingClientInvocationChannel implements ClientInvocationChannel {

  private final RemotingOperationsProvider operationsProvider;

  private final ByteBufAllocator allocator;

  private final RequestSerializer encoder;

  private final ResponseDeserializer decoder;

  private volatile Duration timeout = Duration.ofSeconds(30);

  private volatile MetadataCodec metadataCodec = new DefaultMetadataCodec();

  public RemotingClientInvocationChannel(RemotingOperationsProvider operationsProvider,
          ByteBufAllocator allocator, RequestSerializer encoder, ResponseDeserializer decoder) {
    Assert.notNull(operationsProvider, "operationsProvider is required");
    Assert.notNull(allocator, "allocator is required");
    Assert.notNull(encoder, "encoder is required");
    Assert.notNull(decoder, "decoder is required");
    this.operationsProvider = operationsProvider;
    this.allocator = allocator;
    this.encoder = encoder;
    this.decoder = decoder;
  }

  public void setRequestTimeout(Duration timeout) {
    Assert.notNull(timeout, "timeout is required");
    Assert.isTrue(!timeout.isNegative() && !timeout.isZero(), "timeout must be positive");
    this.timeout = timeout;
  }

  public void setMetadataCodec(MetadataCodec metadataCodec) {
    Assert.notNull(metadataCodec, "metadataCodec is required");
    this.metadataCodec = metadataCodec;
  }

  @Override
  public ClientInvocation newInvocation(ClientRequest request) {
    Assert.notNull(request, "request is required");
    return request.getType() == InvocationType.DUPLEX_STREAMING ?
            new DuplexInvocation(request) : new SingleRequestInvocation(request);
  }

  private Payload encode(MetadataCodec codec, Metadata metadata, Consumer<MessagePackWriter> write) {
    ByteBuf data = allocator.ioBuffer();
    ByteBuf meta = null;
    try {
      write.accept(new MessagePackWriter(data));
      if (!metadata.isEmpty()) {
        meta = allocator.ioBuffer();
        codec.encode(metadata, meta);
      }
      return meta == null ? ByteBufPayload.create(data) : ByteBufPayload.create(data, meta);
    }
    catch (Throwable error) {
      data.release();
      if (meta != null) {
        meta.release();
      }
      throw error;
    }
  }

  /**
   * A request with one argument array and zero, one, or many responses.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  private final class SingleRequestInvocation extends RemotingClientInvocation {

    private final InvocationType type;

    private final MetadataCodec codec = metadataCodec;

    private final Duration deadline = timeout;

    private final Sinks.One<Object[]> arguments = Sinks.one();

    private volatile boolean sent;

    SingleRequestInvocation(ClientRequest request) {
      super(request, operationsProvider, decoder);
      this.type = request.getType();
    }

    @Override
    Flux<Payload> responses(RemotingOperations operations, Metadata metadata) {
      Mono<Payload> request = arguments.asMono().map(args ->
              encode(codec, metadata, writer -> encoder.serialize(method, args, writer)));
      return switch (type) {
        case FIRE_AND_FORGET -> operations.fireAndForget(request).thenMany(Flux.empty());
        case REQUEST_RESPONSE -> operations.requestResponse(request).flux().timeout(deadline)
                .onErrorMap(TimeoutException.class, error -> new ServiceTimeoutException(
                        "Service request timed out: " + method.getMethod(), error));
        case RESPONSE_STREAMING -> operations.requestStream(request);
        default -> throw new IllegalStateException("Unexpected invocation type: " + type);
      };
    }

    @Override
    boolean canSend() {
      return !sent;
    }

    @Override
    void send(Object message) {
      Assert.isTrue(message instanceof Object[], "Request requires an argument array");
      sent = true;
      arguments.tryEmitValue(((Object[]) message).clone());
    }

    @Override
    void closeInput() {
      if (!sent && !isTerminated()) {
        throw new IllegalStateException("Missing request message");
      }
    }
  }

  /**
   * Publishes the method header first. A single write may be in flight until the
   * transport consumes its credit, including during synchronous request callbacks.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  private final class DuplexInvocation extends RemotingClientInvocation {

    private final MetadataCodec codec = metadataCodec;

    private volatile @Nullable FluxSink<Object> input;

    private volatile boolean sending;

    DuplexInvocation(ClientRequest request) {
      super(request, operationsProvider, decoder);
    }

    @Override
    Flux<Payload> responses(RemotingOperations operations, Metadata metadata) {
      MethodParameter element = StreamElementParameter.of(method.getParameters()[0]);
      Flux<Object> messages = Flux.create(sink -> {
        input = sink;
        if (isClosed()) {
          sink.complete();
        }
        else {
          sink.onRequest(n -> ready());
        }
      }, FluxSink.OverflowStrategy.ERROR);
      Mono<Payload> header = Mono.fromSupplier(() ->
              encode(codec, metadata, writer -> encoder.serializeHeader(method, writer)));
      Flux<Payload> body = messages.map(value ->
              encode(codec, Metadata.empty(), writer -> encoder.serializeElement(element, value, writer)));
      return operations.requestChannel(header.concatWith(body));
    }

    @Override
    boolean canSend() {
      FluxSink<Object> sink = input;
      return sink != null && !sending && !sink.isCancelled() && sink.requestedFromDownstream() > 0;
    }

    @Override
    void send(Object message) {
      FluxSink<Object> sink = input;
      Assert.state(sink != null, "Input is not subscribed");
      sending = true;
      dispatch(() -> {
        if (!isTerminated()) {
          sink.next(message);
        }
        sending = false;
        if (isReady()) {
          ready();
        }
      });
    }

    @Override
    void closeInput() {
      FluxSink<Object> sink = input;
      if (sink != null) {
        sink.complete();
      }
    }
  }
}
