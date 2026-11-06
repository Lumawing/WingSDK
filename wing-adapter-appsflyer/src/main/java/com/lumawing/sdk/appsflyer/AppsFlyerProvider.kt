package com.lumawing.sdk.appsflyer

import android.app.Application
import android.app.Activity
import com.appsflyer.*
import com.appsflyer.attribution.AppsFlyerRequestListener
import com.lumawing.sdk.api.*
import com.lumawing.sdk.core.*

class AppsFlyerProvider : AttributionProvider {
    override val id = "appsflyer"
    private val sdk get() = AppsFlyerLib.getInstance()
    @Volatile private var application: Application? = null
    @Volatile private var initialized = false
    private val startup = ForegroundStart { sdk.start(it) }
    @Volatile internal var diagnosticDebug = false
    @Volatile private var submission: (RevenueEvent, Int?, String?) -> Unit = { _, _, _ -> }
    override fun observeSubmission(observer: (RevenueEvent, Int?) -> Unit) { submission = { event, code, _ -> observer(event, code) } }
    override fun observeSubmissionDetails(observer: (RevenueEvent, Int?, String?) -> Unit) { submission = observer }
    private var userId: String? = null
    private var result: (WingAttributionResult) -> Unit = {}
    private var error: (WingError) -> Unit = {}
    private var conversionResult: (Map<String, Any?>) -> Unit = {}
    private var conversionError: (WingError) -> Unit = {}
    private var conversionActive: () -> Boolean = { false }
    override fun observe(onResult: (WingAttributionResult) -> Unit, onError: (WingError) -> Unit) { result = onResult; error = onError }
    override fun observeConversionData(onResult: (Map<String, Any?>) -> Unit, onError: (WingError) -> Unit) =
        observeConversionData(onResult, onError) { true }
    override fun observeConversionData(onResult: (Map<String, Any?>) -> Unit, onError: (WingError) -> Unit,
                                       isActive: () -> Boolean) {
        conversionResult = onResult; conversionError = onError; conversionActive = isActive
    }
    internal fun conversionListener(): AppsFlyerConversionListener = object : AppsFlyerConversionListener {
        override fun onConversionDataSuccess(data: MutableMap<String, Any>?) {
            if (data == null) {
                runCatching { if (conversionActive()) conversionError(WingError(WingErrorCode.ATTRIBUTION_DATA_INVALID, id, "conversion")) }
                error(WingError(WingErrorCode.ATTRIBUTION_DATA_INVALID, id, "attribution", details = if (diagnosticDebug) "reason=unrecognized_af_status" else null))
                return
            }
            // Forward before summary validation. UDL/GCD fields are useful even without af_status.
            runCatching { if (conversionActive()) conversionResult(ConversionDataSnapshot.copy(data)) }
            val organic = when ((data["af_status"] as? String)?.lowercase()) {
                "organic" -> WingAttributionStatus.ORGANIC
                "non-organic" -> WingAttributionStatus.NON_ORGANIC
                else -> { runCatching { error(WingError(WingErrorCode.ATTRIBUTION_DATA_INVALID, id, "attribution", details = if (diagnosticDebug) "reason=unrecognized_af_status" else null)) }; return }
            }
            runCatching { result(WingAttributionResult(organic, data["media_source"]?.toString(), data["campaign"]?.toString(), "provider", System.currentTimeMillis())) }
        }
        override fun onConversionDataFail(message: String?) {
            val failure = attributionFailure(message)
            runCatching { if (conversionActive()) conversionError(failure) }; error(failure)
        }
        override fun onAppOpenAttribution(data: MutableMap<String, String>?) = Unit
        override fun onAttributionFailure(message: String?) = Unit
    }
    override fun initialize(application: Application, config: WingConfig, debug: Boolean, complete: (WingError?) -> Unit) {
        initialize(application, config, debug, null, complete)
    }
    override fun onForeground(activity: Activity) = startup.onForeground(activity)
    override fun initialize(application: Application, config: WingConfig, debug: Boolean, activity: Activity?, complete: (WingError?) -> Unit) {
        try {
            diagnosticDebug = debug
            DebugDiagnostics.protect(config.afKey, config.firebase.apiKey, config.topOnKey)
            this.application = application
            sdk.setDebugLog(debug)
            if (!initialized) {
                sdk.init(config.afKey, conversionListener(), application)
                setUserId(userId); initialized = true
            }
            // Config is fetched asynchronously, often after the first onResume. The Activity
            // context lets AF send the install immediately instead of waiting for another resume.
            startup.arm(activity) { failure ->
                complete(failure?.let { WingError(WingErrorCode.MODULE_INIT_FAILED, id, "start",
                    details = if (diagnosticDebug) DebugDiagnostics.exception(it) else null) })
            }
        } catch (failure: Exception) { complete(WingError(WingErrorCode.MODULE_INIT_FAILED, id, "initialize", details = if (diagnosticDebug) DebugDiagnostics.exception(failure) else null)) }
    }
    override fun setDebug(enabled: Boolean) { diagnosticDebug = enabled; sdk.setDebugLog(enabled) }
    override fun setUserId(userId: String?) { this.userId = userId; sdk.setCustomerUserId(userId.orEmpty()) }
    override fun installationId(): String? {
        val app = application ?: return null
        return if (initialized) sdk.getAppsFlyerUID(app)?.takeIf { it.isNotBlank() } else null
    }
    override fun submit(event: RevenueEvent) {
        val app = application ?: throw RevenueNotSubmittedException()
        sdk.logEvent(app, event.name, revenueParameters(event), submissionListener(event))
    }
    internal fun attributionFailure(message: String?) = WingError(WingErrorCode.ATTRIBUTION_REQUEST_FAILED, id, "attribution", true,
        if (diagnosticDebug) "vendor_code=not_provided vendor_message=${DebugDiagnostics.sanitize(message ?: "not_provided")}" else null)
    internal fun submissionListener(event: RevenueEvent): AppsFlyerRequestListener = object : AppsFlyerRequestListener {
            override fun onSuccess() { runCatching { submission(event, null, null) } }
            override fun onError(code: Int, description: String) {
                // AF owns its offline/network retries. Never re-enqueue from this callback.
                runCatching { submission(event, code, if (diagnosticDebug) DebugDiagnostics.sanitize(description) else null) }
            }
    }
    internal fun revenueParameters(event: RevenueEvent): Map<String, Any> {
        val parameters = hashMapOf<String, Any>("af_currency" to event.currency, "wing_event_id" to event.reportingId)
        // Both standard events retain the established AceDrama revenue field contract.
        parameters["af_revenue"] = event.amount.toDouble()
        event.userId?.let { parameters["wing_user_id"] = it }
        if (!event.cumulative) {
            parameters["ad_platform"] = "TopOn"; parameters["ad_source"] = event.network.orEmpty()
            parameters["ad_type"] = event.type.orEmpty(); parameters["ad_placement"] = event.placement.orEmpty()
            event.networkPlacement?.let { parameters["ad_unit_id"] = it }
        }
        return parameters
    }
}
