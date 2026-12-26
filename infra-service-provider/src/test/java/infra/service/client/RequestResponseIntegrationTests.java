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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import infra.service.client.ServiceTimeoutException;
import infra.service.api.DefaultServiceMetadataProvider;
import infra.service.client.DefaultServiceProxyFactory;
import infra.service.api.InvocationResult;
import infra.service.api.InvocationType;
import infra.service.api.Metadata;
import infra.service.api.ServiceMetadata;
import infra.service.api.ServiceMetadataProvider;
import infra.service.api.ServiceMethod;
import infra.service.provider.LocalServiceHolder;
import infra.service.provider.RequestDeserializer;
import infra.service.provider.ResponseSerializer;
import infra.service.provider.ServiceChannelHandler;
import infra.service.provider.ServiceObject;
import infra.service.api.codec.ThrowableSerialization;
import infra.service.api.codec.support.SerializableReturnValueSerialization;
import infra.service.client.codec.RequestSerializer;
import infra.service.client.codec.ResponseDeserializer;
import infra.core.ReactiveAdapterRegistry;
import infra.core.ReactiveTypeDescriptor;
import infra.service.remoting.ChannelAcceptor;
import infra.service.remoting.Closeable;
import infra.service.remoting.core.ChannelConnector;
import infra.service.remoting.core.RemotingClient;
import infra.service.remoting.core.RemotingServer;
import infra.service.remoting.frame.decoder.PayloadDecoder;
import infra.service.remoting.transport.local.LocalClientTransport;
import infra.service.remoting.transport.local.LocalServerTransport;
import infra.util.concurrent.Future;
import infra.util.concurrent.Promise;
import io.netty.buffer.ByteBufAllocator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Exercises the proxy, wire serialization and request-response protocol together.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/10/4
 */
class RequestResponseIntegrationTests {

  private Closeable server;
  private RemotingClient client;
  private ServiceMethodInvoker invoker;

  private RemotingClientInvocationChannel invocationChannel;
  private TestService service;
  private final TestServiceImpl implementation = new TestServiceImpl();

  private final java.util.concurrent.atomic.AtomicReference<Metadata> received = new java.util.concurrent.atomic.AtomicReference<>();
  private final java.util.concurrent.atomic.AtomicReference<Metadata> outgoing = new java.util.concurrent.atomic.AtomicReference<>(Metadata.empty());

  @BeforeEach
  void setUp() {
    ServiceMetadataProvider metadata = type -> new ServiceMetadata("test", "1", List.of(type.getName()));
    var serialization = new SerializableReturnValueSerialization();
    var adapters = new ReactiveAdapterRegistry();
    adapters.registerReactiveType(ReactiveTypeDescriptor.singleOptionalValue(AsyncValue.class,
                    () -> new AsyncValue<>(Mono.empty())),
            value -> ((AsyncValue<?>) value).publisher(),
            publisher -> new AsyncValue<>(Mono.from(publisher)));
    var holder = mock(LocalServiceHolder.class);
    when(holder.getServiceObject(TestService.class.getName()))
            .thenReturn(new ServiceObject(TestService.class, implementation));
    var arguments = List.<infra.service.api.codec.ArgumentSerialization>of(new infra.service.api.codec.support.SimpleValueArgumentSerialization());
    var requests = new RequestDeserializer(arguments,
            new infra.service.provider.DefaultServiceInterfaceMetadataProvider(metadata), holder, adapters);
    infra.service.provider.ServiceInterceptor capture = (request, chain) -> {
      received.set(request.getMetadata());
      assertThat(request.getAttribute("local-only")).isNull();
      return chain.proceed(request);
    };
    var handler = new ServiceChannelHandler(requests, new ResponseSerializer(List.of(serialization)),
            new infra.service.provider.DefaultServiceRequestExecutor(List.of(capture)));
    String name = UUID.randomUUID().toString();
    server = RemotingServer.create(ChannelAcceptor.with(handler)).payloadDecoder(PayloadDecoder.ZERO_COPY)
            .bindNow(LocalServerTransport.create(name));
    client = RemotingClient.from(ChannelConnector.create().payloadDecoder(PayloadDecoder.ZERO_COPY)
            .connect(LocalClientTransport.create(name)));
    ClientInterceptor inject = (invocation, chain) -> {
      invocation.setAttribute("local-only", "not transmitted");
      for (var entry : outgoing.get().entries()) {
        if (entry.binary()) {
          invocation.getMetadata().addBinary(entry.name(), entry.value());
        }
        else {
          invocation.getMetadata().add(entry.name(), new String(entry.value(), java.nio.charset.StandardCharsets.UTF_8));
        }
      }
      return chain.proceed(invocation);
    };
    invocationChannel = new RemotingClientInvocationChannel(method -> client, ByteBufAllocator.DEFAULT,
            new RequestSerializer(arguments), new ResponseDeserializer(List.of(serialization), new ThrowableSerialization()));
    invoker = new ServiceMethodInvoker(List.of(inject), invocationChannel);
    service = new DefaultServiceProxyFactory(new DefaultServiceInterfaceMetadataProvider(metadata, List.of(), adapters), invoker)
            .getService(TestService.class);
  }

