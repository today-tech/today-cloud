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

import org.junit.jupiter.api.Test;
import org.reactivestreams.Publisher;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import infra.service.api.DefaultMetadataCodec;
import infra.service.api.InvocationResults;
import infra.service.api.InvocationType;
import infra.service.api.Metadata;
import infra.service.api.ServiceMetadata;
import infra.service.api.StreamingInvocationResult;
import infra.service.api.codec.support.SimpleValueArgumentSerialization;
import infra.service.client.codec.RequestSerializer;
import infra.service.client.codec.ResponseDeserializer;
import infra.service.remoting.Payload;
import infra.service.remoting.RemotingOperations;
import infra.service.remoting.util.ByteBufPayload;
import io.netty.buffer.ByteBufAllocator;
import io.netty.buffer.Unpooled;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies call lifecycle, ownership and decoration before start.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/10/8
 */
class ClientInvocationTests {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private final RemotingOperations operations = mock(RemotingOperations.class);

  private final ResponseDeserializer decoder = mock(ResponseDeserializer.class);

  private final AtomicInteger acquisitions = new AtomicInteger();

  private final RemotingClientInvocationChannel channel = new RemotingClientInvocationChannel(method -> {
    acquisitions.incrementAndGet();
    return operations;
  }, ByteBufAllocator.DEFAULT, new RequestSerializer(List.of(new SimpleValueArgumentSerialization())), decoder);

