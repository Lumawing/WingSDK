# 固定厂商组合的缺失类型审查（0.1.8-dev）

本次没有补入伪造类、Google Billing 或国内快手 SDK，也没有修改厂商二进制及广告平台版本。通过实际依赖的字节码、回归测试判断可选引用，对精确的七个类添加 consumer dontwarn。类型仍不随包提供；“R8 没有未处理缺失类型”不能解释成“所有类型都已补齐”，更不能替代逐广告源运行测试。

## Pangle 注解（两项）

pag-sdk 8.1.0.3 的 pag-sdk-ad:unfat-8103-20260527163743-release：

- NetExtParams$RenderType 只存在于 core.model.mq 的 int 字段 ef 的 RuntimeInvisibleAnnotations。
- TTSdkSettings$FETCH_REQUEST_SOURCE 只存在于 core.settings.ku 方法参数的 RuntimeInvisibleParameterAnnotations。

扫描 classes.jar 确认每种缺失描述符仅出现于上述一个类，没有用于执行指令。VendorOptionalTypesTest 固定这些注解用途并检查执行引用。

## Pangle TikTok companion 的 Billing 兼容（四项）

tiktok-business-android-sdk-comp 1.6.0 由 Pangle 的原始 POM 传递引入，POM 没有声明 Billing 依赖。GPBillVersions 读取宿主 Billing 元数据/BuildConfig，失败捕获 Throwable 并返回 NONE；TTBillingFactory 在 NONE 时创建 EmptyBillingProxy，仅在识别到相应 Billing 版本时创建 V5_V8BillingProxy。

精确例外为 BillingClient、BillingClient$Builder、BillingClientStateListener、PurchasesUpdatedListener。VendorFallbackTest 在没有 BillingClient 的真实厂商 classpath 上执行工厂，确认 NONE / EmptyBillingProxy。该结论用于无内购依赖的 Wing Demo；宿主自行使用 Billing 时仍需验证其实际版本，不承诺任意内购组合兼容，也不通过广泛忽略 Billing 包隐藏新问题。

## Kwai 可选内部桥接（一项）

adImpl 1.2.26 引用了国内命名空间的 KsSafetyPrivateDataController，但 adApi/adImpl 均没有包含它。完整扫描 adImpl classes.jar，共 8 个类、25 个方法引用；所有方法调用指令均位于 catch-all 或 Throwable 的保护范围。bf 的调用失败返回厂商自带 RISK_EXCEPTION_HAPPEN 等默认值。

VendorOptionalTypesTest 每次遍历整个 adImpl jar，检查所有相关调用的异常保护，防止版本变更引入无保护路径。VendorFallbackTest 确认桥接类缺失时 bf.a(Context) 正常返回厂商回退值。缺失时原本就走该回退；本次规则没有改变采集或广告逻辑。此检查不证明所有 Kwai 广告源已通过线上填充和收益验收。

## 发布约束

- 上述为 Wing 对锁定厂商制品的技术审查，不声称是厂商专门发布的七类忽略清单。
- 另九个可选 TLS 例外依据 [OkHttp 官方 consumer 规则](https://github.com/square/okhttp/blob/parent-4.12.0/okhttp/src/main/resources/META-INF/proguard/okhttp3.pro)。
- baseline 现在为空，CI 使用 --strict-release；出现任何新的未处理缺失类型必须失败。
- 更换上述厂商版本需重新审查引用、规则及真实设备行为。AF/TaurusX 的 Kotlin companion 元数据警告单独记录，不冒充缺失类已解决即全量零警告。

## 审查输入 SHA-256

- `com.pangle.global:pag-sdk-ad:unfat-8103-20260527163743-release`：`cf0d673a97c132473cde172cb0511cb6e42c3ac49a103d51d6655ee327129a6a`
- `com.pangle.global:tiktok-business-android-sdk-comp:1.6.0`：`53f7c139d17fa7e33da19977dc640e781009e964340ca8ae2f4373a6253271d9`
- `io.github.kwainetwork:adImpl:1.2.26`：`313fed13eaa973426cda2aa61781bda0c74094203fb88f596817a31a47f1de7a`
- `io.github.kwainetwork:adApi:1.2.26`：`db18b01b5093f4255aaf1150a226047844487203e86892d95916f45b86a5c98d`
