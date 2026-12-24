package com.lumawing.sdk.core

import com.google.gson.*
import com.lumawing.sdk.api.*
import java.math.BigDecimal
import java.security.MessageDigest

class WingFailure(val wingError: WingError) : Exception(wingError.code)
fun fail(code: WingErrorCode, module: String = "config", stage: String = "validate"): Nothing =
    throw WingFailure(WingError(code, module, stage))

/** pushEnabled denotes installed FCM capability for identity checks, never permission to send internal pushes. */
data class FirebaseConfig(val appId: String, val apiKey: String, val projectId: String, val senderId: String?, val storageBucket: String?,
    val pushEnabled: Boolean = false)
data class WingConfig(
    val productCode: String, val packageName: String, val firebase: FirebaseConfig,
    val afKey: String, val topOnId: String, val topOnKey: String, val adMobId: String,
    val placements: List<WingAdPlacement>, val policy: RevenuePolicy, val digest: String,
    val revenueRules: RevenueRules = RevenueRules.EMPTY,
) {
    val identityDigest: String get() = MessageDigest.getInstance("SHA-256").digest(
        listOf(productCode, packageName, firebase.appId, firebase.projectId, firebase.apiKey, afKey, topOnId, topOnKey, adMobId)
            .joinToString("") { "${it.length}:$it" }.toByteArray()).joinToString("") { "%02x".format(it) }
    fun sameIdentity(other: WingConfig): Boolean = productCode == other.productCode && packageName == other.packageName &&
        firebase.appId == other.firebase.appId && firebase.projectId == other.firebase.projectId && firebase.apiKey == other.firebase.apiKey &&
        (!(firebase.pushEnabled || other.firebase.pushEnabled) || firebase.senderId == other.firebase.senderId) &&
        adMobId == other.adMobId && afKey == other.afKey && topOnId == other.topOnId && topOnKey == other.topOnKey
}
data class ConfigSnapshot(val config: WingConfig, val raw: String, val fetchedAt: Long, val source: String)

object ConfigParser {
    @JvmOverloads fun parse(raw: String, productCode: String, packageName: String, packagedPushEnabled: Boolean? = null): WingConfig {
        if (!productCode.matches(Regex("G[0-9]{1,63}"))) fail(WingErrorCode.INVALID_PRODUCT_CODE)
        try {
            val json = JsonParser.parseString(raw).asJsonObject
            fun required(obj: JsonObject, name: String): String = obj.get(name)?.takeUnless { it.isJsonNull }?.asString
                ?.takeIf { it.isNotBlank() } ?: fail(WingErrorCode.CONFIG_REQUIRED_FIELD_MISSING)
            if (required(json, "product_id") != productCode) fail(WingErrorCode.PRODUCT_ID_MISMATCH)
            if (required(json, "package") != packageName) fail(WingErrorCode.PACKAGE_MISMATCH)
            if (required(json, "platform") != "android") fail(WingErrorCode.PLATFORM_MISMATCH)
            val firebaseSection = json.getAsJsonObject("firebase")
            // A remote response cannot add/remove an installed package's push capability.
            val pushEnabled = packagedPushEnabled ?: firebaseSection.get("push_enabled")?.let {
                if (!it.isJsonPrimitive || !it.asJsonPrimitive.isBoolean) fail(WingErrorCode.CONFIG_RESPONSE_INVALID)
                it.asBoolean
            } ?: false
            val firebaseText = required(firebaseSection, "content")
            if (firebaseText.toByteArray().size > 262_144) fail(WingErrorCode.CONFIG_RESPONSE_INVALID)
            val firebase = JsonParser.parseString(firebaseText).asJsonObject
            val client = firebase.getAsJsonArray("client").map { it.asJsonObject }.singleOrNull {
                it.getAsJsonObject("client_info").getAsJsonObject("android_client_info").get("package_name").asString == packageName
            } ?: fail(WingErrorCode.PACKAGE_MISMATCH)
            val info = firebase.getAsJsonObject("project_info")
            val fb = FirebaseConfig(required(client.getAsJsonObject("client_info"), "mobilesdk_app_id"),
                required(client.getAsJsonArray("api_key").first().asJsonObject, "current_key"), required(info, "project_id"),
                info.get("project_number")?.asString, info.get("storage_bucket")?.asString, pushEnabled)
            if (pushEnabled && fb.senderId.isNullOrBlank()) fail(WingErrorCode.CONFIG_REQUIRED_FIELD_MISSING)
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
            val topon = json.getAsJsonObject("topon")
            val placements = topon.getAsJsonArray("placements").map {
                val p = it.asJsonObject
                val type = WingAdType.entries.firstOrNull { type -> type.wireName == required(p, "ad_type") }
                    ?: fail(WingErrorCode.CONFIG_RESPONSE_INVALID)
                WingAdPlacement(required(p, "placement_id"), type, digest)
            }
            if (placements.map { it.id }.toSet().size != placements.size) fail(WingErrorCode.CONFIG_RESPONSE_INVALID)
            val adMobId = required(json, "admob_app_id")
            if (!adMobId.matches(Regex("ca-app-pub-[0-9]{16}~[0-9]{10}"))) fail(WingErrorCode.CONFIG_RESPONSE_INVALID)
            val deduction = required(json, "af_revenue_deduction_percent").toBigDecimal()
            val threshold = required(json, "af_ecpm_threshold").toBigDecimal()
            if (deduction < BigDecimal.ZERO || deduction > BigDecimal(100) || threshold.signum() < 0 || threshold.stripTrailingZeros().scale() > 1) fail(WingErrorCode.CONFIG_RESPONSE_INVALID)
            val events = json.getAsJsonArray("required_events").map { it.asString }
            if (!events.containsAll(listOf("ad_impression", "ad_impression_001"))) fail(WingErrorCode.CONFIG_REQUIRED_FIELD_MISSING)
            if (events.any { it !in setOf("ad_impression", "ad_impression_001") }) fail(WingErrorCode.PROTOCOL_UNSUPPORTED)
            return WingConfig(productCode, packageName, fb, required(json, "appsflyer_dev_key"), required(topon, "app_id"),
                required(topon, "app_key"), adMobId, placements, RevenuePolicy(threshold, deduction), digest,
                RevenueRules.parse(json.get("af_media_source_rules")))
        } catch (e: WingFailure) { throw e }
        catch (_: Exception) { fail(WingErrorCode.CONFIG_RESPONSE_INVALID) }
    }
}

object PlacementResolver {
    fun resolve(config: WingConfig, type: WingAdType, selected: WingAdPlacement?): WingAdPlacement {
        if (selected != null) {
            if (selected.type != type) fail(WingErrorCode.AD_TYPE_MISMATCH, "ads")
            if (selected.revision != config.digest) fail(WingErrorCode.AD_PLACEMENT_STALE, "ads")
            return config.placements.firstOrNull { it == selected } ?: fail(WingErrorCode.AD_PLACEMENT_NOT_CONFIGURED, "ads")
        }
        val candidates = config.placements.filter { it.type == type }
        if (candidates.isEmpty()) fail(WingErrorCode.AD_TYPE_NOT_CONFIGURED, "ads")
        if (candidates.size != 1) fail(WingErrorCode.AD_PLACEMENT_AMBIGUOUS, "ads")
        return candidates.single()
    }
}
