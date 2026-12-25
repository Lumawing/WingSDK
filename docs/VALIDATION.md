# WingSDK 验证记录

## 1.3.3 广告清理修复与发布验证

- 发布源码为 `v1.3.3`（`4e8aacb`）。291 项工程单测和 40 项发布脚本测试通过。与 1.3.2 相比，31 份合并 Manifest 和 11 份依赖图保持一致，R8 未报告缺失类，保留原有 AppsFlyer Companion 警告。
- 在 POCO F2 Pro（Android API 36）上使用实际 AAR，分别以 D8 和 R8 验证页面销毁及 SDK 清理。强制回收弱引用的 240 次测试中，1.3.2 复现 240 次异常，1.3.3 未复现。新版另通过 4,000 次集合大小与迭代结果不一致的模拟。
- 匿名下载核对 161 个上传文件，线上 `stable.json` 与本地推荐索引一致。独立工程的普通构建保留 1.3.2，`wing-build` 自动升级后，Debug 和混淆 Release 均解析到 6 个 1.3.3 模块。两种 APK 的 DEX 与直接指定 1.3.3 的对应产物逐项一致。重复更新、离线回退至 1.3.2 和再次升级均通过。
- 本轮真机专项未请求真实广告，未复验多机型、AF 与 Firebase 后台到账、推送送达或延迟深链。

## 1.3.2-rc.4 稳定性验证

- 本地候选包，未上传 Maven 或改动稳定版索引。证据见 `build/reports/deps-1.3.2-rc.4/verification.json`。
- 288 项工程单测、40 项发布脚本测试、6 项独立 AAR 测试通过。单独检查了缓存读取线程、限流等待、初始化重入、广告回调丢失和收益异常。首次运行旧测试时，模拟时钟一步越过网络截止时间。调整为逐段推进后验证 429 的 60 秒窗口和前台定时刷新。
- 9 组独立接入工程和 5 组工具链共构建 31 个 APK。普通、内部推送及宿主自接 FCM 的混淆 Release 均通过，三个变体的合并 Manifest 及第三方依赖逐一匹配 rc.3。额外工具链组合只验证 Debug。公开 API 签名不变。
- Demo Debug 和混淆 Release 构建成功。Lint 共 0 错误、7 警告。R8 保留 AppsFlyer 6.18.3 的 Companion 警告，未报告缺失类。Demo Debug 未打入测试探针或 FCM。签名、16 KB 对齐和 17 个 arm64 库检查通过。
- G1017 真机覆盖安装。在冷启动和前后台切换中观察到归因成功回调，页面显示自然量。刷新连续两次超时后自动恢复，三个模块各初始化一次。激励展示、发奖和关闭各一次。两平台提交相同事件 ID 和 0.00013553 美元，AF 请求收到回执。本地累计由 0.00048152 变为 0.00061705 美元，队列无待发事件。
- 独立 AAR 使用 G1017 渠道规则，在本地模拟 Google、快手、Mintegral、自然量及渠道切换。32 笔输入中有 6 次累计触发，两端记录一致。模拟数据未发往第三方。
- 插屏未就绪，后续日志含无填充和竞价超时。开屏返回无填充，包含地区不支持。未验到这两种广告的真实播放、真实累计跨阈值、两平台后台到账、实际推送送达及新安装延迟深链。

## 1.3.2-rc.3 第三方 SDK 升级验证

- 259 项 SDK 与插件测试、40 项脚本测试通过。对比 1.3.1 和 rc.2，`wingsdk` 与 `wing-api` 的 36 个类公开签名一致。TopOn 新旧错误码、MAX 及 BIGO 适配器调用、无支付依赖时的 TikTok 回退均已覆盖。
- 使用独立工程的两个渠道验证普通接入、内部推送和外部 FCM。Java / Groovy 三种模式的 Debug、混淆 Release 通过，Kotlin / Kotlin DSL 外部 FCM 的 Debug 通过。使用 JDK 17、Gradle 8.11.1、AGP 8.10.1、compileSdk 35、minSdk 24，宿主 targetSdk 保持 34。
- 两种推送模式的依赖和合并清单一致，各核对 47 个目标坐标。普通模式核对 46 个，无 Messaging、提前初始化组件及其配置。三种模式的两个 Debug 渠道相比 rc.2 均无权限变化。
- Lint 发现 Firebase 适配器独立缺少权限声明，已在其清单中声明宿主原有的联网、网络状态和唤醒锁权限。最终 Maven 包重新构建了上述 8 个 Debug APK，核对了 Firebase AAR 的 SHA-256、依赖和 Debug / Release 合并清单。与修正前的三份混淆构建相比，库字节码、混淆规则和合并后的清单内容一致，未重跑最后一轮 R8。
- 三个适配器、Wing 入口和示例应用 Lint 共 0 错误、7 条警告。R8 无缺失类，保留 AppsFlyer 的 Companion 元数据警告。为保持初始化回调，继续使用 TopOn 已标记弃用的带监听重载。
- G1017 普通 Demo 签名、16 KB ZIP 对齐和 17 个 arm64 动态库的加载段对齐检查通过。确认存在 TopOn 和 MAX 的 BIGO 适配器，未打入 FCM 或 Google Play Billing 实现。
- 证据见 `build/reports/deps-1.3.2-rc.3/verification.json` 及同目录的 `resolved-versions.csv`。本轮未复验真实广告填充与收益、归因及平台到账、后台推送收件或宿主内购。候选版未发布。

## 1.3.2-rc.2 同项目 FCM 兼容与 BIGO Ads 本地验证

