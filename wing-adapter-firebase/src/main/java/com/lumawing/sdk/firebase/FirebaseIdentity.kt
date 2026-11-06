package com.lumawing.sdk.firebase

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.lumawing.sdk.api.WingErrorCode
import com.lumawing.sdk.core.FirebaseConfig
import com.lumawing.sdk.core.fail

internal object FirebaseIdentity {
    @Synchronized fun ensure(context: Context, config: FirebaseConfig): FirebaseApp {
        val existing = FirebaseApp.getApps(context).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
        if (existing != null) {
            val options = existing.options
            // Keep 1.0.3's reuse rule for analytics-only hosts. FCM needs the full identity.
            if (options.applicationId != config.appId || options.projectId != config.projectId ||
                (config.pushEnabled && (options.apiKey != config.apiKey || options.gcmSenderId != config.senderId))) {
                fail(WingErrorCode.CONFIG_IDENTITY_REBUILD_REQUIRED, "firebase", "initialize")
            }
            return existing
        }
        return FirebaseApp.initializeApp(context, FirebaseOptions.Builder().setApplicationId(config.appId)
            .setApiKey(config.apiKey).setProjectId(config.projectId)
            .apply { config.senderId?.let(::setGcmSenderId); config.storageBucket?.let(::setStorageBucket) }.build())
    }
}
