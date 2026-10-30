package com.lumawing.cpdemo;

import android.app.Application;
import com.lumawing.sdk.WingSDK;

// 飞书接入指南第 3 节。
public class GameApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        WingSDK.setDebugEnabled(BuildConfig.DEBUG);
        WingSDK.initialize(this);
    }
}
