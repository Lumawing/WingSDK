pluginManagement {
    includeBuild("wing-gradle-plugin")
    repositories { google(); mavenCentral(); gradlePluginPortal() }
    resolutionStrategy { eachPlugin { if (requested.version != null && requested.id.id.startsWith("com.android.")) useModule("com.android.tools.build:gradle:${requested.version}") } }
}
plugins { id("com.lumawing.repositories") }
rootProject.name = "WingSDK"
include(":wing-api", ":wing-core", ":wing-adapter-firebase", ":wing-adapter-appsflyer", ":wing-adapter-topon", ":wingsdk", ":sample-app")
