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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import infra.context.support.GenericApplicationContext;
import infra.service.api.InvocationType;
import infra.service.api.Metadata;
import infra.service.api.ServiceMetadata;
import infra.service.api.ServiceMetadataProvider;
import infra.service.api.codec.ArgumentSerialization;
import infra.service.api.codec.ThrowableSerialization;
import infra.service.api.codec.support.SerializableReturnValueSerialization;
import infra.service.api.codec.support.SimpleValueArgumentSerialization;
import infra.service.client.ClientInterceptor;
import infra.service.client.ClientInvocations;
import infra.service.client.DefaultClientRequest;
import infra.service.client.DefaultServiceInterfaceMetadataProvider;
import infra.service.client.DefaultServiceProxyFactory;
import infra.service.client.RemotingClientInvocationChannel;
import infra.service.client.ServiceMethodInvoker;
import infra.service.client.codec.RequestSerializer;
import infra.service.client.codec.ResponseDeserializer;
import infra.service.micrometer.client.ObservationClientInterceptor;
import infra.service.micrometer.provider.ObservationServiceInterceptor;
import infra.service.provider.DefaultServiceRequestExecutor;
import infra.service.provider.LocalServiceHolder;
import infra.service.provider.RequestDeserializer;
import infra.service.provider.ResponseSerializer;
import infra.service.provider.ServiceChannelHandler;
import infra.service.provider.ServiceInterceptor;
import infra.service.remoting.ChannelAcceptor;
import infra.service.remoting.Closeable;
import infra.service.remoting.core.ChannelConnector;
import infra.service.remoting.core.RemotingClient;
import infra.service.remoting.core.RemotingServer;
import infra.service.remoting.transport.local.LocalServerTransport;
import infra.stereotype.Service;
import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.handler.PropagatingReceiverTracingObservationHandler;
import io.micrometer.tracing.handler.PropagatingSenderTracingObservationHandler;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelPropagator;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.netty.buffer.ByteBufAllocator;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Hooks;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Exercises both RPC interceptors with real codecs, method dispatch, timers and
 * the standard Micrometer sender and receiver tracing handlers.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
public class ServiceObservationIntegrationTests {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private final GenericApplicationContext context = new GenericApplicationContext();

  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

  private final ObservationRegistry registry = ObservationRegistry.create();

  private final InMemorySpanExporter exporter = InMemorySpanExporter.create();

  private final SdkTracerProvider sdk = SdkTracerProvider.builder()
          .addSpanProcessor(SimpleSpanProcessor.create(exporter)).build();

  private final AtomicReference<Metadata> received = new AtomicReference<>();

  private final ServiceMetadataProvider metadata = type -> new ServiceMetadata("shop", "1", List.of(type.getName()));

  private final DefaultServiceInterfaceMetadataProvider methods =
          new DefaultServiceInterfaceMetadataProvider(metadata, List.of());

  private Closeable server;

  private RemotingClient client;

  private RemotingClientInvocationChannel channel;

  private Orders orders;

  @BeforeEach
  void connect() {
    var otel = sdk.get("rpc-test");
    var tracer = new OtelTracer(otel, new OtelCurrentTraceContext(), event -> {
    });
    var propagator = new OtelPropagator(ContextPropagators.create(W3CTraceContextPropagator.getInstance()), otel);
    registry.observationConfig()
            .observationHandler(DefaultMeterObservationHandler.builder(meters)
                    .includeActiveObservationLongTaskTimer(true).build())
            .observationHandler(new PropagatingSenderTracingObservationHandler<>(tracer, propagator))
            .observationHandler(new PropagatingReceiverTracingObservationHandler<>(tracer, propagator));

    context.registerBean(OrderService.class);
    context.registerBean(LocalServiceHolder.class, () -> new LocalServiceHolder(metadata));
    context.refresh();
    var arguments = List.<ArgumentSerialization>of(new SimpleValueArgumentSerialization());
    var values = new SerializableReturnValueSerialization();
    var exported = new infra.service.provider.DefaultServiceInterfaceMetadataProvider(metadata);
    var requests = new RequestDeserializer(arguments, exported, context.getBean(LocalServiceHolder.class));
    ServiceInterceptor capture = (request, chain) -> {
      received.set(request.getMetadata());
      return chain.proceed(request);
    };
    var executor = new DefaultServiceRequestExecutor(List.of(new ObservationServiceInterceptor(registry), capture));
    var handler = new ServiceChannelHandler(requests, new ResponseSerializer(List.of(values)), executor);
    var transport = LocalServerTransport.createEphemeral();
    server = RemotingServer.create(ChannelAcceptor.with(handler)).bindNow(transport);
    client = RemotingClient.from(ChannelConnector.create().connect(transport.clientTransport()));
    channel = new RemotingClientInvocationChannel(method -> client, ByteBufAllocator.DEFAULT,
            new RequestSerializer(arguments), new ResponseDeserializer(List.of(values), new ThrowableSerialization()));
    channel.setRequestTimeout(TIMEOUT);
    ClientInterceptor headers = (request, chain) -> {
      request.getMetadata().add("tenant-id", "shop-1").add("traceparent", "stale");
      return chain.proceed(request);
    };
    var invoker = new ServiceMethodInvoker(List.of(headers, new ObservationClientInterceptor(registry)), channel);
    orders = new DefaultServiceProxyFactory(methods, invoker).getService(Orders.class);
    context.getBean(OrderService.class).downstream = orders;
  }

