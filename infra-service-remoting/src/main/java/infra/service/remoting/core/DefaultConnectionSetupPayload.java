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

package infra.service.remoting.core;

import infra.service.remoting.ConnectionSetupPayload;
import infra.service.remoting.frame.FrameHeaderCodec;
import infra.service.remoting.frame.SetupFrameCodec;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

/**
 * Default implementation of {@link ConnectionSetupPayload}. Primarily for internal use within
 * Java but may be created in an application, e.g. for testing purposes.
 */
public class DefaultConnectionSetupPayload extends ConnectionSetupPayload {

  private final ByteBuf setupFrame;

  public DefaultConnectionSetupPayload(ByteBuf setupFrame) {
    this.setupFrame = setupFrame;
  }

  @Override
  public boolean hasMetadata() {
    return FrameHeaderCodec.hasMetadata(setupFrame);
  }

  @Override
  public ByteBuf sliceMetadata() {
    final ByteBuf metadata = SetupFrameCodec.metadata(setupFrame);
    return metadata == null ? Unpooled.EMPTY_BUFFER : metadata;
  }

  @Override
  public ByteBuf sliceData() {
    return SetupFrameCodec.data(setupFrame);
  }

  @Override
  public ByteBuf data() {
    return sliceData();
  }

  @Override
  public ByteBuf metadata() {
    return sliceMetadata();
  }

  @Override
  public String metadataMimeType() {
    return SetupFrameCodec.metadataMimeType(setupFrame);
  }

  @Override
  public String dataMimeType() {
    return SetupFrameCodec.dataMimeType(setupFrame);
  }

  @Override
  public int keepAliveInterval() {
    return SetupFrameCodec.keepAliveInterval(setupFrame);
  }

  @Override
  public int keepAliveMaxLifetime() {
    return SetupFrameCodec.keepAliveMaxLifetime(setupFrame);
  }

  @Override
  public int getFlags() {
    return FrameHeaderCodec.flags(setupFrame);
  }

  @Override
  public boolean willClientHonorLease() {
    return SetupFrameCodec.honorLease(setupFrame);
  }

  @Override
  public boolean isResumeEnabled() {
    return SetupFrameCodec.resumeEnabled(setupFrame);
  }

  @Override
  public ByteBuf resumeToken() {
    return SetupFrameCodec.resumeToken(setupFrame);
  }

  @Override
  public ConnectionSetupPayload touch() {
    setupFrame.touch();
    return this;
  }

  @Override
  public ConnectionSetupPayload touch(Object hint) {
    setupFrame.touch(hint);
    return this;
  }

  @Override
  protected void deallocate() {
    setupFrame.release();
  }
}
