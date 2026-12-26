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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import infra.service.api.InvocationResults;
import infra.service.api.ServiceMetadata;
import infra.service.client.DefaultClientRequest;
import infra.service.client.DefaultServiceInterfaceMetadataProvider;
import infra.service.client.ServiceTimeoutException;
import infra.service.micrometer.client.ObservationClientInterceptor;
import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies lifecycle and metric tags through the public client interceptor.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
class ClientObservationTests {

  private final ObservationRegistry registry = ObservationRegistry.create();

  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

  private final ObservationClientInterceptor interceptor = new ObservationClientInterceptor(registry);

  ClientObservationTests() {
    registry.observationConfig().observationHandler(DefaultMeterObservationHandler.builder(meters)
            .includeActiveObservationLongTaskTimer(true).build());
  }

  @AfterEach
  void closeMeters() {
    meters.close();
  }

  @Test
  void observationDoesNotStartOrResubscribeToAResult() throws Exception {
    var calls = new AtomicInteger();
    var result = InvocationResults.single(Mono.fromSupplier(calls::incrementAndGet));
    var request = request();
    request.getMetadata().add("authorization", "private").add("tenant-id", "shop-1");
    var observed = interceptor.intercept(request, candidate -> {
      assertThat(registry.getCurrentObservation()).isNotNull();
      return result;
    });
    assertThat(observed).isSameAs(result);
    assertThat(registry.getCurrentObservation()).isNull();
    assertThat(calls).hasValue(0);
    var active = meters.get("infra.service.client.requests.active").longTaskTimer();
    assertThat(active.activeTasks()).isOne();
    observed.start();
    observed.start();
    assertThat(calls).hasValue(1);
    assertThat(active.activeTasks()).isZero();
    var timer = meters.get("infra.service.client.requests").tags("rpc.system", "infra",
            "service.id", "greetings", "rpc.service", Greeting.class.getName(), "rpc.method", "hello",
            "rpc.type", "REQUEST_RESPONSE", "rpc.outcome", "SUCCESS").timer();
    assertThat(timer.count()).isOne();
    assertThat(timer.getId().getTags().toString()).doesNotContain("shop-1", "private");
  }

  @Test
  void synchronousFailureRestoresTheCallerAndReportsTheOriginalError() {
    var failure = new IllegalArgumentException("invalid argument");
    var parent = Observation.start("caller", registry);
    try (var scope = parent.openScope()) {
      assertThatThrownBy(() -> interceptor.intercept(request(), candidate -> {
        throw failure;
      })).isSameAs(failure);
      assertThat(registry.getCurrentObservation()).isSameAs(parent);
      assertOutcome("ERROR", "IllegalArgumentException");
    }
    finally {
      parent.stop();
    }
  }

  @Test
  void delayedClientDeadlineEndsTheObservationOnlyWhenTheResultFails() throws Exception {
    var sink = Sinks.one();
    var result = interceptor.intercept(request(), candidate -> InvocationResults.single(sink.asMono()));
    result.start();
    assertThat(meters.find("infra.service.client.requests").timer()).isNull();
    var timeout = new ServiceTimeoutException("deadline exceeded", new TimeoutException());
    assertThat(sink.tryEmitError(timeout)).isEqualTo(Sinks.EmitResult.OK);
    assertThat(result.getException()).isSameAs(timeout);
    assertOutcome("TIMEOUT", "ServiceTimeoutException");
  }

  @Test
  void cancellationBeforeStartClosesTheTimerWithoutRecordingAnError() throws Exception {
    var result = interceptor.intercept(request(), candidate -> InvocationResults.single(Mono.never()));
    assertThat(result.completion().cancel()).isTrue();
    result.start();
    result.cancel();
    assertOutcome("CANCELLED", "none");
  }

  @Test
  void disabledObservationLeavesTheResultAndCarrierUntouched() throws Exception {
    registry.observationConfig().observationPredicate((name, context) -> false);
    var request = request();
    request.getMetadata().add("traceparent", "existing");
    var cached = InvocationResults.success("cached");
    cached.start();
    assertThat(interceptor.intercept(request, candidate -> cached)).isSameAs(cached);
    assertThat(request.getMetadata().get("traceparent")).isEqualTo("existing");
    assertThat(meters.getMeters()).isEmpty();
  }

  private void assertOutcome(String outcome, String error) {
    assertThat(meters.get("infra.service.client.requests").tags("rpc.outcome", outcome, "error", error)
            .timer().count()).isOne();
    assertThat(meters.get("infra.service.client.requests.active").longTaskTimer().activeTasks()).isZero();
  }

  private DefaultClientRequest request() {
    var methods = new DefaultServiceInterfaceMetadataProvider(
            type -> new ServiceMetadata("greetings", "1", List.of(type.getName())), List.of());
    return new DefaultClientRequest(methods.getMetadata(Greeting.class).getServiceMethods().get(0), new Object[0]);
  }

  /**
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  interface Greeting {

    String hello();
  }
}
