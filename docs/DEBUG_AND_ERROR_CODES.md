# WingSDK Debug 与错误码规范

设计版本：0.4。日期：2026-10-16。本文定义当前日志与错误契约；部分错误码为后续扩展预留，错误编号在首次发布前冻结，发布后不复用已有编号。

## 单一 Debug 开关

```kotlin
WingSDK.setDebugEnabled(true)
WingSDK.initialize(application)
```

SDK 默认 false，不因宿主 BuildConfig.DEBUG 自动打开，也不跨进程持久化开关。CP 在 initialize 前设置，才能获得配置获取和三方启动日志。运行中切换立即影响 Wing 自身日志；三方是否立即生效取决于各平台公开能力，当前主动切换 AF/TopOn/MAX 可用开关，Firebase DebugView 仍采用设备设置。预留日志能力诊断码不代表已实现所有厂商识别。

| 模式 | Wing 自身日志 | 三方调试 |
| --- | --- | --- |
| Debug 关闭 | 默认不打印普通过程；需要输出错误时，正文仅为 WING-nnnn | 统一关闭各平台公开调试开关，不主动打开设备侧调试 |
| Debug 打开 | 输出脱敏的阶段、耗时、状态、广告生命周期、净收益计算和错误详情 | 在对应平台实际实例上启用可用的公开调试入口，保留厂商原始 Tag |

开关不修改扣量、拦截、事件路由或广告填充，不等同于测试广告模式，也不伪造平台事件。Wing 不读取整个设备 Logcat，不把三方日志抓取后重新打印，不默认保存日志文件或上传日志。

## Wing 日志格式

关闭时示例：

```text
E/WingSDK: WING-3001
```

不附加文字原因、错误对象、堆栈、URL 参数、广告位、期望或实际包名。不得使用带 Throwable 的 Log.e 重载输出详细异常。相同错误短时间重复发生时限频，不让错误码刷屏。

打开时示例：

```text
D/WingSDK: stage=ad.cache type=rewarded event=loaded
D/WingSDK: stage=ad.callback type=rewarded event=shown
D/WingSDK: stage=revenue.handoff target=appsflyer event=ad_impression amount=0.0048 currency=USD
D/WingSDK: stage=ad.callback type=rewarded event=reward
D/WingSDK: stage=ad.callback type=rewarded event=closed
```

允许输出配置来源与摘要、平台及 Wing 版本、阶段耗时、HTTP 状态、广告类型、脱敏位标识、原始与净收益、累计及回调时序。完整 Dev Key、App Key、Firebase 原文、令牌及完整用户标识始终不能进入 Wing 日志；异常文本也需经过脱敏。

## 错误回调与日志分开

错误回调始终保留稳定 code、symbol、module、stage、retryable，CP 无需解析日志。Debug 关闭时不附加厂商原始 message、异常堆栈或请求详情；Debug 打开时可以附加脱敏后的 debugInfo。错误码和正常结果语义不受开关影响。

例如无开屏配置返回 WING-3001 和 AD_TYPE_NOT_CONFIGURED，CP 可继续业务流程。日志关闭不代表吞掉失败回调。归因 Unknown、低 eCPM 被过滤、001 尚未达到门槛属于正常状态，只在 Debug 中记录过程，不输出错误日志。

## 三方日志控制边界

| 平台 | 实现方向 | 需要说明的边界 |
| --- | --- | --- |
| AppsFlyer | 初始化前调用 setDebugLog，关闭时显式 false | 控制公开调试日志，不保证隐藏厂商独立错误输出 |
| TopOn | 使用短剧已使用的 ATSDK.setNetworkLogDebug，并验证固定版本行为 | 各广告源的独立日志不一定全部受该开关控制 |
| AppLovin MAX | 使用固定版本公开 verbose 配置，确认作用于桥接实际使用的实例 | 不能为打开日志另起一套 MAX 实例；仅启动期读取的配置需提示重启 |
| Firebase | Wing 可记录自身的 Firebase 调用与结果；原生调试和 DebugView 按设备侧方式启用 | 没有与 AF 相同的通用应用内 DebugView 开关，不伪造一个等价功能 |
| 其他广告源 | 有公开开关时由适配器统一设置，没有则记录控制能力 | 不能承诺拦截第三方直接打印的日志或系统日志 |

