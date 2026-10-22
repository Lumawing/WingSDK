# WingSDK 接入与构建

当前版本 `1.0.0`。以下是已实现的实际接口与构建方式。

## Maven 接入

维护方先发布 Wing 运行库、全部内部模块、构建插件及两种插件标记到同一个 Maven 仓库。CP 只维护 Wing 仓库和 Wing 发布版本；三方仓库列表由 Settings 插件提供。下载地址为 `https://wing-maven.cn-sh2.ufileos.com/`，支持匿名读取；1.0.0 须上传完成后使用线上地址，公测范围见 RELEASE_1.0.0.md。

仓库、认证以及 `gradle.properties` 中唯一的 `wingSdkVersion` 配置，直接采用 [简明接入指南第 2 节](QUICK_START.md#2-集成配置)。Settings 中为两个插件统一指定此版本，App 中无需重复填写版本号。

```kotlin
// app/build.gradle.kts
plugins {
    id("com.android.application") version "8.10.1"
    // Kotlin 宿主按需应用 org.jetbrains.kotlin.android 2.2.21；纯 Java 不需要。
    id("com.lumawing.sdk")
}
android {
    namespace = "你的宿主命名空间"
    compileSdk = 36
    defaultConfig {
        applicationId = "后台登记的包名"
        minSdk = 24
        targetSdk = 36
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
wingSdk { productCode.set("后台产品 Code") }
```

宿主需启用 `android.useAndroidX=true`。两个 Wing 插件共用 wingSdkVersion；App 插件自动引入同版 `com.lumawing:wingsdk`，CP 不另外声明三方依赖或 Google Services 插件，也不下载 `google-services.json`。

本版插件仅认证 Gradle 8.11.1 / AGP 8.10.1，偏离时返回 WING-8004。已有 Firebase、广告或 AF 集成的宿主，由 Wing 维护方处理首次兼容与初始化所有权，CP 不需要自行排查三方组合。当前检测到其他 Firebase 功能模块时返回 WING-8003，不支持静默共用另一默认 Firebase 项目。

## 初始化和模块状态

```kotlin
import com.lumawing.sdk.WingSDK
import com.lumawing.sdk.api.*

WingSDK.setDebugEnabled(true) // 开发联调；默认 false
WingSDK.addStatusListener { report ->
    // report.state、modules、configSource、errors；根据具体能力继续业务。
}
WingSDK.initialize(application) // 不要求传入或等待初始化成功回调
```

不需要继承 Wing Application / Activity。建议在 Application 中调用初始化。合法配置校验通过后，Wing 自动分别启动 Firebase、AF、TopOn；CP 无需提交额外授权状态。并发初始化共享一次配置请求，重复调用不会重启仍在初始化的模块。状态监听可选；后续就绪、失败与恢复均通过状态监听通知。

兼容保留 `initialize(application, listener)`：可选回调在本轮首次配置处理结束后报告一次当前状态，不等待所有平台完成；报告可能是 `INITIALIZING`、`READY`、`DEGRADED` 或 `FAILED`。后续模块结果不会重复触发该回调。

AF 在配置完成后使用有效的前台 Activity 启动；后台完成配置时等待下次 Activity 恢复，CP 不需要额外调用。模块没有统一的 10 秒失败期限；平台未回调时保持 `INITIALIZING`，迟到成功仍有效。各能力独立可用，例如 AF 初始化中时，TopOn 已就绪即可加载广告；广告模块未就绪则从广告回调返回 `WING-2004`，CP 继续业务。配置请求仍保留 5 秒期限和合法快照回退。

`READY` 是可选诊断汇总，CP 不需要等待该总体状态再调用接口；它代表客户端配置模块具备调用条件，不证明账号、填充和服务端到账；`DEGRADED` 可包含仍可用的能力。配置或某个平台失败不会结束宿主进程。

当前不支持同一进程切换产品。产品 Code 由插件生成，初始化不再次传入 Code。默认用户 ID 为空；需要业务身份时调用 `setUserId` / `clearUserId`，不要把 AF UID 当作统一业务 ID。

## 从 0.1.2-dev 更新

0.1.3-dev 移除了开发期的 `setConsent`、`WingConsent` 和 `WingChoice`。已有试接工程删除这一步即可；Demo 已移除“测试授权”和“撤销全部授权”按钮。初始化、广告、归因和收益均不再由 CP 授权开关控制。`WAITING_CONSENT`、`CONSENT_REQUIRED / WING-2006` 等旧枚举编号保留兼容，但当前运行流程不产生这些结果。

## 从 0.1.3-dev 更新

当前版本按已确认的非欧洲发布范围采用厂商默认参数：移除 Firebase 广告 ID 禁用和固定广告相关 DENIED、AF 广告标识符禁用、TopOn 固定非个性化及 GDPR 限制。Firebase 仍在配置有效后初始化并开启 Analytics；不调用 setConsent 或传入合成同意对象，不新增用户选择、CMP、弹窗或地区判断。现有自动页面上报设置和收益算法不变。

旧开发版写入的 Firebase 等厂商状态可能跨启动保留；删除设置调用不等于重置已有安装。新版全新安装和覆盖升级需分开验收，Wing 不清除宿主数据或厂商偏好。本轮不做真机验证。[Firebase 设置持久化说明](https://firebase.google.com/docs/reference/android/com/google/firebase/analytics/FirebaseAnalytics)

Wing 在构造三方适配器和核心之前判断当前进程，并把初始化转到主线程。主进程以宿主 Application 的 processName 为准，支持自定义主进程名；子进程调用报告 WING-2009，不构造核心、不拉配置、不启动三方、不自动重试。无法识别进程时报告可重试的 WING-2010。错误由状态查询、可选回调和状态监听提供，非 Debug 日志仅含错误码。

AF 适配器内置 Google Play Install Referrer 2.2，构建插件校验版本；TopOn 所需的可选 org.apache.http.legacy 声明由 Wing 合并。CP 接入步骤不增加。

## AF 归因

归因结果异步返回，首次安装可能等待较长时间，没有固定返回时限。**先进入应用，再监听结果刷新，不要等待归因才跳转首页、加载游戏或解除启动遮罩。** SDK 初始化完成不代表归因已返回；`UNKNOWN` 或失败时继续不依赖归因的业务，不把它当成自然量。页面销毁后取消监听，新页面注册时会先收到当前结果。

```kotlin
val subscription = WingSDK.addAttributionListener(object : WingAttributionListener {
    override fun onChanged(result: WingAttributionResult) {
        if (result.status == WingAttributionStatus.UNKNOWN) return // 可显示“归因获取中”，不阻塞业务
        // 在已进入的页面刷新归因或相关业务状态，不重复跳转首页或执行一次性业务。
        // ORGANIC / NON_ORGANIC，mediaSource、campaign、source。
    }
    override fun onError(error: WingError) { /* 继续业务，保留已有有效结果，不当成自然量 */ }
})
val current = WingSDK.getAttribution()
subscription.close() // 页面或观察者释放时调用
```

支持初始化前订阅，先通知当前状态。有效结果去重并按安装和平台身份缓存；引擎释放后忽略迟到结果。归因回调不阻塞 SDK 初始化。当前仅包含安装归因，不包含深链路接口。

## 广告：激励、插屏、开屏

```kotlin
// 用户触发、页面在前台时调用。激励和插屏已自动预加载。
WingSDK.rewarded().show(activity, object : WingAdListener {
    override fun onReward() { /* 唯一发奖信号；可以晚于 onClosed */ }
    override fun onClosed() { /* 本次展示结束 */ }
    override fun onError(error: WingError) { /* 根据错误码结束等待，继续业务 */ }
})
```

普通激励、插屏接入无需保存对象、手动加载、先查询或手动释放；未就绪由 `onError` 通知。需要加载通知或主动取消时见[广告进阶用法](cp/ADVANCED_ADS.md)。开屏需要显式加载后展示，见[开屏示例](cp/APP_OPEN.md)；Activity 销毁时 Wing 自动取消其加载等待、清理未展示的开屏资源。

横幅和原生保留 `banner()` / `nativeAd()` 框架，查询、加载、展示均返回 WING-3014，不创建三方广告对象；Demo 隐藏这两种格式。视频流暂未提供公开入口。激励视频属于本次保留的激励格式。

同类唯一位自动选；无位返回 WING-3001，多位返回 WING-3004。指定位置时，通过 `getPlacements(type)` 取得 `WingAdPlacement` 后传入工厂，不由 CP 填真实广告位 ID。新句柄使用过期配置引用返回 WING-3006；已绑定句柄在同一 ID/类型仍存在时保留，策略变化不会清空缓存。删除或改变广告位会停止后续使用，正在展示的广告完成后再释放。

激励和插屏采用 TopOn 官方 AutoAd：在可观察到的前台 Activity 中，为配置内每个广告位注册一次；CP 显式 `load` 也可启动注册。TopOn 负责自动补充、重试、缓存有效期，Wing 不再叠加 2/4/8 秒加载循环。没有有效 Activity 时暂缓注册，不使用 Application 代替 Activity。多个句柄共享广告位缓存，创建句柄和查询均不消费缓存。缓存由 TopOn 保存在当前进程，Wing 不自行持久化广告素材。

`load` 是一次有结果的等待：激励/插屏最多等待 30 秒，超时只结束该次等待，不销毁自动缓存、不停止 TopOn；后续填充可由新请求或查询使用。`onLoaded` 不是永久可用保证。`getAvailability()` 应在主线程调用，后台线程保守返回 ready=false，不跨线程访问三方。`show` 会再次检查实时可用性，未就绪立即返回错误，不排队、不给未来填充安排自动弹出。

三个格式共用全屏互斥。播放中再次 load 同一位返回 WING-3007，不销毁展示对象。句柄可在正常关闭后继续复用；调用 `close()` 后不能复用该句柄，但不清空共享自动缓存、不强制关闭已展示广告，也不提前释放全屏互斥。CP 应把奖励处理放在可独立于页面存活的业务回调里。

每次展示使用独立回调会话，奖励最多通知一次，不以关闭代替发奖。为兼容三方关闭后才通知奖励，关闭后最多保留原会话回调 30 秒；收到奖励即释放，超过该保留期忽略迟到奖励。该期限是 Wing 的回调保留策略，不是播放时长限制，也不是 TopOn 的奖励时序保证。上一条广告的回调不会转给下一条广告。

开屏由 CP 决定冷启动或热启动场景，显式加载与展示；Wing 和 TopOn 的等待期限均为 6 秒。超时取消本次开屏请求并忽略迟到结果，业务继续，后续可重新请求。开屏省略容器时由 Wing 添加全屏容器；自定义容器必须挂在当前 Activity 窗口内、可见且可见面积至少占窗口 75%，否则返回 WING-3015。页面销毁取消该页面的等待请求；在 A 页面加载、B 页面展示时，A 销毁不会误取消 B 的展示。

### 运营需要配置什么

全自动加载由 Wing 客户端 API 开启，官方接入步骤不要求运营额外开启“全自动加载”后台开关。TopOn 后台仍需正确配置激励/插屏广告位、开启投放、配置广告源及瀑布流/竞价；Wing 后台配置对应类型与广告位 ID。频控、流量分组和广告源开关仍会影响填充；自动加载不等于保证填充或自动展示。MAX 链路仍使用原有后台广告源配置。

依据：[TopOn 全自动加载](https://help.toponad.net/cn/docs/quan-zi-dong-jia-zai)、[TopOn 开屏](https://help.toponad.net/cn/docs/kai-ping-guang-gao)。本版收入监听随 AutoAd 每次 show 传入，原有 PaidImpression 转换、扣量、拦截、累计和移交逻辑保持原样。

## 标准和非标准事件

标准收益来自 TopOn 的收入回调，CP 不调用业务埋点入口生成标准广告收益。

- 标准事件只包含激励和插屏，开屏不纳入。Firebase 单次为原始收益 / 原币。
- AF 先比较原始美元 eCPM，再计算 `raw × (1 - deduction / 100)`；未通过拦截整次不进入 AF。
- Firebase 与 AF 的 001 共用拦截、扣量后的净美元余额，达到 0.01 时成对生成同额全额批次；100% 扣量不增长累计余额。平台实际到账时间不保证一致。
- AF 单次与 001 均使用 `af_revenue` 与 `af_currency`；Firebase 单次与 001 均使用 `value` 与 `currency`。
- Wing 账本与平台移交采用事务，无法判断是否完成移交的记录不盲目重发；不承诺三方服务端严格一次。

```kotlin
val result = WingSDK.trackEvent("w_round", mapOf("round" to 1))
// 固定 accepted=false，error.code="WING-6001"，无业务事件网络或队列。
```

## Java

```java
WingSDK.setDebugEnabled(true);
WingSDK.initialize(application);
// 在用户触发点调用，无需保留对象或手动释放。
WingSDK.rewarded().show(activity, new WingAdListener() {
    @Override public void onReward() { /* 调用业务层发奖 */ }
    @Override public void onClosed() { /* 恢复业务 */ }
    @Override public void onError(WingError error) { /* error.getCode() */ }
});
```

与接入指南配套的可运行 Java Maven 工程位于 [cp-demo](../cp-demo/README.md)，在 Android Studio 单独打开该目录即可；它使用线上 SDK，不依赖源码工程。`sample-app` 用于维护方源码联调，`integration-smoke` 用于自动编译及混淆检查。

## 构建快照与本地发布

联网构建在任务执行时请求后台，每个 Variant 生成配置、Firebase 资源和 Manifest，缓存于 `.wing/config/<variant>.json`。这类客户端参数会进入 APK，不能当作服务端私钥。AAR 本身不含产品专属快照。

CI 或历史构建可指定事先存档的完整快照：

```kotlin
wingSdk {
    productCode.set("G1017")
    snapshotFile.set(rootProject.layout.projectDirectory.file(".wing/config/debug.json"))
}
```

快照为 `{ "fetched_at": 毫秒时间戳, "config": 后台原始对象 }`，校验最长 7 天。使用 `--offline` 时插件只读本地快照；Gradle 依赖本身也须已缓存。历史快照超期不可直接重新作为现行发布依据，应重新核验后台并取得有效快照。

```sh
./gradlew publishReleasePublicationToWingLocalRepository \
  :wing-gradle-plugin:publishAllPublicationsToWingLocalRepository \
  :wing-gradle-plugin:repositories:publishAllPublicationsToWingLocalRepository
./gradlew -p integration-smoke :app:assembleDebug
```

本地仓库 `build/maven-repository/` 包含六个 Android 库、源码、POM/Gradle 元数据、两个插件实现和插件标记。独立消费工程没有 `project` 依赖，也没有手写三方依赖，用于验证实际交付链路。

`./gradlew packageWingLocal` 会将当前版本的 Maven 制品和文档打包为 `build/distributions/WingSDK-0.1.7-dev-local-maven.zip`。本地试接可解压后用 `maven { url = uri("解压目录/maven-repository") }` 作为 Wing 仓库，仍由插件自动维护三方依赖。不要只取其中单个 AAR。

通知权限声明由 Wing 合并，以满足所含广告下载工具的声明要求；Wing 不发起通知权限弹窗，也不以通知授权作为初始化或广告展示的前置条件。宿主自身的通知业务仍由宿主处理。

唯一版本源为根目录 `wing-version.properties`；插件将同一版本绑定到运行库和生成信息。正式发布时还需同步消费示例中的 Wing 插件版本、变更记录及兼容矩阵；已发布的版本不能覆盖。开发版的本地制品允许重建，不直接作为不可变正式版本发布。

## 从交付 ZIP 验证接入

维护方可用独立 Java 工程直接验证解压后的仓库：

```sh
./gradlew -p integration-smoke :app:assembleDebug \
  -PwingMavenRepository=/绝对路径/解压目录/maven-repository
```

只有三方依赖及构建插件已缓存时才加 `--offline`。本地交付 ZIP 不包含第三方厂商完整 Maven 镜像，首次消费仍需要相应仓库可访问。正式 SDK 版本只能修改统一 Wing 版本入口，三方版本仍由维护方管理。

## 0.1.7-dev 交付补充

激励/插屏调用 show 时，Wing 会在检查缓存前记录 TopOn 默认场景到达。预加载、查询 ready 不计到达。CP 如果查询未就绪后直接跳过 show，Wing 无法统计那次业务到达。

当前正式支持矩阵为 JDK 17 / Gradle 8.11.1 / AGP 8.10.1 / compileSdk 36 / minSdk 24；Kotlin 示例使用 2.2.21，Java 独立消费工程也验证 Debug 和混淆 Release。其他工具链、已有 Firebase Auth / Messaging 等宿主需由 Wing 维护方先验证，不要求 CP 自行修改三方版本。

维护方运行验证与升级/回滚要求见 [发布维护](RELEASING.md)。当前为开发试接包；Release 缺失类和平台实测验收尚未收口。
