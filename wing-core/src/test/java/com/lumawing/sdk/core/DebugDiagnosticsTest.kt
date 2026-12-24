package com.lumawing.sdk.core

import com.lumawing.sdk.api.*
import org.junit.Assert.*
import org.junit.Test

class DebugDiagnosticsTest {
    @Test fun accountChangesKeepLateCallbacksAndProjectKeysProtected() {
        DebugDiagnostics.protect("permanent-fixture-key")
        repeat(64) { DebugDiagnostics.protectUser("fixture-account-$it") }
        DebugDiagnostics.protectUser(null)
        assertEquals("[redacted] [redacted] [redacted] user_id=[redacted]",
            DebugDiagnostics.sanitize("permanent-fixture-key fixture-account-62 fixture-account-63 user_id=fixture-account-0"))
    }
    @Test fun secretsAreRemovedWhileVendorCodesAndCausesRemain() {
        DebugDiagnostics.protect("fixture-secret-abcdef")
        val value = "code=4001 platformCode=[204] app_key=fixture-secret-abcdef " +
            "\"apiKey\":\"unknown-api-value\" token=[private-token] user_id='private-user' " +
            "url=https://example.test/path?key=hidden mail=user@example.test Authorization: Bearer bearer-secret-value " +
            "gaid=12345678-1234-1234-1234-123456789abc cause=No fill"
        val safe = DebugDiagnostics.sanitize(value)
        for (secret in listOf("fixture-secret-abcdef", "unknown-api-value", "private-token", "private-user", "example.test", "12345678", "bearer-secret-value")) {
            assertFalse(safe, safe.contains(secret))
        }
        assertTrue(safe.contains("code=4001")); assertTrue(safe.contains("platformCode=[204]"))
        assertTrue(safe.contains("cause=No fill"))
    }
    @Test fun largeUnicodeReportsKeepEveryChildErrorAcrossLogcatParts() {
        val full = (1..100).joinToString("\n") { "child=$it platform_code=$it 原因=无填充🚀" }
        val error = WingError(WingErrorCode.AD_NO_FILL, "topon", "load", details = full)
        val lines = DebugDiagnostics.lines(error)
        assertTrue(lines.size > 1)
        assertTrue(lines.all { it.toByteArray(Charsets.UTF_8).size < 3000 })
        val restored = lines.joinToString("") { it.substringAfter(Regex("part=\\d+/\\d+ ").find(it)!!.value) }
        assertEquals("module=topon stage=load $full", restored)
    }
    @Test fun sourceReferencesAreStableAndSanitizingTwiceDoesNotChangeThem() {
        val raw = "ad_source_id[source-private-123];network_firm_id[6];network_name=[AdMob]"
        val safe = DebugDiagnostics.sanitize(raw)
        assertFalse(safe.contains("source-private-123"))
        assertEquals(safe, DebugDiagnostics.sanitize(safe))
        assertTrue(safe.contains("network_firm_id[6]"))
    }
}
