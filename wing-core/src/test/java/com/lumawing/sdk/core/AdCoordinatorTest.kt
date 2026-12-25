package com.lumawing.sdk.core

import android.app.Activity
import android.app.Application
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import com.lumawing.sdk.api.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AdCoordinatorTest {
    private val reward = TestFixtures.config.placements.single()
    private val inter = WingAdPlacement("interstitial", WingAdType.INTERSTITIAL, "fixture")
    private val splash = WingAdPlacement("splash", WingAdType.APP_OPEN, "fixture")
    private var config = TestFixtures.config.copy(placements = listOf(reward, inter, splash))
    private var moduleReady = true
    private lateinit var coordinator: AdCoordinator
    private lateinit var vendor: Vendor
    private lateinit var activity: Activity
    private val diagnostics = mutableListOf<WingError>()
    @Before fun setup() {
        vendor = Vendor()
        coordinator = AdCoordinator(vendor, { config }, { moduleReady }, {}, diagnostics::add, {})
        activity = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
    }
    @After fun cleanup() { coordinator.shutdown() }
    private fun handle(type: WingAdType = WingAdType.REWARDED) = coordinator.create(type, null)
    private fun filled(type: WingAdType = WingAdType.REWARDED): WingAd = handle(type).also {
        it.load(activity, Events()); vendor.ads.last().fill()
    }
    private fun simulateLastHandleCollected() {
        // WeakHashMap can report one entry while its iterator already sees no live key.
        val stale = object : AbstractSet<WingAd>() {
            override val size = 1
            override fun iterator() = emptyList<WingAd>().iterator()
        }
        AdCoordinator::class.java.getDeclaredField("handles").apply {
            isAccessible = true
            set(coordinator, stale)
        }
    }
    @Test fun activityCleanupToleratesCollectedLastHandle() {
        simulateLastHandleCollected()
        coordinator.activityDestroyed(activity)
    }
    @Test fun shutdownToleratesCollectedLastHandleAndDisposesCache() {
        coordinator.preload(activity)
        simulateLastHandleCollected()
        coordinator.shutdown()
        assertEquals(listOf(1, 1), vendor.ads.map { it.closes })
    }
    @Test fun cleanupClosesOnlyHandlesDisplayedByDestroyedActivity() {
        val other = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        val ads = List(3) { index ->
            val ad = filled(WingAdType.INTERSTITIAL)
            ad.show(if (index == 1) other else activity, Events())
            vendor.ads.single().showListener!!.onClosed()
            ad
        }
        coordinator.activityDestroyed(activity)
        vendor.ads.single().fill()
        assertEquals(WingErrorCode.AD_REQUEST_CANCELED, ads[0].getAvailability().error?.error)
        assertTrue(ads[1].getAvailability().ready)
        assertEquals(WingErrorCode.AD_REQUEST_CANCELED, ads[2].getAvailability().error?.error)
        assertEquals(0, vendor.ads.single().closes)
        coordinator.shutdown()
        assertEquals(1, vendor.ads.single().closes)
    }
    @Test fun directShowValidationReportsTheAttemptedTypeAndPlacementBeforeBinding() {
        for (placement in config.placements) {
            var callback: WingError? = null
            handle(placement.type).show(activity, object : WingAdListener {
                override fun onError(error: WingError) { callback = error }
            })
            val problem = diagnostics.last()
            assertEquals(WingErrorCode.AD_NOT_READY, problem.error)
            assertEquals("validate", problem.stage)
            assertEquals(problem, callback)
            assertTrue(problem.details!!.contains("type=${placement.type.wireName} operation=show"))
            assertTrue(problem.details!!.contains("placement_ref=${DebugDiagnostics.reference(placement.id)}"))
            assertTrue(problem.details!!.contains("placement_suffix=${DebugDiagnostics.suffix(placement.id)}"))
        }
        assertTrue(vendor.ads.isEmpty()) // Diagnostics must not start loading or consume a cache.
    }
    @Test fun missingAndAmbiguousPlacementsDoNotReportAnotherSlotsIdentity() {
        config = config.copy(placements = listOf(reward, reward.copy(id = "second-reward")))
        handle(WingAdType.APP_OPEN).load(activity, Events())
        assertEquals(WingErrorCode.AD_TYPE_NOT_CONFIGURED, diagnostics.last().error)
        assertTrue(diagnostics.last().details!!.contains("type=app_open operation=load placement_ref=unresolved"))
        handle().show(activity, Events())
        assertEquals(WingErrorCode.AD_PLACEMENT_AMBIGUOUS, diagnostics.last().error)
        assertTrue(diagnostics.last().details!!.contains("type=rewarded operation=show placement_ref=unresolved"))
    }
    @Test fun readinessQueryIncludesContextWithoutEmittingALog() {
        val state = handle(WingAdType.INTERSTITIAL).getAvailability()
        assertEquals(WingErrorCode.AD_NOT_READY, state.error?.error)
        assertTrue(state.error!!.details!!.contains("type=interstitial operation=availability"))
        assertTrue(diagnostics.isEmpty())
    }
    @Test fun sceneArrivalCountsDisplayAttemptsIncludingCacheMissButNeverQueriesOrLoads() {
        val ad = handle(); val events = Events()
        ad.getAvailability(); ad.load(activity, events); ad.getAvailability()
        assertTrue(vendor.arrivals.isEmpty())
        ad.show(activity, events)
        assertEquals(listOf(reward), vendor.arrivals)
        assertEquals(listOf(WingErrorCode.AD_NOT_READY), events.errors)
        vendor.ads.single().fill(); ad.show(activity, events)
        assertEquals(2, vendor.arrivals.size)
        ad.show(activity, events) // Active fullscreen is not a new arrival.
        assertEquals(2, vendor.arrivals.size)
    }
    @Test fun sceneFailureDoesNotPreventDisplay() {
        val ad = filled(); vendor.failScene = true
        ad.show(activity, Events())
        assertEquals(1, vendor.ads.single().shows)
    }
    @Test fun splashReportsBeforeReadinessAndReusesTheLoadedDelegate() {
        val ad = handle(WingAdType.APP_OPEN)
        ad.show(activity, Events())
        assertEquals(listOf(splash), vendor.arrivals)
        assertNull(vendor.sceneAd)
        ad.load(activity, Events())
        val delegate = vendor.ads.single()
        delegate.fill()
        ad.getAvailability()
        assertEquals(1, vendor.arrivals.size)
        val queriesBeforeShow = delegate.queries
        ad.show(activity, Events())
        assertSame(delegate, vendor.sceneAd)
        assertEquals(queriesBeforeShow, vendor.queriesAtScene)
        assertEquals(queriesBeforeShow + 1, delegate.queries)
        assertEquals(1, delegate.shows)
        ad.show(activity, Events())
        assertEquals(2, vendor.arrivals.size)
    }
    @Test fun splashSceneFailureDoesNotPreventDisplay() {
        val ad = filled(WingAdType.APP_OPEN)
        vendor.failScene = true
        ad.show(activity, Events())
        assertEquals(1, vendor.ads.single().shows)
        assertEquals(WingErrorCode.AD_SCENARIO_REPORT_FAILED, diagnostics.last().error)
    }
    @Test fun configuredPlacementIsStillConfiguredWhileTopOnIsInitializing() {
        moduleReady = false
        val state = handle().getAvailability()
        assertTrue(state.configured); assertFalse(state.ready)
        assertEquals(WingErrorCode.MODULE_NOT_READY, state.error?.error)
        assertTrue(vendor.ads.isEmpty())
    }
    @Test fun twoHandlesAndQueriesShareOnePreloadedCacheWithoutConsumingIt() {
        coordinator.preload(activity)
        assertEquals(2, vendor.ads.size)
        vendor.ads[0].fill()
        val first = handle(); val second = handle()
        assertTrue(first.getAvailability().ready); assertTrue(second.getAvailability().ready)
        val events = Events()
        first.load(activity, events); second.load(activity, events)
        assertEquals(2, events.loaded); assertEquals(1, vendor.ads[0].loads)
        first.close()
        assertTrue(second.getAvailability().ready); assertEquals(0, vendor.ads[0].closes)
    }
    @Test fun multiplePlacementsAreEachRegisteredOnceButDefaultSelectionRemainsAmbiguous() {
        config = config.copy(placements = config.placements + reward.copy(id = "reward-2"))
        coordinator.preload(activity); coordinator.preload(activity)
        assertEquals(3, vendor.ads.size)
        assertTrue(vendor.ads.all { it.loads == 1 })
        val events = Events(); handle().load(activity, events)
        assertEquals(listOf(WingErrorCode.AD_PLACEMENT_AMBIGUOUS), events.errors)
        val selected = coordinator.create(WingAdType.REWARDED, config.placements.last())
        vendor.ads.last().fill(); assertTrue(selected.getAvailability().ready)
    }
    @Test fun temporaryHandlesShowAutoCachesWithoutManualLoadOrClose() {
        coordinator.preload(activity)
        for (type in listOf(WingAdType.REWARDED, WingAdType.INTERSTITIAL)) {
            val index = if (type == WingAdType.REWARDED) 0 else 1
            val ad = vendor.ads[index]
            ad.fill()
            val first = Events()
            handle(type).show(activity, first)
            ad.showListener!!.onClosed()
            // A delayed reward belongs to this display even without a retained client handle.
            if (type == WingAdType.REWARDED) ad.showListener!!.onReward()
            assertEquals(1, first.closed)
            assertEquals(if (type == WingAdType.REWARDED) 1 else 0, first.rewards)
            ad.fill()
            val next = Events()
            handle(type).show(activity, next)
            ad.showListener!!.onClosed()
            assertEquals(1, next.closed)
            assertEquals(2, ad.shows)
            assertEquals(1, ad.loads)
            assertEquals(0, ad.closes)
        }
    }
    @Test fun directShowCacheMissDoesNotShowAutomaticallyWhenCacheFills() {
        coordinator.preload(activity)
        val events = Events()
        handle().show(activity, events)
        assertEquals(listOf(WingErrorCode.AD_NOT_READY), events.errors)
        vendor.ads[0].fill()
        assertEquals(0, events.loaded)
        assertEquals(0, vendor.ads[0].shows)
        handle().show(activity, Events())
        assertEquals(1, vendor.ads[0].shows)
    }
    @Test fun loadedSplashIsDisposedOnOwnerDestructionWithoutManualClose() {
        filled(WingAdType.APP_OPEN)
        coordinator.activityDestroyed(activity)
        assertEquals(1, vendor.ads.single().closes)
        assertEquals(0, vendor.ads.single().shows)
        assertFalse(handle(WingAdType.APP_OPEN).getAvailability().ready)
    }
    @Test fun callerTimeoutDoesNotDestroyAutoCacheAndLateFillCanServeANewWaiter() {
        val first = handle(); val old = Events(); first.load(activity, old)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        assertEquals(listOf(WingErrorCode.AD_LOAD_TIMEOUT), old.errors)
        assertEquals(listOf(WingErrorCode.AD_LOAD_TIMEOUT), diagnostics.map { it.error })
        assertEquals(0, vendor.ads.single().closes)
        val next = Events(); first.load(activity, next)
        vendor.ads.single().fill()
        assertEquals(0, old.loaded); assertEquals(1, next.loaded)
        assertEquals(1, vendor.ads.single().loads)
    }
    @Test fun closingOneWaitingClientDoesNotCancelAnotherClientOrItsCache() {
        val first = handle(); val second = handle(); val a = Events(); val b = Events()
        first.load(activity, a); second.load(activity, b); first.close(); vendor.ads.single().fill()
        assertEquals(listOf(WingErrorCode.AD_REQUEST_CANCELED), a.errors)
        assertEquals(listOf(WingErrorCode.AD_REQUEST_CANCELED), diagnostics.map { it.error })
        assertEquals(0, a.loaded); assertEquals(1, b.loaded); assertEquals(0, vendor.ads.single().closes)
    }
    @Test fun autoLoadFailureDoesNotAddAWingManualRetryLoop() {
        val ad = handle(); val events = Events(); ad.load(activity, events)
        vendor.ads.single().loadListener!!.onError(WingError(WingErrorCode.AD_NO_FILL))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20))
        val next = Events(); ad.load(activity, next); vendor.ads.single().fill()
        assertEquals(1, vendor.ads.single().loads); assertEquals(1, next.loaded)
        assertEquals(listOf(WingErrorCode.AD_NO_FILL), events.errors)
    }
    @Test fun sharedLoadFailureLogsOnceAndNotifiesEveryCallerWithFullVendorDetails() {
        for (type in listOf(WingAdType.REWARDED, WingAdType.INTERSTITIAL, WingAdType.APP_OPEN)) {
            diagnostics.clear()
            val first = handle(type); val second = handle(type)
            val callbacks = mutableListOf<WingError>()
            val listener = object : WingAdListener {
                override fun onError(error: WingError) { callbacks += error }
            }
            first.load(activity, listener); second.load(activity, listener)
            val ad = vendor.ads.last()
            val failure = WingError(WingErrorCode.AD_LOAD_FAILED, "topon", "load", details =
                "vendor_code=4001 vendor_full_error=\nPangle platform_code=20001\nTopon Adx platform_code=10023")
            ad.loadListener!!.onError(failure)
            assertEquals(listOf(failure), diagnostics)
            assertEquals(listOf(failure, failure), callbacks)
            assertEquals(1, ad.loads)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
            first.close(); second.close()
            assertEquals(listOf(failure), diagnostics)
            assertEquals(2, callbacks.size)
        }
    }
    @Test fun backgroundAutoLoadFailuresStillLogEveryAttemptWithoutWaitingCallers() {
        coordinator.preload(activity)
        val failure = WingError(WingErrorCode.AD_LOAD_FAILED, "topon", "load", details = "vendor_code=4001")
        val ad = vendor.ads.first()
        ad.loadListener!!.onError(failure)
        ad.loadListener!!.onError(failure)
        assertEquals(listOf(failure, failure), diagnostics)
        assertEquals(1, ad.loads)
    }
    @Test fun loadAndCloseDuringPlaybackDoNotDestroyTheAdOrReleaseTheMutex() {
        val ad = filled(); val events = Events(); ad.show(activity, events)
        val during = Events(); ad.load(activity, during)
        assertEquals(listOf(WingErrorCode.AD_ALREADY_SHOWING), during.errors)
        ad.close()
        val other = handle(); val blocked = Events(); other.show(activity, blocked)
        assertEquals(listOf(WingErrorCode.AD_ALREADY_SHOWING), blocked.errors)
        assertTrue(coordinator.showing); assertEquals(0, vendor.ads.single().closes)
        vendor.ads.single().showListener!!.onReward(); vendor.ads.single().showListener!!.onClosed()
        assertEquals(1, events.rewards); assertEquals(1, events.closed); assertFalse(coordinator.showing)
        vendor.ads.single().fill(); other.show(activity, blocked)
        assertEquals(2, vendor.ads.single().shows)
    }
    @Test fun closedSessionLateRewardCannotReachTheNextSession() {
        val ad = filled(); val first = Events(); val next = Events()
        ad.show(activity, first); val old = vendor.ads.single().showListener!!
        old.onClosed(); vendor.ads.single().fill(); ad.show(activity, next)
        old.onReward(); old.onReward(); old.onClosed(); old.onError(WingError(WingErrorCode.AD_SHOW_FAILED))
        assertEquals(1, first.rewards); assertEquals(1, first.closed); assertTrue(first.errors.isEmpty())
        assertEquals(0, next.rewards); assertTrue(coordinator.showing)
        vendor.ads.single().showListener!!.onReward(); assertEquals(1, next.rewards)
    }
    @Test fun rewardGraceIsBoundedAndShutdownAlsoReleasesClosedSessions() {
        val ad = filled(); val events = Events(); ad.show(activity, events)
        val old = vendor.ads.single().showListener!!; old.onClosed()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30)); old.onReward()
        assertEquals(0, events.rewards)
        vendor.ads.single().fill(); ad.show(activity, events)
        val next = vendor.ads.single().showListener!!; next.onClosed(); coordinator.shutdown(); next.onReward()
        assertEquals(0, events.rewards)
    }
    @Test fun displayFailureSuppressesRewardsAndReleasesMutex() {
        val ad = filled(); val events = Events(); ad.show(activity, events)
        val callback = vendor.ads.single().showListener!!
        callback.onError(WingError(WingErrorCode.AD_SHOW_FAILED)); callback.onReward(); callback.onClosed()
        assertFalse(coordinator.showing); assertEquals(0, events.rewards); assertEquals(0, events.closed)
    }
    @Test fun destroyingLoadActivityDoesNotCancelDisplayOnAnotherActivity() {
        val ad = filled(); val second = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        val events = Events(); ad.show(second, events); coordinator.activityDestroyed(activity)
        assertTrue(coordinator.showing); assertEquals(0, vendor.ads.single().closes)
        vendor.ads.single().showListener!!.onReward(); vendor.ads.single().showListener!!.onClosed()
        assertEquals(1, events.rewards); assertEquals(1, events.closed)
        vendor.ads.single().fill(); assertTrue(ad.getAvailability().ready)
    }
    @Test fun destroyedActivityCancelsOnlyItsWaiters() {
        val first = handle(); val second = handle(); val a = Events(); val b = Events()
        val nextActivity = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        first.load(activity, a); second.load(nextActivity, b); coordinator.activityDestroyed(activity)
        vendor.ads.single().fill()
        assertEquals(listOf(WingErrorCode.AD_REQUEST_CANCELED), a.errors); assertEquals(1, b.loaded)
    }
    @Test fun policyRefreshKeepsCachesAndBoundHandlesWhileNewStaleReferencesAreRejected() {
        val ad = filled()
        config = config.copy(digest = "new-policy", placements = config.placements.map { it.copy(revision = "new-policy") })
        coordinator.reconcile()
        assertTrue(ad.getAvailability().ready); assertEquals(0, vendor.ads.single().closes)
        val stale = coordinator.create(WingAdType.REWARDED, reward)
        assertEquals(WingErrorCode.AD_PLACEMENT_STALE, stale.getAvailability().error?.error)
    }
    @Test fun removalDuringPlaybackStopsNewUseButDefersDisposalUntilActualClose() {
        val ad = filled(); val events = Events(); ad.show(activity, events)
        config = config.copy(placements = listOf(inter)); coordinator.reconcile()
        assertTrue(coordinator.showing); assertEquals(0, vendor.ads.single().closes)
        assertEquals(WingErrorCode.AD_PLACEMENT_STALE, ad.getAvailability().error?.error)
        val callback = vendor.ads.single().showListener!!; callback.onClosed(); callback.onReward()
        assertEquals(1, vendor.ads.single().closes); assertEquals(1, events.rewards)
    }
    @Test fun unsupportedFormatsNeverCreateVendorObjects() {
        for (type in listOf(WingAdType.BANNER, WingAdType.NATIVE)) {
            val ad = handle(type); val events = Events()
            ad.load(activity, events); ad.show(activity, events)
            assertEquals(listOf(WingErrorCode.AD_TYPE_UNSUPPORTED, WingErrorCode.AD_TYPE_UNSUPPORTED), events.errors)
            assertEquals(WingErrorCode.AD_TYPE_UNSUPPORTED, ad.getAvailability().error?.error)
        }
        assertTrue(vendor.ads.isEmpty())
    }
    @Test fun backgroundQueryIsConservativeAndNeverInvokesVendorOnWorker() {
        val ad = filled(); var result: WingAdAvailability? = null
        val before = vendor.ads.single().queries
        Thread { result = ad.getAvailability() }.apply { start(); join() }
        assertFalse(result!!.ready); assertEquals(before, vendor.ads.single().queries)
        assertTrue(ad.getAvailability().ready)
    }
    @Test fun splashTimeoutRemovesOnlySplashRequestAndDoesNotAutodisplayLateFill() {
        val ad = handle(WingAdType.APP_OPEN); val events = Events(); ad.load(activity, events)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6)); vendor.ads.single().fill()
        assertEquals(listOf(WingErrorCode.AD_LOAD_TIMEOUT), events.errors)
        assertEquals(0, events.loaded); assertEquals(0, vendor.ads.single().shows); assertEquals(1, vendor.ads.single().closes)
        ad.load(activity, Events()); assertEquals(2, vendor.ads.size)
    }
    @Test fun splashRejectsDetachedOrSmallOrWrongWindowContainers() {
        val ad = filled(WingAdType.APP_OPEN); val events = Events()
        ad.show(activity, FrameLayout(activity), events)
        val owner = Robolectric.buildActivity(FocusedActivity::class.java).setup().visible().get()
        val host = FrameLayout(owner); owner.setContentView(host)
        val decor = owner.window.decorView
        val width = owner.resources.displayMetrics.widthPixels
        val height = owner.resources.displayMetrics.heightPixels
        decor.measure(android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY))
        decor.layout(0, 0, width, height)
        host.layout(0, 0, width / 2, height / 2)
        ad.show(owner, host, events)
        host.layout(0, 0, width, height); ad.show(activity, host, events)
        assertEquals(List(3) { WingErrorCode.AD_CONTAINER_INVALID }, events.errors)
        assertEquals(0, vendor.ads.single().shows)
        val rect = android.graphics.Rect()
        val visible = host.getGlobalVisibleRect(rect)
        ad.show(owner, host, events)
        assertEquals("errors=${events.errors} root=${host.rootView === decor} attached=${host.isAttachedToWindow} shown=${host.isShown} alpha=${host.alpha} visible=$visible rect=$rect decor=${decor.width}x${decor.height}", 1, vendor.ads.single().shows)
    }
    private fun revenue(type: WingAdType, id: String) = WingAdRevenue(
        "show-request", id, id, false, config.placements.single { it.type == type }.id,
        "actual-placement", "network-unit", type, java.math.BigDecimal("0.001"), "USD",
        java.math.BigDecimal("0.001"), "Network", 2, "exact")
    private fun revenueManager() = AdCoordinator::class.java.getDeclaredField("revenueCallbacks")
        .apply { isAccessible = true }.get(coordinator)
    @Test fun ordinaryCpNeverCreatesRevenueSubscriptionAndKeepsImmediateCloseRelease() {
        val ad = filled(WingAdType.INTERSTITIAL); val events = Events()
        ad.show(activity, events)
        val original = vendor.ads.single().showListener!!
        assertFalse(original is WingAdRevenueListener); assertNull(revenueManager())
        original.onClosed()
        assertNull(original.javaClass.getDeclaredField("listener").apply { isAccessible = true }.get(original))
        assertEquals(1, events.closed); assertNull(revenueManager())
    }
    @Test fun optionalRevenueIsPerShowAndLateIncomeCannotReachTheNextListener() {
        for (type in listOf(WingAdType.REWARDED, WingAdType.INTERSTITIAL)) {
            val ad = filled(type); val contexts = mutableListOf<String>(); var normalClosed = 0
            fun listener(context: String) = object : WingAdRevenueListener {
                override fun onRevenuePaid(info: WingAdRevenue) { contexts += context }
                override fun onClosed() { normalClosed++ }
            }
            ad.show(activity, listener("unlock"))
            val delegate = vendor.ads.last(); val old = delegate.showListener as WingAdRevenueListener
            old.onClosed(); delegate.fill(); ad.show(activity, listener("ordinary"))
            val next = delegate.showListener as WingAdRevenueListener
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
            old.onRevenuePaid(revenue(type, "$type:first")); next.onRevenuePaid(revenue(type, "$type:second"))
            old.onRevenuePaid(revenue(type, "$type:first"))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf("unlock", "ordinary"), contexts)
            assertEquals(1, normalClosed); next.onClosed()
        }
    }
    @Test fun splashAndLoadOnlyListenersDoNotOptIntoRevenue() {
        var revenues = 0
        val listener = object : WingAdRevenueListener { override fun onRevenuePaid(info: WingAdRevenue) { revenues++ } }
        val rewardAd = handle(); rewardAd.load(activity, listener)
        assertNull(revenueManager()); assertFalse(vendor.ads.last().loadListener is WingAdRevenueListener)
        val splashAd = filled(WingAdType.APP_OPEN); splashAd.show(activity, listener)
        assertFalse(vendor.ads.last().showListener is WingAdRevenueListener)
        assertNull(revenueManager()); assertEquals(0, revenues)
    }
    @Test fun realPaidNotificationIsNotGatedByShowErrorOrActivityDestruction() {
        val ad = filled(WingAdType.INTERSTITIAL); var revenues = 0
        ad.show(activity, object : WingAdRevenueListener { override fun onRevenuePaid(info: WingAdRevenue) { revenues++ } })
        val original = vendor.ads.last().showListener as WingAdRevenueListener
        coordinator.activityDestroyed(activity)
        original.onError(WingError(WingErrorCode.AD_SHOW_FAILED))
        original.onRevenuePaid(revenue(WingAdType.INTERSTITIAL, "paid-before-error"))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, revenues); assertFalse(coordinator.showing)
    }
    @Test fun shuttingDownAfterVendorPaidBeforeMainDeliveryCancelsOnlyPublicNotification() {
        val ad = filled(); var revenues = 0
        ad.show(activity, object : WingAdRevenueListener { override fun onRevenuePaid(info: WingAdRevenue) { revenues++ } })
        (vendor.ads.last().showListener as WingAdRevenueListener).onRevenuePaid(revenue(WingAdType.REWARDED, "queued"))
        coordinator.shutdown(); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, revenues)
    }
    @Test fun splashOwnerDestructionDoesNotLeaveOtherFormatsLocked() {
        val ad = filled(WingAdType.APP_OPEN)
        val events = Events()
        ad.show(activity, events)
        val original = vendor.ads.single().showListener!!
        original.onShown()
        coordinator.activityDestroyed(activity)
        assertEquals(listOf(WingErrorCode.AD_REQUEST_CANCELED), events.errors)
        assertEquals(1, vendor.ads.single().closes)
        assertFalse(coordinator.showing)
        activity = Robolectric.buildActivity(FocusedActivity::class.java).create().get()
        filled().show(activity, Events())
        original.onClosed()
        assertTrue(coordinator.showing)
        assertEquals(0, events.closed)
    }
    @Test fun lateSplashFailureReleasesDisplayExactlyOnce() {
        val events = Events()
        filled(WingAdType.APP_OPEN).show(activity, events)
        val ad = vendor.ads.single()
        ad.loadListener!!.onError(WingError(WingErrorCode.AD_LOAD_FAILED))
        ad.showListener!!.onClosed()
        assertEquals(listOf(WingErrorCode.AD_LOAD_FAILED), events.errors)
        assertEquals(0, events.closed)
        assertEquals(1, ad.closes)
        assertFalse(coordinator.showing)
    }
    @Test fun displayWithoutAnyCallbackRecoversAndIgnoresLateSignals() {
        val events = Events()
        filled().show(activity, events)
        val first = vendor.ads.single().showListener!!
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
        assertFalse(coordinator.showing)
        assertEquals(listOf(WingErrorCode.AD_SHOW_FAILED), events.errors)
        first.onReward(); first.onClosed()
        assertEquals(0, events.rewards + events.closed)
    }
    @Test fun longFullscreenWithNoHostFocusKeepsLockAndCanStillReward() {
        val events = Events()
        filled().show(activity, events)
        val old = vendor.ads.single().showListener!!
        old.onShown()
        (activity as FocusedActivity).focused = false
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(8))
        assertTrue(coordinator.showing)
        old.onReward(); old.onClosed()
        assertEquals(1, events.rewards)
        assertEquals(1, events.closed)
        assertTrue(events.errors.isEmpty())
    }
    @Test fun hostResumeAfterMissingCloseAllowsAvailabilityChecksAgain() {
        val ad = filled(WingAdType.INTERSTITIAL)
        val events = Events()
        ad.show(activity, events)
        val host = activity as FocusedActivity
        host.focused = false
        vendor.ads.single().showListener!!.onShown()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(6))
        coordinator.activityResumed(host)
        host.focused = true
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        vendor.ads.single().fill()
        assertTrue(ad.getAvailability().ready)
        assertEquals(listOf(WingErrorCode.AD_SHOW_FAILED), events.errors)
    }
    @Test fun lostCloseRecoversOnlyWhenHostIsBackAndKeepsNewSessionIsolated() {
        val events = Events()
        filled().show(activity, events)
        val old = vendor.ads.single().showListener!!
        old.onShown()
        (activity as FocusedActivity).focused = false
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(6))
        assertTrue(coordinator.showing)
        (activity as FocusedActivity).focused = true
        vendor.ads.single().fill()
        val next = Events()
        handle().show(activity, next)
        assertEquals(2, vendor.ads.single().shows)
        assertEquals(listOf(WingErrorCode.AD_SHOW_FAILED), events.errors)
        old.onClosed(); old.onReward()
        assertTrue(coordinator.showing)
        assertEquals(0, next.rewards)
    }
    class FocusedActivity : Activity() {
        var focused = true
        override fun hasWindowFocus() = focused
    }
    private class Events : WingAdListener {
        var loaded = 0; var rewards = 0; var closed = 0
        val errors = mutableListOf<WingErrorCode>()
        override fun onLoaded() { loaded++ }
        override fun onReward() { rewards++ }
        override fun onClosed() { closed++ }
        override fun onError(error: WingError) { errors += error.error }
    }
    private class Vendor : AdsProvider {
        val ads = mutableListOf<Ad>()
        val arrivals = mutableListOf<WingAdPlacement>()
        var failScene = false
        var sceneAd: WingAd? = null
        var queriesAtScene: Int? = null
        override fun enterScenario(placement: WingAdPlacement, ad: WingAd?) {
            sceneAd = ad
            queriesAtScene = (ad as? Ad)?.queries
            enterScenario(placement)
        }
        override fun enterScenario(placement: WingAdPlacement) {
            if (failScene) throw IllegalStateException("fixture")
            arrivals += placement
        }
        override fun initialize(application: Application, config: WingConfig, debug: Boolean, complete: (WingError?) -> Unit) = complete(null)
        override fun setDebug(enabled: Boolean) = Unit
        override fun create(placement: WingAdPlacement, onPaid: (PaidImpression) -> Unit): WingAd = Ad().also(ads::add)
    }
    private class Ad : WingAd {
        var ready = false; var loads = 0; var shows = 0; var closes = 0; var queries = 0
        var loadListener: WingAdListener? = null; var showListener: WingAdListener? = null
        fun fill() { ready = true; loadListener!!.onLoaded() }
        override fun load(activity: Activity, listener: WingAdListener) { loads++; loadListener = listener }
        override fun getAvailability(): WingAdAvailability { queries++; check(Looper.myLooper() == Looper.getMainLooper()); return WingAdAvailability(true, ready, null) }
        override fun show(activity: Activity, container: ViewGroup?, listener: WingAdListener) { shows++; ready = false; showListener = listener }
        override fun close() { closes++ }
    }
}