  @AfterEach
  void tearDown() {
    if (client != null) {
      client.dispose();
    }
    if (server != null) {
      server.dispose();
    }
  }

  @Test
  void metadataCrossesWireAndRemainsReadableAfterPayloadRelease() {
    outgoing.set(new Metadata().add("traceparent", "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01")
            .add("tenant-id", "tenant").addBinary("custom-bin", new byte[] { 3, 4 }));
    assertThat(service.value()).isEqualTo("value");
    var first = received.get();
    assertThat(first.get("tenant-id")).isEqualTo("tenant");
    assertThat(first.getBinary("custom-bin")).containsExactly((byte) 3, (byte) 4);
    assertThatThrownBy(() -> first.add("x", "y")).isInstanceOf(IllegalStateException.class);
    outgoing.set(Metadata.empty());
    assertThat(service.value()).isEqualTo("value");
    assertThat(received.get().isEmpty()).isTrue();
    assertThat(first.get("traceparent")).startsWith("00-");
  }

  @Test
  void ordinaryAndPrimitiveValues() {
    assertThat(service.value()).isEqualTo("value");
    assertThat(service.number()).isEqualTo(42);
  }

  @Test
  void nullAndVoidValues() {
    assertThat(service.nullValue()).isNull();
    service.nothing();
    assertThat(implementation.calls).hasValue(1);
  }

  @Test
  void monoStartsImmediatelyAndRepeatedObservationSharesOneInvocation() throws Exception {
    Mono<String> result = service.mono();
    assertThat(implementation.subscribed.await(5, TimeUnit.SECONDS)).isTrue();
    StepVerifier.create(result).expectNext("mono").verifyComplete();
    StepVerifier.create(result).expectNext("mono").verifyComplete();
    assertThat(implementation.calls).hasValue(1);
  }

  @Test
  void emptyMono() {
    StepVerifier.create(service.empty()).verifyComplete();
    StepVerifier.create(service.monoVoid()).verifyComplete();
  }

  @Test
  void synchronousAndAsynchronousErrorsDoNotBreakConnection() {
    assertThatThrownBy(service::failure).hasMessageContaining("sync failure");
    StepVerifier.create(service.monoFailure()).expectErrorMatches(error -> error.getMessage().contains("async failure"))
            .verify(Duration.ofSeconds(5));
    StepVerifier.create(service.monoThrow()).expectErrorMatches(error -> error.getMessage().contains("sync mono failure"))
            .verify(Duration.ofSeconds(5));
    assertThat(service.value()).isEqualTo("value");
  }

