package com.lumawing.sdk.appsflyer

import com.lumawing.sdk.core.RevenueEvent
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class RevenueParametersTest {
    private fun event() = RevenueEvent("test", "ad_impression", BigDecimal("0.001"), "USD", null, null, null, null, false)
    @Test(expected = com.lumawing.sdk.core.RevenueNotSubmittedException::class)
    fun missingApplicationIsDefinitelyNotSubmitted() { AppsFlyerProvider().submit(event()) }
    @Test fun requestObserverReceivesCodesWithoutThrowingIntoVendorOrResubmitting() {
        val provider = AppsFlyerProvider()
        val observed = mutableListOf<Int?>()
        provider.observeSubmission { _, code -> observed.add(code) }
        val listener = provider.submissionListener(event())
        listener.onError(40, "sensitive vendor details"); listener.onSuccess()
        assertEquals(listOf(40, null), observed)
        provider.observeSubmission { _, _ -> throw IllegalStateException("observer") }
        listener.onSuccess(); listener.onError(50, "details")
    }
    @Test fun bothStandardEventsPreserveAfRevenueFieldContract() {
        val provider = AppsFlyerProvider()
        for (cumulative in listOf(false, true)) {
            val event = RevenueEvent("test", if (cumulative) "ad_impression_001" else "ad_impression",
                BigDecimal("0.0128"), "USD", "placement", "rewarded", "network", null, cumulative)
            val parameters = provider.revenueParameters(event)
            assertEquals(event.reportingId, parameters["wing_event_id"])
            assertEquals(0.0128, parameters["af_revenue"])
            assertEquals("USD", parameters["af_currency"])
            assertFalse(parameters.containsKey("value"))
            assertEquals(!cumulative, parameters.containsKey("ad_placement"))
        }
    }
}
