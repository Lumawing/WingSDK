package com.lumawing.sdk.api

// WAITING_CONSENT is retained for development-version compatibility; runtime no longer emits it.
enum class WingInitState { NOT_STARTED, INITIALIZING, READY, DEGRADED, FAILED, WAITING_CONSENT, INACTIVE }
enum class WingModuleState { NOT_STARTED, WAITING_CONSENT, INITIALIZING, READY, DISABLED, FAILED }
data class WingInitReport @JvmOverloads constructor(
    val state: WingInitState = WingInitState.NOT_STARTED,
    val modules: Map<String, WingModuleState> = emptyMap(),
    val configSource: String? = null,
    val configDigest: String? = null,
    val errors: List<WingError> = emptyList(),
)
/** Optional first-configuration report; use WingStatusListener for subsequent module results. */
fun interface WingInitListener { fun onComplete(report: WingInitReport) }
fun interface WingStatusListener { fun onChanged(report: WingInitReport) }
fun interface WingSubscription : AutoCloseable { override fun close() }
enum class WingAttributionStatus { UNKNOWN, ORGANIC, NON_ORGANIC }
data class WingAttributionResult @JvmOverloads constructor(
    val status: WingAttributionStatus = WingAttributionStatus.UNKNOWN,
    val mediaSource: String? = null,
    val campaign: String? = null,
    val source: String = "unknown",
    val timestamp: Long = 0,
)
interface WingAttributionListener {
    fun onChanged(result: WingAttributionResult)
    fun onError(error: WingError) {}
}
/** Live vendor conversion callbacks only: register before initialize; no cached result is replayed. */
interface WingConversionDataListener {
    fun onSuccess(data: Map<String, @JvmSuppressWildcards Any?>)
    fun onError(error: WingError) {}
}
enum class WingAdType(val wireName: String) {
    REWARDED("rewarded"), INTERSTITIAL("interstitial"), APP_OPEN("app_open"), BANNER("banner"), NATIVE("native")
}
data class WingAdPlacement(val id: String, val type: WingAdType, val revision: String)
data class WingAdAvailability(val configured: Boolean, val ready: Boolean, val error: WingError?)
interface WingAdListener {
    fun onLoaded() {}
    fun onShown() {}
    fun onClicked() {}
    fun onReward() {}
    fun onClosed() {}
    fun onError(error: WingError) {}
}
/** accepted means a single asynchronous request was accepted, not server delivery. */
data class WingEventSubmitResult(val error: WingError?) { val accepted: Boolean get() = error == null }
/** Called on the main thread only for accepted submissions; null means HTTP 204. */
fun interface WingEventListener { fun onComplete(error: WingError?) }