- 本地 Maven 候选包通过 254 项 SDK 与插件测试、40 项脚本测试和产品配置泄漏扫描。测试使用 WingSDK 内部的独立消费工程，未改动 CP 工程或线上配置。
- 普通接入、内部推送、外部 FCM 分别构建了两个渠道的 Debug 和一个混淆 Release，均通过。两个 FCM 工程同时开启资源缩减，均只有一个 Wing 启动组件并保留宿主消息 Service。普通工程没有 Messaging 依赖、启动组件或启动配置。原始产品配置在三种模式下均未改写。
- 对比留存的 1.3.1 和本候选版，普通、内部推送工程的两个 Debug 变体均只新增 BIGO 的两个适配器和一个底层 SDK。合并清单只新增 BIGO 的 10 个 Activity 和一个 Provider，权限无变化。对比已含 BIGO 的 rc.1，以上工程的第三方依赖及清单声明均一致。
- 验证了缺失开关、移除 FCM 后清理旧输出、内部推送缺依赖、版本冲突、消息进程异常及缓存 Sender ID 变化。后续交付检查会比对内部与外部 FCM 的第三方依赖及各变体清单。
- 证据见 `build/reports/bigo-fcm-1.3.2-rc.2/verification.json`。本轮未复验真机后台收件、BIGO 两条链路的真实填充与收益回调，也未执行完整正式发布流程。

## 1.3.2-rc.1 BIGO Ads 本地候选验证

- 独立 Java 工程使用解压后的候选 Maven 包，Debug 与混淆 Release 构建通过。对比同次解析的线上 1.3.1，仅新增两套适配器及一份 BIGO SDK。两版权限相同，新版合入 BIGO 的非导出 Provider 和广告 Activity。两版 Unity Ads 的传递依赖 Ad Quality 本次均解析为 9.13.0，历史 1.3.1 报告为 9.12.1。
- TopOn 和插件测试通过。检查两套适配器对 BIGO 及各自聚合 SDK 的类、方法和字段引用。移除 MAX 的 BIGO 适配器后，独立工程按预期报告 WING-8003。
- APK Analyzer 确认 Demo Debug 与独立工程混淆 Release 均保留 TopOn 激励、插屏、开屏入口，MAX 适配器及 BIGO SDK 入口。R8 未报告缺失类，保留既有 TaurusX、AppsFlyer 元数据警告。证据位于 `build/reports/bigo-1.3.2-rc.1/`。
- 未发布。仍需分别在 TopOn 直连和 MAX 桥接下验证真实 BIGO 广告填充、展示及收益回调。

## 2026-11-26 1.3.1 正式包准备

用户在获知下方候选版真机结果及未验证范围后明确要求准备正式包。正式制品继续执行完整构建门禁，采用保留运行限制的授权发布模式；不将插屏/开屏无填充改记为成功。构建报告和授权分别保存在 `build/distributions/WingSDK-1.3.1-verification.json` 与 `build/reports/delivery/public-beta-acceptance.json`，仅报告存在且与最终源码及制品一致时有效。

自动升级采用 CP 一次性选择的新打包入口：`delivery/wing-build` 在独立 wingUpdate 成功后再启动构建。它不改变普通 Gradle 的固定版本行为，不在已加载的构建中替换插件；仓库上传和推荐索引更新仍由维护方分步操作。

## 2026-11-26 1.3.1-rc.1 TopOn 6.6.45 候选验证

- Core / Tramini 固定为 6.6.45，配套 util 为 1.1.5；插件按实际解析版本校验。其余广告平台 SDK、适配器、AF 与 Firebase 版本保持不变。Core / Tramini 的 Manifest 和 consumer ProGuard 文件与旧版一致。
- 249 项自动化测试通过，零失败、错误或跳过。新增扫描 9 家 TopOn 适配器及 MAX 桥接实际字节码引用的回归测试，检查新 Core 的类、方法和字段是否可解析；此检查不能代替真实广告运行验收。
- 源码 Demo 和实际 ZIP 解压后的独立 Maven 消费工程，Debug 与混淆 Release 均构建通过。Lint 无错误，保留原有警告；本轮 R8 未报告缺失类型，仍有 AF / TaurusX 的两项 companion 元数据警告。
- 构建使用本轮真实拉取的 G1017 配置；SDK 制品通过产品配置及已知凭据泄漏扫描。详细证据位于 `build/reports/topon-6.6.45/verification.json`。
- 随后在 Android 16 真机（2407FRK8EC）安装同一 G1017 APK：两次冷启动均从服务器拉取配置并达到 READY，AF 首次返回 ORGANIC；两次激励展示、奖励、关闭各一次。两笔收益分别为 0.000517392 / 0.000288093 USD，AF / Firebase 每笔金额和事件 ID 一致，AF 均成功应答；冷启动后账本正确续接，最终余额 0.000805485 USD，seen=2，outbox=0，未发现重复上报、崩溃、ANR 或链接错误。
- 插屏仍无填充：Pangle 初次返回 40060（App ID 未注册），后续 Pangle bidding 返回 3002211，TopOn Adx 返回 10023；show 正确返回 WING-3003。开屏约 4 秒返回 WING-3008，子错误为 Pangle 20001（当前国家/地区不支持）和 3002211；失败后按钮恢复。未完成这两种广告的成功展示验收，不能将无填充视为成功通过。
- 本轮自然量命中默认扣量 0%、阈值 0，真实收入未达到 001 门槛；非零扣量/渠道切换、001 实际触发、Firebase 后台到账以及公开可选收益监听未在本轮真机复验。真机证据位于 `build/reports/topon-6.6.45/device/verification.json`，已停止抓取日志。未执行完整发布工具链矩阵及正式发布门禁，未上传 Maven 或修改已发布的 1.3.0。

## 2026-10-22 1.0.0 发行记录

本版按用户授权准备线上应用公测；不重复已由用户确认完成的真机功能测试。运行逻辑与已联调版本保持一致，统一正式版本号、文档、插件和 CP Demo；Demo 日志按构建类型控制。

自动验证的最终结果在 `build/distributions/WingSDK-1.0.0-verification.json`，公测批准在 `build/reports/delivery/public-beta-acceptance.json`，两者绑定提交与制品摘要。CI 的 fixture 包不能批准为线上公测包。当前源码文档不预填构建通过结果。

验证增加实际交付包解压出来的 Java CP Demo，独立消费同包 Maven 仓库并执行 Debug、混淆 Release、Lint。不修改公开接入方式，不回退到源码依赖。

