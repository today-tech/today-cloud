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

package infra.service.discovery;

import java.util.List;

import infra.core.Ordered;
import infra.lang.Descriptive;
import infra.service.core.ServiceInstance;

/**
 * Represents read operations commonly available to discovery
 * services such as Netflix Eureka or consul.io.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0
 */
public interface DiscoveryClient extends Descriptive, Ordered {

  /**
   * Default order of the discovery client.
   */
  int DEFAULT_ORDER = 0;

  /**
   * A human-readable description of the implementation.
   *
   * @return The description.
   */
  @Override
  String getDescription();

  /**
   * Gets all ServiceInstances associated with a particular serviceId.
   *
   * @param serviceId The serviceId to query.
   * @return A List of ServiceInstance.
   */
  List<ServiceInstance> getInstances(String serviceId);

  /**
   * @return All known service IDs.
   */
  List<String> getServices();

  /**
   * Can be used to verify the client is valid and able to make calls.
   * <p>
   * A successful invocation with no exception thrown implies the client is able to make
   * calls.
   * <p>
   * The default implementation simply calls {@link #getServices()} - client
   * implementations can override with a lighter weight operation if they choose to.
   */
  default void probe() {
    getServices();
  }

  /**
   * Default implementation for getting order of discovery clients.
   *
   * @return order
   */
  @Override
  default int getOrder() {
    return DEFAULT_ORDER;
  }

}
