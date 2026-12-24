package com.lumawing.sdk.topon

import com.lumawing.sdk.api.WingErrorCode
import org.junit.Assert.*
import org.junit.Test

class TopOnErrorsTest {
    @Test fun newAndroidCodesKeepTheExistingWingContract() {
        for (code in listOf("1002204", "1002202", "1003008")) {
            assertEquals(TopOnErrors.load("4001"), TopOnErrors.load(code))
        }
        for (code in listOf("1002203", "1003300", "1003303", "3001000")) {
            assertEquals(TopOnErrors.load("2001"), TopOnErrors.load(code))
        }
        for (code in listOf("1002100", "1002101", "1002105", "1002111", "1002112")) {
            assertEquals(TopOnErrors.load("2004"), TopOnErrors.load(code))
        }
        for (code in listOf("1001001", "1001002", "1002001", "1002200", "1002201", "6001006")) {
            assertEquals(TopOnErrors.load("3001"), TopOnErrors.load(code))
        }
        assertEquals(TopOnErrors.load("2002"), TopOnErrors.load("1003301"))
        assertEquals(TopOnErrors.load("2039"), TopOnErrors.load("1003039"))
        assertEquals(TopOnErrors.load("1001"), TopOnErrors.load("6001001"))
        assertEquals(TopOnErrors.load("1002"), TopOnErrors.load("6001003"))
    }

    @Test fun missingShowCacheIsUnwrappedOnlyFromTheTopOnShowEnvelope() {
        val missing = TopOnErrors.show("4001000", "detail", "4001002")
        assertEquals(TopOnErrors.show("4001", "detail"), missing)
        assertEquals(WingErrorCode.AD_NOT_READY, TopOnErrors.show("1002204").error)
        assertEquals(WingErrorCode.AD_SHOW_FAILED, TopOnErrors.show("4001000", platformCode = "5001000").error)
        assertEquals(WingErrorCode.AD_SHOW_FAILED, TopOnErrors.show("4001000", platformCode = "4001").error)
        assertEquals(WingErrorCode.AD_SHOW_FAILED, TopOnErrors.show("unknown", platformCode = "4001002").error)
    }

    @Test fun androidCodesAreNotInterpretedUsingTheIosTable() {
        assertEquals(WingErrorCode.AD_LOAD_FAILED, TopOnErrors.load("1001").error) // Android network error
        assertTrue(TopOnErrors.load("1001").retryable)
        assertEquals(WingErrorCode.AD_LOAD_TIMEOUT, TopOnErrors.load("2001").error)
        assertEquals(WingErrorCode.AD_NO_FILL, TopOnErrors.load("4001").error)
        assertEquals(WingErrorCode.AD_NOT_READY, TopOnErrors.show("4001").error)
    }
    @Test fun configurationAndMissingAdapterAreNotAdvertisedAsTransientNoFill() {
        assertEquals(WingErrorCode.AD_VENDOR_CONFIG_INVALID, TopOnErrors.load("3001").error)
        assertFalse(TopOnErrors.load("3001").retryable)
        assertEquals(WingErrorCode.MODULE_NOT_INCLUDED, TopOnErrors.load("2002").error)
        assertFalse(TopOnErrors.load("2002").retryable)
        assertEquals(WingErrorCode.AD_RATE_LIMITED, TopOnErrors.load("2004").error)
    }
    @Test fun unknownErrorsRemainUnclassifiedAndHaveNoInventedRetryHint() {
        val error = TopOnErrors.load("future-code")
        assertEquals(WingErrorCode.AD_LOAD_FAILED, error.error); assertFalse(error.retryable)
        assertNull(error.details); assertEquals("WING-3010", error.toString())
    }
}
