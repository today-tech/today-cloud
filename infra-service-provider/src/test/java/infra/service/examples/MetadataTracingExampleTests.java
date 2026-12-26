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

package infra.service.examples;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;

import infra.context.support.GenericApplicationContext;
import infra.service.api.InvocationResult;
import infra.service.api.Metadata;
import infra.service.api.ServiceMetadata;
import infra.service.api.ServiceMetadataProvider;
import infra.service.api.codec.ArgumentSerialization;
import infra.service.api.codec.ThrowableSerialization;
import infra.service.api.codec.support.SerializableReturnValueSerialization;
import infra.service.api.codec.support.SimpleValueArgumentSerialization;
import infra.service.client.ClientInterceptor;
import infra.service.client.DefaultServiceInterfaceMetadataProvider;
import infra.service.client.DefaultServiceProxyFactory;
import infra.service.client.RemotingClientInvocationChannel;
import infra.service.client.ServiceMethodInvoker;
import infra.service.client.codec.RequestSerializer;
import infra.service.client.codec.ResponseDeserializer;
import infra.service.examples.ClientInvocationExampleTests.ParcelService;
import infra.service.examples.ClientInvocationExampleTests.ParcelServiceImpl;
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
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelPropagator;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.micrometer.tracing.propagation.Propagator;
import io.netty.buffer.ByteBufAllocator;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.baggage.propagation.W3CBaggagePropagator;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Propagates W3C trace context and business metadata over a local RPC connection.
 * Spans are exported in memory so no external collector is required.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
class MetadataTracingExampleTests {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private final InMemorySpanExporter exporter = InMemorySpanExporter.create();

  private final SdkTracerProvider sdk = SdkTracerProvider.builder()
          .addSpanProcessor(SimpleSpanProcessor.create(exporter)).build();

  private final GenericApplicationContext context = new GenericApplicationContext();

  private final Map<Integer, Metadata> received = new ConcurrentHashMap<>();

  private Tracer tracer;

  private Propagator propagator;

  private Closeable server;

  private RemotingClient client;

  private ParcelService parcels;

  @BeforeEach
  void connect() {
    var otel = sdk.get("parcel-example");
    tracer = new OtelTracer(otel, new OtelCurrentTraceContext(), event -> {
    });
    propagator = new OtelPropagator(ContextPropagators.create(TextMapPropagator.composite(
            W3CTraceContextPropagator.getInstance(), W3CBaggagePropagator.getInstance())), otel);

    ServiceMetadataProvider metadata = type -> new ServiceMetadata("parcels", "1", List.of(type.getName()));
    context.registerBean(ParcelServiceImpl.class);
    context.registerBean(LocalServiceHolder.class, () -> new LocalServiceHolder(metadata));
    context.refresh();

    var arguments = List.<ArgumentSerialization>of(new SimpleValueArgumentSerialization());
    var values = new SerializableReturnValueSerialization();
    var exported = new infra.service.provider.DefaultServiceInterfaceMetadataProvider(metadata);
    var requests = new RequestDeserializer(arguments, exported, context.getBean(LocalServiceHolder.class));
    ServiceInterceptor capture = (request, chain) -> {
      if (request.getMethod().getMethod().getName().equals("label")) {
        received.put((Integer) request.getArguments()[0], request.getMetadata());
      }
      return chain.proceed(request);
    };
    ServiceInterceptor traceServer = (request, chain) -> {
      Span span = propagator.extract(request.getMetadata(), Metadata::get)
              .kind(Span.Kind.SERVER).name(request.getMethod().getMethod().getName()).start();
      return trace(span, () -> chain.proceed(request));
    };
    var handler = new ServiceChannelHandler(requests, new ResponseSerializer(List.of(values)),
            new DefaultServiceRequestExecutor(List.of(traceServer, capture)));
    var transport = LocalServerTransport.createEphemeral();
    server = RemotingServer.create(ChannelAcceptor.with(handler)).bindNow(transport);
    client = RemotingClient.from(ChannelConnector.create().connect(transport.clientTransport()));

    var channel = new RemotingClientInvocationChannel(method -> client, ByteBufAllocator.DEFAULT,
            new RequestSerializer(arguments), new ResponseDeserializer(List.of(values), new ThrowableSerialization()));
    ClientInterceptor business = (request, chain) -> {
      request.getMetadata().add("tenant-id", "shop-1").add("locale", "zh-CN")
              .add("warehouse", "上海").addBinary("flags", new byte[] { 1, 2 });
      request.setAttribute("local-only", "client");
      return chain.proceed(request);
    };
    ClientInterceptor traceClient = (request, chain) -> {
      Span span = tracer.spanBuilder().kind(Span.Kind.CLIENT)
              .name(request.getServiceMethod().getMethod().getName()).start();
      return trace(span, () -> {
        propagator.inject(span.context(), request.getMetadata(), Metadata::add);
        return chain.proceed(request);
      });
    };
    var invoker = new ServiceMethodInvoker(List.of(business, traceClient), channel);
    var methods = new DefaultServiceInterfaceMetadataProvider(metadata, List.of());
    parcels = new DefaultServiceProxyFactory(methods, invoker).getService(ParcelService.class);
  }

  private InvocationResult trace(Span span, Callable<InvocationResult> proceed) throws Exception {
    try {
      InvocationResult result = proceed.call();
      // Returning a result only prepares execution. End the span at termination.
      result.completion().onCompleted(future -> {
        try {
          if (future.isCancelled()) {
            span.tag("rpc.cancelled", true);
          }
          else if (future.isFailed()) {
            span.error(future.getCause());
          }
        }
        finally {
          span.end();
        }
      });
      return result;
    }
    catch (Exception | Error ex) {
      span.error(ex).end();
      throw ex;
    }
  }

