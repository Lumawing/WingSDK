package com.lumawing.sdk.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.gson.Gson
import com.lumawing.sdk.api.*
import java.math.BigDecimal

data class RevenuePolicy(val threshold: BigDecimal, val deductionPercent: BigDecimal) {
    fun net(rawUsd: BigDecimal, originalUsdEcpm: BigDecimal): BigDecimal? =
        if (threshold.signum() > 0 && originalUsdEcpm < threshold) null
        else rawUsd.multiply(BigDecimal.ONE.subtract(deductionPercent.movePointLeft(2)))
}
data class PaidImpression(val id: String, val placement: String, val type: WingAdType, val network: String,
    val currency: String, val amount: BigDecimal, val usd: BigDecimal?, val usdEcpm: BigDecimal?, val networkPlacement: String? = null)
data class RevenueEvent(val eventId: String, val name: String, val amount: BigDecimal, val currency: String,
    val placement: String?, val type: String?, val network: String?, val userId: String?, val cumulative: Boolean, val networkPlacement: String? = null) {
    /** Shared, bounded wire ID; old persisted payloads use this mapping too. */
    val reportingId: String get() = java.security.MessageDigest.getInstance("SHA-256")
        .digest(eventId.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

/** Pure decimal accumulator; a batch contains the entire eligible balance. */
class RevenueAccumulator(initial: BigDecimal = BigDecimal.ZERO) {
    var balance: BigDecimal = initial; private set
    fun add(value: BigDecimal): BigDecimal? {
        require(value.signum() >= 0)
        balance = balance.add(value)
        return if (balance >= BigDecimal("0.01")) balance.also { balance = BigDecimal.ZERO } else null
    }
}

class RevenueLedger(context: Context, private val diagnostic: (WingError) -> Unit, private val trace: (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis) :
    SQLiteOpenHelper(context, "wing-revenue-v1.db", null, 4) {
    private val gson = Gson()
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE seen (id TEXT PRIMARY KEY, time INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE balance (id TEXT PRIMARY KEY, value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE outbox (id INTEGER PRIMARY KEY AUTOINCREMENT, scope TEXT NOT NULL, target TEXT NOT NULL, payload TEXT NOT NULL, time INTEGER NOT NULL, state TEXT NOT NULL DEFAULT 'pending', attempts INTEGER NOT NULL DEFAULT 0, next_attempt INTEGER NOT NULL DEFAULT 0)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE outbox ADD COLUMN scope TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 3) {
            // Only the old AF balance contains net USD. Never merge raw Firebase revenue into it.
            db.execSQL("DELETE FROM balance WHERE id LIKE '%:firebase'")
            db.execSQL("UPDATE balance SET id=substr(id,1,length(id)-length(':appsflyer')) || ':shared001' WHERE id LIKE '%:appsflyer'")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE outbox ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE outbox ADD COLUMN next_attempt INTEGER NOT NULL DEFAULT 0")
        }
    }
    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        // A previous process may have died after the vendor accepted the event.
        val recovered = db.update("outbox", ContentValues().apply { put("state", "uncertain") }, "state='handing'", null)
        if (recovered > 0) diagnostic(WingError(WingErrorCode.REVENUE_HANDOFF_FAILED, stage = "revenue.recover", details = "uncertain=$recovered"))
    }
    @Synchronized fun record(scope: String, paid: PaidImpression, policy: RevenuePolicy, userId: String?, targets: Set<String>) {
        // Splash (and unsupported formats) must not affect either standard event or its balance.
        if (paid.type != WingAdType.REWARDED && paid.type != WingAdType.INTERSTITIAL) return
        if (paid.amount.signum() < 0 || paid.usd?.signum() == -1 || paid.usdEcpm?.signum() == -1 || !paid.currency.matches(Regex("[A-Z]{3}"))) {
            diagnostic(WingError(WingErrorCode.REVENUE_DATA_INVALID)); return
        }
        // An incomplete price can be corrected by a later callback for the same display.
        if (paid.usd == null || paid.usdEcpm == null) {
            diagnostic(WingError(WingErrorCode.USD_VALUE_UNAVAILABLE)); return
        }
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val key = "$scope:${paid.id}"
                if (db.insertWithOnConflict("seen", null, ContentValues().apply { put("id", key); put("time", now()) }, SQLiteDatabase.CONFLICT_IGNORE) == -1L) {
                    db.setTransactionSuccessful(); return
                }
                val net = policy.net(paid.usd, paid.usdEcpm).also {
                    if (it == null) trace("target=firebase/appsflyer filtered ecpm=${paid.usdEcpm} threshold=${policy.threshold}")
                }
                if (net != null && targets.isNotEmpty()) {
                    // Both platforms receive the same eligible net USD, including a valid zero.
                    val event = RevenueEvent(key, "ad_impression", net, "USD", paid.placement, paid.type.wireName, paid.network, userId, false, paid.networkPlacement)
                    for (target in targets) enqueue(db, scope, target, event)
                    trace("target=firebase/appsflyer event=ad_impression raw=${paid.amount} currency=${paid.currency} usd=${paid.usd} amount=$net deduction=${policy.deductionPercent}")
                    val balanceKey = "$scope:${userId.orEmpty().length}:${userId.orEmpty()}:shared001"
                    val previous = db.rawQuery("SELECT value FROM balance WHERE id=?", arrayOf(balanceKey)).use { if (it.moveToFirst()) it.getString(0).toBigDecimal() else BigDecimal.ZERO }
                    val accumulator = RevenueAccumulator(previous)
                    accumulator.add(net)?.let { total ->
                        val batch = RevenueEvent("$key:001", "ad_impression_001", total, "USD", null, null, null, userId, true)
                        // Both platform events and the balance change commit together.
                        for (target in targets) enqueue(db, scope, target, batch)
                    }
                    trace("target=shared001 raw=${paid.amount} amount=$net deduction=${policy.deductionPercent} previous=$previous balance=${accumulator.balance} batch=${previous.add(net) >= BigDecimal("0.01")}")
                    db.insertWithOnConflict("balance", null, ContentValues().apply { put("id", balanceKey); put("value", accumulator.balance.toPlainString()) }, SQLiteDatabase.CONFLICT_REPLACE)
                }
                trim(db)
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        } catch (_: Exception) { diagnostic(WingError(WingErrorCode.REVENUE_STORAGE_FAILED)) }
    }
    private fun enqueue(db: SQLiteDatabase, scope: String, target: String, event: RevenueEvent) {
        db.insertOrThrow("outbox", null, ContentValues().apply { put("scope", scope); put("target", target); put("payload", gson.toJson(event)); put("time", now()) })
    }
    private fun trim(db: SQLiteDatabase) {
        val expired = db.delete("outbox", "time < ?", arrayOf((now() - 7L * 86_400_000).toString()))
        var removed = expired
        for (target in listOf("firebase", "appsflyer")) {
            db.execSQL("DELETE FROM outbox WHERE target=? AND id NOT IN (SELECT id FROM outbox WHERE target=? ORDER BY id DESC LIMIT 1000)", arrayOf(target, target))
            db.rawQuery("SELECT changes()", null).use { if (it.moveToFirst()) removed += it.getInt(0) }
        }
        db.execSQL("DELETE FROM seen WHERE time < ?", arrayOf(now() - 7L * 86_400_000))
        while (payloadBytes(db) > 5L * 1024 * 1024) {
            db.execSQL("DELETE FROM outbox WHERE id=(SELECT MIN(id) FROM outbox)"); removed++
        }
        if (removed > 0) diagnostic(WingError(WingErrorCode.REVENUE_QUEUE_LIMIT))
    }
    private fun payloadBytes(db: SQLiteDatabase): Long {
        val cursor = db.rawQuery("SELECT COALESCE(SUM(length(CAST(payload AS BLOB))),0) FROM outbox", null)
        try { cursor.moveToFirst(); return cursor.getLong(0) }
        finally { cursor.close() }
    }
    /** Returns the next eligible retry time. An uncertain SDK call is never replayed. */
    @Synchronized fun drain(target: String, scope: String, submit: (RevenueEvent) -> Unit): Long? {
        try {
            val db = writableDatabase
            trim(db)
            val pending = db.rawQuery("SELECT id,payload,attempts FROM outbox WHERE target=? AND scope=? AND state='pending' AND next_attempt<=? ORDER BY id",
                arrayOf(target, scope, now().toString())).use { c ->
                buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getString(1), c.getInt(2))) }
            }
            for ((id, payload, attempts) in pending) {
                val event = try {
                    gson.fromJson(payload, RevenueEvent::class.java).also {
                        require(it != null && it.eventId.isNotBlank())
                        require(it.name in setOf("ad_impression", "ad_impression_001"))
                        require(it.currency.matches(Regex("[A-Z]{3}")))
                        require(it.amount.signum() >= 0 && it.amount.toDouble().isFinite())
                    }
                }
                catch (_: Exception) {
                    db.execSQL("UPDATE outbox SET state='failed' WHERE id=?", arrayOf(id))
                    diagnostic(WingError(WingErrorCode.REVENUE_DATA_INVALID, target, "revenue.decode")); continue
                }
                db.execSQL("UPDATE outbox SET state='handing' WHERE id=?", arrayOf(id))
                try {
                    submit(event)
                } catch (_: RevenueNotSubmittedException) {
                    val delay = longArrayOf(1_000, 4_000, 15_000).getOrNull(attempts)
                    db.execSQL("UPDATE outbox SET state=?,attempts=?,next_attempt=? WHERE id=?",
                        arrayOf<Any>(if (delay == null) "failed" else "pending", attempts + 1, now() + (delay ?: 0), id))
                    diagnostic(WingError(if (delay == null) WingErrorCode.REVENUE_RETRY_EXHAUSTED else WingErrorCode.REVENUE_HANDOFF_FAILED,
                        target, "revenue.preflight", delay != null, "attempt=${attempts + 1} event=${event.reportingId}"))
                    continue
                } catch (failure: Throwable) {
                    if (failure !is Exception && failure !is LinkageError) throw failure
                    db.execSQL("UPDATE outbox SET state='uncertain' WHERE id=?", arrayOf(id))
                    diagnostic(WingError(WingErrorCode.REVENUE_HANDOFF_FAILED, target, "revenue.uncertain", details = "event=${event.name} event_id=${event.reportingId} cause=${DebugDiagnostics.exception(failure)}"))
                    continue
                }
                // Keep deletion outside the vendor try: a storage failure must not cause a replay.
                db.delete("outbox", "id=?", arrayOf(id.toString()))
            }
            return db.rawQuery("SELECT MIN(next_attempt) FROM outbox WHERE target=? AND scope=? AND state='pending'",
                arrayOf(target, scope)).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
        } catch (_: Exception) { diagnostic(WingError(WingErrorCode.REVENUE_STORAGE_FAILED)); return null }
    }
    @Synchronized fun purge(target: String) {
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete("outbox", "target=?", arrayOf(target))
                // A target's queue can be purged without discarding the shared net balance.
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        } catch (_: Exception) { diagnostic(WingError(WingErrorCode.REVENUE_STORAGE_FAILED)) }
    }
}
