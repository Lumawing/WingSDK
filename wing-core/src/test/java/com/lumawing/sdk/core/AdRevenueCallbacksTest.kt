package com.lumawing.sdk.core

import android.os.Handler
import android.os.Looper
import com.lumawing.sdk.api.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AdRevenueCallbacksTest {
    private val placement = WingAdPlacement("requested", WingAdType.INTERSTITIAL, "revision")
    private val errors = mutableListOf<WingError>()
    private lateinit var callbacks: AdRevenueCallbacks
    @Before fun setup() { callbacks = AdRevenueCallbacks(Handler(Looper.getMainLooper()), errors::add, {}) }
    @After fun cleanup() { callbacks.close() }
    private fun revenue(id: String = "exposure", request: String = "show-request") = WingAdRevenue(
        request, id, id, false, placement.id, "actual", "network-unit", placement.type,
        BigDecimal("0.0012"), "USD", BigDecimal("0.0012"), "network", 2, "exact")
    private fun listener(block: (WingAdRevenue) -> Unit) = object : WingAdRevenueListener {
        override fun onRevenuePaid(info: WingAdRevenue) = block(info)
    }
    @Test fun backgroundNotificationIsQueuedOnMainThread() {
        val values = mutableListOf<WingAdRevenue>()
        val display = callbacks.open(placement, listener { assertEquals(Looper.getMainLooper(), Looper.myLooper()); values += it })
        val value = revenue()
        Thread { display.enqueue(value) }.apply { start(); join() }
        assertTrue(values.isEmpty()); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(value), values)
    }
    @Test fun dedupUsesExposureNotShowAndAlsoCoversDuplicateVendorIdsAcrossShows() {
        val values = mutableListOf<WingAdRevenue>()
        val a = callbacks.open(placement, listener { values += it })
        val b = callbacks.open(placement, listener { values += it })
        a.deliver(revenue("one")); a.deliver(revenue("one")); a.deliver(revenue("two"))
        b.deliver(revenue("one", "another-show"))
        assertEquals(listOf("one", "two"), values.map { it.impressionId })
    }
    @Test fun throwingOrReentrantClientDoesNotRetryOrSuppressLaterExposures() {
        var calls = 0
        lateinit var a: AdRevenueCallbacks.Display
        a = callbacks.open(placement, listener { calls++; a.deliver(it); throw IllegalStateException("client failure") })
        a.deliver(revenue("one")); a.deliver(revenue("one")); a.deliver(revenue("two"))
        assertEquals(2, calls)
        assertEquals(List(2) { WingErrorCode.REVENUE_CALLBACK_FAILED }, errors.map { it.error })
    }
    @Test fun lateRevenueRetainsOriginalContextBeyondRewardGrace() {
        val contexts = mutableListOf<String>()
        val a = callbacks.open(placement, listener { contexts += "unlock" }); a.finish()
        val b = callbacks.open(placement, listener { contexts += "ordinary" })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
        a.deliver(revenue("old")); b.deliver(revenue("new"))
        assertEquals(listOf("unlock", "ordinary"), contexts)
    }
    @Test fun closeDeadlineCannotBeExtendedAndHistoryIsNotReplayed() {
        var calls = 0
        val a = callbacks.open(placement, listener { calls++ }); a.finish()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(4))
        a.finish(); a.deliver(revenue("before"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
        a.deliver(revenue("after")); callbacks.open(placement, listener { calls++ })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, calls)
    }
    @Test fun missingCloseStillHasAbsoluteLifetime() {
        var calls = 0
        val a = callbacks.open(placement, listener { calls++ })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(30)); a.deliver(revenue())
        assertEquals(0, calls)
    }
    @Test fun elapsedDeadlineAppliesEvenBeforeCleanupRuns() {
        var time = 0L; var calls = 0
        val other = AdRevenueCallbacks(Handler(Looper.getMainLooper()), errors::add, {}, { time })
        val a = other.open(placement, listener { calls++ }); a.finish()
        time = AdRevenueCallbacks.AFTER_CLOSE_MS; a.deliver(revenue())
        assertEquals(0, calls); other.close()
    }
    @Test fun shutdownDropsQueuedAndFutureNotifications() {
        var calls = 0
        val a = callbacks.open(placement, listener { calls++ }); a.enqueue(revenue()); callbacks.close()
        shadowOf(Looper.getMainLooper()).idle(); a.deliver(revenue("new"))
        assertEquals(0, calls)
    }
    @Test fun wrongContextDoesNotPoisonDeduplication() {
        var calls = 0
        val a = callbacks.open(placement, listener { calls++ })
        a.deliver(revenue().copy(requestedPlacementId = "wrong"))
        a.deliver(revenue().copy(adType = WingAdType.APP_OPEN)); a.deliver(revenue())
        assertEquals(1, calls); assertEquals(2, errors.size)
    }
    @Test fun displayCapacityReleasesOldestSubscriber() {
        var old = 0; var latest = 0
        val first = callbacks.open(placement, listener { old++ })
        repeat(AdRevenueCallbacks.MAX_DISPLAYS - 1) { callbacks.open(placement, listener {}) }
        val last = callbacks.open(placement, listener { latest++ })
        first.deliver(revenue("old")); last.deliver(revenue("new"))
        assertEquals(0, old); assertEquals(1, latest)
        assertEquals(WingErrorCode.REVENUE_CALLBACK_LIMIT, errors.single().error)
    }
    @Test fun perDisplayDedupSurvivesGlobalCacheEviction() {
        var count = 0
        val a = callbacks.open(placement, listener { count++ }); a.deliver(revenue("first"))
        repeat(AdRevenueCallbacks.MAX_SEEN / 128 + 1) { group ->
            val b = callbacks.open(placement, listener {})
            repeat(128) { b.deliver(revenue("$group:$it")) }; b.release()
        }
        a.deliver(revenue("first")); assertEquals(1, count)
    }
    @Test fun exposureLimitStopsInsteadOfEvictingAndRedeliveringIds() {
        var calls = 0
        val a = callbacks.open(placement, listener { calls++ })
        repeat(AdRevenueCallbacks.MAX_IMPRESSIONS_PER_DISPLAY + 1) { a.deliver(revenue("$it")) }
        a.deliver(revenue("0"))
        assertEquals(AdRevenueCallbacks.MAX_IMPRESSIONS_PER_DISPLAY, calls)
        assertEquals(WingErrorCode.REVENUE_CALLBACK_LIMIT, errors.single().error)
    }
}
