pluginManagement {
    val wingVersion = providers.gradleProperty("wingSdkVersion").get()
    plugins {
        id("com.lumawing.repositories") version wingVersion
        id("com.lumawing.sdk") version wingVersion
    }
    resolutionStrategy { eachPlugin { if (requested.version != null && requested.id.id.startsWith("com.android.")) useModule("com.android.tools.build:gradle:${requested.version}") } }
    repositories {
        maven {
            name = "wingDownloads"
            url = uri(providers.gradleProperty("wingMavenRepository").orElse("../build/maven-repository").get())
            if (providers.gradleProperty("wingMavenAuthenticated").orNull == "true") credentials(PasswordCredentials::class)
        }
        google(); mavenCentral(); gradlePluginPortal()
    }
}
plugins { id("com.lumawing.repositories") }
dependencyResolutionManagement {
    repositories { maven {
        name = "wingDownloads"
        url = uri(providers.gradleProperty("wingMavenRepository").orElse("../build/maven-repository").get())
        if (providers.gradleProperty("wingMavenAuthenticated").orNull == "true") credentials(PasswordCredentials::class)
    } }
}
rootProject.name = "WingMavenConsumer"
include(":app")
