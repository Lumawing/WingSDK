package com.lumawing.sdk.topon

import com.lumawing.sdk.api.*
import com.lumawing.sdk.core.PaidImpression
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class DisplayPaidRevenueListenerTest {
    private val placement = WingAdPlacement("requested", WingAdType.INTERSTITIAL, "revision")
    private val paid = mutableListOf<PaidImpression>()
    private val public = mutableListOf<WingAdRevenue>()
    private val errors = mutableListOf<WingError>()
    private fun listener(observer: WingAdRevenueListener? = object : WingAdRevenueListener {
        override fun onRevenuePaid(info: WingAdRevenue) { public += info }
    }, record: (PaidImpression) -> Unit = { paid += it }, chosen: WingAdPlacement = placement) =
        DisplayPaidRevenueListener(chosen, record, observer, errors::add)
    @Test fun noSubscriberGetsTheSameFailureIsolationWithoutReadingOptionalValues() {
        val info = TestAdInfo().apply { failLegacy = true }
        listener(null).onAdRevenuePaid(info)
        listener(null, record = { throw NoSuchMethodError("vendor") }).onAdRevenuePaid(TestAdInfo())
        assertEquals(0, info.publicReads)
        assertEquals(List(2) { WingErrorCode.REVENUE_HANDOFF_FAILED }, errors.map { it.error })
        assertTrue(paid.isEmpty())
        assertTrue(public.isEmpty())
    }
    @Test fun noSubscriberNeverReadsNewVendorFieldsAndPreservesStandardInputs() {
        val info = TestAdInfo().apply { failPublic = true }
        listener(null).onAdRevenuePaid(info)
        assertEquals(0, info.publicReads); assertTrue(errors.isEmpty()); assertTrue(public.isEmpty())
        assertEquals(PaidImpression("requested:show", "requested", placement.type, "Network", "USD",
            BigDecimal("0.0020"), BigDecimal("0.0020"), BigDecimal("2.0"), "network-unit"), paid.single())
    }
    @Test fun publicValueUsesPublisherRevenueWithoutDivisionAndLeavesStandardEcpmMathUnchanged() {
        val info = TestAdInfo().apply { ecpm = 10.0; publisherRevenue = 0.007 }
        listener().onAdRevenuePaid(info)
        assertEquals(BigDecimal("0.0100"), paid.single().amount)
        val value = public.single()
        assertEquals(BigDecimal("0.007"), value.amount); assertEquals(value.amount, value.amountUsd)
        assertEquals("publisher_revenue", value.amountSource); assertEquals("estimated", value.precision)
        assertEquals("topon", value.mediationPlatform); assertEquals("Network", value.networkName)
        assertEquals(2, value.networkFirmId); assertEquals("requested", value.requestedPlacementId)
        assertEquals("actual", value.placementId); assertEquals("network-unit", value.networkPlacementId)
        assertEquals(WingAdCreativeType.UNKNOWN, value.creativeType)
        assertEquals(paid.single().id, value.impressionId)
    }
    @Test fun optInAndOptOutHaveIdenticalStandardEventInputs() {
        val without = mutableListOf<PaidImpression>(); val with = mutableListOf<PaidImpression>()
        val a = listener(null, without::add); val b = listener(record = with::add)
        for (currency in listOf("USD", "cny", "EUR")) for (raw in listOf(0.0, 1.5, 19.89)) {
            val info = TestAdInfo().apply { this.currency = currency; ecpm = raw; usdEcpm = raw / 7; showId = "$currency:$raw" }
            a.onAdRevenuePaid(info); b.onAdRevenuePaid(info)
        }
        assertEquals(without, with)
    }
    @Test fun malformedPublicValueCannotSuppressStandardReporting() {
        val ad = listener()
        for (value in listOf(null, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            ad.onAdRevenuePaid(TestAdInfo().apply { publisherRevenue = value })
        }
        assertEquals(4, paid.size); assertTrue(public.isEmpty())
        assertEquals(List(4) { WingErrorCode.REVENUE_DATA_INVALID }, errors.map { it.error })
    }
    @Test fun publicGetterOrClientFailureCannotSuppressStandardReporting() {
        listener().onAdRevenuePaid(TestAdInfo().apply { failPublic = true })
        listener(object : WingAdRevenueListener {
            override fun onRevenuePaid(info: WingAdRevenue) { throw IllegalStateException("CP") }
        }).onAdRevenuePaid(TestAdInfo())
        assertEquals(2, paid.size); assertEquals(2, errors.size)
    }
    @Test fun standardFailureCannotSuppressValidPublicRevenue() {
        listener(record = { throw IllegalStateException("standard") }).onAdRevenuePaid(TestAdInfo())
        listener().onAdRevenuePaid(TestAdInfo().apply { failLegacy = true })
        assertEquals(2, public.size)
        assertEquals(List(2) { WingErrorCode.REVENUE_HANDOFF_FAILED }, errors.map { it.error })
    }
    @Test fun zeroIsValidButMissingOrInvalidCurrencyIsNotAssumedUsd() {
        val ad = listener()
        ad.onAdRevenuePaid(TestAdInfo().apply { publisherRevenue = 0.0 })
        ad.onAdRevenuePaid(TestAdInfo().apply { currency = null })
        ad.onAdRevenuePaid(TestAdInfo().apply { currency = "dollars" })
        assertEquals(1, public.size); assertEquals(0, public.single().amount.signum())
        assertEquals(3, paid.size); assertEquals(2, errors.size)
    }
    @Test fun conversionAndOptionalMetadataCanBeUnavailableWithoutInventingValues() {
        listener().onAdRevenuePaid(TestAdInfo().apply { currency = "CNY"; failUsd = true; failPrecision = true; actualPlacement = null })
        val value = public.single()
        assertNull(value.amountUsd); assertNull(value.precision); assertNull(value.placementId)
        assertEquals("requested", value.requestedPlacementId); assertEquals("CNY", value.currency)
    }
    @Test fun nonUsdConversionUsesVendorRevenueApi() {
        listener().onAdRevenuePaid(TestAdInfo().apply { currency = "cny"; publisherRevenue = 0.07; usdRevenue = 0.01 })
        assertEquals(BigDecimal("0.07"), public.single().amount)
        assertEquals(BigDecimal("0.01"), public.single().amountUsd)
    }
    @Test fun requestAndExposureIdentitiesStayStableWithMissingThenEnrichedShowId() {
        val ad = listener(); val info = TestAdInfo().apply { showId = null }
        ad.onAdRevenuePaid(info); info.showId = "late-id"; ad.onAdRevenuePaid(info)
        info.showId = "second-exposure"; ad.onAdRevenuePaid(info)
        assertEquals(public[0].impressionId, public[1].impressionId)
        assertTrue(public[0].impressionIdIsFallback); assertTrue(public[1].impressionIdIsFallback)
        assertFalse(public[2].impressionIdIsFallback)
        assertNotEquals(public[0].impressionId, public[2].impressionId)
        assertEquals(1, public.map { it.showRequestId }.toSet().size)
        assertEquals(paid.map { it.id }, public.map { it.impressionId })
    }
    @Test fun separateShowsHaveSeparateRequestIdsButSameVendorExposureKeepsDedupId() {
        listener().onAdRevenuePaid(TestAdInfo()); listener().onAdRevenuePaid(TestAdInfo())
        assertNotEquals(public[0].showRequestId, public[1].showRequestId)
        assertEquals(public[0].impressionId, public[1].impressionId)
    }
    @Test fun splashDoesNotEnterEitherRevenuePath() {
        listener(chosen = placement.copy(type = WingAdType.APP_OPEN)).onAdRevenuePaid(TestAdInfo())
        assertTrue(paid.isEmpty()); assertTrue(public.isEmpty()); assertTrue(errors.isEmpty())
    }
}
