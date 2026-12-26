# RPC 方法观测

`infra-service-micrometer` 在客户端和服务端各为一次方法调用创建一个 Micrometer Observation。
应用可以用同一份观测生成耗时指标和分布式追踪。连接、协议帧等传输层指标由 `infra-service-remoting-micrometer` 负责。

## 接入

在已有调用方或提供方应用中加入模块。`infra-service-client` 和 `infra-service-provider` 按应用角色分别引入。

```groovy
dependencies {
  implementation platform("cn.infra-tech:infra-service-dependencies:$infraServiceVersion")
  implementation 'cn.infra-tech:infra-service-micrometer'
  implementation 'io.micrometer:micrometer-core'
}
```

应用已有 `ObservationRegistry` 和指标或追踪 Handler 时，可以直接复用。模块不会新建 Registry、注册 Handler 或配置导出器。
下面演示如何为已有的 `MeterRegistry` 创建一个带计时器的 `ObservationRegistry` Bean：

```java
@Component
static ObservationRegistry observationRegistry(MeterRegistry meters) {
  var registry = ObservationRegistry.create();
  registry.observationConfig().observationHandler(DefaultMeterObservationHandler.builder(meters)
          .includeActiveObservationLongTaskTimer(true).build());
  return registry;
}
```

存在唯一可选用的 `ObservationRegistry` 时，自动配置按类路径分别注册
[`ObservationClientInterceptor`](src/main/java/infra/service/micrometer/client/ObservationClientInterceptor.java) 和
[`ObservationServiceInterceptor`](src/main/java/infra/service/micrometer/provider/ObservationServiceInterceptor.java)。
已有同类型拦截器 Bean 时相应配置退让。手动构建 `ServiceMethodInvoker` 或 `DefaultServiceRequestExecutor` 时，
将对应拦截器放在列表首位即可覆盖下游拦截器的短路返回和同步异常。

| 配置项 | 默认值 | 作用 |
| --- | --- | --- |
| `infra.service.observation.enabled` | `true` | 控制整个 RPC 观测自动配置 |
| `infra.service.observation.client.enabled` | `true` | 注册客户端观测拦截器 |
| `infra.service.observation.provider.enabled` | `true` | 注册服务端观测拦截器 |

## 指标与调用边界

| Timer | 起点 | 终点 |
| --- | --- | --- |
| `infra.service.client.requests` | 进入客户端方法拦截器 | 客户端调用结果终止；Fire-and-Forget 仅表示发送结束 |
| `infra.service.provider.requests` | 完成请求解码，进入服务端拦截器 | 方法执行结果终止，响应编码在此范围之外 |

默认标签为 `rpc.system=infra`、`service.id`、`rpc.service`（接口全名）、`rpc.method`、`rpc.type` 和 `rpc.outcome`。
`rpc.type` 对应 `REQUEST_RESPONSE`、`FIRE_AND_FORGET`、`RESPONSE_STREAMING` 或 `DUPLEX_STREAMING`；
没有传输信息的独立服务端请求记为 `UNKNOWN`。默认约定不会把参数、租户、凭证或追踪 ID 放入标签。
可分别提供 `ClientObservationConvention`、`ProviderObservationConvention` Bean 定制名称和标签。

`rpc.outcome` 在终止时写入：`SUCCESS`、`ERROR`、`TIMEOUT` 或 `CANCELLED`。失败和超时会记录异常，取消单独统计。
两端分别根据本地结果判断，例如客户端超时时，服务端可能收到取消。可选的 `.active` 长任务计时器只含开始时已知的标签。
拦截器监听原有 `InvocationResult.completion()`，不会主动启动调用或额外订阅。整个流计为一次调用，需求和取消由原订阅管理。
直接使用 `ClientInvocationChannel.newInvocation()` 会绕过客户端方法拦截链。

## 追踪与跨线程执行

使用 Micrometer Tracing 时，为应用选择追踪实现（例如 `io.micrometer:micrometer-tracing-bridge-otel`）。
如果 Registry 尚未配置传播 Handler，使用应用的 `Tracer` 和 `Propagator` 注册一次：

```java
registry.observationConfig()
        .observationHandler(new PropagatingSenderTracingObservationHandler<>(tracer, propagator))
        .observationHandler(new PropagatingReceiverTracingObservationHandler<>(tracer, propagator));
```

客户端通过 `Metadata.set` 替换传播器写入的同名字段，服务端从解码后的不可变快照提取父上下文。
使用 W3C 时，无需再由业务拦截器追加 `traceparent`。双向流只在首帧携带元数据，本地 attributes 不会发送。

服务端在实际启动单值调用或订阅流时恢复当前 Observation，并在同一线程退出作用域。
业务代码使用 Reactor 的 `publishOn` 等操作切换线程并继续调用下游服务时，应用应在启动阶段启用
`Hooks.enableAutomaticContextPropagation()`。该开关对整个 JVM 生效，模块不会自行修改它。
自建线程池需要应用自行传递上下文。

## 运行示例

[`ServiceObservationIntegrationTests`](src/test/java/infra/service/micrometer/ServiceObservationIntegrationTests.java)
使用 Local transport、真实 RPC 编解码、`SimpleMeterRegistry` 和 OpenTelemetry 内存导出器，无需外部 Collector。
其中 `checkout` 调用 `price`，验证同一 Trace 下 `CLIENT → SERVER → CLIENT → SERVER` 四个 Span 的父子关系。

```shell
./gradlew :infra-service-micrometer:test --console=plain
```
