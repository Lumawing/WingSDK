package com.lumawing.sdk.appsflyer

import com.lumawing.sdk.api.*
import org.junit.Assert.*
import org.junit.Test

class ConversionListenerTest {
    @Test fun noGcdSubscriberKeepsSummaryAndErrorsWithoutTraversingRawData() {
        val provider = AppsFlyerProvider()
        val summaries = mutableListOf<WingAttributionResult>(); val errors = mutableListOf<WingError>()
        provider.observe(summaries::add, errors::add)
        var rawCallbacks = 0
        provider.observeConversionData({ rawCallbacks++ }, { rawCallbacks++ }, { false })
        var traversed = false
        val data = object : LinkedHashMap<String, Any>() {
            override val entries: MutableSet<MutableMap.MutableEntry<String, Any>>
                get() { traversed = true; throw AssertionError("Unused raw data must not be copied") }
        }
        data["af_status"] = "Organic"; data["campaign"] = 123L
        provider.conversionListener().onConversionDataSuccess(data)
        assertFalse(traversed)
        assertEquals(WingAttributionStatus.ORGANIC, summaries.single().status)
        assertEquals("123", summaries.single().campaign)
        provider.conversionListener().onConversionDataSuccess(null)
        assertEquals("attribution", errors.single().stage)
        provider.conversionListener().onConversionDataFail("network")
        assertEquals(WingErrorCode.ATTRIBUTION_REQUEST_FAILED, errors.last().error)
        assertEquals(0, rawCallbacks)
    }
    @Test fun rawDataSurvivesMissingSummaryFieldsAndRetainsVendorTypes() {
        val provider = AppsFlyerProvider()
        val raw = mutableListOf<Map<String, Any?>>()
        val errors = mutableListOf<WingError>()
        val rawErrors = mutableListOf<WingError>()
        provider.observe({}, errors::add)
        provider.observeConversionData(raw::add, rawErrors::add)
        val data = mutableMapOf<String, Any>("is_first_launch" to true, "deep_link_value" to "book", "deep_link_sub10" to 10L)
        provider.conversionListener().onConversionDataSuccess(data)
        data.clear()
        assertEquals(true, raw.single()["is_first_launch"])
        assertEquals(10L, raw.single()["deep_link_sub10"])
        assertEquals(WingErrorCode.ATTRIBUTION_DATA_INVALID, errors.single().error)
        assertTrue(rawErrors.isEmpty())
    }
    @Test fun brokenHostObserverDoesNotBreakSummaryOrFailureDelivery() {
        val provider = AppsFlyerProvider()
        val summaries = mutableListOf<WingAttributionResult>(); val errors = mutableListOf<WingError>()
        provider.observe(summaries::add, errors::add)
        provider.observeConversionData({ throw IllegalStateException("host") }, { throw IllegalStateException("host") })
        provider.conversionListener().onConversionDataSuccess(mutableMapOf<String, Any>("af_status" to "Non-organic", "media_source" to "source"))
        assertEquals(WingAttributionStatus.NON_ORGANIC, summaries.single().status)
        provider.conversionListener().onConversionDataFail("network")
        assertEquals(WingErrorCode.ATTRIBUTION_REQUEST_FAILED, errors.single().error)
    }
    @Test fun nullAndFailureNotifyRawListenerWithoutInventingSuccess() {
        val provider = AppsFlyerProvider(); val errors = mutableListOf<WingError>()
        var successes = 0
        provider.observeConversionData({ successes++ }, errors::add)
        provider.conversionListener().onConversionDataSuccess(null)
        provider.conversionListener().onConversionDataFail("network")
        assertEquals(listOf(WingErrorCode.ATTRIBUTION_DATA_INVALID, WingErrorCode.ATTRIBUTION_REQUEST_FAILED), errors.map { it.error })
        assertEquals(0, successes)
    }
}
