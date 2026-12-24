plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android { namespace = "com.lumawing.sdk.adapter.appsflyer" }
kotlin { jvmToolchain(17) }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    implementation(project(":wing-core"))
    implementation("com.appsflyer:af-android-sdk:6.18.3")
    implementation("com.android.installreferrer:installreferrer:2.2")
}
tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
}
