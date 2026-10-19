plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.lumawing.sdk.wingsdk"
    buildFeatures.buildConfig = true
    defaultConfig.buildConfigField("String", "WING_VERSION", "\"${project.version}\"")
}
kotlin { jvmToolchain(17) }
dependencies {
    api(project(":wing-api"))
    implementation(project(":wing-core"))
    implementation(project(":wing-adapter-firebase"))
    implementation(project(":wing-adapter-appsflyer"))
    implementation(project(":wing-adapter-topon"))
}
