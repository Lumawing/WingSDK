plugins {
    id("com.android.application")
    id("com.lumawing.sdk")
}
android {
    namespace = "com.lumawing.cpdemo"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.xyzytest.testtesttest"
        minSdk = 24
        targetSdk = 36
        versionCode = 11
        versionName = "CP Demo (${providers.gradleProperty("wingSdkVersion").get()})"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
wingSdk {
    productCode.set("G1017")
}
