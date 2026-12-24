package com.lumawing.sdk.topon

import com.lumawing.sdk.api.*
import com.secmtp.sdk.core.api.ErrorCode

/** TopOn 6.6.72 changed its Android codes. Retain the earlier top-level codes for older adapters. */
internal object TopOnErrors {
    private val invalidConfig = setOf(
        ErrorCode.placeStrategyError, ErrorCode.appIdOrPlaceIdEmpty, ErrorCode.formatError,
        ErrorCode.placeDeletedError, ErrorCode.placementAdClose, ErrorCode.sharedPlacementIdLoadError,
        ErrorCode.noAdSourceConfig, ErrorCode.noAdSourceConfigInDebuggerMode,
        ErrorCode.initAppIdError, ErrorCode.initAppKeyError,
        "3001", "3002", "3003", "3004", "4004", "4009", "10001", "10003", "10004"
    )
    private val pacing = setOf(
        ErrorCode.placementInPacingError, ErrorCode.placementOutOfCapError, ErrorCode.inRequestFailPacing,
        ErrorCode.loadFailInPacingError, ErrorCode.loadCappingError, ErrorCode.waterLoadLimitError,
        ErrorCode.outOfCapError_day_Global, ErrorCode.outOfCapError_day_Format,
        ErrorCode.outOfCapError_hour_Global, ErrorCode.outOfCapError_hour_Format,
        ErrorCode.inPacingError_Global, ErrorCode.inPacingError_Format,
        ErrorCode.loadCappingError_Global, ErrorCode.loadCappingError_Format,
        "2003", "2004", "2005", "2007", "2008", "2009"
    )

    fun load(code: String?, details: String? = null): WingError = when (code) {
        ErrorCode.timeOutError, ErrorCode.adReqLongTimeError, ErrorCode.adSourceNwTimeoutError,
        ErrorCode.hbBidTimeoutError, "2001" -> WingError(WingErrorCode.AD_LOAD_TIMEOUT, "topon", "load", true, details)
        ErrorCode.noADError, ErrorCode.noAvailableAdSource, ErrorCode.adSourceNotFilledError,
        "4001", "4005", "4008" -> WingError(WingErrorCode.AD_NO_FILL, "topon", "load", true, details)
        ErrorCode.adapterNotExistError, ErrorCode.adapterBridgeVersionError, ErrorCode.hbAdapterNotIntegratedError,
        "2002", "2039" -> WingError(WingErrorCode.MODULE_NOT_INCLUDED, "topon", "load", false, details)
        "4002" -> WingError(WingErrorCode.ACTIVITY_INVALID, "topon", "load", false, details)
        in invalidConfig -> WingError(WingErrorCode.AD_VENDOR_CONFIG_INVALID, "topon", "load", false, details)
        in pacing -> WingError(WingErrorCode.AD_RATE_LIMITED, "topon", "load", true, details)
        ErrorCode.httpStatusException, ErrorCode.statusError, "1001", "1002" ->
            WingError(WingErrorCode.AD_LOAD_FAILED, "topon", "load", true, details)
        else -> WingError(WingErrorCode.AD_LOAD_FAILED, "topon", "load", false, details)
    }

    fun show(code: String?, details: String? = null, platformCode: String? = null): WingError {
        // Only unwrap TopOn's documented show envelope. Other platform codes belong to the network.
        if (code == ErrorCode.noADError || code == "4001" || code == ErrorCode.showNoAdCacheError ||
            (code == ErrorCode.adShowError && platformCode == ErrorCode.showNoAdCacheError)) {
            return WingError(WingErrorCode.AD_NOT_READY, "topon", "show", true, details)
        }
        val result = load(code, details)
        return result.copy(error = if (result.error == WingErrorCode.AD_LOAD_FAILED) WingErrorCode.AD_SHOW_FAILED
            else result.error, stage = "show")
    }
}
