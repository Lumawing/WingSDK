# WingSDK CP 接入示例

接入步骤以[飞书接入指南](https://kcnpjo6q2x0w.feishu.cn/wiki/SUJvwWp41iIaN9knRpzc9xZcnlb)为准。

本工程使用 Groovy / Java、公开 Maven 仓库的 WingSDK 1.0.3（待上传）。产品 Code 为 `G1017`，包名为 `com.xyzytest.testtesttest`。

在 Android Studio 打开本目录，按指南选择构建环境。同步后运行 `app`，或在本目录执行：

```sh
./gradlew :app:assembleDebug
```

APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。Debug 包自动初始化并开启日志，页面提供归因结果、激励、插屏、开屏和自定义事件按钮。
