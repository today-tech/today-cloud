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

package infra.service.micrometer;

import org.jspecify.annotations.Nullable;

import infra.service.api.InvocationType;
import infra.service.api.ServiceMethod;
import infra.service.micrometer.client.DefaultClientObservationConvention;
import infra.service.micrometer.provider.DefaultProviderObservationConvention;
import io.micrometer.common.KeyValues;
import io.micrometer.common.docs.KeyName;
import io.micrometer.observation.ObservationConvention;
import io.micrometer.observation.docs.ObservationDocumentation;

/**
 * Service-level observations and their bounded metric dimensions. The outcome
 * is added at termination; in-flight timers only see the method dimensions.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
public enum ServiceObservationDocumentation implements ObservationDocumentation {

  CLIENT_REQUESTS,

  PROVIDER_REQUESTS;

  @Override
  public Class<? extends ObservationConvention<?>> getDefaultConvention() {
    return this == CLIENT_REQUESTS ? DefaultClientObservationConvention.class : DefaultProviderObservationConvention.class;
  }

  @Override
  public KeyName[] getLowCardinalityKeyNames() {
    return Keys.values();
  }

  public static String contextualName(ServiceMethod method) {
    return method.getServiceInterface().getSimpleName() + "/" + method.getMethod().getName();
  }

  public static KeyValues methodTags(ServiceMethod method, @Nullable InvocationType type) {
    return KeyValues.of(Keys.SYSTEM.withValue("infra"), Keys.SERVICE_ID.withValue(method.getServiceId()),
            Keys.SERVICE.withValue(method.getServiceInterface().getName()),
            Keys.METHOD.withValue(method.getMethod().getName()),
            Keys.TYPE.withValue(type != null ? type.name() : "UNKNOWN"));
  }

  /**
   * Stable dimensions shared by client and provider observations.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  public enum Keys implements KeyName {

    SYSTEM("rpc.system"), SERVICE_ID("service.id"), SERVICE("rpc.service"),
    METHOD("rpc.method"), TYPE("rpc.type"), OUTCOME("rpc.outcome");

    private final String key;

    Keys(String key) {
      this.key = key;
    }

    @Override
    public String asString() {
      return key;
    }
  }
}
