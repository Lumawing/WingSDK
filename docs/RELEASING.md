# WingSDK 发布维护

当前准备版本为 1.3.1（TopOn 6.6.45），按用户明确授权的已验证范围准备正式上传包；源码版本统一取自 `wing-version.properties`。外部接入教程只维护原飞书文档；本文件面向维护方。

## 1. 固定发布源码

核对全部改动、版本、CP 示例及变更记录，提交源码并建立对应 `v版本号` Tag。六个 Android 库、两个插件和插件标记必须同版本。已发布制品不得覆盖或删除。

## 2. 验证候选制品

```sh
python3 -m unittest discover -s scripts/tests
python3 scripts/verify_delivery.py --strict-release
```

验证包括单元/插件测试、独立 CP Maven 消费、Debug 和混淆 Release、Lint、第三方缺失类型、产品配置泄漏扫描及已声明工具链组合。真实发布不得使用 `--fixture`。已缓存全部依赖时可使用 `--offline`，但仍须保持合法的产品快照。

- 发布 ZIP：`build/distributions/WingSDK-版本-local-maven.zip`
- 构建报告：同目录的 `WingSDK-版本-verification.json`
- 独立 CP APK：同目录的 `WingSDK-版本-cp-demo-debug.apk`
- 详细日志：`build/reports/delivery/`

构建通过不能证明平台到账或全部设备行为。真实设备/平台证据单独绑定实际版本、制品 SHA-256、验收人和各检查项。不得把历史版本测试、SDK 本地提交或无填充误写为本版完整平台验收通过。

## 3. 发布门禁

```sh
python3 scripts/check_release.py
```

默认门禁要求 `build/reports/delivery/runtime-acceptance.json` 记录当前制品的归因、三种广告、Firebase/AF 收益、账本升级、混淆消费包和设备范围证据。记录格式由 `scripts/check_release.py` 校验。

已有两个受限模式：`--public-beta` 需要绑定本次制品的明确公测授权及未验证范围；`--maintenance` 只允许构建/插件改动，不能批准运行时代码改动。没有对应授权/证据时不能切换模式、复制旧批准或修改门禁绕过失败。

## 4. 生成并上传静态 Maven 目录

仓库：`https://wing-maven.cn-sh2.ufileos.com/`。上传由维护方使用现有对象存储客户端操作，CP 匿名下载。

```sh
python3 scripts/release_repository.py prepare
```

仅在相应受限验收已获授权并通过时，给 prepare 传入相同的验收模式。

将 `build/manual-upload/版本/` 内的 **com 和 wing 两个目录** 合并上传到 Bucket 根目录，保留所有层级。不能只上传 ZIP、只上传 com，或在外层再套一个版本目录。检查文件已存在时只允许内容完全一致；禁止覆盖不同内容。

上传后执行：

```sh
python3 scripts/release_repository.py verify
python3 scripts/release_repository.py promote
```

verify 匿名下载并核对文件摘要；promote 只有在制品完整且门禁通过后，才生成独立的 `版本-promotion/wing/releases/stable.json`。**最后上传该推荐索引**。未上传索引时固定版本仍可构建，但升级命令无法发现推荐新版。

RC 不能进入正式推荐索引。撤回只调整推荐信息，不删旧制品。上传并验证完成后，才能将飞书指南中的目标版本标记为可用并通知 CP。

可选自动升级构建入口位于 `delivery/wing-build`，单独交付给 CP 放在其 `gradlew` 旁，不上传到 Maven 制品目录。CP 使用 `sh wing-build :app:assembleRelease`；入口先运行 `wingUpdate`，成功后启动独立构建。它只接收任务名，显式 `--offline` 时跳过升级并离线构建；Windows/CI 可配置等价的两个顺序步骤，第一步失败时停止。推荐索引未上传前不会发现新版本，旧 CP 必须一次性采用该入口或 CI 流程；已安装 App 不会动态更新。

## 5. 发布后检查

从公开 Maven 进行独立消费构建；验证检查更新、升级、下一次构建生效及回退。CP 提交更新后的 `gradle.properties`，本地 `.wing/` 不提交 Git。代码修复和三方升级均需要 CP 重新打包并发布应用。

保留源码提交、Tag、发布报告、依赖清单及 SHA-256。仓库服务端的防覆盖和生命周期规则由维护方保持有效，客户端校验不能替代服务端限制。
