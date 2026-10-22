package com.lumawing.sdk.topon

import com.lumawing.sdk.api.WingAdPlacement
import com.lumawing.sdk.core.DebugDiagnostics
import com.secmtp.sdk.core.api.AdError

internal object TopOnDiagnostics {
    fun details(placement: WingAdPlacement, error: AdError): String {
        val full = runCatching { error.fullErrorInfo }.getOrElse {
            "full_error_unavailable=${DebugDiagnostics.exception(it)}"
        }
        return DebugDiagnostics.sanitize("type=${placement.type.wireName} placement_ref=${DebugDiagnostics.reference(placement.id)} " +
            "placement_suffix=${DebugDiagnostics.suffix(placement.id)} vendor_code=${error.code} vendor_message=${error.desc} " +
            "platform_code=${error.platformCode?.takeIf { it.isNotBlank() } ?: "not_provided"} " +
            "platform_message=${error.platformMSG?.takeIf { it.isNotBlank() } ?: "not_provided"}\n" +
            "vendor_full_error=$full")
    }
}
