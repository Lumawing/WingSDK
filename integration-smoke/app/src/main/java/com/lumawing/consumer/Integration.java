package com.lumawing.consumer;

import android.app.Activity;
import android.app.Application;
import android.view.ViewGroup;
import com.lumawing.sdk.WingSDK;
import com.lumawing.sdk.api.*;

/** Compiles the CP Java API using only the packaged Wing dependency. Never run in CI. */
public final class Integration {
    public static void start(Application app) {
        WingSDK.setDebugEnabled(false);
        WingSDK.initialize(app);
        WingSDK.initialize(app, report -> {});
    }
    public static void exerciseApi(Activity activity, ViewGroup container) {
        WingAdListener listener = new WingAdListener() {
            @Override public void onReward() {}
            @Override public void onError(WingError error) {}
        };
        // Default CP path: automatic cache, no retained handle or manual close.
        WingSDK.rewarded().show(activity, listener);
        WingSDK.interstitial().show(activity, listener);
        // Optional advanced API remains source compatible.
        WingAd reward = WingSDK.rewarded();
        reward.load(activity, listener);
        reward.getAvailability();
        reward.show(activity, listener);
        reward.close();
        WingSDK.interstitial().show(activity, listener);
        WingSDK.appOpen().show(activity, container, listener);
        WingSDK.trackEvent("w_round");
        WingSDK.trackEvent("w_round", java.util.Collections.singletonMap("round", 1));
        WingEventSubmitResult event = WingSDK.trackEvent("w_round", java.util.Collections.singletonMap("round", 1), error -> {});
        if (!event.getAccepted()) event.getError().getCode();
        WingSDK.getStatus();
        WingSDK.getAttribution();
        WingSDK.addStatusListener(report -> {}).close();
    }
}
