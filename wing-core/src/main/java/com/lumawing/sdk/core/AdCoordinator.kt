package com.lumawing.sdk.core

import android.app.Activity
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import com.lumawing.sdk.api.*
import java.lang.ref.WeakReference

/** Main-thread slot cache. Client handles, load waiters and display sessions have separate lifetimes. */
internal class AdCoordinator(
    private val provider: AdsProvider,
    private val config: () -> WingConfig?,
    private val moduleReady: () -> Boolean,
    private val paid: (PaidImpression) -> Unit,
    private val diagnose: (WingError) -> Unit,
    private val trace: (String) -> Unit,
    private val onDisplayEnded: () -> Unit = {},
) {
    private val main = Handler(Looper.getMainLooper())
    private data class Key(val id: String, val type: WingAdType)
    private val slots = linkedMapOf<Key, Slot>()
    private val handles = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Handle, Boolean>())
    private var active: Session? = null
    private val sessions = mutableSetOf<Session>()
    private var revenueCallbacks: AdRevenueCallbacks? = null
    private var stopped = false
    val showing: Boolean get() = active != null
    private fun dispatch(action: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action) }
    private fun safe(action: () -> Unit) { runCatching(action) }
    private fun error(code: WingErrorCode, stage: String = "ads", retryable: Boolean = false) = WingError(code, "ads", stage, retryable)
    private fun deliver(listener: WingAdListener, problem: WingError, reportError: Boolean = true) {
        if (reportError) diagnose(problem)
        safe { listener.onError(problem) }
    }
    private fun supported(type: WingAdType) = type != WingAdType.BANNER && type != WingAdType.NATIVE
    fun create(type: WingAdType, selected: WingAdPlacement?): WingAd = Handle(type, selected).also { dispatch { handles.add(it) } }

    fun preload(activity: Activity) {
        if (stopped || showing || !moduleReady() || activity.isFinishing || activity.isDestroyed) return
        // Registration is once per placement; the provider owns automatic refill and retry.
        config()?.placements?.filter { it.type == WingAdType.REWARDED || it.type == WingAdType.INTERSTITIAL }?.forEach { placement ->
            val slot = slot(placement)
            if (!slot.started) try { slot.start(activity) }
            catch (_: Exception) { diagnose(DebugDiagnostics.adError(error(WingErrorCode.AD_LOAD_FAILED, "preload"), placement.type, "preload", placement)) }
            catch (_: LinkageError) { diagnose(DebugDiagnostics.adError(error(WingErrorCode.MODULE_NOT_INCLUDED, "preload"), placement.type, "preload", placement)) }
        }
    }
    fun reconcile() {
        val valid = config()?.placements?.map { Key(it.id, it.type) }?.toSet().orEmpty()
        slots.values.toList().forEach { slot ->
            slot.retired = slot.key !in valid
            if (slot.retired) {
                slot.complete(error(WingErrorCode.AD_PLACEMENT_STALE))
                if (active?.slot !== slot) dispose(slot)
            }
        }
    }
    private fun slot(placement: WingAdPlacement): Slot = slots.getOrPut(Key(placement.id, placement.type)) { Slot(placement) }
    private fun dispose(slot: Slot) {
        if (slots[slot.key] === slot) slots.remove(slot.key)
        slot.disposed = true
        safe { slot.delegate?.close() }; slot.delegate = null
    }
    fun activityResumed(activity: Activity) {
        active?.takeIf { it.owner.get() === activity }?.hostResumed()
    }
    private fun snapshotHandles(): List<Handle> {
        // A weak key may vanish after a size check. Iterate live keys before close() mutates the set.
        val snapshot = ArrayList<Handle>()
        for (handle in handles) snapshot.add(handle)
        return snapshot
    }
    fun activityDestroyed(activity: Activity) {
        slots.values.toList().forEach { slot ->
            slot.waiters.toList().filter { it.owner.get() === activity }.forEach { it.finish(error(WingErrorCode.AD_REQUEST_CANCELED)) }
            if (slot.placement.type == WingAdType.APP_OPEN && slot.loadOwner?.get() === activity && active?.slot !== slot) dispose(slot)
        }
        snapshotHandles().filter { it.displayOwner?.get() === activity }.forEach { it.close() }
        active?.takeIf { it.slot.placement.type == WingAdType.APP_OPEN && it.owner.get() === activity }
            ?.abort(error(WingErrorCode.AD_REQUEST_CANCELED, "owner_destroyed"))
    }
    fun shutdown() {
        stopped = true
        revenueCallbacks?.close(); revenueCallbacks = null
        snapshotHandles().forEach { it.close() }
        sessions.toList().forEach { it.release() }; active = null
        slots.values.toList().forEach(::dispose)
        main.removeCallbacksAndMessages(null)
    }
    private inner class Slot(val placement: WingAdPlacement) {
        val key = Key(placement.id, placement.type)
        var delegate: WingAd? = null
        var started = false
        var disposed = false
        var retired = false
        var loadOwner: WeakReference<Activity>? = null
        val waiters = mutableListOf<Waiter>()
        fun ready(): Boolean = !disposed && !retired && delegate?.getAvailability()?.ready == true
        fun start(activity: Activity) {
            if (started) return
            trace("stage=ad.preload type=${placement.type.wireName} placement_ref=${DebugDiagnostics.reference(placement.id)} placement_suffix=${DebugDiagnostics.suffix(placement.id)}")
            val ad = delegate ?: provider.create(placement, paid).also { delegate = it }
            started = true
            loadOwner = WeakReference(activity)
            try {
                ad.load(activity, object : WingAdListener {
                    override fun onLoaded() = dispatch {
                        if (disposed || delegate !== ad) return@dispatch
                        if (placement.type == WingAdType.APP_OPEN) started = false
                        trace("stage=ad.cache type=${placement.type.wireName} placement_ref=${DebugDiagnostics.reference(placement.id)} event=loaded")
                        complete(null)
                    }
                    override fun onError(error: WingError) = dispatch {
                        if (disposed || delegate !== ad) return@dispatch
                        if (placement.type == WingAdType.APP_OPEN) {
                            val display = active
                            if (display?.slot === this@Slot) {
                                display.abort(error)
                                return@dispatch
                            }
                            started = false; dispose(this@Slot)
                        }
                        trace("stage=ad.cache type=${placement.type.wireName} placement_ref=${DebugDiagnostics.reference(placement.id)} event=failed code=${error.code}")
                        // The cache owns this failure; notifying each waiter must not log it again.
                        diagnose(error); complete(error, reportError = false)
                    }
                })
            } catch (failure: Throwable) {
                started = false
                safe { ad.close() }; delegate = null
                throw failure
            }
        }
        fun complete(problem: WingError?, reportError: Boolean = true) { waiters.toList().forEach { it.finish(problem, reportError) } }
    }
    private inner class Waiter(val handle: Handle, val slot: Slot, activity: Activity, val listener: WingAdListener) {
        val owner = WeakReference(activity)
        private var done = false
        val timeout = Runnable { finish(error(WingErrorCode.AD_LOAD_TIMEOUT, "wait", true)) }
        fun finish(problem: WingError?, reportError: Boolean = true) {
            if (done) return
            done = true; main.removeCallbacks(timeout); slot.waiters.remove(this)
            if (slot.placement.type == WingAdType.APP_OPEN && slot.waiters.isEmpty() &&
                problem?.error in setOf(WingErrorCode.AD_LOAD_TIMEOUT, WingErrorCode.AD_REQUEST_CANCELED) && active?.slot !== slot) dispose(slot)
            if (problem == null) safe { listener.onLoaded() }
            else deliver(listener, DebugDiagnostics.adError(problem, slot.placement.type, "load", slot.placement), reportError)
        }
    }
    private inner class Handle(val type: WingAdType, val selected: WingAdPlacement?) : WingAd {
        @Volatile private var closed = false
        @Volatile private var bound: WingAdPlacement? = null
        var displayOwner: WeakReference<Activity>? = null
        private fun contextual(problem: WingError, operation: String, chosen: WingAdPlacement? = null): WingError {
            // Use the attempted placement even if validation fails before the handle binds.
            // Missing/ambiguous defaults must never borrow an unrelated placement's ID.
            val placement = chosen ?: bound ?: selected ?: config()?.placements?.singleOrNull { it.type == type }
            return DebugDiagnostics.adError(problem, type, operation, placement)
        }
        private fun resolve(requireModule: Boolean = true): WingAdPlacement {
            if (!supported(type)) fail(WingErrorCode.AD_TYPE_UNSUPPORTED, "ads")
            if (closed || stopped) fail(WingErrorCode.AD_REQUEST_CANCELED, "ads")
            val current = config() ?: fail(WingErrorCode.SDK_NOT_READY, "ads")
            // Already-bound clients survive policy-only refreshes. New clients still validate selected revisions.
            val candidate = bound?.let { old -> current.placements.firstOrNull { it.id == old.id && it.type == old.type }
                ?: fail(WingErrorCode.AD_PLACEMENT_STALE, "ads") } ?: PlacementResolver.resolve(current, type, selected)
            if (requireModule && !moduleReady()) fail(WingErrorCode.MODULE_NOT_READY, "ads")
            return candidate
        }
        override fun getAvailability(): WingAdAvailability {
            var configured = false
            var chosen: WingAdPlacement? = null
            return try {
                chosen = resolve(requireModule = false)
                configured = true
                if (!moduleReady()) fail(WingErrorCode.MODULE_NOT_READY, "ads")
                // A synchronous vendor query is a main-thread operation. Background callers get a conservative answer.
                val ready = Looper.myLooper() == Looper.getMainLooper() && !showing && slots[Key(chosen.id, chosen.type)]?.ready() == true
                WingAdAvailability(true, ready, if (ready) null else contextual(error(WingErrorCode.AD_NOT_READY), "availability", chosen))
            } catch (e: WingFailure) { WingAdAvailability(configured, false, contextual(e.wingError, "availability", chosen)) }
            catch (_: Exception) { WingAdAvailability(true, false, contextual(error(WingErrorCode.AD_NOT_READY), "availability", chosen)) }
            catch (_: LinkageError) { WingAdAvailability(true, false, contextual(error(WingErrorCode.MODULE_NOT_INCLUDED), "availability", chosen)) }
        }
        override fun load(activity: Activity, listener: WingAdListener) = dispatch {
            var waiter: Waiter? = null
            try {
                val chosen = resolve()
                if (activity.isFinishing || activity.isDestroyed) fail(WingErrorCode.ACTIVITY_INVALID, "ads")
                bound = chosen
                val slot = slot(chosen)
                // Never replace a delegate underneath a playing ad. AutoAd can refill internally.
                if (active?.slot === slot) fail(WingErrorCode.AD_ALREADY_SHOWING, "ads")
                trace("stage=ad.load type=${type.wireName} placement_ref=${DebugDiagnostics.reference(chosen.id)}")
                if (slot.ready()) { safe { listener.onLoaded() }; return@dispatch }
                waiter = Waiter(this, slot, activity, listener).also {
                    slot.waiters.add(it)
                    main.postDelayed(it.timeout, if (type == WingAdType.APP_OPEN) 6_000 else 30_000)
                }
                slot.start(activity)
            } catch (e: WingFailure) { waiter?.finish(e.wingError) ?: deliver(listener, contextual(e.wingError, "load")) }
            catch (_: Exception) { val e = error(WingErrorCode.AD_LOAD_FAILED); waiter?.finish(e) ?: deliver(listener, contextual(e, "load")) }
            catch (_: LinkageError) { val e = error(WingErrorCode.MODULE_NOT_INCLUDED); waiter?.finish(e) ?: deliver(listener, contextual(e, "load")) }
        }
        override fun show(activity: Activity, container: ViewGroup?, listener: WingAdListener) = dispatch {
            var session: Session? = null
            var chosen: WingAdPlacement? = null
            try {
                chosen = resolve()
                if (activity.isFinishing || activity.isDestroyed || !activity.hasWindowFocus()) fail(WingErrorCode.ACTIVITY_INVALID, "ads")
                active?.recoverIfSafe(activity)
                if (showing) fail(WingErrorCode.AD_ALREADY_SHOWING, "ads")
                if (type == WingAdType.APP_OPEN && container != null) validateContainer(activity, container)
                val slot = slots[Key(chosen.id, chosen.type)]
                // Arrival is a business display attempt, never preload/readiness polling.
                try { provider.enterScenario(chosen, slot?.delegate) }
                catch (_: Exception) { diagnose(contextual(error(WingErrorCode.AD_SCENARIO_REPORT_FAILED), "show", chosen)) }
                catch (_: LinkageError) { diagnose(contextual(error(WingErrorCode.AD_SCENARIO_REPORT_FAILED), "show", chosen)) }
                if (slot == null) fail(WingErrorCode.AD_NOT_READY, "ads")
                if (!slot.ready()) fail(WingErrorCode.AD_NOT_READY, "ads")
                bound = chosen; displayOwner = WeakReference(activity)
                session = Session(slot, activity, listener).also { active = it; sessions.add(it) }
                trace("stage=ad.show type=${type.wireName} placement_ref=${DebugDiagnostics.reference(chosen.id)}")
                slot.delegate!!.show(activity, container, session.providerListener())
            } catch (e: WingFailure) { session?.abort(e.wingError) ?: deliver(listener, contextual(e.wingError, "show", chosen)) }
            catch (_: Exception) { session?.abort(error(WingErrorCode.AD_SHOW_FAILED)) ?: deliver(listener, contextual(error(WingErrorCode.AD_SHOW_FAILED), "show", chosen)) }
            catch (_: LinkageError) { session?.abort(error(WingErrorCode.AD_SHOW_FAILED)) ?: deliver(listener, contextual(error(WingErrorCode.AD_SHOW_FAILED), "show", chosen)) }
        }
        override fun close() = dispatch {
            if (closed) return@dispatch
            closed = true; handles.remove(this); displayOwner = null
            slots.values.toList().forEach { slot -> slot.waiters.toList().filter { it.handle === this }.forEach { it.finish(error(WingErrorCode.AD_REQUEST_CANCELED)) } }
            // Do not destroy shared caches or unlock an actual fullscreen display.
        }
    }
    private fun validateContainer(activity: Activity, container: ViewGroup) {
        val decor = activity.window.decorView
        val visible = Rect()
        val area = decor.width.toLong() * decor.height
        if (container.rootView !== decor || !container.isAttachedToWindow || !container.isShown ||
            container.alpha <= 0 || !container.getGlobalVisibleRect(visible) || area <= 0 ||
            visible.width().toLong() * visible.height() * 4 < area * 3) fail(WingErrorCode.AD_CONTAINER_INVALID, "ads", "container")
    }
    private inner class Session(val slot: Slot, activity: Activity, private var listener: WingAdListener?) : WingAdListener {
        val owner = WeakReference(activity)
        private var revenue: AdRevenueCallbacks.Display? = null
        fun providerListener(): WingAdListener {
            val subscriber = listener as? WingAdRevenueListener ?: return this
            if (slot.placement.type != WingAdType.REWARDED && slot.placement.type != WingAdType.INTERSTITIAL) return this
            val callbacks = revenueCallbacks ?: AdRevenueCallbacks(main, diagnose, trace).also { revenueCallbacks = it }
            val display = callbacks.open(slot.placement, subscriber).also { revenue = it }
            return RevenueDisplayListener(this, display)
        }
        private var ended = false
        private var failed = false
        private var shown = false
        private var rewarded = false
        private val expire = Runnable { release() }
        // A timer alone cannot prove that a network's fullscreen Activity has finished.
        private var overdue = false
        private val watchdog = Runnable { overdue = true; recoverIfSafe() }
        private val focusCheck = Runnable { recoverIfSafe() }
        init { main.postDelayed(watchdog, 30_000) }
        private fun progress() {
            if (ended) return
            overdue = false
            main.removeCallbacks(watchdog)
            main.postDelayed(watchdog, 300_000)
        }
        fun hostResumed() {
            if (!overdue) return
            main.removeCallbacks(focusCheck)
            main.postDelayed(focusCheck, 1_000)
        }
        fun recoverIfSafe(requester: Activity? = null) {
            if (!overdue || stopped || ended || active !== this) return
            val host = owner.get()
            val returned = if (host == null || host.isDestroyed || host.isFinishing) requester else host
            if (returned?.hasWindowFocus() == true) abort(error(WingErrorCode.AD_SHOW_FAILED, "display_timeout", true))
        }
        override fun onShown() = dispatch {
            if (stopped || ended || shown) return@dispatch
            shown = true; progress()
            trace("stage=ad.callback type=${slot.placement.type.wireName} event=shown")
            listener?.let { safe { it.onShown() } }
        }
        override fun onClicked() = dispatch {
            if (!stopped && !ended) { progress(); listener?.let { safe { it.onClicked() } } }
        }
        override fun onReward() = dispatch {
            if (!stopped && !failed && !rewarded && slot.placement.type == WingAdType.REWARDED) {
                rewarded = true; progress()
                trace("stage=ad.callback type=${slot.placement.type.wireName} event=reward"); listener?.let { safe { it.onReward() } }
                if (ended) release()
            }
        }
        override fun onClosed() = dispatch {
            if (stopped || ended) return@dispatch
            finish()
            trace("stage=ad.callback type=${slot.placement.type.wireName} event=closed")
            listener?.let { safe { it.onClosed() } }
            // Some networks deliver reward after close. Keep this session's callback, never the next one's.
            if (slot.placement.type == WingAdType.REWARDED && !rewarded) main.postDelayed(expire, 30_000)
            else release()
        }
        override fun onError(error: WingError) = dispatch { abort(error) }
        fun abort(problem: WingError) {
            if (stopped || ended) return
            failed = true; finish()
            listener?.let { deliver(it, DebugDiagnostics.adError(problem, slot.placement.type, "show", slot.placement)) }
            release()
        }
        private fun finish() {
            ended = true
            main.removeCallbacks(watchdog); main.removeCallbacks(focusCheck)
            revenue?.finish(); revenue = null
            if (active === this) active = null
            if (slot.retired || slot.placement.type == WingAdType.APP_OPEN) dispose(slot)
            onDisplayEnded()
        }
        fun release() { listener = null; main.removeCallbacks(expire); sessions.remove(this) }
    }
}
