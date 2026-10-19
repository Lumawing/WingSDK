package com.lumawing.sdk.core

import android.app.ActivityManager
import android.app.Application
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.lumawing.sdk.api.WingError
import com.lumawing.sdk.api.WingErrorCode
import java.io.FileInputStream

/** Checks the host process before constructing providers, storage or the coordinator. */
class InitializationDispatcher(
    private val processName: (Application) -> String? = ::currentProcessName,
) {
    private val main = Handler(Looper.getMainLooper())

    fun dispatch(app: Application, rejected: (WingError) -> Unit, initialize: () -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { dispatch(app, rejected, initialize) }
            return
        }
        val current = runCatching { processName(app) }.getOrNull()?.takeIf { it.isNotBlank() }
        val expected = app.applicationInfo.processName?.takeIf { it.isNotBlank() } ?: app.packageName
        when {
            current == null -> rejected(WingError(WingErrorCode.INIT_PROCESS_UNAVAILABLE, stage = "initialize", retryable = true))
            current != expected -> rejected(WingError(WingErrorCode.INIT_NOT_MAIN_PROCESS, stage = "initialize"))
            else -> initialize()
        }
    }
}

private fun currentProcessName(app: Application): String? {
    if (Build.VERSION.SDK_INT >= 28) {
        runCatching { Application.getProcessName() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
    }
    runCatching {
        app.getSystemService(ActivityManager::class.java)?.runningAppProcesses
            ?.firstOrNull { it.pid == Process.myPid() }?.processName
    }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
    // API 24-27 fallback when ActivityManager cannot provide this process entry.
    return runCatching {
        FileInputStream("/proc/self/cmdline").use { input ->
            val bytes = ByteArray(256)
            val count = input.read(bytes)
            if (count <= 0) null else {
                val end = (0 until count).firstOrNull { bytes[it] == 0.toByte() } ?: count
                String(bytes, 0, end, Charsets.UTF_8).takeIf { it.isNotBlank() }
            }
        }
    }.getOrNull()
}
