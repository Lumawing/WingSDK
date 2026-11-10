package com.lumawing.sdk.topon

import java.util.UUID

/** A load/request can serve several displays. Its request ID must not deduplicate income. */
internal class DisplayRevenueIdentity {
    private val fallback = "session:${UUID.randomUUID()}"
    private var fallbackUsed = false
    private var firstShowId: String? = null
    private var lastIdentity: String? = null
    fun isFallback(id: String): Boolean = id == fallback
    @Synchronized fun id(showId: String?): String {
        if (!showId.isNullOrBlank()) {
            if (firstShowId == null) firstShowId = showId
            // Enrich an initially missing ID without double-counting its first impression.
            // Distinct named impressions (e.g. vendor repeat-play) must remain distinct.
            return (if (fallbackUsed && showId == firstShowId) fallback else showId).also { lastIdentity = it }
        }
        return lastIdentity ?: fallback.also { fallbackUsed = true; lastIdentity = it }
    }
}
