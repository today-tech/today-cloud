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

package infra.service.micrometer.provider;

import org.reactivestreams.Publisher;

import infra.service.api.InvocationResult;
import infra.service.api.InvocationType;
import infra.service.api.SingleInvocationResult;
import infra.service.api.StreamingInvocationResult;
import infra.util.concurrent.Future;
import io.micrometer.observation.Observation;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import reactor.core.publisher.Flux;

/**
 * Reopens the provider scope when the deferred method is actually invoked.
 * The delegate owns all futures, demand and cancellation. No scope is held
 * across asynchronous signals or closed on a different thread.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
class ScopedInvocationResult implements InvocationResult {

  private final InvocationResult delegate;

  private final Observation observation;

  private ScopedInvocationResult(InvocationResult delegate, Observation observation) {
    this.delegate = delegate;
    this.observation = observation;
  }

  static InvocationResult wrap(InvocationResult result, Observation observation) {
    if (result instanceof SingleInvocationResult single) {
      return new Single(single, observation);
    }
    if (result instanceof StreamingInvocationResult stream) {
      return new Stream(stream, observation);
    }
    return new ScopedInvocationResult(result, observation);
  }

  @Override
  public InvocationType getType() {
    return delegate.getType();
  }

  @Override
  public Future<Void> completion() {
    return delegate.completion();
  }

  @Override
  public void start() {
    if (!delegate.completion().isDone()) {
      observation.scoped(delegate::start);
    }
  }

  @Override
  public boolean cancel() {
    return delegate.cancel();
  }

  /**
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  private static final class Single extends ScopedInvocationResult implements SingleInvocationResult {

    private final SingleInvocationResult single;

    Single(SingleInvocationResult single, Observation observation) {
      super(single, observation);
      this.single = single;
    }

    @Override
    public Future<Object> value() {
      return single.value();
    }
  }

  /**
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  private static final class Stream extends ScopedInvocationResult implements StreamingInvocationResult {

    private final Publisher<Object> values;

    Stream(StreamingInvocationResult stream, Observation observation) {
      super(stream, observation);
      var source = Flux.from(stream.values())
              .contextWrite(context -> context.put(ObservationThreadLocalAccessor.KEY, observation));
      values = subscriber -> observation.scoped(() -> source.subscribe(subscriber));
    }

    @Override
    public Publisher<Object> values() {
      return values;
    }
  }
}
