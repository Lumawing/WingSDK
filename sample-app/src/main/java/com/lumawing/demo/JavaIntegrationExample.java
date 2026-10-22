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
    /** Invoke at the user's reward action; Wing owns preload, refill and cache cleanup. */
    public static void showRewarded(Activity activity) {
        WingSDK.rewarded().show(activity, new WingAdListener() {
            @Override public void onReward() { /* Grant through the business layer, not the Activity UI. */ }
            @Override public void onClosed() { /* Resume host flow. */ }
            @Override public void onError(WingError error) { /* Continue host flow using error.getCode(). */ }
        });
    }
}