  @Test
  void propagatesTraceAndBusinessMetadataOnOneRpc() {
    var incoming = new Metadata().add("traceparent", "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01")
            .add("tracestate", "shop=blue");
    Span checkout = propagator.extract(incoming, Metadata::get).name("checkout").start();
    Mono<String> label;
    try (var parent = tracer.withSpan(checkout);
            var baggage = Baggage.builder().put("region", "east").build().makeCurrent()) {
      label = parcels.label(7);
      assertThat(label.block(TIMEOUT)).isEqualTo("parcel-7");
    }
    finally {
      checkout.end();
    }

    assertThat(label.block(TIMEOUT)).isEqualTo("parcel-7");
    Metadata headers = received.get(7);
    assertThat(headers.get("tenant-id")).isEqualTo("shop-1");
    assertThat(headers.get("locale")).isEqualTo("zh-CN");
    assertThat(headers.get("warehouse")).isEqualTo("上海");
    assertThat(headers.getBinary("flags")).containsExactly((byte) 1, (byte) 2);
    assertThat(headers.get("local-only")).isNull();
    assertThat(headers.get("tracestate")).isEqualTo("shop=blue");
    assertThat(headers.get("baggage")).isEqualTo("region=east");

    await().atMost(TIMEOUT).untilAsserted(() -> assertThat(exporter.getFinishedSpanItems()).hasSize(3));
    SpanData clientSpan = span(SpanKind.CLIENT);
    SpanData serverSpan = span(SpanKind.SERVER);
    assertThat(clientSpan.getParentSpanId()).isEqualTo(checkout.context().spanId());
    assertThat(clientSpan.getTraceId()).isEqualTo("0123456789abcdef0123456789abcdef");
    assertThat(headers.get("traceparent"))
            .isEqualTo("00-" + clientSpan.getTraceId() + "-" + clientSpan.getSpanId() + "-01");
    assertThat(serverSpan.getTraceId()).isEqualTo(clientSpan.getTraceId());
    assertThat(serverSpan.getParentSpanId()).isEqualTo(clientSpan.getSpanId());
    assertThat(serverSpan.getParentSpanContext().isRemote()).isTrue();
  }

  @Test
  void concurrentCallsKeepTraceContextAndBaggageSeparate() {
    var labels = Flux.range(1, 12).flatMap(id -> Mono.defer(() -> {
      try (var baggage = Baggage.builder().put("region", "zone-" + id).build().makeCurrent()) {
        return parcels.label(id);
      }
    }).subscribeOn(Schedulers.parallel()), 4).collectList().block(TIMEOUT);

    assertThat(labels).hasSize(12);
    assertThat(received).hasSize(12);
    await().atMost(TIMEOUT).untilAsserted(() -> assertThat(exporter.getFinishedSpanItems()).hasSize(24));
    var spans = exporter.getFinishedSpanItems();
    assertThat(spans).filteredOn(span -> span.getKind() == SpanKind.CLIENT)
            .extracting(SpanData::getTraceId).hasSize(12).doesNotHaveDuplicates();
    received.forEach((id, headers) -> {
      assertThat(headers.get("baggage")).isEqualTo("region=zone-" + id);
      assertThat(headers.entries()).filteredOn(entry -> entry.name().equals("traceparent")).hasSize(1);
      String traceparent = headers.get("traceparent");
      assertThat(spans).filteredOn(span -> span.getKind() == SpanKind.SERVER)
              .filteredOn(span -> traceparent.equals("00-" + span.getTraceId() + "-" + span.getParentSpanId() + "-01"))
              .hasSize(1);
    });
  }

  @Test
  void streamingSpansStayOpenUntilCancellation() {
    StepVerifier.create(parcels.pending(100), 0)
            .thenRequest(1).expectNext(1)
            .then(() -> assertThat(exporter.getFinishedSpanItems()).isEmpty())
            .thenCancel().verify(TIMEOUT);

    await().atMost(TIMEOUT).untilAsserted(() -> assertThat(exporter.getFinishedSpanItems()).hasSize(2));
    assertThat(exporter.getFinishedSpanItems()).allSatisfy(span -> {
      assertThat(span.getAttributes().get(AttributeKey.booleanKey("rpc.cancelled"))).isTrue();
      assertThat(span.getStatus().getStatusCode()).isNotEqualTo(StatusCode.ERROR);
    });
    assertThat(span(SpanKind.SERVER).getParentSpanId()).isEqualTo(span(SpanKind.CLIENT).getSpanId());
  }

  @Test
  void providerFailureEndsBothSpansWithAnError() {
    // ParcelService.pending uses Flux.range, which rejects negative counts.
    StepVerifier.create(parcels.pending(-1))
            .expectErrorSatisfies(error -> assertThat(error).hasMessageContaining("-1")).verify(TIMEOUT);

    await().atMost(TIMEOUT).untilAsserted(() -> assertThat(exporter.getFinishedSpanItems()).hasSize(2));
    assertThat(exporter.getFinishedSpanItems()).allSatisfy(span -> {
      assertThat(span.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
      assertThat(span.getEvents()).extracting(event -> event.getName()).contains("exception");
    });
    assertThat(span(SpanKind.SERVER).getParentSpanId()).isEqualTo(span(SpanKind.CLIENT).getSpanId());
  }

  private SpanData span(SpanKind kind) {
    return exporter.getFinishedSpanItems().stream().filter(span -> span.getKind() == kind).findFirst().orElseThrow();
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
  }
}
