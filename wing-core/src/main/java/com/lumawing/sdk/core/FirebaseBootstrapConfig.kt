package com.lumawing.sdk.core

import com.google.gson.JsonParser
import com.lumawing.sdk.api.WingErrorCode

/** Build-validated identity only. No remote configuration, ad policy or expiring runtime cache. */
object FirebaseBootstrapConfig {
    fun parse(raw: String, productCode: String, packageName: String): FirebaseConfig {
        try {
            if (raw.toByteArray().size > 32_768) fail(WingErrorCode.CONFIG_RESPONSE_INVALID, "firebase", "bootstrap")
            val json = JsonParser.parseString(raw).asJsonObject
            fun required(name: String): String = json.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString?.takeIf { it.isNotBlank() } ?: fail(WingErrorCode.CONFIG_REQUIRED_FIELD_MISSING, "firebase", "bootstrap")
            if (json.get("schema")?.asInt != 1) fail(WingErrorCode.PROTOCOL_UNSUPPORTED, "firebase", "bootstrap")
            if (required("product_code") != productCode || !productCode.matches(Regex("G[0-9]{1,63}")))
                fail(WingErrorCode.PRODUCT_ID_MISMATCH, "firebase", "bootstrap")
            if (required("package") != packageName) fail(WingErrorCode.PACKAGE_MISMATCH, "firebase", "bootstrap")
            return FirebaseConfig(required("app_id"), required("api_key"), required("project_id"), required("sender_id"),
                json.get("storage_bucket")?.takeUnless { it.isJsonNull }?.asString, true)
        } catch (e: WingFailure) { throw e }
        catch (_: Exception) { fail(WingErrorCode.CONFIG_RESPONSE_INVALID, "firebase", "bootstrap") }
    }
}
