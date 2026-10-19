package com.lumawing.sdk.topon

import com.lumawing.sdk.api.*
import com.secmtp.sdk.core.api.ErrorCode

/** Codes from the pinned Android SDK, not the iOS/general help-center table. */
internal object TopOnErrors {
    private val invalidConfig = setOf(ErrorCode.placeStrategyError, ErrorCode.appIdOrPlaceIdEmpty,
        ErrorCode.formatError, ErrorCode.placeDeletedError, ErrorCode.noAdsourceConfig,
        ErrorCode.noAdsourceConfigInDebugerMode, ErrorCode.appKeyError, ErrorCode.appIdError, ErrorCode.placementIdError)
    private val pacing = setOf(ErrorCode.inPacingError, ErrorCode.outOfCapError, ErrorCode.inRequestFailPacing,
        ErrorCode.loadFailInPacingError, ErrorCode.loadCappingError, ErrorCode.loadingError)
    fun load(code: String?, details: String? = null): WingError = when (code) {
        ErrorCode.timeOutError -> WingError(WingErrorCode.AD_LOAD_TIMEOUT, "topon", "load", true, details)
        ErrorCode.noADError, ErrorCode.noAvailableAdsource, ErrorCode.adSourceNotFilledError -> WingError(WingErrorCode.AD_NO_FILL, "topon", "load", true, details)
        ErrorCode.adapterNotExistError, ErrorCode.adapterBridgeVersionError -> WingError(WingErrorCode.MODULE_NOT_INCLUDED, "topon", "load", false, details)
        ErrorCode.contextDestoryError -> WingError(WingErrorCode.ACTIVITY_INVALID, "topon", "load", false, details)
        in invalidConfig -> WingError(WingErrorCode.AD_VENDOR_CONFIG_INVALID, "topon", "load", false, details)
        in pacing -> WingError(WingErrorCode.AD_RATE_LIMITED, "topon", "load", true, details)
        else -> WingError(WingErrorCode.AD_LOAD_FAILED, "topon", "load", code == ErrorCode.networkError || code == ErrorCode.serverError, details)
    }
    fun show(code: String?, details: String? = null): WingError {
        val result = load(code, details)
        return result.copy(error = if (code == ErrorCode.noADError) WingErrorCode.AD_NOT_READY
            else if (result.error == WingErrorCode.AD_LOAD_FAILED) WingErrorCode.AD_SHOW_FAILED else result.error, stage = "show")
    }
}
