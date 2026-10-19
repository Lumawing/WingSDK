package com.lumawing.demo

import com.lumawing.sdk.core.RevenueAccumulator
import com.lumawing.sdk.core.RevenuePolicy
import java.math.BigDecimal

/** No calls to WingSDK or vendor adapters. These amounts can never enter real analytics. */
object OfflineChecks {
    fun run(): String {
        val policy = RevenuePolicy(BigDecimal("5"), BigDecimal("20"))
        val af = RevenueAccumulator(); val firebase = RevenueAccumulator()
        return listOf("0.004", "0.006", "0.005", "0.005").joinToString("\n") {
            val raw = BigDecimal(it); val net = policy.net(raw, raw.movePointRight(3))
            val afBatch = net?.let(af::add); val fbBatch = firebase.add(raw)
            "raw=$raw af_net=$net af_balance=${af.balance} af_001=$afBatch fb_001=$fbBatch"
        }
    }
}
