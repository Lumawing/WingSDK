package com.lumawing.sdk.core

import com.lumawing.sdk.api.WingErrorCode
import org.junit.Assert.*
import org.junit.Test

class FirebaseBootstrapConfigTest {
    private val raw = """{"schema":1,"product_code":"G1","package":"com.test.demo","app_id":"1:123:android:test","api_key":"key","project_id":"test","sender_id":"123"}"""
    @Test fun packagedIdentityDoesNotRequireNetworkOrRuntimeCacheTimestamp() {
        val config = FirebaseBootstrapConfig.parse(raw, "G1", "com.test.demo")
        assertTrue(config.pushEnabled); assertEquals("123", config.senderId)
    }
    @Test fun productAndPackageCannotSelectAnotherDefaultProject() {
        assertEquals(WingErrorCode.PRODUCT_ID_MISMATCH, assertThrows(WingFailure::class.java) {
            FirebaseBootstrapConfig.parse(raw, "G2", "com.test.demo") }.wingError.error)
        assertEquals(WingErrorCode.PACKAGE_MISMATCH, assertThrows(WingFailure::class.java) {
            FirebaseBootstrapConfig.parse(raw, "G1", "com.wrong") }.wingError.error)
    }
    @Test fun missingSenderOrUnknownSchemaIsRejected() {
        for (value in listOf(raw.replace("\"123\"", "\"\""), raw.replace("\"schema\":1", "\"schema\":2"))) {
            assertThrows(WingFailure::class.java) { FirebaseBootstrapConfig.parse(value, "G1", "com.test.demo") }
        }
    }
}
