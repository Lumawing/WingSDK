package com.lumawing.sdk.topon

import android.app.Activity
import com.lumawing.sdk.api.*
import com.lumawing.sdk.core.PaidImpression
import com.secmtp.sdk.core.api.*
import com.secmtp.sdk.rewardvideo.api.*
import com.secmtp.sdk.interstitial.api.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Exercise the actual vendor show overload: only its paid callback can produce revenue. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, shadows = [PaidRevenueWiringTest.RewardShadow::class, PaidRevenueWiringTest.InterstitialShadow::class])
class PaidRevenueWiringTest {
    private lateinit var provider: TopOnProvider
    private lateinit var activity: Activity
    @Before fun setup() {
        RewardShadow.calls.clear(); InterstitialShadow.calls.clear()
        provider = TopOnProvider()
        TopOnProvider::class.java.getDeclaredField("application").apply { isAccessible = true }
            .set(provider, RuntimeEnvironment.getApplication())
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @Test fun rewardedPaidIsSeparateFromShownRewardAndClose() {
        val standard = mutableListOf<PaidImpression>()
        val public = mutableListOf<WingAdRevenue>()
        val events = mutableListOf<String>()
        val ad = provider.create(WingAdPlacement("reward", WingAdType.REWARDED, "v"), standard::add)
        ad.show(activity, null, object : WingAdRevenueListener {
            override fun onRevenuePaid(info: WingAdRevenue) { public += info }
            override fun onShown() { events += "shown" }
            override fun onReward() { events += "reward" }
            override fun onClosed() { events += "closed" }
        })
        val call = RewardShadow.calls.single()
        val info = TestAdInfo()
        assertEquals("reward", call.id)
        call.events.onRewardedVideoAdPlayStart(info)
        call.events.onReward(info)
        call.events.onRewardedVideoAdClosed(info)
        assertEquals(listOf("shown", "reward", "closed"), events)
        assertTrue(standard.isEmpty()); assertTrue(public.isEmpty())
        call.paid.onAdRevenuePaid(info)
        assertEquals(1, standard.size); assertEquals(1, public.size)
        assertEquals(standard.single().id, public.single().impressionId)
    }

    @Test fun interstitialLatePaidStaysWithItsOwnShowEvenWhenNextShowStarted() {
        val standard = mutableListOf<PaidImpression>()
        val first = mutableListOf<WingAdRevenue>()
        val second = mutableListOf<WingAdRevenue>()
        val ad = provider.create(WingAdPlacement("inter", WingAdType.INTERSTITIAL, "v"), standard::add)
        fun listener(output: MutableList<WingAdRevenue>) = object : WingAdRevenueListener {
            override fun onRevenuePaid(info: WingAdRevenue) { output += info }
        }
        val a = TestAdInfo().apply { showId = "a" }
        val b = TestAdInfo().apply { showId = "b" }
        ad.show(activity, null, listener(first))
        val firstCall = InterstitialShadow.calls.single()
        firstCall.events.onInterstitialAdShow(a); firstCall.events.onInterstitialAdClose(a)
        assertTrue(first.isEmpty()); assertTrue(standard.isEmpty())
        ad.show(activity, null, listener(second))
        val secondCall = InterstitialShadow.calls.last()
        firstCall.paid.onAdRevenuePaid(a); secondCall.paid.onAdRevenuePaid(b)
        assertEquals("a", first.single().vendorImpressionId)
        assertEquals("b", second.single().vendorImpressionId)
        assertNotEquals(first.single().showRequestId, second.single().showRequestId)
        assertEquals(2, standard.size)
    }

    @Test fun plainListenerStillUsesOnlyLegacyRevenueFields() {
        for (type in listOf(WingAdType.REWARDED, WingAdType.INTERSTITIAL)) {
            val standard = mutableListOf<PaidImpression>()
            provider.create(WingAdPlacement("plain", type, "v"), standard::add)
                .show(activity, null, object : WingAdListener {})
            val info = TestAdInfo().apply { failPublic = true }
            val paid = if (type == WingAdType.REWARDED) RewardShadow.calls.last().paid else InterstitialShadow.calls.last().paid
            paid.onAdRevenuePaid(info)
            assertEquals(1, standard.size)
            assertEquals(0, info.publicReads)
        }
    }

    data class RewardCall(val id: String, val events: ATRewardVideoAutoEventListener, val paid: ATAdRevenueListener)
    data class InterstitialCall(val id: String, val events: ATInterstitialAutoEventListener, val paid: ATAdRevenueListener)
    @Implements(ATRewardVideoAutoAd::class)
    class RewardShadow {
        companion object {
            val calls = mutableListOf<RewardCall>()
            @JvmStatic @Implementation fun show(activity: Activity, id: String, config: ATShowConfig, events: ATRewardVideoAutoEventListener, paid: ATAdRevenueListener) {
                calls += RewardCall(id, events, paid)
            }
        }
    }
    @Implements(ATInterstitialAutoAd::class)
    class InterstitialShadow {
        companion object {
            val calls = mutableListOf<InterstitialCall>()
            @JvmStatic @Implementation fun show(activity: Activity, id: String, config: ATShowConfig, events: ATInterstitialAutoEventListener, paid: ATAdRevenueListener) {
                calls += InterstitialCall(id, events, paid)
            }
        }
    }
}
