package com.lumawing.sdk.api

import android.app.Activity
import android.view.ViewGroup

/** Reusable client handle backed by a shared placement cache. All callbacks run on the main thread.
 * close() cancels this handle's waits and future calls; an ongoing display still completes normally.
 * Query availability on the main thread; background queries conservatively return ready=false.
 */
interface WingAd : AutoCloseable {
    fun load(activity: Activity, listener: WingAdListener)
    fun getAvailability(): WingAdAvailability
    fun show(activity: Activity, listener: WingAdListener) = show(activity, null, listener)
    fun show(activity: Activity, container: ViewGroup?, listener: WingAdListener)
    override fun close()
}
