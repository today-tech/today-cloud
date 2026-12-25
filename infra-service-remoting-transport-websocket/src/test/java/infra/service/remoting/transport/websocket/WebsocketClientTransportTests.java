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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.time.Duration;

import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

@ExtendWith(MockitoExtension.class)
class WebsocketClientTransportTests {

  @DisplayName("connects to server")
  @Test
  void connect() {
    InetSocketAddress address = InetSocketAddress.createUnresolved("localhost", 0);

    WebsocketServerTransport serverTransport = WebsocketServerTransport.create(address);

    serverTransport
            .start(duplexConnection -> Mono.empty())
            .flatMap(context -> WebsocketClientTransport.create(context.address()).connect())
            .as(StepVerifier::create)
            .expectNextCount(1)
            .verifyComplete();
  }

  @DisplayName("create generates error if server not started")
  @Test
  void connectNoServer() throws IOException {
    InetSocketAddress address;
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      address = (InetSocketAddress) server.getLocalSocketAddress();
    }
    WebsocketClientTransport.create(address).connect()
            .as(StepVerifier::create)
            .expectError()
            .verify(Duration.ofSeconds(5));
  }

  @DisplayName("creates client with BindAddress")
  @Test
  void createBindAddress() {
    assertThat(WebsocketClientTransport.create("test-bind-address", 8000))
            .isNotNull()
            .hasFieldOrPropertyWithValue("path", "/");
  }

  @DisplayName("creates client with HttpClient")
  @Test
  void createHttpClient() {
    assertThat(WebsocketClientTransport.create(HttpClient.create(), "/"))
            .isNotNull()
            .hasFieldOrPropertyWithValue("path", "/");
  }

  @DisplayName("creates client with HttpClient and path without root")
  @Test
  void createHttpClientWithPathWithoutRoot() {
    assertThat(WebsocketClientTransport.create(HttpClient.create(), "test"))
            .isNotNull()
            .hasFieldOrPropertyWithValue("path", "/test");
  }

  @DisplayName("creates client with InetSocketAddress")
  @Test
  void createInetSocketAddress() {
    assertThat(
            WebsocketClientTransport.create(
                    InetSocketAddress.createUnresolved("test-bind-address", 8000)))
            .isNotNull()
            .hasFieldOrPropertyWithValue("path", "/");
  }

  @DisplayName("create throws NullPointerException with null bindAddress")
  @Test
  void createNullBindAddress() {
    assertThatNullPointerException()
            .isThrownBy(() -> WebsocketClientTransport.create(null, 8000))
            .withMessage("host");
  }

  @DisplayName("create throws NullPointerException with null client")
  @Test
  void createNullHttpClient() {
    assertThatNullPointerException()
            .isThrownBy(() -> WebsocketClientTransport.create(null, "/test-path"))
            .withMessage("HttpClient is required");
  }

  @DisplayName("create throws NullPointerException with null address")
  @Test
  void createNullInetSocketAddress() {
    assertThatNullPointerException()
            .isThrownBy(() -> WebsocketClientTransport.create((InetSocketAddress) null))
            .withMessage("address is required");
  }

  @DisplayName("create throws NullPointerException with null path")
  @Test
  void createNullPath() {
    assertThatNullPointerException()
            .isThrownBy(() -> WebsocketClientTransport.create(HttpClient.create(), null))
            .withMessage("path is required");
  }

  @DisplayName("create throws NullPointerException with null URI")
  @Test
  void createNullUri() {
    assertThatNullPointerException()
            .isThrownBy(() -> WebsocketClientTransport.create((URI) null))
            .withMessage("uri is required");
  }

  @DisplayName("creates client with port")
  @Test
  void createPort() {
    assertThat(WebsocketClientTransport.create(8000)).isNotNull();
  }

  @DisplayName("creates client with URI")
  @Test
  void createUri() {
    assertThat(WebsocketClientTransport.create(URI.create("ws://test-host")))
            .isNotNull()
            .hasFieldOrPropertyWithValue("path", "/");
  }

  @DisplayName("creates client with URI path")
  @Test
  void createUriPath() {
    assertThat(WebsocketClientTransport.create(URI.create("ws://test-host/test")))
            .isNotNull()
            .hasFieldOrPropertyWithValue("path", "/test");
  }
}
