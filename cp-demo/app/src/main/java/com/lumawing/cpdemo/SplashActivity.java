package com.lumawing.cpdemo;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;
import com.lumawing.sdk.WingSDK;
import com.lumawing.sdk.api.*;

public class SplashActivity extends Activity {
    // 第 6.1 节，ActivityName.this 替换为 SplashActivity.this。
    private WingAd splash;
    private boolean splashStarted;
    private boolean startupFinished;
    private String startupResult = "开屏流程结束，已进入应用";

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DemoUi ui = new DemoUi(this);
        ui.text("开屏广告", 24);
        ui.text("加载成功后展示；失败、关闭或跳过后继续。", 16);
        ui.button("跳过开屏", this::skipStartup);
    }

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
        @Override public void onError(WingError error) {
            startupResult = "开屏广告：" + error.getCode() + "，已继续业务";
            if (!startupFinished) {
                Toast.makeText(getApplicationContext(), startupResult, Toast.LENGTH_LONG).show();
            }
            finishStartup();
        }
    };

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
        enterBusiness();
    }

    // 第 6.2 节：先设置结束标记，再取消等待，最后跳转。
    private void skipStartup() {
        if (startupFinished) return;
        startupFinished = true;
        if (splash != null) splash.close();
        enterBusiness();
    }

    // 文档留给 CP 的业务跳转；不依赖归因或额外 SDK 状态。
    private void enterBusiness() {
        if (!getIntent().getBooleanExtra("returnToCaller", false)) {
            startActivity(new Intent(this, MainActivity.class)
                    .putExtra("startupResult", startupResult));
        }
        finish();
    }
}
