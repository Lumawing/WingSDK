# WingSDK 发布维护

当前 1.0.0 用于首轮线上公测，完整步骤见 [发布说明](RELEASE_1.0.0.md)。默认检查仍要求完整运行证据；明确公测时使用 `check_release.py --public-beta`，单独绑定用户授权、制品摘要和未验证范围，不填写虚假的运行通过项。当前静态仓库由维护方手工上传。

## 开发交付验证

固定 JDK 17、Gradle 8.11.1、AGP 8.10.1、Kotlin 2.2.21、Android API 36。设置 JAVA_HOME 和 Android SDK 路径后执行：

```sh
python3 scripts/verify_delivery.py
# 已缓存所有依赖和有效产品快照时：
python3 scripts/verify_delivery.py --offline
# CI 使用无真实密钥的构建夹具，APK 不用于运行验收：
python3 scripts/verify_delivery.py --fixture --strict-release
```

脚本执行单元测试、插件功能测试、Demo Debug/混淆 Release、Lint、当前版本 Maven 打包、制品扫描，再用真实 ZIP 解压目录构建独立 Java CP 工程的 Debug/混淆 Release。CP 工程不声明任何第三方依赖。输出 ZIP、SHA-256 和 verification.json，日志在 build/reports/delivery。通用制品不得包含产品快照；已知本机产品密钥匹配扫描不等同于全面秘密审计。

CI 位于 .github/workflows/verify.yml，使用临时构建配置，不依赖产品后台或真实密钥；仍需联网下载第三方 Maven 组件。上传的 fixture 制品仅用于检查。不要把 --fixture 用于真实 Demo 验收；该参数会写入本机构建缓存，之后需联网重新获取真实配置并重新构建。

## 厂商警告检查

脚本强制重新构建 Demo Release，提取 R8 缺失类，并与 scripts/release-warning-baseline.json 比较。当前基线为空，任何未处理缺失类都让验证失败。可选类型例外必须有固定依赖版本、字节码依据和回归测试，不使用全包忽略或全局忽略。正式准备发布时执行：

```sh
python3 scripts/verify_delivery.py --strict-release
```

0.1.8-dev 的严格检查已通过。原七项分别为 Pangle 的两项非运行时注解、TikTok companion 的四项可选 Billing 引用、Kwai 的一项有异常回退的内部桥接；已作精确 consumer 规则处理，并增加四项回归测试，详见 [审查记录](VENDOR_OPTIONAL_TYPES.md)。这些类型没有被补入安装包，也未引入支付依赖、空类或改变厂商版本。OkHttp 的九项可选 TLS 类型保留既有精确规则；AF/TaurusX 两项 Kotlin 元数据提示仍记录在报告中。严格检查证明无未处理的 R8 缺失类报告，不等同于任意广告源或宿主组合均已运行验证。

## 版本、发布和回滚

1. wing-version.properties 是运行库和插件版本源；同步 CP 示例版本和 Demo versionCode，记录 CHANGELOG。已交付的 Maven 版本不得覆盖；变更须发布新版本。
2. 六个 Android 库、两个插件和插件标记必须同版本交付。公开 API 保持稳定，CP 只修改 wingSdkVersion，两个插件共用这一版本；代码及第三方依赖变化需要 CP 重新打包发布。
3. CI 成功后建立对应 Git 提交与发行 Tag，记录 commit、ZIP SHA-256、依赖清单和平台验收证据。发布前必须由维护方完成源码提交与 Tag；当前尚未向正式 Maven 仓库上传，不能用本地 ZIP 代替已上线发布。
4. 先在独立 Demo 验收三种广告格式和实际广告源、AF 归因、Firebase/AF 两个标准事件、离线恢复及 Android 24/当前系统/16 KB 设备，再试接首批 CP。构建验证不能证明平台到账。
5. 回滚同时检查数据库与配置兼容。0.1.6-dev 将账本从 v3 升级到 v4，不能直接降回旧 0.1.5 二进制读取新账本。出现问题优先前向修复，或提供保留 v4 读取能力的回退版本；不得清除宿主数据来回滚。已发送收益不可撤销。
6. 后台配置可调整已支持的策略和广告位；替换三方、变更项目身份或新增原生能力仍需新版本。继续使用现有版本控制可验证兼容范围，不放开未知工具链或第三方组合。

## 官方依据

