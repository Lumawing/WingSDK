package com.lumawing.sdk.core

import android.Manifest
import android.app.*
import android.net.ConnectivityManager
import android.os.Looper
import com.lumawing.sdk.api.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WingEngineTest {
    private lateinit var app: Application
    private lateinit var firebase: FakeProvider
    private lateinit var af: FakeProvider
    private lateinit var ads: FakeAds
    private lateinit var source: FakeSource
    private lateinit var engine: WingEngine
    @Before fun setup() {
        app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_NETWORK_STATE)
        firebase = FakeProvider("firebase"); af = FakeProvider("appsflyer"); ads = FakeAds(); source = FakeSource()
        engine = WingEngine(app, firebase, af, ads) { source }
    }
    @After fun close() { engine.shutdown() }
    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition() && System.nanoTime() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        shadowOf(Looper.getMainLooper()).idle(); assertTrue("Timed out waiting for the coordinator", condition())
    }
    private fun initialize(): WingInitReport {
        var result: WingInitReport? = null
        engine.initialize { result = it }; await { result != null }; return result!!
    }
    private fun foreground(): Activity = Robolectric.buildActivity(Activity::class.java)
        .create().get().also { engine.onActivityResumed(it) }
    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun callbacks() = shadowOf(app.getSystemService(ConnectivityManager::class.java)).networkCallbacks
    private fun offline() { source.failure = WingFailure(WingError(WingErrorCode.CONFIG_REQUEST_FAILED)) }

    @Test fun failureBeforeFirstActivityRecoversWithoutWaitingForPeriodicRefresh() {
        offline()
        assertEquals(WingInitState.FAILED, initialize().state)
        advance(10_000)
        assertEquals(1, source.requests.get())
        source.failure = null
        foreground()
        advance(2_000)
        await { engine.getStatus().state == WingInitState.READY }
        assertEquals(2, source.requests.get())
        assertTrue(callbacks().isEmpty())
    }
    @Test fun rateLimitRetriesAtDeadlineAndCannotBeBypassedByInitializeOrResume() {
        source.failure = RetryAfterFailure(60)
        val activity = foreground()
        assertEquals(WingErrorCode.CONFIG_RATE_LIMITED, initialize().errors.single().error)
        source.failure = null
        advance(2_000)
        engine.onActivityPaused(activity)
        advance(1_000)
        engine.onActivityResumed(activity)
        callbacks().single().onAvailable(ShadowNetwork.newInstance(123))
        assertEquals(WingInitState.FAILED, initialize().state)
        advance(56_900)
        assertEquals(1, source.requests.get())
        advance(500)
        await { engine.getStatus().state == WingInitState.READY }
        assertEquals(2, source.requests.get())
    }
    @Test fun rateLimitWithoutAnyOtherSignalStillRetriesAtDeadline() {
        source.failure = RetryAfterFailure(60)
        foreground()
        assertEquals(WingInitState.FAILED, initialize().state)
        source.failure = null
        advance(59_900)
        assertEquals(1, source.requests.get())
        advance(500)
        await { engine.getStatus().state == WingInitState.READY }
        assertEquals(2, source.requests.get())
    }
    @Test fun longRateLimitSurvivesPeriodicRefreshAndDoesNotRetryInBackground() {
        source.failure = RetryAfterFailure(360)
        val activity = foreground()
        assertEquals(WingInitState.FAILED, initialize().state)
        source.failure = null
        advance(305_000)
        engine.onActivityPaused(activity)
        advance(60_000)
        assertEquals(1, source.requests.get())
        engine.onActivityResumed(activity)
        advance(500)
        await { engine.getStatus().state == WingInitState.READY }
        assertEquals(2, source.requests.get())
    }
    @Test fun restoredNetworkAcceleratesBackoffAndDuplicateSignalsCoalesce() {
        offline()
        foreground()
        initialize()
        advance(1_500)
        await { source.fallbacks == 2 }
        source.failure = null
        val callback = callbacks().single()
        val network = ShadowNetwork.newInstance(321)
        repeat(3) { callback.onAvailable(network) }
        advance(1_500) // before the ordinary four-second second retry
        await { engine.getStatus().state == WingInitState.READY }
        assertTrue(callbacks().isEmpty())
        callback.onAvailable(ShadowNetwork.newInstance(322))
        advance(70_000)
        assertEquals(3, source.requests.get())
        assertEquals(listOf(1, 1, 1), listOf(firebase.starts, af.starts, ads.starts))
    }
    @Test fun cachedStartupResumesRecoveryOnlyInForegroundWithoutRestartingProviders() {
        offline()
        source.cached = true
        val activity = foreground()
        assertEquals(WingInitState.DEGRADED, initialize().state)
        val stale = callbacks().single()
        engine.onActivityPaused(activity)
        advance(600)
        assertTrue(callbacks().isEmpty())
        stale.onAvailable(ShadowNetwork.newInstance(123))
        advance(10_000)
        assertEquals(1, source.requests.get())
        source.failure = null
        engine.onActivityResumed(activity)
        advance(1_500)
        await { engine.getStatus().state == WingInitState.READY }
        assertEquals(2, source.requests.get())
        assertEquals(listOf(1, 1, 1), listOf(firebase.starts, af.starts, ads.starts))
    }
    @Test fun recoveryRetriesOnlyFailedModules() {
        af.failure = WingError(WingErrorCode.MODULE_INIT_FAILED, "appsflyer")
        ads.autoInitialize = false
        foreground()
        initialize()
        af.failure = null
        advance(1_500)
        await { af.starts == 2 }
        assertEquals(1, firebase.starts)
        assertEquals(1, ads.starts)
        ads.completions.single()(null)
        assertEquals(WingInitState.READY, engine.getStatus().state)
        assertTrue(callbacks().isEmpty())
    }
    private fun exhaustFastRetries() {
        offline()
        foreground()
        initialize()
        listOf(1L, 4L, 15L, 60L).forEachIndexed { index, seconds ->
            advance(seconds * 1_000 + 500)
            await { source.fallbacks == index + 2 }
        }
    }
    @Test fun repeatedFailuresStopFastRetriesAndShutdownDetachesNetworkObserver() {
        exhaustFastRetries()
        advance(100_000)
        assertEquals(5, source.requests.get())
        val stale = callbacks().single()
        engine.shutdown()
        assertTrue(callbacks().isEmpty())
        stale.onAvailable(ShadowNetwork.newInstance(123))
        advance(180_000)
        assertEquals(5, source.requests.get())
    }
    @Test fun lateNetworkRestorationAfterRetryBudgetStillRecoversOnce() {
        exhaustFastRetries()
        advance(61_000)
        source.failure = null
        val callback = callbacks().single()
        repeat(3) { callback.onAvailable(ShadowNetwork.newInstance(100 + it)) }
        advance(500)
        await { engine.getStatus().state == WingInitState.READY }
        assertEquals(6, source.requests.get())
        assertTrue(callbacks().isEmpty())
    }
    @Test fun noNetworkPermissionStillAllowsTimedRecovery() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_NETWORK_STATE)
        offline()
        foreground()
        initialize()
        assertTrue(callbacks().isEmpty())
        source.failure = null
        advance(1_500)
        await { engine.getStatus().state == WingInitState.READY }
        assertEquals(2, source.requests.get())
    }
    @Test fun healthyForegroundTransitionsDontTriggerExtraRequestsOrMonitoring() {
        val activity = foreground()
        initialize()
        repeat(3) {
            engine.onActivityPaused(activity)
            advance(1_000)
            engine.onActivityResumed(activity)
            advance(1_000)
        }
        assertEquals(1, source.requests.get())
        assertTrue(callbacks().isEmpty())
    }
    @Test fun retryableModuleRecoversUsingValidCacheWhenNetworkRemainsOffline() {
        source.cached = true
        offline()
        af.failure = WingError(WingErrorCode.MODULE_INIT_FAILED, "appsflyer")
        foreground()
        initialize()
        af.failure = null
        advance(1_500)
        await { engine.getStatus().modules["appsflyer"] == WingModuleState.READY }
        assertEquals(listOf(1, 2, 1), listOf(firebase.starts, af.starts, ads.starts))
        assertEquals(WingInitState.DEGRADED, engine.getStatus().state)
        assertFalse(source.fallbackOnMain)
        source.failure = null
        advance(5_000)
        await { engine.getStatus().state == WingInitState.READY }
        assertEquals(2, af.starts)
    }
    @Test fun timeoutReadsCacheOffMainAndLateResultCannotReplaceIt() {
        source.cached = true
        val gate = CountDownLatch(1)
        source.block = gate
        engine.initialize()
        await { source.requests.get() == 1 }
        advance(5_100)
        try {
            await { engine.getStatus().state == WingInitState.DEGRADED }
            assertEquals(WingErrorCode.CONFIG_TIMEOUT, engine.getStatus().errors.single().error)
            assertFalse(source.fallbackOnMain)
        } finally { gate.countDown() }
        assertEquals("cache", engine.getStatus().configSource)
    }
    @Test fun productMismatchDoesNotUseCacheOrRetryOnEveryResume() {
        source.cached = true
        source.failure = WingFailure(WingError(WingErrorCode.PRODUCT_ID_MISMATCH))
        val activity = foreground()
        initialize()
        advance(2_000)
        engine.onActivityPaused(activity)
        advance(1_000)
        engine.onActivityResumed(activity)
        advance(5_000)
        assertEquals(1, source.requests.get())
        assertTrue(callbacks().isEmpty())
        assertEquals(0, source.fallbacks)
        assertEquals(0, ads.starts)
    }
    @Test fun reentrantInitializeFromFailedStatusReceivesItsOwnOutcome() {
        offline()
        val results = mutableListOf<WingInitState>()
        var retried = false
        engine.addStatusListener { report ->
            if (!retried && report.state == WingInitState.FAILED) {
                retried = true
                source.failure = null
                engine.initialize { results.add(it.state) }
            }
        }
        engine.initialize { results.add(it.state) }
        await { engine.getStatus().state == WingInitState.READY }
        assertEquals(listOf(WingInitState.FAILED, WingInitState.READY), results)
        assertEquals(2, source.requests.get())
    }
    @Test fun publicStatusCannotChangeModuleReadinessOrDiagnostics() {
        foreground()
        val report = initialize()
        assertThrows(UnsupportedOperationException::class.java) {
            (report.modules as MutableMap<String, WingModuleState>).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (report.errors as MutableList<WingError>).add(WingError(WingErrorCode.INIT_TIMEOUT))
        }
        assertTrue(engine.createAd(WingAdType.REWARDED, null).getAvailability().ready)
        assertTrue(engine.getStatus().errors.isEmpty())
    }
    @Test fun replacementSlotIsPreloadedAfterCloseWithoutAnotherResumeOrPoll() {
        val activity = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        engine.onActivityResumed(activity)
        initialize()
        engine.createAd(WingAdType.REWARDED, null).show(activity, object : WingAdListener {})
        val display = ads.instances.single().showListener!!
        display.onShown()
        source.config = source.config.copy(digest = "next", placements = listOf(WingAdPlacement("new", WingAdType.REWARDED, "next")))
        WingEngine::class.java.getDeclaredField("lastRefresh").apply { isAccessible = true }.setLong(engine, 0)
        WingEngine::class.java.getDeclaredMethod("refreshConfig").apply { isAccessible = true }.invoke(engine)
        await { engine.getStatus().configDigest == "next" }
        assertEquals(1, ads.creates)
        display.onClosed()
        advance(10)
        assertEquals(2, ads.creates)
        assertTrue(engine.createAd(WingAdType.REWARDED, null).getAvailability().ready)
        assertEquals(1, ads.instances.first().closes)
    }
    @Test fun debugConfigUsesAcceptedSnapshotAndRequiresDebug() {
        engine.setDebug(true)
        assertNull(engine.getDebugConfig())
        initialize()
        val config = engine.getDebugConfig()!!
        assertEquals("remote", config.source)
        assertEquals("{}", config.rawJson)
        assertEquals(engine.getStatus().configDigest, config.digest)
        assertTrue(config.fetchedAt > 0)
        engine.setDebug(false)
        assertNull(engine.getDebugConfig())
    }
    @Test fun debugConfigRemainsUnavailableWhenConfigurationIsRejected() {
        engine.setDebug(true)
        source.failure = WingFailure(WingError(WingErrorCode.PRODUCT_ID_MISMATCH))
        initialize()
        assertNull(engine.getDebugConfig())
    }
    @Test fun synchronousProvidersStillCompleteExactlyOnceAfterAllThree() {
        val reports = mutableListOf<WingInitReport>()
        val states = mutableListOf<WingInitState>()
        engine.addStatusListener { states += it.state }
        engine.initialize(reports::add); await { reports.isNotEmpty() }
        assertEquals(1, reports.size); assertEquals(WingInitState.READY, reports.single().state)
        assertEquals(setOf(WingModuleState.READY), reports.single().modules.values.toSet())
        assertEquals(1, firebase.starts); assertEquals(1, af.starts); assertEquals(1, ads.starts)
        assertEquals(1, states.count { it == WingInitState.READY })
    }
    @Test fun validConfigurationAutomaticallyStartsAllProvidersOnce() {
        val states = mutableListOf<WingInitState>()
        engine.addStatusListener { states += it.state }
        initialize(); engine.initialize()
        assertEquals(1, states.count { it == WingInitState.READY })
        assertEquals(1, firebase.starts); assertEquals(1, af.starts); assertEquals(1, ads.starts)
        assertFalse(states.contains(WingInitState.WAITING_CONSENT))
    }

    @Test fun initializationWithoutCallbackAllowsLateModuleSuccessAndSharesTheRequest() {
        ads.autoInitialize = false
        engine.initialize()
        await { engine.getStatus().modules["topon"] == WingModuleState.INITIALIZING }
        val reports = mutableListOf<WingInitReport>()
        engine.initialize(reports::add)
        assertEquals(WingInitState.INITIALIZING, reports.single().state)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        assertEquals(WingModuleState.INITIALIZING, engine.getStatus().modules["topon"])
        assertTrue(engine.getStatus().errors.isEmpty())
        assertEquals(1, source.requests.get()); assertEquals(1, ads.starts)
        ads.completions.single()(null)
        assertEquals(WingInitState.READY, engine.getStatus().state)
        assertEquals(1, reports.size) // Subsequent results use status subscriptions.
    }
    @Test fun readyAdsCanLoadAndShowWhileAttributionIsStillStarting() {
        af.autoInitialize = false
        assertEquals(WingInitState.INITIALIZING, initialize().state)
        assertEquals(WingModuleState.READY, engine.getStatus().modules["topon"])
        val activity = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        val ad = engine.createAd(WingAdType.REWARDED, null)
        var loaded = 0
        ad.load(activity, object : WingAdListener { override fun onLoaded() { loaded++ } })
        ad.show(activity, object : WingAdListener {})
        assertEquals(1, loaded); assertEquals(1, ads.instances.single().shows)
        af.completions.single()(null)
        assertEquals(WingInitState.READY, engine.getStatus().state)
    }
    @Test fun anExplicitFailureIsObservableWithoutWaitingForOtherModules() {
        af.failure = WingError(WingErrorCode.MODULE_INIT_FAILED, "appsflyer")
        ads.autoInitialize = false
        val reports = mutableListOf<WingInitReport>()
        engine.addStatusListener(reports::add)
        val first = initialize()
        assertEquals(WingModuleState.FAILED, first.modules["appsflyer"])
        assertEquals(WingModuleState.INITIALIZING, first.modules["topon"])
        assertEquals(WingErrorCode.MODULE_INIT_FAILED, first.errors.single().error)
        assertTrue(reports.any { it.errors.any { e -> e.error == WingErrorCode.MODULE_INIT_FAILED } })
        ads.completions.single()(null)
        assertEquals(WingInitState.DEGRADED, engine.getStatus().state)
    }
    @Test fun repeatingInitializeDoesNotRestartAnyPendingProvider() {
        af.autoInitialize = false; ads.autoInitialize = false
        initialize(); engine.initialize()
        assertEquals(1, af.starts); assertEquals(1, ads.starts)
        af.completions.single()(null); ads.completions.single()(null)
        assertEquals(WingInitState.READY, engine.getStatus().state)
    }

    @Test fun aStoppedEngineIgnoresPendingModuleCallbacks() {
        ads.autoInitialize = false
        initialize()
        val stale = ads.completions.single()
        val report = engine.getStatus()
        engine.shutdown()
        stale(null)
        assertEquals(report, engine.getStatus())
    }

    @Test fun configurationErrorsReachStatusListenersWithoutAnInitializationCallback() {
        source.failure = WingFailure(WingError(WingErrorCode.PRODUCT_ID_MISMATCH))
        val reports = mutableListOf<WingInitReport>()
        engine.addStatusListener(reports::add)
        engine.initialize()
        await { reports.any { it.state == WingInitState.FAILED } }
        assertEquals(WingErrorCode.PRODUCT_ID_MISMATCH, reports.last().errors.single().error)
        assertEquals(0, firebase.starts + af.starts + ads.starts)
    }
    @Test fun providersDoNotStartUntilConfigurationValidationFinishes() {
        source.block = CountDownLatch(1)
        engine.initialize()
        await { source.requests.get() == 1 }
        assertEquals(0, firebase.starts + af.starts + ads.starts)
        source.block!!.countDown()
        await { engine.getStatus().state == WingInitState.READY }
        assertEquals(3, firebase.starts + af.starts + ads.starts)
    }

    @Test fun moduleFailureDegradesOnlyThatCapability() {
        af.failure = WingError(WingErrorCode.MODULE_INIT_FAILED, "appsflyer")
        val report = initialize()
        assertEquals(WingInitState.DEGRADED, report.state)
        assertEquals(WingModuleState.READY, report.modules["topon"])
        assertEquals(WingModuleState.READY, report.modules["firebase"])
        assertEquals(WingModuleState.FAILED, report.modules["appsflyer"])
    }
    @Test fun absentFormatReturnsMainThreadErrorWithoutTouchingVendor() {
        initialize()
        val ad = engine.createAd(WingAdType.APP_OPEN, null)
        assertFalse(ad.getAvailability().configured)
        var reportedError: WingError? = null
        ad.load(Robolectric.buildActivity(Activity::class.java).get(), object : WingAdListener {
            override fun onError(error: WingError) { assertSame(Looper.getMainLooper(), Looper.myLooper()); reportedError = error }
        })
        assertEquals(WingErrorCode.AD_TYPE_NOT_CONFIGURED, reportedError?.error); assertEquals(0, ads.creates)
    }
    @Test fun concurrentInitializeCallsShareOneConfigurationRequest() {
        source.block = CountDownLatch(1)
        var completed = 0
        engine.initialize { completed++ }; engine.initialize { completed++ }
        await { source.requests.get() == 1 }; assertEquals(0, completed)
        source.block!!.countDown(); await { completed == 2 }
        assertEquals(1, source.requests.get()); assertEquals(1, ads.starts)
    }
    @Test fun wrongProductNeverFallsBackToAValidCachedProduct() {
        source.failure = WingFailure(WingError(WingErrorCode.PRODUCT_ID_MISMATCH))
        source.cached = true
        val report = initialize()
        assertEquals(WingInitState.FAILED, report.state)
        assertEquals(WingErrorCode.PRODUCT_ID_MISMATCH, report.errors.single().error)
        assertEquals(0, source.fallbacks); assertEquals(0, ads.starts)
    }
    @Test fun networkFailureCanUseValidSnapshotWithVisibleDegradedStatus() {
        source.failure = WingFailure(WingError(WingErrorCode.CONFIG_REQUEST_FAILED)); source.cached = true
        val report = initialize()
        assertEquals(WingInitState.DEGRADED, report.state); assertEquals("cache", report.configSource)
        assertEquals(1, source.fallbacks); assertEquals(1, ads.starts)
    }
    @Test fun attributionNeedsNoHostGrantAndLateCallbacksRespectShutdown() {
        var count = 0
        engine.addAttributionListener(object : WingAttributionListener { override fun onChanged(result: WingAttributionResult) { count++; throw IllegalArgumentException("fake CP callback") } })
        initialize()
        af.result(WingAttributionResult(WingAttributionStatus.ORGANIC))
        assertEquals(WingAttributionStatus.ORGANIC, engine.getAttribution().status)
        af.result(WingAttributionResult(WingAttributionStatus.ORGANIC))
        assertEquals(2, count)
        engine.shutdown()
        af.result(WingAttributionResult(WingAttributionStatus.NON_ORGANIC))
        assertEquals(WingAttributionStatus.ORGANIC, engine.getAttribution().status)
        assertEquals(2, count)
    }
    @Test fun attributionCorrectionUpdatesListenersButRepeatedValuesOnlyAdvanceFreshness() {
        val changes = mutableListOf<WingAttributionResult>()
        engine.addAttributionListener(object : WingAttributionListener {
            override fun onChanged(result: WingAttributionResult) { changes += result }
        })
        initialize()
        val organic = WingAttributionResult(WingAttributionStatus.ORGANIC, source = "cache", timestamp = 1)
        af.result(organic)
        af.result(organic.copy(source = "provider", timestamp = 10))
        assertEquals(2, changes.size)
        assertEquals("provider", engine.getAttribution().source)
        val corrected = organic.copy(status = WingAttributionStatus.NON_ORGANIC, mediaSource = "test", source = "provider", timestamp = 11)
        af.result(corrected)
        af.result(organic.copy(timestamp = 100))
        af.result(organic.copy(source = "provider", timestamp = 9))
        assertEquals(corrected, engine.getAttribution())
        assertEquals(3, changes.size)
    }
    @Test fun configCompletingAfterFirstResumePassesThatActivityToAttribution() {
        val controller = Robolectric.buildActivity(Activity::class.java).create().start().resume()
        initialize()
        assertSame(controller.get(), af.initialActivity)
        controller.pause().stop().destroy()
    }
    @Test fun configCompletingAfterPauseDoesNotPassAStaleActivity() {
        val controller = Robolectric.buildActivity(Activity::class.java).create().start().resume().pause()
        initialize()
        assertNull(af.initialActivity)
        controller.stop().destroy()
    }
    @Test fun preflightRetryRunsWithoutAnotherAdOrConfigurationRefresh() {
        initialize()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        engine.createAd(WingAdType.REWARDED, null).load(activity, object : WingAdListener {})
        af.rejectFirstSubmit = true
        ads.paid!!(TestFixtures.paid("retry-without-new-ad", "0.006"))
        await { af.submitAttempts.get() == 1 && firebase.submitted.size == 1 }
        // The persisted eligibility deadline uses wall time; the Handler uses Android uptime.
        Thread.sleep(1_100)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        await { af.submitted.size == 1 }
        assertEquals(2, af.submitAttempts.get())
        assertEquals(1, source.requests.get())
    }
    @Test fun paidRevenueReachesBothTargetsWithoutAnyHostGrant() {
        initialize()
        val ad = engine.createAd(WingAdType.REWARDED, null)
        ad.load(Robolectric.buildActivity(Activity::class.java).get(), object : WingAdListener {})
        ads.paid!!(TestFixtures.paid("automatic-targets", "0.02"))
        await { firebase.submitted.size == 2 && af.submitted.size == 2 }
        assertEquals(setOf("ad_impression", "ad_impression_001"), firebase.submitted.map { it.name }.toSet())
        assertTrue(af.submitted.all { it.amount.compareTo("0.016".toBigDecimal()) == 0 })
        assertEquals(af.submitted, firebase.submitted)
    }
    @Test fun pendingAttributionDoesNotBlockFirebaseRevenueAndDrainsWhenReady() {
        af.autoInitialize = false
        initialize()
        engine.createAd(WingAdType.REWARDED, null).load(Robolectric.buildActivity(Activity::class.java).get(), object : WingAdListener {})
        ads.paid!!(TestFixtures.paid("delayed-attribution-target", "0.02"))
        await { firebase.submitted.size == 2 }
        assertTrue(af.submitted.isEmpty())
        af.completions.single()(null)
        await { af.submitted.size == 2 }
        assertEquals(WingInitState.READY, engine.getStatus().state)
        assertEquals(af.submitted, firebase.submitted)
    }

    @Test fun attributionChangesSelectRulesAtReceiptBeforeStorageRuns() {
        source.config = TestFixtures.config.copy(
            policy = RevenuePolicy("1.5".toBigDecimal(), "20".toBigDecimal()),
            revenueRules = RevenueRules.parse(com.google.gson.JsonParser.parseString("""{
                "kwaiforbusiness_int":{"af_revenue_deduction_percent":50,"af_ecpm_threshold":5.5},
                "organic":{"af_revenue_deduction_percent":0,"af_ecpm_threshold":0}
            }""")))
        initialize()
        engine.createAd(WingAdType.REWARDED, null).load(Robolectric.buildActivity(Activity::class.java).get(), object : WingAdListener {})
        val started = CountDownLatch(1); val release = CountDownLatch(1)
        storageExecutor().execute { started.countDown(); release.await(5, TimeUnit.SECONDS) }
        assertTrue(started.await(3, TimeUnit.SECONDS))
        try {
            ads.paid!!(TestFixtures.paid("unknown", "0.005"))
            af.result(WingAttributionResult(WingAttributionStatus.NON_ORGANIC, "kwaiforbusiness_int"))
            ads.paid!!(TestFixtures.paid("channel-filtered", "0.005"))
            ads.paid!!(TestFixtures.paid("channel", "0.006"))
            af.result(WingAttributionResult(WingAttributionStatus.ORGANIC))
            ads.paid!!(TestFixtures.paid("organic", "0.005"))
            // A repeated paid callback cannot use a later attribution to change the first decision.
            ads.paid!!(TestFixtures.paid("channel-filtered", "0.005"))
        } finally { release.countDown() }
        await { firebase.submitted.size == 4 && af.submitted.size == 4 }
        assertEquals(listOf("0.004", "0.003", "0.005", "0.012"), firebase.submitted.map { it.amount.stripTrailingZeros().toPlainString() })
        assertEquals(af.submitted, firebase.submitted)
    }

    @Test fun refreshedRulesPreservePendingEventsAndNetBalanceUntilProvidersAreReady() {
        firebase.autoInitialize = false; af.autoInitialize = false
        initialize()
        engine.createAd(WingAdType.REWARDED, null).load(Robolectric.buildActivity(Activity::class.java).get(), object : WingAdListener {})
        af.result(WingAttributionResult(WingAttributionStatus.NON_ORGANIC, "future-channel"))
        ads.paid!!(TestFixtures.paid("old-config", "0.006"))
        storageExecutor().submit {}.get(3, TimeUnit.SECONDS)
        source.config = source.config.copy(digest = "refreshed", revenueRules = RevenueRules.parse(com.google.gson.JsonParser.parseString("""{
            "future-channel":{"af_revenue_deduction_percent":50,"af_ecpm_threshold":0}
        }""")))
        // Bypass only the real-time refresh interval; run the normal lifecycle/config path.
        WingEngine::class.java.getDeclaredField("lastRefresh").apply { isAccessible = true }.setLong(engine, 0)
        engine.onActivityResumed(Robolectric.buildActivity(Activity::class.java).get())
        await { engine.getStatus().configDigest == "refreshed" }
        ads.paid!!(TestFixtures.paid("new-config-1", "0.006"))
        ads.paid!!(TestFixtures.paid("new-config-2", "0.006"))
        assertTrue(firebase.submitted.isEmpty()); assertTrue(af.submitted.isEmpty())
        firebase.completions.single()(null); af.completions.single()(null)
        await { firebase.submitted.size == 4 && af.submitted.size == 4 }
        assertEquals(listOf("0.0048", "0.003", "0.003", "0.0108"), firebase.submitted.map { it.amount.stripTrailingZeros().toPlainString() })
        assertEquals(af.submitted, firebase.submitted)
        assertEquals(1, firebase.starts); assertEquals(1, af.starts); assertEquals(1, ads.starts)
    }

    @Test fun invalidOptionalRulesReportDiagnosticWithoutFailingInitialization() {
        source.config = source.config.copy(revenueRules = RevenueRules.parse(com.google.gson.JsonParser.parseString("""{"bad":{}}""")))
        org.robolectric.shadows.ShadowLog.clear()
        assertEquals(WingInitState.READY, initialize().state)
        assertTrue(engine.getStatus().errors.isEmpty())
        assertTrue(org.robolectric.shadows.ShadowLog.getLogsForTag("WingSDK").any { it.msg == "WING-1013" })
    }

    private fun storageExecutor() = WingEngine::class.java.getDeclaredField("io").apply { isAccessible = true }
        .get(engine) as java.util.concurrent.ExecutorService

    @Test fun repeatedShowAndSecondFullscreenCannotBypassTheMutex() {
        initialize()
        val activity = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        val first = engine.createAd(WingAdType.REWARDED, null)
        val second = engine.createAd(WingAdType.REWARDED, null)
        first.load(activity, object : WingAdListener {}); second.load(activity, object : WingAdListener {})
        val errors = mutableListOf<WingError>()
        val callback = object : WingAdListener { override fun onError(error: WingError) { errors += error } }
        first.show(activity, callback); first.show(activity, callback); second.show(activity, callback)
        assertEquals(listOf(WingErrorCode.AD_ALREADY_SHOWING, WingErrorCode.AD_ALREADY_SHOWING), errors.map { it.error })
        assertEquals(1, ads.instances.single().shows)
        assertEquals(1, ads.creates)
        ads.instances[0].showListener!!.onClosed()
        second.show(activity, callback); assertEquals(2, ads.instances.single().shows)
    }
    @Test fun duplicateRewardsAndCallbacksAfterCloseAreIgnored() {
        initialize()
        val activity = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        val ad = engine.createAd(WingAdType.REWARDED, null)
        var rewards = 0
        ad.load(activity, object : WingAdListener {})
        ad.show(activity, object : WingAdListener { override fun onReward() { rewards++ } })
        val callback = ads.instances.single().showListener!!
        callback.onReward(); callback.onReward(); callback.onClosed(); callback.onReward()
        assertEquals(1, rewards); assertEquals(0, ads.instances.single().closes)
    }
    @Test fun anAdActivityCannotTriggerNewPreloadsDuringFullscreenDisplay() {
        initialize()
        val activity = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        val ad = engine.createAd(WingAdType.REWARDED, null)
        ad.load(activity, object : WingAdListener {})
        ad.show(activity, object : WingAdListener {})
        val adActivity = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        engine.onActivityResumed(adActivity)
        assertEquals(1, ads.instances.size)
    }
    @Test fun rejectedVendorShowDoesNotLeaveTheFullscreenMutexLocked() {
        initialize()
        val activity = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        val ad = engine.createAd(WingAdType.REWARDED, null)
        ad.load(activity, object : WingAdListener {})
        val vendor = ads.instances.single()
        vendor.showFailure = WingErrorCode.AD_NOT_READY
        val errors = mutableListOf<WingError>()
        val callback = object : WingAdListener { override fun onError(error: WingError) { errors += error } }
        ad.show(activity, callback)
        vendor.showFailure = null
        ad.show(activity, callback)
        assertEquals(listOf(WingErrorCode.AD_NOT_READY), errors.map { it.error })
        assertEquals(1, vendor.shows)
    }
    @Test fun canceledLoadReturnsOnceAndIgnoresLateVendorSuccess() {
        initialize(); ads.autoLoad = false
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val ad = engine.createAd(WingAdType.REWARDED, null)
        var loaded = 0; val errors = mutableListOf<WingError>()
        ad.load(activity, object : WingAdListener {
            override fun onLoaded() { loaded++ }
            override fun onError(error: WingError) { errors += error }
        })
        val callback = ads.instances.single().loadListener!!
        ad.close(); callback.onLoaded(); callback.onError(WingError(WingErrorCode.AD_LOAD_FAILED))
        assertEquals(0, loaded); assertEquals(listOf(WingErrorCode.AD_REQUEST_CANCELED), errors.map { it.error })
    }
    @Test fun aColdMediatedLoadCanSucceedAfterTheOldTenSecondDeadline() {
        initialize(); ads.autoLoad = false
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val ad = engine.createAd(WingAdType.REWARDED, null)
        var loaded = 0; val errors = mutableListOf<WingError>()
        ad.load(activity, object : WingAdListener {
            override fun onLoaded() { loaded++ }
            override fun onError(error: WingError) { errors += error }
        })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
        assertTrue(errors.isEmpty())
        ads.instances.single().loadListener!!.onLoaded()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20))
        assertEquals(1, loaded); assertTrue(errors.isEmpty())
    }
    @Test fun anUnfilledRequestStillTimesOutOnceAtThirtySeconds() {
        initialize(); ads.autoLoad = false
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val ad = engine.createAd(WingAdType.REWARDED, null)
        val errors = mutableListOf<WingError>()
        ad.load(activity, object : WingAdListener { override fun onError(error: WingError) { errors += error } })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(29))
        assertTrue(errors.isEmpty())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals(listOf(WingErrorCode.AD_LOAD_TIMEOUT), errors.map { it.error })
        ads.instances.single().loadListener!!.onLoaded()
        assertEquals(1, errors.size)
    }
    @Test fun disablingDebugLeavesOnlyTheStableErrorCodeInWingLog() {
        initialize()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        engine.createAd(WingAdType.APP_OPEN, null).load(activity, object : WingAdListener {})
        val messages = org.robolectric.shadows.ShadowLog.getLogsForTag("WingSDK")
        assertTrue(messages.isNotEmpty())
        assertTrue(messages.all { it.msg.matches(Regex("WING-[0-9]{4}")) && it.throwable == null })
    }
    @Test fun debugSplitsFullReportsButTurningItOffKeepsOnlyCodes() {
        initialize()
        engine.setDebug(true)
        org.robolectric.shadows.ShadowLog.clear()
        val details = "network=AdMob platform_code=3 message=No fill " + "详细原因".repeat(1800) + " tail_code=204 apiKey=private-key"
        engine.diagnose(WingError(WingErrorCode.AD_NO_FILL, "topon", "load", details = details))
        val detailed = org.robolectric.shadows.ShadowLog.getLogsForTag("WingSDK")
        assertTrue(detailed.size > 1)
        assertTrue(detailed.joinToString { it.msg }.contains("tail_code=204"))
        assertFalse(detailed.joinToString { it.msg }.contains("private-key"))
        engine.setDebug(false)
        org.robolectric.shadows.ShadowLog.clear()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        engine.diagnose(WingError(WingErrorCode.AD_NO_FILL, details = details))
        val quiet = org.robolectric.shadows.ShadowLog.getLogsForTag("WingSDK")
        assertTrue(quiet.isNotEmpty())
        assertTrue(quiet.all { it.msg == "WING-3008" && it.throwable == null })
    }
    class FocusedActivity : Activity() { override fun hasWindowFocus() = true }
    private class FakeSource : ConfigSource {
        val requests = AtomicInteger(); @Volatile var fallbacks = 0; @Volatile var failure: Exception? = null
        @Volatile var fallbackOnMain = false
        @Volatile var config = TestFixtures.config
        var cached = false; var block: CountDownLatch? = null
        override fun fetch(): ConfigSnapshot {
            requests.incrementAndGet(); block?.await(3, TimeUnit.SECONDS); failure?.let { throw it }
            return ConfigSnapshot(config, "{}", System.currentTimeMillis(), "remote")
        }
        override fun fallback(): ConfigSnapshot? {
            fallbackOnMain = Looper.myLooper() == Looper.getMainLooper()
            fallbacks++
            return if (cached) ConfigSnapshot(config, "{}", System.currentTimeMillis(), "cache") else null
        }
        override fun save(snapshot: ConfigSnapshot) = Unit
    }
    private class FakeProvider(override val id: String) : AttributionProvider {
        var initialActivity: Activity? = null
        override fun initialize(application: Application, config: WingConfig, debug: Boolean, activity: Activity?, complete: (WingError?) -> Unit) {
            initialActivity = activity
            initialize(application, config, debug, complete)
        }
        var autoInitialize = true; val completions = mutableListOf<(WingError?) -> Unit>()
        var starts = 0; var failure: WingError? = null; var result: (WingAttributionResult) -> Unit = {}
        override fun observe(onResult: (WingAttributionResult) -> Unit, onError: (WingError) -> Unit) { result = onResult }
        override fun initialize(application: Application, config: WingConfig, debug: Boolean, complete: (WingError?) -> Unit) { starts++; if (autoInitialize) complete(failure) else completions.add(complete) }
        override fun setDebug(enabled: Boolean) = Unit
        override fun setUserId(userId: String?) = Unit
        val submitted = java.util.concurrent.CopyOnWriteArrayList<RevenueEvent>()
        @Volatile var rejectFirstSubmit = false
        val submitAttempts = AtomicInteger()
        override fun submit(event: RevenueEvent) {
            if (submitAttempts.incrementAndGet() == 1 && rejectFirstSubmit) throw RevenueNotSubmittedException()
            submitted.add(event)
        }
    }
    private class FakeAds : AdsProvider {
        var starts = 0; var creates = 0; var autoLoad = true
        var autoInitialize = true; val completions = mutableListOf<(WingError?) -> Unit>()
        val instances = mutableListOf<FakeAd>()
        var paid: ((PaidImpression) -> Unit)? = null
        override fun initialize(application: Application, config: WingConfig, debug: Boolean, complete: (WingError?) -> Unit) { starts++; if (autoInitialize) complete(null) else completions.add(complete) }
        override fun setDebug(enabled: Boolean) = Unit
        override fun create(placement: WingAdPlacement, onPaid: (PaidImpression) -> Unit): WingAd {
            creates++; paid = onPaid; return FakeAd(autoLoad).also(instances::add)
        }
    }
    private class FakeAd(val autoLoad: Boolean) : WingAd {
        var shows = 0; var closes = 0; var ready = false
        var showFailure: WingErrorCode? = null
        var showListener: WingAdListener? = null; var loadListener: WingAdListener? = null
        override fun load(activity: Activity, listener: WingAdListener) {
            loadListener = listener
            if (autoLoad) { ready = true; listener.onLoaded() }
        }
        override fun getAvailability() = WingAdAvailability(true, ready, null)
        override fun show(activity: Activity, container: android.view.ViewGroup?, listener: WingAdListener) {
            showFailure?.let { fail(it, "fixture") }
            shows++; showListener = listener
        }
        override fun close() { closes++ }
    }
}
