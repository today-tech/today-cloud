# 仓库工作约定

## 格式与文档（必须遵守）

- 保留已有文件完整的版权头及 Apache 2.0 声明；重写文件不能丢失。新 Java 文件使用相邻文件的完整声明格式。
- 保留已有 `@author` 和 `@since` 的原始内容，重构、改名不修改作者或创建时间。新增类型补齐作者和创建日期，遵循相邻文件格式。
- 所有 Javadoc 使用多行 `/** ... */`，包括只有一句描述、一个 `@return` 或 `{@inheritDoc}` 的注释。禁止 `/** @return ... */`、`/** ... */` 这类单行 Javadoc。
- 保持原有多行代码块：方法、构造器、`if`、`try`、`catch`、`finally`、多语句 lambda 不压成一行；方法和字段之间保留空行。
- `.editorconfig`：UTF-8，Java/Groovy 使用 2 空格缩进和 LF，续行缩进为 8。保持原有 import 分组、排序和链式调用换行；不要顺便重排无关代码。
- Javadoc 和源码注释使用英文；模块使用说明、设计文章使用中文，技术名称与代码保留英文。
- Javadoc 说明真实生命周期：构造结果不等于执行完成，观察结果不应启动第二次调用；注明取消、线程与 buffer 所有权，不用过时的签名示例。

## 构建与验证

- 使用根目录 `./gradlew`。构建 toolchain 是 JDK 25，默认字节码 `--release 17`；README 的 JDK 17 标识不能当作构建 JDK 要求。配置见 `buildSrc/src/main/java/infra/service/build/JavaConventions.java`。
- 模块测试：`./gradlew :infra-service-provider:test --console=plain`；单类测试：`./gradlew :infra-service-provider:test --tests infra.service.provider.ServiceInterceptorTests --console=plain`。
- 跨结果/API/两端调用链的修改：`./gradlew :infra-service-api:test :infra-service-client:test :infra-service-provider:test --console=plain`。
- 文档检查：`./gradlew :infra-service-provider:javadoc --console=plain`，另运行 `git diff --check`。Javadoc 配置了 `failOnError = false`，任务成功不代表没有文档问题；外部链接可能让生成耗时较长。
- 测试只包含 `*Tests` / `*Test` 类，使用 JUnit Platform；默认 Netty leak detection 为 `paranoid`。沿用 Gradle 测试配置，不手动另配 JVM opens。
- 仓库优先解析 `mavenLocal()`，snapshot/dynamic 依赖缓存时间为零。依赖已缓存时可加 `--offline`；它不会阻止 Javadoc 工具访问外部文档链接。
- `infra.test.app.context.InfraTest` 的应用上下文测试需要模块测试 classpath 包含 `cn.infra-tech:infra-app`；`infra-test` 单独不足。

## 代码边界

- 已有 `.codegraph/` 索引，定位符号及调用链优先使用 CodeGraph；配置和文档用直接读取。
- `infra-service-api` 放共享请求元数据和结果契约；client/provider 各有自己的拦截链与上下文。两端同名 `InterceptorChain` / `DefaultInterceptorChain` 位于不同包，避免误导入。
- provider 调用接线在 `ServiceProviderAutoConfiguration`；`ServiceMethodResolver` 构建并缓存 `InvocableMethod`，方法预绑定 `ReturnValueHandler`。调用级参数、attributes、metadata 属于 `RemoteRequest`，不能放进共享方法或不可变链节点。
- 跨进程 `Metadata` 与本地 `AttributeAccessor` 分开。服务端在释放入站 Payload 前解码元数据，保存独立快照，不留已释放 ByteBuf 的 slice；本地 attributes 不自动发送。
- provider 边界与扩展方式见 `infra-service-provider/README.md`。公开接口不暴露 Mono 并不意味着默认实现已移除 Reactor；不要把未实现的流式接入或依赖移除写成完成状态。

## 提交时机

- **不要自动提交**。改完代码或文档后，先说明改动内容和验证结果，然后停下等待用户指示。
- 只有用户明确说出“提交”/“commit”/“amend”时才执行 `git commit`；不要因为“任务看起来完成了”就自行提交。
- 未经明确要求，不要执行 `git push`、创建 PR、打标签，也不要改写已有提交（`--amend`、`rebase`、`reset`）。
- 用户只要求改文件、写文档或做实验时，即使改动已经完整，也保持未提交状态。

