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

package infra.service.samples.registry.simple.server;

import org.jspecify.annotations.Nullable;

import java.io.Serial;

import infra.service.core.ServiceException;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2021/7/9 22:40
 */
public class ServiceNotFoundException extends ServiceException {

  @Serial
  private static final long serialVersionUID = 1L;

  /**
   * Constructs a ServiceNotFoundException
   */
  public ServiceNotFoundException() {
    super();
  }

  /**
   * Constructs a ServiceNotFoundException
   *
   * @param name service name
   */
  public ServiceNotFoundException(String name) {
    this(name, null);
  }

  /**
   * Constructs a ServiceNotFoundException
   *
   * @param serviceInterface service
   */
  public ServiceNotFoundException(Class<?> serviceInterface) {
    super(serviceInterface.getName());
  }

  public ServiceNotFoundException(@Nullable Throwable cause) {
    super(cause);
  }

  public ServiceNotFoundException(String name, @Nullable Throwable cause) {
    super("Cannot found a service: '" + name + "'", cause);
  }

}
