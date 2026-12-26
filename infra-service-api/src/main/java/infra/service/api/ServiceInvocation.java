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

package infra.service.api;

/**
 * Message operations shared by invocation endpoints. Implementations own wire
 * encoding and buffers; application messages must not be mutated after sending.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/10/8
 */
public interface ServiceInvocation {

  /**
   * Accept an outbound non-null message, without acknowledging remote delivery.
   * Sending and outbound closure must be serialized by the caller. Check
   * {@link #isReady()} before each send, including the first one.
   *
   * @throws IllegalStateException if the invocation cannot accept a message
   */
  void sendMessage(Object message);

  /**
   * Add positive inbound demand; terminal events are not demand-controlled.
   */
  void request(long n);

  /**
   * Return a transient indication that another outbound message can be accepted.
   */
  boolean isReady();

  /**
   * Serialized inbound notifications, not bound to a fixed thread. Callbacks
   * must return promptly; message and readiness callback failures terminate the
   * invocation. A callback may call back into the invocation.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/10/8
   */
  interface Listener {

    /**
     * Receive a decoded non-null message within inbound demand.
     */
    void onMessage(Object message);

    /**
     * Notify that sending may proceed. Recheck readiness before each send.
     */
    default void onReady() {
    }
  }
}
