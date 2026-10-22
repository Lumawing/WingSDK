package com.lumawing.sdk.appsflyer

import android.app.Activity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ForegroundStartTest {
    @Test fun lateConfigStartsWithCurrentActivityOnceWithoutAnotherResume() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val contexts = mutableListOf<Activity>()
        val gate = ForegroundStart(contexts::add)
        var completions = 0
        gate.arm(activity) { assertNull(it); completions++ }
        gate.onForeground(activity)
        assertEquals(listOf(activity), contexts)
        assertEquals(1, completions)
    }
    @Test fun backgroundInitializationWaitsForAValidForegroundWithoutHoldingAnActivity() {
        val invalid = Robolectric.buildActivity(Activity::class.java).create().get().apply { finish() }
        val valid = Robolectric.buildActivity(Activity::class.java).create().get()
        var starts = 0; var completions = 0
        val gate = ForegroundStart { starts++ }
        gate.arm(null) { assertNull(it); completions++ }
        gate.onForeground(invalid)
        assertEquals(0, starts); assertEquals(0, completions)
        gate.onForeground(valid); gate.onForeground(valid)
        assertEquals(1, starts); assertEquals(1, completions)
    }
    @Test fun startFailureIsReportedAndCanBeRetriedByInitialization() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        var attempts = 0
        val gate = ForegroundStart { if (++attempts == 1) throw IllegalStateException("fixture") }
        var problem: Exception? = null
        gate.arm(activity) { problem = it }
        assertNotNull(problem)
        gate.onForeground(activity)
        assertEquals(1, attempts)
        gate.arm(activity) { problem = it }
        assertNull(problem); assertEquals(2, attempts)
    }
}
