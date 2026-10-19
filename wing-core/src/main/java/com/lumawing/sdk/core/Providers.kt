package com.lumawing.sdk.core

import android.app.Application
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
    fun submit(event: RevenueEvent)
}
interface AttributionProvider : AnalyticsProvider {
    fun observe(onResult: (WingAttributionResult) -> Unit, onError: (WingError) -> Unit)
}
interface AdsProvider {
    fun initialize(application: Application, config: WingConfig, debug: Boolean, complete: (WingError?) -> Unit)
    fun setDebug(enabled: Boolean)
    fun enterScenario(placement: WingAdPlacement) = Unit
    fun create(placement: WingAdPlacement, onPaid: (PaidImpression) -> Unit): WingAd
}
