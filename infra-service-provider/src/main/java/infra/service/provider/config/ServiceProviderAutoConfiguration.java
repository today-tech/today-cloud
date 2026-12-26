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

package infra.service.provider.config;

import org.jspecify.annotations.Nullable;

import java.util.List;

import infra.beans.factory.ObjectProvider;
import infra.service.discovery.annotation.ConditionalOnDiscoveryEnabled;
import infra.service.core.net.InetProperties;
import infra.service.core.net.InetService;
import infra.service.provider.DefaultServiceInterfaceMetadataProvider;
import infra.service.provider.DefaultServiceMethodResolver;
import infra.service.provider.DefaultServiceRequestExecutor;
import infra.service.provider.LocalServiceHolder;
import infra.service.provider.RequestDeserializer;
import infra.service.provider.ResponseSerializer;
import infra.service.provider.ReturnValueHandler;
import infra.service.provider.ReturnValueHandlerComposite;
import infra.service.provider.ServerTransportFactory;
import infra.service.provider.ServiceChannelHandler;
import infra.service.provider.ServiceMethodResolver;
import infra.service.provider.ServiceProviderServer;
import infra.service.provider.ServiceRequestExecutor;
import infra.service.provider.ServiceInterceptor;
import infra.service.provider.ServiceServerProperties;
import infra.service.provider.TcpServerTransportFactory;
import infra.service.api.codec.ArgumentSerialization;
import infra.service.api.codec.ReturnValueSerializer;
import infra.service.api.codec.support.ProtobufArgumentSerializationConfiguration;
import infra.service.api.DefaultServiceMetadataProvider;
import infra.service.api.MetadataCodec;
import infra.service.api.DefaultMetadataCodec;
import infra.service.api.ServiceInterfaceMetadataProvider;
import infra.service.api.ServiceMetadataProvider;
import infra.service.api.ServiceMethod;
import infra.service.api.config.ResumeProperties;
import infra.context.annotation.Import;
import infra.context.annotation.config.DisableDIAutoConfiguration;
import infra.context.condition.ConditionalOnBooleanProperty;
import infra.context.condition.ConditionalOnMissingBean;
import infra.context.properties.EnableConfigurationProperties;
import infra.core.ReactiveAdapterRegistry;
import infra.core.io.ResourceLoader;
import infra.service.remoting.Closeable;
import infra.service.remoting.core.Resume;
import infra.service.remoting.resume.InMemoryResumableFramesStoreFactory;
import infra.service.remoting.resume.RandomUUIDResumeTokenGenerator;
import infra.service.remoting.resume.ResumableFramesStoreFactory;
import infra.service.remoting.resume.ResumeTokenGenerator;
import infra.stereotype.Component;
import infra.util.InfraStrategies;

/**
 * Auto-configuration for the Service Provider.
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/10 22:31
 */
@SuppressWarnings("rawtypes")
@DisableDIAutoConfiguration
@ConditionalOnDiscoveryEnabled
@Import(ProtobufArgumentSerializationConfiguration.class)
@EnableConfigurationProperties({ InetProperties.class, ServiceServerProperties.class })
public final class ServiceProviderAutoConfiguration {

  @Component
  public static LocalServiceHolder localServiceHolder(ServiceMetadataProvider metadataProvider) {
    return new LocalServiceHolder(metadataProvider);
  }

  @Component
  @ConditionalOnMissingBean
  public static ServiceMetadataProvider serviceMetadataProvider() {
    return new DefaultServiceMetadataProvider();
  }

  @Component
  @ConditionalOnMissingBean
  public static ServiceInterfaceMetadataProvider<ServiceMethod> serviceInterfaceMetadataProvider(ServiceMetadataProvider serviceMetadataProvider) {
    return new DefaultServiceInterfaceMetadataProvider(serviceMetadataProvider);
  }

  @Component
  public static InetService inetService(InetProperties inetProperties) {
    return new InetService(inetProperties);
  }

