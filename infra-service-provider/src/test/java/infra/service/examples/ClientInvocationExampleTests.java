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
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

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
import infra.service.client.ClientInvocation;
import infra.service.client.ClientInvocationChannel;
import infra.service.client.ClientInvocationInterceptor;
import infra.service.client.ClientInvocations;
import infra.service.client.DefaultClientRequest;
import infra.service.client.DefaultServiceInterfaceMetadataProvider;
import infra.service.client.DefaultServiceProxyFactory;
import infra.service.client.ForwardingClientInvocation;
import infra.service.client.RemotingClientInvocationChannel;
import infra.service.client.ServiceInterfaceMethod;
import infra.service.client.ServiceMethodInvoker;
import infra.service.client.codec.RequestSerializer;
import infra.service.client.codec.ResponseDeserializer;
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
import io.netty.buffer.ByteBufAllocator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs a parcel service and its client in one JVM with real remoting and codecs.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/26
 */
public class ClientInvocationExampleTests {

  /**
   * Shared contract for the provider and the client proxy.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  @Service
  public interface ParcelService {

    Mono<String> label(int id);

    Flux<Integer> pending(int count);

    Flux<String> pack(Flux<Integer> ids);

    void notifyPickup(int id);
  }

  /**
   * Sends a final acknowledgement after all parcel IDs have been received.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/26
   */
  @Service
  public static class ParcelServiceImpl implements ParcelService {

    private final CompletableFuture<Integer> pickup = new CompletableFuture<>();

    @Override
    public Mono<String> label(int id) {
      return Mono.just("parcel-" + id);
    }

    @Override
    public Flux<Integer> pending(int count) {
      return Flux.range(1, count);
    }

    @Override
    public Flux<String> pack(Flux<Integer> ids) {
      return ids.map(id -> "packed " + id).concatWithValues("sealed");
    }

    @Override
    public void notifyPickup(int id) {
      pickup.complete(id);
    }
  }

  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private final GenericApplicationContext context = new GenericApplicationContext();

  private final List<String> events = new CopyOnWriteArrayList<>();

  private final CountDownLatch cancelled = new CountDownLatch(1);

  private final ServiceMetadataProvider metadata = type -> new ServiceMetadata("parcels", "1", List.of(type.getName()));

  private final DefaultServiceInterfaceMetadataProvider methods =
          new DefaultServiceInterfaceMetadataProvider(metadata, List.of());

  private Closeable server;

  private RemotingClient client;

  private ClientInvocationChannel channel;

  private ParcelService parcels;

  @BeforeEach
  void connect() {
    // Export the annotated service via the provider's normal method resolver.
    context.registerBean(ParcelServiceImpl.class);
    context.registerBean(LocalServiceHolder.class, () -> new LocalServiceHolder(metadata));
    context.refresh();

    var arguments = List.<ArgumentSerialization>of(new SimpleValueArgumentSerialization());
    var values = new SerializableReturnValueSerialization();
    ServiceInterceptor provider = (request, chain) -> {
      events.add("provider: " + request.getMetadata().get("tenant-id"));
      return chain.proceed(request);
    };
    var exported = new infra.service.provider.DefaultServiceInterfaceMetadataProvider(metadata);
    var requests = new RequestDeserializer(arguments, exported, context.getBean(LocalServiceHolder.class));
    var handler = new ServiceChannelHandler(requests, new ResponseSerializer(List.of(values)),
            new DefaultServiceRequestExecutor(List.of(provider)));

    var transport = LocalServerTransport.createEphemeral();
    server = RemotingServer.create(ChannelAcceptor.with(handler)).bindNow(transport);
    client = RemotingClient.from(ChannelConnector.create().connect(transport.clientTransport()));

    // Configure the shared channel before decorating it. Each RPC gets a fresh invocation.
    var remoting = new RemotingClientInvocationChannel(method -> client, ByteBufAllocator.DEFAULT,
            new RequestSerializer(arguments), new ResponseDeserializer(List.of(values), new ThrowableSerialization()));
    remoting.setRequestTimeout(TIMEOUT);
    channel = ClientInvocations.intercept(remoting, List.of(recordEvents()));

    ClientInterceptor tenant = (request, chain) -> {
      request.getMetadata().add("tenant-id", "shop-1");
      return chain.proceed(request);
    };
    var invoker = new ServiceMethodInvoker(List.of(tenant), channel);
    parcels = new DefaultServiceProxyFactory(methods, invoker).getService(ParcelService.class);
  }

