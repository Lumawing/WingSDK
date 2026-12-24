package com.lumawing.sdk.core

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.lumawing.sdk.api.*
import java.math.BigDecimal

internal object TestFixtures {
    fun configJson(packageName: String, sender: String = "123"): JsonObject {
        val gson = Gson()
        val firebase = mapOf("project_info" to mapOf("project_id" to "test-project", "project_number" to sender),
            "client" to listOf(mapOf("client_info" to mapOf("mobilesdk_app_id" to "1:123:android:fixture", "android_client_info" to mapOf("package_name" to packageName)),
                "api_key" to listOf(mapOf("current_key" to "fake-api-key")))))
        return gson.toJsonTree(mapOf("product_id" to "G1", "package" to packageName, "platform" to "android",
            "firebase" to mapOf("content" to gson.toJson(firebase)), "appsflyer_dev_key" to "fake-af-key", "admob_app_id" to "ca-app-pub-3940256099942544~3347511713",
            "topon" to mapOf("app_id" to "fake-topon", "app_key" to "fake-topon-key", "placements" to listOf(mapOf("ad_type" to "rewarded", "placement_id" to "fake-r"))),
            "required_events" to listOf("ad_impression", "ad_impression_001"), "af_revenue_deduction_percent" to 20, "af_ecpm_threshold" to 5)).asJsonObject
    }

    val config = WingConfig("G1", "com.test.demo", FirebaseConfig("fake-app", "fake-api", "fake-project", null, null),
        "fake-af", "fake-topon", "fake-key", "fake-admob", listOf(WingAdPlacement("fake-rewarded", WingAdType.REWARDED, "fixture")),
        RevenuePolicy(BigDecimal("5"), BigDecimal("20")), "fixture")
    fun paid(id: String, amount: String) = PaidImpression(id, "fake-rewarded", WingAdType.REWARDED, "fixture", "USD",
        amount.toBigDecimal(), amount.toBigDecimal(), amount.toBigDecimal().movePointRight(3))
}