  @AfterEach
  void disconnect() {
    if (client != null) {
      client.dispose();
    }
    if (server != null) {
      server.dispose();
    }
    context.close();
    sdk.close();
    meters.close();
  }

  @Test
  void correlatesClientAndProviderOnceAndPreservesBusinessMetadata() {
    var result = orders.price(7);
    assertThat(result.block(TIMEOUT)).isEqualTo(14);
    assertThat(result.block(TIMEOUT)).isEqualTo(14);
    assertThat(received.get().get("tenant-id")).isEqualTo("shop-1");
    assertThat(received.get().entries()).filteredOn(e -> e.name().equals("traceparent")).hasSize(1);
    awaitSpans(2);
    var sender = span("Orders/price", SpanKind.CLIENT);
    var receiver = span("Orders/price", SpanKind.SERVER);
    assertThat(receiver.getTraceId()).isEqualTo(sender.getTraceId());
    assertThat(receiver.getParentSpanId()).isEqualTo(sender.getSpanId());
    assertThat(receiver.getParentSpanContext().isRemote()).isTrue();
    assertThat(received.get().get("traceparent")).isEqualTo("00-" + sender.getTraceId() + "-" + sender.getSpanId() + "-01");
    assertTimers("price", "REQUEST_RESPONSE", "SUCCESS");
    assertThat(registry.getCurrentObservation()).isNull();
  }

