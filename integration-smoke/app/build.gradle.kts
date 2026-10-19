plugins {
    id("com.android.application") version "8.10.1"
    id("com.lumawing.sdk") version "0.1.6-dev"
}
android {
    namespace = "com.lumawing.consumer"
    compileSdk = 36
    defaultConfig { applicationId = "com.xyzytest.testtesttest"; minSdk = 24; targetSdk = 36; versionCode = 1; versionName = "1" }
    buildTypes { release { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt")) } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
wingSdk {
    productCode.set("G1017")
    // Optional build-only fixture for CI; normal CP integration needs only productCode.
    providers.gradleProperty("wingSnapshot").orNull?.let { snapshotFile.set(file(it)) }
}