  private ClientInvocationInterceptor recordEvents() {
    return (request, next) -> new ForwardingClientInvocation(next.newInvocation(request)) {
      @Override
      public void start(Listener listener, Metadata metadata) {
        events.add("start: " + request.getServiceMethod().getMethod().getName());
        super.start(new ForwardingListener(listener) {
          @Override
          public void onMessage(Object message) {
            events.add("received: " + message);
            super.onMessage(message);
          }

          @Override
          public void onComplete() {
            events.add("complete");
            super.onComplete();
          }

          @Override
          public void onCancel() {
            events.add("cancel");
            super.onCancel();
            cancelled.countDown();
          }
        }, metadata);
      }
    };
  }

  @Test
  void observeOneCallTwice() {
    Mono<String> label = parcels.label(7);
    assertThat(label.block(TIMEOUT)).isEqualTo("parcel-7");
    assertThat(label.block(TIMEOUT)).isEqualTo("parcel-7");
    assertThat(events).containsExactly("start: label", "provider: shop-1", "received: parcel-7", "complete");
  }

  @Test
  void requestTwoParcelsThenCancel() throws Exception {
    StepVerifier.create(parcels.pending(10), 0)
            .thenRequest(1).expectNext(1)
            .thenRequest(1).expectNext(2)
            .thenCancel().verify(TIMEOUT);
    assertThat(cancelled.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(events).endsWith("received: 1", "received: 2", "cancel");
  }

  @Test
  void packWithTheProxy() {
    StepVerifier.create(parcels.pack(Flux.just(7, 8)))
            .expectNext("packed 7", "packed 8", "sealed").expectComplete().verify(TIMEOUT);
    assertThat(events).contains("provider: shop-1").endsWith("received: sealed", "complete");
  }

  @Test
  void packWithExplicitFlowControl() throws Exception {
    // Direct calls bypass method interceptors, so supply metadata explicitly.
    var request = new DefaultClientRequest(method("pack"), new Object[0]);
    ClientInvocation call = channel.newInvocation(request);
    var result = new CompletableFuture<List<Object>>();
    call.start(new ClientInvocation.Listener() {

      private final Iterator<Integer> ids = List.of(7, 8).iterator();

      private final List<Object> replies = new ArrayList<>();

      @Override
      public void onReady() {
        while (ids.hasNext() && call.isReady()) {
          call.sendMessage(ids.next());
        }
        if (!ids.hasNext()) {
          call.halfClose();
        }
      }

      @Override
      public void onMessage(Object message) {
        replies.add(message);
        call.request(1);
      }

      @Override
      public void onComplete() {
        result.complete(List.copyOf(replies));
      }

      @Override
      public void onError(Throwable error) {
        result.completeExceptionally(error);
      }

      @Override
      public void onCancel() {
        result.cancel(false);
      }
    }, new Metadata().add("tenant-id", "shop-2"));
    try {
      call.request(1);
      assertThat(result.get(5, TimeUnit.SECONDS)).containsExactly("packed 7", "packed 8", "sealed");
      assertThat(events).contains("provider: shop-2").endsWith("received: sealed", "complete");
    }
    finally {
      if (!result.isDone()) {
        call.cancel();
      }
    }
  }

  @Test
  void sendPickupNotification() throws Exception {
    // A void method defaults to request-response. Select fire-and-forget explicitly.
    var request = new DefaultClientRequest(method("notifyPickup"), new Object[] { 7 }) {
      @Override
      public InvocationType getType() {
        return InvocationType.FIRE_AND_FORGET;
      }
    };
    request.getMetadata().add("tenant-id", "shop-2");
    var sent = ClientInvocations.result(channel, request);
    sent.start();
    sent.completion().join(TIMEOUT);

    // Only the in-process example can separately observe the provider's side effect.
    var provider = context.getBean(ParcelServiceImpl.class);
    assertThat(provider.pickup.get(5, TimeUnit.SECONDS)).isEqualTo(7);
  }

  private ServiceInterfaceMethod method(String name) {
    return methods.getMetadata(ParcelService.class).getServiceMethods().stream()
            .filter(candidate -> candidate.getMethod().getName().equals(name)).findFirst().orElseThrow();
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
  }
}
