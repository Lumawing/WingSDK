package com.lumawing.sdk.api

/** Read-only accepted configuration for local debugging. Contains unmasked credentials. */
class WingDebugConfig(
    val source: String,
    val fetchedAt: Long,
    val digest: String,
    val rawJson: String,
)
