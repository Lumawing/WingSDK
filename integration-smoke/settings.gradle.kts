pluginManagement {
    plugins {
        id("com.lumawing.repositories") version providers.gradleProperty("wingSdkVersion").get()
    }
    repositories {
        maven {
            name = "wingDownloads"
            url = uri(providers.gradleProperty("wingMavenRepository")
                .orElse("https://wing-maven.cn-sh2.ufileos.com/").get())
        }
        google(); mavenCentral(); gradlePluginPortal()
    }
}
plugins { id("com.lumawing.repositories") }
rootProject.name = "WingMavenConsumer"
include(":app")
