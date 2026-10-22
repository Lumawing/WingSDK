package com.lumawing.sdk.core

import com.lumawing.sdk.api.*

object StatePolicy {
    fun initialization(states: Collection<WingModuleState>, remote: Boolean, hasErrors: Boolean): WingInitState = when {
        states.isEmpty() -> WingInitState.FAILED
        states.any { it == WingModuleState.INITIALIZING } -> WingInitState.INITIALIZING
        states.all { it == WingModuleState.DISABLED } -> WingInitState.INACTIVE
        states.none { it == WingModuleState.READY } && states.any { it == WingModuleState.WAITING_CONSENT } -> WingInitState.WAITING_CONSENT
        states.none { it == WingModuleState.READY } -> WingInitState.FAILED
        hasErrors || !remote || states.any { it == WingModuleState.FAILED || it == WingModuleState.WAITING_CONSENT } -> WingInitState.DEGRADED
        else -> WingInitState.READY
    }
    fun acceptAttribution(current: WingAttributionResult, candidate: WingAttributionResult): Boolean {
        if (candidate.status == WingAttributionStatus.UNKNOWN) return false
        if (current.status == WingAttributionStatus.UNKNOWN) return true
        if (candidate.source == "cache") return false
        if (current.source == "provider" && candidate.source != "provider") return false
        if (current.source == "provider" && candidate.timestamp < current.timestamp) return false
        return true
    }
}
