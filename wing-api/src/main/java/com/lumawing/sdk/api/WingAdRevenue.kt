package com.lumawing.sdk.api

import java.math.BigDecimal

/**
 * Optional, per-show revenue subscription. Pass it to the existing WingAd.show method.
 * Plain WingAdListener implementations keep their original behavior and lifetime.
 *
 * Only rewarded and interstitial ads are supported. Notifications originate from the
 * vendor's paid callback, run on the main thread, and are independent of Wing's standard
 * revenue events. No history is replayed and a throwing callback is not retried.
 *
 * A callback can follow onClosed/onError, including after another ad has started. Keep
 * business context in this listener, not mutable Activity state; enqueue network work.
 * Wing retains this optional subscription for up to five minutes after close/error,
 * with an absolute limit of thirty minutes from show. Process death/shutdown ends it.
 * Memory is bounded to 64 pending shows (oldest released first), 256 distinct exposures
 * per show and 4096 shared recent exposure IDs; reaching a show limit logs WING-5009.
 * Bounded in-process deduplication is not an end-to-end delivery guarantee: use the
 * impressionId for downstream idempotency. Missing vendor IDs have weaker guarantees.
 */
interface WingAdRevenueListener : WingAdListener {
    fun onRevenuePaid(info: WingAdRevenue)
}

/**
 * Immutable single-impression snapshot, before Wing filtering, deductions or accumulation.
 * amount is TopOn publisher_revenue in currency units (NOT eCPM or micros): do not divide
 * it by 1000. precision describes the vendor's valuation, not final settlement. Null
 * optional fields mean unavailable; zero amounts are valid. No exchange rate is guessed.
 *
 * showRequestId identifies one show invocation; distinct exposures in that invocation
 * have distinct impressionIds when the vendor provides them. requestedPlacementId is
 * the Wing/TopOn placement requested by the app; placementId is the vendor-reported
 * TopOn placement, and networkPlacementId is the downstream network's ad unit.
 */
data class WingAdRevenue(
    val showRequestId: String,
    val impressionId: String,
    val vendorImpressionId: String?,
    val impressionIdIsFallback: Boolean,
    val requestedPlacementId: String,
    val placementId: String?,
    val networkPlacementId: String?,
    val adType: WingAdType,
    val amount: BigDecimal,
    val currency: String,
    val amountUsd: BigDecimal?,
    val networkName: String?,
    val networkFirmId: Int?,
    val precision: String?,
    val creativeType: WingAdCreativeType = WingAdCreativeType.UNKNOWN,
) {
    val mediationPlatform: String get() = "topon"
    val amountSource: String get() = "publisher_revenue"
}

/** An interstitial's ad format does not identify its creative as video or image. */
enum class WingAdCreativeType { UNKNOWN, VIDEO, IMAGE }
