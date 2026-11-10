package com.lumawing.sdk.core

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lumawing.sdk.api.*

/** Allocated lazily, only for a CP explicitly using WingAdRevenueListener. Main-thread state. */
internal class AdRevenueCallbacks(
    private val main: Handler,
    private val diagnose: (WingError) -> Unit,
    private val trace: (String) -> Unit,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    private val displays = linkedSetOf<Display>()
    private val seen = linkedSetOf<String>()
    private var stopped = false

    fun open(placement: WingAdPlacement, listener: WingAdRevenueListener): Display {
        check(!stopped)
        if (displays.size >= MAX_DISPLAYS) {
            displays.first().release()
            diagnose(WingError(WingErrorCode.REVENUE_CALLBACK_LIMIT, "ads", "revenue.callback.capacity"))
        }
        return Display(placement, listener).also { displays.add(it); it.schedule() }
    }

    fun close() {
        stopped = true
        displays.toList().forEach { it.release() }
        seen.clear()
    }

    internal inner class Display(private val placement: WingAdPlacement, listener: WingAdRevenueListener) {
        private var receiver: WingAdRevenueListener? = listener
        private val seenHere = mutableSetOf<String>()
        private var deadline = now() + MAX_LIFETIME_MS
        private var ended = false
        private val expire = Runnable { release() }

        fun schedule() { main.postDelayed(expire, (deadline - now()).coerceAtLeast(0)) }

        fun finish() {
            if (ended || receiver == null) return
            ended = true
            deadline = minOf(deadline, now() + AFTER_CLOSE_MS)
            main.removeCallbacks(expire)
            schedule()
        }

        fun deliver(info: WingAdRevenue) {
            // Always queue client work so it cannot re-enter or throw through a vendor callback.
            if (Looper.myLooper() != main.looper) { main.post { deliver(info) }; return }
            if (stopped || receiver == null) return
            if (now() >= deadline) { trace("stage=revenue.callback.expired"); release(); return }
            if (info.adType != placement.type || info.requestedPlacementId != placement.id || info.impressionId.isBlank()) {
                diagnose(WingError(WingErrorCode.REVENUE_DATA_INVALID, "ads", "revenue.callback.context")); return
            }
            if (info.impressionId in seenHere || info.impressionId in seen) return
            if (seenHere.size >= MAX_IMPRESSIONS_PER_DISPLAY) {
                release()
                diagnose(WingError(WingErrorCode.REVENUE_CALLBACK_LIMIT, "ads", "revenue.callback.impressions"))
                return
            }
            seenHere.add(info.impressionId)
            seen.add(info.impressionId)
            if (seen.size > MAX_SEEN) seen.remove(seen.first())
            // Mark before invoking CP code: exceptions or reentrancy must not duplicate delivery.
            try { receiver?.onRevenuePaid(info) }
            catch (failure: Throwable) {
                diagnose(WingError(WingErrorCode.REVENUE_CALLBACK_FAILED, "ads", "revenue.callback.client",
                    details = DebugDiagnostics.exception(failure)))
            }
        }

        fun enqueue(info: WingAdRevenue) { main.post { deliver(info) } }

        fun release() {
            receiver = null
            seenHere.clear()
            main.removeCallbacks(expire)
            displays.remove(this)
        }
    }

    companion object {
        const val AFTER_CLOSE_MS = 5 * 60_000L
        const val MAX_LIFETIME_MS = 30 * 60_000L
        const val MAX_DISPLAYS = 64
        const val MAX_SEEN = 4096
        const val MAX_IMPRESSIONS_PER_DISPLAY = 256
    }
}

/** The vendor sees a revenue-capable listener only when the original CP listener opted in. */
internal class RevenueDisplayListener(
    private val events: WingAdListener,
    private val revenue: AdRevenueCallbacks.Display,
) : WingAdRevenueListener, WingAdListener by events {
    override fun onRevenuePaid(info: WingAdRevenue) = revenue.enqueue(info)
}
