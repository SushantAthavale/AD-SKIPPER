package com.example.ytskipper

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type
import java.util.Calendar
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
    fun onboarded(c: Context) = sp(c).getBoolean("onboarded", false)
    fun setOnboarded(c: Context, v: Boolean) = sp(c).edit().putBoolean("onboarded", v).apply()
    fun userId(c: Context) = sp(c).getString("user_id", "") ?: ""
    fun setUserId(c: Context, v: String) = sp(c).edit().putString("user_id", v.trim()).apply()
    fun notifAsked(c: Context) = sp(c).getBoolean("notif_asked", false)
    fun setNotifAsked(c: Context) = sp(c).edit().putBoolean("notif_asked", true).apply()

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

        // Weekly milestone cycle: resets Sunday 12:00 AM
        var weekStart = sp(c).getLong("week_start", 0L)
        val expired = weekStart <= 0 || now >= weekStart + TimeUnit.DAYS.toMillis(7)
        if (expired) weekStart = sundayStart(now)
        val week = if (expired) 1 else sp(c).getInt("week_count", 0) + 1
        sp(c).edit()
            .putInt("count", ts.size)
            .putLong("week_start", weekStart)
            .putInt("week_count", week)
            .putInt("lifetime", lifetime(c) + 1)
            .apply()

        if (week in Milestones.STEPS) {
            recordMilestone(c, week)
            learnFromFeedback(c)
            setPendingMilestone(c, week)
            Milestones.notifyIfHit(c, week)
        }
    }

    fun lifetime(c: Context) = sp(c).getInt("lifetime", 0).coerceAtLeast(0)

    fun countSince(c: Context, since: Long): Int = getTimestamps(c).count { it >= since }

    // --- Weekly milestone cycle ---
    private fun sundayStart(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -(get(Calendar.DAY_OF_WEEK) - 1))
    }.timeInMillis

    fun weekStart(c: Context): Long {
        val stored = sp(c).getLong("week_start", 0L)
        val now = System.currentTimeMillis()
        return if (stored > 0 && now < stored + TimeUnit.DAYS.toMillis(7)) stored
        else sundayStart(now)
    }

    fun weekCount(c: Context): Int {
        val stored = sp(c).getLong("week_start", 0L)
        val now = System.currentTimeMillis()
        return if (stored > 0 && now < stored + TimeUnit.DAYS.toMillis(7))
            sp(c).getInt("week_count", 0).coerceAtLeast(0) else 0
    }

    // --- Milestone history: entries encoded "timestamp:step" ---
    private val strListType: Type = object : TypeToken<MutableList<String>>() {}.type

    fun milestoneHistory(c: Context): List<Pair<Long, Int>> {
        val json = sp(c).getString("milestones", "[]") ?: "[]"
        return try {
            (gson.fromJson<MutableList<String>>(json, strListType) ?: mutableListOf()).mapNotNull {
                val p = it.split(':')
                if (p.size == 2) p[0].toLongOrNull()?.let { ts -> p[1].toIntOrNull()?.let { s -> ts to s } } else null
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun recordMilestone(c: Context, step: Int) {
        val kept = (milestoneHistory(c) + (System.currentTimeMillis() to step)).takeLast(200)
        sp(c).edit().putString("milestones", gson.toJson(kept.map { "${it.first}:${it.second}" })).apply()
    }

    fun setPendingMilestone(c: Context, step: Int) = sp(c).edit().putInt("pending_milestone", step).apply()
    fun pendingMilestone(c: Context) = sp(c).getInt("pending_milestone", 0)

    fun milestoneStats(c: Context): Triple<Int, Int, Int> {
        val hist = milestoneHistory(c)
        val now = Calendar.getInstance()
        val ws = weekStart(c)
        val refYear = now.get(Calendar.YEAR)
        val refMonth = now.get(Calendar.MONTH)
        var week = 0
        var month = 0
        var year = 0
        for ((ts, _) in hist) {
            val cal = Calendar.getInstance().apply { timeInMillis = ts }
            if (ts >= ws) week++
            if (cal.get(Calendar.YEAR) == refYear && cal.get(Calendar.MONTH) == refMonth) month++
            if (cal.get(Calendar.YEAR) == refYear) year++
        }
        return Triple(week, month, year)
    }

    // Agent self-analysis helpers
    fun peakHour(c: Context): Int? {
        val ts = getTimestamps(c)
        if (ts.isEmpty()) return null
        return ts.groupingBy {
            Calendar.getInstance().apply { timeInMillis = it }.get(Calendar.HOUR_OF_DAY)
        }.eachCount().maxByOrNull { it.value }?.key
    }

    fun learnedCount(c: Context): Int = learnedMap(c).values.sumOf { it.size }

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

    // Correct = label 1 (true positive); wrong (0) and missed (2) count against accuracy
    fun getSuccessRate(c: Context): Double {
        val labeled = getEvents(c).filter { it.userLabel != -1 }
        if (labeled.isEmpty()) return 1.0
        return labeled.count { it.userLabel == 1 }.toDouble() / labeled.size
    }
}
