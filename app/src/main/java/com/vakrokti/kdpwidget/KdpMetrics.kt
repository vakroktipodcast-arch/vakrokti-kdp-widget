package com.vakrokti.kdpwidget

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class KdpTabMetrics(
    val royalties: String = "--",
    val orders: String = "--",
    val kenp: String = "--"
)

data class KdpSnapshot(
    val today: KdpTabMetrics = KdpTabMetrics(),
    val yesterday: KdpTabMetrics = KdpTabMetrics(),
    val thisMonth: KdpTabMetrics = KdpTabMetrics(),
    val currency: String = "INR",
    val updatedAtMillis: Long = 0L,
    val statusMessage: String = "Sign in to sync",
    val authRequired: Boolean = true,
    val isSyncing: Boolean = false
) {
    fun formattedUpdatedTime(): String {
        if (updatedAtMillis <= 0L) return "Not synced yet"
        val fmt = SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault())
        return "Synced " + fmt.format(Date(updatedAtMillis))
    }
}

object KdpStore {
    private const val PREFS = "vakrokti_kdp_prefs"
    private const val KEY_SNAPSHOT = "snapshot_json"
    private const val KEY_INTERVAL_HOURS = "refresh_interval_hours"

    const val DEFAULT_INTERVAL_HOURS = 2L

    fun load(context: Context): KdpSnapshot {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SNAPSHOT, null) ?: return KdpSnapshot()
        return try {
            val obj = JSONObject(raw)
            KdpSnapshot(
                today = parseTab(obj.optJSONObject("today")),
                yesterday = parseTab(obj.optJSONObject("yesterday")),
                thisMonth = parseTab(obj.optJSONObject("thisMonth")),
                currency = obj.optString("currency", "INR"),
                updatedAtMillis = obj.optLong("updatedAtMillis", 0L),
                statusMessage = obj.optString("statusMessage", "Sign in to sync"),
                authRequired = obj.optBoolean("authRequired", true),
                isSyncing = obj.optBoolean("isSyncing", false)
            )
        } catch (_: Exception) {
            KdpSnapshot()
        }
    }

    fun save(context: Context, snapshot: KdpSnapshot) {
        val obj = JSONObject().apply {
            put("today", encodeTab(snapshot.today))
            put("yesterday", encodeTab(snapshot.yesterday))
            put("thisMonth", encodeTab(snapshot.thisMonth))
            put("currency", snapshot.currency)
            put("updatedAtMillis", snapshot.updatedAtMillis)
            put("statusMessage", snapshot.statusMessage)
            put("authRequired", snapshot.authRequired)
            put("isSyncing", snapshot.isSyncing)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SNAPSHOT, obj.toString())
            .apply()
    }

    fun setSyncing(context: Context, syncing: Boolean, status: String? = null) {
        val current = load(context)
        save(
            context,
            current.copy(
                isSyncing = syncing,
                statusMessage = status ?: current.statusMessage
            )
        )
    }

    fun getIntervalHours(context: Context): Long {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_INTERVAL_HOURS, DEFAULT_INTERVAL_HOURS)
    }

    fun setIntervalHours(context: Context, hours: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_INTERVAL_HOURS, hours)
            .apply()
    }

    fun parseExtractedJson(jsonStr: String): KdpSnapshot? {
        return try {
            val obj = JSONObject(jsonStr)
            val today = parseTab(obj.optJSONObject("today"))
            val yesterday = parseTab(obj.optJSONObject("yesterday"))
            val thisMonth = parseTab(obj.optJSONObject("thisMonth"))
            val currency = obj.optString("currency", "INR").ifBlank { "INR" }
            val hasData = listOf(today, yesterday, thisMonth).any {
                it.royalties != "--" || it.orders != "--" || it.kenp != "--"
            }
            if (!hasData) return null
            KdpSnapshot(
                today = today,
                yesterday = yesterday,
                thisMonth = thisMonth,
                currency = currency,
                updatedAtMillis = System.currentTimeMillis(),
                statusMessage = "Synced",
                authRequired = false,
                isSyncing = false
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parseTab(obj: JSONObject?): KdpTabMetrics {
        if (obj == null) return KdpTabMetrics()
        return KdpTabMetrics(
            royalties = obj.optString("royalties", "--").ifBlank { "--" },
            orders = obj.optString("orders", "--").ifBlank { "--" },
            kenp = obj.optString("kenp", "--").ifBlank { "--" }
        )
    }

    private fun encodeTab(tab: KdpTabMetrics): JSONObject {
        return JSONObject().apply {
            put("royalties", tab.royalties)
            put("orders", tab.orders)
            put("kenp", tab.kenp)
        }
    }
}