  @Test
  void creationIsLazyAndPreStartCancellationOnlyNotifiesOnce() {
    var call = channel.newInvocation(request());
    var listener = new RecordingListener();
    assertThat(acquisitions).hasValue(0);
    assertThatThrownBy(() -> call.sendMessage(new Object[0])).isInstanceOf(IllegalStateException.class);
    call.cancel();
    call.cancel();
    call.start(listener, Metadata.empty());
    assertThat(listener.events).containsExactly("cancel");
    assertThat(acquisitions).hasValue(0);
    assertThatThrownBy(() -> call.start(listener, Metadata.empty())).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void demandControlsMessagesAndPayloadIsReleased() {
    Payload payload = ByteBufPayload.create(Unpooled.buffer().writeByte(1));
    when(decoder.deserialize(any(), any())).thenReturn("response");
    when(operations.requestResponse(any())).thenAnswer(invocation -> {
      Mono<Payload> input = invocation.getArgument(0);
      return input.doOnNext(Payload::release).thenReturn(payload);
    });
    var call = channel.newInvocation(request());
    var listener = new RecordingListener();
    call.start(listener, Metadata.empty());
    call.sendMessage(new Object[0]);
    call.halfClose();
    assertThat(listener.events).containsExactly("ready");
    call.request(1);
    assertThat(listener.events).containsExactly("ready", "response", "complete");
    assertThat(payload.refCnt()).isZero();
    call.cancel();
    assertThat(listener.events).hasSize(3);
    assertThatThrownBy(() -> call.sendMessage(new Object[0])).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void callbackFailureReleasesPayloadAndFailsOnce() {
    Payload payload = ByteBufPayload.create(Unpooled.buffer().writeByte(1));
    when(decoder.deserialize(any(), any())).thenReturn("response");
    when(operations.requestResponse(any())).thenReturn(Mono.just(payload));
    var callbackError = new IllegalStateException("callback");
    var listener = new RecordingListener() {
      @Override
      public void onMessage(Object message) {
        throw callbackError;
      }
    };
    var call = channel.newInvocation(request());
    call.start(listener, Metadata.empty());
    call.request(1);
    assertThat(listener.error).isSameAs(callbackError);
    assertThat(payload.refCnt()).isZero();
    assertThat(listener.events).containsExactly("ready", "error");
  }

  @Test
  void invalidDemandCancelsTransportAndReportsFailure() {
    var cancelled = new AtomicBoolean();
    when(operations.requestResponse(any())).thenReturn(Mono.<Payload>never()
            .doOnCancel(() -> cancelled.set(true)));
    var listener = new RecordingListener();
    var call = channel.newInvocation(request());
    call.start(listener, Metadata.empty());
    call.request(0);
    assertThat(cancelled).isTrue();
    assertThat(listener.error).isInstanceOf(IllegalArgumentException.class);
    call.cancel();
    assertThat(listener.events).containsExactly("ready", "error");
  }

  @Test
  void cancellationAfterStartStopsTransportAndNotifiesExactlyOnce() {
    var cancelled = new AtomicInteger();
    when(operations.requestResponse(any())).thenReturn(Mono.<Payload>never()
            .doOnCancel(cancelled::incrementAndGet));
    var listener = new RecordingListener();
    var call = channel.newInvocation(request());
    call.start(listener, Metadata.empty());
    call.cancel();
    call.cancel();
    call.request(1);
    assertThat(cancelled).hasValue(1);
    assertThat(listener.events).containsExactly("ready", "cancel");
  }

  @Test
  void reentrantCancellationIsDeliveredAfterTheCurrentCallback() {
    when(operations.requestResponse(any())).thenReturn(Mono.never());
    var call = channel.newInvocation(request());
    var listener = new RecordingListener() {
      @Override
      public void onReady() {
        events.add("enter");
        call.cancel();
        events.add("exit");
      }
    };
    call.start(listener, Metadata.empty());
    assertThat(listener.events).containsExactly("enter", "exit", "cancel");
  }

  @Test
  void missingRequestFailsOnceAndDoesNotAcknowledgeSuccess() {
    when(operations.requestResponse(any())).thenReturn(Mono.never());
    var call = channel.newInvocation(request());
    var listener = new RecordingListener();
    call.start(listener, Metadata.empty());
    call.halfClose();
    call.halfClose();
    call.cancel();
    assertThat(listener.events).containsExactly("ready", "error");
    assertThat(listener.error).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void metadataSnapshotSurvivesCallerMutation() {
    var metadata = new Metadata().add("tenant-id", "original");
    var observed = new java.util.concurrent.atomic.AtomicReference<Metadata>();
    when(operations.requestResponse(any())).thenAnswer(invocation -> {
      Mono<Payload> input = invocation.getArgument(0);
      return input.flatMap(payload -> {
        try {
          observed.set(new DefaultMetadataCodec().decode(payload.metadata()));
          return Mono.empty();
        }
        finally {
          payload.release();
        }
      });
    });
    var call = channel.newInvocation(request());
    var listener = new RecordingListener();
    call.start(listener, metadata);
    metadata.add("later", "not sent");
    call.request(1);
    call.sendMessage(new Object[0]);
    call.halfClose();
    assertThat(observed.get().get("tenant-id")).isEqualTo("original");
    assertThat(observed.get().get("later")).isNull();
    assertThat(listener.events).containsExactly("ready", "complete");
  }

  @Test
  void decoratorsWrapStartAndListenerBeforeExecution() {
    var events = new ArrayList<String>();
    ClientInvocationChannel base = request -> new ClientInvocation() {

      private Listener listener;

      @Override
      public void start(Listener listener, Metadata metadata) {
        events.add("base.start");
        this.listener = listener;
      }

      @Override
      public void sendMessage(Object message) {
        listener.onMessage("value");
      }

      @Override
      public void request(long n) {
      }

      @Override
      public boolean isReady() {
        return true;
      }

      @Override
      public void halfClose() {
        listener.onComplete();
      }

      @Override
      public void cancel() {
      }
    };
    ClientInvocationInterceptor outer = decorator("outer", events);
    ClientInvocationInterceptor inner = decorator("inner", events);
    var result = ClientInvocations.result(ClientInvocations.intercept(base, List.of(outer, inner)), request());
    assertThat(events).isEmpty();
    StepVerifier.create(InvocationResults.publisher(result)).expectNext("value").verifyComplete();
    assertThat(events).containsExactly("outer.create", "inner.create", "outer.start", "inner.start",
            "base.start", "inner.message", "outer.message");
  }

  @Test
  void successfulSingleResponseCompletesTheDecoratedCallWithoutCancelling() throws Exception {
    Payload payload = ByteBufPayload.create(Unpooled.buffer().writeByte(1));
    when(decoder.deserialize(any(), any())).thenReturn("response");
    when(operations.requestResponse(any())).thenAnswer(call -> {
      Mono<Payload> request = call.getArgument(0);
      return request.doOnNext(Payload::release).thenReturn(payload);
    });
    var events = new ArrayList<String>();
    ClientInvocationChannel decorated = request -> new ForwardingClientInvocation(channel.newInvocation(request)) {
      @Override
      public void start(Listener listener, Metadata metadata) {
        super.start(new ForwardingListener(listener) {
          @Override
          public void onComplete() {
            events.add("complete");
            super.onComplete();
          }

          @Override
          public void onCancel() {
            events.add("cancel");
            super.onCancel();
          }
        }, metadata);
      }
    };
    var invoker = new ServiceMethodInvoker(List.of(), decorated);
    var result = invoker.invoke(method("value"), new Object[0]);
    StepVerifier.create(InvocationResults.publisher(result)).expectNext("response").expectComplete().verify(TIMEOUT);
    assertThat(events).containsExactly("complete");
    assertThat(payload.refCnt()).isZero();
  }

  @Test
  void ordinaryRequestWaitsForAsynchronousReadinessAndHalfClosesOnce() throws Exception {
    var ready = new AtomicBoolean();
    var listener = new AtomicReference<ClientInvocation.Listener>();
    var events = new ArrayList<String>();
    when(operations.requestResponse(any())).thenReturn(Mono.never());
    ClientInvocationChannel decorated = request -> new ForwardingClientInvocation(channel.newInvocation(request)) {
      @Override
      public void start(Listener target, Metadata metadata) {
        listener.set(target);
        super.start(target, metadata);
      }

      @Override
      public boolean isReady() {
        return ready.get() && super.isReady();
      }

      @Override
      public void sendMessage(Object message) {
        events.add("send");
        super.sendMessage(message);
      }

      @Override
      public void halfClose() {
        events.add("close");
        super.halfClose();
      }
    };
    var invoker = new ServiceMethodInvoker(List.of(), decorated);
    var result = invoker.invoke(method("value"), new Object[0]);
    assertThat(events).isEmpty();
    ready.set(true);
    listener.get().onReady();
    listener.get().onReady();
    assertThat(events).containsExactly("send", "close");
    result.cancel();
  }

  @Test
  void synchronousDuplexDemandAcceptsEveryReadyMessage() throws Exception {
    when(operations.requestChannel(any())).thenAnswer(call -> {
      Publisher<Payload> requests = call.getArgument(0);
      return Flux.from(requests).skip(1);
    });
    when(decoder.deserialize(any(), any())).thenReturn(1, 2, 3);
    var result = new ServiceMethodInvoker(List.of(), channel).invoke(method("duplex"),
            new Object[] { Flux.just(1, 2, 3) });
    StepVerifier.create(InvocationResults.publisher(result), 0).thenRequest(3)
            .expectNext(1, 2, 3).expectComplete().verify(TIMEOUT);
    assertThat(result.completion().isSuccess()).isTrue();
  }

  @Test
  void reentrantDuplexWritesAndHalfClosePreserveOrderWithoutRecursing() {
    when(operations.requestChannel(any())).thenAnswer(call -> {
      Publisher<Payload> requests = call.getArgument(0);
      return Flux.from(requests).skip(1);
    });
    when(decoder.deserialize(any(), any())).thenReturn("response");
    var call = channel.newInvocation(new DefaultClientRequest(method("duplex"), new Object[0]));
    var count = new AtomicInteger();
    var listener = new RecordingListener() {
      @Override
      public void onReady() {
        while (call.isReady()) {
          call.sendMessage(count.incrementAndGet());
          if (count.get() == 2048) {
            call.halfClose();
          }
        }
      }
    };
    call.start(listener, Metadata.empty());
    assertThat(count).hasValue(0);
    call.request(2048);
    assertThat(listener.error).isNull();
    assertThat(count).hasValue(2048);
    assertThat(listener.events).hasSize(2049).endsWith("response", "complete");
  }

  @Test
  void remoteCompletionDoesNotWaitForInputCheckingReadiness() throws Exception {
    var checking = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var completion = Sinks.<Void>empty();
    var input = Sinks.many().unicast().<Integer>onBackpressureBuffer();
    when(operations.requestChannel(any())).thenReturn(completion.asMono().thenMany(Flux.empty()));
    ClientInvocationChannel decorated = request -> new ForwardingClientInvocation(channel.newInvocation(request)) {
      @Override
      public boolean isReady() {
        checking.countDown();
        try {
          release.await(10, TimeUnit.SECONDS);
        }
        catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
        }
        return super.isReady();
      }
    };
    var invoker = new ServiceMethodInvoker(List.of(), decorated);
    var result = invoker.invoke(method("duplex"), new Object[] { input.asFlux() });
    var sending = CompletableFuture.runAsync(() -> input.tryEmitNext(1));
    try {
      assertThat(checking.await(5, TimeUnit.SECONDS)).isTrue();
      CompletableFuture.runAsync(completion::tryEmitEmpty).get(5, TimeUnit.SECONDS);
      assertThat(result.completion().isSuccess()).isTrue();
    }
    finally {
      release.countDown();
      sending.get(5, TimeUnit.SECONDS);
    }
  }

  @Test
  void rejectedSubscriberCannotRequestOrCancelForTheFirstConsumer() throws Exception {
    var demand = new AtomicLong();
    var cancelled = new AtomicInteger();
    when(operations.requestStream(any())).thenReturn(Flux.<Payload>never()
            .doOnRequest(demand::addAndGet).doOnCancel(cancelled::incrementAndGet));
    var result = (StreamingInvocationResult) new ServiceMethodInvoker(List.of(), channel)
            .invoke(method("stream"), new Object[0]);
    assertThat(acquisitions).hasValue(1);
    StepVerifier.create(result.values(), 0)
            .then(() -> StepVerifier.create(result.values()).expectError(IllegalStateException.class).verify(TIMEOUT))
            .then(() -> assertThat(demand).hasValue(0))
            .thenRequest(2).then(() -> assertThat(demand).hasValue(2))
            .thenCancel().verify(TIMEOUT);
    assertThat(cancelled).hasValue(1);
    assertThat(result.completion().isCancelled()).isTrue();
  }

  @Test
  void cancellationBeforeConsumerIsVisibleToLateSubscriber() throws Exception {
    var cancelled = new AtomicInteger();
    when(operations.requestStream(any())).thenReturn(Flux.<Payload>never().doOnCancel(cancelled::incrementAndGet));
    var result = (StreamingInvocationResult) new ServiceMethodInvoker(List.of(), channel)
            .invoke(method("stream"), new Object[0]);
    assertThat(result.cancel()).isTrue();
    assertThat(result.cancel()).isFalse();
    assertThat(cancelled).hasValue(1);
    StepVerifier.create(result.values(), 0).expectError(CancellationException.class).verify(TIMEOUT);
  }

  @Test
  void cancellingCompletionTerminatesAnAttachedConsumerWithoutDemand() throws Exception {
    when(operations.requestStream(any())).thenReturn(Flux.never());
    var result = (StreamingInvocationResult) new ServiceMethodInvoker(List.of(), channel)
            .invoke(method("stream"), new Object[0]);
    StepVerifier.create(result.values(), 0).then(() -> result.completion().cancel())
            .expectError(CancellationException.class).verify(TIMEOUT);
  }

  @Test
  void interceptedStreamStartsOnceAndPreservesTerminalSignalsBeforeSubscription() throws Exception {
    var subscriptions = new AtomicInteger();
    var failure = new IllegalArgumentException("rejected");
    ClientInterceptor interceptor = (request, chain) -> InvocationResults.stream(InvocationType.RESPONSE_STREAMING,
            Flux.error(failure).doOnSubscribe(ignored -> subscriptions.incrementAndGet()));
    var invoker = new ServiceMethodInvoker(List.of(interceptor), channel);
    var result = (StreamingInvocationResult) invoker.invoke(method("stream"), new Object[0]);
    assertThat(subscriptions).hasValue(1);
    assertThat(result.getException()).isSameAs(failure);
    assertThat(result.values()).isSameAs(result.values());
    StepVerifier.create(result.values(), 0).expectErrorMatches(error -> error == failure).verify(TIMEOUT);
    StepVerifier.create(result.values()).expectError(IllegalStateException.class).verify(TIMEOUT);
    assertThat(acquisitions).hasValue(0);
  }

  @Test
  void bothInvokerConstructorsDelegateConfigurationToTheRemotingChannel() {
    var original = new ServiceMethodInvoker(List.of(), ignored -> operations, ByteBufAllocator.DEFAULT,
            new RequestSerializer(List.of()), decoder);
    var direct = new ServiceMethodInvoker(List.of(), channel);
    for (var invoker : List.of(original, direct)) {
      invoker.setRequestTimeout(TIMEOUT);
      invoker.setMetadataCodec(new DefaultMetadataCodec());
      assertThatThrownBy(() -> invoker.setRequestTimeout(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }
    var custom = new ServiceMethodInvoker(List.of(), channel::newInvocation);
    assertThatThrownBy(() -> custom.setRequestTimeout(TIMEOUT)).isInstanceOf(IllegalStateException.class);
  }

  private ClientInvocationInterceptor decorator(String name, List<String> events) {
    return (request, next) -> {
      events.add(name + ".create");
      return new ForwardingClientInvocation(next.newInvocation(request)) {
        @Override
        public void start(Listener listener, Metadata metadata) {
          events.add(name + ".start");
          super.start(new ForwardingListener(listener) {
            @Override
            public void onMessage(Object message) {
              events.add(name + ".message");
              super.onMessage(message);
            }
          }, metadata);
        }
      };
    };
  }

  private ClientRequest request() {
    return new DefaultClientRequest(method("value"), new Object[0]);
  }

  private ServiceInterfaceMethod method(String name) {
    var metadata = new DefaultServiceInterfaceMetadataProvider(
            type -> new ServiceMetadata("test", "1", List.of(type.getName())), List.of());
    return metadata.getMetadata(TestService.class).getServiceMethods().stream()
            .filter(candidate -> candidate.getMethod().getName().equals(name)).findFirst().orElseThrow();
  }

  interface TestService {

    String value();

    Flux<Integer> stream();

    Flux<Integer> duplex(Flux<Integer> input);
  }

  private static class RecordingListener implements ClientInvocation.Listener {

    final List<Object> events = new ArrayList<>();

    Throwable error;

    @Override
    public void onMessage(Object message) {
      events.add(message);
    }

    @Override
    public void onReady() {
      events.add("ready");
    }

    @Override
    public void onComplete() {
      events.add("complete");
    }

    @Override
    public void onError(Throwable error) {
      this.error = error;
      events.add("error");
    }

    @Override
    public void onCancel() {
      events.add("cancel");
    }
  }
}
