package com.lumawing.demo

import android.app.Activity
import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Build
import android.view.WindowInsets
import android.widget.*
import com.lumawing.sdk.WingSDK
import com.lumawing.sdk.api.*

/** Independent test host: real initialization and real ad requests are explicit actions. */
@SuppressLint("SetTextI18n") // Developer diagnostics deliberately include raw state names and Chinese controls.
class MainActivity : Activity() {
    private lateinit var output: TextView
    private val subscriptions = mutableListOf<WingSubscription>()
    private val ads = mutableMapOf<WingAdType, WingAd>()
    private fun log(message: String) { runOnUiThread { output.append("$message\n") } }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        val scroll = ScrollView(this).apply { addView(layout) }
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(scroll)
        scroll.requestApplyInsets()
        layout.addView(TextView(this).apply { text = "WingSDK ${WingSDK.VERSION}\nG1017 · $packageName"; textSize = 21f })
        output = TextView(this).apply { textSize = 13f; setTextIsSelectable(true) }
        fun action(text: String, run: () -> Unit) { layout.addView(Button(this).apply { this.text = text; setOnClickListener { run() } }) }
        layout.addView(Switch(this).apply {
            text = "Debug 详细日志（与测试广告模式独立）"
            setOnCheckedChangeListener { _, checked -> WingSDK.setDebugEnabled(checked); log("Debug=$checked") }
        })
        action("初始化：先从后台获取配置") { WingSDK.initialize(application); log("已启动配置获取；模块状态见下方记录") }
        action("读取当前归因") { log("归因：${WingSDK.getAttribution().status}") }
        action("查询后台广告位") { WingAdType.entries.forEach { log("${it.wireName}: ${WingSDK.getPlacements(it).size} 个广告位") } }
        for (type in listOf(WingAdType.REWARDED, WingAdType.INTERSTITIAL, WingAdType.APP_OPEN)) {
            val callback = object : WingAdListener {
                override fun onLoaded() { log("${type.wireName}: loaded") }
                override fun onShown() { log("${type.wireName}: shown") }
                override fun onReward() { log("${type.wireName}: reward（Demo 只记录，不发业务奖励）") }
                override fun onClosed() { log("${type.wireName}: closed") }
                override fun onError(error: WingError) { log("${type.wireName}: ${error.code}") }
            }
            action("${type.wireName}：加载") {
                ads.getOrPut(type) { WingSDK.createAd(type) }.load(this, callback)
            }
            action("${type.wireName}：查询缓存") { log("${type.wireName}: ${ads.getOrPut(type) { WingSDK.createAd(type) }.getAvailability()}") }
            action("${type.wireName}：展示") {
                ads.getOrPut(type) { WingSDK.createAd(type) }.show(this, callback)
            }
        }
        action("释放广告句柄（播放中的广告正常结束）") { ads.values.forEach { it.close() }; ads.clear() }
        action("非标准事件 w_round（仅占位）") { log(WingSDK.trackEvent("w_round", mapOf("round" to 1)).error.code) }
        action("离线收益规则检查（不发送三方）") { log(OfflineChecks.run()) }
        action("清空记录") { output.text = "" }
        layout.addView(output)
        subscriptions += WingSDK.addStatusListener { log("状态 ${it.state} · ${it.configSource} · ${it.modules}") }
        subscriptions += WingSDK.addAttributionListener(object : WingAttributionListener {
            override fun onChanged(result: WingAttributionResult) { log("归因 ${result.status} · ${result.source}") }
            override fun onError(error: WingError) { log("归因 ${error.code}") }
        })
    }
    override fun onDestroy() {
        subscriptions.forEach { it.close() }; ads.values.forEach { it.close() }
        super.onDestroy()
    }
}
