plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android { namespace = "com.lumawing.sdk.adapter.firebase" }
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":wing-core"))
    implementation(platform("com.google.firebase:firebase-bom:34.17.0"))
    implementation("com.google.firebase:firebase-analytics")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
}
tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
}
