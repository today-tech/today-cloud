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

package infra.service.micrometer.client;

import infra.service.api.Metadata;
import infra.service.client.ClientRequest;
import io.micrometer.observation.transport.Kind;
import io.micrometer.observation.transport.SenderContext;

/**
 * Per-call sender context. Propagation replaces stale fields of the same name
 * while preserving unrelated business metadata and local attributes.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
public final class ClientObservationContext extends SenderContext<Metadata> {

  private final ClientRequest request;

  public ClientObservationContext(ClientRequest request) {
    super(Metadata::set, Kind.CLIENT);
    this.request = request;
    setCarrier(request.getMetadata());
    setRemoteServiceName(request.getServiceId());
  }

  public ClientRequest getRequest() {
    return request;
  }
}
