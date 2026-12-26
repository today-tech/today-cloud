# TODAY INFRA Services：命名与模块设计

状态：设计提案。直接采用目标名称、坐标、包和配置键，草案阶段的旧名称不设别名。

## 产品与命名规则

**TODAY INFRA Services 是基于 TODAY Infrastructure 的 Java 分布式应用扩展，以服务间 RPC、服务发现与注册为核心。** TODAY Infrastructure 提供应用容器和 Web 等基础能力；Services 在其上提供跨进程调用和服务接入能力。

| 层级 | 目标名称 |
| --- | --- |
| 维护与发布组织 | **INFRA Tech**，`https://infra-tech.cn` |
| 核心框架 | **TODAY Infrastructure**，品牌简称 **TODAY INFRA** |
| 分布式扩展 | **TODAY INFRA Services** |
| GitHub 仓库 | `today-tech/infra-services`（目标路径；保留现有组织账号） |
| 官网入口 | 在 `infra-tech.cn` 的项目导航列出 Services，链接到项目 README；有独立文档时再加入口。 |
| Gradle 根项目 | `infra-services` |
| Maven 坐标 | `cn.infra-tech:infra-service-<职责>` |
| Java 包 | 统一使用 `infra.service.*`，例如 `infra.service.client`、`infra.service.provider`、`infra.service.remoting` 和 `infra.service.config` |
| 配置属性 | `infra.service.*`，例如 `infra.service.client.request-timeout` 和 `infra.service.server.port` |
| JAR 发布方 | `Implementation-Vendor: INFRA Tech`；`Implementation-Vendor-Id: cn.infra-tech` |
| 对外文案 | 中文：基于 TODAY Infrastructure 的 Java 分布式应用扩展。英文：Distributed application extensions for TODAY Infrastructure. |

**产品名使用复数 `Services`，技术命名使用单数 `service`。** 仓库和 Gradle 根项目保留 `infra-services`。子模块和 Maven 工件以 `infra-service-` 开头，后缀说明职责，例如 `infra-service-client` 和 `infra-service-remoting-transport-tcp`。Gradle 插件标记工件由 Gradle 按插件 ID 生成。表示多个服务的集合仍用复数，例如 `DiscoveryClient.getServices()`。

POM 的 `organization.name` 与 `organization.url` 写 `INFRA Tech` 和 `https://infra-tech.cn`；POM 外层 `url`、SCM 和 Issues 链接使用项目自己的入口。组织展示名、GitHub 账号和 Maven 命名空间各自有用途。

## 模块与 Java 包

除聚合目录和示例外，Gradle 项目名、目录名和 Maven `artifactId` 使用同一个名字。表中的 Java 包是各模块拥有的包及子包；每个完整包名只由一个发布 JAR 提供。

