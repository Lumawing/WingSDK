package com.lumawing.demo

import android.app.Application
import com.lumawing.sdk.WingSDK

/** Demo startup uses the same entry point as a CP application. */
class DemoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        WingSDK.setDebugEnabled(BuildConfig.DEBUG)
        // Wing fetches and validates the server configuration, then initializes its providers.
        WingSDK.initialize(this)
    }
}
