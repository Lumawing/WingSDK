package com.lumawing.demo;

import android.app.Application;
import android.app.Activity;
import com.lumawing.sdk.WingSDK;
import com.lumawing.sdk.api.*;

/** Compiled with the same public API; initialization needs no extra host grant. */
public final class JavaIntegrationExample {
    private JavaIntegrationExample() {}
    public static void initialize(Application application) {
        WingSDK.setDebugEnabled(false);
        WingSDK.initialize(application);
    }
    public static WingAd loadRewarded(Activity activity) {
        WingAd ad = WingSDK.rewarded();
        ad.load(activity, new WingAdListener() {
            @Override public void onLoaded() { /* Show later, when the page is ready. */ }
            @Override public void onError(WingError error) { /* Continue host flow using error.getCode(). */ }
        });
        return ad;
    }
}
