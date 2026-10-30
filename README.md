# WingSDK Android

当前待发布版本：**1.0.3**。对外已上传版本：1.0.2。未经上传后校验，不将本地构建标记为线上可用。

外部 CP 的接入教程统一维护在[原飞书接入指南](https://kcnpjo6q2x0w.feishu.cn/wiki/SUJvwWp41iIaN9knRpzc9xZcnlb)。使用 Groovy 构建配置和 Java 示例；本仓库中的旧教程仅作历史参考。

## 本次变化

- 广告加载失败统一记录一次诊断，保留完整子错误和各调用方回调。
- 构建插件不再限制唯一工具链组合；最低条件和已验证组合统一读取 `wing-gradle-plugin/src/main/resources/wing-compatibility.json`。
- 初始化、归因、广告接口、自定义事件和标准收益口径保持不变。

## 工程

- `wingsdk`：CP 依赖入口，传递引入 API、核心及三个适配器。
- `wing-gradle-plugin`：仓库、版本、产品配置、依赖校验及升级任务。
- `cp-demo`：独立 Groovy / Java Maven 消费工程，按飞书指南接入。
- `sample-app`：维护方源码联调工程。
- `integration-smoke`：发布制品独立消费验证。

SDK 自动拉取并校验后台配置，管理 Firebase、AF 和 TopOn。激励、插屏自动预加载；开屏按需加载。归因异步通知，不阻塞应用启动。

两个标准收益事件由 Wing 自动处理，仅包含激励和插屏。Firebase 与 AF 的 `ad_impression_001` 共用拦截、扣量后的累计值。自定义 `trackEvent` 上报 Wing 数据服务：最多十个参数，校验错误明确返回，不缓存、不重试、不转发 Firebase / AF。

## 维护验证

本仓库默认 JDK 17、Gradle 8.11.1、AGP 8.10.1。独立消费矩阵另外验证其他声明的组合，保留宿主 targetSdk、签名、渠道及 Java 编译级别。

```sh
python3 -m unittest discover -s scripts/tests
python3 scripts/verify_delivery.py --strict-release
```

构建验证涵盖单元测试、插件测试、Java / Kotlin 与 Groovy / Kotlin DSL、Debug / 混淆 Release、Lint、第三方缺失类、制品内容及工具链矩阵。报告位于 `build/reports/delivery` 和 `build/distributions`。使用 `--fixture` 的制品不得用于真实运行验收或发布。

发布维护见 [RELEASING.md](docs/RELEASING.md)，变更见 [CHANGELOG.md](docs/CHANGELOG.md)。不覆盖已发布版本；发布到 Maven 不会动态更新已安装应用。