未验证范围见 RELEASE_1.0.0.md；公测批准不代表所有设备、首次归因及两端到账都已重新实测。发行 Tag 在严格验证通过后建立；远程上传由维护方操作，未自动推送 Git 或上传 Maven。


## 2026-10-20 文档配套 CP Demo

- 新建独立 `cp-demo` Java 工程，Maven 地址和 0.1.7-dev 版本与 QUICK_START 一致；settings 中的仓库及插件配置直接取自指南。不使用 includeBuild、Wing project 依赖、第三方手工依赖或额外缺失类忽略规则。
- 根工程用于维护源码，cp-demo 不加入其 settings。单独在 cp-demo 运行 Gradle：`:app:assembleDebug :app:assembleRelease :app:lintDebug`，BUILD SUCCESSFUL，3 分 11 秒、91 项任务执行。
- Wing 插件依赖清单确认六个运行模块均为 `com.lumawing:*:0.1.7-dev`；真实配置由插件正常拉取，不指定 fixture 或本地快照。
- 生成 Debug APK 与未签名混淆 Release APK。线上 0.1.7-dev 的原七项缺失类及 AF/TaurusX 元数据警告如实保留，不代表本地 0.1.8-dev 修复失效。Lint 无错误，仍有 Demo 文案、启动页、图标及 ChromeOS ABI 提示。
- 初始化、激励/插屏、开屏启动页、归因监听和预留事件接口对应本地指南；完整配置在可选诊断页面。用户明确不再逐项真机测试，本轮没有安装、启动或操作手机。
- 此验证仅针对 CP 工程的构建与依赖消费，不冒充新的广告、归因或到账实测。飞书正文未能读取，本轮没有修改或声称同步飞书指南。
- 新 APK 位于 `cp-demo/app/build/outputs/apk/debug/app-debug.apk`；旧 0.1.8-dev 交付 ZIP 和上传目录未修改。

## 2026-10-20 0.1.8-dev 收尾（当前状态）

以下旧版本条目为历史记录；七项缺失类型的当前结论以本节及 VENDOR_OPTIONAL_TYPES.md 为准。

- 七项可选类型完成精确规则处理和四项回归测试，未补造类型、引入 Billing 或改变供应商版本。
- `python3 scripts/verify_delivery.py --strict-release` 通过：139 项测试（core 118、AF 7、TopOn 12、插件 2），零失败、错误或跳过；Demo Debug/混淆 Release、Lint、制品扫描及独立 Java CP 从 ZIP 消费的 Debug/混淆 Release 通过。
- R8 未处理缺失类清单为空；AF/TaurusX 的两项 Kotlin companion 元数据提示及 Demo 已有 ChromeOS ABI 提示保留。报告为 `build/distributions/WingSDK-0.1.8-dev-verification.json`。
- 用户明确确认真机功能已测试完成，要求停止逐项测试。本轮停止后不再重复播放广告或重新执行 AF 后台测试；临时 Firebase/FA 日志属性已恢复，持续 logcat 已停止。手机保留 0.1.8-dev Debug Demo。
- 停止前已观察：覆盖升级保留 seen/balance/outbox 数据；实际混淆 Release 的测试签名副本初始化 READY，激励展示、奖励、关闭各一次，Firebase 收益交接和 AF 事件应答正常。插屏及开屏出现无填充时正常返回错误，未崩溃。这些观察不代表全部广告源成功填充。
- 归因展示为已有 NON_ORGANIC 缓存，本轮没有证明新的安装归因；真实累计低于 0.01 USD，未观察到本轮 001 触发，也未核验 Firebase 后台最终到账。算法由自动测试覆盖。用户已有功能测试结论单独记录，不伪造平台回执。
- 本轮未完成 API 24 / 16 KB 系统运行验证。仅静态检查不能代替系统兼容性结论；遵照用户要求不继续设备测试或下载模拟器镜像。
- 已生成新 0.1.8-dev 上传目录，未执行远程上传、提交、推送或发行 Tag。线上已核验版本仍为 0.1.7-dev。当前是开发版交付验证通过，不把它自动标记为正式版发布通过。



## 2026-10-20 静态 Maven 仓库联调

用户手工将 0.1.7-dev Maven 文件上传至 `https://wing-maven.cn-sh2.ufileos.com/`。本轮没有获取上传凭据或执行远程写入。

- 匿名 GET/HEAD 测试文件返回 200；HTTPS 证书验证正常。
- 从已校验 SHA-256 的交付 ZIP 获取清单，通过公开地址读取全部 160 个文件，逐字节比较全部一致，覆盖运行库、插件、插件标记和元数据。
- 独立 Java CP 工程指定该 HTTPS 仓库、显式禁用认证，执行 `:app:clean :app:assembleDebug` 成功，14 秒、37 个任务执行。Gradle 日志确认使用线上仓库；既有第三方依赖缓存允许复用，构建使用此前合法产品快照，没有重新测试后台配置接口。
- 报告：`build/reports/delivery/remote-maven-0.1.7-dev.json`；构建日志：`remote-consumer-0.1.7-dev.log`。
- 本轮只验证仓库下载与 Debug 消费构建；不重复此前混淆 Release 或真机验收。原有 7 个缺失类型及正式验收条件仍未解决，不标记生产发布通过。


## 2026-10-20 0.1.7-dev 发布准备

