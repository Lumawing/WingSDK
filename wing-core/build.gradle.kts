plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.lumawing.sdk.core"
    testOptions.unitTests.isIncludeAndroidResources = true
}
kotlin { jvmToolchain(17) }
dependencies {
    api(project(":wing-api"))
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
}
tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", providers.gradleProperty("wingRobolectricRepository")
        .orElse("https://repo.maven.apache.org/maven2").get())
    maxHeapSize = "2g"
}
