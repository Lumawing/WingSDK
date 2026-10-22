# WingSDK CP 接入 Demo

这是与本地接入指南对应的 **Java、独立 Maven 工程**。在 Android Studio 选择 **Open → cp-demo 文件夹**，等待 Sync，运行 `app`。

使用 JDK 17。首次构建联网下载依赖并从 Wing 后台获取产品配置。测试产品为 `G1017`，包名为 `com.xyzytest.testtesttest`。

目前与指南统一为 `1.0.0`。上传前可用交付包内的 Maven 目录构建，线上使用需等维护方确认上传完成。此工程不引用 Wing 源码、不单独声明第三方依赖，不需要复制 `google-services.json`。

## 按这个顺序学习

| 步骤 | 指南 | 本工程 |
| --- | --- | --- |
| 1. 添加仓库和插件 | [接入指南 §2](../docs/QUICK_START.md) | `gradle.properties`、`settings.gradle.kts`、`app/build.gradle.kts` |
| 2. 开启 Debug、初始化 | [接入指南 §3](../docs/QUICK_START.md) | `GameApplication.java`，在 Manifest 注册 |
| 3. 看广告领奖 | [激励广告](../docs/cp/REWARDED.md) | `MainActivity.showRewarded()` |
| 4. 展示插屏 | [插屏广告](../docs/cp/INTERSTITIAL.md) | `MainActivity.showInterstitial()` |
| 5. 加载和展示开屏 | [开屏广告](../docs/cp/APP_OPEN.md) | `SplashActivity.java` |
| 6. 监听归因更新 | [归因接口](../docs/cp/ATTRIBUTION.md) | `MainActivity.observeAttribution()`、`releaseAttribution()` |
| 7. 调用非标准事件 | [事件上报](../docs/cp/EVENTS.md) | `MainActivity.reportRound()` |

Java 文件在 `app/src/main/java/com/lumawing/cpdemo/`。

SDK 调用与指南一致，页面文字、按钮、演示奖励计数属于业务示例。`DemoUi` 仅负责排版；`ConfigActivity` 是可选的完整配置调试页，普通 CP 接入无需复制。

## 启动后看什么

1. Application 自动初始化；启动页尝试开屏，失败或关闭直接进入首页。首次启动模块尚未就绪时，允许跳过广告，不循环等待。
2. 首页立刻显示归因文本，结果回来后刷新，不等待归因才进入应用。
3. 激励和插屏按钮直接调用 `show()`。没有可用广告时显示错误码，本次结束，不会稍后自动弹出。
4. “体验开屏启动页”重新进入同一开屏示例页，结束后返回原首页。
5. 演示奖励只在 `onReward()` 计数；即使页面已经销毁仍记录到应用数据，不发真实奖励。
6. 非标准事件固定返回 `WING-6001`，目前不发送。两个标准收益事件由 Wing 内部处理，没有手动上报按钮。
7. “查看完整配置”显示 SDK 当前生效的完整值，仅供自行联调。Android Studio 的 Logcat 可筛选 `WingSDK` 查看日志。

通过 `BuildConfig.DEBUG` 控制日志：Debug 包开启，Release 包关闭。Debug 不等于测试广告模式。

## 构建

```sh
./gradlew :app:assembleDebug
```

APK：`app/build/outputs/apk/debug/app-debug.apk`。

此 Demo 与原联调 Demo 使用同一个包名，安装时会替换原应用，不会同时出现两个图标。本次不自动安装或执行真机测试。

以后新版本上传并核验完成后，只修改 `gradle.properties` 的 `wingSdkVersion`，同步并重新构建。内部源码联调继续使用仓库根目录下的 `sample-app`；学习 CP 接入请打开本目录。

上传前可从交付包根目录运行：

```sh
cd cp-demo
./gradlew :app:assembleDebug -PwingMavenRepository="$(cd ../maven-repository && pwd)"
```

此命令仍消费 Maven 制品，不引用 SDK 源码。
