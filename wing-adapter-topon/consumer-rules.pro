# OkHttp 4.10 optional JVM TLS integrations, following upstream okhttp3.pro:
# https://github.com/square/okhttp/blob/parent-4.12.0/okhttp/src/main/resources/META-INF/proguard/okhttp3.pro
# Android uses the platform TLS provider. Keep this list exact; do not suppress vendor SDK classes.
-dontwarn org.bouncycastle.jsse.BCSSLParameters
-dontwarn org.bouncycastle.jsse.BCSSLSocket
-dontwarn org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
-dontwarn org.conscrypt.Conscrypt$Version
-dontwarn org.conscrypt.Conscrypt
-dontwarn org.conscrypt.ConscryptHostnameVerifier
-dontwarn org.openjsse.javax.net.ssl.SSLParameters
-dontwarn org.openjsse.javax.net.ssl.SSLSocket
-dontwarn org.openjsse.net.ssl.OpenJSSE

# Pangle 8.1.0.3 leaves these CLASS-retention annotation descriptors in its AAR.
# They are not executable types. VendorOptionalTypesTest verifies the references.
-dontwarn com.bytedance.sdk.openadsdk.core.model.NetExtParams$RenderType
-dontwarn com.bytedance.sdk.openadsdk.core.settings.TTSdkSettings$FETCH_REQUEST_SOURCE

# Pangle's TikTok companion 1.6.0 detects Billing at runtime and selects
# EmptyBillingProxy when absent. Do not add purchases to an ads-only host.
# Tests execute the no-Billing fallback; hosts providing Billing need their own
# IAP compatibility validation. Keep these exceptions exact, not a package glob.
-dontwarn com.android.billingclient.api.BillingClient
-dontwarn com.android.billingclient.api.BillingClient$Builder
-dontwarn com.android.billingclient.api.BillingClientStateListener
-dontwarn com.android.billingclient.api.PurchasesUpdatedListener

# Kwai 1.2.26 weapon component: all references to this absent domestic-SDK
# bridge are inside catch-all/Throwable handlers. Tests audit every call site
# and exercise its fallback without installing the domestic SDK.
-dontwarn com.kwad.sdk.datacollection.KsSafetyPrivateDataController
