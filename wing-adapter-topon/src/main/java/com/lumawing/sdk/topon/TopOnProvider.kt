package com.lumawing.sdk.topon

import android.app.*
import android.os.Handler
import android.os.Looper
import android.view.*
import android.widget.FrameLayout
import com.applovin.sdk.AppLovinSdk
import com.lumawing.sdk.api.*
import com.lumawing.sdk.core.*
import com.secmtp.sdk.core.api.*
import com.secmtp.sdk.interstitial.api.*
import com.secmtp.sdk.rewardvideo.api.*
import com.secmtp.sdk.splashad.api.*
import java.math.BigDecimal

class TopOnProvider : AdsProvider {
    private var application: Application? = null
    @Volatile private var debug = false
    private val main = Handler(Looper.getMainLooper())
    private val auto = mutableMapOf<String, TopOnAd>()
    private var rewardInitialized = false
    private var interstitialInitialized = false
    override fun initialize(application: Application, config: WingConfig, debug: Boolean, complete: (WingError?) -> Unit) {
        DebugDiagnostics.protect(config.topOnKey, config.afKey, config.firebase.apiKey)
        this.application = application
        setDebug(debug)
        ATSDK.init(application, config.topOnId, config.topOnKey, null, object : ATSDKInitListener {
            override fun onSuccess() { complete(null) }
            override fun onFail(message: String?) { complete(WingError(WingErrorCode.MODULE_INIT_FAILED, "topon", "initialize", true, if (this@TopOnProvider.debug) DebugDiagnostics.sanitize(message) else null)) }
        })
    }
    override fun setDebug(enabled: Boolean) {
        debug = enabled
        ATSDK.setNetworkLogDebug(enabled)
        application?.let { AppLovinSdk.getInstance(it).settings.setVerboseLogging(enabled) }
    }
    private fun dispatch(action: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action) }
    private val rewardLoads = object : ATRewardVideoAutoLoadListener {
        override fun onRewardVideoAutoLoaded(id: String) = dispatch { auto[id]?.loaded() }
        override fun onRewardVideoAutoLoadFail(id: String, error: AdError) = dispatch { auto[id]?.failed(error) }
    }
    private val interstitialLoads = object : ATInterstitialAutoLoadListener {
        override fun onInterstitialAutoLoaded(id: String) = dispatch { auto[id]?.loaded() }
        override fun onInterstitialAutoLoadFail(id: String, error: AdError) = dispatch { auto[id]?.failed(error) }
    }
    private fun register(ad: TopOnAd, activity: Activity) {
        val id = ad.placement.id
        if (auto[id] === ad) return
        check(auto[id] == null) { "duplicate_placement_owner" }
        auto[id] = ad
        try {
            if (ad.placement.type == WingAdType.REWARDED) {
                if (!rewardInitialized) {
                    ATRewardVideoAutoAd.init(activity, arrayOf(id), rewardLoads); rewardInitialized = true
                } else ATRewardVideoAutoAd.addPlacementId(id)
            } else {
                if (!interstitialInitialized) {
                    ATInterstitialAutoAd.init(activity, arrayOf(id), interstitialLoads); interstitialInitialized = true
                } else ATInterstitialAutoAd.addPlacementId(id)
            }
        } catch (failure: Throwable) { unregister(ad); throw failure }
    }
    private fun unregister(ad: TopOnAd) {
        val id = ad.placement.id
        if (auto[id] !== ad) return
        auto.remove(id)
        if (ad.placement.type == WingAdType.REWARDED) ATRewardVideoAutoAd.removePlacementId(id)
        else ATInterstitialAutoAd.removePlacementId(id)
    }
    override fun enterScenario(placement: WingAdPlacement) {
        when (placement.type) {
            WingAdType.REWARDED -> ATRewardVideoAutoAd.entryAdScenario(placement.id, null)
            WingAdType.INTERSTITIAL -> ATInterstitialAutoAd.entryAdScenario(placement.id, null)
            WingAdType.APP_OPEN -> {
                // This TopOn version exposes only an instance API for splash arrivals.
                // Count even a show attempt without a loaded slot, without loading an ad.
                val reporter = ATSplashAd(checkNotNull(application), placement.id, null, 6_000)
                try { reporter.entryAdScenario(null) } finally { reporter.destroyAd() }
            }
            else -> Unit
        }
    }
    override fun enterScenario(placement: WingAdPlacement, ad: WingAd?) {
        if (placement.type == WingAdType.APP_OPEN && (ad as? TopOnAd)?.enterSplashScenario() == true) return
        enterScenario(placement)
    }
    override fun create(placement: WingAdPlacement, onPaid: (PaidImpression) -> Unit): WingAd {
        check(application != null) { "not_ready" }
        if (placement.type == WingAdType.BANNER || placement.type == WingAdType.NATIVE) fail(WingErrorCode.AD_TYPE_UNSUPPORTED, "ads")
        return TopOnAd(placement, onPaid, { debug }, ::register, ::unregister)
    }
}

