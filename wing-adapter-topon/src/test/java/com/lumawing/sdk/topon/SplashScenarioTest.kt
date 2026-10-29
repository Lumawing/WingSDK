package com.lumawing.sdk.topon

import android.app.Activity
import android.content.Context
import com.lumawing.sdk.api.*
import com.secmtp.sdk.splashad.api.ATSplashAd
import com.secmtp.sdk.splashad.api.ATSplashAdListener
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, shadows = [SplashScenarioTest.SplashShadow::class])
class SplashScenarioTest {
    private val placement = WingAdPlacement("splash-placement", WingAdType.APP_OPEN, "revision")
    private lateinit var provider: TopOnProvider
    @Before fun setup() {
        SplashShadow.instances.clear()
        SplashShadow.failScene = false
        provider = TopOnProvider()
        TopOnProvider::class.java.getDeclaredField("application").apply { isAccessible = true }
            .set(provider, RuntimeEnvironment.getApplication())
    }
    @Test fun loadedSplashReportsOnItsOwnInstanceWithoutLoadingAgain() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val ad = provider.create(placement) {}
        ad.load(activity, object : WingAdListener {})
        ad.getAvailability()
        val splash = SplashShadow.instances.single()
        assertEquals(listOf("load", "ready"), splash.calls)
        provider.enterScenario(placement, ad)
        ad.getAvailability()
        assertEquals(listOf("load", "ready", "scene:null", "ready"), splash.calls)
        assertEquals("splash-placement", splash.placementId)
        assertEquals(1, SplashShadow.instances.size)
        ad.close()
        assertEquals("destroy", splash.calls.last())
    }
    @Test fun missingSlotStillReportsArrivalWithoutStartingALoadAndReleasesReporter() {
        provider.enterScenario(placement, null)
        val splash = SplashShadow.instances.single()
        assertEquals("splash-placement", splash.placementId)
        assertEquals(listOf("scene:null", "destroy"), splash.calls)
    }
    @Test fun failedSceneStillReleasesTemporaryReporter() {
        SplashShadow.failScene = true
        assertThrows(IllegalStateException::class.java) { provider.enterScenario(placement, null) }
        assertEquals(listOf("scene:null", "destroy"), SplashShadow.instances.single().calls)
    }
    @Test fun failedSceneOnLoadedAdDoesNotDestroyTheAdOrCreateAnotherReporter() {
        val ad = provider.create(placement) {}
        ad.load(Robolectric.buildActivity(Activity::class.java).setup().get(), object : WingAdListener {})
        SplashShadow.failScene = true
        assertThrows(IllegalStateException::class.java) { provider.enterScenario(placement, ad) }
        assertEquals(listOf("load", "scene:null"), SplashShadow.instances.single().calls)
        ad.close()
    }
    @Implements(ATSplashAd::class)
    class SplashShadow {
        var placementId: String? = null
        val calls = mutableListOf<String>()
        @Implementation fun __constructor__(context: Context, id: String, listener: ATSplashAdListener?, timeout: Int) {
            placementId = id
            instances += this
        }
        @Implementation fun entryAdScenario(scenarioId: String?) {
            calls += "scene:$scenarioId"
            if (failScene) throw IllegalStateException("fixture")
        }
        @Implementation fun loadAd() { calls += "load" }
        @Implementation fun isAdReady(): Boolean { calls += "ready"; return false }
        @Implementation fun destroyAd() { calls += "destroy" }
        companion object {
            val instances = mutableListOf<SplashShadow>()
            var failScene = false
        }
    }
}
