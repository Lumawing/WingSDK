package com.lumawing.sdk.core

import com.google.gson.JsonParser
import com.lumawing.sdk.api.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class RevenueRulesTest {
    private val fallback = RevenuePolicy(BigDecimal("1.5"), BigDecimal("20"))
    private fun parse(json: String) = RevenueRules.parse(JsonParser.parseString(json))
    private fun attributed(source: String?, status: WingAttributionStatus = WingAttributionStatus.NON_ORGANIC) =
        WingAttributionResult(status, source)
    private val rules = """{
        "kwaiforbusiness_int":{"af_revenue_deduction_percent":20,"af_ecpm_threshold":5.5},
        "organic":{"af_revenue_deduction_percent":0,"af_ecpm_threshold":0},
        "Facebook Ads":{"af_revenue_deduction_percent":100,"af_ecpm_threshold":0},
        "new_future_channel ":{"af_revenue_deduction_percent":50,"af_ecpm_threshold":2}
    }"""

    @Test fun exactKeysOverrideBothValuesWithoutNormalizationOrAnEnum() {
        val parsed = parse(rules)
        assertEquals(RevenuePolicy(BigDecimal("5.5"), BigDecimal("20")), parsed.select(attributed("kwaiforbusiness_int"), fallback))
        assertEquals(RevenuePolicy(BigDecimal.ZERO, BigDecimal("100")), parsed.select(attributed("Facebook Ads"), fallback))
        assertEquals(RevenuePolicy(BigDecimal("2"), BigDecimal("50")), parsed.select(attributed("new_future_channel "), fallback))
        for (key in listOf("facebook ads", "facebook", "Facebook Ads ", "new_future_channel", "unknown", null, "")) {
            assertSame(fallback, parsed.select(attributed(key), fallback))
        }
    }

    @Test fun onlyConfirmedOrganicUsesReservedOrganicRuleAndZeroIsAnOverride() {
        val parsed = parse(rules)
        val organic = attributed(null, WingAttributionStatus.ORGANIC)
        assertEquals(RevenuePolicy(BigDecimal.ZERO, BigDecimal.ZERO), parsed.select(organic, fallback))
        assertEquals("organic", parsed.matchingKey(organic))
        assertSame(fallback, parsed.select(attributed("organic"), fallback))
        assertSame(fallback, parsed.select(attributed("organic", WingAttributionStatus.UNKNOWN), fallback))
        assertSame(fallback, parsed.select(attributed("kwaiforbusiness_int", WingAttributionStatus.UNKNOWN), fallback))
        assertSame(fallback, RevenueRules.EMPTY.select(organic, fallback))
    }

    @Test fun absentAndEmptyRulesUseDefaultWithoutWarnings() {
        for (parsed in listOf(RevenueRules.parse(null), parse("{}"))) {
            assertSame(fallback, parsed.select(attributed("Facebook Ads"), fallback))
            assertEquals(0, parsed.invalidEntryCount)
        }
    }

    @Test fun malformedContainerFallsBackInsteadOfRejectingTheProduct() {
        for (json in listOf("null", "[]", "true", "1", "\"rules\"")) {
            val parsed = parse(json)
            assertSame(fallback, parsed.select(attributed("Facebook Ads"), fallback))
            assertEquals(1, parsed.invalidEntryCount)
        }
    }

    @Test fun invalidEntryIsDiscardedAsAWholeAndDoesNotAffectValidSiblings() {
        val invalid = listOf("null", "[]", "{}", "true",
            """{"af_ecpm_threshold":0}""",
            """{"af_revenue_deduction_percent":0}""",
            """{"af_revenue_deduction_percent":"20","af_ecpm_threshold":0}""",
            """{"af_revenue_deduction_percent":20,"af_ecpm_threshold":"0"}""",
            """{"af_revenue_deduction_percent":true,"af_ecpm_threshold":0}""",
            """{"af_revenue_deduction_percent":20.5,"af_ecpm_threshold":0}""",
            """{"af_revenue_deduction_percent":-1,"af_ecpm_threshold":0}""",
            """{"af_revenue_deduction_percent":101,"af_ecpm_threshold":0}""",
            """{"af_revenue_deduction_percent":0,"af_ecpm_threshold":-1}""",
            """{"af_revenue_deduction_percent":0,"af_ecpm_threshold":1.55}""",
            """{"af_revenue_deduction_percent":0,"af_ecpm_threshold":1e1000000}""")
        for (entry in invalid) {
            val parsed = parse("""{"bad":$entry,"ok":{"af_revenue_deduction_percent":0,"af_ecpm_threshold":0}}""")
            assertSame(entry, fallback, parsed.select(attributed("bad"), fallback))
            assertEquals(entry, RevenuePolicy(BigDecimal.ZERO, BigDecimal.ZERO), parsed.select(attributed("ok"), fallback))
            assertEquals(entry, listOf("bad"), parsed.invalidEntries)
            assertEquals(1, parsed.invalidEntryCount)
        }
    }
}
