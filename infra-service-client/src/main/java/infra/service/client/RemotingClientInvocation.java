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
import org.reactivestreams.Subscription;

import java.util.ArrayDeque;

import infra.service.api.Metadata;
import infra.service.client.codec.ResponseDeserializer;
import infra.service.remoting.Payload;
import infra.service.remoting.RemotingOperations;
import infra.util.Assert;
import reactor.core.Exceptions;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;

/**
 * Owns the lifecycle of one remoting call. Responses are decoded and released
 * on the receiving thread. Listener notifications are serialized across threads
 * and reentrant calls; only decoded values can be queued for a listener.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
abstract class RemotingClientInvocation implements ClientInvocation {

  final ServiceInterfaceMethod method;

  private final RemotingOperationsProvider operationsProvider;

  private final ResponseDeserializer decoder;

  private volatile Listener listener;

  private volatile boolean terminal;

  private volatile boolean closed;

  private boolean dispatching;

  private @Nullable ArrayDeque<Runnable> callbacks;

  private final BaseSubscriber<Payload> output = new BaseSubscriber<>() {

    @Override
    protected void hookOnSubscribe(Subscription subscription) {
      // Inbound demand is granted through the invocation handle.
    }

    @Override
    protected void hookOnNext(Payload payload) {
      Object value;
      try {
        value = decoder.deserialize(method, payload.data());
      }
      finally {
        payload.release();
      }
      if (value == null) {
        request(1);
      }
      else {
        dispatch(() -> {
          if (!terminal) {
            listener.onMessage(value);
          }
        });
      }
    }

    @Override
    protected void hookOnError(Throwable error) {
      dispatch(() -> finish(error, false));
    }

    @Override
    protected void hookOnComplete() {
      dispatch(() -> finish(null, false));
    }
  };

  RemotingClientInvocation(ClientRequest request, RemotingOperationsProvider operationsProvider,
          ResponseDeserializer decoder) {
    this.method = request.getServiceMethod();
    this.operationsProvider = operationsProvider;
    this.decoder = decoder;
  }

  @Override
  public final void start(Listener listener, Metadata metadata) {
    Assert.notNull(listener, "listener is required");
    Assert.notNull(metadata, "metadata is required");
    boolean cancelled;
    synchronized (this) {
      Assert.state(this.listener == null, "Invocation already started");
      cancelled = terminal;
      this.listener = listener;
    }
    if (cancelled) {
      listener.onCancel();
      return;
    }
    Metadata snapshot = metadata.snapshot();
    boolean initiallyReady = canSend();
    Flux.defer(() -> responses(operationsProvider.getRemotingOperations(method), snapshot))
            .doOnDiscard(Payload.class, Payload::release)
            .subscribe(output);
    if (initiallyReady) {
      ready();
    }
  }

  abstract Flux<Payload> responses(RemotingOperations operations, Metadata metadata);

  abstract boolean canSend();

  abstract void send(Object message);

  abstract void closeInput();

  final void ready() {
    dispatch(() -> {
      if (isReady()) {
        listener.onReady();
      }
    });
  }

  @Override
  public final boolean isReady() {
    return listener != null && !isClosed() && canSend();
  }

  final boolean isClosed() {
    return closed || terminal;
  }

  @Override
  public final void sendMessage(Object message) {
    Assert.notNull(message, "message is required");
    Assert.state(isReady(), "Invocation is not ready to send");
    send(message);
  }

  @Override
  public final void request(long n) {
    Assert.state(listener != null, "Invocation not started");
    if (terminal) {
      return;
    }
    if (n <= 0) {
      finish(new IllegalArgumentException("Inbound demand must be positive"), false);
      return;
    }
    output.request(n);
  }

  @Override
  public final void halfClose() {
    Assert.state(listener != null, "Invocation not started");
    if (!isClosed()) {
      closed = true;
      dispatch(this::closeInput);
    }
  }

  @Override
  public final void cancel() {
    finish(null, true);
  }

  private void finish(@Nullable Throwable error, boolean cancel) {
    synchronized (this) {
      if (terminal) {
        return;
      }
      terminal = true;
      if (listener == null) {
        return;
      }
    }
    output.cancel();
    dispatch(() -> {
      if (!closed) {
        closeInput();
      }
      if (cancel) {
        listener.onCancel();
      }
      else if (error != null) {
        listener.onError(error);
      }
      else {
        listener.onComplete();
      }
    });
  }

  final boolean isTerminated() {
    return terminal;
  }

  // Reentrant and concurrent producers only enqueue work. Never hold the
  // monitor while calling the transport, a listener, or an application publisher.
  final void dispatch(Runnable action) {
    synchronized (this) {
      if (dispatching) {
        if (callbacks == null) {
          callbacks = new ArrayDeque<>();
        }
        callbacks.addLast(action);
        return;
      }
      dispatching = true;
    }
    for (;;) {
      try {
        action.run();
      }
      catch (Throwable error) {
        Exceptions.throwIfFatal(error);
        finish(error, false);
      }
      synchronized (this) {
        if (callbacks == null || callbacks.isEmpty()) {
          dispatching = false;
          return;
        }
        action = callbacks.removeFirst();
      }
    }
  }
}
