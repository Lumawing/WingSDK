package com.lumawing.sdk.topon

import com.lumawing.sdk.api.*
import com.lumawing.sdk.core.DebugDiagnostics
import com.secmtp.sdk.core.api.AdError
import org.junit.Assert.*
import org.junit.Test

class TopOnDiagnosticsTest {
    @Test fun aggregateErrorKeepsAllNetworkCausesAndIdentifiesThePlacement() {
        DebugDiagnostics.protect("topon-secret-fixture")
        val error = object : AdError("4001", "Return Ad is empty", "", "") {
            override fun getFullErrorInfo() = """
                code[4001] detail[
                { ad_source_id[private-source-a];network_firm_id[6];network_name=[AdMob];network_error:[code:[4001] platformCode:[3] platformMSG:[No fill]] }
                { ad_source_id[private-source-b];network_firm_id[22];network_name=[Mintegral];network_error:[code:[4001] platformCode:[-1] platformMSG:[Timeout appKey=topon-secret-fixture]] }
                ]
            """.trimIndent()
        }
        val placement = WingAdPlacement("private-placement", WingAdType.INTERSTITIAL, "test")
        val text = TopOnDiagnostics.details(placement, error)
        assertTrue(text.contains("type=interstitial"))
        assertTrue(text.contains("placement_ref=${DebugDiagnostics.reference(placement.id)}"))
        assertTrue(text.contains("platform_code=not_provided"))
        for (value in listOf("AdMob", "Mintegral", "platformCode:[3]", "platformCode:[-1]", "No fill", "Timeout")) assertTrue(value, text.contains(value))
        for (value in listOf("private-placement", "private-source-a", "private-source-b", "topon-secret-fixture")) assertFalse(value, text.contains(value))
    }
}
