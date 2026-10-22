plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("com.lumawing.sdk") }
android {
    namespace = "com.lumawing.demo"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.xyzytest.testtesttest"
        minSdk = 24; targetSdk = 36
        versionCode = 11; versionName = project.version.toString()
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildFeatures { buildConfig = true }
    buildTypes { release { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { jvmToolchain(17) }
wingSdk {
    productCode.set("G1017")
    // Optional build-only fixture for CI; normal CP integration needs only productCode.
    providers.gradleProperty("wingSnapshot").orNull?.let { snapshotFile.set(file(it)) }
}
dependencies { debugImplementation(project(":wing-core")) }
