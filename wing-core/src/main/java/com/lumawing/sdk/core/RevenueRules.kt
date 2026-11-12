package com.lumawing.sdk.core

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.lumawing.sdk.api.WingAttributionResult
import com.lumawing.sdk.api.WingAttributionStatus
import java.math.BigDecimal
import java.util.Collections

/** Optional acquisition-source overrides. A malformed entry falls back as a whole. */
class RevenueRules private constructor(
    private val policies: Map<String, RevenuePolicy>,
    val invalidEntryCount: Int,
    val invalidEntries: List<String>,
) {
    fun matchingKey(attribution: WingAttributionResult): String? {
        val key = when (attribution.status) {
            WingAttributionStatus.ORGANIC -> "organic"
            WingAttributionStatus.NON_ORGANIC -> attribution.mediaSource?.takeUnless { it.isBlank() || it == "organic" }
            WingAttributionStatus.UNKNOWN -> null
        }
        return key?.takeIf(policies::containsKey)
    }

    fun select(attribution: WingAttributionResult, fallback: RevenuePolicy): RevenuePolicy =
        matchingKey(attribution)?.let(policies::get) ?: fallback

    companion object {
        val EMPTY = RevenueRules(emptyMap(), 0, emptyList())

        fun parse(element: JsonElement?): RevenueRules {
            if (element == null) return EMPTY
            if (!element.isJsonObject) return RevenueRules(emptyMap(), 1, listOf("af_media_source_rules"))
            val policies = linkedMapOf<String, RevenuePolicy>()
            val invalid = mutableListOf<String>()
            var invalidCount = 0
            for ((key, value) in element.asJsonObject.entrySet()) {
                val policy = runCatching {
                    require(key.isNotBlank() && value.isJsonObject)
                    val rule = value.asJsonObject
                    val deduction = number(rule, "af_revenue_deduction_percent")
                    val threshold = number(rule, "af_ecpm_threshold")
                    require(deduction >= BigDecimal.ZERO && deduction <= BigDecimal(100) && deduction.stripTrailingZeros().scale() <= 0)
                    require(threshold.signum() >= 0 && threshold.stripTrailingZeros().scale() <= 1)
                    RevenuePolicy(threshold, deduction)
                }.getOrNull()
                if (policy != null) policies[key] = policy else {
                    invalidCount++
                    if (invalid.size < 10) invalid += key.take(120)
                }
            }
            return RevenueRules(Collections.unmodifiableMap(policies), invalidCount, Collections.unmodifiableList(invalid))
        }

        private fun number(rule: JsonObject, field: String): BigDecimal {
            val value = rule.get(field)
            require(value != null && value.isJsonPrimitive && value.asJsonPrimitive.isNumber)
            val text = value.asString
            require(text.length <= 64)
            return text.toBigDecimal().also {
                require(it.toDouble().isFinite() && it.scale() in -308..308)
            }
        }
    }
}
