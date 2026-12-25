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

package infra.service.remoting.examples.tcp.plugins;

import org.reactivestreams.Publisher;

import java.time.Duration;

import infra.logging.Logger;
import infra.logging.LoggerFactory;
import infra.service.remoting.Channel;
import infra.service.remoting.ChannelAcceptor;
import infra.service.remoting.Payload;
import infra.service.remoting.core.ChannelConnector;
import infra.service.remoting.core.RemotingServer;
import infra.service.remoting.plugins.RateLimitDecorator;
import infra.service.remoting.transport.netty.client.TcpClientTransport;
import infra.service.remoting.transport.netty.server.TcpServerTransport;
import infra.service.remoting.util.DefaultPayload;
import reactor.core.publisher.Flux;

public class LimitRateInterceptorExample {

  private static final Logger logger = LoggerFactory.getLogger(LimitRateInterceptorExample.class);

  public static void main(String[] args) {
    RemotingServer.create(
                    ChannelAcceptor.with(
                            new Channel() {
                              @Override
                              public Flux<Payload> requestStream(Payload payload) {
                                return Flux.interval(Duration.ofMillis(100))
                                        .doOnRequest(
                                                e -> logger.debug("Server publisher receives request for " + e))
                                        .map(aLong -> DefaultPayload.create("Interval: " + aLong));
                              }

                              @Override
                              public Flux<Payload> requestChannel(Publisher<Payload> payloads) {
                                return Flux.from(payloads)
                                        .doOnRequest(
                                                e -> logger.debug("Server publisher receives request for " + e));
                              }
                            }))
            .interceptors(registry -> registry.forResponder(RateLimitDecorator.forResponder(64)))
            .bindNow(TcpServerTransport.create("localhost", 7000));

    Channel channel =
            ChannelConnector.create()
                    .interceptors(registry -> registry.forRequester(RateLimitDecorator.forRequester(64)))
                    .connect(TcpClientTransport.create("localhost", 7000))
                    .block();

    logger.debug(
            "\n\nStart of requestStream interaction\n" + "----------------------------------\n");

    channel
            .requestStream(DefaultPayload.create("Hello"))
            .doOnRequest(e -> logger.debug("Client sends requestN(" + e + ")"))
            .map(Payload::getDataUtf8)
            .doOnNext(logger::debug)
            .take(10)
            .then()
            .block();

    logger.debug(
            "\n\nStart of requestChannel interaction\n" + "-----------------------------------\n");

    channel
            .requestChannel(
                    Flux.<Payload, Long>generate(
                                    () -> 1L,
                                    (s, sink) -> {
                                      sink.next(DefaultPayload.create("Next " + s));
                                      return ++s;
                                    })
                            .doOnRequest(e -> logger.debug("Client publisher receives request for " + e)))
            .doOnRequest(e -> logger.debug("Client sends requestN(" + e + ")"))
            .map(Payload::getDataUtf8)
            .doOnNext(logger::debug)
            .take(10)
            .then()
            .doFinally(signalType -> channel.dispose())
            .then()
            .block();
  }
}