- AF 延迟启动改为有效的前台 Activity 上下文，后台完成配置时等待恢复前台；自动测试覆盖首次恢复前后、已暂停/销毁 Activity 和只启动一次。尚未将本轮代码的真机首启动归因标记为通过。
- 归因允许较新的 provider 结果修正已有状态，过期回调和缓存不能覆盖平台结果；相同业务结果不重复通知，但更新时间戳/来源。
- Android/插件自动测试共 135 项（core 118、AF 7、TopOn 8、插件 2），无失败、错误或跳过；额外 6 项 Python 发布门禁测试通过。Demo Debug/混淆 Release、Lint 检查通过，Demo 保留已有 ChromeOS ABI 警告。
- 可配置 Maven 发布已在本地 file 仓库演练成功；CP 示例共用单个 wingSdkVersion。没有上传到远程仓库，HTTPS 认证及服务端不可变版本仍需仓库实际配置后验证。
- OkHttp 的 9 个可选 TLS 类型依据上游规则作精确忽略。R8 仍报告 7 个 Pangle/Kwai 缺失类型，正式发布条件未满足；AF/TaurusX Kotlin 元数据提示保留。
- 独立 Java CP 工程使用实际 ZIP 解压出的 Maven 仓库，Debug/混淆 Release 均编译通过；严格发布检查按预期因上述 7 个缺失类型失败，开发检查通过。当前交付脚本及独立 CP 工程验证的具体结果见 build/distributions/WingSDK-0.1.7-dev-verification.json。正式版本需要干净提交、Tag、严格验证和匹配制品的运行验收记录；本轮未提交、推送或创建 Tag。
- 收益算法、缓存事件用户身份策略均未调整。本轮没有新增广告播放或平台到账测试，历史 Demo 测试不能替代当前混淆正式包验收。


## 2026-10-19 0.1.6-dev 交付优化

本节为历史状态，下方审查及旧版本记录保留作历史。按用户要求不修改缓存事件用户身份，不改变标准事件业务口径，不运行真机测试。

### 已完成的调整

- 收益账本升级 v4：明确未提交的适配器错误按 1 / 4 / 15 秒最多追加三次重试，时间与次数持久化；引擎自动调度，不依赖下一次广告触发。普通 SDK 异常与重启遗留 handing 隔离为 uncertain，不盲目复制收入；坏 payload 隔离，不阻塞后续行。
- 对外 wing_event_id 使用 64 字符 SHA-256，旧队列提交时也转换；两平台相同事件 ID 一致，单次与 001 不混用，内部去重键保持原样。
- TopOn 优先使用 showId，缺失时使用展示会话身份，取消 requestId / 回调对象兜底；同一展示重复回调与同一 show 调用中不同有效 showId 均有测试。
- AF 请求结果进入诊断，失败数字码映射 WING-5007，不输出原始描述、不叠加网络重试；Firebase 仍只表示交给 SDK。
- 激励/插屏 show 在查缓存前记录默认场景到达，加载和 ready 轮询不计到达；统计错误 WING-3018 不打断展示。
- payload 上限按字节计算；增加 WING-5006 重试耗尽诊断。失败/不确定记录仍受原有容量与七天上限约束。
- 增加交付脚本、GitHub Actions 工作流、Release 缺失类变化检查和严格发布检查；CP 示例扩展为 Java 广告接口编译及混淆 Release 消费。插件工具链限制保持明确，不放开未验证版本。

### 验证

- 自动测试 115 项：core 103、AF 3、TopOn 7、插件 2；零失败、零错误、零跳过。包括 v2/v3 账本迁移、跨重启恢复、后台自动重试、标准收益口径、广告统计与去重。
- Demo Debug 和未签名混淆 Release 通过；core / wingsdk Lint 无问题，Demo 仅既有 ChromeOS ABI 警告。
- 从交付 ZIP 解压目录完成独立 Java CP 工程 Debug / 混淆 Release 构建；第一轮离线缺少 CP Release 快照，已修复为复用本次 Demo 校验的同一份快照，最终整条流程通过。
- 通用 ZIP 只含 0.1.6-dev 六个 AAR、两个插件及标记、源码和文档；递归检查 ZIP/AAR/JAR 未夹带产品快照，未匹配本机 AF/TopOn/Firebase 密钥。已知密钥及私钥标头的源码扫描也通过。
- Release 缺失类 16 个，均在既有记录内，没有新增；保留两项厂商 Kotlin 元数据提示。新增缺失类检查通过，严格缺失类发布条件尚未满足。
- 具体制品文件、SHA-256、测试数与源码基线见 build/distributions/WingSDK-0.1.6-dev-verification.json。脚本与记录只确认本地验证，未声称 GitHub CI 已运行。

### 保留边界

缓存事件的 wing_user_id 与三方当前全局 userId 可能不一致，按本轮要求不修改。共同净累计仍持久化；三方实际到账不保证同步或严格一次。开屏不进入标准事件，非标准事件仅留接口。

Release 已有缺失类尚未解决：Pangle 支付路径/内部类型、Kwai 内部类型及可选 TLS 类型；AF/TaurusX 元数据提示也保留。基线记录不代表这些路径通过运行验收。严格发布检查遇到现有缺失类仍失败，开发检查遇到新增缺失类也失败。没有加入屏蔽规则、支付依赖、空类或未经验证的新三方版本。

当前版本未新增真机、实际广告源和平台到账验收；CI 文件已建立，GitHub 远端运行尚未触发。本轮建立本地源码提交基线；尚未推送 GitHub，也未创建发行 Tag。正式 Maven 发布和首批 CP 实际工程验收仍需发布阶段完成。数据库 v4 不能直接用旧 v3 二进制回滚，参见 RELEASING.md。

## 2026-10-19 交付前整体审查

结论：具备独立 Demo 和 CP 开发试接条件，暂不标记正式生产验收通过。本轮不改运行代码、收益口径或第三方版本；未调用 ADB、未新增真机测试。已确认的共同净累计、AF 两事件 af_revenue、开屏排除均保留；当前累计余额仍持久化，不在本轮改为内存模式。

### 本轮构建结果

- 执行核心、AF、TopOn、Gradle 插件测试任务：94 + 1 + 3 + 2 = 100 项，零失败、零错误。
- 独立 Demo assembleDebug / assembleRelease 成功；Release 为未签名包，未作为可安装签名正式包交付。
- core / wingsdk Lint 无问题；Demo 零错误，仅既有 ChromeOsAbiSupport 警告。
- Release 仍有 Pangle / Kwai 缺失类、OkHttp 可选 TLS 类型、AF / TaurusX Kotlin 元数据警告；构建成功不能消除这些运行路径的不确定性。
- 已修复 packageWingLocal 将全部历史版本混入 ZIP 的问题：当前只包含 0.1.5-dev 的六个 Android 库、两个插件及各自标记、源码和文档，不附带指向历史版本的仓库级元数据。保留本机历史仓库，不删除旧制品。
- 解压制品检查：只含当前版本的六个 AAR；未夹带产品快照；递归检查 ZIP/AAR/JAR，未匹配本机配置中的 AF Dev Key、TopOn App Key 和 Firebase API Key。该检查是针对已知产品值，不等同于全面秘密扫描。
- integration-smoke 增加 wingMavenRepository 属性；从真实 ZIP 解压目录执行独立 Java 工程 assembleDebug --offline 成功（8 秒）。没有源码 project 依赖或手写三方依赖；离线验证使用本机已缓存的第三方组件。

