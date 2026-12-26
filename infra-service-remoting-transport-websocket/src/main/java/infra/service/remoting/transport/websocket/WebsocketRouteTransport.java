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

package infra.service.remoting.transport.websocket;

import org.reactivestreams.Publisher;

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import infra.service.remoting.Closeable;
import infra.service.remoting.transport.ConnectionAcceptor;
import infra.service.remoting.transport.ServerTransport;
import reactor.core.publisher.Mono;
import reactor.netty.Connection;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.HttpServerRoutes;
import reactor.netty.http.websocket.WebsocketInbound;
import reactor.netty.http.websocket.WebsocketOutbound;

/**
 * An implementation of {@link ServerTransport} that connects via Websocket and listens on specified
 * routes.
 */
public final class WebsocketRouteTransport extends BaseWebsocketServerTransport<WebsocketRouteTransport, Closeable> {

  private final String path;

  private final Consumer<? super HttpServerRoutes> routesBuilder;

  private final HttpServer server;

  /**
   * Creates a new instance
   *
   * @param server the {@link HttpServer} to use
   * @param routesBuilder the builder for the routes that will be listened on
   * @param path the path foe each route
   */
  public WebsocketRouteTransport(HttpServer server, Consumer<? super HttpServerRoutes> routesBuilder, String path) {
    this.server = BaseWebsocketServerTransport.serverConfigurer.apply(Objects.requireNonNull(server, "server is required"));
    this.routesBuilder = Objects.requireNonNull(routesBuilder, "routesBuilder is required");
    this.path = Objects.requireNonNull(path, "path is required");
  }

  @Override
  public Mono<Closeable> start(ConnectionAcceptor acceptor) {
    Objects.requireNonNull(acceptor, "acceptor is required");
    return server.route(routes -> {
              routesBuilder.accept(routes);
              routes.ws(path, newHandler(acceptor), specBuilder.build());
            })
            .bind()
            .map(CloseableChannel::new);
  }

  /**
   * Creates a new Websocket handler
   *
   * @param acceptor the {@link ConnectionAcceptor} to use with the handler
   * @return a new Websocket handler
   * @throws NullPointerException if {@code acceptor} is {@code null}
   */
  public static BiFunction<WebsocketInbound, WebsocketOutbound, Publisher<Void>> newHandler(ConnectionAcceptor acceptor) {
    return (in, out) -> acceptor.accept(new WebsocketConnection("server", (Connection) in))
            .then(out.neverComplete());
  }
}
