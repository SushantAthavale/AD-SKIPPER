package com.example.ytskipper

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type
import java.util.concurrent.TimeUnit

object Prefs {
    const val DEFAULT_PKG = "com.google.android.youtube"
    private fun sp(c: Context) = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val timestampsType: Type = object : TypeToken<ArrayList<Long>>() {}.type
    private val eventsType: Type = object : TypeToken<ArrayList<TrainEvent>>() {}.type
    private val strSetType: Type = object : TypeToken<MutableSet<String>>() {}.type
    private val mapSetType: Type = object : TypeToken<MutableMap<String, MutableSet<String>>>() {}.type

    fun enabled(c: Context) = sp(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("enabled", v).apply()
    fun delay(c: Context) = sp(c).getInt("delay", 300).coerceIn(0, 2000)
    fun setDelay(c: Context, v: Int) = sp(c).edit().putInt("delay", v.coerceIn(0, 2000)).apply()
    fun count(c: Context) = sp(c).getInt("count", 0).coerceAtLeast(0)
    fun lock(c: Context) = sp(c).getBoolean("lock", true)
    fun setLock(c: Context, v: Boolean) = sp(c).edit().putBoolean("lock", v).apply()
    fun userId(c: Context) = sp(c).getString("user_id", "") ?: ""
    fun setUserId(c: Context, v: String) = sp(c).edit().putString("user_id", v.trim()).apply()

    // --- Supported apps (allowlist) ---
    fun apps(c: Context): Set<String> {
        val json = sp(c).getString("apps", null) ?: return setOf(DEFAULT_PKG)
        return try {
            gson.fromJson<MutableSet<String>>(json, strSetType) ?: setOf(DEFAULT_PKG)
        } catch (e: Exception) {
            setOf(DEFAULT_PKG)
        }
    }

    fun setApps(c: Context, v: Set<String>) = sp(c).edit().putString("apps", gson.toJson(v)).apply()
    fun addApp(c: Context, pkg: String) = setApps(c, apps(c) + pkg)
    fun removeApp(c: Context, pkg: String) = setApps(c, apps(c) - pkg)

    // --- Training events ---
    data class TrainEvent(
        val timestamp: Long,
        val viewId: String?,
        val text: String?,
        val contentDesc: String?,
        val isCountdown: Boolean,
        val wasClicked: Boolean,
        var userLabel: Int = -1,  // -1=unlabeled, 0=false positive, 1=true positive, 2=missed
        val pkg: String? = null
    )

    private fun getEvents(c: Context): MutableList<TrainEvent> {
        val json = sp(c).getString("train_events", "[]") ?: "[]"
        val list = gson.fromJson(json, eventsType) as MutableList<TrainEvent>
        return if (list != null) list else mutableListOf()
    }

    private fun saveEvents(c: Context, list: List<TrainEvent>) {
        sp(c).edit().putString("train_events", gson.toJson(list)).apply()
    }

    fun recordEvent(c: Context, viewId: String?, text: String?, contentDesc: String?, isCountdown: Boolean, wasClicked: Boolean, pkg: String? = null) {
        val events = getEvents(c)
        events.add(TrainEvent(System.currentTimeMillis(), viewId, text, contentDesc, isCountdown, wasClicked, -1, pkg))
        // Keep last 200 events
        while (events.size > 200) events.removeAt(0)
        saveEvents(c, events)
    }

    fun getRecentEvents(c: Context, limit: Int = 20): List<TrainEvent> {
        return getEvents(c).reversed().take(limit).toList()
    }

    fun eventCount(c: Context): Int = getEvents(c).size

    fun labeledCount(c: Context): Int = getEvents(c).count { it.userLabel != -1 }

    fun labelEvent(c: Context, index: Int, label: Int) {
        val events = getEvents(c)
        val reversedIndex = events.size - 1 - index
        if (reversedIndex in events.indices) {
            events[reversedIndex] = events[reversedIndex].copy(userLabel = label)
            saveEvents(c, events)
        }
    }

    // Learned / blocked view IDs, scoped per package so apps never cross-contaminate
    private fun learnedMap(c: Context): MutableMap<String, MutableSet<String>> {
        val json = sp(c).getString("learned_ids_v2", null)
        if (json != null) {
            return try {
                gson.fromJson<MutableMap<String, MutableSet<String>>>(json, mapSetType) ?: mutableMapOf()
            } catch (e: Exception) {
                mutableMapOf()
            }
        }
        // Migrate the old flat YouTube-only set once
        val migrated = mutableMapOf<String, MutableSet<String>>()
        val old = sp(c).getString("learned_view_ids", null)
        if (old != null) {
            try {
                val set = gson.fromJson<MutableSet<String>>(old, strSetType)
                if (!set.isNullOrEmpty()) migrated[DEFAULT_PKG] = set
            } catch (e: Exception) {
            }
            sp(c).edit().remove("learned_view_ids").apply()
        }
        return migrated
    }

    private fun saveLearnedMap(c: Context, m: Map<String, MutableSet<String>>) =
        sp(c).edit().putString("learned_ids_v2", gson.toJson(m)).apply()

    private fun blockedMap(c: Context): MutableMap<String, MutableSet<String>> {
        val json = sp(c).getString("blocked_ids_v2", null) ?: return mutableMapOf()
        return try {
            gson.fromJson<MutableMap<String, MutableSet<String>>>(json, mapSetType) ?: mutableMapOf()
        } catch (e: Exception) {
            mutableMapOf()
        }
    }

    private fun saveBlockedMap(c: Context, m: Map<String, MutableSet<String>>) =
        sp(c).edit().putString("blocked_ids_v2", gson.toJson(m)).apply()

    fun learnedFor(c: Context, pkg: String): Set<String> = learnedMap(c)[pkg] ?: emptySet()
    fun blockedFor(c: Context, pkg: String): Set<String> = blockedMap(c)[pkg] ?: emptySet()

    fun learnFromFeedback(c: Context) {
        val events = getEvents(c)
        val learned = learnedMap(c)
        val blocked = blockedMap(c)
        for (e in events) {
            val id = e.viewId ?: continue
            val pkg = e.pkg ?: DEFAULT_PKG
            when (e.userLabel) {
                1, 2 -> {
                    learned.getOrPut(pkg) { mutableSetOf() }.add(id)
                    blocked[pkg]?.remove(id)
                }
                0 -> {
                    blocked.getOrPut(pkg) { mutableSetOf() }.add(id)
                    learned[pkg]?.remove(id)
                }
            }
        }
        cap(learned); cap(blocked)
        saveLearnedMap(c, learned)
        saveBlockedMap(c, blocked)
    }

    private fun cap(m: MutableMap<String, MutableSet<String>>) {
        for (k in m.keys.toList()) {
            val s = m[k] ?: continue
            if (s.size > 50) m[k] = s.toList().takeLast(50).toMutableSet()
        }
    }

    // --- Timestamp tracking for analytics ---
    private fun getTimestamps(c: Context): MutableList<Long> {
        val json = sp(c).getString("timestamps", "[]") ?: "[]"
        val list = gson.fromJson(json, timestampsType) as MutableList<Long>
        return if (list != null) list else mutableListOf()
    }

    private fun saveTimestamps(c: Context, list: List<Long>) {
        sp(c).edit().putString("timestamps", gson.toJson(list)).apply()
    }

    fun addCount(c: Context) {
        val now = System.currentTimeMillis()
        val ts = getTimestamps(c)
        ts.add(now)
        val cutoff = now - TimeUnit.DAYS.toMillis(7)
        ts.removeAll { it < cutoff }
        saveTimestamps(c, ts)
        sp(c).edit().putInt("count", ts.size).apply()
    }

    fun resetCount(c: Context) {
        saveTimestamps(c, emptyList())
        sp(c).edit().putInt("count", 0).apply()
    }

    fun getHourlyCounts(c: Context, hoursBack: Int = 24): IntArray {
        val now = System.currentTimeMillis()
        val hourly = IntArray(hoursBack) { 0 }
        val ts = getTimestamps(c)
        for (t in ts) {
            val hoursAgo = (now - t) / TimeUnit.HOURS.toMillis(1)
            if (hoursAgo < hoursBack) hourly[hoursAgo.toInt()]++
        }
        return hourly.reversedArray()
    }

    fun getDailyCounts(c: Context, daysBack: Int = 7): IntArray {
        val now = System.currentTimeMillis()
        val daily = IntArray(daysBack) { 0 }
        val ts = getTimestamps(c)
        for (t in ts) {
            val daysAgo = (now - t) / TimeUnit.DAYS.toMillis(1)
            if (daysAgo < daysBack) daily[daysAgo.toInt()]++
        }
        return daily.reversedArray()
    }

    fun getSuccessRate(c: Context): Double {
        val events = getEvents(c).filter { it.wasClicked }
        if (events.isEmpty()) return 1.0
        val labeled = events.filter { it.userLabel != -1 }
        if (labeled.isEmpty()) return 1.0
        return labeled.count { it.userLabel == 1 }.toDouble() / labeled.size
    }
}
