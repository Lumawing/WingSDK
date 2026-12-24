package com.lumawing.sdk.firebase

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.util.Log
import com.lumawing.sdk.api.WingErrorCode
import com.lumawing.sdk.core.FirebaseBootstrapConfig
import com.lumawing.sdk.core.WingFailure
import com.lumawing.sdk.core.fail

/** Registered for variants containing FCM, including host-only messaging. No message handling here. */
class WingFirebaseBootstrapProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        try {
            val app = context ?: return false
            val raw = app.assets.open("wing/firebase-bootstrap.json").use { input ->
                val bytes = input.readBytesLimited(32_768)
                bytes.toString(Charsets.UTF_8)
            }
            val config = FirebaseBootstrapConfig.parse(raw, resource(app, "wing_product_code"), app.packageName)
            // Host resource overrides must not silently select a different Firebase project.
            val expected = mapOf("google_app_id" to config.appId, "google_api_key" to config.apiKey,
                "project_id" to config.projectId, "gcm_defaultSenderId" to config.senderId)
            if (expected.any { (name, value) -> resource(app, name) != value })
                fail(WingErrorCode.CONFIG_IDENTITY_REBUILD_REQUIRED, "firebase", "bootstrap")
            FirebaseIdentity.ensure(app, config)
        } catch (failure: WingFailure) { Log.e("WingSDK", failure.wingError.code) }
        catch (_: Exception) { Log.e("WingSDK", WingErrorCode.MODULE_INIT_FAILED.code) }
        catch (_: LinkageError) { Log.e("WingSDK", WingErrorCode.MODULE_INIT_FAILED.code) }
        return true
    }
    private fun resource(context: Context, name: String): String {
        val id = context.resources.getIdentifier(name, "string", context.packageName)
        if (id == 0) fail(WingErrorCode.CONFIG_REQUIRED_FIELD_MISSING, "firebase", "bootstrap")
        return context.getString(id)
    }
    private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            if (output.size() + count > limit) fail(WingErrorCode.CONFIG_RESPONSE_INVALID, "firebase", "bootstrap")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
