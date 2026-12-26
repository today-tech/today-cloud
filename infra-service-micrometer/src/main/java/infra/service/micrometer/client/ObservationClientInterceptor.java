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

package infra.service.micrometer.client;

import org.jspecify.annotations.Nullable;

import infra.core.Ordered;
import infra.core.annotation.Order;
import infra.service.api.InvocationResult;
import infra.service.client.ClientInterceptor;
import infra.service.client.ClientRequest;
import infra.service.client.InterceptorChain;
import infra.service.client.ServiceTimeoutException;
import infra.service.micrometer.ServiceObservationDocumentation;
import infra.service.micrometer.ServiceObservationSupport;
import io.micrometer.observation.ObservationRegistry;

/**
 * Observes one logical method call, including short circuits. Sender handlers
 * inject propagation fields before the invocation takes its metadata snapshot.
 * Observing the result neither starts the call nor subscribes to a stream.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ObservationClientInterceptor extends ServiceObservationSupport implements ClientInterceptor {

  private static final ClientObservationConvention DEFAULT = new DefaultClientObservationConvention();

  private final @Nullable ClientObservationConvention convention;

  public ObservationClientInterceptor(ObservationRegistry registry) {
    this(registry, null);
  }

  public ObservationClientInterceptor(ObservationRegistry registry, @Nullable ClientObservationConvention convention) {
    super(registry);
    this.convention = convention;
  }

  @Override
  public InvocationResult intercept(ClientRequest request, InterceptorChain chain) throws Exception {
    var observation = ServiceObservationDocumentation.CLIENT_REQUESTS.observation(
            convention, DEFAULT, () -> new ClientObservationContext(request), registry);
    return observe(observation, () -> chain.proceed(request));
  }

  @Override
  protected boolean isTimeout(Throwable error) {
    return error instanceof ServiceTimeoutException || super.isTimeout(error);
  }
}
