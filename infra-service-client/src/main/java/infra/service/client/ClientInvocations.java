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
import org.reactivestreams.Publisher;
import org.reactivestreams.Subscription;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import infra.service.api.InvocationResult;
import infra.service.api.InvocationResults;
import infra.service.api.InvocationType;
import infra.util.Assert;
import reactor.core.Exceptions;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

/**
 * Bridges call events to result capabilities, and assembles call decorators.
 * The response publisher starts once; future observation never starts another RPC.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/10/8
 */
public final class ClientInvocations {

  private ClientInvocations() {
  }

  /**
   * Build a reusable channel with outermost-first interceptor order.
   */
  public static ClientInvocationChannel intercept(ClientInvocationChannel channel,
          List<ClientInvocationInterceptor> interceptors) {
    Assert.notNull(channel, "channel is required");
    ClientInvocationChannel current = channel;
    var iterator = interceptors.listIterator(interceptors.size());
    while (iterator.hasPrevious()) {
      ClientInvocationInterceptor interceptor = iterator.previous();
      Assert.notNull(interceptor, "interceptor is required");
      ClientInvocationChannel next = current;
      current = request -> interceptor.intercept(request, next);
    }
    return current;
  }

  /**
   * Prepare a result whose execution creates and starts one call. Input streams
   * are consumed with one-element lookahead and transport readiness; cancellation
   * and remote termination cancel input consumption. Input completion half-closes
   * requests without cancelling responses.
   */
  public static InvocationResult result(ClientInvocationChannel channel, ClientRequest request) {
    Flux<Object> source = Flux.create(sink -> {
      ClientInvocation invocation = channel.newInvocation(request);
      new Bridge(invocation, sink).start(request);
    }, FluxSink.OverflowStrategy.ERROR);
    return switch (request.getType()) {
      case FIRE_AND_FORGET -> InvocationResults.completion(source);
      // Wait for the terminal signal. Taking the first value would cancel the call.
      case REQUEST_RESPONSE -> InvocationResults.single(source.singleOrEmpty());
      case RESPONSE_STREAMING, DUPLEX_STREAMING -> InvocationResults.stream(request.getType(), source);
    };
  }

  /**
   * Adapts a single call to its result and serializes writes from readiness and
   * input callbacks. No invocation or publisher code runs under a bridge lock.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/10/8
   */
  private static final class Bridge implements ClientInvocation.Listener {

    private final ClientInvocation invocation;

    private final FluxSink<Object> sink;

    private final AtomicBoolean done = new AtomicBoolean();

    private final AtomicInteger work = new AtomicInteger();

    private volatile @Nullable BaseSubscriber<Object> input;

    private volatile @Nullable Object pending;

    private volatile boolean inputDone;

    Bridge(ClientInvocation invocation, FluxSink<Object> sink) {
      this.invocation = invocation;
      this.sink = sink;
    }

    void start(ClientRequest request) {
      sink.onCancel(() -> {
        if (stop()) {
          invocation.cancel();
        }
      });
      try {
        if (done.get()) {
          return;
        }
        invocation.start(this, request.getMetadata());
        // FluxSink replays any demand accumulated before this registration.
        sink.onRequest(this::request);
        if (done.get()) {
          return;
        }
        Object[] args = request.getArguments();
        if (request.getType() == InvocationType.DUPLEX_STREAMING) {
          Assert.isTrue(args != null && args.length == 1 && args[0] instanceof Publisher<?>,
                  "Duplex invocation requires one Publisher argument");
          subscribeInput((Publisher<?>) args[0]);
        }
        else {
          pending = args == null ? new Object[0] : args;
          inputDone = true;
          drain();
        }
      }
      catch (Throwable error) {
        fail(error);
      }
    }

    private void request(long n) {
      try {
        if (!done.get()) {
          invocation.request(n);
        }
      }
      catch (Throwable error) {
        fail(error);
      }
    }

    private void subscribeInput(Publisher<?> publisher) {
      var subscriber = new BaseSubscriber<Object>() {

        @Override
        protected void hookOnSubscribe(Subscription subscription) {
          request(1);
        }

        @Override
        protected void hookOnNext(Object value) {
          pending = value;
          drain();
        }

        @Override
        protected void hookOnComplete() {
          inputDone = true;
          drain();
        }

        @Override
        protected void hookOnError(Throwable error) {
          fail(error);
        }
      };
      input = subscriber;
      if (!done.get()) {
        publisher.subscribe(subscriber);
      }
    }

    private void drain() {
      if (work.getAndIncrement() != 0) {
        return;
      }
      int missed = 1;
      try {
        do {
          if (done.get()) {
            pending = null;
            return;
          }
          // Completion is published after the last input item. Only this loop
          // removes an item and grants demand for its successor.
          boolean last = inputDone;
          Object message = pending;
          if (message == null || invocation.isReady()) {
            if (message != null && !done.get()) {
              pending = null;
              invocation.sendMessage(message);
            }
            if (last && !done.get()) {
              invocation.halfClose();
              return;
            }
            BaseSubscriber<Object> subscriber = input;
            if (message != null && subscriber != null && !done.get()) {
              subscriber.request(1);
            }
          }
          missed = work.addAndGet(-missed);
        }
        while (missed != 0);
      }
      catch (Throwable error) {
        fail(error);
      }
    }

    private void fail(Throwable error) {
      Exceptions.throwIfFatal(error);
      if (stop()) {
        invocation.cancel();
        sink.error(error);
      }
    }

    private boolean stop() {
      if (!done.compareAndSet(false, true)) {
        return false;
      }
      pending = null;
      BaseSubscriber<Object> subscriber = input;
      if (subscriber != null) {
        subscriber.cancel();
      }
      return true;
    }

    @Override
    public void onMessage(Object message) {
      if (!done.get()) {
        sink.next(message);
      }
    }

    @Override
    public void onReady() {
      drain();
    }

    @Override
    public void onComplete() {
      if (stop()) {
        sink.complete();
      }
    }

    @Override
    public void onError(Throwable error) {
      if (stop()) {
        sink.error(error);
      }
    }

    @Override
    public void onCancel() {
      onError(new CancellationException("Client invocation cancelled"));
    }
  }
}
