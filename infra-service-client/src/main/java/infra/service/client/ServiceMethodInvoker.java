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

import java.time.Duration;
import java.util.List;

import infra.service.api.InvocationResult;
import infra.service.api.MetadataCodec;
import infra.service.api.StreamingInvocationResult;
import infra.service.client.codec.RequestSerializer;
import infra.service.client.codec.ResponseDeserializer;
import infra.util.Assert;
import io.netty.buffer.ByteBufAllocator;

/**
 * Invokes service methods by handling different invocation types such as fire-and-forget,
 * request-response, response streaming, and duplex streaming. The channel owns
 * serialization and transport; this entry point completes result interception
 * before establishing the single invocation subscription.
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2021/7/4 01:58
 */
public class ServiceMethodInvoker implements ServiceInvoker {

  private final InterceptorChain chain;

  private final ClientInvocationChannel channel;

  /**
   * Set the codec on a directly configured remoting channel. Configure a custom
   * or decorated channel before passing it to the invoker.
   *
   * @throws IllegalStateException if the channel is not a remoting channel
   */
  public void setMetadataCodec(MetadataCodec metadataCodec) {
    remotingChannel().setMetadataCodec(metadataCodec);
  }

  /**
   * Set the deadline for a request-response subscription, including connection acquisition.
   *
   * @throws IllegalStateException if the channel is not a remoting channel
   */
  public void setRequestTimeout(Duration requestTimeout) {
    remotingChannel().setRequestTimeout(requestTimeout);
  }

  private RemotingClientInvocationChannel remotingChannel() {
    Assert.state(channel instanceof RemotingClientInvocationChannel,
            "Configure the custom or decorated channel directly");
    return (RemotingClientInvocationChannel) channel;
  }

  public ServiceMethodInvoker(List<ClientInterceptor> interceptors, RemotingOperationsProvider remotingOperationsProvider,
          ByteBufAllocator allocator, RequestSerializer requestSerializer, ResponseDeserializer responseDeserializer) {
    this(interceptors, new RemotingClientInvocationChannel(remotingOperationsProvider, allocator,
            requestSerializer, responseDeserializer));
  }

  /**
   * Create an invoker using a replaceable, optionally decorated channel.
   */
  public ServiceMethodInvoker(List<ClientInterceptor> interceptors, ClientInvocationChannel channel) {
    Assert.notNull(channel, "channel is required");
    this.channel = channel;
    this.chain = new DefaultInterceptorChain(interceptors,
            request -> ClientInvocations.result(channel, request));
  }

  @Override
  public InvocationResult invoke(ServiceInterfaceMethod serviceMethod, Object[] args) throws Exception {
    InvocationResult result = chain.proceed(new DefaultClientRequest(serviceMethod, args));
    if (result instanceof StreamingInvocationResult stream) {
      return new StartedStreamingResult(stream);
    }
    result.start();
    return result;
  }

}
