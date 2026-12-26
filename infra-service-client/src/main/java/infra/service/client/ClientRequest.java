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

import infra.service.api.InvocationType;
import infra.service.api.Metadata;
import infra.service.api.ServiceMetadata;
import infra.core.AttributeAccessor;

/**
 * Logical client request before wire encoding. Holds method information,
 * arguments, wire metadata and local attributes. Creating this context does not
 * imply that the request has been sent.
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/9 10:12
 */
public interface ClientRequest extends AttributeAccessor {

  /**
   * Return explicitly transmitted metadata, separate from local attributes.
   */
  Metadata getMetadata();

  /**
   * Service ID
   */
  String getServiceId();

  /**
   * Service metadata
   */
  ServiceMetadata getServiceMetadata();

  /**
   * service method metadata
   */
  ServiceInterfaceMethod getServiceMethod();

  /**
   * Get the arguments as an array object. It is possible to change element values
   * within this array to change the arguments.
   *
   * @return the argument of the invocation
   */
  Object[] getArguments();

  InvocationType getType();

}