### 交付前需要收口的运行问题

| 优先级 | 发现与影响 | 建议及验证要求 |
| --- | --- | --- |
| P1 | RevenueLedger.drain 在调用第三方之前设置 handing；异常后记录不再参与 pending 查询。当前测试确认该行为。即便明确尚未移交，也没有单独恢复路径 | 区分未移交、已交给 SDK、结果不确定；只有确认未交给 SDK 的错误才能有界重试。不因普通网络失败盲目再发 |
| P1 | setUserId 立即更改第三方全局身份；延迟发送的事件只通过自定义 wing_user_id 保存原用户，没有绑定第三方提交时的身份 | 在模块未就绪时由 A 切到 B，再补交 A 的事件，存在全局身份与业务参数不一致风险；用平台原始数据复验并明确串行身份策略 |
| P2 | wing_event_id 使用产品、包名、安装 ID、配置身份摘要及展示 ID 拼接；G1017 的前缀已有 133 个字符，超过 Firebase 文档的字符串参数 100 字符限制 | 对外使用固定长度稳定摘要，内部完整键保持不变；测试长度、相同事件稳定性及两端批次一致性。不可把参数超长夸大为整笔收入必然丢失 |
| P2 | TopOn 未调用 entryAdScenario；show 传空 ATShowConfig，没有场景统计入口 | 在业务场景到达且检查缓存之前记录；先支持默认场景，不在轮询和预加载中虚增到达。明确宿主先判断 ready 而不调用 show 时 SDK 不可见的边界 |
| P2 | TopOn 无 showId 时退回 requestId 或弱引用对象 UUID | requestId 是否对应一次展示需结合广告源验证；避免把两次展示合并，也避免重复对象被当新展示。优先使用展示会话级身份 |
| P2 | AF logEvent 没有请求成功/失败监听，诊断只有交给 SDK | 补可观测结果，不把本地提交称为后台到账；错误码日志与 Debug 详情仍分开 |

源文件：Revenue.kt、WingEngine.kt、AppsFlyerProvider.kt、FirebaseProvider.kt、TopOnProvider.kt。Firebase 参数长度依据：https://firebase.google.com/docs/reference/android/com/google/firebase/analytics/FirebaseAnalytics 。

### CP 接入及发布边界

- 当前插件只接受 Gradle 8.11.1 / AGP 8.10.1，并拒绝若干已存在的 Firebase 功能模块。首批 CP 若超出此矩阵，由 Wing 维护方先验证兼容，不能按任意宿主即插即用承诺交付。
- V1 仍要求 Firebase / AF / TopOn 配置全部有效；可选供应商、非标准事件、横幅/原生、深链路属于后续能力，不为准备交付扩大范围。
- 当前 Git main 没有提交，源码为未跟踪文件；没有 CI 发布流程、发行 Tag、正式 Maven 地址或正式版本变更记录。正式交付前需要建立可追溯源码基线、不可变发布和回滚版本。
- 当期 AutoAd、插屏/开屏、MAX 实际广告源、两端 001 平台字段与到账、Android 24/当前系统及 16 KB 运行仍需真实验收；旧 0.1.1 的部分成功不能代替当前版本。
- 对外候选包应区分 CP 快速接入/错误码/兼容矩阵与内部历史验证记录。当前 ZIP 仍为开发试接包，不承诺完全离线：Wing 制品来自 ZIP，第三方依赖首次构建仍需可访问对应 Maven 仓库。


## 2026-10-19 标准收益口径调整

按用户确认，将 Firebase/AF 的 001 改为共同净美元累计，在同一事务成对生成；AF 两个标准事件均使用 af_revenue；开屏在适配器与账本两层排除。Firebase 单次原始收益口径保持不变。

本轮运行 `:wing-core:testDebugUnitTest :wing-adapter-appsflyer:testDebugUnitTest :wing-adapter-topon:compileDebugKotlin` 成功：core 94 项、AF 参数契约 1 项，共 95 项测试零失败。覆盖拦截、100% 扣量、共同门槛、跨进程恢复、重复通知、开屏排除、美元值缺失、旧 AF 净余额迁移与 AF 字段契约。未运行真机、未重新生成交付 ZIP/APK，也未验证平台后台到账。

队列提交失败后 handing 状态滞留、AF 缺少请求结果监听等先前发现的问题本轮未调整。迁移保留旧待发事件的历史金额和批次；共同累计保证从新生成批次开始，历史事件不追溯重算。


验证日期：2026-10-16。版本：0.1.5-dev。当前为可构建、可联调的开发版本；旧版已完成部分真机联调，本版按要求暂不做真机测试，尚未完成正式平台发布验收。

## 工程与制品

