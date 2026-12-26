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

import org.jspecify.annotations.Nullable;

import infra.core.Ordered;
import infra.core.annotation.Order;
import infra.service.api.InvocationResult;
import infra.service.micrometer.ServiceObservationDocumentation;
import infra.service.micrometer.ServiceObservationSupport;
import infra.service.provider.InterceptorChain;
import infra.service.provider.RemoteRequest;
import infra.service.provider.ServiceInterceptor;
import io.micrometer.observation.ObservationRegistry;

/**
 * Observes service execution after request decoding and before response encoding.
 * Receiver handlers extract the remote parent from the request metadata.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ObservationServiceInterceptor extends ServiceObservationSupport implements ServiceInterceptor {

  private static final ProviderObservationConvention DEFAULT = new DefaultProviderObservationConvention();

  private final @Nullable ProviderObservationConvention convention;

  public ObservationServiceInterceptor(ObservationRegistry registry) {
    this(registry, null);
  }

  public ObservationServiceInterceptor(ObservationRegistry registry, @Nullable ProviderObservationConvention convention) {
    super(registry);
    this.convention = convention;
  }

  @Override
  public InvocationResult intercept(RemoteRequest request, InterceptorChain chain) throws Exception {
    var observation = ServiceObservationDocumentation.PROVIDER_REQUESTS.observation(
            convention, DEFAULT, () -> new ProviderObservationContext(request), registry);
    InvocationResult result = observe(observation, () -> chain.proceed(request));
    return observation.isNoop() ? result : ScopedInvocationResult.wrap(result, observation);
  }
}
