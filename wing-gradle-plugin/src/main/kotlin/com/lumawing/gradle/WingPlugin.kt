package com.lumawing.gradle

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.gradle.AppExtension
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.*
import org.gradle.api.file.*
import org.gradle.api.provider.Property
import org.gradle.api.provider.ListProperty
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.tasks.*
import org.gradle.work.DisableCachingByDefault
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

private object WingRelease {
    val version: String = java.util.Properties().apply {
        WingPlugin::class.java.getResourceAsStream("/wing-release.properties")!!.use { load(it) }
    }.getProperty("sdkVersion")
}

abstract class WingExtension {
    abstract val productCode: Property<String>
    abstract val snapshotFile: RegularFileProperty
}

class WingPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("wingSdk", WingExtension::class.java)
        project.pluginManager.withPlugin("com.android.application") {
            val components = project.extensions.getByType(ApplicationAndroidComponentsExtension::class.java)
            val agp = components.pluginVersion
            if (agp.major != 8 || agp.minor != 10 || agp.micro != 1 || org.gradle.util.GradleVersion.current().version != "8.11.1") {
                throw GradleException("WING-8004")
            }
            project.dependencies.add("implementation", project.findProject(":wingsdk")
                ?: "com.lumawing:wingsdk:${WingRelease.version}")
            components.onVariants { variant ->
                val task = project.tasks.register("prepareWing${variant.name.replaceFirstChar(Char::uppercase)}", WingConfigTask::class.java) {
                    productCode.set(extension.productCode)
                    applicationId.set(variant.applicationId)
                    pinnedSnapshot.set(extension.snapshotFile)
                    offline.set(project.gradle.startParameter.isOffline)
                    snapshotCache.set(project.rootProject.layout.projectDirectory.file(".wing/config/${variant.name}.json"))
                    resDirectory.set(project.layout.buildDirectory.dir("generated/wing/${variant.name}/res"))
                    assetsDirectory.set(project.layout.buildDirectory.dir("generated/wing/${variant.name}/assets"))
                    manifestFile.set(project.layout.buildDirectory.file("generated/wing/${variant.name}/AndroidManifest.xml"))
                    val android = project.extensions.getByType(AppExtension::class.java)
                    val ordered = listOf("main") + variant.productFlavors.map { it.second }.reversed() + listOfNotNull(variant.buildType, variant.name)
                    hostManifests.from(ordered.distinct().mapNotNull { name -> android.sourceSets.findByName(name)?.manifest?.srcFile }.filter { file -> file.exists() })
                    outputs.upToDateWhen { extension.snapshotFile.isPresent }
                }
                variant.sources.res?.addGeneratedSourceDirectory(task, WingConfigTask::resDirectory)
                variant.sources.assets?.addGeneratedSourceDirectory(task, WingConfigTask::assetsDirectory)
                variant.sources.manifests.addGeneratedManifestFile(task, WingConfigTask::manifestFile)
                val configuration = project.configurations.named("${variant.name}RuntimeClasspath")
                val check = project.tasks.register("verifyWing${variant.name.replaceFirstChar(Char::uppercase)}Dependencies", WingDependenciesTask::class.java) {
                    coordinates.set(project.provider { configuration.get().incoming.resolutionResult.allComponents.mapNotNull { component ->
                        val id = component.id as? ModuleComponentIdentifier
                        id?.let { "${it.group}:${it.module}:${it.version}" }
                    }.sorted() })
                    reportFile.set(project.layout.buildDirectory.file("reports/wing/${variant.name}-dependencies.txt"))
                }
                task.configure { dependsOn(check) }
            }
        }
    }
}

