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

package infra.service.micrometer.config;

import infra.beans.factory.ObjectProvider;
import infra.context.annotation.Configuration;
import infra.context.annotation.config.AutoConfigureOrder;
import infra.context.annotation.config.DisableDIAutoConfiguration;
import infra.context.condition.ConditionalOnBooleanProperty;
import infra.context.condition.ConditionalOnClass;
import infra.context.condition.ConditionalOnMissingBean;
import infra.context.condition.ConditionalOnSingleCandidate;
import infra.core.Ordered;
import infra.service.client.ClientInterceptor;
import infra.service.micrometer.client.ClientObservationConvention;
import infra.service.micrometer.client.ObservationClientInterceptor;
import infra.service.micrometer.provider.ObservationServiceInterceptor;
import infra.service.micrometer.provider.ProviderObservationConvention;
import infra.service.provider.ServiceInterceptor;
import infra.stereotype.Component;
import io.micrometer.observation.ObservationRegistry;

/**
 * Contributes RPC interceptors to the endpoints present in the application.
 * Registry configuration, handlers and exporters remain application-owned.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
@DisableDIAutoConfiguration
@AutoConfigureOrder(Ordered.LOWEST_PRECEDENCE)
@ConditionalOnSingleCandidate(ObservationRegistry.class)
@ConditionalOnBooleanProperty(name = "infra.service.observation.enabled", matchIfMissing = true)
public final class ServiceObservationAutoConfiguration {

  /**
   * Isolates client types so a provider can run without the client module.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(ClientInterceptor.class)
  @ConditionalOnBooleanProperty(name = "infra.service.observation.client.enabled", matchIfMissing = true)
  static class ClientConfiguration {

    @Component
    @ConditionalOnMissingBean
    static ObservationClientInterceptor observationClientInterceptor(ObservationRegistry registry,
            ObjectProvider<ClientObservationConvention> convention) {
      return new ObservationClientInterceptor(registry, convention.getIfAvailable());
    }
  }

  /**
   * Isolates provider types so a client can run without the provider module.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(ServiceInterceptor.class)
  @ConditionalOnBooleanProperty(name = "infra.service.observation.provider.enabled", matchIfMissing = true)
  static class ProviderConfiguration {

    @Component
    @ConditionalOnMissingBean
    static ObservationServiceInterceptor observationServiceInterceptor(ObservationRegistry registry,
            ObjectProvider<ProviderObservationConvention> convention) {
      return new ObservationServiceInterceptor(registry, convention.getIfAvailable());
    }
  }
}
