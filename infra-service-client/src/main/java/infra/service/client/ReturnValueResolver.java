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

import infra.service.api.InvocationResult;
import infra.service.api.InvocationType;

import org.jspecify.annotations.Nullable;

/**
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/9 14:17
 */
public interface ReturnValueResolver {

  boolean supportsMethod(ServiceInterfaceMethod method);

  InvocationType getInvocationType(ServiceInterfaceMethod method);

  @Nullable
  Object resolve(ServiceInterfaceMethod method, InvocationResult result) throws Throwable;

  boolean isBlocking();
}
