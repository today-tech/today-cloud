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

import org.junit.jupiter.api.Test;

import infra.service.client.ClientInterceptor;
import infra.service.micrometer.client.ObservationClientInterceptor;
import infra.service.micrometer.provider.ObservationServiceInterceptor;
import infra.service.provider.ServiceInterceptor;
import infra.test.context.FilteredClassLoader;
import infra.test.context.runner.ApplicationContextRunner;
import infra.test.context.runner.AutoConfigurations;
import io.micrometer.observation.ObservationRegistry;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies opt-in through a registry, optional endpoints and application overrides.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
class ServiceObservationAutoConfigurationTests {

  private final ApplicationContextRunner runner = new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(ServiceObservationAutoConfiguration.class));

  @Test
  void backsOffWithoutARegistryOrWhenDisabled() {
    runner.run(context -> assertThat(context).hasNotFailed()
            .doesNotHaveBean(ClientInterceptor.class).doesNotHaveBean(ServiceInterceptor.class));
    withRegistry().withBean("secondRegistry", ObservationRegistry.class, ObservationRegistry::create)
            .run(context -> assertThat(context).hasNotFailed()
                    .doesNotHaveBean(ClientInterceptor.class).doesNotHaveBean(ServiceInterceptor.class));
    withRegistry().withPropertyValues("infra.service.observation.enabled=false")
            .run(context -> assertThat(context).hasNotFailed()
                    .doesNotHaveBean(ClientInterceptor.class).doesNotHaveBean(ServiceInterceptor.class));
  }

  @Test
  void enablesBothEndpointsAndAllowsIndependentSwitches() {
    withRegistry().run(context -> assertThat(context).hasNotFailed()
            .hasSingleBean(ObservationClientInterceptor.class).hasSingleBean(ObservationServiceInterceptor.class));
    withRegistry().withPropertyValues("infra.service.observation.client.enabled=false")
            .run(context -> assertThat(context).hasNotFailed()
                    .doesNotHaveBean(ClientInterceptor.class).hasSingleBean(ServiceInterceptor.class));
    withRegistry().withPropertyValues("infra.service.observation.provider.enabled=false")
            .run(context -> assertThat(context).hasNotFailed()
                    .hasSingleBean(ClientInterceptor.class).doesNotHaveBean(ServiceInterceptor.class));
  }

  @Test
  void endpointsCanBeAbsentIndependently() {
    withRegistry().withClassLoader(new FilteredClassLoader(ServiceInterceptor.class))
            .run(context -> assertThat(context).hasNotFailed()
                    .hasSingleBean(ClientInterceptor.class).doesNotHaveBean(ServiceInterceptor.class));
    // The test classpath still contributes the client's META-INF/infra.strategies.
    withRegistry().withClassLoader(new FilteredClassLoader(ClientInterceptor.class))
            .run(context -> assertThat(context).hasNotFailed()
                    .hasSingleBean(ServiceInterceptor.class).doesNotHaveBean(ClientInterceptor.class));
  }

  @Test
  void keepsUserInterceptorsWithoutAddingDuplicates() {
    var client = new ObservationClientInterceptor(ObservationRegistry.NOOP);
    var provider = new ObservationServiceInterceptor(ObservationRegistry.NOOP);
    withRegistry().withBean(ObservationClientInterceptor.class, () -> client)
            .withBean(ObservationServiceInterceptor.class, () -> provider).run(context -> {
              assertThat(context.getBean(ClientInterceptor.class)).isSameAs(client);
              assertThat(context.getBean(ServiceInterceptor.class)).isSameAs(provider);
            });
  }

  private ApplicationContextRunner withRegistry() {
    return runner.withBean(ObservationRegistry.class, ObservationRegistry::create);
  }
}
