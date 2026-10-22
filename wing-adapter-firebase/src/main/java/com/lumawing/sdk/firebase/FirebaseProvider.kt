package com.lumawing.sdk.firebase

import android.app.Application
import android.os.Bundle
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.analytics.FirebaseAnalytics
import com.lumawing.sdk.api.*
import com.lumawing.sdk.core.*

class FirebaseProvider : AnalyticsProvider {
    override val id = "firebase"
    private var analytics: FirebaseAnalytics? = null
    private var userId: String? = null
    override fun initialize(application: Application, config: WingConfig, debug: Boolean, complete: (WingError?) -> Unit) {
        DebugDiagnostics.protect(config.firebase.apiKey, config.afKey, config.topOnKey)
        try {
            val existing = FirebaseApp.getApps(application).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
            if (existing != null && (existing.options.applicationId != config.firebase.appId || existing.options.projectId != config.firebase.projectId)) {
                complete(WingError(WingErrorCode.CONFIG_IDENTITY_REBUILD_REQUIRED, id, "initialize")); return
            }
            if (existing == null) {
                FirebaseApp.initializeApp(application, FirebaseOptions.Builder().setApplicationId(config.firebase.appId)
                    .setApiKey(config.firebase.apiKey).setProjectId(config.firebase.projectId)
                    .apply { config.firebase.senderId?.let(::setGcmSenderId); config.firebase.storageBucket?.let(::setStorageBucket) }.build())
            }
            analytics = FirebaseAnalytics.getInstance(application)
            analytics?.setAnalyticsCollectionEnabled(true); setUserId(userId); complete(null)
        } catch (failure: Exception) { complete(WingError(WingErrorCode.MODULE_INIT_FAILED, id, "initialize", details = if (debug) DebugDiagnostics.exception(failure) else null)) }
    }
    override fun setDebug(enabled: Boolean) = Unit // DebugView is controlled by the device property.
    override fun setUserId(userId: String?) { this.userId = userId; analytics?.setUserId(userId) }
    override fun submit(event: RevenueEvent) {
        val target = analytics ?: throw RevenueNotSubmittedException()
        target.logEvent(event.name, Bundle().apply {
            putDouble("value", event.amount.toDouble()); putString("currency", event.currency)
            putString("wing_event_id", event.reportingId)
            if (!event.cumulative) {
                putString("ad_platform", "TopOn"); putString("ad_source", event.network)
                putString("ad_format", event.type); putString("ad_unit_name", event.networkPlacement ?: event.placement)
            }
            event.userId?.let { putString("wing_user_id", it) }
        })
    }
}
