package com.lumawing.sdk.topon

import com.lumawing.sdk.api.WingErrorCode
import org.junit.Assert.*
import org.junit.Test

class TopOnErrorsTest {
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
