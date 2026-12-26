# 客户端调用扩展

## 运行完整示例

[ClientInvocationExampleTests](../infra-service-provider/src/test/java/infra/service/examples/ClientInvocationExampleTests.java)
在一个 JVM 内启动包裹服务和客户端，使用 Local transport 走完整的 RPC 编解码与拦截链。
示例放在 provider 的测试目录，直接使用当前工作区的 client、provider 和 Local transport，
无需注册中心、网络端口或预先发布本项目。在仓库根目录使用 JDK 25 运行：

```sh
./gradlew :infra-service-provider:test --tests infra.service.examples.ClientInvocationExampleTests --console=plain
```

先看 `connect()` 中的服务注册、Channel 和代理装配，再按场景阅读：

| 示例方法 | 可以观察到的行为 |
| --- | --- |
| `observeOneCallTwice` | 方法级拦截器写入 `tenant-id`，服务端读取 `shop-1`。两次观察 `Mono` 只产生一次 `start` 和一次 `complete`。 |
| `requestTwoParcelsThenCancel` | 从零需求开始，每次请求一个编号，收到 `1`、`2` 后取消，调用级拦截器收到 `onCancel`。 |
| `packWithTheProxy` | 调用 `parcels.pack(Flux.just(7, 8))`，依次收到 `packed 7`、`packed 8`、`sealed`。 |
| `packWithExplicitFlowControl` | 对同一方法直接创建 `ClientInvocation`，在 `onReady` 中发送编号，`halfClose()` 后继续接收 `sealed`。直接调用跳过方法级拦截器，启动时显式传入 `shop-2`。 |
| `sendPickupNotification` | 显式选择 `FIRE_AND_FORGET`，分别验证本地发送完成和服务端实际收到通知。 |

## 调用链

客户端执行分为方法级入口与调用级 SPI：

```text
DefaultServiceProxyFactory
  → ServiceMethodInvoker
    → ClientInterceptor / InterceptorChain
    → ClientInvocations 结果适配
      → ClientInvocationChannel.newInvocation(request)
      → ClientInvocationInterceptor 包装调用
      → ClientInvocation.start(listener, metadata)
      → 编码 / RemotingOperations / 响应解码
```

## 生命周期

Channel 是可复用工厂，每次 `newInvocation` 返回独立且尚未启动的调用对象。
创建不获取连接、不编码参数、不订阅网络。`start` 绑定 listener 并执行一次，重复启动
报错；metadata 在启动时保存独立快照。低层显式启动，高层方法调用在业务拦截链包装
结束后自动启动，观察结果不会再次发起 RPC。

这改变了原有 `Mono` 在首次订阅时启动的行为：调用代理方法后，即使没有订阅返回值，
也可能已经产生远端副作用。启动只表示调用已开始，服务端方法可能仍在等待调度。
对同一个 `Mono` 使用 `retry()` 只会再次观察原调用。确实需要每次订阅发起新调用时，
可以使用 `Mono.defer(() -> service.query(id))`，并确保业务允许重试。

`ClientInvocation` 消息使用 `Object`，内部管理 Payload 和 buffer。单值及响应流请求
发送完整 `Object[]` 参数；双向流发送输入元素。单值调用发送一条请求即可，随后
`halfClose`；双向流可在多个消息后半关闭，继续接收响应。

`request(n)` 追加响应需求，要求正数，终止事件不受需求限制。流式方法在调用时建立
订阅，但底层传输可能等待首次响应需求才发送请求。只有首个数据消费者可以请求响应，
后续订阅直接失败，不影响已有需求。调用结果在消费者接入前被取消时，首次订阅将收到
`CancellationException`。单值 future、Mono 等结果可重复观察同一次执行；收到单值后
等待 `onComplete` 确认调用成功，正常完成不会触发 `onCancel`。

`isReady` 和 `Listener.onReady` 表达发送许可。`request` 不授予发送许可。普通请求也
允许异步就绪。每次发送前都要检查 `isReady()`，不就绪时等待下次 `onReady` 通知；
强行调用 `sendMessage` 会被拒绝。默认双向流实现读取传输订阅的实际需求，同步回调
重入时，在上一条消息交给传输前暂停发送。Publisher 输入适配
最多预取一个元素，等待就绪后发送；输入完成调用 halfClose，输入失败取消调用并
保留错误，远端终止和本地取消都停止输入订阅。

取消可早于启动。提前取消后 start 只通知 onCancel，不建立传输。已启动调用的
onComplete、onError、onCancel 互斥；消息与 readiness 回调抛异常使调用失败。
终止回调不得抛异常。监听器回调串行执行，不绑定固定线程。回调中可以调用 `request`、
`sendMessage`、`halfClose` 和 `cancel`，应尽快返回。发送和半关闭由调用方串行执行。
fire-and-forget 完成只表示本地发送完成，不表示远端业务执行成功。

## 替换执行实现

注册 `ClientInvocationChannel` bean 即可替换默认 Remoting 实现。默认通道通过
`ServiceClientProperties` 设置单值 deadline，并使用可替换 MetadataCodec。
手动装配时建议先配置 `RemotingClientInvocationChannel`，再包装拦截器并传给
`ServiceMethodInvoker`。原构造器仍可用，`setRequestTimeout` 与 `setMetadataCodec`
会委托给直接持有的 `RemotingClientInvocationChannel`。自定义或已包装的 Channel
自行配置超时和 codec，在调用器上使用这两个配置方法会抛出 `IllegalStateException`。

## 调用级装饰

注册 `ClientInvocationInterceptor` bean 可以包装发送、启动、半关闭、取消和 listener。
列表顺序为最外层优先，包装必须在 start 前完成，不允许拦截器自行启动调用。

```java
ClientInvocationInterceptor interceptor = (request, next) ->
    new ForwardingClientInvocation(next.newInvocation(request)) {
      @Override
      public void start(Listener listener, Metadata metadata) {
        super.start(new ForwardingListener(listener) {
          @Override
          public void onMessage(Object message) {
            recordResponse(message);
            super.onMessage(message);
          }
        }, metadata);
      }

      @Override
      public void sendMessage(Object message) {
        recordRequest(message);
        super.sendMessage(message);
      }
    };
```

方法级 ClientInterceptor 继续负责参数、metadata、短路和结果装饰；调用级 interceptor
负责实际消息和调用事件。`ForwardingClientInvocation` 及 `ForwardingListener` 提供完整
委托，扩展者只需重写关心的方法。默认实现内部仍使用 Reactor，provider 当前仍使用
ServiceRequestExecutor 和 ServiceInterceptor，新的 SPI 在客户端接入。
