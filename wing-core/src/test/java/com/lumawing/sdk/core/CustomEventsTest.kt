package com.lumawing.sdk.core

import com.lumawing.sdk.api.*
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger

class CustomEventsTest {
    private val identity = EventIdentity("af-install-id", "2.3.4", "com.cp.game")
    @Test fun valuesAreCopiedAndConvertedWithoutTruncating() {
        val values = linkedMapOf<String, Any>("text" to "中文 &+😀", "int" to 10, "bool" to true, "empty" to "")
        val parsed = CustomEventValidation.parse("w_round", values)
        values["int"] = 99
        assertEquals(listOf("中文 &+😀", "10", "true", ""), parsed.parameters.map { it.second })
        assertEquals(10, CustomEventValidation.parse("ten", (1..10).associate { "p$it" to it }).parameters.size)
    }
    @Test fun invalidInputsReturnExplicitErrors() {
        val inputs = listOf(
            null to emptyMap<String, Any>(), " " to emptyMap<String, Any>(), "event\n" to emptyMap<String, Any>(),
            "event" to null, "event" to (1..11).associate { "p$it" to it },
            "event" to mapOf("" to 1), "event" to mapOf(5 to "value"),
            "event" to mapOf("p" to null), "event" to mapOf("p" to listOf(1)),
            "event" to mapOf("p" to mapOf("a" to 1)), "event" to mapOf("p" to Double.NaN),
            "event" to mapOf("p" to Float.POSITIVE_INFINITY), "event" to mapOf("p" to "bad\uD800"),
        )
        for ((name, params) in inputs) assertEquals(WingErrorCode.EVENT_INVALID_ARGUMENT, CustomEventValidation.error(name, params)?.error)
    }
    @Test fun requestContainsOnlyProtocolFieldsWithCorrectEncoding() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(204))
            val transport = SingleAttemptEventTransport(server.url("/event/custom"))
            assertEquals(204, transport.send(CustomEventValidation.parse("w_round", linkedMapOf("a &" to "中文&x=2+😀", "round" to 10)), identity))
            val request = server.takeRequest(2, TimeUnit.SECONDS)!!
            val url = request.requestUrl!!
            assertEquals("GET", request.method)
            assertEquals("/event/custom", url.encodedPath)
            assertEquals("af-install-id", url.queryParameter("uid"))
            assertEquals("2.3.4", url.queryParameter("app_ver"))
            assertEquals("com.cp.game", url.queryParameter("pkg_name"))
            assertEquals("w_round", url.queryParameter("event_name"))
            assertEquals("a &", url.queryParameter("param_name_1"))
            assertEquals("中文&x=2+😀", url.queryParameter("param_value_1"))
            assertEquals("10", url.queryParameter("param_value_2"))
            assertNull(url.queryParameter("product_surface"))
            assertEquals(8, url.querySize)
        }
    }
    @Test fun redirectsAndServerRetryHintsNeverSendASecondRequest() {
        for (status in listOf(302, 401, 408, 429, 503)) {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setResponseCode(status).addHeader("Location", server.url("/other")).addHeader("Retry-After", "0"))
                server.enqueue(MockResponse().setResponseCode(204))
                runCatching { SingleAttemptEventTransport(server.url("/event/custom")).send(CustomEvent("event", emptyList()), identity) }
                assertEquals("status=$status", 1, server.requestCount)
            }
        }
    }
    @Test fun disconnectedResponseNeverRetries() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            server.enqueue(MockResponse().setResponseCode(204))
            val result = runCatching { SingleAttemptEventTransport(server.url("/event/custom")).send(CustomEvent("event", emptyList()), identity) }
            assertTrue(result.isFailure)
            assertEquals(1, server.requestCount)
        }
    }
    @Test fun notReadyAndInvalidCallsDoNotSendOrScheduleCallbacks() {
        val sends = AtomicInteger()
        CustomEventReporter({ null }, {}, {}, { fail("unexpected callback") }, CustomEventTransport { _, _ -> sends.incrementAndGet(); 204 }).use { reporter ->
            assertEquals(WingErrorCode.EVENT_INVALID_ARGUMENT, reporter.submit("", emptyMap<String, Any>(), null).error?.error)
            assertEquals(WingErrorCode.EVENT_NOT_READY, reporter.submit("event", emptyMap<String, Any>(), WingEventListener {}).error?.error)
            assertEquals(0, sends.get())
        }
    }
    @Test fun successfulReceiptIsSeparateFromAcceptanceAndUsesCallbackDispatcher() {
        val callbacks = LinkedBlockingQueue<() -> Unit>()
        var complete = false
        CustomEventReporter({ identity }, {}, {}, { callbacks.add(it) }, CustomEventTransport { _, _ -> 204 }).use { reporter ->
            val result = reporter.submit("event", emptyMap<String, Any>(), WingEventListener { assertNull(it); complete = true })
            assertTrue(result.accepted); assertNull(result.error)
            val action = callbacks.poll(2, TimeUnit.SECONDS)!!
            assertFalse(complete)
            action(); assertTrue(complete)
        }
    }
    @Test fun httpFailureAndNetworkFailureFinishOnceAndDoNotLeakValues() {
        for (status in listOf(200, 500, -1)) {
            val sends = AtomicInteger()
            val done = CountDownLatch(1)
            val logs = CopyOnWriteArrayList<WingError>()
            CustomEventReporter({ identity }, { logs.add(it) }, {}, { it() }, CustomEventTransport { _, _ ->
                sends.incrementAndGet()
                if (status < 0) throw IOException("https://secret.example?uid=af-install-id")
                status
            }).use { reporter ->
                assertTrue(reporter.submit("event", emptyMap<String, Any>(), WingEventListener {
                    assertEquals(WingErrorCode.EVENT_REQUEST_FAILED, it?.error)
                    assertFalse(it!!.retryable); done.countDown()
                }).accepted)
                assertTrue(done.await(2, TimeUnit.SECONDS))
            }
            assertEquals(1, sends.get())
            assertEquals(1, logs.size)
            assertFalse(logs.single().details.orEmpty().contains("secret"))
            assertFalse(logs.single().details.orEmpty().contains(identity.uid))
        }
    }
    @Test fun saturatedWorkersRejectWithoutQueuing() {
        val release = CountDownLatch(1)
        val started = CountDownLatch(4)
        val completed = CountDownLatch(4)
        CustomEventReporter({ identity }, {}, {}, { it() }, CustomEventTransport { _, _ ->
            started.countDown(); release.await(3, TimeUnit.SECONDS); 204
        }).use { reporter ->
            try {
                repeat(4) { assertTrue(reporter.submit("event", emptyMap<String, Any>(), WingEventListener { completed.countDown() }).accepted) }
                assertTrue(started.await(2, TimeUnit.SECONDS))
                assertEquals(WingErrorCode.EVENT_BUSY, reporter.submit("fifth", emptyMap<String, Any>(), WingEventListener { fail("rejected callback") }).error?.error)
            } finally { release.countDown() }
            assertTrue(completed.await(2, TimeUnit.SECONDS))
        }
    }
}
