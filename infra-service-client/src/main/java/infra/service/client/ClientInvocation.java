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

import infra.service.api.Metadata;
import infra.service.api.ServiceInvocation;

/**
 * One client exchange, created before execution and started exactly once.
 * Ordinary requests send one argument array; duplex requests send input elements.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/10/8
 */
public interface ClientInvocation extends ServiceInvocation {

  /**
   * Bind the listener and start once, taking an independent metadata snapshot.
   * Callbacks may occur before return. An invocation cancelled before start only
   * notifies cancellation when started, without establishing transport work.
   * Sending may become ready asynchronously, even for a single request.
   */
  void start(Listener listener, Metadata metadata);

  /**
   * End request sending after accepted messages; receiving remains open.
   * Repeated closure is harmless, and sending after closure is rejected.
   */
  void halfClose();

  /**
   * Cancel idempotently. In-flight messages may race with cancellation. No
   * business rollback is implied. Cancellation produces one terminal notification.
   */
  void cancel();

  /**
   * Client notifications. Completion, error and cancellation are mutually exclusive.
   * Terminal callback implementations must not throw.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/10/8
   */
  interface Listener extends ServiceInvocation.Listener {

    /**
     * Receive successful termination, or local send completion for fire-and-forget.
     */
    void onComplete();

    /**
     * Receive failed termination.
     */
    void onError(Throwable error);

    /**
     * Receive cancelled termination.
     */
    void onCancel();
  }
}