abstract class WingDependenciesTask : DefaultTask() {
    @get:Input abstract val coordinates: ListProperty<String>
    @get:OutputFile abstract val reportFile: RegularFileProperty
    @TaskAction fun verify() {
        val expected = mapOf("com.anythink.sdk:core-tpn" to "6.6.22.3", "com.appsflyer:af-android-sdk" to "6.17.5",
            "com.applovin:applovin-sdk" to "13.6.3", "com.google.android.gms:play-services-ads" to "25.4.0",
            "com.unity3d.ads:unity-ads" to "4.18.0", "com.vungle:vungle-ads" to "7.7.7", "io.github.alex-only:max_adapter_tpn" to "1.3.0",
            "com.google.firebase:firebase-analytics" to "23.2.0",
            "com.android.installreferrer:installreferrer" to "2.2",
            "com.anythink.sdk:adapter-tpn-vungle" to "7.7.7.1.0",
            "com.vungle:vungle-ads" to "7.7.7",
            "com.anythink.sdk:adapter-tpn-unityads" to "4.18.0.1.0",
            "com.unity3d.ads:unity-ads" to "4.18.0",
            "com.anythink.sdk:adapter-tpn-taurusx" to "1.18.4.1.0",
            "com.taurusx.tax:ads" to "1.18.4",
            "com.anythink.sdk:adapter-tpn-pangle" to "8.1.0.3.1.0",
            "com.pangle.global:pag-sdk" to "8.1.0.3",
            "com.anythink.sdk:adapter-tpn-kwai" to "1.2.26.1.0",
            "io.github.kwainetwork:adApi" to "1.2.26",
            "io.github.kwainetwork:adImpl" to "1.2.26",
            "com.anythink.sdk:adapter-tpn-admob" to "25.4.0.1.1",
            "com.anythink.sdk:adapter-tpn-sdm" to "6.5.77.1.1",
            "com.smartdigimkttech.sdk:smartdigimkttech-sdk" to "6.5.77",
            "com.anythink.sdk:adapter-tpn-applovin" to "13.6.3.1.0",
            "com.applovin:applovin-sdk" to "13.6.3",
            "io.github.alex-only:max_adapter_tpn" to "1.3.0",
            "com.applovin.mediation:google-adapter" to "25.4.0.0",
            "com.applovin.mediation:mintegral-adapter" to "17.1.71.0",
            "com.applovin.mediation:bytedance-adapter" to "8.1.0.3.0",
            "com.applovin.mediation:unityads-adapter" to "4.18.0.0",
            "com.applovin.mediation:vungle-adapter" to "7.7.7.0",
            "com.anythink.sdk:adapter-tpn-mintegral" to "17.1.71.1.0",
            "com.mbridge.msdk.oversea:mbridge_android_sdk" to "17.1.71",
            "com.anythink.sdk:tramini-plugin-tpn" to "6.6.22.3")
        val values = coordinates.get()
        for ((module, version) in expected) {
            if (values.none { it == "$module:$version" }) throw GradleException("WING-8003")
        }
        // Wing owns default Firebase initialization. Existing host services need a coordinated integration.
        val hostServices = listOf("firebase-auth", "firebase-firestore", "firebase-database", "firebase-messaging", "firebase-crashlytics", "firebase-config", "firebase-perf")
        if (values.any { coordinate -> hostServices.any { coordinate.startsWith("com.google.firebase:$it:") } }) throw GradleException("WING-8003")
        reportFile.get().asFile.apply { parentFile.mkdirs(); writeText(values.joinToString("\n", postfix = "\n")) }
    }
}

@DisableCachingByDefault(because = "Fetches a product snapshot; CI can supply a pinned snapshot")
abstract class WingConfigTask : DefaultTask() {
    @get:Input abstract val productCode: Property<String>
    @get:Input abstract val applicationId: Property<String>
    @get:Input abstract val offline: Property<Boolean>
    @get:Input abstract val sdkVersion: Property<String>
    @get:Optional @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val pinnedSnapshot: RegularFileProperty
    @get:Internal abstract val snapshotCache: RegularFileProperty
    @get:OutputDirectory abstract val resDirectory: DirectoryProperty
    @get:OutputDirectory abstract val assetsDirectory: DirectoryProperty
    @get:OutputFile abstract val manifestFile: RegularFileProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val hostManifests: ConfigurableFileCollection
    init { sdkVersion.convention(WingRelease.version) }