  @Component
  @ConditionalOnMissingBean
  public static ServiceMethodResolver serviceMethodResolver(
          ServiceInterfaceMetadataProvider<ServiceMethod> metadataProvider,
          ObjectProvider<ReactiveAdapterRegistry> adapterRegistry, LocalServiceHolder localServiceHolder,
          ReturnValueHandlerComposite returnValueHandlers) {
    return new DefaultServiceMethodResolver(metadataProvider,
            adapterRegistry.getIfAvailable(ReactiveAdapterRegistry::getSharedInstance), localServiceHolder, returnValueHandlers);
  }

  @Component
  public static RequestDeserializer requestDeserializer(List<ArgumentSerialization> argumentSerializations,
          ResourceLoader resourceLoader, ServiceMethodResolver methodResolver) {
    List<ArgumentSerialization> serializations = InfraStrategies.find(ArgumentSerialization.class, resourceLoader.getClassLoader());
    argumentSerializations.addAll(serializations); // order after ArgumentSerialization beans
    return new RequestDeserializer(argumentSerializations, methodResolver);
  }

  @Component
  public static ResponseSerializer responseSerializer(List<ReturnValueSerializer> returnValueSerializers, ResourceLoader resourceLoader) {
    List<ReturnValueSerializer> serializations = InfraStrategies.find(ReturnValueSerializer.class, resourceLoader.getClassLoader());
    returnValueSerializers.addAll(serializations); // order after ReturnValueSerializer beans
    return new ResponseSerializer(returnValueSerializers);
  }

  @Component
  @ConditionalOnMissingBean
  public static ReturnValueHandlerComposite returnValueHandlerComposite(ObjectProvider<ReturnValueHandler> handlers) {
    return new ReturnValueHandlerComposite(handlers.orderedList());
  }

  @Component
  @ConditionalOnMissingBean
  public static ServiceRequestExecutor serviceRequestExecutor(ObjectProvider<ServiceInterceptor> interceptors) {
    return new DefaultServiceRequestExecutor(interceptors.orderedList());
  }

  @Component
  public static ServiceChannelHandler serviceChannelHandler(RequestDeserializer requestDeserializer,
          ResponseSerializer responseSerializer, ServiceRequestExecutor requestExecutor,
          ObjectProvider<MetadataCodec> metadataCodec) {
    return new ServiceChannelHandler(requestDeserializer, responseSerializer, requestExecutor,
            metadataCodec.getIfAvailable(DefaultMetadataCodec::new));
  }

  @Component
  @ConditionalOnMissingBean
  public static ResumeTokenGenerator resumeTokenGenerator() {
    return new RandomUUIDResumeTokenGenerator();
  }

  @Component
  @ConditionalOnMissingBean
  @ConditionalOnBooleanProperty(name = "infra.service.server.resume.enabled", matchIfMissing = true)
  public static Resume remotingResume(@Nullable ResumableFramesStoreFactory storeFactory,
          ResumeTokenGenerator resumeTokenGenerator, ServiceServerProperties properties) {
    ResumeProperties resume = properties.resume;
    if (storeFactory == null) {
      storeFactory = new InMemoryResumableFramesStoreFactory("server", resume.getMemoryCacheLimit().toBytesInt());
    }
    return new Resume()
            .storeFactory(storeFactory)
            .token(resumeTokenGenerator)
            .streamTimeout(resume.getStreamTimeout())
            .sessionDuration(resume.getSessionDuration())
            .cleanupStoreOnKeepAlive(resume.isCleanupStoreOnKeepAlive());
  }

  @Component
  @ConditionalOnMissingBean
  public static ServerTransportFactory<? extends Closeable> serverTransportFactory(ServiceServerProperties properties) {
    return new TcpServerTransportFactory(properties);
  }

  @Component
  public static ServiceProviderServer serviceProviderServer(@Nullable Resume resume, ServiceServerProperties properties,
          ServiceChannelHandler serviceChannelHandler, ServerTransportFactory<? extends Closeable> serverTransportFactory) {
    return new ServiceProviderServer(properties, resume, serviceChannelHandler, serverTransportFactory);
  }

}
