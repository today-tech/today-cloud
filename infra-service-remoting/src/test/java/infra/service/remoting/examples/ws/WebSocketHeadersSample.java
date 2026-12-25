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

package infra.service.remoting.examples.ws;

import java.time.Duration;

import infra.logging.Logger;
import infra.logging.LoggerFactory;
import infra.service.remoting.Channel;
import infra.service.remoting.ChannelAcceptor;
import infra.service.remoting.core.ChannelConnector;
import infra.service.remoting.core.RemotingServer;
import infra.service.remoting.frame.decoder.PayloadDecoder;
import infra.service.remoting.transport.ConnectionAcceptor;
import infra.service.remoting.transport.websocket.WebsocketClientTransport;
import infra.service.remoting.transport.websocket.WebsocketConnection;
import infra.service.remoting.util.ByteBufPayload;
import io.netty.handler.codec.http.HttpResponseStatus;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.Connection;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

public class WebSocketHeadersSample {

  private static final Logger logger = LoggerFactory.getLogger(WebSocketHeadersSample.class);

  public static void main(String[] args) {

    ConnectionAcceptor connectionAcceptor =
            RemotingServer.create(ChannelAcceptor.forRequestResponse(Mono::just))
                    .payloadDecoder(PayloadDecoder.ZERO_COPY)
                    .asConnectionAcceptor();

    DisposableServer server =
            HttpServer.create()
                    .host("localhost")
                    .port(0)
                    .route(routes -> routes.get(
                            "/",
                            (req, res) -> {
                              if (req.requestHeaders().containsValue("Authorization", "test", true)) {
                                return res.sendWebsocket((in, out) ->
                                        connectionAcceptor
                                                .accept(new WebsocketConnection((Connection) in))
                                                .then(out.neverComplete()));
                              }
                              res.status(HttpResponseStatus.UNAUTHORIZED);
                              return res.send();
                            }))
                    .bindNow();

    logger.debug(
            "\n\nStart of Authorized WebSocket Connection\n----------------------------------\n");

    WebsocketClientTransport transport =
            WebsocketClientTransport.create(server.host(), server.port())
                    .header("Authorization", "test");

    Channel clientChannel =
            ChannelConnector.create()
                    .keepAlive(Duration.ofMinutes(10), Duration.ofMinutes(10))
                    .payloadDecoder(PayloadDecoder.ZERO_COPY)
                    .connect(transport)
                    .block();

    Flux.range(1, 100)
            .concatMap(i -> clientChannel.requestResponse(ByteBufPayload.create("Hello " + i)))
            .doOnNext(payload -> logger.debug("Processed " + payload.getDataUtf8()))
            .blockLast();
    clientChannel.dispose();

    logger.debug(
            "\n\nStart of Unauthorized WebSocket Upgrade\n----------------------------------\n");

    ChannelConnector.create()
            .keepAlive(Duration.ofMinutes(10), Duration.ofMinutes(10))
            .payloadDecoder(PayloadDecoder.ZERO_COPY)
            .connect(WebsocketClientTransport.create(server.host(), server.port()))
            .block();
  }
}
