package com.lumawing.sdk.topon

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class VendorFallbackTest {
    private fun assertAbsent(name: String) {
        try { Class.forName(name); fail("Test must exercise a host without $name") }
        catch (_: ClassNotFoundException) { }
    }

    @Test fun tiktokSelectsEmptyBillingWithoutGoogleBilling() {
        assertAbsent("com.android.billingclient.api.BillingClient")
        val version = Class.forName("com.tiktok.iap.billing.GPBillVersions")
            .getMethod("getMajorVersion").invoke(null)
        assertEquals("NONE", version?.toString())
        val proxy = Class.forName("com.tiktok.iap.billing.client.TTBillingFactory")
            .getMethod("createBillingProxy").invoke(null)
        assertEquals("com.tiktok.iap.billing.client.EmptyBillingProxy", proxy!!.javaClass.name)
    }

    @Test fun kwaiMissingPrivacyBridgeUsesVendorFallback() {
        assertAbsent("com.kwad.sdk.datacollection.KsSafetyPrivateDataController")
        val type = Class.forName("com.kuaishou.weapon.p0.bf")
        val value = type.getMethod("a", Context::class.java)
            .invoke(null, RuntimeEnvironment.getApplication())
        assertEquals("RISK_EXCEPTION_HAPPEN", value)
    }
}
