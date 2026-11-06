package com.lumawing.sdk

import android.app.Application
import com.lumawing.sdk.api.*
import com.lumawing.sdk.appsflyer.AppsFlyerProvider
import com.lumawing.sdk.core.WingEngine
import com.lumawing.sdk.core.InitializationDispatcher
import com.lumawing.sdk.core.DebugDiagnostics
import com.lumawing.sdk.core.CustomEventValidation
import com.lumawing.sdk.core.ConversionDataListeners
import com.lumawing.sdk.firebase.FirebaseProvider
import com.lumawing.sdk.topon.TopOnProvider
import com.lumawing.sdk.wingsdk.BuildConfig

/** Public entry point; no vendor classes appear in its signatures. */
object WingSDK {
    const val VERSION = BuildConfig.WING_VERSION
    @Volatile private var engine: WingEngine? = null
    private val initialization = InitializationDispatcher()
    @Volatile private var initialReport = WingInitReport()
    @Volatile private var debug = false
    private var userId: String? = null
    private val statusListeners = mutableListOf<DeferredStatus>()
    private val attributionListeners = mutableListOf<DeferredAttribution>()
    private val conversionDataListeners = ConversionDataListeners()
    @JvmStatic @Synchronized fun setDebugEnabled(enabled: Boolean) { debug = enabled; engine?.setDebug(enabled) }
    @JvmStatic @Synchronized fun setUserId(value: String) { userId = value; engine?.setUserId(value) }
    @JvmStatic @Synchronized fun clearUserId() { userId = null; engine?.setUserId(null) }
    /** Starts configuration and independent modules. The optional callback reports the first configuration attempt. */
    @JvmStatic @JvmOverloads @Synchronized fun initialize(application: Application, listener: WingInitListener? = null) {
        initialization.dispatch(application, { error ->
            synchronized(this) {
                initialReport = WingInitReport(WingInitState.FAILED, errors = listOf(error))
                if (debug) android.util.Log.e("WingSDK", "${error.code} module=core stage=initialize")
                else android.util.Log.e("WingSDK", error.code)
                statusListeners.forEach { it.notifyInitial() }
                listener?.let { runCatching { it.onComplete(initialReport) } }
            }
        }) {
            synchronized(this) {
                val af = if (engine == null) AppsFlyerProvider().also {
                    it.observeConversionData(conversionDataListeners::success, conversionDataListeners::error,
                        conversionDataListeners::hasListeners)
                } else null
                val current = engine ?: WingEngine(application, FirebaseProvider(), af!!, TopOnProvider()).also {
                    engine = it; it.setDebug(debug); it.setUserId(userId)
                    statusListeners.forEach { deferred -> deferred.attach(it) }
                    attributionListeners.forEach { deferred -> deferred.attach(it) }
                    statusListeners.clear(); attributionListeners.clear()
                }
                current.initialize(listener)
            }
        }
    }
    @JvmStatic fun getStatus(): WingInitReport = engine?.getStatus() ?: initialReport
    /** Full accepted config, including credentials; null before config is available or when Debug is off. */
    @JvmStatic fun getDebugConfig(): WingDebugConfig? = engine?.getDebugConfig()
    @JvmStatic fun getAttribution(): WingAttributionResult = engine?.getAttribution() ?: WingAttributionResult()
    /** Register in Application before initialize. Live GCD events, delivered on the main thread. */
    @JvmStatic fun addConversionDataListener(listener: WingConversionDataListener): WingSubscription =
        conversionDataListeners.add(listener)
    @JvmStatic @Synchronized fun addStatusListener(listener: WingStatusListener): WingSubscription {
        return engine?.addStatusListener(listener) ?: DeferredStatus(listener).also {
            statusListeners.add(it); it.notifyInitial()
        }
    }
    @JvmStatic @Synchronized fun addAttributionListener(listener: WingAttributionListener): WingSubscription {
        return engine?.addAttributionListener(listener) ?: DeferredAttribution(listener).also {
            attributionListeners.add(it); it.notifyInitial()
        }
    }
    @JvmStatic fun getPlacements(type: WingAdType): List<WingAdPlacement> = engine?.placements(type) ?: emptyList()
    @JvmStatic @JvmOverloads fun createAd(type: WingAdType, placement: WingAdPlacement? = null): WingAd =
        if (type == WingAdType.BANNER || type == WingAdType.NATIVE) NotReadyAd(type, placement, WingErrorCode.AD_TYPE_UNSUPPORTED)
        else engine?.createAd(type, placement) ?: NotReadyAd(type, placement)
    @JvmStatic @JvmOverloads fun rewarded(placement: WingAdPlacement? = null) = createAd(WingAdType.REWARDED, placement)
    @JvmStatic @JvmOverloads fun interstitial(placement: WingAdPlacement? = null) = createAd(WingAdType.INTERSTITIAL, placement)
    @JvmStatic @JvmOverloads fun appOpen(placement: WingAdPlacement? = null) = createAd(WingAdType.APP_OPEN, placement)
    @JvmStatic @JvmOverloads fun banner(placement: WingAdPlacement? = null) = createAd(WingAdType.BANNER, placement)
    @JvmStatic @JvmOverloads fun nativeAd(placement: WingAdPlacement? = null) = createAd(WingAdType.NATIVE, placement)
    /** Sends once to the Wing event service. Immediate rejection has no asynchronous callback. */
    @JvmStatic @JvmOverloads fun trackEvent(name: String?, parameters: Map<String, *>? = emptyMap<String, Any>(),
        listener: WingEventListener? = null): WingEventSubmitResult {
        engine?.let { return it.trackEvent(name, parameters, listener) }
        val error = CustomEventValidation.error(name, parameters)
            ?: WingError(WingErrorCode.EVENT_NOT_READY, "events", "submit")
        if (debug) DebugDiagnostics.lines(error).forEach { android.util.Log.e("WingSDK", it) }
        else android.util.Log.e("WingSDK", error.code)
        return WingEventSubmitResult(error)
    }
    private class DeferredStatus(val listener: WingStatusListener) : WingSubscription {
        private var closed = false; private var actual: WingSubscription? = null
        fun notifyInitial() { android.os.Handler(android.os.Looper.getMainLooper()).post { synchronized(this) { if (!closed && actual == null) runCatching { listener.onChanged(getStatus()) } } } }
        @Synchronized fun attach(engine: WingEngine) { if (!closed) actual = engine.addStatusListener(listener) }
        @Synchronized override fun close() { closed = true; actual?.close() }
    }
    private class DeferredAttribution(val listener: WingAttributionListener) : WingSubscription {
        private var closed = false; private var actual: WingSubscription? = null
        fun notifyInitial() { android.os.Handler(android.os.Looper.getMainLooper()).post { synchronized(this) { if (!closed && actual == null) runCatching { listener.onChanged(WingAttributionResult()) } } } }
        @Synchronized fun attach(engine: WingEngine) { if (!closed) actual = engine.addAttributionListener(listener) }
        @Synchronized override fun close() { closed = true; actual?.close() }
    }
    private class NotReadyAd(private val type: WingAdType, private val placement: WingAdPlacement?, code: WingErrorCode = WingErrorCode.SDK_NOT_READY) : WingAd {
        private val error = WingError(code, "ads")
        override fun load(activity: android.app.Activity, listener: WingAdListener) = deliver(listener, "load")
        override fun show(activity: android.app.Activity, container: android.view.ViewGroup?, listener: WingAdListener) = deliver(listener, "show")
        override fun getAvailability() = WingAdAvailability(false, false, DebugDiagnostics.adError(error, type, "availability", placement))
        override fun close() = Unit
        private fun deliver(listener: WingAdListener, operation: String) {
            val problem = DebugDiagnostics.adError(error, type, operation, placement)
            android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { listener.onError(problem) } }
            if (debug) DebugDiagnostics.lines(problem).forEach { android.util.Log.e("WingSDK", it) }
            else android.util.Log.e("WingSDK", problem.code)
        }
    }
}