private class TopOnAd(val placement: WingAdPlacement,
    private val onPaid: (PaidImpression) -> Unit, private val debug: () -> Boolean,
    private val register: (TopOnAd, Activity) -> Unit, private val unregister: (TopOnAd) -> Unit) : WingAd {
    private var loadListener: WingAdListener? = null
    private var showListener: WingAdListener? = null
    private var splash: ATSplashAd? = null
    private var splashOverlay: FrameLayout? = null
    private var closed = false
    fun enterSplashScenario(): Boolean {
        val ad = splash?.takeUnless { closed } ?: return false
        ad.entryAdScenario(null)
        return true
    }
    private fun revenueForDisplay(): ATAdRevenueListener {
        val identity = DisplayRevenueIdentity()
        return object : ATAdRevenueListener {
            override fun onAdRevenuePaid(info: ATAdInfo) {
                if (placement.type == WingAdType.APP_OPEN) return
                val raw = info.ecpm
                if (!raw.isFinite() || raw < 0) return
                val currency = info.currency.orEmpty().trim().uppercase(java.util.Locale.US)
                val usdEcpm = runCatching { info.getEcpm(ATAdConst.CURRENCY.USD) }.getOrNull()?.takeIf { it.isFinite() && it >= 0 }
                    ?: raw.takeIf { currency == "USD" }
                val id = identity.id(info.showId)
                onPaid(PaidImpression("${placement.id}:$id", placement.id, placement.type, info.networkName.orEmpty(), currency,
                    BigDecimal.valueOf(raw).movePointLeft(3), usdEcpm?.let { BigDecimal.valueOf(it).movePointLeft(3) }, usdEcpm?.let(BigDecimal::valueOf), info.networkPlacementId))
            }
        }
    }
    fun loaded() { if (!closed) loadListener?.onLoaded() }
    fun failed(error: AdError) { if (!closed) loadListener?.onError(TopOnErrors.load(error.code, detail(error))) }
    private fun detail(error: AdError?): String? = if (debug() && error != null) {
        TopOnDiagnostics.details(placement, error)
    } else null
    override fun load(activity: Activity, listener: WingAdListener) {
        check(!closed)
        loadListener = listener
        when (placement.type) {
            WingAdType.REWARDED, WingAdType.INTERSTITIAL -> register(this, activity)
            WingAdType.APP_OPEN -> {
                val ad = splash ?: ATSplashAd(activity, placement.id, object : ATSplashAdListener {
                    override fun onAdLoaded(isTimeout: Boolean) { if (!isTimeout) loaded() }
                    override fun onAdLoadTimeout() { if (!closed) loadListener?.onError(WingError(WingErrorCode.AD_LOAD_TIMEOUT, "topon", "load", true)) }
                    override fun onNoAdError(error: AdError) = failed(error)
                    override fun onAdShow(info: ATAdInfo) { if (!closed) showListener?.onShown() }
                    override fun onAdClick(info: ATAdInfo) { if (!closed) showListener?.onClicked() }
                    override fun onAdDismiss(info: ATAdInfo, extra: ATSplashAdExtraInfo) { if (!closed) showListener?.onClosed() }
                }, 6_000).also { splash = it }
                ad.loadAd()
            }
            else -> fail(WingErrorCode.AD_TYPE_UNSUPPORTED, "ads")
        }
    }
    override fun getAvailability(): WingAdAvailability {
        val ready = !closed && when (placement.type) {
            WingAdType.REWARDED -> ATRewardVideoAutoAd.isAdReady(placement.id)
            WingAdType.INTERSTITIAL -> ATInterstitialAutoAd.isAdReady(placement.id)
            WingAdType.APP_OPEN -> splash?.isAdReady == true
            else -> false
        }
        return WingAdAvailability(true, ready, if (ready) null else WingError(WingErrorCode.AD_NOT_READY, "topon"))
    }
    override fun show(activity: Activity, container: ViewGroup?, listener: WingAdListener) {
        check(!closed)
        // Each vendor event listener captures one Wing display session, including delayed reward callbacks.
        when (placement.type) {
            WingAdType.REWARDED -> ATRewardVideoAutoAd.show(activity, placement.id, ATShowConfig.Builder().build(), object : ATRewardVideoAutoEventListener() {
                override fun onRewardedVideoAdPlayStart(info: ATAdInfo) = listener.onShown()
                override fun onRewardedVideoAdPlayEnd(info: ATAdInfo) = Unit
                override fun onRewardedVideoAdPlayFailed(error: AdError, info: ATAdInfo) = listener.onError(TopOnErrors.show(error.code, detail(error)))
                override fun onRewardedVideoAdClosed(info: ATAdInfo) = listener.onClosed()
                override fun onRewardedVideoAdPlayClicked(info: ATAdInfo) = listener.onClicked()
                override fun onReward(info: ATAdInfo) = listener.onReward()
            }, revenueForDisplay())
            WingAdType.INTERSTITIAL -> ATInterstitialAutoAd.show(activity, placement.id, ATShowConfig.Builder().build(), object : ATInterstitialAutoEventListener() {
                override fun onInterstitialAdClicked(info: ATAdInfo) = listener.onClicked()
                override fun onInterstitialAdShow(info: ATAdInfo) = listener.onShown()
                override fun onInterstitialAdClose(info: ATAdInfo) = listener.onClosed()
                override fun onInterstitialAdVideoStart(info: ATAdInfo) = Unit
                override fun onInterstitialAdVideoEnd(info: ATAdInfo) = Unit
                override fun onInterstitialAdVideoError(error: AdError) = listener.onError(TopOnErrors.show(error.code, detail(error)))
            }, revenueForDisplay())
            WingAdType.APP_OPEN -> {
                showListener = listener
                val host = container ?: FrameLayout(activity).also { overlay ->
                    splashOverlay = overlay
                    (activity.window.decorView as ViewGroup).addView(overlay, ViewGroup.LayoutParams(-1, -1))
                }
                splash!!.show(activity, host)
            }
            else -> fail(WingErrorCode.AD_TYPE_UNSUPPORTED, "ads")
        }
    }
    override fun close() {
        if (closed) return
        closed = true
        (splashOverlay?.parent as? ViewGroup)?.removeView(splashOverlay); splashOverlay = null
        splash?.destroyAd(); splash = null
        if (placement.type == WingAdType.REWARDED || placement.type == WingAdType.INTERSTITIAL) unregister(this)
        loadListener = null; showListener = null
    }
}
