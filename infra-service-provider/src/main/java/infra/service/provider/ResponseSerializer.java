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

package infra.service.provider;

import org.jspecify.annotations.Nullable;

import java.util.List;

import infra.service.codec.msgpack.MessagePackWriter;
import infra.service.api.codec.ReturnValueSerializer;
import infra.service.api.ServiceMethod;
import infra.service.remoting.Payload;
import infra.service.remoting.util.ByteBufPayload;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;
import reactor.core.publisher.Mono;

/**
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/31 16:21
 */
@SuppressWarnings("rawtypes")
public class ResponseSerializer {

  private final List<ReturnValueSerializer> returnValueSerializers;

  private final ByteBufAllocator allocator = ByteBufAllocator.DEFAULT;

  public ResponseSerializer(List<ReturnValueSerializer> returnValueSerializers) {
    this.returnValueSerializers = returnValueSerializers;
  }

  @SuppressWarnings({ "unchecked" })
  public Mono<Payload> serialize(RemoteRequest request, @Nullable Object result) {
    return Mono.fromCallable(() -> {
      ByteBuf buffer = allocator.ioBuffer();
      try {
        new MessagePackWriter(buffer).writeNullable(result, (out, v) -> {
          InvocableMethod invocableMethod = request.getMethod();
          findSerializer(invocableMethod).serialize(invocableMethod, v, out);
        });
        return ByteBufPayload.create(buffer);
      }
      catch (Throwable ex) {
        buffer.release();
        throw ex;
      }
    });
  }

  public Mono<Payload> serialize(RemoteRequest request, Throwable throwable) {
    return Mono.error(throwable);
  }

  @SuppressWarnings("rawtypes")
  private ReturnValueSerializer findSerializer(ServiceMethod method) {
    for (ReturnValueSerializer serializer : returnValueSerializers) {
      if (serializer.supportsReturnValue(method)) {
        return serializer;
      }
    }
    throw new IllegalStateException("ReturnValueSerialization for method %s not found".formatted(method));
  }

}
