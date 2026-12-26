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

import org.reactivestreams.Publisher;
import org.reactivestreams.Subscription;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

import infra.service.api.InvocationType;
import infra.service.api.StreamingInvocationResult;
import infra.util.concurrent.Future;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;
import reactor.core.publisher.Operators;

/**
 * Establishes one invocation subscription before returning, without granting
 * response demand until the single data consumer requests it. Only terminal
 * notifications can precede attachment; no response queue is needed.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/10/8
 */
final class StartedStreamingResult implements StreamingInvocationResult, CoreSubscriber<Object> {

  private final StreamingInvocationResult source;

  private final Operators.DeferredSubscription upstream = new Operators.DeferredSubscription();

  private final CompletableFuture<FluxSink<Object>> consumer = new CompletableFuture<>();

  private final Publisher<Object> values = Flux.create(this::attach, FluxSink.OverflowStrategy.ERROR);

  StartedStreamingResult(StreamingInvocationResult source) {
    this.source = source;
    source.completion().onCompleted(future -> {
      if (future.isCancelled()) {
        upstream.cancel();
        onError(new CancellationException("Client invocation cancelled"));
      }
    });
    source.values().subscribe(this);
  }

  private void attach(FluxSink<Object> sink) {
    if (!consumer.complete(sink)) {
      sink.error(new IllegalStateException("Only one stream subscription allowed"));
      return;
    }
    sink.onCancel(this::cancel);
    sink.onRequest(upstream::request);
  }

  @Override
  public void onSubscribe(Subscription subscription) {
    upstream.set(subscription);
  }

  @Override
  public void onNext(Object value) {
    // Only the attached consumer can request data.
    consumer.getNow(null).next(value);
  }

  @Override
  public void onError(Throwable error) {
    consumer.thenAccept(sink -> {
      if (!sink.isCancelled()) {
        sink.error(error);
      }
    });
  }

  @Override
  public void onComplete() {
    consumer.thenAccept(FluxSink::complete);
  }

  @Override
  public InvocationType getType() {
    return source.getType();
  }

  @Override
  public Future<Void> completion() {
    return source.completion();
  }

  @Override
  public void start() {
    // Invocation setup has already started.
  }

  @Override
  public boolean cancel() {
    return source.cancel();
  }

  @Override
  public Publisher<Object> values() {
    return values;
  }
}
