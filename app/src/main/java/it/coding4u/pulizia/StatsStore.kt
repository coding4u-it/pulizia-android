package it.coding4u.pulizia

import android.content.Context
import org.json.JSONObject

data class CleanupStats(
    val total: Int = 0,
    val lastCleanup: String = "",
    val lastFreed: Long = 0L
)

class StatsStore(context: Context) {
    private val prefs = context.getSharedPreferences("pulizia_stats", Context.MODE_PRIVATE)

    fun record(freedBytes: Long, timestamp: String) {
        val current = load()
        val json = JSONObject()
            .put("total", current.total + 1)
            .put("lastCleanup", timestamp)
            .put("lastFreed", freedBytes)
        prefs.edit().putString("stats", json.toString()).apply()
    }

    fun load(): CleanupStats {
        val raw = prefs.getString("stats", null) ?: return CleanupStats()
        return try {
            val json = JSONObject(raw)
            CleanupStats(
                total = json.optInt("total"),
                lastCleanup = json.optString("lastCleanup"),
                lastFreed = json.optLong("lastFreed")
            )
        } catch (_: Exception) {
            CleanupStats()
        }
    }
}
