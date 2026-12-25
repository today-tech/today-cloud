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

package infra.service.config;

import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

import infra.util.Assert;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2023/11/14 21:43
 */
public class DynamicProperty<T> implements Supplier<T> {

  private T value;

  @Nullable
  @Override
  public T get() {
    return value;
  }

  public T obtain() {
    T value = get();
    Assert.state(value != null, "Value not set");
    return value;
  }

  private void update(T value) {
    this.value = value;
  }

}
