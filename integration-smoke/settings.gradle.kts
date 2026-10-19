pluginManagement {
    resolutionStrategy { eachPlugin { if (requested.version != null && requested.id.id.startsWith("com.android.")) useModule("com.android.tools.build:gradle:${requested.version}") } }
    repositories {
        maven { url = uri(providers.gradleProperty("wingMavenRepository").orElse("../build/maven-repository").get()) }
        google(); mavenCentral(); gradlePluginPortal()
    }
}
plugins { id("com.lumawing.repositories") version "0.1.6-dev" }
dependencyResolutionManagement {
    repositories { maven { url = uri(providers.gradleProperty("wingMavenRepository").orElse("../build/maven-repository").get()) } }
}
rootProject.name = "WingMavenConsumer"
include(":app")
