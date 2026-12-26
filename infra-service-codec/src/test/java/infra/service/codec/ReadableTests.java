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

package infra.service.codec;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import infra.service.codec.msgpack.MessagePackReader;
import infra.service.codec.msgpack.MessagePackWriter;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/18 17:12
 */
class ReadableTests {

  @Test
  void list() {
    ByteBuf buffer = Unpooled.buffer();
    try {
      Writable writer = new MessagePackWriter(buffer);
      writer.write(List.of(1, 2), Writable::write);
      writer.write(List.of(3, 4), Writable::write);

      Readable readable = new MessagePackReader(buffer);
      assertThat(readable.read(Readable::readInt)).containsExactly(1, 2);
      assertThat(readable.read(readable::readInt)).containsExactly(3, 4);
    }
    finally {
      buffer.release();
    }
  }

  @Test
  void map() {
    ByteBuf buffer = Unpooled.buffer();
    try {
      Map<String, String> values = Map.of("first", "one", "second", "two");
      new MessagePackWriter(buffer).write(values, Writable::write, Writable::write);

      Readable readable = new MessagePackReader(buffer);
      assertThat(readable.read(Readable::readString, Readable::readString)).isEqualTo(values);
    }
    finally {
      buffer.release();
    }
  }

}
