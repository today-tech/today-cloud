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

package infra.service.api;

import org.junit.jupiter.api.Test;
import io.netty.buffer.Unpooled;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Metadata wire format and snapshot ownership tests.
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/10/5
 */
class MetadataTests {
  @Test
  void roundTripAndBufferIndependentSnapshot() {
    byte[] bytes = { 1, 2 };
    var metadata = new Metadata().add("traceparent", "trace").add("custom", "中文")
            .add("custom", "second").addBinary("bin", bytes);
    bytes[0] = 9;
    var buffer = Unpooled.buffer();
    Metadata decoded;
    try {
      var codec = new DefaultMetadataCodec();
      codec.encode(metadata, buffer);
      decoded = codec.decode(buffer);
      assertThat(buffer.readerIndex()).isZero();
    }
    finally { buffer.release(); }
    assertThat(decoded.get("traceparent")).isEqualTo("trace");
    assertThat(decoded.get("custom")).isEqualTo("中文");
    assertThat(decoded.entries()).hasSize(4);
    assertThat(decoded.getBinary("bin")).containsExactly((byte) 1, (byte) 2);
    decoded.getBinary("bin")[0] = 7;
    assertThat(decoded.getBinary("bin")[0]).isEqualTo((byte) 1);
    assertThatThrownBy(() -> decoded.add("x", "y")).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void settingTraceContextReplacesAllOldValuesAndPreservesUnrelatedEntries() {
    var metadata = new Metadata().add("traceparent", "old").add("custom", "first")
            .add("traceparent", "stale").addBinary("flags", new byte[] { 1 }).add("custom", "second");
    Metadata original = metadata.snapshot();
    metadata.set("traceparent", "current").set("tracestate", "shop=blue");
    assertThat(original.get("traceparent")).isEqualTo("old");
    assertThat(metadata.get("traceparent")).isEqualTo("current");
    assertThat(metadata.get("tracestate")).isEqualTo("shop=blue");
    assertThat(metadata.getBinary("flags")).containsExactly((byte) 1);
    assertThat(metadata.get("custom")).isEqualTo("first");
    assertThat(metadata.entries()).extracting(Metadata.Entry::name)
            .containsExactly("traceparent", "custom", "flags", "custom", "tracestate");
    assertThatThrownBy(() -> original.set("traceparent", "another")).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void compactKnownNamesAndEmptyMetadata() {
    var buffer = Unpooled.buffer();
    try {
      var codec = new DefaultMetadataCodec();
      codec.encode(Metadata.empty(), buffer);
      assertThat(buffer.readableBytes()).isZero();
      codec.encode(new Metadata().add("traceparent", "x"), buffer);
      assertThat(buffer.readableBytes()).isEqualTo(4); // version, tag, length, value
    }
    finally { buffer.release(); }
  }

  @Test
  void defaultEntryLimitIncludesTracingFieldsAndCanBeRaisedOnBothPeers() {
    var metadata = new Metadata()
            .add("traceparent", "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01")
            .add("tracestate", "shop=blue")
            .add("baggage", "region=east");
    for (int i = 1; i <= 61; i++) {
      metadata.add("field-" + i, "value-" + i);
    }
    var defaults = new DefaultMetadataCodec();
    var buffer = Unpooled.buffer();
    try {
      defaults.encode(metadata, buffer);
      assertThat(defaults.decode(buffer).entries()).hasSize(64);
      buffer.clear();

      metadata.add("tenant-id", "shop-1");
      assertThatThrownBy(() -> defaults.encode(metadata, buffer))
              .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("entries");
      assertThat(buffer.writerIndex()).isZero();

      var sender = new DefaultMetadataCodec(32 * 1024, 256);
      sender.encode(metadata, buffer);
      assertThatThrownBy(() -> defaults.decode(buffer))
              .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("entries");
      var receiver = new DefaultMetadataCodec(32 * 1024, 256);
      Metadata decoded = receiver.decode(buffer);
      assertThat(decoded.entries()).hasSize(65);
      assertThat(decoded.get("traceparent")).isEqualTo(metadata.get("traceparent"));
      assertThat(decoded.get("field-61")).isEqualTo("value-61");
      assertThat(decoded.get("tenant-id")).isEqualTo("shop-1");
    }
    finally {
      buffer.release();
    }
  }

  @Test
  void defaultByteLimitCountsUtf8BytesAndWireOverhead() {
    // One version byte, one byte for the registered name, and a two-byte length.
    String value = "仓".repeat(2729) + "a";
    var codec = new DefaultMetadataCodec();
    var buffer = Unpooled.buffer();
    try {
      codec.encode(new Metadata().add("tenant-id", value), buffer);
      assertThat(buffer.readableBytes()).isEqualTo(8192);
      assertThat(codec.decode(buffer).get("tenant-id")).isEqualTo(value);
      buffer.clear();

      var oversized = new Metadata().add("tenant-id", value + "b");
      assertThatThrownBy(() -> codec.encode(oversized, buffer))
              .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("size limit");
      assertThat(buffer.writerIndex()).isZero();

      new DefaultMetadataCodec(32 * 1024, 64).encode(oversized, buffer);
      assertThat(buffer.readableBytes()).isEqualTo(8193);
      assertThatThrownBy(() -> codec.decode(buffer))
              .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("size limit");
    }
    finally {
      buffer.release();
    }
  }

  @Test
  void rejectsMalformedInputAndLimitsWithoutModifyingOutput() {
    var buffer = Unpooled.buffer();
    try {
      var codec = new DefaultMetadataCodec(8, 1);
      assertThatThrownBy(() -> codec.encode(new Metadata().add("traceparent", "long-value"), buffer))
              .isInstanceOf(IllegalArgumentException.class);
      assertThat(buffer.writerIndex()).isZero();
      buffer.writeByte(1).writeByte(2).writeByte(100);
      assertThatThrownBy(() -> codec.decode(buffer)).hasMessageContaining("Truncated");
      buffer.clear().writeByte(2);
      assertThatThrownBy(() -> codec.decode(buffer)).hasMessageContaining("version");
      buffer.clear().writeByte(1).writeByte(128);
      assertThatThrownBy(() -> codec.decode(buffer)).hasMessageContaining("Truncated");
      buffer.clear().writeByte(1).writeByte(2).writeByte(0).writeByte(2).writeByte(0);
      assertThatThrownBy(() -> codec.decode(buffer)).hasMessageContaining("entries");
    }
    finally { buffer.release(); }
  }
}
