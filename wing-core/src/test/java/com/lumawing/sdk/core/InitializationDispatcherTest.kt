package com.lumawing.sdk.core

import android.app.Application
import android.os.Looper
import com.lumawing.sdk.api.WingError
import com.lumawing.sdk.api.WingErrorCode
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class InitializationDispatcherTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test fun platformProcessLookupDistinguishesTheHostFromItsService() {
        app.applicationInfo.processName = app.packageName
        org.robolectric.shadows.ShadowApplication.setProcessName(app.packageName)
        var starts = 0
        val dispatcher = InitializationDispatcher()
        dispatcher.dispatch(app, { fail(it.code) }) { starts++ }
        org.robolectric.shadows.ShadowApplication.setProcessName("${app.packageName}:service")
        val errors = mutableListOf<WingError>()
        dispatcher.dispatch(app, errors::add) { starts++ }
        assertEquals(1, starts)
        assertEquals(WingErrorCode.INIT_NOT_MAIN_PROCESS, errors.single().error)
    }

    @Test fun mainProcessStartsOnTheMainThread() {
        app.applicationInfo.processName = app.packageName
        var starts = 0
        InitializationDispatcher { app.packageName }.dispatch(app, { fail(it.code) }) {
            assertSame(Looper.getMainLooper(), Looper.myLooper())
            starts++
        }
        assertEquals(1, starts)
    }

    @Test fun backgroundCallerDefersProviderConstructionToMainThread() {
        app.applicationInfo.processName = app.packageName
        var starts = 0
        val dispatcher = InitializationDispatcher { app.packageName }
        Thread {
            dispatcher.dispatch(app, { fail(it.code) }) {
                assertSame(Looper.getMainLooper(), Looper.myLooper())
                starts++
            }
        }.also { it.start(); it.join() }
        assertEquals(0, starts)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, starts)
    }

    @Test fun secondaryProcessDoesNotConstructAnyProviders() {
        app.applicationInfo.processName = app.packageName
        val errors = mutableListOf<WingError>()
        InitializationDispatcher { "${app.packageName}:ads" }.dispatch(app, errors::add) {
            fail("A secondary process must not create the SDK")
        }
        assertEquals(WingErrorCode.INIT_NOT_MAIN_PROCESS, errors.single().error)
        assertFalse(errors.single().retryable)
    }

    @Test fun customApplicationProcessIsRecognizedAsMain() {
        app.applicationInfo.processName = "${app.packageName}:host"
        var started = false
        InitializationDispatcher { app.applicationInfo.processName }.dispatch(app, { fail(it.code) }) { started = true }
        assertTrue(started)
    }

    @Test fun unavailableProcessIdentityReportsAnErrorWithoutStarting() {
        val errors = mutableListOf<WingError>()
        InitializationDispatcher { null }.dispatch(app, errors::add) { fail("Unknown process must not initialize") }
        assertEquals(WingErrorCode.INIT_PROCESS_UNAVAILABLE, errors.single().error)
        assertTrue(errors.single().retryable)
    }

    @Test fun processLookupFailureIsReportedOnMainWithoutCrashing() {
        val errors = mutableListOf<WingError>()
        val dispatcher = InitializationDispatcher { throw SecurityException("Unavailable") }
        Thread {
            dispatcher.dispatch(app, {
                assertSame(Looper.getMainLooper(), Looper.myLooper())
                errors.add(it)
            }) { fail("Failed lookup must not initialize") }
        }.also { it.start(); it.join() }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(WingErrorCode.INIT_PROCESS_UNAVAILABLE, errors.single().error)
    }
}
