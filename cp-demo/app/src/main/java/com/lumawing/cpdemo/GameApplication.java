package com.lumawing.cpdemo;

import android.app.Application;
import com.lumawing.sdk.WingSDK;

/** 接入指南第 3 节：只初始化一次，正常进入应用，不等待归因。 */
public class GameApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        WingSDK.setDebugEnabled(BuildConfig.DEBUG); // Debug 包开启，Release 包关闭
        WingSDK.initialize(this);
    }
}
