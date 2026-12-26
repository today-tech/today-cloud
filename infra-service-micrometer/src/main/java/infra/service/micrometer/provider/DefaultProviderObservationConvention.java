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

import infra.service.micrometer.ServiceObservationDocumentation;
import io.micrometer.common.KeyValues;

/**
 * Tags the exported method and the actual inbound interaction type.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
public class DefaultProviderObservationConvention implements ProviderObservationConvention {

  @Override
  public String getContextualName(ProviderObservationContext context) {
    return ServiceObservationDocumentation.contextualName(context.getRequest().getMethod());
  }

  @Override
  public KeyValues getLowCardinalityKeyValues(ProviderObservationContext context) {
    var request = context.getRequest();
    return ServiceObservationDocumentation.methodTags(request.getMethod(), request.getInvocationType());
  }
}
