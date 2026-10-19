package com.lumawing.sdk.appsflyer

import android.app.Application
import com.appsflyer.*
import com.appsflyer.attribution.AppsFlyerRequestListener
import com.lumawing.sdk.api.*
import com.lumawing.sdk.core.*

class AppsFlyerProvider : AttributionProvider {
    override val id = "appsflyer"
    private val sdk get() = AppsFlyerLib.getInstance()
    private var application: Application? = null
    private var started = false
    @Volatile private var submission: (RevenueEvent, Int?) -> Unit = { _, _ -> }
    override fun observeSubmission(observer: (RevenueEvent, Int?) -> Unit) { submission = observer }
    private var userId: String? = null
    private var result: (WingAttributionResult) -> Unit = {}
    private var error: (WingError) -> Unit = {}
    override fun observe(onResult: (WingAttributionResult) -> Unit, onError: (WingError) -> Unit) { result = onResult; error = onError }
    override fun initialize(application: Application, config: WingConfig, debug: Boolean, complete: (WingError?) -> Unit) {
        try {
            this.application = application
            sdk.setDebugLog(debug)
            if (!started) {
                sdk.init(config.afKey, object : AppsFlyerConversionListener {
                    override fun onConversionDataSuccess(data: MutableMap<String, Any>?) {
                        val organic = when ((data?.get("af_status") as? String)?.lowercase()) {
                            "organic" -> WingAttributionStatus.ORGANIC
                            "non-organic" -> WingAttributionStatus.NON_ORGANIC
                            else -> { error(WingError(WingErrorCode.ATTRIBUTION_DATA_INVALID, id)); return }
                        }
                        result(WingAttributionResult(organic, data["media_source"]?.toString(), data["campaign"]?.toString(), "provider", System.currentTimeMillis()))
                    }
                    override fun onConversionDataFail(message: String?) { error(WingError(WingErrorCode.ATTRIBUTION_REQUEST_FAILED, id, "attribution", true)) }
                    override fun onAppOpenAttribution(data: MutableMap<String, String>?) = Unit
                    override fun onAttributionFailure(message: String?) = Unit
                }, application)
                setUserId(userId); sdk.start(application); started = true
            }
            complete(null)
        } catch (_: Exception) { complete(WingError(WingErrorCode.MODULE_INIT_FAILED, id, "initialize")) }
    }
    override fun setDebug(enabled: Boolean) { sdk.setDebugLog(enabled) }
    override fun setUserId(userId: String?) { this.userId = userId; sdk.setCustomerUserId(userId.orEmpty()) }
    override fun submit(event: RevenueEvent) {
        val app = application ?: throw RevenueNotSubmittedException()
        sdk.logEvent(app, event.name, revenueParameters(event), submissionListener(event))
    }
    internal fun submissionListener(event: RevenueEvent): AppsFlyerRequestListener = object : AppsFlyerRequestListener {
            override fun onSuccess() { runCatching { submission(event, null) } }
            override fun onError(code: Int, description: String) {
                // AF owns its offline/network retries. Never re-enqueue from this callback.
                runCatching { submission(event, code) }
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
