package com.lumawing.sdk.core

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ConfigRepositoryMessagingTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun repository(messaging: Boolean, internal: Boolean?): ConfigRepository {
        val config = TestFixtures.configJson(app.packageName)
        internal?.let { config.getAsJsonObject("firebase").addProperty("push_enabled", it) }
        val apk = File(app.cacheDir, "fixture.apk")
        ZipOutputStream(apk.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("assets/wing/config.json"))
            zip.write(Gson().toJson(mapOf("fetched_at" to System.currentTimeMillis(), "config" to config)).toByteArray())
            if (messaging) {
                zip.putNextEntry(ZipEntry("assets/wing/firebase-bootstrap.json"))
                zip.write("{}".toByteArray())
            }
        }
        // Exercise Android's actual asset lookup without shipping a fixture in the SDK.
        app.assets.javaClass.getMethod("addAssetPath", String::class.java).invoke(app.assets, apk.path)
        return ConfigRepository(app)
    }

    private fun cache(repo: ConfigRepository, sender: String, internal: Boolean) {
        val json = TestFixtures.configJson(app.packageName, sender)
        json.getAsJsonObject("firebase").addProperty("push_enabled", internal)
        repo.save(repo.packaged.copy(raw = json.toString(), fetchedAt = System.currentTimeMillis()))
    }

    @Test fun externalMessagingRejectsCachedSenderChangesEvenWithInternalPushOff() {
        val repo = repository(true, false)
        assertTrue(repo.packaged.config.firebase.pushEnabled)
        cache(repo, "456", false)
        assertEquals("packaged", repo.fallback()?.source)
        cache(repo, "123", false)
        assertTrue(repo.fallback()!!.config.firebase.pushEnabled)
        assertEquals("cache", repo.fallback()?.source)
    }

    @Test fun internalMessagingKeepsStrictIdentityWhenCacheSwitchIsOff() {
        val repo = repository(true, true)
        cache(repo, "123", false)
        val cached = repo.fallback()!!
        assertEquals("cache", cached.source)
        assertTrue(cached.config.firebase.pushEnabled)
        cache(repo, "456", true)
        assertEquals("packaged", repo.fallback()?.source)
    }

    @Test fun legacyPackageIgnoresCachedPushSwitchAndDoesNotRequireMatchingSender() {
        val repo = repository(false, null)
        cache(repo, "456", true)
        val cached = repo.fallback()!!
        assertEquals("cache", cached.source)
        assertFalse(cached.config.firebase.pushEnabled)
    }
}
