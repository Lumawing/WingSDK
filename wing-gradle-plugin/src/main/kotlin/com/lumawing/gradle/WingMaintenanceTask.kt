package com.lumawing.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.work.DisableCachingByDefault
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption

@DisableCachingByDefault(because = "Checks releases or explicitly changes the project's fixed Wing version")
abstract class WingMaintenanceTask : DefaultTask() {
    @get:Input abstract val operation: Property<String>
    @get:Input abstract val repository: Property<String>
    @get:Input abstract val currentVersion: Property<String>
    @get:Input abstract val gradleVersion: Property<String>
    @get:Input abstract val javaVersion: Property<Int>
    @get:Input abstract val toolchains: ListProperty<String>
    @get:Input abstract val offline: Property<Boolean>
    @get:Input abstract val autoEnabled: Property<Boolean>
    @get:Input abstract val externalOverride: Property<Boolean>
    @get:Input abstract val requestedTasks: ListProperty<String>
    @get:Internal abstract val projectDirectory: DirectoryProperty

    @TaskAction fun runMaintenance() {
        val auto = operation.get() == "auto"
        if (auto && (!autoEnabled.get() || offline.get())) return
        val root = projectDirectory.get().asFile.toPath()
        val state = root.resolve(".wing")
        val pinFile = root.resolve("gradle.properties")
        if (auto && (!Files.isRegularFile(pinFile) || runCatching { WingReleaseClient.pin(pinFile) }.isFailure)) return
        try {
            Files.createDirectories(state)
            FileChannel.open(state.resolve("update.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
                val lock = channel.tryLock() ?: if (auto) return else throw GradleException("Another Wing maintenance task is running.")
                lock.use {
                    val checked = state.resolve("updates/last-attempt.txt")
                    val now = System.currentTimeMillis()
                    if (auto) {
                        val previous = runCatching { Files.readString(checked).trim().toLong() }.getOrDefault(0)
                        if (previous <= now && now - previous < 86_400_000) return
                        WingReleaseClient.atomic(checked, now.toString().toByteArray())
                    }
                    val client = WingReleaseClient(repository.get(), state, offline.get())
                    val action = operation.get()
                    if (action == "auto" || action == "check") {
                        if (offline.get()) { logger.lifecycle("Wing: offline; update check skipped. Fixed version: ${currentVersion.get()}"); return }
                        val release = client.recommended(currentVersion.get(), gradleVersion.get(), javaVersion.get(), toolchains.get(), if (auto) 2000 else 15000)
                        if (release != null) logger.lifecycle("Wing ${release["version"]} is available (current ${currentVersion.get()}). Run ./gradlew wingUpdate separately, then rebuild and test.")
                        else if (!auto) logger.lifecycle("Wing ${currentVersion.get()}: no newer recommended release compatible with this toolchain.")
                        return
                    }
                    val expectedTask = if (action == "update") "wingUpdate" else "wingRollback"
                    if (requestedTasks.get().size != 1 || requestedTasks.get().single().removePrefix(":") != expectedTask)
                        throw GradleException("Run ./gradlew $expectedTask alone. Build in a separate Gradle invocation afterwards.")
                    if (externalOverride.get()) throw GradleException("Remove wingSdkVersion overrides from -P, environment, system properties or user Gradle properties before updating.")
                    val current = WingReleaseClient.pin(pinFile)
                    if (current != currentVersion.get()) throw GradleException("The loaded Wing plugin and root wingSdkVersion differ. Align them before updating.")
                    val original = Files.readAllBytes(pinFile)
                    val history = state.resolve("updates/previous.json")
                    val target: String
                    val checksum: String?
                    if (action == "rollback") {
                        val record = WingReleaseClient.parseObject(Files.readAllBytes(history))
                        if (record["to"] != current) throw GradleException("The project version changed after the last Wing update; rollback was not applied.")
                        target = record["from"] as String
                        checksum = null
                    } else {
                        val release = client.recommended(current, gradleVersion.get(), javaVersion.get(), toolchains.get(), 15000)
                        if (release == null) { logger.lifecycle("Wing $current: no compatible update."); return }
                        target = release["version"] as String
                        checksum = release["manifestSha256"] as? String ?: throw GradleException("Missing release manifest checksum.")
                        // Keep a verified copy of the current release for offline rollback.
                        client.verifyRelease(current, null, gradleVersion.get(), javaVersion.get(), toolchains.get())
                    }
                    client.verifyRelease(target, checksum, gradleVersion.get(), javaVersion.get(), toolchains.get())
                    WingReleaseClient.switchPin(pinFile, original, current, target, history)
                    logger.lifecycle("Wing $current -> $target. Only wingSdkVersion was changed. Run a NEW build, test, and release your application.")
                }
            }
        } catch (e: Exception) {
            if (auto) logger.info("Wing update check unavailable; fixed version retained (${e.javaClass.simpleName}).")
            else throw GradleException("WING-8007: ${e.message ?: "Wing release check failed"}. No build toolchain was changed.", e)
        }
    }
}
