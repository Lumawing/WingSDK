package com.lumawing.sdk.core

import com.lumawing.sdk.api.*
import java.math.BigDecimal

internal object TestFixtures {
    val config = WingConfig("G1", "com.test.demo", FirebaseConfig("fake-app", "fake-api", "fake-project", null, null),
        "fake-af", "fake-topon", "fake-key", "fake-admob", listOf(WingAdPlacement("fake-rewarded", WingAdType.REWARDED, "fixture")),
        RevenuePolicy(BigDecimal("5"), BigDecimal("20")), "fixture")
    fun paid(id: String, amount: String) = PaidImpression(id, "fake-rewarded", WingAdType.REWARDED, "fixture", "USD",
        amount.toBigDecimal(), amount.toBigDecimal(), amount.toBigDecimal().movePointRight(3))
}