| 模块 | Java 包与职责 |
| --- | --- |
| `infra-service-bom`、`infra-service-dependencies` | 前者管理 Services 工件版本，后者导入前者和基础框架等依赖平台。无 Java 包。 |
| `infra-service-core` | `infra.service.core`、`.net`：`ServiceInstance`、`Registration`、地址与本机网络信息。还提供 `infra.service.discovery.annotation` 中的发现条件。 |
| `infra-service-api` | `infra.service.api`：调用结果、调用元数据、服务接口与方法信息；`.rpc` 和 `.codec`：共享报文类型与 RPC 编解码契约。 |
| `infra-service-client` | `infra.service.client`：代理、客户端拦截链、调用执行；`.annotation` 放 `@ServiceReference`，`.config` 放自动配置，`.codec` 放客户端请求编码与响应解码。 |
| `infra-service-provider` | `infra.service.provider`：服务暴露、方法解析、服务端拦截链、执行与编解码；`.config` 放自动配置。 |
| `infra-service-micrometer` | `infra.service.micrometer`：RPC 方法级 Observation、指标约定和追踪上下文传播；`.client`、`.provider` 分别接入两端拦截链，`.config` 放自动配置。 |
| `infra-service-discovery` | `infra.service.discovery`、`.config`、`.simple`：`DiscoveryClient`、组合发现与静态实例配置。 |
| `infra-service-registration` | `infra.service.registration`、`.config`、`.event`：`ServiceRegistry`、注册与注销的应用生命周期及事件。 |
| `infra-service-codec` | `infra.service.codec`：通用序列化契约；`.msgpack` 和 `.format`：MessagePack 读写、格式和异常。 |
| `infra-service-remoting` | `infra.service.remoting`、`.transport` 等核心包：RSocket 协议实现、帧、连接与恢复、交互模型、传输接口。具体传输与 Micrometer 子包由各自模块提供。 |
| `infra-service-remoting-transport-tcp` | `infra.service.remoting.transport.tcp` 和 `infra.service.remoting.transport.netty` 及其子包：TCP 适配。 |
| `infra-service-remoting-transport-local` | `infra.service.remoting.transport.local`：进程内传输与集成测试。 |
| `infra-service-remoting-transport-websocket` | `infra.service.remoting.transport.websocket`：WebSocket 传输。 |
| `infra-service-remoting-micrometer` | `infra.service.remoting.micrometer` 及其子包：Remoting 协议和连接层的指标与追踪接入。 |
| `infra-service-dynamic-config` | `infra.service.config`：动态属性及其注入，实验模块。 |
| `infra-service-gateway` | 预留 `infra.service.gateway`；现有工程只有构建占位。 |
| `infra-service-starter-client`、`infra-service-starter-provider` | 分别聚合调用方和提供方的依赖。无 Java 包。 |
| `infra-service-build:infra-service-gradle-plugin` | `infra.service.gradle.plugin`：面向使用者的 Gradle 插件；`infra-service-build` 只聚合构建工具。 |
| `infra-service-samples` | 独立示例构建，使用 `infra.service.samples.*` 或示例各自的业务包，依赖发布的工件。 |

上表中的 `.config`、`.codec` 等短写均相对同一行的主包名。示例子项目建议使用 `infra-service-sample-` 加明确用途：

- `demo-registry` → `infra-service-sample-registry-app`；注册示例的 `api`、`server`、`discovery`、`registration` 子项目对应 `infra-service-sample-registry-{api,server,discovery,registration}`。`app` 是启动入口，`server` 是示例注册服务实现。
- `demo-user-api`、`demo-user-rest`、`demo-user-service` → `infra-service-sample-user-api`、`infra-service-sample-user-consumer`、`infra-service-sample-user-provider`；`today-petclinic` → `infra-service-sample-petclinic`。示例间的 Gradle 分组可留在独立构建内。

### 容易归错的类型

- `MessagePackReader`、`MessagePackWriter` 在 `infra.service.codec.msgpack`，格式定义和异常在 `infra.service.codec.format`；`Readable`、`Writable`、`Message` 等归 `infra.service.codec`。
- `ArgumentSerialization`、`ReturnValueSerializer`、`ReturnValueDeserializer` 涉及服务调用语义，归 `infra-service-api` 的 `infra.service.api.codec`。`ProtobufArgumentSerializationConfiguration` 和实现类放 `infra.service.api.codec.support`；Protobuf 用作可选的 RPC 参数编码，响应沿用现有编码契约。
- `infra.service.api` 提供 `Metadata`（随调用显式传递的元数据）、`ServiceMetadata`（服务标识、版本和接口等描述）和调用结果接口。`InvocationResults` 使用 Reactor 实现，`MetadataCodec` 直接接收 `ByteBuf`。
- `RpcRequest`、`RpcResponse` 位于 `infra.service.api.rpc`，不列入首版公共接口。
- 服务层共用 `infra.service.core.ServiceException`，客户端超时异常归 `infra.service.client`。传输层有独立的 `infra.service.remoting.RemotingException`。
- `infra.service.api.config.ResumeProperties` 由 provider 的服务器配置使用；连接恢复的实现留在 Remoting。服务端和客户端的同名 `InterceptorChain` 留在各自模块的包中。
- `Automatic-Module-Name` 统一按发布工件名转换，例如 `infra.service.api`、`infra.service.remoting.transport.tcp`。同步更新 Micrometer 等模块的单独声明。JPMS 模块名标识工件，Java 包名标识职责。

