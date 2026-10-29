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

/** 公开接口接入示例；页面控件只是业务展示，不参与 SDK 加载或收益计算。 */
public class MainActivity extends Activity {
    private TextView attributionText;
    private TextView messageText;
    private TextView rewardText;
    private WingSubscription attributionSubscription;
    private WingAttributionResult attribution = new WingAttributionResult();

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DemoUi ui = new DemoUi(this);
        ui.text("Wing CP 接入示例", 24);
        ui.text("SDK " + WingSDK.VERSION + " · Java · Maven\n"
                + "自动初始化、自动获取配置、Debug " + (BuildConfig.DEBUG ? "已开启" : "已关闭"), 14);
        ui.text("归因结果", 20);
        attributionText = ui.text("归因获取中，已正常进入应用", 16);
        ui.button("播放激励广告", this::showRewarded);
        ui.button("播放插屏广告", this::showInterstitial);
        ui.button("体验开屏启动页", () -> startActivity(
                new Intent(this, SplashActivity.class).putExtra("returnToHome", true)));
        rewardText = ui.text("", 16);
        messageText = ui.text("点击按钮调用对应广告接口。未就绪时本次结束，可稍后再试。", 14);
        ui.button("上报自定义事件 w_round", this::reportRound);
        ui.button("查看完整配置（可选调试）",
                () -> startActivity(new Intent(this, ConfigActivity.class)));
        observeAttribution();
    }

    // 对照 docs/cp/REWARDED.md：无需 load、保存广告对象或 close。
    private void showRewarded() {
        // 模拟业务奖励保存在应用数据中，即使广告关闭后页面销毁也不丢奖励回调。
        final SharedPreferences rewards = getApplicationContext()
                .getSharedPreferences("cp_demo_rewards", MODE_PRIVATE);
        message("正在展示激励广告…");
        WingSDK.rewarded().show(this, new WingAdListener() {
            @Override public void onReward() {
                rewards.edit().putInt("count", rewards.getInt("count", 0) + 1).apply();
                renderReward();
                message("收到 onReward，已记录一次演示奖励（不发放真实奖励）");
            }
            @Override public void onClosed() { message("激励关闭，继续业务"); }
            @Override public void onError(WingError error) {
                message("激励未播放：" + error.getCode() + "；继续业务");
            }
        });
    }

    // 对照 docs/cp/INTERSTITIAL.md。
    private void showInterstitial() {
        message("正在展示插屏广告…");
        WingSDK.interstitial().show(this, new WingAdListener() {
            @Override public void onClosed() { message("插屏关闭，继续业务"); }
            @Override public void onError(WingError error) {
                message("插屏未播放：" + error.getCode() + "；继续业务");
            }
        });
    }

    // 对照 docs/cp/ATTRIBUTION.md：先进入首页，再监听更新。
    private void observeAttribution() {
        if (attributionSubscription != null) attributionSubscription.close();
        attributionSubscription = WingSDK.addAttributionListener(
                new WingAttributionListener() {
                    @Override public void onChanged(WingAttributionResult result) {
                        attribution = result;
                        renderAttribution(null);
                    }
                    @Override public void onError(WingError error) {
                        renderAttribution(error.getCode()); // 保留已有有效结果
                    }
                });
    }

    private void releaseAttribution() {
        if (attributionSubscription != null) attributionSubscription.close();
        attributionSubscription = null;
    }

    // 对照飞书接入指南：自定义事件单次上报，不等待归因结果。
    private void reportRound() {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("round", 1);
        WingEventSubmitResult result = WingSDK.trackEvent("w_round", parameters, error -> {
            message(error == null ? "自定义事件上报成功（HTTP 204）"
                    : "自定义事件上报失败：" + error.getCode() + "，不重试");
        });
        if (!result.getAccepted()) {
            message("自定义事件未发送：" + result.getError().getCode());
            return;
        }
        message("自定义事件已接收，正在发送；尚不代表上报成功");
    }

    private void renderAttribution(String error) {
        if (isFinishing() || isDestroyed()) return;
        String status;
        switch (attribution.getStatus()) {
            case ORGANIC: status = "自然量"; break;
            case NON_ORGANIC: status = "非自然量"; break;
            default: status = "归因获取中（尚未确定）";
        }
        attributionText.setText(status
                + "\n媒体来源：" + display(attribution.getMediaSource())
                + "\n广告活动：" + display(attribution.getCampaign())
                + (error == null ? "" : "\n请求失败：" + error + "，保留当前结果"));
    }

    private String display(String value) { return value == null ? "—" : value; }

    private void message(String text) {
        if (!isFinishing() && !isDestroyed()) messageText.setText(text);
    }

    private void renderReward() {
        if (isFinishing() || isDestroyed() || rewardText == null) return;
        int count = getSharedPreferences("cp_demo_rewards", MODE_PRIVATE).getInt("count", 0);
        rewardText.setText("演示奖励回调累计：" + count + " 次");
    }

    @Override public void onResume() {
        super.onResume();
        renderReward();
    }

    @Override public void onDestroy() {
        releaseAttribution();
        super.onDestroy();
    }
}
