package com.lumawing.cpdemo;

import android.app.Activity;
import android.os.Build;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** 仅负责 Demo 排版；这里没有 SDK 接入逻辑或额外依赖。 */
final class DemoUi {
    private final Activity activity;
    private final LinearLayout layout;
    private final int spacing;

    DemoUi(Activity activity) {
        this.activity = activity;
        spacing = (int) (20 * activity.getResources().getDisplayMetrics().density);
        layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(spacing, spacing, spacing, spacing);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(layout);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        activity.setContentView(scroll);
        scroll.requestApplyInsets();
    }

    TextView text(String value, int size) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setPadding(0, spacing / 2, 0, spacing / 2);
        view.setTextIsSelectable(true);
        layout.addView(view);
        return view;
    }

    void button(String label, Runnable action) {
        Button button = new Button(activity);
        button.setText(label);
        button.setOnClickListener(view -> action.run());
        layout.addView(button);
    }
}
