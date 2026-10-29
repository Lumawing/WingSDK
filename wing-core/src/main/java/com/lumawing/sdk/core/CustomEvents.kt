package com.lumawing.sdk.core

import com.lumawing.sdk.api.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

internal data class CustomEvent(val name: String, val parameters: List<Pair<String, String>>)
internal data class EventIdentity(val uid: String, val appVersion: String, val packageName: String)

/** No backend allowlist, persistence, revenue policy or analytics-provider dispatch. */
object CustomEventValidation {
    internal fun parse(name: String?, parameters: Map<*, *>?): CustomEvent {
        require(!name.isNullOrBlank() && validText(name)) { "reason=invalid_event_name" }
        require(parameters != null) { "reason=null_parameters" }
        require(parameters.size <= 10) { "reason=too_many_parameters max=10" }
        val copy = parameters.entries.mapIndexed { index, entry ->
            val key = entry.key
            require(key is String && key.isNotBlank() && validText(key)) { "reason=invalid_parameter_name index=${index + 1}" }
            val value = entry.value
            val text = when (value) {
                is String -> value
                is Boolean, is Byte, is Short, is Int, is Long, is BigInteger, is BigDecimal -> value.toString()
                is Float -> { require(value.isFinite()) { "reason=non_finite_number index=${index + 1}" }; value.toString() }
                is Double -> { require(value.isFinite()) { "reason=non_finite_number index=${index + 1}" }; value.toString() }
                else -> throw IllegalArgumentException("reason=unsupported_parameter_value index=${index + 1}")
            }
            require(validText(text)) { "reason=invalid_parameter_value index=${index + 1}" }
            key to text
        }
        require(copy.size <= 10) { "reason=too_many_parameters max=10" }
        return CustomEvent(name, copy)
    }
    // Reject control characters and malformed UTF-16 instead of silently replacing them in URLs.
    private fun validText(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val ch = text[index++]
            if (ch.isISOControl()) return false
            if (ch.isHighSurrogate()) {
                if (index >= text.length || !text[index++].isLowSurrogate()) return false
            } else if (ch.isLowSurrogate()) return false
        }
        return true
    }
    fun error(name: String?, parameters: Map<*, *>?): WingError? = try { parse(name, parameters); null }
        catch (failure: Exception) { invalid(failure) }
    internal fun invalid(failure: Exception) = WingError(WingErrorCode.EVENT_INVALID_ARGUMENT, "events", "validate",
        details = if (failure is IllegalArgumentException && failure.message?.startsWith("reason=") == true)
            failure.message else "reason=unreadable_parameters")
}

internal fun interface CustomEventTransport { fun send(event: CustomEvent, identity: EventIdentity): Int }

internal class SingleAttemptEventTransport(
    private val endpoint: HttpUrl = "https://api.eventtrack.top/event/custom".toHttpUrl(),
) : CustomEventTransport {
    private class Attempt { val sent = AtomicBoolean() }
    private val client = OkHttpClient.Builder()
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS)
        .cache(null).authenticator(Authenticator.NONE).proxyAuthenticator(Authenticator.NONE)
        // OkHttp can otherwise follow HTTP 503 Retry-After: 0 even with connection retries off.
        .addNetworkInterceptor { chain ->
            val attempt = checkNotNull(chain.request().tag(Attempt::class.java))
            if (!attempt.sent.compareAndSet(false, true)) throw IOException("event_followup_disabled")
            chain.proceed(chain.request())
        }.build()
    override fun send(event: CustomEvent, identity: EventIdentity): Int {
        val url = endpoint.newBuilder().addQueryParameter("uid", identity.uid)
            .addQueryParameter("app_ver", identity.appVersion).addQueryParameter("pkg_name", identity.packageName)
            .addQueryParameter("event_name", event.name)
        event.parameters.forEachIndexed { index, (key, value) ->
            url.addQueryParameter("param_name_${index + 1}", key).addQueryParameter("param_value_${index + 1}", value)
        }
        val request = Request.Builder().url(url.build()).get().tag(Attempt::class.java, Attempt())
            .header("Cache-Control", "no-store").build()
        return client.newCall(request).execute().use { it.code }
    }
}

internal class CustomEventReporter(
    private val identity: () -> EventIdentity?,
    private val diagnose: (WingError) -> Unit,
    private val trace: (String) -> Unit,
    private val callback: (() -> Unit) -> Unit,
    private val transport: CustomEventTransport = SingleAttemptEventTransport(),
    private val executor: ExecutorService = ThreadPoolExecutor(0, 4, 30, TimeUnit.SECONDS,
        SynchronousQueue(), { task -> Thread(task, "Wing-custom-event").apply { isDaemon = true } }, ThreadPoolExecutor.AbortPolicy()),
) : AutoCloseable {
    fun submit(name: String?, parameters: Map<*, *>?, listener: WingEventListener?): WingEventSubmitResult {
        val event = try { CustomEventValidation.parse(name, parameters) }
            catch (failure: Exception) { return reject(CustomEventValidation.invalid(failure)) }
        val current = try { identity() } catch (_: Exception) { null } catch (_: LinkageError) { null }
        if (current == null || current.uid.isBlank() || current.appVersion.isBlank() || current.packageName.isBlank())
            return reject(WingError(WingErrorCode.EVENT_NOT_READY, "events", "submit"))
        val ref = DebugDiagnostics.reference(event.name)
        try {
            executor.execute {
                val error = try {
                    val status = transport.send(event, current)
                    if (status == 204) null else WingError(WingErrorCode.EVENT_REQUEST_FAILED, "events", "request",
                        details = "event_ref=$ref http_status=$status")
                } catch (failure: Exception) {
                    // Never log the request URL, UID or business values, including exception messages.
                    WingError(WingErrorCode.EVENT_REQUEST_FAILED, "events", "request",
                        details = "event_ref=$ref exception=${failure.javaClass.simpleName}")
                }
                if (error != null) diagnose(error)
                else trace("stage=event.complete event_ref=$ref http_status=204")
                if (listener != null) callback { runCatching { listener.onComplete(error) } }
            }
        } catch (_: RejectedExecutionException) {
            return reject(WingError(WingErrorCode.EVENT_BUSY, "events", "submit", details = "reason=no_available_worker"))
        }
        trace("stage=event.accepted event_ref=$ref parameter_count=${event.parameters.size}")
        return WingEventSubmitResult(null)
    }
    private fun reject(error: WingError): WingEventSubmitResult { diagnose(error); return WingEventSubmitResult(error) }
    override fun close() { executor.shutdown() }
}
