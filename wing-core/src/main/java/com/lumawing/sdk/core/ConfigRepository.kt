package com.lumawing.sdk.core

import android.app.Application
import android.util.AtomicFile
import com.google.gson.*
import com.lumawing.sdk.api.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.io.ByteArrayOutputStream

interface ConfigSource {
    fun fetch(): ConfigSnapshot
    fun fallback(): ConfigSnapshot?
    fun save(snapshot: ConfigSnapshot)
}

class ConfigRepository(private val app: Application) : ConfigSource {
    private val gson = Gson()
    private val file = AtomicFile(File(app.noBackupFilesDir, "wing-config-v1.json"))
    // Only the variant with FCM has the bootstrap asset. Neither the internal push switch
    // nor an older cached response can change the installed app's Firebase identity checks.
    private val hasMessaging = app.assets.list("wing")?.contains("firebase-bootstrap.json") == true
    val packaged: ConfigSnapshot = envelope(app.assets.open("wing/config.json").bufferedReader().use { it.readText() }, "packaged")
    private fun envelope(text: String, source: String): ConfigSnapshot {
        val json = JsonParser.parseString(text).asJsonObject
        val raw = gson.toJson(json.getAsJsonObject("config"))
        val product = json.getAsJsonObject("config").get("product_id").asString
        return ConfigSnapshot(ConfigParser.parse(raw, product, app.packageName, hasMessaging), raw, json.get("fetched_at").asLong, source)
    }
    override fun fetch(): ConfigSnapshot {
        val connection = URI("https://wing.eventtrack.top/sdk/v1/api/products/${packaged.config.productCode}/config/").toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5_000; connection.readTimeout = 5_000
            connection.instanceFollowRedirects = false
            when (connection.responseCode) {
                200 -> Unit
                404 -> fail(WingErrorCode.CONFIG_NOT_FOUND)
                429 -> throw RetryAfterFailure(connection.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60)
                else -> fail(WingErrorCode.CONFIG_REQUEST_FAILED)
            }
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (output.size() <= 1_048_576) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            if (bytes.size > 1_048_576) fail(WingErrorCode.CONFIG_RESPONSE_INVALID)
            val raw = bytes.toString(Charsets.UTF_8)
            val config = ConfigParser.parse(raw, packaged.config.productCode, app.packageName, hasMessaging)
            if (!config.sameIdentity(packaged.config)) fail(WingErrorCode.CONFIG_IDENTITY_REBUILD_REQUIRED)
            return ConfigSnapshot(config, raw, System.currentTimeMillis(), "remote")
        } catch (e: WingFailure) { throw e }
        catch (e: RetryAfterFailure) { throw e }
        catch (_: Exception) { fail(WingErrorCode.CONFIG_REQUEST_FAILED) }
        finally { connection.disconnect() }
    }
    @Synchronized override fun fallback(): ConfigSnapshot? {
        val cached = runCatching { envelope(file.openRead().bufferedReader().use { it.readText() }, "cache") }.getOrNull()
        return listOfNotNull(cached, packaged).firstOrNull {
            val age = System.currentTimeMillis() - it.fetchedAt
            age in -60_000..(7L * 86_400_000) && it.config.sameIdentity(packaged.config)
        }
    }
    @Synchronized override fun save(snapshot: ConfigSnapshot) {
        val data = gson.toJson(mapOf("fetched_at" to snapshot.fetchedAt, "config" to JsonParser.parseString(snapshot.raw))).toByteArray()
        val stream = file.startWrite()
        try { stream.write(data); file.finishWrite(stream) }
        catch (error: Exception) { file.failWrite(stream); throw error }
    }
}
class RetryAfterFailure(val seconds: Long) : Exception("WING-1009")