| 项目 | 当前结果 |
| --- | --- |
| Android 工具链 | JDK 17、Gradle 8.11.1、AGP 8.10.1、Kotlin 2.2.21，compileSdk/targetSdk 36，minSdk 24 |
| 独立 Demo | G1017 / com.xyzytest.testtesttest，Debug 与未签名 Release APK 已生成 |
| Java/Kotlin | 同一公开 API 编译；Java 包含默认广告回调与初始化示例 |
| Maven 发布 | 六个 Android 库、sources、POM/Gradle 元数据、两个插件及标记已生成到 build/maven-repository |
| 独立 Maven 消费 | integration-smoke 纯 Java 工程 assembleDebug 通过；无 project 依赖、无手写三方依赖 |
| Maven 交付压缩包 | packageWingLocal 已通过，包含六个 AAR、插件、元数据与文档；不包含产品快照 |
| 重复类 | Demo 和独立消费工程的 duplicate classes 检查通过 |
| 真实 Key | 对非忽略源码的实际 Key 匹配检查未发现泄漏；通用 AAR 不含产品配置快照 |
| Manifest | FirebaseInitProvider 移除有效；Analytics 自动采集初始关闭，由适配器在合法配置后启用；已移除 Wing 写入的广告标识符及广告相关限制，使用厂商默认参数；宿主 allowBackup 保留 |
| 16 KB | Release ZIP 对齐检查通过；arm64-v8a 全部 15 个 so 的 ELF LOAD 对齐均不少于 16 KB |
| 自动测试 | 已通过：核心 JUnit/Robolectric 89 项、TopOn 错误映射 3 项、Gradle 插件功能测试 2 项，共 94 项；0 失败、0 错误 |
| Lint | 核心与入口库 0 问题；Demo 0 错误，1 项 ARM-only 的 ChromeOS ABI 提示 |

Demo 开发包仅包含 arm64-v8a / armeabi-v7a，当前各 15 个 so。32 位 liballiance.so 的 LOAD 为 4 KB，此项没有作为 64 位设备 16 KB 兼容证据；实际 16 KB 系统运行仍需设备验收。

完整构建命令已返回 BUILD SUCCESSFUL，包含上述测试、Debug/Release、Lint 与发布任务。Demo 通知声明缺失已由 Wing Manifest 合并修复，未增加运行时权限弹窗。

最终 Maven 制品再次以离线模式完成独立消费构建，确认通知声明自动合并、Firebase 提前初始化组件移除有效。当前完整广告源 Debug APK 为 31,529,382 字节，混淆 Release 未签名 APK 为 23,543,158 字节；这是 Demo 整包基线，不是单个 AAR 增量。

## 0.1.5 广告缓存与展示会话

本轮范围收敛为激励、插屏、开屏；横幅/原生保留公开入口并返回 WING-3014，删除其运行实现与 Wing 自己的 Glide 依赖，视频流未实现。保留原有全部广告源和 MAX 桥接组合，不更改收益计算、拦截、扣量、累计或事件字段。

激励/插屏改为锁定版本的 ATRewardVideoAutoAd / ATInterstitialAutoAd；按广告位唯一注册，收入监听通过 show 的 ATAdRevenueListener 重载传入。已核对本机 6.6.22.3 AAR 内的实际公开签名。缓存、CP 等待请求和单次展示会话分离；新增 AdCoordinator，移除 Wing 的 2/4/8 秒广告加载重试和按类型消费预加载的旧实现。

新增 21 项自动测试：18 项协调测试覆盖共享缓存、多位注册、超时后迟到填充、单句柄取消、自动重试边界、播放期间 load/close、迟到奖励与会话隔离、奖励保留期限、展示失败、跨 Activity、配置刷新与删除、暂缓格式、后台查询、模块未就绪时的配置状态、开屏超时及容器检查；3 项错误映射测试使用锁定 Android 版本的代码语义。已有引擎测试随共享缓存契约更新。当前合计 94 项，全部通过。

核心和入口库 Lint 均无问题；Demo 只有既有 ARM-only ChromeOS ABI 提示。Release 的厂商 R8 缺失可选类及 Kotlin 元数据警告仍需在发布验收时核对，未通过增加大范围忽略规则掩盖。真实广告 AutoAd 填充、MAX 链路展示、三方服务端收入到账没有在本轮验证；遵照当前要求未调用 ADB 或发起真机测试。

关闭后奖励回调最多保留 30 秒，是 Wing 为控制业务回调生命周期采用的工程策略，不代表 TopOn 保证此期限内完成。新同意流程、收入业务规则或后台协议均未在本轮扩展。交付契约与运营设置见 INTEGRATION.md。

## 0.1.4 初始化默认参数与进程保护

仅调整初始化，不修改收益计算、上报字段或事件路由。移除 Firebase 广告 ID 禁用及固定广告相关 DENIED；移除 AF 广告标识符禁用；移除 TopOn 固定非个性化及 GDPR 参数。不写入合成的用户同意，不新增用户选择场景。Firebase 仍在合法配置后初始化和开启 Analytics，厂商旧持久化状态不主动清除。

新增 InitializationDispatcher，在构造三方适配器和核心前检查宿主主进程，后台调用自动转主线程。非主进程报告 WING-2009；无法获取进程身份报告 WING-2010；不创建核心、执行配置请求或主动启动第三方。该保护约束 Wing 自己的调用，不能代表所有厂商启动 Provider 都没有执行。Application 自定义 processName 也受支持。核心关闭后的迟到配置结果直接忽略，避免操作已关闭的执行器。

新增 7 项测试覆盖平台进程名查询、主进程正常启动、子进程跳过、自定义主进程、后台线程调用以及进程识别失败；共 73 项测试通过。AF 增加传递依赖 Install Referrer 2.2，并纳入插件版本校验；Wing Manifest 补充可选 org.apache.http.legacy 声明。

Debug/Release、三模块 Lint、本地 Maven 发布与独立 Java 工程离线消费通过。最终合并 Manifest 包含 AD_ID 和可选 org.apache.http.legacy，不含 Wing 已删除的广告限制字段；依赖清单包含 Install Referrer 2.2，AF Maven POM 将其作为传递依赖发布。AF 自带 consumer ProGuard 已保护 Install Referrer，Release 的合并规则及映射文件已确认该入口类保留，无需 CP 补规则。

本轮不进行真机测试。旧 Demo 中曾写入的厂商持久化限制可能影响覆盖升级后的表现，需与全新安装分开验收；不会通过清除宿主数据来自动处理。

## 0.1.3 自动初始化变更验证

CP 仅调用 `WingSDK.initialize(application)`。移除公开的 `setConsent`、`WingConsent` 和 `WingChoice`；有效配置完成校验后分别启动 Firebase、AF、TopOn，不等待 CP 提交授权。Demo 已移除授权与撤回按钮；旧 `WAITING_CONSENT` 枚举和 WING-2006 仅保留兼容，不再由当前运行流程产生。

