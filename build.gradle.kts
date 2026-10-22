import java.util.Properties

plugins {
    id("com.android.library") version "8.10.1" apply false
    id("com.android.application") version "8.10.1" apply false
    id("org.jetbrains.kotlin.android") version "2.2.21" apply false
}
val wingReleaseVersion = Properties().apply {
    rootProject.file("wing-version.properties").inputStream().use { load(it) }
}.getProperty("sdkVersion")
subprojects {
    group = "com.lumawing"
    version = wingReleaseVersion
    plugins.withId("com.android.library") {
        apply(plugin = "maven-publish")
        apply(from = rootProject.file("gradle/wing-publish.gradle"))
        extensions.configure<com.android.build.gradle.LibraryExtension> {
            compileSdk = 36
            defaultConfig { minSdk = 24; consumerProguardFiles("consumer-rules.pro") }
            compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
            publishing { singleVariant("release") { withSourcesJar() } }
            testOptions.unitTests.isReturnDefaultValues = true
        }
        afterEvaluate {
            extensions.configure<PublishingExtension> {
                publications { create<MavenPublication>("release") { from(components["release"]) } }
                repositories { maven { name = "wingLocal"; url = uri(rootProject.layout.buildDirectory.dir("maven-repository")) } }
            }
        }
    }
}

tasks.register<Zip>("packageWingLocal") {
    group = "publishing"
    description = "Builds a versioned Maven distribution with Wing plugins, CP demo and integration documentation."
    val libraries = listOf("wing-api", "wing-core", "wing-adapter-firebase", "wing-adapter-appsflyer", "wing-adapter-topon", "wingsdk")
    dependsOn(libraries.map { ":$it:publishReleasePublicationToWingLocalRepository" })
    dependsOn(gradle.includedBuild("wing-gradle-plugin").task(":publishAllPublicationsToWingLocalRepository"))
    dependsOn(gradle.includedBuild("wing-gradle-plugin").task(":repositories:publishAllPublicationsToWingLocalRepository"))
    archiveBaseName.set("WingSDK")
    archiveVersion.set(wingReleaseVersion)
    archiveClassifier.set("local-maven")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    // Exact-version consumers do not need repository-level metadata listing older local builds.
    from(layout.buildDirectory.dir("maven-repository")) {
        include("**/$wingReleaseVersion/**")
        into("maven-repository")
    }
    from("README.md")
    from("docs") { into("docs") }
    from("cp-demo") {
        include("README.md", "*.gradle.kts", "gradle.properties", "gradlew", "gradlew.bat",
            "gradle/wrapper/*", "app/build.gradle.kts", "app/src/**")
        into("cp-demo")
    }
}

tasks.register("publishWingRemote") {
    group = "publishing"
    description = "Publishes all Wing libraries, plugins and marker artifacts to the configured Maven repository."
    val address = providers.gradleProperty("wingPublishUrl").orElse(providers.environmentVariable("WING_MAVEN_URL"))
    if (address.isPresent) {
        dependsOn(listOf("wing-api", "wing-core", "wing-adapter-firebase", "wing-adapter-appsflyer", "wing-adapter-topon", "wingsdk")
            .map { ":$it:publishReleasePublicationToWingRemoteRepository" })
        dependsOn(gradle.includedBuild("wing-gradle-plugin").task(":publishAllPublicationsToWingRemoteRepository"))
        dependsOn(gradle.includedBuild("wing-gradle-plugin").task(":repositories:publishAllPublicationsToWingRemoteRepository"))
    } else doLast { throw GradleException("Set WING_MAVEN_URL or wingPublishUrl before publishing.") }
}
