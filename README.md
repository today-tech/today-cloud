# TODAY INFRA Services

[简体中文](README.md) | [English](README.en.md)

TODAY INFRA Services 是基于 TODAY INFRA 的 Java 分布式服务框架，面向服务提供方与调用方，提供服务暴露、远程调用、流式交互，以及服务注册与发现。

当前规划先完成分布式服务的基础运行时：让应用可以声明服务、暴露服务、调用远程服务，并通过注册与发现找到可用实例。配置中心、网关、容错治理、可观测性和安全能力在基础运行时稳定后分阶段加入。

![Java17](https://img.shields.io/badge/JDK-17+-success.svg)
[![Apache License 2.0](https://img.shields.io/github/license/today-tech/infra-services?color=blue)](./LICENSE)
[![Author](https://img.shields.io/badge/Author-TODAY-blue.svg)](https://github.com/TAKETODAY)

## 产品定位

```text
TODAY INFRA
├── TODAY Infrastructure
│   └── Java 应用基础框架
└── TODAY INFRA Services
    └── 分布式服务运行时与服务协作基础能力
```

TODAY Infrastructure 负责应用启动、依赖注入、Web 和数据访问等基础能力。TODAY INFRA Services 负责应用之间的服务协作，不替代业务应用本身，也不要求应用采用固定的注册中心或部署平台。

英文描述：

> TODAY INFRA Services is a distributed service framework for service exposure, remote invocation, streaming interaction, service registration, and service discovery on TODAY Infrastructure.

## 首阶段目标

首阶段围绕两个结果展开：

1. **服务调用可用**：两个基于 TODAY Infrastructure 的应用可以通过 Java 服务接口完成跨进程调用，并支持单值、流式和取消。
2. **服务实例可管理**：服务提供方可以注册服务实例，调用方可以发现实例并选择可用地址。

首阶段交付以下能力：

| 领域 | 交付内容 |
| --- | --- |
| 服务契约 | 服务接口元数据、方法识别、调用结果、跨进程 Metadata |
| 服务提供 | 服务接口暴露、方法解析、服务端执行器、返回值处理、服务端拦截器 |
| 服务调用 | 客户端代理、请求拦截器、超时、取消、单值调用、流式调用 |
| Remoting | request-response、request-stream、fire-and-forget、request-channel、TCP 和 WebSocket 传输 |
| 编解码 | MessagePack 基础格式、Protobuf 可选参数编码、可扩展的参数和返回值处理器 |
| 服务注册 | 注册契约、注册生命周期、启动注册、停止注销、注册事件 |
| 服务发现 | 发现契约、实例列表、组合发现、静态实例发现、客户端实例选择 |
| 构建支持 | BOM、服务元数据生成、客户端和提供端 Starter |

## 分阶段路线图

### 阶段 0：基础契约与 Remoting

**目标：** 建立稳定的跨进程调用基础，不把服务治理逻辑直接写进传输层。

主要工作：

- 固定服务接口元数据、方法标识和服务元数据模型；
- 完成 request-response、request-stream、fire-and-forget 和 request-channel 的调用模型；
- 明确单值结果、流式结果、完成结果的启动、观察、取消和失败语义；
- 完成 Metadata 的编码、解码、快照和 ByteBuf 所有权规则；
- 保持 Remoting、传输适配和服务调用适配之间的模块边界；
- 用 Local transport 验证调用语义，用 TCP 验证真实跨进程路径；
- 用 WebSocket 验证可选传输适配，不把 WebSocket 作为服务调用契约的一部分。

阶段验收：

- 同一个服务接口可以完成本地测试和两个进程之间的 TCP 调用；
- 单值观察不会重复执行服务方法；
- 流式调用遵守需求、取消和错误传播；
- 入站 Payload 释放后，调用 Metadata 仍然可以安全读取；
- 客户端和服务端不需要了解具体传输实现即可替换传输适配。

### 阶段 1：服务提供与远程调用

**目标：** 形成可以被应用直接使用的服务调用运行时。

主要工作：

- 完成 `infra-service-api`、`infra-service-client`、`infra-service-provider` 的公共接口；
- 提供服务接口声明、客户端代理和服务端暴露模型；
- 统一客户端与服务端的拦截器、请求上下文和调用结果边界；
- 提供默认 TCP 客户端和服务端配置；
- 支持服务端返回普通值、空值、异常、单值异步结果和流式结果；
- 提供服务元数据 Gradle 任务，生成 `META-INF/service-metadata.properties`；
- 提供 `infra-service-starter-client` 和 `infra-service-starter-provider`；
- 应用可以只选择客户端或只选择提供端，不因使用一个 Starter 而同时开启两种角色。

阶段验收：

- 一个应用只依赖客户端 Starter 即可调用远程服务；
- 一个应用只依赖提供端 Starter 即可暴露远程服务；
- 客户端和提供端可以独立启动和停止；
- 调用超时、取消和服务端异常能够在调用方得到明确结果；
- 应用不需要手动拼接底层 Remoting、Codec 和服务模块依赖。

### 阶段 2：服务注册与发现

**目标：** 让调用方从服务标识获得可用实例，让提供方在生命周期内正确登记和注销。

主要工作：

- 定义 `ServiceInstance`、`Registration`、`DiscoveryClient` 和 `ServiceRegistry` 契约；
- 统一服务 ID、实例 ID、主机、端口、协议、版本、区域和自定义元数据；
- 提供静态实例发现，支持本地开发和没有注册中心的部署；
- 提供简单 HTTP 注册中心示例，用于端到端测试；
- 支持服务启动后的注册和停止前的注销；
- 处理部分注册成功、重复启动、重复停止和注册中心不可用；
- 将服务端真实绑定地址传递给注册流程；
- 在客户端将发现结果交给实例选择模块，而不是把注册中心逻辑写进 RPC 客户端；
- 明确注册、发现和服务监听三个生命周期的启动顺序。

阶段验收：

- 提供端启动后可以登记全部导出服务；
- 客户端可以通过服务 ID 找到实例并完成调用；
- 提供端停止时可以注销已经成功登记的实例；
- 注册中心短暂不可用时，服务调用和注册重试行为有明确结果；
- 静态发现和 HTTP 发现都通过同一套 `DiscoveryClient` 契约接入。

### 阶段 3：调用可靠性与实例选择

**目标：** 在服务调用和发现稳定后，处理多实例环境下的调用可靠性。

主要工作：

- 轮询、随机、加权和同区域优先等实例选择策略；
- 实例健康状态和故障摘除；
- 请求超时、连接超时和服务端处理超时的分层配置；
- 有边界的重试、退避和幂等策略；
- 基于调用结果的熔断和恢复；
- 并发隔离、请求排队和资源上限；
- 优雅启动、预热、下线和连接排空；
- 通过接口注入策略，让实例选择和可靠性实现可以替换。

阶段验收：

- 一个实例故障时，调用方可以按照策略选择其他实例；
- 重试不会默认放大非幂等业务副作用；
- 超时和取消可以释放连接、订阅和相关资源；
- 下线实例不再接收新调用，正在执行的调用有明确的排空策略；
- 实例选择策略可以使用内存实现进行独立测试。

### 阶段 4：动态配置与服务入口

**目标：** 为多个服务提供统一的配置分发和外部流量接入能力。

主要工作：

- 外部化配置和按应用、环境、集群隔离的配置模型；
- 配置版本、变更通知和失败回滚；
- 配置敏感信息的访问控制；
- 服务发现集成的网关路由；
- HTTP 到服务调用的适配；
- 路由匹配、请求转发、限流入口和 WebSocket 转发；
- 网关与服务调用之间的 Metadata 和 Trace Context 传播。

阶段验收：

- 服务可以在不重新打包的情况下读取受控的外部配置；
- 配置变更失败不会覆盖最后一份有效配置；
- 网关可以按服务 ID 路由到发现到的实例；
- 网关错误、超时和取消行为与直接服务调用保持一致。

### 阶段 5：可观测性与安全

**目标：** 让分布式调用可以被定位、度量和保护。

主要工作：

- Micrometer 指标和调用耗时；
- OpenTelemetry Trace Context 传播；
- 日志关联 ID、服务名、实例 ID 和调用结果；
- 服务健康检查和就绪状态；
- TLS、mTLS 和服务身份；
- 服务到服务的认证、授权和权限策略；
- 安全审计事件和敏感 Metadata 处理规则。

阶段验收：

- 一次调用可以关联客户端、服务端和传输层的观测信息；
- 失败调用能够区分连接失败、超时、业务异常和取消；
- 未认证或未授权调用不能进入服务方法；
- Trace 和认证信息不会因为异步或流式调用丢失。

### 阶段 6：生态集成

**目标：** 降低生产应用接入不同基础设施的成本。

计划适配：

- Nacos、Consul、etcd 或其他注册中心；
- Kubernetes Service 和 Service Mesh；
- Kafka、RocketMQ 等消息与事件系统；
- 分布式任务、工作流和事务扩展；
- Testcontainers、集成测试和本地多服务运行工具；
- Java 以外语言的协议互操作。

每个外部系统使用独立 Adapter 模块，不把第三方客户端直接塞入核心服务模块。适配模块只有在有真实使用场景和端到端测试后才进入正式 BOM。

## 模块规划

仓库和 Gradle 根项目名为 `infra-services`。子模块和 Maven 工件使用 `infra-service-` 前缀，Java 包和配置属性使用 `infra.service` 前缀。

```text
TODAY INFRA Services
├── infra-service-bom
├── infra-service-dependencies
├── infra-service-core
├── infra-service-api
├── infra-service-client
├── infra-service-provider
├── infra-service-micrometer
├── infra-service-discovery
├── infra-service-registration
├── infra-service-codec
├── infra-service-remoting
├── infra-service-remoting-transport-*
├── infra-service-remoting-micrometer
├── infra-service-dynamic-config
├── infra-service-gateway
├── infra-service-starter-client
├── infra-service-starter-provider
├── infra-service-gradle-plugin
└── infra-service-samples
```

模块职责保持清晰：

- `infra-service-api` 只放调用契约、结果、Metadata 和公共编解码契约；
- `infra-service-client` 只处理调用方代理、请求和调用结果；
- `infra-service-provider` 只处理服务暴露、方法执行和响应；
- [`infra-service-micrometer`](infra-service-micrometer/README.md) 为 RPC 方法调用记录指标并传播追踪上下文；
- `infra-service-discovery` 只负责查找实例；
- `infra-service-registration` 只负责登记实例及其生命周期；
- `infra-service-remoting` 只负责传输协议、连接和帧；
- `infra-service-starter-*` 只聚合应用角色需要的依赖，不复制自动配置和业务实现；
- 注册中心、配置中心、网关和其他第三方集成使用独立 Adapter 模块。

## 应用接入方式

`infra-service-bom` 管理 Services 工件版本。以下示例导入 `infra-service-dependencies`，同时管理 TODAY Infrastructure 和 Services 的版本。

服务调用应用使用客户端 Starter：

```groovy
dependencies {
  implementation platform("cn.infra-tech:infra-service-dependencies:$infraServiceVersion")
  implementation "cn.infra-tech:infra-starter-application"
  implementation "cn.infra-tech:infra-service-starter-client"
}
```

服务提供应用使用提供端 Starter：

```groovy
dependencies {
  implementation platform("cn.infra-tech:infra-service-dependencies:$infraServiceVersion")
  implementation "cn.infra-tech:infra-starter-application"
  implementation "cn.infra-tech:infra-service-starter-provider"
}
```

注册和发现适配按照部署环境单独加入。应用可以直接依赖 `infra-service-*` 模块获得更细粒度的控制；Starter 负责常见应用角色的默认组合。

## 版本里程碑

版本里程碑按能力验收，不按模块数量验收：

| 里程碑 | 目标 |
| --- | --- |
| Draft | 固定服务调用、Remoting、Metadata、编解码和模块边界，允许 API 调整。 |
| Alpha | 完成服务提供与远程调用，Local 和 TCP 端到端测试通过，客户端和提供端 Starter 可用。 |
| Beta | 完成服务注册、服务发现、生命周期和至少一个可运行的注册中心示例。 |
| RC | 完成实例选择、超时、取消、优雅下线、错误模型和文档，冻结首版公共契约。 |
| 1.0 | 服务调用、注册和发现的核心契约稳定，并有独立示例验证基本生产路径。 |
| 1.x | 在不破坏核心契约的前提下增加配置、网关、可靠性、观测、安全和基础设施适配。 |

首个稳定版本的承诺范围是：**服务调用、服务提供、服务注册、服务发现和 Remoting 基础运行时**。配置中心、网关、熔断、分布式事务、消息和 Kubernetes 集成不作为首个稳定版本的前置条件，分别按后续阶段验收。

## 设计原则

- 先稳定服务调用契约，再扩展服务治理能力；
- 服务调用、注册发现、Remoting 和第三方适配保持独立模块；
- 默认实现提供合理路径，扩展点允许替换传输、发现、注册、实例选择和编解码；
- 配置、Metadata、日志上下文和 Trace Context 明确区分，不把本地属性隐式发送到远端；
- 生产行为通过服务调用接口验证，模块内部实现可以替换；
- 核心模块不绑定某个注册中心、网关、消息系统或部署平台；
- 先提供可运行的端到端示例，再将能力列为正式产品特性。