## 依赖方向与运行方式

下图描述目标生产依赖；箭头指向被依赖的模块，省略共同依赖的 TODAY Infrastructure 和第三方库。

```text
client       -> api, core, codec, discovery, remoting, remoting-transport-tcp
provider     -> api, core, codec, remoting, remoting-transport-tcp
micrometer   -> api, client（可选）, provider（可选）
registration -> api, core
discovery    -> core
api          -> codec

remoting-transport-tcp       -> remoting
remoting-transport-local     -> remoting
remoting-transport-websocket -> remoting
remoting-micrometer          -> remoting
```

Gradle 只用 `api` 暴露公开签名需要的依赖，例如 `ArgumentSerialization` 签名所用的 `Readable` / `Writable`；默认实现独用的依赖用 `implementation`。Remoting 核心只在测试中依赖具体传输，生产代码由传输模块依赖它。

- **调用**：应用通过 Java 接口声明服务。客户端负责代理、拦截和选择实例；服务端负责解析已暴露的方法、执行和编码结果。`ServiceChannelHandler` 是接入 Remoting 的适配处，连接建立、帧、背压与恢复归 Remoting。TCP 随默认客户端和服务端装配进入运行时；Local 用于进程内调用和集成测试，WebSocket 作为可独立选用的传输验证。调用结果和拦截器接口以服务调用语义为主，传输类型集中在接线与编解码处。
- **发现与注册**：`DiscoveryClient` 提供候选实例；`ServiceRegistry` 写入和撤销实例。注册模块目前通过 `ServicesProvider` 从 provider 获取本机服务列表。目标是在 API 定义只读的 `infra.service.api.ExportedServiceCatalog`，由 provider 在监听成功后提供可达地址、实际绑定端口与 `LocalServiceHolder` 的导出服务快照。注册生命周期的 phase 高于监听生命周期，因此先监听后注册、先注销后关闭；部分注册成功时按成功记录清理，重复启停不留下旧实例。没有启用外部注册时，可用静态实例发现接通两端。
- **调用生命周期**：继续采用单值、流式和仅完成三类调用结果；单值观察同一份结果，流按订阅需求发送，取消传到对应调用。`Metadata` 由发送方显式提供，接收方在释放入站缓冲区前生成独立快照；本地 attributes 留在当前进程。现有 Java 方法标识和 RPC 报文格式沿用现有实现；名称调整集中在模块、包、配置与构建入口。

## 配置与构建入口

| 职责 | 配置示例 |
| --- | --- |
| 客户端 | `infra.service.client.request-timeout` |
| 服务端 | `infra.service.server.port`、`infra.service.server.resume.enabled` |
| [RPC 观测](../infra-service-micrometer/README.md) | `infra.service.observation.enabled`、`infra.service.observation.client.enabled`、`infra.service.observation.provider.enabled` |
| 发现 | `infra.service.discovery.enabled`、`infra.service.discovery.simple.instances` |
| 注册生命周期 | `infra.service.registration.enabled`、`infra.service.registration.fail-fast` |
| 本地地址选择 | `infra.service.inet.use-only-site-local-interfaces` |
| MessagePack 策略属性 | `infra.service.codec.stringSizeLimit`、`infra.service.codec.stringCharset` |
| 示例注册服务 | `infra.service.samples.registry.simple.uri` 配置注册中心地址；`infra.service.samples.registry.simple.path` 配置 HTTP 路径，默认 `/services`。 |