  @Test
  void timeoutCancelsServerSubscription() throws Exception {
    // Establish the connection before measuring the per-request deadline.
    assertThat(service.value()).isEqualTo("value");
    invocationChannel.setRequestTimeout(Duration.ofMillis(200));
    StepVerifier.create(service.never()).expectError(ServiceTimeoutException.class).verify(Duration.ofSeconds(5));
    assertThat(implementation.subscribed.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(implementation.cancelled.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(service.value()).isEqualTo("value");
  }

  @Test
  void blockingCallHasDeadline() {
    invocationChannel.setRequestTimeout(Duration.ofMillis(200));
    assertThatThrownBy(service::slow).isInstanceOf(ServiceTimeoutException.class);
  }

  @Test
  void cancellationReachesServer() throws Exception {
    var subscription = service.never().subscribe();
    try {
      assertThat(implementation.subscribed.await(5, TimeUnit.SECONDS)).isTrue();
    }
    finally {
      subscription.dispose();
    }
    assertThat(implementation.cancelled.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(service.value()).isEqualTo("value");
  }

  @Test
  void futureValuesAndEmptyResults() throws Exception {
    assertThat(service.futureValue().join(Duration.ofSeconds(5))).isEqualTo("future");
    assertThat(service.futureNull().join(Duration.ofSeconds(5))).isNull();
    assertThat(service.futureVoid().join(Duration.ofSeconds(5))).isNull();
  }

  @Test
  void futureReturnsBeforeServerCompletion() throws Exception {
    Future<String> result = service.pendingFuture();
    assertThat(implementation.subscribed.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(result.isDone()).isFalse();
    implementation.pending.setSuccess("later");
    assertThat(result.join(Duration.ofSeconds(5))).isEqualTo("later");
  }

  @Test
  void futureFailuresDoNotBreakConnection() {
    assertThatThrownBy(() -> service.futureFailure().join(Duration.ofSeconds(5)))
            .hasMessageContaining("future failure");
    assertThatThrownBy(() -> service.futureThrow().join(Duration.ofSeconds(5)))
            .hasMessageContaining("sync future failure");
    assertThat(service.value()).isEqualTo("value");
  }

  @Test
  void futureTimeoutCancelsServerFuture() throws Exception {
    assertThat(service.value()).isEqualTo("value");
    invocationChannel.setRequestTimeout(Duration.ofMillis(200));
    Future<String> result = service.pendingFuture();
    assertThatThrownBy(() -> result.join(Duration.ofSeconds(5))).isInstanceOf(ServiceTimeoutException.class);
    assertThat(implementation.cancelled.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(implementation.pending.isCancelled()).isTrue();
    assertThat(service.value()).isEqualTo("value");
  }

  @Test
  void futureCancellationReachesServer() throws Exception {
    Future<String> result = service.pendingFuture();
    try {
      assertThat(implementation.subscribed.await(5, TimeUnit.SECONDS)).isTrue();
    }
    finally {
      result.cancel();
    }
    assertThat(result.isCancelled()).isTrue();
    assertThat(implementation.cancelled.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(implementation.pending.isCancelled()).isTrue();
    assertThat(service.value()).isEqualTo("value");
  }

  @Test
  void customRegisteredTypeSupportsValueEmptyAndError() {
    StepVerifier.create(service.customValue().publisher()).expectNext("custom").verifyComplete();
    StepVerifier.create(service.customEmpty().publisher()).verifyComplete();
    StepVerifier.create(service.customFailure().publisher())
            .expectErrorMatches(error -> error.getMessage().contains("custom failure")).verify();
  }

  @Test
  void customRegisteredTypePropagatesCancellation() throws Exception {
    var subscription = service.customNever().publisher().subscribe();
    try {
      assertThat(implementation.subscribed.await(5, TimeUnit.SECONDS)).isTrue();
    }
    finally {
      subscription.dispose();
    }
    assertThat(implementation.cancelled.await(5, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void customRegisteredTypePropagatesTimeout() throws Exception {
    assertThat(service.value()).isEqualTo("value");
    invocationChannel.setRequestTimeout(Duration.ofMillis(200));
    StepVerifier.create(service.customNever().publisher()).expectError(ServiceTimeoutException.class)
            .verify(Duration.ofSeconds(5));
    assertThat(implementation.cancelled.await(5, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void responseStreamPreservesElementsEmptyAndErrors() {
    StepVerifier.create(service.stream(), 0).thenRequest(1).expectNext(1)
            .thenRequest(2).expectNext(2, 3).verifyComplete();
    StepVerifier.create(service.emptyStream()).verifyComplete();
    StepVerifier.create(service.failedStream()).expectNext(1).expectErrorMessage("stream failure").verify();
    assertThat(service.value()).isEqualTo("value");
  }

  @Test
  void duplexSupportsEmptyInputMetadataAndHalfClose() {
    outgoing.set(new Metadata().add("tenant-id", "channel"));
    StepVerifier.create(service.duplex(reactor.core.publisher.Flux.just(1, 2, 3)), 0)
            .thenRequest(1).expectNext(2).thenRequest(2).expectNext(4, 6)
            .expectComplete().verify(Duration.ofSeconds(5));
    assertThat(received.get().get("tenant-id")).isEqualTo("channel");
    StepVerifier.create(service.duplex(reactor.core.publisher.Flux.empty()))
            .expectComplete().verify(Duration.ofSeconds(5));
    StepVerifier.create(service.channelTail(reactor.core.publisher.Flux.just(7)))
            .expectNext(7, 99).expectComplete().verify(Duration.ofSeconds(5));
    StepVerifier.create(service.ignoreInput(reactor.core.publisher.Flux.never()))
            .expectNext(42).expectComplete().verify(Duration.ofSeconds(5));
  }

  @Test
  void asynchronousDuplexInputPreservesOrderAcrossBatches() {
    var input = Flux.range(1, 2048).publishOn(Schedulers.parallel(), 7);
    StepVerifier.create(service.duplex(input).limitRate(7, 0))
            .expectNextSequence(IntStream.rangeClosed(1, 2048).map(i -> i * 2).boxed().toList())
            .expectComplete().verify(Duration.ofSeconds(5));
  }

  @Test
  void directInvocationHalfClosePreservesResponseTail() throws Exception {
    var metadata = new DefaultServiceInterfaceMetadataProvider(
            type -> new ServiceMetadata("test", "1", List.of(type.getName())), List.of());
    var method = metadata.getMetadata(TestService.class).getServiceMethods().stream()
            .filter(candidate -> candidate.getMethod().getName().equals("channelTail")).findFirst().orElseThrow();
    ClientInvocation call = invocationChannel.newInvocation(new DefaultClientRequest(method, new Object[0]));
    var complete = new CompletableFuture<List<Object>>();
    var sent = new java.util.concurrent.atomic.AtomicBoolean();
    call.start(new ClientInvocation.Listener() {

      private final List<Object> values = new java.util.ArrayList<>();

      @Override
      public void onReady() {
        if (call.isReady() && sent.compareAndSet(false, true)) {
          call.sendMessage(7);
          call.halfClose();
        }
      }

      @Override
      public void onMessage(Object message) {
        values.add(message);
      }

      @Override
      public void onComplete() {
        complete.complete(List.copyOf(values));
      }

      @Override
      public void onError(Throwable error) {
        complete.completeExceptionally(error);
      }

      @Override
      public void onCancel() {
        complete.cancel(false);
      }
    }, new Metadata().add("tenant-id", "direct"));
    call.request(2);
    assertThat(complete.get(5, TimeUnit.SECONDS)).containsExactly(7, 99);
    assertThat(received.get().get("tenant-id")).isEqualTo("direct");
  }

  @Test
  void duplexCancellationStopsInputAndOutput() throws Exception {
    var inputCancelled = new CountDownLatch(1);
    var subscription = service.duplex(reactor.core.publisher.Flux.<Integer>never()
            .doOnCancel(inputCancelled::countDown)).subscribe();
    try {
      assertThat(implementation.subscribed.await(5, TimeUnit.SECONDS)).isTrue();
    }
    finally {
      subscription.dispose();
    }
    assertThat(inputCancelled.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(implementation.cancelled.await(5, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void streamCancellationAndDuplexInputFailureDoNotBreakConnection() throws Exception {
    var subscription = service.duplex(reactor.core.publisher.Flux.concat(
            reactor.core.publisher.Flux.just(1), Mono.<Integer>never())).subscribe();
    assertThat(implementation.subscribed.await(5, TimeUnit.SECONDS)).isTrue();
    subscription.dispose();
    assertThat(implementation.cancelled.await(5, TimeUnit.SECONDS)).isTrue();
    StepVerifier.create(service.duplex(reactor.core.publisher.Flux.error(new IllegalStateException("input failure"))))
            .expectErrorMatches(error -> error.getMessage().contains("input failure"))
            .verify(Duration.ofSeconds(5));
    assertThat(service.value()).isEqualTo("value");
  }

  @Test
  void fireAndForgetSendsWithoutAwaitingBusinessAcknowledgement() throws Exception {
    var metadata = new DefaultServiceInterfaceMetadataProvider(
            type -> new ServiceMetadata("test", "1", List.of(type.getName())), List.of());
    var method = metadata.getMetadata(TestService.class).getServiceMethods().stream()
            .filter(candidate -> candidate.getMethod().getName().equals("nothing")).findFirst().orElseThrow();
    // Explicit interaction selection does not change the void request-response default.
    var notificationChannel = new RemotingClientInvocationChannel(ignored -> client, ByteBufAllocator.DEFAULT,
            new RequestSerializer(List.of()), new ResponseDeserializer(List.of(), new ThrowableSerialization()));
    var notificationInvoker = new ServiceMethodInvoker(List.of((request, chain) -> chain.proceed(
            new DefaultClientRequest(request.getServiceMethod(), request.getArguments()) {
              @Override
              public InvocationType getType() {
                return InvocationType.FIRE_AND_FORGET;
              }
            })), notificationChannel);
    InvocationResult result = notificationInvoker.invoke(method, new Object[0]);
    result.start();
    result.completion().join(Duration.ofSeconds(5));
    assertThat(implementation.notified.await(5, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void completionStageWorksThroughDefaultRegistry() throws Exception {
    assertThat(service.completable().get(5, TimeUnit.SECONDS)).isEqualTo("stage");
  }

  public record AsyncValue<T>(Mono<T> publisher) { }

  public interface TestService {
    reactor.core.publisher.Flux<Integer> stream();

    reactor.core.publisher.Flux<Integer> emptyStream();

    reactor.core.publisher.Flux<Integer> failedStream();

    reactor.core.publisher.Flux<Integer> duplex(reactor.core.publisher.Flux<Integer> input);

    reactor.core.publisher.Flux<Integer> channelTail(reactor.core.publisher.Flux<Integer> input);

    reactor.core.publisher.Flux<Integer> ignoreInput(reactor.core.publisher.Flux<Integer> input);

    String value();

    int number();

    String nullValue();

    void nothing();

    Mono<String> mono();

    Mono<String> empty();

    Mono<Void> monoVoid();

    String failure();

    Mono<String> monoFailure();

    Mono<String> monoThrow();

    Mono<String> never();

    String slow();

    Future<String> futureValue();

    Future<String> futureNull();

    Future<Void> futureVoid();

    Future<String> futureFailure();

    Future<String> futureThrow();

    Future<String> pendingFuture();

    AsyncValue<String> customValue();

    AsyncValue<String> customEmpty();

    AsyncValue<String> customFailure();

    AsyncValue<String> customNever();

    CompletableFuture<String> completable();
  }

  public static class TestServiceImpl implements TestService {
    final AtomicInteger calls = new AtomicInteger();
    final CountDownLatch subscribed = new CountDownLatch(1);
    final CountDownLatch cancelled = new CountDownLatch(1);
    final Promise<String> pending = Future.forPromise();

    final CountDownLatch notified = new CountDownLatch(1);

    public reactor.core.publisher.Flux<Integer> stream() {
      return reactor.core.publisher.Flux.just(1, 2, 3);
    }

    public reactor.core.publisher.Flux<Integer> emptyStream() {
      return reactor.core.publisher.Flux.empty();
    }

    public reactor.core.publisher.Flux<Integer> failedStream() {
      return reactor.core.publisher.Flux.concat(reactor.core.publisher.Flux.just(1), Mono.error(new IllegalStateException("stream failure")));
    }

    public reactor.core.publisher.Flux<Integer> duplex(reactor.core.publisher.Flux<Integer> input) {
      return input.map(value -> value * 2).doOnSubscribe(s -> subscribed.countDown()).doOnCancel(cancelled::countDown);
    }

    public reactor.core.publisher.Flux<Integer> channelTail(reactor.core.publisher.Flux<Integer> input) {
      return input.concatWithValues(99);
    }

    public reactor.core.publisher.Flux<Integer> ignoreInput(reactor.core.publisher.Flux<Integer> input) {
      return reactor.core.publisher.Flux.just(42);
    }

    public String value() {
      return "value";
    }

    public AsyncValue<String> customValue() {
      return new AsyncValue<>(Mono.just("custom"));
    }

    public AsyncValue<String> customEmpty() {
      return new AsyncValue<>(Mono.empty());
    }

    public AsyncValue<String> customFailure() {
      return new AsyncValue<>(Mono.error(new IllegalStateException("custom failure")));
    }

    public AsyncValue<String> customNever() {
      return new AsyncValue<>(never());
    }

    public CompletableFuture<String> completable() {
      return CompletableFuture.completedFuture("stage");
    }

    public Future<String> futureValue() {
      return Future.ok("future");
    }

    public Future<String> futureNull() {
      return Future.ok(null);
    }

    public Future<Void> futureVoid() {
      return Future.ok();
    }

    public Future<String> futureFailure() {
      return Future.failed(new IllegalArgumentException("future failure"));
    }

    public Future<String> futureThrow() {
      throw new IllegalStateException("sync future failure");
    }

    public Future<String> pendingFuture() {
      pending.onCompleted(completed -> {
        if (completed.isCancelled()) {
          cancelled.countDown();
        }
      });
      subscribed.countDown();
      return pending;
    }

    public int number() {
      return 42;
    }

    public String nullValue() {
      return null;
    }

    public void nothing() {
      calls.incrementAndGet();
      notified.countDown();
    }

    public Mono<String> mono() {
      calls.incrementAndGet();
      return Mono.just("mono").doOnSubscribe(s -> subscribed.countDown());
    }

    public Mono<String> empty() {
      return Mono.empty();
    }

    public Mono<Void> monoVoid() {
      return Mono.empty();
    }

    public String failure() {
      throw new IllegalStateException("sync failure");
    }

    public Mono<String> monoFailure() {
      return Mono.error(new IllegalArgumentException("async failure"));
    }

    public Mono<String> monoThrow() {
      throw new IllegalStateException("sync mono failure");
    }

    public Mono<String> never() {
      return Mono.<String>never().doOnSubscribe(s -> subscribed.countDown()).doOnCancel(cancelled::countDown);
    }

    public String slow() {
      try {
        Thread.sleep(5000);
      }
      catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
      return "slow";
    }
  }
}
