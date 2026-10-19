package com.lumawing.sdk.core

import com.lumawing.sdk.api.*
import org.junit.Assert.*
import org.junit.Test

class StatePolicyTest {
    private fun state(vararg states: WingModuleState, remote: Boolean = true, errors: Boolean = false) = StatePolicy.initialization(states.toList(), remote, errors)
    @Test fun allReadyRequiresValidRemoteForFullSuccess() {
        assertEquals(WingInitState.READY, state(WingModuleState.READY, WingModuleState.READY))
        assertEquals(WingInitState.DEGRADED, state(WingModuleState.READY, remote = false))
        assertEquals(WingInitState.DEGRADED, state(WingModuleState.READY, errors = true))
    }
    @Test fun independentCapabilitiesSurviveOneFailure() { assertEquals(WingInitState.DEGRADED, state(WingModuleState.FAILED, WingModuleState.READY, WingModuleState.READY)) }
    @Test fun diagnosticSummaryKeepsPendingModulesVisible() { assertEquals(WingInitState.INITIALIZING, state(WingModuleState.READY, WingModuleState.INITIALIZING)) }
    @Test fun unknownConsentDoesNotMeanFailureOrGrant() { assertEquals(WingInitState.WAITING_CONSENT, state(WingModuleState.WAITING_CONSENT, WingModuleState.WAITING_CONSENT)) }
    @Test fun allDeniedMeansInactive() { assertEquals(WingInitState.INACTIVE, state(WingModuleState.DISABLED, WingModuleState.DISABLED)) }
    @Test fun allFailedMeansFailed() { assertEquals(WingInitState.FAILED, state(WingModuleState.FAILED, WingModuleState.FAILED)) }
    @Test fun partialConsentAllowsOnlyReadyCapabilities() { assertEquals(WingInitState.DEGRADED, state(WingModuleState.READY, WingModuleState.WAITING_CONSENT)) }
    @Test fun declaredDisabledModuleDoesNotPreventReady() { assertEquals(WingInitState.READY, state(WingModuleState.READY, WingModuleState.DISABLED)) }
    @Test fun attributionUnknownNeverTurnsIntoOrganic() {
        val unknown = WingAttributionResult()
        assertFalse(StatePolicy.acceptAttribution(unknown, unknown))
        assertTrue(StatePolicy.acceptAttribution(unknown, WingAttributionResult(WingAttributionStatus.ORGANIC)))
    }
    @Test fun repeatedCachedAttributionIsNotNotifiedAgain() {
        val cached = WingAttributionResult(WingAttributionStatus.NON_ORGANIC, "test-source", "test-campaign", "cache", 1)
        assertFalse(StatePolicy.acceptAttribution(cached, cached.copy(source = "provider", timestamp = 2)))
    }
    @Test fun ordinaryCallbacksCannotChangeConfirmedInstallClassification() {
        assertFalse(StatePolicy.acceptAttribution(WingAttributionResult(WingAttributionStatus.NON_ORGANIC), WingAttributionResult(WingAttributionStatus.ORGANIC)))
    }
}