后续计划为客户端与服务端自动配置分别提供 `infra.service.client.enabled` 和 `infra.service.server.enabled`；将 `ConditionalOnDiscoveryEnabled` 归到发现模块，发现开关只控制发现，注册开关只控制注册生命周期。默认客户端仍需要一个可用的实例来源（例如静态发现）。

- **依赖平台**：`infra-service-bom` 对齐同一批发布的 Services 运行库与 Starter。`infra-service-dependencies` 还导入 `cn.infra-tech:infra-bom` 和 Micrometer Tracing BOM，供需要同时管理基础框架版本的应用使用。
- **Gradle 插件**：ID 为 `cn.infra-tech.service`，实现类为 `infra.service.gradle.plugin.InfraServicePlugin`，实现工件为 `infra-service-gradle-plugin`。插件应用基础框架的应用插件，导入 `infra-service-dependencies`，注册 `serviceMetadata`、`serviceApplication` 扩展和 `generateServiceMetadata` 任务。
- **生成服务描述**：以主 source set 的编译产物为任务输入，任务依赖相应编译任务，由 `processResources` 收集独立输出目录里的 `META-INF/service-metadata.properties`。应用在 `serviceMetadata` 中显式声明 `serviceId`，生成的 `service.id` 不随 Gradle 项目改名而变。插件生成和运行时读取使用同一套 `service.*` 字段。框架资源 `META-INF/infra.strategies` 和 `AutoConfiguration.imports` 的文件路径遵循 TODAY Infrastructure 约定，资源中的类名按新包更新。
- **版本**：Services 独立发布，版本格式与 TODAY Infrastructure 一致，例如 `1.0-Draft.1-SNAPSHOT`、`1.0-Alpha.1`、`1.0`。通过已验证的基础框架版本约束和文档说明组合，双方的发布节奏独立。

未来应用侧的典型 Gradle 依赖（`infraServiceVersion` 为选定的 Services 版本）：

```groovy
dependencies {
  implementation platform("cn.infra-tech:infra-service-bom:$infraServiceVersion")
  implementation 'cn.infra-tech:infra-service-client'
}
```

提供端使用 `infra-service-provider`，有外部注册需求时再加 `infra-service-registration` 和对应适配。应用自己的业务接口可放在独立接口 JAR，避免仅为共享接口就引入整个服务端。技术栈现有默认实现和目标发布矩阵以 Java 17+ 运行、JDK 25 源码构建为基准。

## 实施验收

实施顺序：先定 Gradle 项目和发布坐标，再按模块移动 Java 包及资源，最后用独立示例验证消费、调用和注册。

1. **构建及发布身份**：目录、Gradle 路径、BOM 约束、POM、Gradle 插件标记和 JAR manifest 对齐。以独立示例工程从本地发布仓库用新坐标解析，验证 BOM 对基础框架和 Services 都能提供版本。
2. **类与资源归属**：每个包由一个生产 JAR 提供；检查自动配置和策略资源中的类名，确认 Gradle 插件生成的资源可被真实应用发现。
3. **调用与注册**：用静态发现跑通两进程 TCP 调用，再用 Local 验证流式背压、取消及请求元数据。用示例注册服务验证启动注册、下线注销和部分失败清理。使用含与不含 Protobuf 的 classpath 验证可选参数编码。
4. **能力说明**：README 首屏用 RPC、发现、注册介绍当前产品。动态配置标为实验，网关等对应实现有可运行示例后再进入产品能力列表。

## 对标项目

