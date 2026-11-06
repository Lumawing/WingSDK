package com.lumawing.sdk.core

import android.app.Application
import android.app.Activity
import com.lumawing.sdk.api.*

/** Only throw before invoking the vendor: the event is definitely not submitted. */
class RevenueNotSubmittedException : IllegalStateException("provider_not_ready")

interface AnalyticsProvider {
    val id: String
    fun initialize(application: Application, config: WingConfig, debug: Boolean, complete: (WingError?) -> Unit)
    fun setDebug(enabled: Boolean)
    fun setUserId(userId: String?)
    /** The observer reports vendor acknowledgements, never requests Wing retries. */
    fun observeSubmission(observer: (RevenueEvent, Int?) -> Unit) = Unit
    /** Optional vendor description, for sanitized Debug diagnostics only. */
    fun observeSubmissionDetails(observer: (RevenueEvent, Int?, String?) -> Unit) {
        observeSubmission { event, code -> observer(event, code, null) }
    }
    fun submit(event: RevenueEvent)
}
interface AttributionProvider : AnalyticsProvider {
    /** AF installation ID, independent of conversion/attribution results. */
    fun installationId(): String? = null
    fun observe(onResult: (WingAttributionResult) -> Unit, onError: (WingError) -> Unit)
    fun observeConversionData(onResult: (Map<String, Any?>) -> Unit, onError: (WingError) -> Unit) = Unit
    fun observeConversionData(onResult: (Map<String, Any?>) -> Unit, onError: (WingError) -> Unit,
                              isActive: () -> Boolean) = observeConversionData(onResult, onError)
    /** Deferred initialization must start against an already-resumed Activity, if present. */
    fun initialize(application: Application, config: WingConfig, debug: Boolean, activity: Activity?, complete: (WingError?) -> Unit) =
        initialize(application, config, debug, complete)
    fun onForeground(activity: Activity) = Unit
}
interface AdsProvider {
    fun initialize(application: Application, config: WingConfig, debug: Boolean, complete: (WingError?) -> Unit)
    fun setDebug(enabled: Boolean)
    fun enterScenario(placement: WingAdPlacement) = Unit
    /** Reuse an existing vendor ad when its scene API is instance-based. No load is started. */
    fun enterScenario(placement: WingAdPlacement, ad: WingAd?) = enterScenario(placement)
    fun create(placement: WingAdPlacement, onPaid: (PaidImpression) -> Unit): WingAd
}
