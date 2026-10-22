package com.lumawing.demo

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.lumawing.sdk.WingSDK
import com.lumawing.sdk.api.*
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/** Minimal CP example: startup is automatic; the user controls when an ad is displayed. */
@SuppressLint("SetTextI18n") // Demo labels intentionally include runtime diagnostics.
class MainActivity : Activity() {
    private lateinit var attributionText: TextView
    private lateinit var statusText: TextView
    private lateinit var adText: TextView
    private lateinit var configText: TextView
    private val buttons = mutableListOf<Button>()
    private val subscriptions = mutableListOf<WingSubscription>()
    private var attribution = WingAttributionResult()
    private var pendingSplash: WingAd? = null
    private val alive: Boolean get() = !isFinishing && !isDestroyed

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val spacing = (20 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(spacing, spacing, spacing, spacing)
        }
        val scroll = ScrollView(this).apply { addView(layout) }
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(scroll)
        scroll.requestApplyInsets()

        fun text(value: String, size: Float = 16f): TextView = TextView(this).apply {
            text = value
            textSize = size
            setPadding(0, spacing / 2, 0, spacing / 2)
            layout.addView(this)
        }
        text("WingSDK Demo", 24f)
        text("${WingSDK.VERSION} · G1017\n$packageName", 13f)
        text("Debug ${if (BuildConfig.DEBUG) "已开启" else "已关闭"} · 启动后自动拉取配置并初始化", 14f)
        statusText = text("正在获取配置…", 14f)
        text("归因结果", 20f)
        attributionText = text("等待归因结果…").apply { setTextIsSelectable(true) }
        text("广告播放", 20f)
        fun button(label: String, action: () -> Unit) {
            layout.addView(Button(this).apply {
                text = label
                setOnClickListener { action() }
                buttons += this
            })
        }
        button("播放激励广告") {
            busy(true, "正在展示激励广告…")
            WingSDK.rewarded().show(this, adListener("激励"))
        }
        button("播放插屏广告") {
            busy(true, "正在展示插屏广告…")
            WingSDK.interstitial().show(this, adListener("插屏"))
        }
        button("播放开屏广告") { showSplash() }
        adText = text("点击按钮播放广告；激励和插屏由 Wing 自动预加载。", 14f)
        text("当前生效配置（完整值）", 20f)
        text("显示 SDK 已校验并采用的配置，包含完整 Key。Firebase 文件内容在下方单独展开。", 14f)
        layout.addView(Button(this).apply {
            text = "刷新配置显示"
            setOnClickListener { renderConfig() }
        })
        configText = text("等待配置校验通过…", 14f).apply { setTextIsSelectable(true) }
        renderConfig()

        subscriptions += WingSDK.addStatusListener { report ->
            if (alive) {
                val source = when (report.configSource) {
                    "remote" -> "服务器"
                    "cache" -> "缓存"
                    null -> "获取中"
                    else -> report.configSource
                }
                statusText.text = "SDK：${report.state} · 配置：$source\n" +
                    report.modules.entries.joinToString(" · ") { "${it.key}: ${it.value}" } +
                    report.errors.takeIf { it.isNotEmpty() }?.joinToString(prefix = "\n", separator = " · ") { it.code }.orEmpty()
                renderConfig()
            }
        }
        subscriptions += WingSDK.addAttributionListener(object : WingAttributionListener {
            override fun onChanged(result: WingAttributionResult) {
                attribution = result
                renderAttribution()
            }
            override fun onError(error: WingError) { renderAttribution(error.code) }
        })
    }

    private fun renderConfig() {
        if (!alive || !::configText.isInitialized) return
        val config = WingSDK.getDebugConfig()
        if (config == null) {
            configText.text = "暂无已校验通过的配置（或 Debug 已关闭）。\n当前状态：${WingSDK.getStatus().state}"
            return
        }
        val source = when (config.source) {
            "remote" -> "服务器"
            "cache" -> "本地缓存"
            "packaged" -> "安装包内置配置"
            else -> config.source
        }
        val formatted = runCatching {
            val json = JSONObject(config.rawJson)
            val firebaseContent = json.optJSONObject("firebase")?.optString("content").orEmpty()
            buildString {
                append(json.toString(2))
                if (firebaseContent.isNotBlank()) {
                    append("\n\nFirebase 配置文件（content 展开）\n")
                    append(runCatching { JSONObject(firebaseContent).toString(2) }.getOrDefault(firebaseContent))
                }
            }
        }.getOrDefault(config.rawJson)
        configText.text = "来源：$source\n" +
            "获取时间：${DateFormat.getDateTimeInstance().format(Date(config.fetchedAt))}\n" +
            "配置摘要：${config.digest}\n\n" + formatted +
            "\n\n说明：刷新显示只读取 SDK 当前配置，不额外请求服务器。后台字段完整展示，" +
            "不代表所有字段对应功能均已实现；非标准事件仍为预留接口。"
    }

    override fun onResume() {
        super.onResume()
        renderConfig()
    }

    private fun renderAttribution(error: String? = null) {
        if (!alive) return
        val status = when (attribution.status) {
            WingAttributionStatus.UNKNOWN -> "等待归因结果（尚未确定）"
            WingAttributionStatus.ORGANIC -> "自然量"
            WingAttributionStatus.NON_ORGANIC -> "非自然量"
        }
        attributionText.text = "归因：$status\n" +
            "媒体来源：${attribution.mediaSource ?: "—"}\n" +
            "广告活动：${attribution.campaign ?: "—"}" +
            (error?.let { "\n归因请求失败：$it（保留当前结果）" } ?: "")
    }

    private fun busy(value: Boolean, message: String) {
        if (!alive) return
        buttons.forEach { it.isEnabled = !value }
        adText.text = message
    }

    private fun adListener(label: String) = object : WingAdListener {
        override fun onShown() { if (alive) adText.text = "$label 广告播放中" }
        override fun onReward() {
            // This demo records the signal only; a CP should grant through its business layer.
            if (alive) adText.text = "已收到激励奖励回调（Demo 不发放实际奖励）"
        }
        override fun onClosed() { busy(false, "$label 广告已关闭") }
        override fun onError(error: WingError) { busy(false, "$label 广告未播放：${error.code}，可稍后重试") }
    }

    private fun showSplash() {
        busy(true, "正在加载开屏广告…")
        val ad = WingSDK.appOpen()
        pendingSplash = ad
        val displayListener = adListener("开屏")
        ad.load(this, object : WingAdListener {
            override fun onLoaded() {
                if (pendingSplash !== ad) return
                pendingSplash = null
                if (alive && hasWindowFocus()) {
                    ad.show(this@MainActivity, displayListener)
                } else {
                    ad.close()
                    busy(false, "已离开前台，跳过本次开屏")
                }
            }
            override fun onError(error: WingError) {
                if (pendingSplash !== ad) return
                pendingSplash = null
                displayListener.onError(error)
            }
        })
    }

    override fun onStop() {
        // Cancel a pending button request when leaving the page; never show it on a later return.
        val pending = pendingSplash
        pendingSplash = null
        pending?.close()
        if (pending != null) busy(false, "已离开页面，取消本次开屏加载")
        super.onStop()
    }

    override fun onDestroy() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
        super.onDestroy()
    }
}
