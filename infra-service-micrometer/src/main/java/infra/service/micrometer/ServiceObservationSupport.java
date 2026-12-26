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

package infra.service.micrometer;

import org.jspecify.annotations.Nullable;

import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

import infra.service.api.InvocationResult;
import infra.util.Assert;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import static infra.service.micrometer.ServiceObservationDocumentation.Keys.OUTCOME;

/**
 * Shared observation lifecycle. Scopes are lexical and thread-bound, while the
 * observation follows the original completion future, including cancellation.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
public abstract class ServiceObservationSupport {

  protected final ObservationRegistry registry;

  protected ServiceObservationSupport(ObservationRegistry registry) {
    Assert.notNull(registry, "registry is required");
    this.registry = registry;
  }

  protected final InvocationResult observe(Observation observation, Callable<InvocationResult> proceed) throws Exception {
    if (observation.isNoop()) {
      return proceed.call();
    }
    observation.start();
    InvocationResult result;
    try (var scope = observation.openScope()) {
      result = proceed.call();
    }
    catch (Exception | Error error) {
      stop(observation, error, false);
      throw error;
    }
    result.completion().onCompleted(future -> stop(observation, future.getCause(), future.isCancelled()));
    return result;
  }

  protected boolean isTimeout(Throwable error) {
    return error instanceof TimeoutException;
  }

  private void stop(Observation observation, @Nullable Throwable error, boolean cancelled) {
    try {
      if (cancelled || error instanceof CancellationException) {
        observation.lowCardinalityKeyValue(OUTCOME.withValue("CANCELLED"));
      }
      else if (error != null) {
        observation.lowCardinalityKeyValue(OUTCOME.withValue(isTimeout(error) ? "TIMEOUT" : "ERROR"));
        observation.error(error);
      }
      else {
        observation.lowCardinalityKeyValue(OUTCOME.withValue("SUCCESS"));
      }
    }
    finally {
      observation.stop();
    }
  }
}
