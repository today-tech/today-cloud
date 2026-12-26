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
import infra.util.Assert;

/**
 * Complete delegation base for call decorators.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/10/8
 */
public class ForwardingClientInvocation implements ClientInvocation {

  protected final ClientInvocation delegate;

  public ForwardingClientInvocation(ClientInvocation delegate) {
    Assert.notNull(delegate, "delegate is required");
    this.delegate = delegate;
  }

  @Override
  public void start(Listener listener, Metadata metadata) {
    delegate.start(listener, metadata);
  }

  @Override
  public void sendMessage(Object message) {
    delegate.sendMessage(message);
  }

  @Override
  public void request(long n) {
    delegate.request(n);
  }

  @Override
  public boolean isReady() {
    return delegate.isReady();
  }

  @Override
  public void halfClose() {
    delegate.halfClose();
  }

  @Override
  public void cancel() {
    delegate.cancel();
  }

  /**
   * Complete delegation base for inbound event decorators.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/10/8
   */
  public static class ForwardingListener implements Listener {

    protected final Listener delegate;

    public ForwardingListener(Listener delegate) {
      Assert.notNull(delegate, "delegate is required");
      this.delegate = delegate;
    }

    @Override
    public void onMessage(Object message) {
      delegate.onMessage(message);
    }

    @Override
    public void onReady() {
      delegate.onReady();
    }

    @Override
    public void onComplete() {
      delegate.onComplete();
    }

    @Override
    public void onError(Throwable error) {
      delegate.onError(error);
    }

    @Override
    public void onCancel() {
      delegate.onCancel();
    }
  }
}
