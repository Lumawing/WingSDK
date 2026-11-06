package com.lumawing.gradle

/** Firebase features share a default app: only the verified analytics/messaging graph is supported. */
internal object FirebaseModulePolicy {
    // Preserve 1.0.3's rejection set for hosts that do not opt into Messaging.
    private val legacyUnsupported = setOf("firebase-auth", "firebase-firestore", "firebase-database",
        "firebase-messaging", "firebase-crashlytics", "firebase-config", "firebase-perf")
    private val supported = setOf("firebase-bom", "firebase-analytics", "firebase-messaging",
        "firebase-common", "firebase-components", "firebase-annotations", "firebase-installations",
        "firebase-installations-interop", "firebase-measurement-connector", "firebase-datatransport",
        "firebase-encoders", "firebase-encoders-json", "firebase-encoders-proto", "firebase-iid-interop")

    fun unsupported(coordinates: List<String>): List<String> {
        val messaging = coordinates.any { it.startsWith("com.google.firebase:firebase-messaging:") }
        return coordinates.filter {
            val module = it.split(':').getOrNull(1)
            it.startsWith("com.google.firebase:") && if (messaging) module !in supported else module in legacyUnsupported
        }
    }
}
