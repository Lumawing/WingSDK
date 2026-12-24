package com.lumawing.gradle

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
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

internal object WingRelease {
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
        val root = project.rootProject
        val settingsVersion = root.extensions.extraProperties.let { if (it.has("wingRepositoriesVersion")) it.get("wingRepositoriesVersion").toString() else null }
        val pin = project.providers.gradleProperty("wingSdkVersion").orNull
        if ((settingsVersion != null && settingsVersion != WingRelease.version) || (pin != null && pin != WingRelease.version)) {
            throw GradleException("WING-8006: Wing version mismatch: settings=$settingsVersion, app plugin=${WingRelease.version}, wingSdkVersion=$pin. Keep a single Wing version in root gradle.properties.")
        }
        if ("wingCheckUpdates" !in root.tasks.names) {
            val repo = root.extensions.extraProperties.let { if (it.has("wingResolvedRepository")) it.get("wingResolvedRepository").toString() else "https://wing-maven.cn-sh2.ufileos.com/" }
            val userProperties = java.util.Properties().apply {
                root.gradle.gradleUserHomeDir.resolve("gradle.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
            }
            val overridden = root.gradle.startParameter.projectProperties.containsKey("wingSdkVersion") ||
                root.providers.systemProperty("org.gradle.project.wingSdkVersion").isPresent ||
                root.providers.environmentVariable("ORG_GRADLE_PROJECT_wingSdkVersion").isPresent || userProperties.containsKey("wingSdkVersion")
            mapOf("wingCheckUpdates" to "check", "wingUpdate" to "update", "wingRollback" to "rollback", "wingAutoCheckUpdates" to "auto").forEach { (name, action) ->
                root.tasks.register(name, WingMaintenanceTask::class.java) {
                    group = "wing"
                    description = "Wing release maintenance: $action"
                    operation.set(action); repository.set(repo); currentVersion.set(WingRelease.version)
                    gradleVersion.set(org.gradle.util.GradleVersion.current().version); javaVersion.set(Runtime.version().feature())
                    projectDirectory.set(root.layout.projectDirectory); toolchains.convention(emptyList())
                    offline.set(root.gradle.startParameter.isOffline)
                    autoEnabled.set(root.providers.gradleProperty("wingAutoCheckUpdates").map { it.toBoolean() }.orElse(true))
                    externalOverride.set(overridden); requestedTasks.set(root.gradle.startParameter.taskNames)
                }
            }
        }
        project.pluginManager.withPlugin("com.android.application") {
            // Constraints supply versions only when a host opts into these APIs; they add no FCM dependency.
            project.dependencies.constraints.add("implementation", "com.google.firebase:firebase-messaging:25.1.3") {
                because("Wing verified Firebase BoM 34.19.0 compatibility")
            }
            project.dependencies.constraints.add("implementation", "com.appsflyer:af-android-sdk:6.18.3") {
                because("Wing remains the sole AppsFlyer initialization owner")
            }
            val components = project.extensions.getByType(ApplicationAndroidComponentsExtension::class.java)
            val agp = components.pluginVersion.version
            val gradle = org.gradle.util.GradleVersion.current().version
            val java = Runtime.version().feature()
            WingToolchain.incompatibility(agp.toString(), gradle, java)?.let {
                throw GradleException("WING-8004: $it Current AGP=$agp, Gradle=$gradle, JDK=$java. Wing does not change the host toolchain.")
            }
            val compatibility = WingToolchain.metadata()
            if (!WingToolchain.verified(compatibility, agp.toString(), gradle, java)) {
                project.logger.warn("Wing: AGP=$agp, Gradle=$gradle, JDK=$java meets the minimum requirements but this combination has not been verified. Build and test your app before release; Wing will not offer automatic upgrades for unverified combinations.")
            }
            components.finalizeDsl { android ->
                val compileMin = (compatibility["compileSdkMin"] as Number).toInt()
                val minSdkMin = (compatibility["minSdkMin"] as Number).toInt()
                if ((android.compileSdk ?: 0) < compileMin || (android.defaultConfig.minSdk ?: 1) < minSdkMin) {
                    throw GradleException("WING-8004: Wing requires compileSdk >= $compileMin and minSdk >= $minSdkMin. Current compileSdk=${android.compileSdk}, minSdk=${android.defaultConfig.minSdk}. Keep higher host values; targetSdk, signing and channels are not changed.")
                }
                root.tasks.withType(WingMaintenanceTask::class.java).configureEach {
                    toolchains.add("$agp:${android.compileSdk ?: 0}:${android.defaultConfig.minSdk ?: 1}")
                }
            }
            project.dependencies.add("implementation", project.findProject(":wingsdk")
                ?: "com.lumawing:wingsdk:${WingRelease.version}")
            components.onVariants { variant ->
                // Snapshot host manifests before registering our own output, avoiding a task cycle.
                // The public API orders overlays first; prepare() reads from lowest to highest priority.
                val hostManifestsForVariant = variant.sources.manifests.all.get().reversed()
                val task = project.tasks.register("prepareWing${variant.name.replaceFirstChar(Char::uppercase)}", WingConfigTask::class.java) {
                    dependsOn(root.tasks.named("wingAutoCheckUpdates"))
                    productCode.set(extension.productCode)
                    applicationId.set(variant.applicationId)
                    pinnedSnapshot.set(extension.snapshotFile)
                    offline.set(project.gradle.startParameter.isOffline)
                    snapshotCache.set(project.rootProject.layout.projectDirectory.file(".wing/config/${variant.name}.json"))
                    resDirectory.set(project.layout.buildDirectory.dir("generated/wing/${variant.name}/res"))
                    assetsDirectory.set(project.layout.buildDirectory.dir("generated/wing/${variant.name}/assets"))
                    manifestFile.set(project.layout.buildDirectory.file("generated/wing/${variant.name}/AndroidManifest.xml"))
                    hostManifests.from(hostManifestsForVariant)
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
                task.configure {
                    dependsOn(check)
                    messagingCoordinates.set(check.flatMap { it.coordinates }.map { values ->
                        values.filter { it.startsWith("com.google.firebase:firebase-messaging:") }
                    })
                }
            }
        }
    }
}

abstract class WingDependenciesTask : DefaultTask() {
    @get:Input abstract val coordinates: ListProperty<String>
    @get:OutputFile abstract val reportFile: RegularFileProperty
    @TaskAction fun verify() {
        val expected = mapOf(
            "com.anythink.sdk:core-tpn" to "6.6.72.1",
            "com.verbto.tools:util" to "1.1.7",
            "com.appsflyer:af-android-sdk" to "6.18.3",
            "com.google.android.gms:play-services-ads" to "25.5.0",
            "com.google.android.gms:play-services-ads-api" to "25.5.0",
            "com.google.android.play:hsdp" to "2.2.0",
            "com.unity3d.coherence:coherencelib" to "0.3.0",
            "com.google.firebase:firebase-analytics" to "23.2.0",
            "com.android.installreferrer:installreferrer" to "2.2",
            "com.anythink.sdk:adapter-tpn-vungle" to "7.8.1.1.0",
            "com.vungle:vungle-ads" to "7.8.1",
            "com.anythink.sdk:adapter-tpn-unityads" to "4.22.0.1.0",
            "com.unity3d.ads:unity-ads" to "4.22.0",
            "com.anythink.sdk:adapter-tpn-taurusx" to "1.21.1.1.0",
            "com.taurusx.tax:ads" to "1.21.1",
            "com.anythink.sdk:adapter-tpn-pangle" to "8.4.0.6.1.0",
            "com.pangle.global:pag-sdk" to "8.4.0.6",
            "com.anythink.sdk:adapter-tpn-kwai" to "1.2.26.1.1",
            "io.github.kwainetwork:adApi" to "1.2.26",
            "io.github.kwainetwork:adImpl" to "1.2.26",
            "com.anythink.sdk:adapter-tpn-admob" to "25.5.0.1.3",
            "com.anythink.sdk:adapter-tpn-bigo" to "6.2.0.1.0",
            "com.bigossp:bigo-ads" to "6.2.0",
            "com.anythink.sdk:adapter-tpn-sdm" to "6.5.80.1.0",
            "com.smartdigimkttech.sdk:smartdigimkttech-sdk" to "6.5.80",
            "com.anythink.sdk:adapter-tpn-applovin" to "13.7.1.1.0",
            "com.applovin:applovin-sdk" to "13.7.1",
            "io.github.alex-only:max_adapter_tpn" to "1.3.4",
            "com.applovin.mediation:google-adapter" to "25.5.0.0",
            "com.applovin.mediation:bigoads-adapter" to "6.2.0.0",
            "com.applovin.mediation:mintegral-adapter" to "17.2.21.0",
            "com.applovin.mediation:bytedance-adapter" to "8.4.0.6.0",
            "com.applovin.mediation:unityads-adapter" to "4.22.0.0",
            "com.applovin.mediation:vungle-adapter" to "7.8.1.0",
            "com.anythink.sdk:adapter-tpn-mintegral" to "17.2.21.1.2",
            "com.mbridge.msdk.oversea:mbridge_android_sdk" to "17.2.21",
            "com.anythink.sdk:tramini-plugin-tpn" to "6.6.72.1")
        val values = coordinates.get()
        val mixed = values.filter { it.startsWith("com.lumawing:") && it.substringAfterLast(':') != WingRelease.version }
        if (mixed.isNotEmpty()) throw GradleException("WING-8006: Wing ${WingRelease.version} resolved incompatible modules: ${mixed.joinToString()}. Remove manually pinned Wing dependencies.")
        for ((module, version) in expected) {
            if (values.none { it == "$module:$version" }) throw GradleException("WING-8003: Expected $module:$version; resolved ${values.filter { it.startsWith("$module:") }.ifEmpty { listOf("missing") }.joinToString()}. Remove conflicting overrides or contact Wing maintenance.")
        }
        if (values.any { it.startsWith("com.google.firebase:firebase-messaging:") }) {
            val messaging = mapOf("firebase-messaging" to "25.1.3", "firebase-common" to "22.2.1", "firebase-installations" to "19.1.2")
            for ((module, version) in messaging) {
                if ("com.google.firebase:$module:$version" !in values)
                    throw GradleException("WING-8003: Push requires com.google.firebase:$module:$version from the Wing Firebase baseline. Remove conflicting overrides.")
            }
        }
        // Messaging has an opt-in bootstrap path; other host services still need coordinated integration.
        val conflicts = FirebaseModulePolicy.unsupported(values)
        if (conflicts.isNotEmpty()) throw GradleException("WING-8003: Host Firebase services require coordinated integration: ${conflicts.joinToString()}. Contact Wing maintenance before enabling them.")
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
    @get:Input abstract val messagingCoordinates: ListProperty<String>
    init { sdkVersion.convention(WingRelease.version); messagingCoordinates.convention(emptyList()) }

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
            val firebaseSection = config["firebase"] as Map<*, *>
            // Internal delivery requires FCM. A host can also use FCM independently of that business flag.
            val internalPush = if (firebaseSection.containsKey("push_enabled")) firebaseSection["push_enabled"] as? Boolean
                ?: throw GradleException("WING-8005: firebase.push_enabled must be a boolean.") else false
            val hasMessaging = messagingCoordinates.get().isNotEmpty()
            if (internalPush && !hasMessaging) throw GradleException("WING-8003: Push is enabled for this product. Add implementation 'com.google.firebase:firebase-messaging' without a version to the application module.")
            if (hasMessaging && messagingCoordinates.get() != listOf("com.google.firebase:firebase-messaging:25.1.3"))
                throw GradleException("WING-8003: Wing requires firebase-messaging:25.1.3; remove conflicting overrides.")
            val firebaseText = firebaseSection["content"] as String
            if (firebaseText.toByteArray().size > 262_144) fail("WING-8005")
            val firebase = JsonSlurper().parseText(firebaseText) as Map<*, *>
            val client = (firebase["client"] as List<*>).map { it as Map<*, *> }.single {
                (((it["client_info"] as Map<*, *>)["android_client_info"] as Map<*, *>)["package_name"]) == applicationId.get()
            }
            val info = firebase["project_info"] as Map<*, *>
            val appId = (client["client_info"] as Map<*, *>)["mobilesdk_app_id"] as String
            val key = ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"] as String
            val topon = config["topon"] as Map<*, *>
            if (!(config["admob_app_id"] as? String).orEmpty().matches(Regex("ca-app-pub-[0-9]{16}~[0-9]{10}"))) {
                throw GradleException("WING-8005: Invalid admob_app_id. Use the Android AdMob App ID (ca-app-pub-…~…) in Wing.")
            }
            listOf(config["appsflyer_dev_key"], config["admob_app_id"], topon["app_id"], topon["app_key"], appId, key, info["project_id"]).forEach {
                if (it !is String || it.isBlank()) fail("WING-8005")
            }
            val senderId = info["project_number"]?.toString()
            if (hasMessaging && senderId.isNullOrBlank()) throw GradleException("WING-8005: FCM requires project_number (Sender ID) in the Firebase configuration.")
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
            // These names are read before Application.onCreate through getIdentifier.
            val keep = resDirectory.file("raw/wing_firebase_keep.xml").get().asFile
            if (hasMessaging) {
                keep.parentFile.mkdirs()
                keep.writeText("<resources xmlns:tools=\"http://schemas.android.com/tools\" tools:keep=\"" +
                    listOf("wing_product_code", "google_app_id", "google_api_key", "project_id", "gcm_defaultSenderId")
                        .joinToString(",") { "@string/$it" } + "\" />")
            } else if (keep.exists() && !keep.delete()) throw GradleException("WING-8005: Cannot remove stale push resources; clean and rebuild.")
            val asset = assetsDirectory.file("wing/config.json").get().asFile
            asset.parentFile.mkdirs(); asset.writeText(body)
            val bootstrap = assetsDirectory.file("wing/firebase-bootstrap.json").get().asFile
            if (hasMessaging) bootstrap.writeText(JsonOutput.toJson(linkedMapOf(
                "schema" to 1, "product_code" to productCode.get(), "package" to applicationId.get(),
                "app_id" to appId, "api_key" to key, "project_id" to info["project_id"],
                "sender_id" to senderId, "storage_bucket" to info["storage_bucket"])))
            else if (bootstrap.exists() && !bootstrap.delete()) throw GradleException("WING-8005: Cannot remove stale push bootstrap; clean and rebuild.")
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
            hostManifests.files.filter { it.isFile }.forEach { host ->
                val document = factory.newDocumentBuilder().parse(host)
                val node = document.getElementsByTagName("application").item(0) as? org.w3c.dom.Element
                node?.getAttributeNS("http://schemas.android.com/apk/res/android", "allowBackup")?.takeIf { it.isNotBlank() }?.let { backup = it }
                if (hasMessaging) {
                    val services = document.getElementsByTagName("service")
                    for (i in 0 until services.length) {
                        val service = services.item(i) as org.w3c.dom.Element
                        val actions = service.getElementsByTagName("action")
                        val messaging = (0 until actions.length).any {
                            (actions.item(it) as org.w3c.dom.Element).getAttributeNS("http://schemas.android.com/apk/res/android", "name") == "com.google.firebase.MESSAGING_EVENT"
                        }
                        val process = service.getAttributeNS("http://schemas.android.com/apk/res/android", "process")
                        val mainProcess = node?.getAttributeNS("http://schemas.android.com/apk/res/android", "process").orEmpty().ifBlank { applicationId.get() }
                        if (messaging && process.isNotBlank() && process != mainProcess)
                            throw GradleException("WING-8005: Firebase messaging must run in the application's default process. Remove android:process from the messaging Service.")
                    }
                }
            }
            manifestFile.get().asFile.apply {
                parentFile.mkdirs()
                val provider = if (hasMessaging) "<provider android:name=\"com.lumawing.sdk.firebase.WingFirebaseBootstrapProvider\" android:authorities=\"${xml(applicationId.get())}.wing.firebase.bootstrap\" android:exported=\"false\" android:initOrder=\"100\" />" else ""
                writeText("<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" xmlns:tools=\"http://schemas.android.com/tools\"><application android:allowBackup=\"${xml(backup)}\" tools:replace=\"android:allowBackup\">$provider</application></manifest>")
            }
        } catch (e: GradleException) { throw e }
        catch (e: Exception) { throw GradleException("WING-8005: Configuration or host manifest validation failed (${e.javaClass.simpleName}). Check product settings and manifest paths.") }
    }
    private fun xml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;").replace("'", "\\'")
    private fun fail(code: String): Nothing = throw GradleException(code)
}
