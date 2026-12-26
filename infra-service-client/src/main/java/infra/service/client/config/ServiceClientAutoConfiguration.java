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

package infra.service.client.config;

import java.util.List;

import infra.beans.factory.ObjectProvider;
import infra.service.discovery.DiscoveryClient;
import infra.service.discovery.annotation.ConditionalOnDiscoveryEnabled;
import infra.service.discovery.simple.SimpleDiscoveryProperties;
import infra.service.api.codec.ArgumentSerialization;
import infra.service.api.codec.ReturnValueDeserializer;
import infra.service.api.codec.ThrowableSerialization;
import infra.service.api.codec.support.ProtobufArgumentSerializationConfiguration;
import infra.service.api.DefaultMetadataCodec;
import infra.service.api.DefaultServiceMetadataProvider;
import infra.service.api.MetadataCodec;
import infra.service.api.ServiceInterfaceMetadataProvider;
import infra.service.api.ServiceMetadataProvider;
import infra.service.client.ClientInterceptor;
import infra.service.client.ClientInvocationChannel;
import infra.service.client.ClientInvocationInterceptor;
import infra.service.client.ClientInvocations;
import infra.service.client.DefaultRemotingOperationsProvider;
import infra.service.client.DefaultServiceInterfaceMetadataProvider;
import infra.service.client.DefaultServiceProxyFactory;
import infra.service.client.RemotingOperationsProvider;
import infra.service.client.RemotingClientInvocationChannel;
import infra.service.client.ReturnValueResolver;
import infra.service.client.ServiceClientProperties;
import infra.service.client.ServiceInterfaceMethod;
import infra.service.client.ServiceInvoker;
import infra.service.client.ServiceMethodInvoker;
import infra.service.client.codec.RequestSerializer;
import infra.service.client.codec.ResponseDeserializer;
import infra.context.annotation.Import;
import infra.context.annotation.config.DisableDIAutoConfiguration;
import infra.context.condition.ConditionalOnMissingBean;
import infra.context.properties.EnableConfigurationProperties;
import infra.core.ReactiveAdapterRegistry;
import infra.core.io.ResourceLoader;
import infra.stereotype.Component;
import infra.util.InfraStrategies;
import io.netty.buffer.ByteBufAllocator;

/**
 * Auto-configuration for remote service client.
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/9 22:14
 */
@SuppressWarnings("rawtypes")
@DisableDIAutoConfiguration
@ConditionalOnDiscoveryEnabled
@Import(ProtobufArgumentSerializationConfiguration.class)
@EnableConfigurationProperties({ SimpleDiscoveryProperties.class, ServiceClientProperties.class })
public final class ServiceClientAutoConfiguration {

  @Component
  public static DefaultServiceProxyFactory serviceProxyFactory(
          ServiceInterfaceMetadataProvider<ServiceInterfaceMethod> metadataProvider, ServiceInvoker serviceInvoker) {
    return new DefaultServiceProxyFactory(metadataProvider, serviceInvoker);
  }

  @Component
  public static ServiceInvoker serviceInvoker(List<ClientInterceptor> interceptors, ClientInvocationChannel channel,
          List<ClientInvocationInterceptor> invocationInterceptors) {
    return new ServiceMethodInvoker(interceptors, ClientInvocations.intercept(channel, invocationInterceptors));
  }

  @Component
  @ConditionalOnMissingBean
  public static ClientInvocationChannel clientInvocationChannel(RemotingOperationsProvider remotingOperationsProvider,
          RequestSerializer requestSerializer, ResponseDeserializer responseDeserializer, ServiceClientProperties properties,
          ObjectProvider<MetadataCodec> metadataCodec) {
    var channel = new RemotingClientInvocationChannel(remotingOperationsProvider, ByteBufAllocator.DEFAULT,
            requestSerializer, responseDeserializer);
    channel.setRequestTimeout(properties.getRequestTimeout());
    channel.setMetadataCodec(metadataCodec.getIfAvailable(DefaultMetadataCodec::new));
    return channel;
  }

  @Component
  public static ThrowableSerialization throwableSerialization() {
    return new ThrowableSerialization();
  }

  @Component
  public static ResponseDeserializer responseDeserializer(List<ReturnValueDeserializer> serializations,
          ThrowableSerialization throwableSerialization, ResourceLoader resourceLoader) {
    // order after ReturnValueDeserializer beans
    serializations.addAll(InfraStrategies.find(ReturnValueDeserializer.class, resourceLoader.getClassLoader()));
    return new ResponseDeserializer(serializations, throwableSerialization);
  }

  @Component
  public static RequestSerializer requestSerializer(List<ArgumentSerialization> argumentSerializations, ResourceLoader resourceLoader) {
    List<ArgumentSerialization> serializations = InfraStrategies.find(ArgumentSerialization.class, resourceLoader.getClassLoader());
    argumentSerializations.addAll(serializations); // order after ArgumentSerialization beans
    return new RequestSerializer(argumentSerializations);
  }

  @Component
  @ConditionalOnMissingBean
  public static RemotingOperationsProvider remotingOperationsProvider(DiscoveryClient discoveryClient) {
    return new DefaultRemotingOperationsProvider(discoveryClient);
  }

  @Component
  @ConditionalOnMissingBean
  public static ServiceMetadataProvider serviceMetadataProvider() {
    return new DefaultServiceMetadataProvider();
  }

  @Component
  @ConditionalOnMissingBean
  public static ServiceInterfaceMetadataProvider<ServiceInterfaceMethod> serviceInterfaceMetadataProvider(
          ServiceMetadataProvider serviceMetadataProvider, ObjectProvider<ReturnValueResolver> resolvers,
          ObjectProvider<ReactiveAdapterRegistry> adapterRegistry) {
    return new DefaultServiceInterfaceMetadataProvider(serviceMetadataProvider, resolvers.orderedList(),
            adapterRegistry.getIfAvailable(ReactiveAdapterRegistry::getSharedInstance));
  }

}
