package com.lumawing.sdk.core

import android.app.*
import android.os.*
import android.util.Log
import com.google.gson.Gson
import com.lumawing.sdk.api.*
import java.util.UUID
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

/** All runtime state changes and external callbacks are serialized on the main thread. */
class WingEngine(private val app: Application, private val firebase: AnalyticsProvider,
    private val af: AttributionProvider, private val adsProvider: AdsProvider,
    private val configSourceFactory: (Application) -> ConfigSource = ::ConfigRepository) : Application.ActivityLifecycleCallbacks {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "Wing-storage-network").apply { isDaemon = true } }
    private val network = Executors.newCachedThreadPool { r -> Thread(r, "Wing-config").apply { isDaemon = true } }
    private val preferences = app.getSharedPreferences("wing-identity-v1", 0)
    private val ledger = RevenueLedger(app, ::diagnose, trace = { if (debug) Log.d("WingSDK", it) })
    private val installId = android.util.AtomicFile(java.io.File(app.noBackupFilesDir, "wing-install-id")).let { file ->
        runCatching { file.openRead().bufferedReader().use { UUID.fromString(it.readText()).toString() } }.getOrNull()
            ?: UUID.randomUUID().toString().also { value ->
                runCatching {
                    val stream = file.startWrite()
                    try { stream.write(value.toByteArray()); file.finishWrite(stream) }
                    catch (error: Exception) { file.failWrite(stream); throw error }
                }.onFailure { Log.e("WingSDK", "WING-5005") }
            }
    }
    @Volatile private var repository: ConfigSource? = null
    @Volatile private var snapshot: ConfigSnapshot? = null
    @Volatile private var stopped = false
    private var userId: String? = null
    @Volatile private var debug = false
    @Volatile private var report = WingInitReport()
    @Volatile private var attribution = WingAttributionResult()
    private val customEvents = CustomEventReporter(
        identity = {
            if (stopped || snapshot == null || report.modules["appsflyer"] != WingModuleState.READY) null
            else af.installationId()?.let { uid ->
                @Suppress("DEPRECATION")
                val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
                EventIdentity(uid, version, app.packageName)
            }
        }, diagnose = ::diagnose, trace = ::trace, callback = { main.post(it) },
    )
    private val listeners = linkedSetOf<WingStatusListener>()
    private val attributionListeners = linkedSetOf<WingAttributionListener>()
    private val pending = mutableListOf<WingInitListener>()
    private val modules = linkedMapOf<String, WingModuleState>()
    private val errors = mutableListOf<WingError>()
    private val lastErrorLogs = ConcurrentHashMap<String, Long>()
    private val adCoordinator = AdCoordinator(adsProvider, { snapshot?.config },
        { report.modules["topon"] == WingModuleState.READY }, ::paid, ::diagnose, ::trace, ::resumePreload)
    private var activeActivity: java.lang.ref.WeakReference<Activity>? = null
    private val resumedActivities = mutableListOf<java.lang.ref.WeakReference<Activity>>()
    private var fetchingConfig = false
    private var applyingConfig = false
    private val identityFailures = setOf(WingErrorCode.PRODUCT_ID_MISMATCH, WingErrorCode.PACKAGE_MISMATCH,
        WingErrorCode.PLATFORM_MISMATCH, WingErrorCode.CONFIG_IDENTITY_REBUILD_REQUIRED, WingErrorCode.INVALID_PRODUCT_CODE)
    private var generation = 0
    private val moduleAttempts = mutableMapOf<String, Int>()
    private var foreground = false
    private var resumed = 0
    private var lastRefresh = 0L
    private var retryAttempt = 0
    private var retryNotBefore = 0L
    private var recovery: Runnable? = null
    private val recoveryDelays = longArrayOf(1_000, 4_000, 15_000, 60_000)
    private val recoveryNetwork = RecoveryNetworkMonitor(app, main) { scheduleRecovery(expedite = true) }
    private val revenueRetry = Runnable { drain() }
    private val refresh: Runnable = Runnable { if (foreground) { refreshConfig(); main.postDelayed(refreshRunnable(), 300_000) } }
    private fun refreshRunnable() = refresh
    init {
        app.registerActivityLifecycleCallbacks(this)
        listOf(firebase, af).forEach { provider -> provider.observeSubmissionDetails { event, vendorCode, description ->
            if (vendorCode == null) trace("stage=revenue.vendor_ack target=${provider.id} event=${event.name} event_id=${event.reportingId}")
            else diagnose(WingError(WingErrorCode.REVENUE_VENDOR_REQUEST_FAILED, provider.id, "revenue.vendor_request",
                details = "vendor_code=$vendorCode event=${event.name} event_id=${event.reportingId} vendor_message=${description ?: "not_provided"}"))
        } }
        af.observe({ result -> dispatch { acceptAttribution(result) } }, { error -> dispatch {
            diagnose(error); attributionListeners.toList().forEach { safe { it.onError(error) } }
        } })
    }
    private fun dispatch(action: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action) }
    private fun safe(action: () -> Unit) { runCatching(action) }
    private fun trace(message: String) { if (debug) Log.d("WingSDK", message) }
    fun diagnose(error: WingError) {
        val now = SystemClock.elapsedRealtime()
        val previous = lastErrorLogs.put(error.code, now)
        if (!debug && previous != null && now - previous < 1_000) return
        if (debug) DebugDiagnostics.lines(error).forEach { Log.e("WingSDK", it) }
        else Log.e("WingSDK", error.code)
    }
    fun setDebug(enabled: Boolean) = dispatch {
        debug = enabled
        listOf(firebase, af).forEach { safe { it.setDebug(enabled) } }; safe { adsProvider.setDebug(enabled) }
    }
    fun getStatus() = report
    fun getDebugConfig(): WingDebugConfig? {
        if (!debug) return null
        val current = snapshot ?: return null
        return WingDebugConfig(current.source, current.fetchedAt, current.config.digest, current.raw)
    }
    fun trackEvent(name: String?, parameters: Map<*, *>?, listener: WingEventListener? = null): WingEventSubmitResult =
        customEvents.submit(name, parameters, listener)
    fun getAttribution() = attribution
    fun addStatusListener(listener: WingStatusListener): WingSubscription {
        val active = AtomicBoolean(true)
        dispatch { if (active.get()) { listeners.add(listener); safe { listener.onChanged(report) } } }
        return WingSubscription { active.set(false); dispatch { listeners.remove(listener) } }
    }
    fun addAttributionListener(listener: WingAttributionListener): WingSubscription {
        val active = AtomicBoolean(true)
        dispatch { if (active.get()) { attributionListeners.add(listener); safe { listener.onChanged(attribution) } } }
        return WingSubscription { active.set(false); dispatch { attributionListeners.remove(listener) } }
    }
    private fun acceptAttribution(result: WingAttributionResult) {
        if (stopped || modules["appsflyer"] !in setOf(WingModuleState.INITIALIZING, WingModuleState.READY) || !StatePolicy.acceptAttribution(attribution, result)) return
        val changed = attribution.status != result.status || attribution.mediaSource != result.mediaSource || attribution.campaign != result.campaign
        attribution = result
        if (changed) trace("stage=attribution.result status=${result.status} source=${DebugDiagnostics.sanitize(result.source)}")
        snapshot?.config?.let { config -> preferences.edit().putString("attribution:$installId:${config.identityDigest}", Gson().toJson(result)).apply() }
        if (changed) attributionListeners.toList().forEach { safe { it.onChanged(result) } }
    }
    fun setUserId(value: String?) = dispatch {
        userId = value?.takeIf { it.isNotBlank() }
        DebugDiagnostics.protectUser(userId)
        listOf(firebase, af).forEach { safe { it.setUserId(userId) } }
    }
    fun initialize(listener: WingInitListener? = null): Unit = dispatch {
        if (stopped) return@dispatch
        // Finish notifying this attempt before a status listener starts a new one.
        if (applyingConfig && report.state == WingInitState.FAILED) {
            main.post { initialize(listener) }
            return@dispatch
        }
        if (!fetchingConfig && ((snapshot != null && report.state != WingInitState.FAILED) ||
                SystemClock.elapsedRealtime() < retryNotBefore)) {
            listener?.let { safe { it.onComplete(report) } }
            return@dispatch
        }
        listener?.let { pending.add(it) }
        if (fetchingConfig) return@dispatch
        cancelRetry()
        fetchingConfig = true; generation++; errors.clear(); lastRefresh = SystemClock.elapsedRealtime()
        trace("stage=initialize state=starting")
        publish(WingInitState.INITIALIZING)
        val token = generation
        requestConfig { value, error ->
            if (token != generation) return@requestConfig
            if (error != null) { errors.add(error); diagnose(error) }
            if (value == null) { fetchingConfig = false; publish(WingInitState.FAILED); complete(); scheduleRecovery(); return@requestConfig }
            snapshot = value; fetchingConfig = false; startModules(); complete()
        }
    }
    private fun requestConfig(complete: (ConfigSnapshot?, WingError?) -> Unit) {
        val startedAt = SystemClock.elapsedRealtime()
        val finished = AtomicBoolean(false)
        fun deliver(value: ConfigSnapshot?, problem: WingError?) {
            if (stopped) return
            applyingConfig = true
            try { complete(value, problem) } finally { applyingConfig = false }
        }
        // The first response or deadline wins. Cache I/O and parsing must never block the UI.
        fun finish(value: ConfigSnapshot?, problem: WingError?) {
            val repo = repository
            if (value != null || repo == null || problem?.error in identityFailures) {
                deliver(value, problem)
                return
            }
            network.execute {
                val cached = try { repo.fallback() } catch (_: Exception) { null }
                dispatch { deliver(cached, problem) }
            }
        }
        val timeout = Runnable {
            if (!stopped && finished.compareAndSet(false, true)) finish(null, WingError(WingErrorCode.CONFIG_TIMEOUT, stage = "fetch", retryable = true))
        }
        main.postDelayed(timeout, 5_000)
        network.execute {
            var value: ConfigSnapshot? = null
            var error: WingError? = null
            var limitedUntil = 0L
            try {
                val repo = repository ?: configSourceFactory(app).also { repository = it }
                value = repo.fetch()
            } catch (failure: RetryAfterFailure) {
                limitedUntil = SystemClock.elapsedRealtime() + failure.seconds * 1000
                error = WingError(WingErrorCode.CONFIG_RATE_LIMITED, stage = "fetch", retryable = true)
            } catch (failure: WingFailure) { error = failure.wingError }
            catch (_: Exception) { error = WingError(WingErrorCode.CONFIG_UNAVAILABLE, stage = "bootstrap") }
            val candidate = value; val problem = error
            dispatch {
                if (stopped || !finished.compareAndSet(false, true)) return@dispatch
                main.removeCallbacks(timeout)
                retryNotBefore = limitedUntil
                if (candidate != null) io.execute { runCatching { repository?.save(candidate) } }
                trace("stage=config elapsed_ms=${SystemClock.elapsedRealtime() - startedAt} source=${candidate?.source} digest=${candidate?.config?.digest?.take(12)} code=${problem?.code}")
                finish(candidate, problem)
            }
        }
    }
    private fun startModules() {
        val config = snapshot?.config ?: return
        if (config.revenueRules.invalidEntryCount > 0) diagnose(WingError(WingErrorCode.CONFIG_REVENUE_RULE_INVALID,
            "config", "revenue.rules", details = "invalid_entries=${config.revenueRules.invalidEntryCount} keys=${config.revenueRules.invalidEntries.joinToString { DebugDiagnostics.sanitize(it) }} fallback=product_default"))
        val starts = mutableListOf<Pair<String, Int>>()
        // V1 validates all three providers before starting any of them.
        // Module availability comes from valid configuration, never a fabricated user grant.
        for (id in listOf("firebase", "appsflyer", "topon")) {
            if (modules[id] != WingModuleState.READY && modules[id] != WingModuleState.INITIALIZING) {
                val token = (moduleAttempts[id] ?: 0) + 1
                moduleAttempts[id] = token
                modules[id] = WingModuleState.INITIALIZING
                clearModuleErrors(id)
                starts.add(id to token)
            }
        }
        if (attribution.status == WingAttributionStatus.UNKNOWN) {
            runCatching { preferences.getString("attribution:$installId:${config.identityDigest}", null)?.let { Gson().fromJson(it, WingAttributionResult::class.java) } }
                .getOrNull()?.let { acceptAttribution(it.copy(source = "cache")) }
        }
        for ((id, token) in starts) {
            if (moduleAttempts[id] != token || modules[id] != WingModuleState.INITIALIZING) continue
            trace("stage=module.initialize module=$id")
            val once = AtomicBoolean(false)
            fun done(error: WingError?) = dispatch {
                if (moduleAttempts[id] != token || !once.compareAndSet(false, true)) return@dispatch
                modules[id] = if (error == null) WingModuleState.READY else WingModuleState.FAILED
                trace("stage=module.complete module=$id state=${modules[id]}")
                clearModuleErrors(id)
                if (error != null) { errors.add(error); diagnose(error) }
                updateCapabilities()
            }
            // No artificial module deadline: late vendor results remain valid for this attempt.
            try {
                when (id) {
                    "firebase" -> firebase.initialize(app, config, debug, ::done)
                    "appsflyer" -> af.initialize(app, config, debug,
                        resumedActivities.lastOrNull()?.get()?.takeUnless { it.isFinishing || it.isDestroyed }, ::done)
                    else -> adsProvider.initialize(app, config, debug, ::done)
                }
            } catch (_: Exception) { done(WingError(WingErrorCode.MODULE_INIT_FAILED, id, "initialize")) }
            catch (_: LinkageError) { done(WingError(WingErrorCode.MODULE_INIT_FAILED, id, "initialize")) }
        }
        updateCapabilities()
    }
    private fun clearModuleErrors(id: String) {
        errors.removeAll { it.module == id && it.error in setOf(WingErrorCode.MODULE_INIT_FAILED, WingErrorCode.INIT_TIMEOUT) }
    }
    private fun updateCapabilities() {
        val state = StatePolicy.initialization(modules.values, snapshot?.source == "remote", errors.isNotEmpty())
        if (state == WingInitState.READY) retryAttempt = 0
        if (!needsRecovery()) stopRecovery()
        publish(state)
        // Each ready module can work even while another module is still initializing.
        drain(); preload()
        scheduleRecovery()
    }
    private fun publish(state: WingInitState) {
        val next = WingInitReport(state, java.util.Collections.unmodifiableMap(LinkedHashMap(modules)),
            snapshot?.source, snapshot?.config?.digest, java.util.Collections.unmodifiableList(ArrayList(errors)))
        if (next == report) return
        trace("stage=status state=$state modules=$modules")
        report = next
        listeners.toList().forEach { safe { it.onChanged(report) } }
    }
    private fun complete() { val result = report; pending.toList().also { pending.clear() }.forEach { safe { it.onComplete(result) } } }
    private fun drain() {
        if (stopped) return
        val ready = modules.toMap()
        val scope = snapshot?.config?.let(::revenueScope) ?: return
        main.removeCallbacks(revenueRetry)
        io.execute {
            var nextRetry: Long? = null
            for (provider in listOf(firebase, af)) {
                if (ready[provider.id] != WingModuleState.READY) continue
                val next = ledger.drain(provider.id, scope) {
                    provider.submit(it)
                    trace("stage=revenue.handoff target=${provider.id} event=${it.name} event_id=${it.reportingId} amount=${it.amount} currency=${it.currency} acknowledgement=${if (provider.id == "firebase") "unavailable" else "asynchronous"}")
                }
                if (next != null) nextRetry = minOf(nextRetry ?: next, next)
            }
            val retryAt = nextRetry
            dispatch {
                if (!stopped && snapshot?.config?.let(::revenueScope) == scope) {
                    main.removeCallbacks(revenueRetry)
                    if (retryAt != null) main.postDelayed(revenueRetry, (retryAt - System.currentTimeMillis()).coerceAtLeast(1))
                }
            }
        }
    }
    private fun paid(value: PaidImpression) = dispatch {
        if (stopped) return@dispatch
        val config = snapshot?.config ?: return@dispatch
        val user = userId
        // Capture both inputs on the main thread before queueing storage work. Later callbacks
        // and refreshes must not recalculate this impression or any existing outbox payload.
        val currentAttribution = attribution
        val policy = config.revenueRules.select(currentAttribution, config.policy)
        if (value.type == WingAdType.REWARDED || value.type == WingAdType.INTERSTITIAL) {
            trace("stage=revenue.policy config=${config.digest.take(12)} status=${currentAttribution.status} media_source=${DebugDiagnostics.sanitize(currentAttribution.mediaSource ?: "unavailable")} rule=${DebugDiagnostics.sanitize(config.revenueRules.matchingKey(currentAttribution) ?: "product_default")} deduction=${policy.deductionPercent} threshold=${policy.threshold}")
        }
        val targets = setOf("firebase", "appsflyer")
        io.execute {
            ledger.record(revenueScope(config), value, policy, user, targets)
            dispatch { drain() }
        }
    }
    private fun revenueScope(config: WingConfig) = "${config.productCode}:${app.packageName}:$installId:${config.identityDigest}"
    fun placements(type: WingAdType) = snapshot?.config?.placements?.filter { it.type == type } ?: emptyList()
    fun createAd(type: WingAdType, placement: WingAdPlacement?): WingAd = adCoordinator.create(type, placement)
    private fun preload() {
        if (!foreground) return
        activeActivity?.get()?.let(adCoordinator::preload)
    }
    private fun resumePreload() {
        main.post {
            val host = activeActivity?.get()
            if (!stopped && host != null && resumedActivities.any { it.get() === host }) preload()
        }
    }
    private fun refreshConfig() {
        if (lastRefresh != 0L && SystemClock.elapsedRealtime() - lastRefresh < 60_000) return
        startRefresh()
    }
    private fun startRefresh() {
        val now = SystemClock.elapsedRealtime()
        if (stopped || fetchingConfig || now < retryNotBefore) return
        cancelRetry()
        lastRefresh = now; fetchingConfig = true
        val token = ++generation
        requestConfig { value, error ->
            if (token != generation) return@requestConfig
            fetchingConfig = false
            if (error != null) {
                if (errors.none { it.code == error.code }) errors.add(error)
                diagnose(error)
                if (value != null && !recoveryBlocked() && (snapshot == null || WingModuleState.FAILED in modules.values)) {
                    // Retry failed modules only. Never replace a live configuration with older cache.
                    if (snapshot == null) snapshot = value
                    startModules()
                    complete()
                    return@requestConfig
                }
                publish(StatePolicy.initialization(modules.values, snapshot?.source == "remote", true))
                complete(); scheduleRecovery(); return@requestConfig
            }
            if (value == null || value.source != "remote") { complete(); return@requestConfig }
            snapshot = value; errors.clear()
            adCoordinator.reconcile()
            startModules()
            complete()
        }
    }
    private fun needsRecovery() = errors.isNotEmpty() || WingModuleState.FAILED in modules.values
    private fun recoveryBlocked() = errors.any { it.error in identityFailures || it.error == WingErrorCode.PROTOCOL_UNSUPPORTED }
    private fun cancelRetry() {
        recovery?.let(main::removeCallbacks)
        recovery = null
    }
    private fun stopRecovery() {
        cancelRetry()
        recoveryNetwork.stop()
    }
    private fun scheduleRecovery(expedite: Boolean = false) {
        if (recoveryBlocked()) { stopRecovery(); return }
        if (stopped || !foreground || fetchingConfig || !needsRecovery()) return
        recoveryNetwork.start()
        if (!expedite && recovery != null) return
        val now = SystemClock.elapsedRealtime()
        val backoff = recoveryDelays.getOrNull(retryAttempt)
        // Foreground/network signals can bring a retry forward. Once the burst is
        // exhausted only a new signal or the regular refresh can trigger a request.
        val due = when {
            expedite -> lastRefresh + if (backoff == null) 60_000 else 1_000
            backoff != null -> now + backoff + (Math.random() * 250).toLong()
            else -> return
        }
        cancelRetry()
        val delay = maxOf(now, due, retryNotBefore) - now
        val task = Runnable {
            recovery = null
            if (stopped || !foreground || fetchingConfig || !needsRecovery()) return@Runnable
            if (retryAttempt < recoveryDelays.size) retryAttempt++
            startRefresh()
        }
        recovery = task
        trace("stage=config.recovery attempt=$retryAttempt delay_ms=$delay")
        main.postDelayed(task, delay)
    }
    override fun onActivityResumed(activity: Activity) {
        resumedActivities.removeAll { it.get() == null || it.get() === activity }
        resumedActivities.add(java.lang.ref.WeakReference(activity))
        if (!stopped) safe { af.onForeground(activity) }
        val enteringForeground = !foreground
        resumed++; foreground = true
        if (enteringForeground) scheduleRecovery(expedite = true)
        // Mediation SDK activities share this process. Never adopt their ad screens as
        // the host for a new preload while another fullscreen ad is being consumed.
        if (!adCoordinator.showing) activeActivity = java.lang.ref.WeakReference(activity)
        else adCoordinator.activityResumed(activity)
        main.removeCallbacks(refresh); main.post(refresh); preload()
    }
    override fun onActivityPaused(activity: Activity) {
        resumedActivities.removeAll { it.get() == null || it.get() === activity }
        resumed = (resumed - 1).coerceAtLeast(0)
        main.postDelayed({ if (resumed == 0) { foreground = false; main.removeCallbacks(refresh); stopRecovery() } }, 500)
    }
    override fun onActivityDestroyed(activity: Activity) {
        resumedActivities.removeAll { it.get() == null || it.get() === activity }
        adCoordinator.activityDestroyed(activity)
    }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    internal fun shutdown() {
        if (stopped) return
        stopped = true; generation++
        stopRecovery()
        resumedActivities.clear()
        moduleAttempts.keys.toList().forEach { moduleAttempts[it] = moduleAttempts.getValue(it) + 1 }
        app.unregisterActivityLifecycleCallbacks(this)
        main.removeCallbacksAndMessages(null)
        adCoordinator.shutdown()
        customEvents.close()
        network.shutdownNow()
        io.shutdown()
        io.awaitTermination(2, TimeUnit.SECONDS)
        ledger.close()
    }
}