## 提交信息（参考 https://gitmoji.dev）

- 使用 Gitmoji **短代码**开头，格式为 `:bug: 修复……`；依据提交的主要意图选择类型，而非根据是否含测试文件、是否来自上游来选。常见类型速查：
    - 行为：`:bug:` 缺陷修复；`:ambulance:` 紧急热修；`:sparkles:` 新功能；`:zap:` 性能；`:recycle:` 重构；`:boom:` 不兼容变更；`:t-rex:` 向后兼容；`:adhesive_bandage:` 小范围非关键修复。
    - 质量：`:white_check_mark:` 仅新增/修改通过的测试；`:test_tube:` 增加预期失败的测试；`:rotating_light:` 修复编译或 lint 警告；`:lock:` 安全/隐私修复；`:goal_net:` 错误捕获；`:safety_vest:` 校验；
      `:thread:` 并发。
    - 内容：`:memo:` 文档；`:art:` 代码结构/格式；`:pencil2:` 拼写；`:speech_balloon:` 文案/字面量；`:bulb:` 源码注释；`:globe_with_meridians:` 国际化；`:label:` 类型；`:loud_sound:` 添加日志；`:mute:` 删除日志。
    - 工程：`:wrench:` 配置；`:hammer:` 开发脚本；`:construction_worker:` CI 配置；`:green_heart:` 修复 CI；`:heavy_plus_sign:` 添加依赖；`:heavy_minus_sign:` 删除依赖；`:arrow_up:` 升级依赖；`:arrow_down:`
      降级依赖；`:pushpin:` 固定依赖版本；`:bricks:` 基础设施；`:technologist:` 开发体验。
    - 维护：`:fire:` 删除代码/文件；`:coffin:` 删除死代码；`:wastebasket:` 标记弃用；`:truck:` 移动/重命名；`:package:` 构建产物/包；`:page_facing_up:` 许可证；`:see_no_evil:` `.gitignore`；`:rewind:` 回滚；
      `:twisted_rightwards_arrows:` 合并。
    - 特定领域按实际变更选择：`:alien:` 外部 API 变更适配；`:building_construction:` 架构；`:necktie:` 业务逻辑；`:card_file_box:` 数据库；`:passport_control:` 授权；`:wheelchair:` 无障碍；
      `:children_crossing:` 易用性；`:iphone:` 响应式设计；`:airplane:` 离线；`:triangular_flag_on_post:` 特性开关；`:stethoscope:` 健康检查；`:chart_with_upwards_trend:` 分析/跟踪；`:mag:` SEO；`:seedling:`
      种子数据。
    - 其他场景：`:rocket:` 部署；`:bookmark:` 版本标签；`:tada:` 项目初始化；`:construction:` 进行中；`:lipstick:` UI 样式；`:bento:` 素材；`:camera_flash:` 快照；`:clown_face:` mock；`:egg:` 彩蛋；`:alembic:`
      实验；`:monocle_face:` 数据探索；`:busts_in_silhouette:` 贡献者；`:money_with_wings:` 赞助设施；`:dizzy:` 动画；`:beers:` / `:poop:` 属于非正式语义，不用于正常移植提交。
- 中文主题用一个动宾短句说清 **实际行为变化**，避免“同步上游”“迁移测试”之类过程描述。正文只在需要说明触发条件、修复机制、兼容取舍或上游溯源时补充，避免重复主题；不要写“逐项迁移上游
  BeanWrapperAutoGrowingTests 的……；infra-beans 对应测试全类通过”一类测试报告。
- 若上游原测试或文档与代码一同提交，以生产行为为主题；仅测试或仅文档的独立提交才分别用 `:white_check_mark:` 或 `:memo:`。测试映射、运行命令及结果集中写入批末归档，不塞进每个提交正文。代码、原测试及适用中文文档优先放在同一个目标提交，不人为拆分凑数。
- 提交信息可以按照上游的来，但是要保证中文

## Agent skills

### Issue tracker

Issue 和规格放在 `today-tech/infra-services` 的 GitHub Issues；读取或发布时参见 `docs/agents/issue-tracker.md`。

### Triage labels

分流 issue 时，按 `docs/agents/triage-labels.md` 将标准角色映射到 GitHub 标签。

### Domain docs

领域文档采用单上下文（single-context）布局；探索代码前，按 `docs/agents/domain.md` 查阅术语表和相关 ADR。
