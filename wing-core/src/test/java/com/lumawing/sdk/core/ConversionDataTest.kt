package com.lumawing.sdk.core

import android.os.Looper
import com.lumawing.sdk.api.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ConversionDataTest {
    @Test fun retainsTypesAndNestedValuesWithoutSharingMutableVendorCollections() {
        val nested = mutableMapOf<String, Any?>("index" to 2, "nullable" to null)
        val list = mutableListOf<Any?>(nested, 3L, BigDecimal("0.12"))
        val raw = mutableMapOf<String, Any?>("is_first_launch" to true, "deep_link_value" to "book", "custom" to list)
        val frozen = ConversionDataSnapshot.copy(raw)
        nested["index"] = 9; list.clear(); raw.clear()
        assertEquals(true, frozen["is_first_launch"])
        val copied = frozen["custom"] as List<*>
        assertEquals(2, (copied[0] as Map<*, *>)["index"])
        assertTrue((copied[0] as Map<*, *>).containsKey("nullable"))
        assertEquals(3L, copied[1]); assertEquals(BigDecimal("0.12"), copied[2])
        assertThrows(UnsupportedOperationException::class.java) { (frozen as MutableMap)["x"] = "y" }
        assertThrows(UnsupportedOperationException::class.java) { (copied as MutableList).clear() }
        assertThrows(UnsupportedOperationException::class.java) { (copied[0] as MutableMap<*, *>).clear() }
    }

    @Test fun callbacksAreMainThreadLiveOnlyAndCancellationStopsQueuedDelivery() {
        val events = ConversionDataListeners()
        val received = mutableListOf<Map<String, Any?>>()
        var canceledCalls = 0; var lateCalls = 0
        val first = events.add(object : WingConversionDataListener {
            override fun onSuccess(data: Map<String, Any?>) { throw IllegalStateException("host callback") }
        })
        val live = events.add(object : WingConversionDataListener {
            override fun onSuccess(data: Map<String, Any?>) {
                assertEquals(Looper.getMainLooper(), Looper.myLooper()); received += data
            }
        })
        val canceled = events.add(object : WingConversionDataListener {
            override fun onSuccess(data: Map<String, Any?>) { canceledCalls++ }
        })
        val raw = mutableMapOf<String, Any?>("is_first_launch" to true)
        Thread { events.success(raw) }.apply { start(); join() }
        raw["is_first_launch"] = false
        canceled.close()
        val late = events.add(object : WingConversionDataListener {
            override fun onSuccess(data: Map<String, Any?>) { lateCalls++ }
        })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(mapOf("is_first_launch" to true)), received)
        assertEquals(0, canceledCalls); assertEquals(0, lateCalls)
        first.close(); live.close(); late.close()
        events.success(mapOf("later" to true)); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, received.size)
    }

    @Test fun failureAndRepeatedSuccessRemainIndependentEvents() {
        val events = ConversionDataListeners()
        var successes = 0; val errors = mutableListOf<WingError>()
        events.add(object : WingConversionDataListener {
            override fun onSuccess(data: Map<String, Any?>) { successes++ }
            override fun onError(error: WingError) { errors += error }
        })
        shadowOf(Looper.getMainLooper()).idle(); assertEquals(0, successes)
        events.success(emptyMap()); events.success(emptyMap())
        val failure = WingError(WingErrorCode.ATTRIBUTION_REQUEST_FAILED)
        events.error(failure); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, successes); assertEquals(listOf(failure), errors)
    }
}
