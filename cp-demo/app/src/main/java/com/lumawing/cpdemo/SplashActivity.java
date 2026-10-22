package com.lumawing.cpdemo;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import com.lumawing.sdk.WingSDK;
import com.lumawing.sdk.api.*;

/** 对照 docs/cp/APP_OPEN.md：加载成功展示，关闭或失败继续业务。 */
public class SplashActivity extends Activity {
    private WingAd splash;
    private boolean splashStarted;
    private boolean startupFinished;

    private final WingAdListener splashListener = new WingAdListener() {
        @Override public void onLoaded() {
            if (startupFinished || isFinishing() || isDestroyed()) return;
            if (hasWindowFocus()) {
                splash.show(SplashActivity.this, this);
            } else {
                finishStartup();
            }
        }
        @Override public void onClosed() { finishStartup(); }
        @Override public void onError(WingError error) { finishStartup(); }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DemoUi ui = new DemoUi(this);
        ui.text("开屏广告", 24);
        ui.text("加载成功后展示，关闭或失败后进入首页。\n不会等待 AF 归因结果。", 16);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && !splashStarted && !startupFinished) {
            splashStarted = true;
            splash = WingSDK.appOpen();
            splash.load(this, splashListener);
        }
    }

    private void finishStartup() {
        if (startupFinished || isFinishing() || isDestroyed()) return;
        startupFinished = true;
        // 首页的“体验开屏”按钮复用同一页面；结束后回到原来的首页。
        if (!getIntent().getBooleanExtra("returnToHome", false)) {
            startActivity(new Intent(this, MainActivity.class));
        }
        finish();
    }
}