| 分类 | 项目 | 定位 | Maven `artifactId` 示例 |
| --- | --- | --- | --- |
| 微服务扩展 / 服务开发 | [Spring Cloud](https://spring.io/projects/spring-cloud) | Spring Boot 之上的分布式应用组件集合，覆盖配置、服务发现、负载均衡等通用能力。 | [`spring-cloud-dependencies`](https://github.com/spring-cloud/spring-cloud-release/blob/main/spring-cloud-dependencies/pom.xml)（BOM）、[`spring-cloud-starter-openfeign`](https://github.com/spring-cloud/spring-cloud-openfeign/blob/main/spring-cloud-starter-openfeign/pom.xml)（声明式客户端 starter） |
| 微服务扩展 / 服务开发 | [Spring Cloud Alibaba](https://github.com/alibaba/spring-cloud-alibaba/tree/2025.0.x) | Spring Cloud 的扩展，接入 Nacos 服务发现、Sentinel 流控等中间件能力。 | [`spring-cloud-alibaba-dependencies`](https://github.com/alibaba/spring-cloud-alibaba/blob/2025.0.x/spring-cloud-alibaba-dependencies/pom.xml)（BOM）、[`spring-cloud-starter-alibaba-nacos-discovery`](https://github.com/alibaba/spring-cloud-alibaba/blob/2025.0.x/spring-cloud-alibaba-starters/spring-cloud-starter-alibaba-nacos-discovery/pom.xml)（服务发现 starter） |
| 微服务扩展 / 服务开发 | [Apache ServiceComb Java Chassis](https://github.com/apache/servicecomb-java-chassis) | Java 微服务开发 SDK，涵盖服务注册与发现、动态路由和服务管理。 | [`java-chassis-core`](https://github.com/apache/servicecomb-java-chassis/blob/master/core/pom.xml)（核心）、[`provider-springmvc`](https://github.com/apache/servicecomb-java-chassis/blob/master/providers/provider-springmvc/pom.xml)（Spring MVC 服务提供端） |
| RPC / 协议 | [Apache Dubbo](https://dubbo.apache.org/en/overview/what/overview/) | 以 RPC 为核心的微服务框架，兼有服务发现、流量治理等能力。 | [`dubbo-bom`](https://github.com/apache/dubbo/blob/master/dubbo-bom/pom.xml)（BOM）、[`dubbo-registry-nacos`](https://github.com/apache/dubbo/blob/master/dubbo-registry/dubbo-registry-nacos/pom.xml)（注册中心适配） |
| RPC / 协议 | [SOFARPC](https://github.com/sofastack/sofa-rpc) | Java RPC 框架，支持多种通信协议、服务路由和负载均衡。 | [`sofa-rpc-all`](https://github.com/sofastack/sofa-rpc/blob/master/all/pom.xml)（聚合包） |
| RPC / 协议 | [gRPC](https://grpc.io/docs/what-is-grpc/introduction/) | 跨语言 RPC 框架，默认用 Protobuf 定义服务接口和消息格式，支持一元及流式调用。 | [`grpc-stub`](https://github.com/grpc/grpc-java#download)（Java 存根 API）、[`grpc-netty-shaded`](https://github.com/grpc/grpc-java#download)（隔离依赖的 Netty 传输实现） |
| RPC / 协议 | [RSocket](https://rsocket.io/about/protocol/) | 支持请求响应、流式通信和背压的二进制应用协议；Java 实现将协议核心与传输适配拆开。 | [`rsocket-core`](https://repo.maven.apache.org/maven2/io/rsocket/rsocket-core/maven-metadata.xml)（协议核心）、[`rsocket-transport-netty`](https://repo.maven.apache.org/maven2/io/rsocket/rsocket-transport-netty/maven-metadata.xml)（Netty 传输） |
| 相邻运行时 | [Dapr](https://github.com/dapr/dapr) | 独立运行的 sidecar，通过 HTTP 或 gRPC 提供服务调用、发布订阅、状态管理等能力。 | [`dapr-sdk`](https://github.com/dapr/java-sdk/blob/master/sdk/pom.xml)（Java 客户端 SDK） |

TODAY INFRA Services 的产品关系最接近 **Spring Cloud 与 Spring Boot**：作为已存在应用框架的分布式扩展。首期技术对标更接近 **Dubbo、SOFARPC** 的服务调用与发现；Remoting 的模块拆分可参考 **RSocket Java**。从 `spring-cloud-starter-openfeign` 到 `dubbo-registry-nacos`，共同的命名规律是保留可识别的产品前缀，再把职责写进后缀。
