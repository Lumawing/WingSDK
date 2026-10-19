package com.lumawing.sdk.topon

import org.junit.Assert.*
import org.junit.Test

class DisplayRevenueIdentityTest {
    @Test fun repeatedCallbacksWithoutShowIdShareOneDisplayIdentity() {
        val display = DisplayRevenueIdentity()
        assertEquals(display.id(null), display.id(""))
        assertEquals(display.id(null), display.id("late-show-id"))
    }
    @Test fun differentDisplaysNeverShareFallbackIdentity() {
        assertNotEquals(DisplayRevenueIdentity().id(null), DisplayRevenueIdentity().id(null))
    }
    @Test fun distinctVendorDisplaysInsideOneShowCallKeepSeparateIncome() {
        val display = DisplayRevenueIdentity()
        val first = display.id(null)
        assertEquals(first, display.id("show-a"))
        assertNotEquals(first, display.id("show-b"))
        assertEquals("show-b", display.id(null))
        assertEquals(first, display.id("show-a"))
    }
    @Test fun vendorShowIdIsStableAcrossListenerInstances() {
        assertEquals("show-42", DisplayRevenueIdentity().id("show-42"))
        assertEquals(DisplayRevenueIdentity().id("show-42"), DisplayRevenueIdentity().id("show-42"))
    }
}