保留配置请求 5 秒期限和合法缓存回退，不恢复第三方模块的统一 10 秒期限。状态查询和监听仍可观察配置错误、模块等待和独立失败。广告、归因和标准收益处理不再受 CP 授权状态拦截；第三方隐私参数独立设置，没有填造用户同意。

66 项测试通过，覆盖配置完成前不启动、配置有效后三模块自动启动、重复调用不重复初始化、关闭后忽略迟到结果、无需宿主授权接收归因和收益，以及 AF 等待时 Firebase 独立上报、AF 就绪后处理其队列。Debug/Release、Lint 与本地发布通过；编译后的公开 API 确认存在 Java 单参数初始化入口且不含 `setConsent`。

独立 Java Maven 消费工程离线构建通过，确认新版依赖可由 Wing 插件接入，无需 CP 手写第三方依赖。本版未安装或运行真机，下面旧版记录仅作为历史证据。

## 0.1.2 初始化变更验证

初始化支持 Java/Kotlin 的 `initialize(application)` 无回调入口；旧的可选回调改为首次配置处理报告，不等待全部模块。移除统一的 10 秒模块期限，按模块独立接受迟到结果；配置获取、模块等待、授权失效分别管理，已就绪能力不受其他待初始化模块阻断。

新增六项测试，覆盖无回调调用、重复调用共享请求、30 秒后的成功回调、AF 等待期间使用广告、明确失败即时通知、跨模块授权隔离、撤回与重新授权，以及通过状态监听获得产品校验错误。64 项测试、Debug/Release、Lint 和独立 Java Maven 接入均通过。

本轮 ADB 设备列表为空，未安装或运行 0.1.2-dev，不能将下面 0.1.1-dev 的广告结果视为新版真机回归。测试脚本已保存在忽略的 build/device-tests/init-012.py，设备重连后可复验。

## 0.1.1 真机联调记录

设备：Android 16 / API 36，arm64，系统页大小 4 KB。0.1.1-dev 已覆盖安装到原 Demo，保留应用数据。

| 场景 | 实际结果与边界 |
| --- | --- |
| 配置与初始化 | G1017 配置读取成功；未提交同意时 WAITING_CONSENT，授权后 Firebase、AF、TopOn 均 READY |
| 调用边界 | 初始化前广告调用 WING-2001；未配置的开屏、横幅、原生调用 WING-3001；非标准事件 WING-6001；应用继续运行 |
| AF 安装归因 | 已观察到 Organic；未验证 NonOrganic、投放参数或重装归因 |
| 激励广告 | 0.1.1-dev 已验证 loaded、shown、reward、closed 各一次；Wing Debug 与 Demo 界面记录一致；实际广告经 TopOn → MAX 展示 |
| 广告收益 | 真实收益已交给 Firebase 与 AF；观察到 AF 请求成功响应。此证据不代表平台报表最终入账 |
| 插屏 | 复测约 7 秒返回 TopOn 4001 / returned no eligible ads；广告源日志含 3002211、31270，Wing 返回 WING-3010；尚未验证真实展示 |
| 撤回与恢复 | 撤回后模块 DISABLED，收益队列及余额清理；再次授权后 READY；归因需等待平台重新回调 |
| 应用升级 | 覆盖安装前后 SQLite 收益余额保持一致；撤回后的清理符合预期 |
| 配置刷新 | 一次请求超时后保留已就绪模块，报告 DEGRADED；后续成功恢复 READY |
| Debug | 关闭后 Wing 错误输出仅错误码；三方日志仍受各厂商能力约束 |

真实净累计收益未达到 0.01 USD，001 真机触发尚未验证，当前由自动测试覆盖计算与门槛。测试时临时启用的 Firebase DebugView / FA 日志系统属性已恢复原值，Demo Debug 开关已关闭。原始测试材料保存在被 Git 忽略的 `build/device-tests/`，不进入交付包。

本轮修复：非开屏广告加载期限由 10 秒调整为 30 秒，避免聚合冷启动约 11 秒才填充时被提前取消；初始化完成和状态发布去重；全屏广告展示期间不从广告 Activity 触发预加载；Demo 处理 Android 16 窗口 Insets。新增四项自动测试，Debug/Release、Lint 和独立 Maven 消费均已重新通过。

后续真机复测：16:32:32 激励加载完成，16:32:35 展示，16:34:22 收到奖励和关闭。该广告约 107 秒后才回调奖励，原先等待 65 秒不足以判定缺陷；期间 UI 自动化有一次读取失败，后续恢复。新增仅 Debug 输出的加载、展示、奖励、关闭及 Activity 销毁阶段记录，并持续保存 Wing 标签日志，避免三方大量日志覆盖早期证据。Demo 四种回调各记录一次，AppLovin 广告 Activity 销毁时持有广告数为 0，没有错误释放宿主广告。

## 已实现的自动场景

- 配置：产品、包名、平台错误；Firebase 空配置；非法响应；重复/未知广告位；同类型多位；过期引用；策略范围；未知必需事件；身份变化隔离。
- 收益纯逻辑：阈值为零、等于/低于阈值、先拦截后扣量、100% 扣量、0.01 门槛与实际批次值。
- 收益 SQLite：重复通知去重、进程等价重开、净余额持久化、用户/平台身份隔离、策略刷新不重复扣量、零值事件、移交不确定时不盲目重发、撤回清理、无效收入和过期队列。
- 核心协调：同步供应商不会提前完成、并发初始化共享请求、合法配置后自动启动、模块独立降级、错身份不回退、合法缓存降级、无广告位主线程错误、归因去重、关闭后迟到回调隔离及 CP 异常回调隔离。
- 广告协调：重复展示与全屏互斥、展示失败后释放互斥、重复奖励只通知一次、取消后忽略迟到回调、关闭 Debug 后 Wing 日志仅错误码。
- Gradle 插件：固定快照不联网生成资源、错误包名输出稳定构建错误码且不泄漏 Key。

