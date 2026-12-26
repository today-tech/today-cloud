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

package infra.service.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import infra.service.api.InvocationResult;
import infra.service.api.InvocationResults;
import infra.service.api.InvocationType;
import infra.service.client.codec.RequestSerializer;
import infra.service.client.codec.ResponseDeserializer;
import infra.service.remoting.Payload;
import infra.service.remoting.RemotingOperations;
import infra.service.remoting.util.ByteBufPayload;
import io.netty.buffer.ByteBufAllocator;
import io.netty.buffer.Unpooled;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests for request-response result decoding and resource ownership.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/10/4
 */
class RequestResponseResultTests {

  private final ServiceInterfaceMethod method = mock(ServiceInterfaceMethod.class);

  private final ResponseDeserializer deserializer = mock(ResponseDeserializer.class);

  @Test
  void releasesPayloadForValueAndNull() {
    verifyDecodedValue("value");
    verifyDecodedValue(null);
  }

  private void verifyDecodedValue(Object value) {
    Payload payload = ByteBufPayload.create(Unpooled.buffer().writeByte(0));
    when(deserializer.deserialize(same(method), same(payload.data()))).thenReturn(value);
    var result = response(payload);
    if (value == null) {
      StepVerifier.create(InvocationResults.publisher(result)).verifyComplete();
    }
    else {
      StepVerifier.create(InvocationResults.publisher(result)).expectNext(value).verifyComplete();
    }
    assertThat(payload.refCnt()).isZero();
  }

  @Test
  void releasesPayloadAndRecordsDecodingFailure() {
    Payload payload = ByteBufPayload.create(Unpooled.buffer().writeByte(0));
    var error = new IllegalStateException("invalid response");
    when(deserializer.deserialize(same(method), same(payload.data()))).thenThrow(error);
    var result = response(payload);
    StepVerifier.create(InvocationResults.publisher(result)).expectErrorSatisfies(actual -> assertThat(actual).isSameAs(error)).verify();
    assertThat(payload.refCnt()).isZero();
    assertThat(result.isFailed()).isTrue();
    assertThat(result.getException()).isSameAs(error);
  }

  private InvocationResult response(Payload payload) {
    var operations = mock(RemotingOperations.class);
    when(method.getInvocationType()).thenReturn(InvocationType.REQUEST_RESPONSE);
    when(operations.requestResponse(any())).thenReturn(Mono.just(payload));
    var channel = new RemotingClientInvocationChannel(ignored -> operations, ByteBufAllocator.DEFAULT,
            new RequestSerializer(List.of()), deserializer);
    return ClientInvocations.result(channel, new DefaultClientRequest(method, new Object[0]));
  }
}
