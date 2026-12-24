package com.lumawing.sdk.core

import com.lumawing.sdk.api.WingError
import com.lumawing.sdk.api.WingAdPlacement
import com.lumawing.sdk.api.WingAdType
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicLong

/** Only diagnostic text passes here; never use sanitized values in vendor requests. */
object DebugDiagnostics {
    private val secrets = CopyOnWriteArraySet<String>()
    @Volatile private var recentUsers = emptyList<String>()
    private val sequence = AtomicLong()
    private val credentials = Regex("""(?i)(["']?(?:dev[_-]?key|app[_-]?key|api[_-]?key|sdk[_-]?key|secret|access[_-]?token|refresh[_-]?token|token|authorization|password|user[_-]?id|customer[_-]?user[_-]?id|advertising[_-]?id|gaid|idfa|android[_-]?id|af[_-]?uid)["']?\s*[:=]\s*)("[^"\r\n]*"|'[^'\r\n]*'|\[[^\]\r\n]*\]|[^\s,;}&]+)""")
    private val urls = Regex("""(?i)https?://[^\s<>"'\]]+""")
    private val uuid = Regex("""(?i)\b[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\b""")
    private val email = Regex("""\b[\w.+-]+@[\w.-]+\.[A-Za-z]{2,}\b""")
    private val sourceIds = Regex("""(?i)(ad_source_id\[)([^\]]+)(\])""")

    fun protect(vararg values: String?) { values.filterNotNull().filter { it.length >= 6 && it.isNotBlank() }.forEach(secrets::add) }
    // Keep recent IDs for delayed vendor diagnostics without collecting every account in a long-lived process.
    internal fun protectUser(id: String?) {
        if (id == null || id.length < 6 || id.isBlank()) return
        recentUsers = (listOf(id) + recentUsers.filterNot { it == id }).take(16)
    }
    fun suffix(value: String): String = if (value.length > 6) "***${value.takeLast(6)}" else "[short id]"
    fun reference(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        .take(6).joinToString("") { "%02x".format(it.toInt() and 255) }
    /** Attach call context to Wing ad errors; preserve vendor details unchanged. */
    fun adError(error: WingError, type: WingAdType, operation: String, placement: WingAdPlacement?): WingError {
        if (error.module != "ads") return error
        val context = "type=${type.wireName} operation=$operation " +
            "placement_ref=${placement?.let { reference(it.id) } ?: "unresolved"} " +
            "placement_suffix=${placement?.let { suffix(it.id) } ?: "unresolved"}"
        return error.copy(details = context + error.details?.let { " $it" }.orEmpty())
    }
    fun sanitize(value: String?): String {
        var text = value.orEmpty()
        // Replace known credentials first, including unlabelled vendor echoes.
        (secrets + recentUsers).sortedByDescending { it.length }.forEach { text = text.replace(it, "[redacted]") }
        text = Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]+=*").replace(text, "Bearer [redacted]")
        text = credentials.replace(text) { "${it.groupValues[1]}[redacted]" }
        text = urls.replace(text, "[url omitted]")
        text = uuid.replace(text, "[device id omitted]")
        text = email.replace(text, "[email omitted]")
        text = sourceIds.replace(text) { "${it.groupValues[1]}ref:${if (it.groupValues[2].startsWith("ref:")) it.groupValues[2].removePrefix("ref:") else reference(it.groupValues[2].trim())}${it.groupValues[3]}" }
        return text.replace(Regex("[\\p{Cntrl}&&[^\\n\\t]]"), " ")
    }
    fun exception(failure: Throwable): String {
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        val causes = mutableListOf<String>()
        var current: Throwable? = failure
        while (current != null && seen.add(current)) {
            causes += "${current.javaClass.simpleName}: ${current.message.orEmpty()}"
            current = current.cause
        }
        return sanitize(causes.joinToString(" <- "))
    }
    /** Keep every supplied child error, splitting below Logcat's byte limit rather than truncating. */
    fun lines(error: WingError): List<String> {
        val id = sequence.incrementAndGet()
        val text = sanitize("module=${error.module} stage=${error.stage} ${error.details.orEmpty()}")
        val chunks = mutableListOf<String>()
        var start = 0
        var index = 0
        var bytes = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            val size = when { cp <= 0x7f -> 1; cp <= 0x7ff -> 2; cp <= 0xffff -> 3; else -> 4 }
            if (bytes + size > 2400) { chunks += text.substring(start, index); start = index; bytes = 0 }
            bytes += size; index += Character.charCount(cp)
        }
        chunks += text.substring(start)
        return chunks.mapIndexed { i, chunk -> "${error.code} diagnostic=$id part=${i + 1}/${chunks.size} $chunk" }
    }
}
