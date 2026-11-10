package com.lumawing.sdk.topon

import com.lumawing.sdk.api.*
import com.lumawing.sdk.core.DebugDiagnostics
import com.lumawing.sdk.core.PaidImpression
import com.secmtp.sdk.core.api.*
import java.math.BigDecimal
import java.util.Locale
import java.util.UUID

/** One instance per show, never a mutable "current listener" on the shared placement cache. */
internal class DisplayPaidRevenueListener(
    private val placement: WingAdPlacement,
    private val onPaid: (PaidImpression) -> Unit,
    private val observer: WingAdRevenueListener?,
    private val diagnose: (WingError) -> Unit,
) : ATAdRevenueListener {
    private val identity = DisplayRevenueIdentity()
    private val showRequestId = if (observer != null) UUID.randomUUID().toString() else null

    override fun onAdRevenuePaid(info: ATAdInfo) {
        if (observer == null) { standardRevenue(info); return }
        // Standard reporting is attempted first and remains independent of public parsing/delivery.
        try { standardRevenue(info) }
        catch (failure: Throwable) {
            diagnose(WingError(WingErrorCode.REVENUE_HANDOFF_FAILED, "topon", "revenue.standard",
                details = DebugDiagnostics.exception(failure)))
        }
        if (placement.type != WingAdType.REWARDED && placement.type != WingAdType.INTERSTITIAL) return
        try {
            val currency = info.currency.orEmpty().trim().uppercase(Locale.US)
            val amount = money(info.publisherRevenue)
            if (!currency.matches(Regex("[A-Z]{3}")) || amount == null) {
                diagnose(WingError(WingErrorCode.REVENUE_DATA_INVALID, "topon", "revenue.callback.value"))
                return
            }
            val vendorId = text(info.showId)
            val id = identity.id(vendorId)
            val actualPlacement = optionalText { info.placementId }
            val value = WingAdRevenue(
                showRequestId = checkNotNull(showRequestId),
                impressionId = "${placement.id}:$id",
                vendorImpressionId = vendorId,
                impressionIdIsFallback = identity.isFallback(id),
                requestedPlacementId = placement.id,
                placementId = actualPlacement,
                networkPlacementId = optionalText { info.networkPlacementId },
                adType = placement.type,
                amount = amount,
                currency = currency,
                amountUsd = if (currency == "USD") amount else runCatching { money(info.getPublisherRevenue(ATAdConst.CURRENCY.USD)) }.getOrNull(),
                networkName = optionalText { info.networkName },
                networkFirmId = runCatching { info.networkFirmId.takeIf { it >= 0 } }.getOrNull(),
                precision = optionalText { info.ecpmPrecision },
                // ATAdInfo's adSourceAdType is a format, NOT video/image creative evidence.
                creativeType = WingAdCreativeType.UNKNOWN,
            )
            observer.onRevenuePaid(value)
        } catch (failure: Throwable) {
            diagnose(WingError(WingErrorCode.REVENUE_CALLBACK_FAILED, "topon", "revenue.callback.snapshot",
                details = DebugDiagnostics.exception(failure)))
        }
    }

    /** Preserve 1.1.0 standard-event inputs, including eCPM conversion and splash exclusion. */
    private fun standardRevenue(info: ATAdInfo) {
        if (placement.type == WingAdType.APP_OPEN) return
        val raw = info.ecpm
        if (!raw.isFinite() || raw < 0) return
        val currency = info.currency.orEmpty().trim().uppercase(Locale.US)
        val usdEcpm = runCatching { info.getEcpm(ATAdConst.CURRENCY.USD) }.getOrNull()?.takeIf { it.isFinite() && it >= 0 }
            ?: raw.takeIf { currency == "USD" }
        val id = identity.id(info.showId)
        onPaid(PaidImpression("${placement.id}:$id", placement.id, placement.type, info.networkName.orEmpty(), currency,
            BigDecimal.valueOf(raw).movePointLeft(3), usdEcpm?.let { BigDecimal.valueOf(it).movePointLeft(3) },
            usdEcpm?.let(BigDecimal::valueOf), info.networkPlacementId))
    }

    private fun money(value: Double?): BigDecimal? = value?.takeIf { it.isFinite() && it >= 0 }?.let(BigDecimal::valueOf)
    private fun text(value: String?): String? = value?.takeIf { it.isNotBlank() }
    private fun optionalText(read: () -> String?): String? = runCatching { text(read()) }.getOrNull()
}
