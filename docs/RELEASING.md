# WingSDK 发布维护

## 开发交付验证

固定 JDK 17、Gradle 8.11.1、AGP 8.10.1、Kotlin 2.2.21、Android API 36。设置 JAVA_HOME 和 Android SDK 路径后执行：

```sh
python3 scripts/verify_delivery.py
# 已缓存所有依赖和有效产品快照时：
python3 scripts/verify_delivery.py --offline
# CI 使用无真实密钥的构建夹具，APK 不用于运行验收：
python3 scripts/verify_delivery.py --fixture
```

脚本执行单元测试、插件功能测试、Demo Debug/混淆 Release、Lint、当前版本 Maven 打包、制品扫描，再用真实 ZIP 解压目录构建独立 Java CP 工程的 Debug/混淆 Release。CP 工程不声明任何第三方依赖。输出 ZIP、SHA-256 和 verification.json，日志在 build/reports/delivery。通用制品不得包含产品快照；已知本机产品密钥匹配扫描不等同于全面秘密审计。

CI 位于 .github/workflows/verify.yml，使用临时构建配置，不依赖产品后台或真实密钥；仍需联网下载第三方 Maven 组件。上传的 fixture 制品仅用于检查。不要把 --fixture 用于真实 Demo 验收；该参数会写入本机构建缓存，之后需联网重新获取真实配置并重新构建。

## 厂商警告检查

脚本强制重新构建 Demo Release，提取 R8 缺失类，并与 scripts/release-warning-baseline.json 比较。新增缺失类让开发验证失败；既有清单只用于识别变化，不代表运行安全，也没有为这些类增加 dontwarn 或 ignorewarnings。正式准备发布时执行：

```sh
python3 scripts/verify_delivery.py --strict-release
```

严格模式只要仍存在缺失类就失败。当前 Pangle IAP BillingClient 引用、Pangle 两个内部类型、Kwai 内部类型尚未闭环；不要为消除提示擅自接入支付组件、补空类或升级单个适配器。由 Wing 维护方核对厂商完整组合，在后续版本修复并验证实际广告源。OkHttp 可选 TLS 类型和 AF/TaurusX 元数据提示也保留在构建记录中。即便严格检查通过，仍需单独完成真实运行验收。

## 版本、发布和回滚

1. wing-version.properties 是运行库和插件版本源；同步 CP 示例版本和 Demo versionCode，记录 CHANGELOG。已交付的 Maven 版本不得覆盖；变更须发布新版本。
2. 六个 Android 库、两个插件和插件标记必须同版本交付。公开 API 保持稳定，CP 只升级 Wing 两个插件版本；代码及第三方依赖变化需要 CP 重新打包发布。
3. CI 成功后建立对应 Git 提交与发行 Tag，记录 commit、ZIP SHA-256、依赖清单和平台验收证据。本轮建立本地源码提交基线，尚未推送 GitHub，未创建发行 Tag 或正式 Maven 仓库；不能用本地 ZIP 代替已上线发布。
4. 先在独立 Demo 验收三种广告格式和实际广告源、AF 归因、Firebase/AF 两个标准事件、离线恢复及 Android 24/当前系统/16 KB 设备，再试接首批 CP。构建验证不能证明平台到账。
5. 回滚同时检查数据库与配置兼容。0.1.6-dev 将账本从 v3 升级到 v4，不能直接降回旧 0.1.5 二进制读取新账本。出现问题优先前向修复，或提供保留 v4 读取能力的回退版本；不得清除宿主数据来回滚。已发送收益不可撤销。
6. 后台配置可调整已支持的策略和广告位；替换三方、变更项目身份或新增原生能力仍需新版本。继续使用现有版本控制可验证兼容范围，不放开未知工具链或第三方组合。

## 官方依据

- [AppsFlyer 事件回调及 SDK 离线队列](https://dev.appsflyer.com/hc/docs/in-app-events-android)：网络错误交给 SDK 队列处理，Wing 不叠加收入重发。
- [FirebaseAnalytics 参数说明](https://firebase.google.com/docs/reference/android/com/google/firebase/analytics/FirebaseAnalytics)：对外事件标识使用固定 64 字符摘要。
- [TopOn 全自动加载](https://help.toponad.net/docs/Fully-automatic-loading)：展示调用前记录默认场景到达，预加载不计场景到达。
