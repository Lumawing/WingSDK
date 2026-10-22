pluginManagement {
    val wingVersion = providers.gradleProperty("wingSdkVersion").get()
    plugins {
        id("com.lumawing.repositories") version wingVersion
        id("com.lumawing.sdk") version wingVersion
    }
    repositories {
        maven {
            name = "wingDownloads"
            url = uri(providers.gradleProperty("wingMavenRepository").get())
            if (providers.gradleProperty("wingMavenAuthenticated").orNull == "true")
                credentials(PasswordCredentials::class)
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("com.lumawing.repositories")
}
dependencyResolutionManagement {
    repositories {
        maven {
            name = "wingDownloads"
            url = uri(providers.gradleProperty("wingMavenRepository").get())
            if (providers.gradleProperty("wingMavenAuthenticated").orNull == "true")
                credentials(PasswordCredentials::class)
        }
    }
}
include(":app")
rootProject.name = "WingCPDemo"
