package com.lumawing.sdk.appsflyer

import android.app.Activity

/** Main-thread one-shot start. Does not retain an Activity or manufacture extra sessions. */
internal class ForegroundStart(private val start: (Activity) -> Unit) {
    private var started = false
    private var completion: ((Exception?) -> Unit)? = null

    fun arm(activity: Activity?, complete: (Exception?) -> Unit) {
        if (started) { complete(null); return }
        completion = complete
        activity?.let(::onForeground)
    }

    fun onForeground(activity: Activity) {
        val complete = completion ?: return
        if (started || activity.isFinishing || activity.isDestroyed) return
        val failure = try { start(activity); started = true; null } catch (e: Exception) { e }
        completion = null
        complete(failure)
    }
}
