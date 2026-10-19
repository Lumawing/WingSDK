plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android { namespace = "com.lumawing.sdk.adapter.appsflyer" }
kotlin { jvmToolchain(17) }
dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation(project(":wing-core"))
    implementation("com.appsflyer:af-android-sdk:6.17.5")
    implementation("com.android.installreferrer:installreferrer:2.2")
}
