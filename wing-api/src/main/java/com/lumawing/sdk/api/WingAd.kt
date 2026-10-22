package com.lumawing.sdk.api

import android.app.Activity
import android.view.ViewGroup

/** Client handle backed by a shared placement cache. All callbacks run on the main thread.
 * Rewarded/interstitial caches are preloaded automatically: a temporary handle may call show()
 * directly without load() or close(). Readiness is checked again by show().
 * load() is optional for a one-shot readiness notification, and required before showing app-open ads.
 * Activity destruction cancels that Activity's pending loads. close() is an optional early cancellation
 * of this handle's waits and future calls; it does not destroy shared caches or stop an ongoing display.
 * Display/reward callbacks may outlive the host Activity and should use the application's business layer.
 * Query availability on the main thread; background queries conservatively return ready=false.
 */
interface WingAd : AutoCloseable {
    fun load(activity: Activity, listener: WingAdListener)
    fun getAvailability(): WingAdAvailability
    fun show(activity: Activity, listener: WingAdListener) = show(activity, null, listener)
    fun show(activity: Activity, container: ViewGroup?, listener: WingAdListener)
    override fun close()
}
