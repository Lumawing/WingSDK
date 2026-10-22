package com.lumawing.cpdemo;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
import com.lumawing.sdk.WingSDK;
import com.lumawing.sdk.api.WingDebugConfig;
import com.lumawing.sdk.api.WingSubscription;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.Date;

/** 可选诊断页；CP 普通接入无需复制此页，联调时完整显示配置。 */
public class ConfigActivity extends Activity {
    private TextView configText;
    private WingSubscription statusSubscription;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        DemoUi ui = new DemoUi(this);
        ui.text("完整配置 · 可选调试", 24);
        ui.text("含完整 Key，仅供自行联调。刷新只读取当前配置，不重新请求后台。", 14);
        ui.button("刷新显示", this::renderConfig);
        ui.button("返回首页", this::finish);
        configText = ui.text("", 14);
        statusSubscription = WingSDK.addStatusListener(report -> renderConfig());
        renderConfig();
    }

    private void renderConfig() {
        if (isFinishing() || isDestroyed()) return;
        WingDebugConfig config = WingSDK.getDebugConfig();
        String header = "SDK：" + WingSDK.getStatus().getState()
                + "\n模块：" + WingSDK.getStatus().getModules() + "\n\n";
        if (config == null) {
            configText.setText(header + "暂无已校验的配置，或 Debug 已关闭。");
            return;
        }
        String body = config.getRawJson();
        try {
            JSONObject json = new JSONObject(body);
            body = json.toString(2);
            JSONObject firebase = json.optJSONObject("firebase");
            String content = firebase == null ? "" : firebase.optString("content");
            if (!content.isEmpty()) {
                body += "\n\nFirebase content\n" + new JSONObject(content).toString(2);
            }
        } catch (org.json.JSONException ignored) {
            // 配置仍按原文展示，不改变 SDK 的配置或初始化。
        }
        configText.setText(header + "来源：" + config.getSource()
                + "\n获取时间：" + DateFormat.getDateTimeInstance().format(new Date(config.getFetchedAt()))
                + "\n\n" + body);
    }

    @Override public void onDestroy() {
        if (statusSubscription != null) statusSubscription.close();
        super.onDestroy();
    }
}
