plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android { namespace = "com.lumawing.sdk.adapter.topon" }
kotlin { jvmToolchain(17) }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.ow2.asm:asm-tree:9.7.1")
    testImplementation("org.robolectric:robolectric:4.17")
    implementation(project(":wing-core"))
    // Keep Core and Tramini on the same fixed TopOn release.
    implementation("com.anythink.sdk:core-tpn:6.6.72.1")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.browser:browser:1.4.0")

    implementation("com.anythink.sdk:adapter-tpn-vungle:7.8.1.1.0")
    implementation("com.vungle:vungle-ads:7.8.1")
    implementation("com.google.android.gms:play-services-basement:18.1.0")

    implementation("com.anythink.sdk:adapter-tpn-unityads:4.22.0.1.0")
    // Unity's [0.3.0,0.4.0) range must not select different binaries on later CP builds.
    implementation("com.unity3d.ads:unity-ads:4.22.0") {
        exclude(group = "com.unity3d.coherence", module = "coherencelib")
    }
    implementation("com.unity3d.coherence:coherencelib:0.3.0")

    implementation("com.anythink.sdk:adapter-tpn-taurusx:1.21.1.1.0")
    implementation("com.taurusx.tax:ads:1.21.1")

    implementation("com.anythink.sdk:adapter-tpn-pangle:8.4.0.6.1.0")
    implementation("com.pangle.global:pag-sdk:8.4.0.6")

    implementation("com.anythink.sdk:adapter-tpn-kwai:1.2.26.1.1")
    implementation("io.github.kwainetwork:adApi:1.2.26")
    implementation("io.github.kwainetwork:adImpl:1.2.26")
    implementation("com.google.android.material:material:1.2.1")

    implementation("com.anythink.sdk:adapter-tpn-admob:25.5.0.1.3")
    implementation("com.google.android.gms:play-services-ads:25.5.0")
    // HsdpShimActivity crash fix, compatible with Wing's API 24 minimum.
    implementation("com.google.android.play:hsdp:2.2.0")

    // TopOn declares no transitive BIGO SDK. Pin the same SDK used by the MAX adapter.
    implementation("com.anythink.sdk:adapter-tpn-bigo:6.2.0.1.0")
    implementation("com.bigossp:bigo-ads:6.2.0")

    implementation("com.anythink.sdk:adapter-tpn-sdm:6.5.80.1.0")
    implementation("com.smartdigimkttech.sdk:smartdigimkttech-sdk:6.5.80")

    implementation("com.anythink.sdk:adapter-tpn-applovin:13.7.1.1.0")
    implementation("com.applovin:applovin-sdk:13.7.1")

    // Exposes AppLovin MAX as a TopOn custom network. MAX credentials and ad unit IDs
    // remain server-side in the TopOn dashboard; the app continues to use TopOn placements.
    implementation("io.github.alex-only:max_adapter_tpn:1.3.4")

    // MAX's downstream networks need their own MAX adapters. Keep each adapter certified
    // for the same network SDK version already used by the TopOn direct adapter above.
    // AppLovin demand is provided by com.applovin:applovin-sdk itself.
    implementation("com.applovin.mediation:google-adapter:25.5.0.0")          // AdMob
    implementation("com.applovin.mediation:bigoads-adapter:6.2.0.0")         // BIGO Ads
    implementation("com.applovin.mediation:mintegral-adapter:17.2.21.0")     // Mintegral
    implementation("com.applovin.mediation:bytedance-adapter:8.4.0.6.0")     // Pangle
    implementation("com.applovin.mediation:unityads-adapter:4.22.0.0") {
        // Use the shared Unity dependency above, including its Coherence exclusion.
        exclude(group = "com.unity3d.ads", module = "unity-ads")
    }
    implementation("com.applovin.mediation:vungle-adapter:7.8.1.0")         // Liftoff / Vungle

    implementation("com.anythink.sdk:adapter-tpn-mintegral:17.2.21.1.2")
    implementation("com.mbridge.msdk.oversea:mbridge_android_sdk:17.2.21")
    implementation("androidx.recyclerview:recyclerview:1.1.0")

    implementation("com.anythink.sdk:tramini-plugin-tpn:6.6.72.1")
}
tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
}
