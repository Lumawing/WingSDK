# WingSDK Android

当前发行版本 `1.0.0`（首轮线上公测），面向外部 CP 的统一 Android SDK。Kotlin 实现，Java/Kotlin 均可调用；三方参数、初始化、广告适配器、归因和标准收益处理由 Wing 维护。

学习 CP 接入请单独打开 [cp-demo](cp-demo/README.md)：与指南统一消费 `1.0.0` Maven 制品，上传前使用交付包内仓库，提供可运行 Java 示例。`sample-app` 保留用于内部源码联调。

首版代码、独立 Demo 和 Maven 发布任务已建立。当前进入首轮线上应用接入公测，真实平台验收状态见 [验证记录](docs/VALIDATION.md)，不能将编译通过视为广告填充、归因或收入到账通过。

## 已实现

- 初始化先请求自有后台，校验产品、包名、平台与包内身份；合法快照回退、前台刷新、有限恢复和模块独立降级；`initialize(application)` 无必接成功回调，各平台独立就绪，取消统一的 10 秒初始化失败期限。
- Firebase Analytics、AppsFlyer 安装归因及事件、TopOn 激励、插屏、开屏；横幅和原生仅保留占位接口，视频流暂未实现。
- 沿用短剧完整 TopOn 广告源和 TopOn → MAX 链路；版本由 Wing 固定，CP 无需维护三方清单。
- 广告位按需配置；未配置类型返回 `WING-3001`，同类多位需显式选择。
- 自动 `ad_impression` / `ad_impression_001`，十进制计算、去重、SQLite 事务、分用户累计。仅激励/插屏进入标准事件；Firebase 和 AF 的 001 共用拦截、扣量后的净值，达到 0.01 USD 成对生成。
- 收益明确未提交时有界重试，结果不确定时隔离诊断；固定长度事件标识、按展示去重，AF 请求结果可观察。
- 归因查询及可释放监听；默认关闭的 Debug 开关；Wing 错误日志关闭详情时仅输出错误码。
- 非标准 `trackEvent` 仅返回 `NOT_IMPLEMENTED / WING-6001`，不处理或发送业务事件。
- 构建插件自动生成必要资源、Manifest 与包内快照，绑定运行库，检查固定三方组合；包含独立 Maven 消费工程。

## 本地开始

工具链固定：JDK 17、Gradle 8.11.1、AGP 8.10.1、Kotlin 2.2.21、compileSdk/targetSdk 36、minSdk 24。配置本机 `JAVA_HOME` 和 Android SDK（`local.properties` 或 `ANDROID_HOME`）。

```sh
./gradlew :wing-core:testDebugUnitTest :wing-gradle-plugin:test
./gradlew :sample-app:assembleDebug :sample-app:assembleRelease
```

Demo 包名 `com.xyzytest.testtesttest`，产品 `G1017`。首次联网构建读取后台配置，真实快照仅保存在被忽略的 `.wing/` 和构建目录；不要提交这些文件。Debug APK 位于 `sample-app/build/outputs/apk/debug/`，Release 为未签名混淆包。

2026-10-20 0.1.8-dev 的 139 项 Android/插件自动测试、Demo 与独立 Java CP 工程的 Debug/混淆 Release 构建、Lint 和严格缺失类检查通过；另有此前通过的 6 项发布门禁测试。七个厂商可选类型经过字节码审查和回退测试，采用精确 consumer 规则，详见 [类型审查](docs/VENDOR_OPTIONAL_TYPES.md)。用户确认真机功能已测完，停止重复测试；本轮实际观察与未覆盖范围分开记录于 [验证记录](docs/VALIDATION.md)。`./gradlew packageWingLocal` 生成包含当前版本 Maven 制品、Java Demo 和指南的交付压缩包，位于 `build/distributions/`；不代表正式发布验收通过。

激励和插屏使用 TopOn 官方全自动加载，按广告位共享缓存；CP 控制实际展示，运营无需额外打开全自动加载开关，具体见 [广告接入契约](docs/INTEGRATION.md#广告激励插屏开屏)。

Demo 启动时在 Application 中自动开启 Debug 并初始化，Wing 自动获取和校验后台配置。页面实时显示归因结果，并提供激励、插屏、开屏三个播放按钮。Wing 在创建 SDK 前检查主进程，后台调用自动转到主线程；三方采用默认广告标识符和个性化参数，未增加用户选择流程。Debug 开关与测试广告模式无关；真实请求须使用平台测试设备或对应测试设置。

## CP 接入

第一次接入请看 [Android 接入指南](docs/QUICK_START.md)，包含集成初始化、三种广告、事件上报和归因接口的独立示例。

正式交付采用 Maven 和同版本的两个 Wing 插件：Settings 插件维护依赖仓库入口，App 插件维护运行库、构建参数和依赖检查。CP 填产品 Code 并调用 Wing API，不直接声明 Firebase、AF 或 TopOn 依赖。

```kotlin
// app/build.gradle.kts；先按接入指南配置 Wing Maven 和 Settings 插件
plugins {
    id("com.android.application")
    id("com.lumawing.sdk") // 版本统一配置在 gradle.properties 的 wingSdkVersion
}
wingSdk { productCode.set("G1017") }
```

完整步骤、Java/Kotlin 调用及本地 Maven 消费验证见 [接入与构建指南](docs/INTEGRATION.md)。`1.0.0` 下载根地址为 `https://wing-maven.cn-sh2.ufileos.com/`，需维护方上传后使用。已上线旧版保持不变。当前发布范围和维护方上传步骤见 [1.0.0 发布说明](docs/RELEASE_1.0.0.md)。

## 维护边界

后台可更新已支持的广告位与收益策略。代码修复、升级或替换三方依赖需要新 Wing 版本，CP 更新 Wing 版本后重新打包发布。不会远程下载执行原生代码。

V1 明确要求 Firebase、AF、TopOn 配置完整，空值返回配置错误；未来可选平台通过新协议与适配器扩展，不能把 V1 空值静默解释为停用。当前 Wing 管理默认 Firebase 实例；已有其他 Firebase 功能的宿主需要由 Wing 维护方协调，插件会提前阻止不兼容接入。

AF 两个标准事件均使用 `af_revenue` / `af_currency`，Firebase 使用 `value` / `currency`。两个平台的 001 共用净累计金额；同时生成不代表同时到账，见 [收益流程](docs/ARCHITECTURE.md#标准收益流程)。

## 文档

- [发布维护与自动验证](docs/RELEASING.md)
- [版本变更](docs/CHANGELOG.md)
- [交付标准](docs/DELIVERY_STANDARD.md)
- [基础架构](docs/ARCHITECTURE.md)
- [接入与构建](docs/INTEGRATION.md)
- [Debug 与错误码](docs/DEBUG_AND_ERROR_CODES.md)
- [独立 Demo](docs/DEMO_AND_SETUP.md)
- [验证记录与发布门槛](docs/VALIDATION.md)
- [方案决策](docs/OPEN_DECISIONS.md)
