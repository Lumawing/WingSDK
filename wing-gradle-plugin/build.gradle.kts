import java.util.Properties

plugins { `kotlin-dsl`; `java-gradle-plugin`; `maven-publish` }
group = "com.lumawing"
version = Properties().apply { rootDir.resolve("../wing-version.properties").inputStream().use { load(it) } }.getProperty("sdkVersion")
dependencies { compileOnly("com.android.tools.build:gradle-api:8.10.1"); testImplementation(gradleTestKit()); testImplementation("junit:junit:4.13.2") }
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
gradlePlugin {
    plugins {
        create("wing") { id = "com.lumawing.sdk"; implementationClass = "com.lumawing.gradle.WingPlugin" }
    }
}
publishing { repositories { maven { name = "wingLocal"; url = uri(rootDir.resolve("../build/maven-repository")) } } }
apply(from = rootDir.resolve("../gradle/wing-publish.gradle"))
tasks.processResources {
    inputs.property("sdkVersion", project.version.toString())
    filesMatching("wing-release.properties") { expand("sdkVersion" to project.version.toString()) }
}
allprojects {
    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }
}