  @Test
  void asynchronousFailureEndsBothSpansWithAnError() {
    StepVerifier.create(orders.price(-1)).expectError().verify(TIMEOUT);
    awaitSpans(2);
    assertTimers("price", "REQUEST_RESPONSE", "ERROR");
    assertThat(exporter.getFinishedSpanItems()).allSatisfy(span -> {
      assertThat(span.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
      assertThat(span.getAttributes().get(AttributeKey.stringKey("rpc.outcome"))).isEqualTo("ERROR");
    });
  }

  @Test
  void cancellationTerminatesBothObservationsWithoutConsumingTheRestOfTheStream() {
    StepVerifier.create(orders.watch(7), 0).thenRequest(1).expectNext(7).thenCancel().verify(TIMEOUT);
    awaitSpans(2);
    assertTimers("watch", "RESPONSE_STREAMING", "CANCELLED");
    assertThat(exporter.getFinishedSpanItems()).allSatisfy(span -> {
      assertThat(span.getStatus().getStatusCode()).isNotEqualTo(StatusCode.ERROR);
      assertThat(span.getAttributes().get(AttributeKey.stringKey("rpc.outcome"))).isEqualTo("CANCELLED");
    });
  }

  @Test
  void duplexStreamRecordsOneObservationPerEndpoint() {
    StepVerifier.create(orders.quote(Flux.just(7, 8)), 0)
            .thenRequest(1).expectNext(14).thenRequest(1).expectNext(16).expectComplete().verify(TIMEOUT);
    awaitSpans(2);
    assertTimers("quote", "DUPLEX_STREAMING", "SUCCESS");
    assertThat(span("Orders/quote", SpanKind.SERVER).getParentSpanId())
            .isEqualTo(span("Orders/quote", SpanKind.CLIENT).getSpanId());
  }

  @Test
  void sameVoidMethodRecordsTheActualTransportInteraction() throws Exception {
    orders.notifyOrder(7);
    var method = methods.getMetadata(Orders.class).getServiceMethods().stream()
            .filter(candidate -> candidate.getMethod().getName().equals("notifyOrder")).findFirst().orElseThrow();
    var request = new DefaultClientRequest(method, new Object[] { 8 }) {
      @Override
      public InvocationType getType() {
        return InvocationType.FIRE_AND_FORGET;
      }
    };
    var sent = new ObservationClientInterceptor(registry).intercept(request,
            candidate -> ClientInvocations.result(channel, candidate));
    sent.start();
    sent.completion().join(TIMEOUT);
    awaitSpans(4);
    assertTimers("notifyOrder", "REQUEST_RESPONSE", "SUCCESS");
    assertTimers("notifyOrder", "FIRE_AND_FORGET", "SUCCESS");
  }

  @Test
  void deferredMethodStartsANestedCallUnderTheProviderSpan() {
    assertThat(orders.checkout(7).block(TIMEOUT)).isEqualTo(14);
    assertNestedTrace("checkout");
  }

  @Test
  void reactorThreadSwitchPreservesTheParentForSingleAndStreamingCalls() {
    boolean enabled = Hooks.isAutomaticContextPropagationEnabled();
    try {
      Hooks.enableAutomaticContextPropagation();
      assertThat(orders.checkoutAsync(7).block(TIMEOUT)).isEqualTo(14);
      assertNestedTrace("checkoutAsync");
      exporter.reset();
      StepVerifier.create(orders.prices(7), 0).thenRequest(1).expectNext(14).expectComplete().verify(TIMEOUT);
      assertNestedTrace("prices");
    }
    finally {
      if (!enabled) {
        Hooks.disableAutomaticContextPropagation();
      }
    }
  }

  private void assertNestedTrace(String method) {
    awaitSpans(4);
    var client = span("Orders/" + method, SpanKind.CLIENT);
    var provider = span("Orders/" + method, SpanKind.SERVER);
    var nested = span("Orders/price", SpanKind.CLIENT);
    var leaf = span("Orders/price", SpanKind.SERVER);
    assertThat(exporter.getFinishedSpanItems()).extracting(SpanData::getTraceId).containsOnly(client.getTraceId());
    assertThat(provider.getParentSpanId()).isEqualTo(client.getSpanId());
    assertThat(nested.getParentSpanId()).isEqualTo(provider.getSpanId());
    assertThat(leaf.getParentSpanId()).isEqualTo(nested.getSpanId());
    assertThat(registry.getCurrentObservation()).isNull();
  }

  private void awaitSpans(int count) {
    await().atMost(TIMEOUT).untilAsserted(() -> assertThat(exporter.getFinishedSpanItems()).hasSize(count));
  }

  private SpanData span(String name, SpanKind kind) {
    return exporter.getFinishedSpanItems().stream()
            .filter(item -> item.getKind() == kind && item.getName().equals(name)).findFirst().orElseThrow();
  }

  private void assertTimers(String method, String type, String outcome) {
    for (String side : List.of("client", "provider")) {
      String name = "infra.service." + side + ".requests";
      await().atMost(TIMEOUT).untilAsserted(() -> {
        assertThat(meters.get(name).tags("rpc.method", method, "rpc.type", type,
                "rpc.outcome", outcome).timer().count()).isOne();
        assertThat(meters.get(name + ".active").tags("rpc.method", method, "rpc.type", type)
                .longTaskTimer().activeTasks()).isZero();
      });
    }
  }

  /**
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  @Service
  public interface Orders {

    Mono<Integer> price(int id);

    Mono<Integer> checkout(int id);

    Mono<Integer> checkoutAsync(int id);

    Flux<Integer> prices(int id);

    Flux<Integer> watch(int id);

    Flux<Integer> quote(Flux<Integer> ids);

    void notifyOrder(int id);
  }

  /**
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  @Service
  public static class OrderService implements Orders {

    private Orders downstream;

    @Override
    public Mono<Integer> price(int id) {
      if (id < 0) {
        return Mono.error(new IllegalArgumentException("Invalid order id"));
      }
      return Mono.just(id * 2);
    }

    @Override
    public Mono<Integer> checkout(int id) {
      return downstream.price(id);
    }

    @Override
    public Mono<Integer> checkoutAsync(int id) {
      return Mono.just(id).publishOn(Schedulers.parallel()).flatMap(downstream::price);
    }

    @Override
    public Flux<Integer> prices(int id) {
      return Flux.just(id).publishOn(Schedulers.parallel()).flatMap(downstream::price);
    }

    @Override
    public Flux<Integer> watch(int id) {
      return Flux.just(id).concatWith(Flux.never());
    }

    @Override
    public Flux<Integer> quote(Flux<Integer> ids) {
      return ids.map(id -> id * 2);
    }

    @Override
    public void notifyOrder(int id) {
    }
  }
}
