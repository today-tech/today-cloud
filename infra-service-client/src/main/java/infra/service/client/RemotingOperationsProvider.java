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

import infra.service.api.ServiceMethod;
import infra.service.remoting.RemotingOperations;

/**
 * Provider for obtaining {@link RemotingOperations} instances based on a given service method.
 * <p>
 * This interface defines a contract for retrieving remote operation handlers dynamically
 * according to the specified {@link ServiceMethod}. Implementations are responsible for
 * returning the appropriate remoting operations capable of handling the requested service.
 * </p>
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/10 22:10
 */
public interface RemotingOperationsProvider {

  /**
   * Retrieves the {@link RemotingOperations} instance associated with the given service method.
   *
   * @param serviceMethod the specific service method to obtain remoting operations for
   * @return the corresponding {@link RemotingOperations} instance; must not be null
   */
  RemotingOperations getRemotingOperations(ServiceMethod serviceMethod);

}
