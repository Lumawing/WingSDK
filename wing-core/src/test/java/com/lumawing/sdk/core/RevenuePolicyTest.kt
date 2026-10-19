package com.lumawing.sdk.core

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class RevenuePolicyTest {
    private fun decimal(value: String) = BigDecimal(value)
    private fun equal(expected: String, actual: BigDecimal?) { assertNotNull(actual); assertEquals(0, decimal(expected).compareTo(actual)) }
    @Test fun thresholdUsesOriginalEcpmBeforeDeduction() {
        val policy = RevenuePolicy(decimal("5"), decimal("20"))
        assertNull(policy.net(decimal("0.004"), decimal("4")))
        equal("0.004", policy.net(decimal("0.005"), decimal("5")))
        equal("0.0048", policy.net(decimal("0.006"), decimal("6")))
    }
    @Test fun zeroThresholdDoesNotFilter() { equal("0.000001", RevenuePolicy(decimal("0"), decimal("0")).net(decimal("0.000001"), decimal("0.001"))) }
    @Test fun hundredPercentDeductionAllowsZeroValueSingleEvent() {
        equal("0", RevenuePolicy(decimal("0"), decimal("100")).net(decimal("0.5"), decimal("500")))
        val accumulator = RevenueAccumulator(decimal("0.009"))
        assertNull(accumulator.add(decimal("0"))); equal("0.009", accumulator.balance)
    }
    @Test fun confirmedExampleKeepsIndependentTargetBalances() {
        val af = RevenueAccumulator(); val firebase = RevenueAccumulator()
        val policy = RevenuePolicy(decimal("5"), decimal("20"))
        val afBatches = mutableListOf<BigDecimal>(); val firebaseBatches = mutableListOf<BigDecimal>()
        listOf("0.004", "0.006", "0.005", "0.005").map(::decimal).forEach { raw ->
            policy.net(raw, raw.movePointRight(3))?.let { af.add(it)?.let(afBatches::add) }
            firebase.add(raw)?.let(firebaseBatches::add)
        }
        assertEquals(1, afBatches.size); equal("0.0128", afBatches.single())
        assertEquals(2, firebaseBatches.size); firebaseBatches.forEach { equal("0.01", it) }
        equal("0", af.balance); equal("0", firebase.balance)
    }
    @Test fun policyChangeDoesNotDeductExistingBalanceAgain() {
        val accumulator = RevenueAccumulator(decimal("0.0088"))
        equal("0.0138", accumulator.add(RevenuePolicy(decimal("0"), decimal("0")).net(decimal("0.005"), decimal("5"))!!))
    }
    @Test fun exactThresholdAndOvershootEmitWholeBatch() {
        equal("0.01", RevenueAccumulator().add(decimal("0.01")))
        equal("0.034", RevenueAccumulator().add(decimal("0.034")))
    }
    @Test(expected = IllegalArgumentException::class) fun negativeIncrementIsRejected() { RevenueAccumulator().add(decimal("-1")) }
}
