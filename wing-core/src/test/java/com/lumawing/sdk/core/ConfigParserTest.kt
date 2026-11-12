package com.lumawing.sdk.core

import com.google.gson.*
import com.lumawing.sdk.api.*
import org.junit.Assert.*
import org.junit.Test

class ConfigParserTest {
    private val gson = Gson()
    private fun fixture(): JsonObject {
        val firebase = mapOf("project_info" to mapOf("project_id" to "test-project", "project_number" to "123"),
            "client" to listOf(mapOf("client_info" to mapOf("mobilesdk_app_id" to "1:123:android:fixture", "android_client_info" to mapOf("package_name" to "com.test.demo")),
                "api_key" to listOf(mapOf("current_key" to "fake-api-key")))))
        return gson.toJsonTree(mapOf("product_id" to "G1", "package" to "com.test.demo", "platform" to "android",
            "firebase" to mapOf("content" to gson.toJson(firebase)), "appsflyer_dev_key" to "fake-af-key", "admob_app_id" to "fake-admob-app",
            "topon" to mapOf("app_id" to "fake-topon", "app_key" to "fake-topon-key", "placements" to listOf(mapOf("ad_type" to "rewarded", "placement_id" to "fake-r"))),
            "required_events" to listOf("ad_impression", "ad_impression_001"), "af_revenue_deduction_percent" to 20, "af_ecpm_threshold" to 5)).asJsonObject
    }
    private fun parse(json: JsonObject = fixture()) = ConfigParser.parse(gson.toJson(json), "G1", "com.test.demo")
    private fun error(code: WingErrorCode, action: () -> Unit) {
        try { action(); fail("Expected ${code.code}") } catch (e: WingFailure) { assertEquals(code, e.wingError.error) }
    }
    @Test fun partialPlacementsAreValid() { assertEquals(listOf(WingAdType.REWARDED), parse().placements.map { it.type }) }
    @Test fun pushIsOptInAndDoesNotChangeExistingIdentityScope() {
        val before = parse(); assertFalse(before.firebase.pushEnabled)
        val json = fixture(); json.getAsJsonObject("firebase").addProperty("push_enabled", true)
        val after = parse(json); assertTrue(after.firebase.pushEnabled)
        assertTrue(before.sameIdentity(after)); assertEquals(before.identityDigest, after.identityDigest)
        assertTrue(before.sameIdentity(before.copy(firebase = before.firebase.copy(senderId = "another"))))
        assertFalse(after.sameIdentity(after.copy(firebase = after.firebase.copy(senderId = "another"))))
    }
    @Test fun runtimePushCapabilityComesFromPackageNotRemoteOrCachedSwitch() {
        for (remote in listOf(true, false)) {
            val json = fixture(); json.getAsJsonObject("firebase").addProperty("push_enabled", remote)
            assertFalse(ConfigParser.parse(gson.toJson(json), "G1", "com.test.demo", false).firebase.pushEnabled)
            assertTrue(ConfigParser.parse(gson.toJson(json), "G1", "com.test.demo", true).firebase.pushEnabled)
        }
        val json = fixture(); val section = json.getAsJsonObject("firebase")
        section.addProperty("push_enabled", "remote-field-does-not-control-installed-capability")
        val firebase = JsonParser.parseString(section.get("content").asString).asJsonObject
        firebase.getAsJsonObject("project_info").remove("project_number")
        section.addProperty("content", gson.toJson(firebase))
        // The legacy analytics-only path did not require a Sender ID.
        assertFalse(ConfigParser.parse(gson.toJson(json), "G1", "com.test.demo", false).firebase.pushEnabled)
        error(WingErrorCode.CONFIG_REQUIRED_FIELD_MISSING) {
            ConfigParser.parse(gson.toJson(json), "G1", "com.test.demo", true)
        }
    }
    @Test fun pushRequiresStrictBooleanAndSenderId() {
        val json = fixture(); val section = json.getAsJsonObject("firebase")
        section.addProperty("push_enabled", "true")
        error(WingErrorCode.CONFIG_RESPONSE_INVALID) { parse(json) }
        section.addProperty("push_enabled", true)
        val firebase = JsonParser.parseString(section.get("content").asString).asJsonObject
        firebase.getAsJsonObject("project_info").remove("project_number")
        section.addProperty("content", gson.toJson(firebase))
        error(WingErrorCode.CONFIG_REQUIRED_FIELD_MISSING) { parse(json) }
    }
    @Test fun allFiveAreOptional() {
        val json = fixture(); json.getAsJsonObject("topon").add("placements", JsonArray())
        assertTrue(parse(json).placements.isEmpty())
    }
    @Test fun blankFirebaseIsErrorNotDisabledModule() {
        val json = fixture(); json.getAsJsonObject("firebase").addProperty("content", "")
        error(WingErrorCode.CONFIG_REQUIRED_FIELD_MISSING) { parse(json) }
    }
    @Test fun wrongProductPackageAndPlatformHaveSpecificErrors() {
        listOf("product_id" to WingErrorCode.PRODUCT_ID_MISMATCH, "package" to WingErrorCode.PACKAGE_MISMATCH, "platform" to WingErrorCode.PLATFORM_MISMATCH).forEach { (field, code) ->
            val json = fixture(); json.addProperty(field, "wrong"); error(code) { parse(json) }
        }
    }
    @Test fun malformedResponseIsRejected() { error(WingErrorCode.CONFIG_RESPONSE_INVALID) { ConfigParser.parse("<html>502</html>", "G1", "com.test.demo") } }
    @Test fun deductionOutsideRangeIsRejected() {
        for (value in listOf(-1, 101)) { val json = fixture(); json.addProperty("af_revenue_deduction_percent", value); error(WingErrorCode.CONFIG_RESPONSE_INVALID) { parse(json) } }
    }
    @Test fun unknownAdTypeAndDuplicateIdsAreRejected() {
        val json = fixture(); val placements = json.getAsJsonObject("topon").getAsJsonArray("placements")
        placements.add(placements.first().deepCopy()); error(WingErrorCode.CONFIG_RESPONSE_INVALID) { parse(json) }
        placements.remove(1); placements.first().asJsonObject.addProperty("ad_type", "unknown"); error(WingErrorCode.CONFIG_RESPONSE_INVALID) { parse(json) }
    }
    @Test fun unknownOrdinaryFieldsAreIgnored() { val json = fixture(); json.addProperty("future", true); assertEquals("G1", parse(json).productCode) }
    @Test fun optionalChannelRulesKeepProductIdentityAndDefaultPolicy() {
        val before = parse()
        val json = fixture()
        json.add("af_media_source_rules", JsonParser.parseString("""{
            "organic":{"af_revenue_deduction_percent":0,"af_ecpm_threshold":0},
            "bad":{"af_revenue_deduction_percent":0}
        }"""))
        val after = parse(json)
        assertTrue(before.sameIdentity(after)); assertEquals(before.identityDigest, after.identityDigest)
        assertEquals(before.policy, after.policy)
        assertEquals(before.firebase, after.firebase)
        assertEquals(1, after.revenueRules.invalidEntryCount)
        val organic = WingAttributionResult(WingAttributionStatus.ORGANIC)
        assertSame(before.policy, before.revenueRules.select(organic, before.policy))
        assertEquals(java.math.BigDecimal.ZERO, after.revenueRules.select(organic, after.policy).deductionPercent)
    }
    @Test fun unknownRequiredEventIsNotSilentlySupported() {
        val json = fixture(); json.getAsJsonArray("required_events").add("new_required_event")
        error(WingErrorCode.PROTOCOL_UNSUPPORTED) { parse(json) }
    }
    @Test fun policyRefreshKeepsIdentityButProviderReplacementDoesNot() {
        val config = parse()
        assertEquals(config.identityDigest, config.copy(policy = RevenuePolicy(java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO)).identityDigest)
        assertNotEquals(config.identityDigest, config.copy(afKey = "different-fixture-key").identityDigest)
        assertFalse(config.sameIdentity(config.copy(topOnId = "different-fixture-app")))
    }
    @Test fun zeroOneAndMultiplePlacementRouting() {
        val config = parse(); assertEquals("fake-r", PlacementResolver.resolve(config, WingAdType.REWARDED, null).id)
        error(WingErrorCode.AD_TYPE_NOT_CONFIGURED) { PlacementResolver.resolve(config, WingAdType.APP_OPEN, null) }
        val multiple = config.copy(placements = config.placements + WingAdPlacement("another", WingAdType.REWARDED, config.digest))
        error(WingErrorCode.AD_PLACEMENT_AMBIGUOUS) { PlacementResolver.resolve(multiple, WingAdType.REWARDED, null) }
    }
    @Test fun staleAndWrongTypeHaveSpecificErrors() {
        val config = parse(); val selected = config.placements.single()
        error(WingErrorCode.AD_PLACEMENT_STALE) { PlacementResolver.resolve(config, WingAdType.REWARDED, selected.copy(revision = "old")) }
        error(WingErrorCode.AD_TYPE_MISMATCH) { PlacementResolver.resolve(config, WingAdType.INTERSTITIAL, selected) }
    }
}