    @TaskAction fun prepare() {
        if (!productCode.get().matches(Regex("G[0-9]{1,63}"))) fail("WING-8005")
        val cache = snapshotCache.get().asFile
        val body = if (pinnedSnapshot.isPresent) pinnedSnapshot.get().asFile.readText()
        else if (offline.get()) cache.takeIf { it.isFile }?.readText() ?: fail("WING-8001")
        else try {
            val connection = URI("https://wing.eventtrack.top/sdk/v1/api/products/${productCode.get()}/config/")
                .toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 5_000; connection.readTimeout = 5_000
                if (connection.responseCode != 200) fail("WING-8001")
                val raw = connection.inputStream.use { it.readNBytes(1_048_577) }
                if (raw.size > 1_048_576) fail("WING-8005")
                JsonOutput.toJson(mapOf("fetched_at" to System.currentTimeMillis(), "config" to JsonSlurper().parseText(raw.toString(Charsets.UTF_8))))
            } finally { connection.disconnect() }
        } catch (_: Exception) { cache.takeIf { it.isFile }?.readText() ?: fail("WING-8001") }
        try {
            val envelope = JsonSlurper().parseText(body) as Map<*, *>
            val fetched = (envelope["fetched_at"] as Number).toLong()
            if (fetched > System.currentTimeMillis() + 60_000 || System.currentTimeMillis() - fetched > 7L * 86_400_000) fail("WING-8001")
            val config = envelope["config"] as Map<*, *>
            if (config["product_id"] != productCode.get() || config["package"] != applicationId.get() || config["platform"] != "android") fail("WING-8002")
            val firebaseText = (config["firebase"] as Map<*, *>)["content"] as String
            if (firebaseText.toByteArray().size > 262_144) fail("WING-8005")
            val firebase = JsonSlurper().parseText(firebaseText) as Map<*, *>
            val client = (firebase["client"] as List<*>).map { it as Map<*, *> }.single {
                (((it["client_info"] as Map<*, *>)["android_client_info"] as Map<*, *>)["package_name"]) == applicationId.get()
            }
            val info = firebase["project_info"] as Map<*, *>
            val appId = (client["client_info"] as Map<*, *>)["mobilesdk_app_id"] as String
            val key = ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"] as String
            val topon = config["topon"] as Map<*, *>
            listOf(config["appsflyer_dev_key"], config["admob_app_id"], topon["app_id"], topon["app_key"], appId, key, info["project_id"]).forEach {
                if (it !is String || it.isBlank()) fail("WING-8005")
            }
            val placements = topon["placements"] as List<*>
            val ids = mutableSetOf<String>()
            placements.forEach { value ->
                val p = value as Map<*, *>; val id = p["placement_id"] as String
                if (id.isBlank() || !ids.add(id) || p["ad_type"] !in listOf("rewarded", "interstitial", "app_open", "banner", "native")) fail("WING-8005")
            }
            val deduction = config["af_revenue_deduction_percent"].toString().toBigDecimal()
            val threshold = config["af_ecpm_threshold"].toString().toBigDecimal()
            if (deduction < java.math.BigDecimal.ZERO || deduction > java.math.BigDecimal(100) || threshold.signum() < 0 || threshold.stripTrailingZeros().scale() > 1) fail("WING-8005")
            if (!(config["required_events"] as List<*>).containsAll(listOf("ad_impression", "ad_impression_001"))) fail("WING-8005")
            if ((config["required_events"] as List<*>).any { it !in setOf("ad_impression", "ad_impression_001") }) fail("WING-8005")
            val values = linkedMapOf("wing_product_code" to productCode.get(), "wing_admob_app_id" to config["admob_app_id"].toString(),
                "google_app_id" to appId, "google_api_key" to key, "project_id" to info["project_id"].toString())
            info["project_number"]?.let { values["gcm_defaultSenderId"] = it.toString() }
            info["storage_bucket"]?.let { values["google_storage_bucket"] = it.toString() }
            val res = resDirectory.file("values/wing.xml").get().asFile
            res.parentFile.mkdirs()
            res.writeText("<resources>\n" + values.entries.joinToString("\n") { (k, v) -> "<string name=\"$k\" translatable=\"false\">${xml(v)}</string>" } + "\n</resources>")
            val asset = assetsDirectory.file("wing/config.json").get().asFile
            asset.parentFile.mkdirs(); asset.writeText(body)
            cache.parentFile.mkdirs(); cache.writeText(body)
            val digest = MessageDigest.getInstance("SHA-256").digest(body.toByteArray()).joinToString("") { "%02x".format(it) }
            assetsDirectory.file("wing/build-info.txt").get().asFile.writeText("WingSDK=${sdkVersion.get()}\nconfig_sha256=$digest\n")
            // Vendor allowBackup declarations must not force CP to repair Manifest merging.
            var backup = "true" // Android's default when the host declares no preference.
            val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            }
            hostManifests.files.forEach { host ->
                val node = factory.newDocumentBuilder().parse(host).getElementsByTagName("application").item(0) as? org.w3c.dom.Element
                node?.getAttributeNS("http://schemas.android.com/apk/res/android", "allowBackup")?.takeIf { it.isNotBlank() }?.let { backup = it }
            }
            manifestFile.get().asFile.apply {
                parentFile.mkdirs()
                writeText("<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" xmlns:tools=\"http://schemas.android.com/tools\"><application android:allowBackup=\"${xml(backup)}\" tools:replace=\"android:allowBackup\" /></manifest>")
            }
        } catch (e: GradleException) { throw e }
        catch (_: Exception) { fail("WING-8005") }
    }
    private fun xml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;").replace("'", "\\'")
    private fun fail(code: String): Nothing = throw GradleException(code)
}