- [AppsFlyer 事件回调及 SDK 离线队列](https://dev.appsflyer.com/hc/docs/in-app-events-android)：网络错误交给 SDK 队列处理，Wing 不叠加收入重发。
- [FirebaseAnalytics 参数说明](https://firebase.google.com/docs/reference/android/com/google/firebase/analytics/FirebaseAnalytics)：对外事件标识使用固定 64 字符摘要。
- [TopOn 全自动加载](https://help.toponad.net/docs/Fully-automatic-loading)：展示调用前记录默认场景到达，预加载不计场景到达。

## 当前静态仓库：手工上传

当前采用 UCloud US3 静态 Maven 目录，下载根地址为 `https://wing-maven.cn-sh2.ufileos.com/`，CP 匿名读取，上传由维护方自行操作。0.1.7-dev 的 160 个远程文件已与交付 ZIP 完整比对，独立 Java Demo Debug 在线仓库构建通过；它仍为开发试接版。本次准备 1.0.0，上传目录为 `build/manual-upload/1.0.0/com`；上传后再核验线上文件。

维护方上传时将当前版本 Maven 目录内的 `com` 文件夹放到 Bucket 根目录，保持所有层级；不要仅上传 ZIP，也不要额外套上版本号目录。保留既有版本，不覆盖或删除。新版本全部上传并核验后再通知 CP。

US3 下载地址不作为下面 `publishWingRemote` 的账号密码上传地址。手工上传不会自动执行 Gradle 的 HTTPS 发布检查，正式版必须先执行严格验证及对应范围的发布检查（完整验收为 `python3 scripts/check_release.py`，此次公测为 `python3 scripts/check_release.py --public-beta`）；下载成功不能替代正式发布验收。当前仓库防覆盖/生命周期配置尚未核验。

## 其他 Maven 仓库与发布配置

GitHub 源码仓库存放代码；Maven 仓库存放 Gradle 下载的 AAR、JAR、POM、插件标记和模块元数据，两者地址不能混用。SDK 原生代码升级仍要求 CP 修改版本并重新打包发布，已安装应用不会自动更换 SDK 二进制。

可选部署方式：

- 自有 HTTPS Maven 仓库：维护方配置上传账号、CP 下载权限和禁止覆盖版本规则。下载与上传地址可以不同。需要最简接入且允许公开制品时可开放匿名读取；私有制品按 CP 分配只读账号。
- GitHub Packages：无需单独部署服务，关联现有 WingSDK 源码仓库；Maven 地址形式为 `https://maven.pkg.github.com/lumawing/WingSDK`。CP 下载公开或私有 Maven 包均需认证，不能直接把源码 URL 当下载地址。当前尚未启用/验证该远程地址。[GitHub 官方说明](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-gradle-registry)

正式地址确认前，可在本机演练完整发布（目录需为专用空目录）：

```sh
./gradlew publishWingRemote -PwingPublishUrl=file:/tmp/wing-maven-staging
```

此任务发布六个 Android 库、两个插件及标记。file 仓库允许开发版本；HTTPS 发布要求固定正式版本或 `-rc.N`，不允许 `-dev`。

正式 HTTPS 发布使用环境变量：

```sh
export WING_MAVEN_URL='https://仓库域名/发布路径'
# 以下账号凭据通过 CI Secrets 或本地安全配置注入，不写入源码：
# ORG_GRADLE_PROJECT_wingRemoteUsername
# ORG_GRADLE_PROJECT_wingRemotePassword
./gradlew publishWingRemote
```

下载侧在 CP 的 `gradle.properties` 设置 `wingMavenRepository` 和 `wingSdkVersion`。若需认证设置 `wingMavenAuthenticated=true`，只读账号由本机 Gradle 配置或 CI 环境变量 `ORG_GRADLE_PROJECT_wingDownloadsUsername` / `ORG_GRADLE_PROJECT_wingDownloadsPassword` 注入。不要把发布账号提供给 CP。完整可复制示例见 QUICK_START.md。

### 发布顺序与运行验收

1. 固定新版本、完成代码和文档审查，提交干净源码并建立 `v版本号` Tag。
2. 执行 `python3 scripts/verify_delivery.py --strict-release`；任何缺失类型阻止正式发布。
3. 使用本次制品完成真实设备及平台验收，保存 `build/reports/delivery/runtime-acceptance.json`。该文件不进入制品，避免制品摘要循环依赖。
4. 执行 `python3 scripts/check_release.py`，再执行发布任务。所有 HTTPS 发布任务入口均再次运行检查。
5. 发布后从真实下载地址做独立 CP 工程构建；维护方确认仓库禁止覆盖版本，再通知 CP 可用版本。当前通用发布任务仅完成本地 file 仓库演练；US3 的手工上传及匿名下载联调见上节，不代表通用 HTTPS 认证上传已经验收。

运行记录格式（将示例值替换为实际证据，不能仅为通过检查填写 true）：

```json
{
  "version": "1.0.0",
  "approved_by": "实际验收人",
  "tested_distribution_sha256": "verification.json 中本次制品摘要",
  "checks": {
    "first_launch_attribution": {"passed": true, "evidence": "首次启动无需切换后台的归因日志及平台结果"},
    "rewarded": {"passed": true, "evidence": "设备、广告源、奖励和关闭记录"},
    "interstitial": {"passed": true, "evidence": "设备、广告源及展示记录"},
    "app_open": {"passed": true, "evidence": "开屏加载、展示、退出及失败继续业务记录"},
    "firebase_revenue": {"passed": true, "evidence": "两个标准事件的平台记录"},
    "appsflyer_revenue": {"passed": true, "evidence": "两个标准事件的平台记录"},
    "upgrade_preserves_ledger": {"passed": true, "evidence": "覆盖升级前后账本记录"},
    "minified_consumer": {"passed": true, "evidence": "混淆 CP 包实际运行记录"},
    "supported_devices": {"passed": true, "evidence": "支持设备/API/页大小验证矩阵"}
  }
}
```

发布门禁核对记录完整性，不代替人工审查。客户端发布任务不保证远程上传原子性；部分上传失败时先核对仓库状态，不覆盖已发布文件。不可变版本限制必须由仓库服务端执行。
