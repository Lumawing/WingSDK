package com.lumawing.sdk.core

import android.app.Application
import com.lumawing.sdk.api.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.math.BigDecimal

/** Uses Robolectric's native SQLite, without calling any reporting SDK. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class RevenueLedgerTest {
    private lateinit var app: Application
    private lateinit var ledger: RevenueLedger
    private val errors = mutableListOf<WingError>()
    @Before fun setup() {
        app = RuntimeEnvironment.getApplication()
        app.deleteDatabase("wing-revenue-v1.db")
        ledger = RevenueLedger(app, errors::add)
    }
    @After fun close() { ledger.close(); app.deleteDatabase("wing-revenue-v1.db") }
    private fun record(id: String, amount: String, user: String? = null, scope: String = "product-install-account",
        policy: RevenuePolicy = TestFixtures.config.policy, targets: Set<String> = setOf("firebase", "appsflyer")) =
        ledger.record(scope, TestFixtures.paid(id, amount), policy, user, targets)
    private fun drain(target: String, scope: String = "product-install-account") = mutableListOf<RevenueEvent>().also { ledger.drain(target, scope, it::add) }
    private fun amounts(values: List<RevenueEvent>) = values.map { it.amount.stripTrailingZeros().toPlainString() }

    @Test fun missingUsdCanBeCorrectedExactlyOnceButFilteredRevenueStaysFiltered() {
        val scope = "product-install-account"
        val targets = setOf("firebase", "appsflyer")
        val paid = TestFixtures.paid("corrected", "0.02").copy(currency = "EUR")
        ledger.record(scope, paid.copy(usd = null, usdEcpm = null), TestFixtures.config.policy, null, targets)
        assertEquals(WingErrorCode.USD_VALUE_UNAVAILABLE, errors.single().error)
        repeat(2) { ledger.record(scope, paid, TestFixtures.config.policy, null, targets) }
        record("filtered", "0.001")
        record("filtered", "0.02")
        val firebase = drain("firebase")
        assertEquals(listOf("0.016", "0.016"), amounts(firebase))
        assertEquals(listOf("ad_impression", "ad_impression_001"), firebase.map { it.name })
        assertEquals(firebase, drain("appsflyer"))
    }
    @Test fun linkageFailureDuringHandoffIsNotReplayedOrAllowedToBlockOtherEvents() {
        record("bad", "0.006")
        record("next", "0.006")
        val sent = mutableListOf<RevenueEvent>()
        ledger.drain("firebase", "product-install-account") {
            if (it.eventId.endsWith(":bad")) throw NoSuchMethodError("vendor")
            sent += it
        }
        assertEquals(1, sent.size)
        assertEquals(WingErrorCode.REVENUE_HANDOFF_FAILED, errors.single().error)
        assertTrue(drain("firebase").isEmpty())
        assertEquals(2, drain("appsflyer").size)
    }
    @Test fun actualTransactionsFilterDeductAccumulateAndDeduplicate() {
        listOf("0.004", "0.006", "0.005", "0.005").forEachIndexed { index, value -> record("imp-$index", value) }
        // Repeat the same provider callback before and after handoff.
        record("imp-1", "0.006")
        val af = drain("appsflyer"); val fb = drain("firebase")
        assertEquals(listOf("0.0048", "0.004", "0.004"), amounts(af.filterNot { it.cumulative }))
        assertEquals(listOf("0.0128"), amounts(af.filter { it.cumulative }))
        assertEquals(af, fb)
        record("imp-1", "0.006")
        assertTrue(drain("firebase").isEmpty()); assertTrue(drain("appsflyer").isEmpty())
        assertTrue(errors.isEmpty())
    }
    @Test fun balanceAndOutboxSurviveProcessEquivalentReopen() {
        record("1", "0.006"); ledger.close(); ledger = RevenueLedger(app, errors::add)
        record("2", "0.006"); record("3", "0.006")
        val af = drain("appsflyer")
        assertEquals(3, af.count { !it.cumulative })
        assertEquals(listOf("0.0144"), amounts(af.filter { it.cumulative }))
        assertEquals(af.filter { it.cumulative }, drain("firebase").filter { it.cumulative })
        assertTrue(errors.isEmpty())
    }
    @Test fun usersAndProviderIdentitiesDoNotMixBalancesOrPendingEvents() {
        val noDeduction = RevenuePolicy(BigDecimal.ZERO, BigDecimal.ZERO)
        record("1", "0.006", "a", policy = noDeduction)
        record("2", "0.006", "b", policy = noDeduction)
        record("3", "0.006", "a", "other-account", noDeduction)
        record("4", "0.005", "a", policy = noDeduction)
        val first = drain("appsflyer")
        assertEquals(listOf("0.011"), amounts(first.filter { it.cumulative }))
        assertEquals("a", first.single { it.cumulative }.userId)
        assertEquals(3, first.count { !it.cumulative })
        val other = drain("appsflyer", "other-account")
        assertEquals(1, other.size); assertFalse(other.single().cumulative)
    }
    @Test fun policyRefreshDoesNotRedeductStoredNetBalance() {
        record("1", "0.006")
        record("2", "0.006", policy = RevenuePolicy(BigDecimal.ZERO, BigDecimal("50")))
        record("3", "0.006", policy = RevenuePolicy(BigDecimal.ZERO, BigDecimal.ZERO))
        assertEquals(listOf("0.0138"), amounts(drain("appsflyer").filter { it.cumulative }))
    }
    @Test fun fullDeductionEmitsZeroSingleEventWithoutForcingCumulative() {
        record("1", "0.006")
        record("2", "0.1", policy = RevenuePolicy(BigDecimal.ZERO, BigDecimal("100")))
        val af = drain("appsflyer")
        assertEquals(listOf("0.0048", "0"), amounts(af))
        assertEquals(af, drain("firebase"))
        assertFalse(af.any { it.cumulative })
    }
    @Test fun ambiguousVendorHandoffIsNotBlindlyReplayedAfterReopen() {
        record("1", "0.006", targets = setOf("appsflyer"))
        ledger.drain("appsflyer", "product-install-account") { throw IllegalStateException("fake handoff interruption") }
        assertEquals(listOf(WingErrorCode.REVENUE_HANDOFF_FAILED), errors.map { it.error })
        ledger.close(); ledger = RevenueLedger(app, errors::add)
        assertTrue(drain("appsflyer").isEmpty())
        ledger.readableDatabase.rawQuery("SELECT state FROM outbox", null).use { assertTrue(it.moveToFirst()); assertEquals("uncertain", it.getString(0)) }
    }
    @Test fun definitelyUnsubmittedEventsRetryOnScheduleAndSurviveReopen() {
        var clock = System.currentTimeMillis()
        ledger.close(); ledger = RevenueLedger(app, errors::add, now = { clock })
        record("1", "0.006", targets = setOf("appsflyer"))
        var calls = 0
        val next = ledger.drain("appsflyer", "product-install-account") { calls++; throw RevenueNotSubmittedException() }
        assertEquals(clock + 1000, next)
        assertTrue(drain("appsflyer").isEmpty())
        ledger.close(); ledger = RevenueLedger(app, errors::add, now = { clock })
        clock += 1000
        val delivered = drain("appsflyer")
        assertEquals(1, delivered.size); assertEquals(1, calls)
        assertTrue(drain("appsflyer").isEmpty())
    }
    @Test fun definitelyUnsubmittedRetriesAreBoundedWithoutBlockingOtherRows() {
        var clock = System.currentTimeMillis()
        ledger.close(); ledger = RevenueLedger(app, errors::add, now = { clock })
        record("bad", "0.006", targets = setOf("appsflyer"))
        var calls = 0
        for (delay in listOf(0L, 1000L, 4000L, 15000L)) {
            clock += delay
            ledger.drain("appsflyer", "product-install-account") { calls++; throw RevenueNotSubmittedException() }
        }
        assertEquals(4, calls)
        assertTrue(drain("appsflyer").isEmpty())
        assertEquals(WingErrorCode.REVENUE_RETRY_EXHAUSTED, errors.last().error)
        record("good", "0.006", targets = setOf("appsflyer"))
        assertEquals(1, drain("appsflyer").size)
    }
    @Test fun processDeathDuringHandoffIsQuarantinedButLaterEventsContinue() {
        record("old", "0.006", targets = setOf("appsflyer"))
        ledger.writableDatabase.execSQL("UPDATE outbox SET state='handing'")
        ledger.close(); ledger = RevenueLedger(app, errors::add)
        record("next", "0.006", targets = setOf("appsflyer"))
        assertEquals(1, drain("appsflyer").size)
        assertTrue(errors.any { it.error == WingErrorCode.REVENUE_HANDOFF_FAILED })
    }
    @Test fun malformedPersistedPayloadDoesNotBlockValidEvents() {
        record("bad", "0.006", targets = setOf("appsflyer"))
        ledger.writableDatabase.execSQL("UPDATE outbox SET payload='not-json'")
        record("good", "0.006", targets = setOf("appsflyer"))
        assertEquals(1, drain("appsflyer").size)
        assertEquals(WingErrorCode.REVENUE_DATA_INVALID, errors.single().error)
    }
    @Test fun reportingIdIsBoundedStableAndDistinctForCumulativeEvents() {
        record("long-id-".repeat(50), "0.02")
        val fb = drain("firebase"); val af = drain("appsflyer")
        assertTrue(fb.all { it.reportingId.matches(Regex("[0-9a-f]{64}")) })
        assertEquals(fb.map { it.reportingId }, af.map { it.reportingId })
        assertNotEquals(fb[0].reportingId, fb[1].reportingId)
    }
    @Test fun purgeRemovesTargetQueueButPreservesSharedNetBalance() {
        record("1", "0.006")
        ledger.purge("appsflyer")
        assertTrue(drain("appsflyer").isEmpty())
        assertEquals(1, drain("firebase").size)
        record("2", "0.006")
        assertFalse(drain("appsflyer").any { it.cumulative })
        record("3", "0.006")
        assertEquals(listOf("0.0144"), amounts(drain("appsflyer").filter { it.cumulative }))
    }
    @Test fun invalidIncomeNeverConsumesTheDeduplicationId() {
        record("1", "-1")
        assertEquals(WingErrorCode.REVENUE_DATA_INVALID, errors.single().error)
        record("1", "0.006")
        assertEquals(1, drain("appsflyer").size)
    }
    @Test fun expiredQueueEntriesAreRemovedBeforeHandoff() {
        record("1", "0.006")
        ledger.writableDatabase.execSQL("UPDATE outbox SET time=0")
        assertTrue(drain("appsflyer").isEmpty()); assertTrue(drain("firebase").isEmpty())
        assertTrue(errors.any { it.error == WingErrorCode.REVENUE_QUEUE_LIMIT })
    }

    @Test fun bothCumulativeEventsAppearInTheSameTransactionOnlyAtNetThreshold() {
        record("1", "0.006"); record("2", "0.006")
        assertFalse(drain("firebase").any { it.cumulative })
        assertFalse(drain("appsflyer").any { it.cumulative })
        record("3", "0.006")
        val fb = drain("firebase").single { it.cumulative }
        assertEquals(BigDecimal("0.0144"), fb.amount.stripTrailingZeros())
        assertEquals(fb, drain("appsflyer").single { it.cumulative })
    }

    @Test fun filteredAndFullyDeductedIncomeNeverAdvancesEitherCumulativeEvent() {
        record("filtered", "0.004")
        record("zero", "0.1", policy = RevenuePolicy(BigDecimal.ZERO, BigDecimal("100")))
        val fb = drain("firebase"); val af = drain("appsflyer")
        assertEquals(af, fb)
        assertEquals(listOf("0"), amounts(af))
        assertFalse(fb.any { it.cumulative }); assertFalse(af.any { it.cumulative })
    }

    @Test fun splashNeverCreatesStandardEventsNorConsumesDedupIdOrBalance() {
        record("before", "0.006")
        ledger.record("product-install-account", TestFixtures.paid("splash", "1").copy(type = WingAdType.APP_OPEN),
            TestFixtures.config.policy, null, setOf("firebase", "appsflyer"))
        assertEquals(1, drain("firebase").size); assertEquals(1, drain("appsflyer").size)
        // Same ID remains usable for an eligible impression; splash did not enter the ledger.
        record("splash", "0.006"); record("after", "0.006")
        val fb = drain("firebase"); val af = drain("appsflyer")
        assertEquals(listOf("0.0144"), amounts(fb.filter { it.cumulative }))
        assertEquals(fb.filter { it.cumulative }, af.filter { it.cumulative })
    }

    @Test fun unavailableUsdOrEcpmSkipsBothTargetsWithoutInventingRevenue() {
        for (paid in listOf(TestFixtures.paid("missing-usd", "1").copy(currency = "CNY", usd = null),
            TestFixtures.paid("missing-ecpm", "1").copy(usdEcpm = null))) {
            ledger.record("product-install-account", paid, TestFixtures.config.policy, null, setOf("firebase", "appsflyer"))
        }
        assertTrue(drain("firebase").isEmpty())
        assertTrue(drain("appsflyer").isEmpty())
        assertEquals(listOf(WingErrorCode.USD_VALUE_UNAVAILABLE, WingErrorCode.USD_VALUE_UNAVAILABLE), errors.map { it.error })
    }

    @Test fun nonUsdPaidValuesUseTheSameProvidedUsdForBothTargets() {
        val paid = TestFixtures.paid("converted", "0.02").copy(amount = BigDecimal("0.14"), currency = "CNY")
        ledger.record("product-install-account", paid, TestFixtures.config.policy, null, setOf("firebase", "appsflyer"))
        val af = drain("appsflyer")
        assertEquals(listOf("0.016", "0.016"), amounts(af))
        assertTrue(af.all { it.currency == "USD" })
        assertEquals(af, drain("firebase"))
    }

    @Test fun duplicateCallbackAfterRuleChangeDoesNotRecalculateFilteredOrPendingIncome() {
        record("filtered", "0.004")
        record("pending", "0.006")
        val noDeduction = RevenuePolicy(BigDecimal.ZERO, BigDecimal.ZERO)
        record("filtered", "0.004", policy = noDeduction)
        record("pending", "0.006", policy = noDeduction)
        record("next", "0.006", policy = noDeduction)
        val af = drain("appsflyer")
        assertEquals(listOf("0.0048", "0.006", "0.0108"), amounts(af))
        assertEquals(af, drain("firebase"))
    }

    @Test fun legacyPendingFirebasePayloadIsNotRewrittenOnUpgrade() {
        record("legacy", "0.006")
        val db = ledger.writableDatabase
        // A 1.2.0 queue contains Firebase raw revenue alongside AF net revenue.
        db.rawQuery("SELECT id,payload FROM outbox WHERE target='firebase'", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            val gson = com.google.gson.Gson()
            val event = gson.fromJson(cursor.getString(1), RevenueEvent::class.java)
            db.execSQL("UPDATE outbox SET payload=? WHERE id=?", arrayOf(gson.toJson(event.copy(amount = BigDecimal("0.006"))), cursor.getLong(0)))
        }
        ledger.close(); ledger = RevenueLedger(app, errors::add)
        record("new", "0.006", policy = RevenuePolicy(BigDecimal.ZERO, BigDecimal.ZERO))
        val fb = drain("firebase"); val af = drain("appsflyer")
        assertEquals(listOf("0.006", "0.006", "0.0108"), amounts(fb))
        assertEquals(listOf("0.0048", "0.006", "0.0108"), amounts(af))
        assertEquals(fb.drop(1), af.drop(1))
    }

    @Test fun versionThreeMigrationPreservesPendingPayloadsAndSharedBalance() {
        record("before", "0.006")
        val db = ledger.writableDatabase
        db.execSQL("ALTER TABLE outbox RENAME TO outbox_new")
        db.execSQL("CREATE TABLE outbox (id INTEGER PRIMARY KEY AUTOINCREMENT, scope TEXT NOT NULL, target TEXT NOT NULL, payload TEXT NOT NULL, time INTEGER NOT NULL, state TEXT NOT NULL DEFAULT 'pending')")
        db.execSQL("INSERT INTO outbox(id,scope,target,payload,time,state) SELECT id,scope,target,payload,time,state FROM outbox_new")
        db.execSQL("DROP TABLE outbox_new")
        db.version = 3
        ledger.close(); ledger = RevenueLedger(app, errors::add)
        record("after1", "0.006"); record("after2", "0.006")
        val af = drain("appsflyer"); val fb = drain("firebase")
        assertEquals(3, af.count { !it.cumulative })
        assertTrue(af.first().eventId.endsWith(":before"))
        assertEquals(listOf("0.0144"), amounts(af.filter { it.cumulative }))
        assertEquals(af.filter { it.cumulative }, fb.filter { it.cumulative })
        assertTrue(errors.isEmpty())
    }

    @Test fun upgradingOldLedgerUsesOnlyExistingNetAfBalance() {
        // Recreate the two version-2 balances: raw Firebase USD must not enter shared net USD.
        val db = ledger.writableDatabase
        db.execSQL("INSERT INTO balance VALUES ('product-install-account:0::firebase','0.009')")
        db.execSQL("INSERT INTO balance VALUES ('product-install-account:0::appsflyer','0.0088')")
        db.execSQL("ALTER TABLE outbox RENAME TO outbox_new")
        db.execSQL("CREATE TABLE outbox (id INTEGER PRIMARY KEY AUTOINCREMENT, scope TEXT NOT NULL, target TEXT NOT NULL, payload TEXT NOT NULL, time INTEGER NOT NULL, state TEXT NOT NULL DEFAULT 'pending')")
        db.execSQL("DROP TABLE outbox_new")
        db.version = 2
        ledger.close(); ledger = RevenueLedger(app, errors::add)
        record("next", "0.005")
        val fb = drain("firebase").single { it.cumulative }
        assertEquals("0.0128", fb.amount.stripTrailingZeros().toPlainString())
        assertEquals(fb, drain("appsflyer").single { it.cumulative })
        assertTrue(errors.isEmpty())
    }
}