Robolectric 使用 Android 28 沙箱和原生 SQLite。上述模拟供应商不请求广告、归因或发送收入，不能作为真实平台到账证据。

## 固定供应商组合

| 组件 | 版本 |
| --- | --- |
| Firebase BoM / Analytics | 34.17.0 / 23.2.0 |
| AppsFlyer Android | 6.17.5，无 Unity wrapper / purchase connector |
| Google Play Install Referrer | 2.2，由 AF 适配器传递引入 |
| TopOn core / Tramini | 6.6.45（1.3.1）；已发布 1.3.0 使用 6.6.22.3 |
| TopOn util | 1.1.5，由 Core 传递引入并校验 |
| AdMob | 25.4.0，TopOn adapter 25.4.0.1.1，MAX adapter 25.4.0.0 |
| AppLovin | 13.6.3，TopOn adapter 13.6.3.1.0 |
| BIGO Ads（1.3.2-rc.1 起） | 6.2.0，TopOn adapter 6.2.0.1.0，MAX adapter 6.2.0.0 |
| Kwai | 1.2.26，TopOn adapter 1.2.26.1.0 |
| Mintegral | 17.1.71，TopOn adapter 17.1.71.1.0，MAX adapter 17.1.71.0 |
| Pangle | 8.1.0.3，TopOn adapter 8.1.0.3.1.0，MAX adapter 8.1.0.3.0 |
| SDM | 6.5.77，TopOn adapter 6.5.77.1.1 |
| TaurusX | 1.18.4，TopOn adapter 1.18.4.1.0 |
| Unity Ads | 4.18.0，TopOn adapter 4.18.0.1.0，MAX adapter 4.18.0.0 |
| Liftoff / Vungle | 7.7.7，TopOn adapter 7.7.7.1.0，MAX adapter 7.7.7.0 |
| TopOn → MAX 自定义桥接 | io.github.alex-only:max_adapter_tpn:1.3.0 |

完整解析清单位于 `sample-app/build/reports/wing/debug-dependencies.txt`。插件对上述关键版本和 Firebase Analytics 做构建检查，偏离时 WING-8003。普通 AndroidX 等公共依赖保留 Gradle 的兼容解析；新组合仍需 Wing 维护方回归。

## Release 仍需解决的厂商警告

本次 R8 完成并产出了 Release，但存在以下厂商警告，不作为无警告正式发布通过：

- Pangle IAP 代码引用未提供的 BillingClient 相关类型，以及两个内部类型。
- Kwai 代码引用未提供的 KsSafetyPrivateDataController。
- 间接 OkHttp 引用未随包提供的 BouncyCastle / Conscrypt / OpenJSSE 可选 TLS 类型。
- AF 与 TaurusX 的已混淆 Kotlin companion 元数据警告。

Pangle 本身的 consumer ProGuard 文件包含 `-ignorewarnings`。Wing 没有增加全局忽略规则；因此不能仅凭 assembleRelease 成功认定没有缺失类型。正式版需要逐广告源真机验证对应路径，对实际必需缺失项补齐或调整供应商版本后重新回归，不能把依赖问题交给 CP。Wing 自身的 Kotlin/R8 版本不兼容已通过使用 Kotlin 2.2.21 配套消除。

## 正式发布前的剩余验证

目前仅完成上述单台 Android 16 真机的部分场景。以下需在设备和对应平台账户中继续完成：

1. G1017 当前只有激励和插屏；解决插屏测试填充，补充开屏测试位后验证当前支持的三种格式及逐广告源的加载、展示和销毁；标准收益仅验激励、插屏，横幅/原生不进入本期验收。新版激励奖励与关闭回调已完成上述复核，旋转、宿主重建及不同广告源组合仍需覆盖。
2. AF 的 Organic/NonOrganic、离线与迟到归因、重装；Firebase DebugView；两种标准事件实际字段和到账。
3. 核对 AF 账号既有收入来源和投放映射；2026-10-19 已确认两个标准事件均使用 af_revenue，不再作为待定字段。Firebase 若关联 AdMob 自动广告收入，也需核对与 Wing 手动 TopOn 收入是否重复；客户端当前按统一 TopOn 回调手动上报，不会自动修改平台账户关联。[Firebase 收入说明](https://firebase.google.com/docs/analytics/measure-ad-revenue)
4. 真机验证配置前后的初始化顺序、多进程保护、后台线程调用、升级保留的厂商状态及恢复默认参数的实际行为。已控制 Firebase 组件；其他厂商仍带各自启动 Provider，需抓取真实行为，不把“未调用显式初始化”当作零采集证明。
5. Activity 切换/旋转、长时间前台、弱网、429、断网回退和缓存超过 7 天；标准收益队列上限与应用升级场景。
6. Android 24 与当前系统、64 位/32 位、16 KB 系统上的实际运行及包体对比。
7. 正式 Maven 仓库、不可变版本、CI 发布权限和变更说明。当前制品仅在本地，尚未向外部仓库发布。

这些是维护方的验收责任，不要求 CP 维护第三方接入。真机联调需要测试设备、对应广告位和平台测试设置；应用正式签名密钥不需要交给 SDK 源码。

## 复验命令

```sh
./gradlew :wing-core:testDebugUnitTest :wing-gradle-plugin:test \
  :sample-app:assembleDebug :sample-app:assembleRelease \
  :wing-core:lintDebug :wingsdk:lintDebug :sample-app:lintDebug
./gradlew publishReleasePublicationToWingLocalRepository \
  :wing-gradle-plugin:publishAllPublicationsToWingLocalRepository \
  :wing-gradle-plugin:repositories:publishAllPublicationsToWingLocalRepository
./gradlew -p integration-smoke :app:assembleDebug
```

测试报告为 `wing-core/build/reports/tests/testDebugUnitTest/index.html`、`wing-gradle-plugin/build/reports/tests/test/index.html`。Lint HTML 在各模块的 `build/reports/`。快照、Maven 输出和 APK 均由 Git 忽略，不包含在源码交付中。