因此交付承诺是 Wing 自身关闭时仅输出错误码，并关闭三方可控调试日志；不承诺整个宿主进程的 Logcat 只有 Wing 错误码。厂商日志不经过 Wing Logger 时，不能保证由 Wing 脱敏，SDK 不复制这些原文到自身日志。

Firebase Android DebugView 使用设备侧命令，Demo 文档给出开启和恢复步骤，不由运行库执行 shell 命令：

```sh
adb shell setprop debug.firebase.analytics.app <Demo实际包名>
adb shell setprop debug.firebase.analytics.app .none.
```

[AF 日志 API](https://dev.appsflyer.com/hc/docs/android-sdk-reference-appsflyerlib)、[Firebase DebugView](https://firebase.google.com/docs/analytics/debugview)、[MAX 详细日志](https://support.applovin.com/en/max/android/overview/advanced-settings)

## 错误码表

从 1.3.2-rc.3 起，映射依据 TopOn 6.6.72.1 的 Android ErrorCode 常量，兼容旧版错误码。详见 [TopOn 错误码对照表](https://help.toponad.net/docs/Error-code-description-ua8l)。未知加载错误返回 WING-3010，不自动判定可重试。WING-2002、2005、2006、4002、7001、7002 是预留结果，本版没有对应主动触发分支。WING-8004 用于构建工具链检查。

编号范围按 Wing 领域分组，三方升级不能改变 Wing 编号。表内重试描述是 CP 的处理建议，不代表 SDK 一定自动重试。无填充、模块尚未就绪、取消和未实现等可恢复结果不应导致宿主崩溃。

| 错误码 | symbol | 含义 | 建议处理 |
| --- | --- | --- | --- |
| WING-1001 | INVALID_PRODUCT_CODE | 产品 Code 不合法 | 修正 Wing 产品配置后重新构建 |
| WING-1002 | PRODUCT_ID_MISMATCH | 返回产品与请求不一致 | 核对后台，不使用该响应 |
| WING-1003 | PACKAGE_MISMATCH | 后台或包内配置与宿主包名不一致 | 核对 Demo 或产品包名 |
| WING-1004 | PLATFORM_MISMATCH | 配置平台不是当前 Android | 修正后台平台 |
| WING-1005 | CONFIG_REQUEST_FAILED | 配置请求失败 | 按规则回退或退避重试 |
| WING-1006 | CONFIG_TIMEOUT | 配置请求超时 | 按规则回退，勿紧循环重试 |
| WING-1007 | CONFIG_RESPONSE_INVALID | JSON 或配置格式异常 | 保留成功快照，维护方检查响应 |
| WING-1008 | CONFIG_REQUIRED_FIELD_MISSING | 必配字段为空或缺失 | 维护方补全后台配置 |
| WING-1009 | CONFIG_RATE_LIMITED | 配置接口限流 | 遵守 Retry-After |
| WING-1010 | CONFIG_NOT_FOUND | 配置未找到或尚未同步 | 核对 Code，按规则使用有效缓存 |
| WING-1011 | CONFIG_UNAVAILABLE | 没有可用的运行快照 | 暂停 SDK 能力，宿主继续运行 |
| WING-1012 | CONFIG_IDENTITY_REBUILD_REQUIRED | 运行身份与包内绑定不一致 | 拒绝热切，重新构建发布 |
| WING-1013 | CONFIG_REVENUE_RULE_INVALID | 可选渠道收益规则格式错误，已回退产品默认规则；不阻止初始化 | 修正对应渠道的两个数字字段；Debug 日志包含无效规则数量和 key |
| WING-2001 | SDK_NOT_READY | Wing 尚未具备所需能力 | 查询状态，不无限等待 |
| WING-2002 | INIT_TIMEOUT | 预留；当前不对第三方初始化设置统一超时 | 查询各模块状态 |
| WING-2003 | MODULE_INIT_FAILED | 三方模块初始化失败 | 维护方核对配置与平台反馈 |
| WING-2004 | MODULE_NOT_READY | 所需模块尚未就绪 | 使用其他已就绪能力或稍后重试 |
| WING-2005 | PRODUCT_SWITCH_NOT_ALLOWED | 同进程尝试切换产品 | 保持单产品，修正调用 |
| WING-2006 | CONSENT_REQUIRED | 历史编号保留，当前流程不产生 | CP 无需提交 Wing 授权状态 |
| WING-2007 | MODULE_NOT_INCLUDED | 所需实现没有随包提供 | 升级正确的 Wing 发行版 |
| WING-2008 | PROTOCOL_UNSUPPORTED | 配置协议或必需能力不支持 | 使用兼容配置或 Wing 版本 |
| WING-2009 | INIT_NOT_MAIN_PROCESS | 在非 Application 主进程调用初始化 | 当前进程跳过 SDK，主进程照常初始化 |
| WING-2010 | INIT_PROCESS_UNAVAILABLE | 无法识别当前进程 | 不启动三方，可稍后重试并检查设备日志 |
| WING-3001 | AD_TYPE_NOT_CONFIGURED | 没有该类型广告位 | 继续业务，后台按需配置 |
| WING-3002 | AD_PLACEMENT_NOT_CONFIGURED | 指定广告位不属于当前配置 | 查询有效广告位再调用 |
| WING-3003 | AD_NOT_READY | 尚无可展示广告 | 先加载或继续业务 |
| WING-3004 | AD_PLACEMENT_AMBIGUOUS | 同类型有多个位而未选择 | 显式传入有效 Wing 广告位引用 |
| WING-3005 | AD_TYPE_MISMATCH | 广告位类型与接口不符 | 使用对应类型接口 |
| WING-3006 | AD_PLACEMENT_STALE | 广告位引用已过期 | 从当前配置重新获取 |
| WING-3007 | AD_ALREADY_SHOWING | 已有全屏广告展示 | 当前展示结束后再请求 |
| WING-3008 | AD_NO_FILL | 广告请求没有填充 | AutoAd 继续自动加载，CP 继续业务 |
| WING-3009 | AD_LOAD_TIMEOUT | 广告加载超时 | 结束本次等待，有限重试 |
| WING-3010 | AD_LOAD_FAILED | 广告加载失败 | 维护方通过 Debug 查看平台原因 |
| WING-3011 | AD_SHOW_FAILED | 广告展示失败或展示回调丢失 | 完成本次失败回调，继续业务。调试日志中的 `display_timeout` 表示宿主已恢复焦点且展示超时 |
| WING-3012 | ACTIVITY_INVALID | 无有效 Activity | 在有效前台页面调用 |
| WING-3013 | AD_REQUEST_CANCELED | 页面销毁或请求取消 | 清理本次状态，不自动发奖 |
| WING-3014 | AD_TYPE_UNSUPPORTED | 本版未开放该广告格式 | 横幅、原生仅保留框架 |
| WING-3015 | AD_CONTAINER_INVALID | 开屏容器未挂载、不可见、过小或不属于当前窗口 | 调整容器或使用默认全屏容器 |
| WING-3016 | AD_VENDOR_CONFIG_INVALID | TopOn 应用、广告位或广告源配置错误 | 维护方修正后台，避免无意义重试 |
| WING-3017 | AD_RATE_LIMITED | TopOn 加载/展示频控或正在加载 | 等待平台策略允许，不紧循环请求 |
| WING-3018 | AD_SCENARIO_REPORT_FAILED | TopOn 默认场景统计失败 | 诊断记录，不阻止广告展示 |
| WING-4001 | ATTRIBUTION_REQUEST_FAILED | 归因请求失败 | 保留有效结果或 Unknown，等待恢复 |
| WING-4002 | ATTRIBUTION_TIMEOUT | 归因等待超时 | 继续业务，监听迟到结果 |
| WING-4003 | ATTRIBUTION_DATA_INVALID | 归因内容不能识别 | 不按自然量处理，维护方核对 |
| WING-5001 | REVENUE_DATA_INVALID | 收益数据无效 | 忽略该条并诊断，不自行填造金额 |
| WING-5002 | USD_VALUE_UNAVAILABLE | 缺少美元收益或美元 eCPM | 跳过本次标准事件。同一展示后续收到完整金额时可正常处理一次 |
| WING-5003 | REVENUE_QUEUE_LIMIT | 收益暂存超限或过期 | 按限额策略处理并记录诊断 |
| WING-5004 | REVENUE_HANDOFF_FAILED | 明确未提交或移交结果不确定 | Debug 区分 preflight/uncertain/recover；仅 preflight 有界重试 |
| WING-5005 | REVENUE_STORAGE_FAILED | 账本或暂存写入失败 | 诊断存储状态，不重复扣量 |
| WING-5006 | REVENUE_RETRY_EXHAUSTED | 明确未提交的重试次数耗尽 | 保留 failed 记录至队列清理；维护方排查模块状态 |
| WING-5007 | REVENUE_VENDOR_REQUEST_FAILED | AF 请求回调失败 | Debug 含厂商数字错误码和事件摘要；不由 Wing 复制重发 |
| WING-5008 | REVENUE_CALLBACK_FAILED | 可选收益快照或 CP 收益回调异常 | Debug 查看 snapshot/client 阶段；不重试 CP 回调，不中断标准事件和广告流程 |
| WING-5009 | REVENUE_CALLBACK_LIMIT | 可选收益监听或单次展示去重容量达到上限 | 最多保留 64 次展示、每次 256 个不同曝光；超限释放监听并诊断，不影响原有标准收益 |
| WING-6001 | NOT_IMPLEMENTED | 非标准事件接口暂未实现 | 不视为上报成功，不重试刷日志 |
| WING-7001 | THIRD_PARTY_LOG_CONTROL_UNAVAILABLE | 某平台缺少所需日志控制能力 | 查询支持范围或设备侧操作 |
| WING-7002 | DEBUG_RESTART_REQUIRED | 该平台调试变更需重启 | 需要完整日志时重启 Demo |
| WING-8001 | BUILD_CONFIG_UNAVAILABLE | 构建没有可用产品快照 | 获取有效快照再构建 |
| WING-8002 | BUILD_IDENTITY_MISMATCH | 构建包名或平台与配置不符 | 修正构建与后台产品信息 |
| WING-8003 | BUILD_DEPENDENCY_CONFLICT | 依赖偏离验证组合或冲突 | 由 Wing 维护方处理 |
| WING-8004 | BUILD_TOOLCHAIN_UNSUPPORTED | 工具链不在支持范围 | 使用公布的兼容组合 |
| WING-8005 | BUILD_CONFIG_INVALID | 构建配置内容不合法 | 修正后台并重新解析快照。若提示 `admob_app_id`，检查是否将带斜杠的广告单元 ID 填进了应用 ID 字段 |

构建插件自己的普通错误正文同样采用 Wing 码；Gradle、编译器、系统和第三方工具独立输出不属于运行库 Logger 的控制范围。

## 验收

独立 Demo 分别验证 Debug 开启、关闭及初始化前后切换。关闭时逐项触发配置错误、缺广告位、无填充和非标准占位接口，Wing 日志正文必须只有上述代码。打开时检查计算过程和三方可控调试信息，并确认 Wing 日志始终不含完整 Key。其余厂商开关及实际日志输出仍需真机确认，无法保证关闭独立厂商日志。

## 在 Android Studio 定位广告、归因和事件问题

Demo 自动开启 Debug。安装最新 Debug APK，在 Logcat 选中手机，先使用：

```text
package:com.xyzytest.testtesttest tag:WingSDK
```

新版 Wing 错误日志带 `diagnostic` 和 `part`。同一次诊断的长错误会分段输出，保留第三方回调提供的全部子错误，不因 Logcat 单条长度限制丢掉尾部。按同一个 `diagnostic` 编号查看全部分段；Debug 关闭后仍只有 `WING-nnnn`。

### 广告加载

Wing 自身的广告校验错误（如 `WING-3001`、`WING-3003`、`WING-3012`）也包含 `type`、`operation`、`placement_ref` 和 `placement_suffix`，例如：

```text
WING-3003 diagnostic=41 part=1/1 module=ads stage=validate type=interstitial operation=show placement_ref=24d108bfe99f placement_suffix=***4969b8
```

`operation=load` / `show` / `availability` 分别表示加载、展示和可用状态查询；查询只返回错误对象，不主动刷日志。未配置、同类型多广告位未指定或尚无配置时，无法确定的广告位标记为 `unresolved`，但仍标明调用的广告类型。Debug 关闭后日志依旧只输出错误码。

`stage=ad.preload` / `stage=ad.cache` 标明 `type`、`placement_ref`；`placement_suffix` 是广告位 ID 的末六位，用于与后台比对。`placement_ref` 是稳定摘要，用于关联同一个广告位的请求和错误。

TopOn 错误包括 `vendor_code`、`vendor_message`、`platform_code`、`platform_message` 和 `vendor_full_error`。后者来自 `AdError.getFullErrorInfo()`：当平台提供广告源明细时，可查看每个 `network_name`、`network_firm_id`、`platformCode`、`platformMSG`。广告源 ID 脱敏为稳定摘要；未提供的子码显示 `not_provided`，不猜测。

`type=rewarded` 是激励，`interstitial` 是插屏，`app_open` 是开屏。加载时顶层 `1002204`（旧版 `4001`）表示该次请求未填充，对应 WING-3008。可按各广告源的明细排查。展示时顶层 `4001000` 且子码为 `4001002` 表示没有可展示的缓存，对应 WING-3003。没有明细时可查看厂商原生 Tag。

### AF 归因与事件

- `stage=attribution.result`：当前归因状态。
- `stage=attribution`：AF 安装归因失败的脱敏描述。此回调没有独立数字错误码，显示 `vendor_code=not_provided`。
- `stage=revenue.handoff`：Wing 已调用第三方事件接口，包含事件名及 `event_id`，不代表服务端到账。
- `stage=revenue.vendor_request`：AF 请求失败，包含 `vendor_code` 和脱敏后的 `vendor_message`。
- `stage=revenue.vendor_ack`：AF 请求成功回调，可按 `event_id` 对应提交记录。
- `stage=revenue.uncertain`：调用第三方时出现异常，包含脱敏异常原因；维持原有隔离策略，不增加盲目重发。

AF 的回调可能来自提交后的一段时间，应按 `event_id` 关联，而不是仅按相邻日志判断。非标准事件仍未实现，只返回 `WING-6001`，没有真实发送请求或子错误。

### Firebase 原生日志与 DebugView

Firebase `logEvent()` 没有逐条服务端成功/失败回调。Wing 对其移交日志标注 `acknowledgement=unavailable`，只记录已调用和可捕获的同步异常。

在 Logcat 中去掉 `tag:WingSDK`，保留包名，可一起看 Firebase 的 `FA` / `FA-SVC` 和其他三方 Tag。需要 DebugView 时，在终端执行：

```sh
adb shell setprop debug.firebase.analytics.app com.xyzytest.testtesttest
```

然后操作 Demo，并在 Firebase 控制台 DebugView 检查。调试完成恢复：

```sh
adb shell setprop debug.firebase.analytics.app .none.
```

Wing 的诊断会隐藏已知 Key、常见凭据字段、设备标识、邮箱和 URL；不要直接把三方原生日志整份公开。DebugView 的设备设置与 Wing Debug 开关相互独立。

参考：[TopOn 完整错误信息](https://help.toponad.net/cn/docs/qYfOSS)、[AF 请求错误回调](https://dev.appsflyer.com/hc/docs/android-sdk-reference-appsflyerrequestlistener)、[Firebase DebugView](https://firebase.google.com/docs/analytics/debugview)。
