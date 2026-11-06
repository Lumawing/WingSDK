package com.lumawing.sdk.core

import android.os.Handler
import android.os.Looper
import com.lumawing.sdk.api.*
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** Event subscriptions, deliberately independent of the attribution summary and its cache. */
class ConversionDataListeners {
    private class Entry(val listener: WingConversionDataListener) { val active = AtomicBoolean(true) }
    private val entries = CopyOnWriteArrayList<Entry>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun hasListeners(): Boolean = entries.isNotEmpty()

    fun add(listener: WingConversionDataListener): WingSubscription {
        val entry = Entry(listener)
        entries.add(entry)
        return WingSubscription { entry.active.set(false); entries.remove(entry) }
    }

    fun success(data: Map<String, Any?>) {
        // Capture recipients now: a listener registered after the event must not receive it.
        val recipients = entries.toList()
        if (recipients.isEmpty()) return
        val snapshot = ConversionDataSnapshot.copy(data)
        deliver(recipients) { it.onSuccess(snapshot) }
    }
    fun error(error: WingError) = deliver(entries.toList()) { it.onError(error) }
    private fun deliver(recipients: List<Entry>, action: (WingConversionDataListener) -> Unit) {
        if (recipients.isEmpty()) return
        main.post { recipients.forEach { if (it.active.get()) runCatching { action(it.listener) } } }
    }
}

object ConversionDataSnapshot {
    /** Preserve scalar types and nulls; detach mutable vendor maps/lists without JSON conversion. */
    fun copy(data: Map<String, Any?>): Map<String, Any?> = Collections.unmodifiableMap(
        data.mapValuesTo(linkedMapOf()) { (_, value) -> freeze(value) })

    private fun freeze(value: Any?): Any? = when (value) {
        is Map<*, *> -> Collections.unmodifiableMap(value.entries.associateTo(linkedMapOf()) { it.key to freeze(it.value) })
        is List<*> -> Collections.unmodifiableList(value.map(::freeze))
        else -> value
    }
}
