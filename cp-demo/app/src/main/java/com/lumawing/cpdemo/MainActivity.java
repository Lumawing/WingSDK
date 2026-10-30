package com.lumawing.cpdemo;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.TextView;
import com.lumawing.sdk.WingSDK;
import com.lumawing.sdk.api.*;
import java.util.HashMap;
import java.util.Map;

// SDK 调用来自飞书指南；控件、提示和奖励计数是宿主业务。
public class MainActivity extends Activity {
    private TextView attributionText;
    private TextView messageText;
    private TextView rewardText;
    private WingSubscription attributionSubscription;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DemoUi ui = new DemoUi(this);
        ui.text("Wing 文档接入测试", 24);
        ui.text("WingSDK 1.0.3 · G1017\nGroovy / Java · Debug "
                + (BuildConfig.DEBUG ? "已开启" : "已关闭"), 14);
        ui.text("归因结果", 20);
        attributionText = ui.text("归因获取中，已进入应用", 16);
        ui.button("播放激励广告", this::showRewarded);
        ui.button("播放插屏广告", this::showInterstitial);
        ui.button("播放开屏广告", () -> startActivity(
                new Intent(this, SplashActivity.class).putExtra("returnToCaller", true)));
        rewardText = ui.text("", 16);
        ui.button("上报自定义事件 w_round", this::reportRound);
        messageText = ui.text("广告未就绪时会显示错误码，业务可以继续。", 15);
        String startup = getIntent().getStringExtra("startupResult");
        if (startup != null) message(startup);
        renderAttribution(WingSDK.getAttribution()); // 第 8.1 节：只读取当前结果
        observeAttribution(); // 第 8.2 节：不等待归因再进入应用
    }

    // 第 4.1 节；只在 onReward 中执行奖励业务。
    private void showRewarded() {
        final SharedPreferences rewards = getApplicationContext()
                .getSharedPreferences("cp_demo_rewards", MODE_PRIVATE);
        message("请求展示激励广告…");
        WingSDK.rewarded().show(this, new WingAdListener() {
            @Override public void onReward() {
                rewards.edit().putInt("count", rewards.getInt("count", 0) + 1).apply();
                renderReward();
                message("收到奖励回调，已记录一次演示奖励");
            }
            @Override public void onClosed() {
                message("激励广告关闭，继续业务");
            }
            @Override public void onError(WingError error) {
                message("激励广告：" + error.getCode() + "，本次结束");
            }
        });
    }

    // 第 5.1 节。
    private void showInterstitial() {
        message("请求展示插屏广告…");
        WingSDK.interstitial().show(this, new WingAdListener() {
            @Override public void onClosed() {
                message("插屏广告关闭，继续业务");
            }
            @Override public void onError(WingError error) {
                message("插屏广告：" + error.getCode() + "，本次结束");
            }
        });
    }

    // 第 7.2 节；不缓存、不重试，不调用标准广告收益事件。
    private void reportRound() {
        message("正在上报 w_round…");
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("round", 1);
        WingEventSubmitResult result = WingSDK.trackEvent("w_round", parameters, error -> {
            if (error == null) {
                message("w_round 上报成功");
            } else {
                message("w_round 上报失败：" + error.getCode() + "，不重试");
            }
        });
        if (!result.getAccepted()) {
            String errorCode = result.getError().getCode();
            message("w_round 未发送：" + errorCode);
        }
    }

    // 第 8.2 节。
    private void observeAttribution() {
        if (attributionSubscription != null) attributionSubscription.close();
        attributionSubscription = WingSDK.addAttributionListener(
            new WingAttributionListener() {
                @Override public void onChanged(WingAttributionResult result) {
                    if (result.getStatus() == WingAttributionStatus.UNKNOWN) {
                        if (!isFinishing() && !isDestroyed()) {
                            attributionText.setText("归因获取中，已进入应用");
                        }
                        return;
                    }
                    renderAttribution(result);
                }
                @Override public void onError(WingError error) {
                    message("归因请求：" + error.getCode() + "，保留当前结果并继续使用");
                }
            }
        );
    }

    // 以下是宿主 UI，不增加 SDK 调用。
    private void renderAttribution(WingAttributionResult result) {
        if (isFinishing() || isDestroyed()) return;
        WingAttributionStatus status = result.getStatus();
        String label = status == WingAttributionStatus.ORGANIC ? "自然量"
                : status == WingAttributionStatus.NON_ORGANIC ? "非自然量" : "归因获取中";
        attributionText.setText(label + "\n媒体来源：" + display(result.getMediaSource())
                + "\n广告活动：" + display(result.getCampaign()));
    }

    private String display(String value) { return value == null ? "—" : value; }

    private void message(String value) {
        if (!isFinishing() && !isDestroyed()) messageText.setText(value);
    }

    private void renderReward() {
        if (rewardText == null || isFinishing() || isDestroyed()) return;
        rewardText.setText("演示奖励累计：" + getSharedPreferences("cp_demo_rewards", MODE_PRIVATE)
                .getInt("count", 0) + " 次");
    }

    @Override public void onResume() {
        super.onResume();
        renderReward();
    }

    // 第 8.3 节。
    @Override protected void onDestroy() {
        if (attributionSubscription != null) {
            attributionSubscription.close();
            attributionSubscription = null;
        }
        super.onDestroy();
    }
}
