# WingSDK Android 接入指南

版本：**1.0.0（正式版本号，首轮线上公测）**。代码示例使用 Java，构建配置使用 Kotlin DSL（`.gradle.kts`）。

**配套可运行工程：[cp-demo](../cp-demo/README.md)。** 在 Android Studio 单独打开 `cp-demo` 文件夹。它按本文从线上 Maven 引入 SDK，初始化、广告、归因及事件调用均为 Java 示例。仓库内 `sample-app` 用于维护方源码联调，不作为 CP 接入模板。

## 1 获取 SDK

向 Wing 维护方获取 **产品 Code、登记包名及 Wing 版本**。Maven 下载地址为 `https://wing-maven.cn-sh2.ufileos.com/`，支持匿名下载，不需要账号或 Token。Gradle 自动下载 SDK 及对应第三方依赖。

本指南对应 `1.0.0`。请在维护方确认该版本上传完成后使用线上地址；上传前可将交付包内的 `maven-repository` 放到项目根目录，并将 `wingMavenRepository` 改为该目录的绝对路径。发布范围见 [1.0.0 说明](RELEASE_1.0.0.md)。

本文使用测试产品 `G1017`、包名 `com.xyzytest.testtesttest`。接入自己的产品时替换这两项。

| 环境 | 当前支持 |
| --- | --- |
| JDK / Gradle / AGP | 17 / 8.11.1 / 8.10.1 |
| compileSdk / minSdk | 36 / 不低于 24 |
| Kotlin 项目 | 已验证 Kotlin 2.2.21；Java 项目不需要 Kotlin 插件 |

首次构建需要联网。已有 Firebase、AF 或其他广告 SDK 的项目，由 Wing 维护方先确认兼容。

## 2 集成配置

### 2.1 配置仓库

在项目根目录 `gradle.properties` 中配置：

```properties
android.useAndroidX=true
wingSdkVersion=1.0.0
wingMavenRepository=https://wing-maven.cn-sh2.ufileos.com/
wingMavenAuthenticated=false
```

当前仓库保持 `wingMavenAuthenticated=false`，无需配置凭据。

在根目录 `settings.gradle.kts` 中合并以下配置，保留项目已有模块：

```kotlin
pluginManagement {
    val wingVersion = providers.gradleProperty("wingSdkVersion").get()
    plugins {
        id("com.lumawing.repositories") version wingVersion
        id("com.lumawing.sdk") version wingVersion
    }
    repositories {
        maven {
            name = "wingDownloads"
            url = uri(providers.gradleProperty("wingMavenRepository").get())
            if (providers.gradleProperty("wingMavenAuthenticated").orNull == "true")
                credentials(PasswordCredentials::class)
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("com.lumawing.repositories")
}
dependencyResolutionManagement {
    repositories {
        maven {
            name = "wingDownloads"
            url = uri(providers.gradleProperty("wingMavenRepository").get())
            if (providers.gradleProperty("wingMavenAuthenticated").orNull == "true")
                credentials(PasswordCredentials::class)
        }
    }
}
include(":app")
```

### 2.2 配置产品

在 `app/build.gradle.kts` 中合并以下配置：

```kotlin
plugins {
    id("com.android.application") // AGP 版本统一使用 8.10.1
    id("com.lumawing.sdk")
}
android {
    compileSdk = 36
    defaultConfig {
        applicationId = "com.xyzytest.testtesttest" // 后台登记的包名
        minSdk = 24
    }
}
wingSdk {
    productCode.set("G1017") // 后台分配的产品 Code
}
```

点击 **Sync Now**。后续升级只修改 `gradle.properties` 中的 `wingSdkVersion`，同步后重新打包发布应用；远程仓库方式不需要手动替换文件，开发压缩包方式仍需换用对应版本的仓库目录。

Wing 自动引入 Firebase、AF、TopOn 并处理后台配置。CP 不需要单独添加三方依赖、Google Services 插件、`google-services.json` 或 AdMob App ID。

## 3 初始化 SDK

在应用的 `Application.onCreate()` 中初始化一次。已有 Application 时，合并下面两行 Wing 调用即可：

```java
import android.app.Application;
import com.lumawing.sdk.WingSDK;

public class GameApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        WingSDK.setDebugEnabled(true); // 联调 true，发布 false
        WingSDK.initialize(this);
    }
}
```

新建 Application 时，在 `AndroidManifest.xml` 的现有 `<application>` 标签上注册，类名替换为自己的完整类名：

```xml
<application android:name="com.xyzytest.testtesttest.GameApplication">
    <!-- 保留项目原有内容 -->
</application>
```

Wing 先获取并校验配置，再初始化各平台。初始化后继续自己的业务，**不需要等待统一成功回调**；广告调用会通过自己的回调报告是否可用。

**归因也不要阻塞进入应用。** 归因结果异步返回，首次安装可能等待较长时间；先进入首页或游戏，再通过 `addAttributionListener()` 收到结果后刷新页面或业务状态。尚未返回或失败时继续业务，不要当成自然量。接入示例见[归因接口](cp/ATTRIBUTION.md)。

## 4 功能接入

按需要查看对应页面，各页面都包含接口说明和 Java 调用示例：

| 功能 | 文档 |
| --- | --- |
| 看广告领奖 | [激励广告](cp/REWARDED.md) |
| 业务间隙展示广告 | [插屏广告](cp/INTERSTITIAL.md) |
| 启动页展示广告 | [开屏广告](cp/APP_OPEN.md) |
| 标准收益、非标准事件 | [事件上报](cp/EVENTS.md) |
| AF 归因查询和监听 | [归因接口](cp/ATTRIBUTION.md) |
| 就绪查询、加载通知、多广告位、主动取消（按需） | [广告进阶用法](cp/ADVANCED_ADS.md) |

## 5 调试与升级

- **看日志：** 在 Android Studio 的 Logcat 中搜索 `WingSDK`。Debug 开启时输出详情；关闭后 Wing 错误日志只显示错误码。错误处理见[错误码表](DEBUG_AND_ERROR_CODES.md)。
- **升级：** 修改 `wingSdkVersion`，同步后重新打包发布。远程 Maven 自动下载对应版本；使用开发压缩包时还需替换仓库目录。三方版本由 Wing 维护。
- **接入成功的检查：** 构建通过、日志显示配置及模块状态、广告可展示、激励回调能正确发奖。收入到账需在平台后台另外确认。

本版用于首轮线上公测；验证范围见[发布说明](RELEASE_1.0.0.md)。完整参数与兼容说明见[接入参考](INTEGRATION.md)。
