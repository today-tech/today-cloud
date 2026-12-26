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

package infra.service.remoting.core;

/** Handler which enables async lease permits issuing */
interface LeasePermitHandler {

  /**
   * Called by {@link RequesterLeaseTracker} when there is an available lease
   *
   * @return {@code true} to indicate that lease permit was consumed successfully
   */
  boolean handlePermit();

  /**
   * Called by {@link RequesterLeaseTracker} when there are no lease permit available at the moment
   * and the list of awaiting {@link LeasePermitHandler} reached the configured limit
   *
   * @param t associated lease permit rejection exception
   */
  void handlePermitError(Throwable t);
}
