package com.example.ytskipper

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.json.JSONArray
import org.json.JSONObject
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
    private val intMapType: Type = object : TypeToken<MutableMap<String, Int>>() {}.type

    fun enabled(c: Context) = sp(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("enabled", v).apply()
        SkipWidgetProvider.update(c)
    }

    // Temporary pause: skipping is suppressed until the timestamp, then resumes by itself
    fun snoozedUntil(c: Context) = sp(c).getLong("snoozed_until", 0L)
    fun isSnoozed(c: Context) = snoozedUntil(c) > System.currentTimeMillis()
    fun setSnooze(c: Context, untilMs: Long) {
        sp(c).edit().putLong("snoozed_until", untilMs).apply()
        SkipWidgetProvider.update(c)
    }
    fun clearSnooze(c: Context) {
        sp(c).edit().putLong("snoozed_until", 0L).apply()
        SkipWidgetProvider.update(c)
    }
    fun alertSnooze(c: Context) = sp(c).getBoolean("snooze_from_alert", false)
    fun setAlertSnooze(c: Context, v: Boolean) = sp(c).edit().putBoolean("snooze_from_alert", v).apply()
    fun snoozeMinutesLeft(c: Context): Int {
        val ms = snoozedUntil(c) - System.currentTimeMillis()
        return if (ms <= 0) 0 else Math.ceil(ms / 60_000.0).toInt()
    }

    // --- Security-alert detection (agent stands down when another app warns about it) ---
    private val defaultAlertPhrases = listOf(
        "suspicious accessibility",
        "accessibility service",
        "accessibility permission",
        "security alert",
        "screen access",
        "screen capture",
        "screen recording",
        "accessibility data",
        "accessibility detected",
        "overlay detected",
        "obscured by another app",
        "tapjacking",
        "monitor your screen",
        "untrusted app",
        "harmful app",
        "dangerous app"
    )

    fun alertPhrases(c: Context): List<String> {
        val json = sp(c).getString("alert_phrases", null) ?: return defaultAlertPhrases
        return try {
            val list = gson.fromJson<MutableList<String>>(json, strListType)
            if (list.isNullOrEmpty()) defaultAlertPhrases else list
        } catch (e: Exception) {
            defaultAlertPhrases
        }
    }

    fun setAlertPhrases(c: Context, v: List<String>) =
        sp(c).edit().putString("alert_phrases", gson.toJson(v)).apply()

    // Phrases the user rejected via "Not a warning" - never brake on these again
    fun alertMuted(c: Context): Set<String> {
        val json = sp(c).getString("alert_muted", null) ?: return emptySet()
        return try {
            gson.fromJson<MutableSet<String>>(json, strSetType) ?: emptySet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    fun muteAlertPhrase(c: Context, phrase: String) {
        val key = phrase.trim().lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
        if (key.isEmpty()) return
        val s = alertMuted(c).toMutableSet()
        s.add(key)
        val capped: Set<String> = s.toList().takeLast(30).toSet()
        sp(c).edit().putString("alert_muted", gson.toJson(capped)).apply()
    }

    fun alertAutoSnooze(c: Context) = sp(c).getBoolean("alert_auto_snooze", true)
    fun setAlertAutoSnooze(c: Context, v: Boolean) = sp(c).edit().putBoolean("alert_auto_snooze", v).apply()

    fun safeGuard(c: Context) = sp(c).getBoolean("safe_guard", true)
    fun setSafeGuard(c: Context, v: Boolean) = sp(c).edit().putBoolean("safe_guard", v).apply()
    fun autoPausePay(c: Context) = sp(c).getBoolean("auto_pause_pay", true)
    fun setAutoPausePay(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto_pause_pay", v).apply()

    fun weeklyRecapAt(c: Context) = sp(c).getLong("weekly_recap_at", 0L)
    fun setWeeklyRecapAt(c: Context, v: Long) = sp(c).edit().putLong("weekly_recap_at", v).apply()

    fun updateReminder(c: Context) = sp(c).getBoolean("update_reminder", true)
    fun setUpdateReminder(c: Context, v: Boolean) = sp(c).edit().putBoolean("update_reminder", v).apply()
    fun updateReminderNext(c: Context) = sp(c).getLong("update_reminder_next", 0L)
    fun setUpdateReminderNext(c: Context, v: Long) = sp(c).edit().putLong("update_reminder_next", v).apply()

    fun guardSnoozeUntil(c: Context) = sp(c).getLong("guard_snooze_until", 0L)
    fun setGuardSnoozeUntil(c: Context, v: Long) = sp(c).edit().putLong("guard_snooze_until", v).apply()
    fun alertHits(c: Context) = sp(c).getInt("alert_hits", 0).coerceAtLeast(0)
    fun bumpAlertHits(c: Context) = sp(c).edit().putInt("alert_hits", alertHits(c) + 1).apply()

    fun alertApps(c: Context): Map<String, Int> {
        val json = sp(c).getString("alert_apps", null) ?: return emptyMap()
        return try {
            gson.fromJson<MutableMap<String, Int>>(json, mapIntType) ?: emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun bumpAlertApp(c: Context, pkg: String) {
        val m = alertApps(c).toMutableMap()
        m[pkg] = (m[pkg] ?: 0) + 1
        sp(c).edit().putString("alert_apps", gson.toJson(m)).apply()
    }
    fun delay(c: Context) = sp(c).getInt("delay", 300).coerceIn(0, 2000)
    fun setDelay(c: Context, v: Int) = sp(c).edit().putInt("delay", v.coerceIn(0, 2000)).apply()
    fun count(c: Context) = sp(c).getInt("count", 0).coerceAtLeast(0)
    fun lock(c: Context) = sp(c).getBoolean("lock", true)
    fun setLock(c: Context, v: Boolean) = sp(c).edit().putBoolean("lock", v).apply()
    fun oldTheme(c: Context) = sp(c).getBoolean("old_theme", false)
    fun setOldTheme(c: Context, v: Boolean) = sp(c).edit().putBoolean("old_theme", v).apply()
    fun onboarded(c: Context) = sp(c).getBoolean("onboarded", false)
    fun setOnboarded(c: Context, v: Boolean) = sp(c).edit().putBoolean("onboarded", v).apply()
    fun onbStep(c: Context) = sp(c).getInt("onb_step", 0).coerceIn(0, 3)
    fun setOnbStep(c: Context, v: Int) = sp(c).edit().putInt("onb_step", v).apply()
    fun splashVersion(c: Context) = sp(c).getString("splash_version", "") ?: ""
    fun setSplashVersion(c: Context, v: String) = sp(c).edit().putString("splash_version", v).apply()
    fun splashDay(c: Context) = sp(c).getString("splash_day", "") ?: ""
    fun setSplashDay(c: Context, v: String) = sp(c).edit().putString("splash_day", v).apply()
    fun whatsNewSeen(c: Context) = sp(c).getString("whats_new_seen", "") ?: ""
    fun setWhatsNewSeen(c: Context, v: String) = sp(c).edit().putString("whats_new_seen", v).apply()
    fun whatsNewNotified(c: Context) = sp(c).getString("whats_new_notified", "") ?: ""
    fun setWhatsNewNotified(c: Context, v: String) = sp(c).edit().putString("whats_new_notified", v).apply()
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

    fun correctCount(c: Context): Int = getEvents(c).count { it.userLabel == 1 }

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

    private fun labelMap(c: Context, key: String): MutableMap<String, MutableSet<String>> {
        val json = sp(c).getString(key, null) ?: return mutableMapOf()
        return try {
            gson.fromJson<MutableMap<String, MutableSet<String>>>(json, mapSetType) ?: mutableMapOf()
        } catch (e: Exception) {
            mutableMapOf()
        }
    }

    private fun saveLabelMap(c: Context, key: String, m: Map<String, MutableSet<String>>) =
        sp(c).edit().putString(key, gson.toJson(m)).apply()

    fun learnedLabelsFor(c: Context, pkg: String): Set<String> =
        labelMap(c, "learned_labels_v2")[pkg] ?: emptySet()

    fun blockedLabelsFor(c: Context, pkg: String): Set<String> =
        labelMap(c, "blocked_labels_v2")[pkg] ?: emptySet()

    // Global label library: labels that worked in any app, hits counted across packages.
    // Per-app learned labels are always searched first; this only seeds new apps.
    private fun globalMap(c: Context): MutableMap<String, Int> {
        val json = sp(c).getString("label_library", null) ?: return mutableMapOf()
        return try {
            gson.fromJson<MutableMap<String, Int>>(json, intMapType) ?: mutableMapOf()
        } catch (e: Exception) {
            mutableMapOf()
        }
    }

    private fun saveGlobalMap(c: Context, m: Map<String, Int>) =
        sp(c).edit().putString("label_library", gson.toJson(m)).apply()

    fun globalLabels(c: Context): List<String> =
        globalMap(c).entries.sortedByDescending { it.value }.map { it.key }.take(20)

    fun globalLabelCount(c: Context, label: String): Int = globalMap(c)[label] ?: 0

    fun bumpGlobalLabel(c: Context, label: String?) {
        val l = normLabel(label) ?: return
        val m = globalMap(c)
        m[l] = (m[l] ?: 0) + 1
        if (m.size > 100) {
            val top = m.entries.sortedByDescending { it.value }.take(100).associate { it.key to it.value }
            m.clear()
            m.putAll(top)
        }
        saveGlobalMap(c, m)
    }

    fun allLearned(c: Context): Map<String, Set<String>> = learnedMap(c)

    fun mergeLearned(c: Context, incoming: Map<String, Set<String>>) {
        val m = learnedMap(c)
        for ((pkg, ids) in incoming) m.getOrPut(pkg) { mutableSetOf() }.addAll(ids)
        cap(m)
        saveLearnedMap(c, m)
    }

    private fun normLabel(s: String?): String? {
        val t = s?.trim()?.lowercase() ?: return null
        return if (t.isEmpty() || t.length > 24) null else t
    }

    // A skip we actually clicked is remembered, so later clicks take the fast path.
    fun autoLearn(c: Context, pkg: String, id: String?, label: String?) {
        val learned = learnedMap(c)
        val blocked = blockedMap(c)
        val learnedLabels = labelMap(c, "learned_labels_v2")
        val blockedLabels = labelMap(c, "blocked_labels_v2")
        var changed = false
        if (id != null && id !in blocked[pkg].orEmpty() &&
            learned.getOrPut(pkg) { mutableSetOf() }.add(id)
        ) changed = true
        val lbl = normLabel(label)
        if (lbl != null && lbl !in blockedLabels[pkg].orEmpty()) {
            if (learnedLabels.getOrPut(pkg) { mutableSetOf() }.add(lbl)) changed = true
            bumpGlobalLabel(c, lbl)
        }
        if (!changed) return
        cap(learned)
        cap(learnedLabels)
        saveLearnedMap(c, learned)
        saveLabelMap(c, "learned_labels_v2", learnedLabels)
    }

    fun learnFromFeedback(c: Context) {        val events = getEvents(c)
        val learned = learnedMap(c)
        val blocked = blockedMap(c)
        val learnedLabels = labelMap(c, "learned_labels_v2")
        val blockedLabels = labelMap(c, "blocked_labels_v2")
        for (e in events) {
            val pkg = e.pkg ?: DEFAULT_PKG
            val labels = listOfNotNull(normLabel(e.text), normLabel(e.contentDesc)).toSet()
            val id = e.viewId
            when (e.userLabel) {
                1, 2 -> {
                    id?.let {
                        learned.getOrPut(pkg) { mutableSetOf() }.add(it)
                        blocked[pkg]?.remove(it)
                    }
                    // Learn text patterns so the same button is found in any app
                    labels.forEach { learnedLabels.getOrPut(pkg) { mutableSetOf() }.add(it) }
                    labels.forEach { blockedLabels[pkg]?.remove(it) }
                    labels.forEach { bumpGlobalLabel(c, it) }
                }
                0 -> {
                    id?.let {
                        blocked.getOrPut(pkg) { mutableSetOf() }.add(it)
                        learned[pkg]?.remove(it)
                    }
                    labels.forEach { blockedLabels.getOrPut(pkg) { mutableSetOf() }.add(it) }
                    labels.forEach { learnedLabels[pkg]?.remove(it) }
                }
            }
        }
        cap(learned); cap(blocked); cap(learnedLabels); cap(blockedLabels)
        saveLearnedMap(c, learned)
        saveBlockedMap(c, blocked)
        saveLabelMap(c, "learned_labels_v2", learnedLabels)
        saveLabelMap(c, "blocked_labels_v2", blockedLabels)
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
        SkipWidgetProvider.update(c)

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

    fun todayCount(c: Context): Int {
        val json = sp(c).getString("timestamps", "[]") ?: "[]"
        val list = try {
            gson.fromJson(json, timestampsType) as List<Long>
        } catch (e: Exception) {
            return 0
        }
        val start = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        return list.count { it >= start }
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

    // --- Per-app skip counters ---
    private val mapIntType: Type = object : TypeToken<MutableMap<String, Int>>() {}.type

    fun appSkips(c: Context): Map<String, Int> {
        val json = sp(c).getString("skips_by_pkg", null) ?: return emptyMap()
        return try {
            gson.fromJson<MutableMap<String, Int>>(json, mapIntType) ?: emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun bumpAppSkip(c: Context, pkg: String) {
        val m = appSkips(c).toMutableMap()
        m[pkg] = (m[pkg] ?: 0) + 1
        sp(c).edit().putString("skips_by_pkg", gson.toJson(m)).apply()
    }

    // --- Beta programme (offline: pasted tester reports) ---
    fun betaCode(c: Context) = sp(c).getString("beta_code", "") ?: ""
    fun setBetaCode(c: Context, v: String) = sp(c).edit().putString("beta_code", v).apply()
    fun betaApproved(c: Context) = sp(c).getBoolean("beta_approved", false)
    fun setBetaApproved(c: Context, v: Boolean) = sp(c).edit().putBoolean("beta_approved", v).apply()

    private val mapStrType: Type = object : TypeToken<MutableMap<String, String>>() {}.type

    // code -> "skips,events,labels,correct,timestamp"
    fun betaReports(c: Context): Map<String, String> {
        val json = sp(c).getString("beta_reports", null) ?: return emptyMap()
        return try {
            gson.fromJson<MutableMap<String, String>>(json, mapStrType) ?: emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun saveBetaReport(
        c: Context, code: String, skips: Int, events: Int, labels: Int, correct: Int,
        igSeen: Int = 0, igWould: Int = 0, igTapped: Int = 0, igPartial: Int = 0,
        waSeen: Int = 0, waWould: Int = 0, waSwiped: Int = 0, waPartial: Int = 0,
        learn: String = ""
    ) {
        val m = betaReports(c).toMutableMap()
        m[code] = "$skips,$events,$labels,$correct,${System.currentTimeMillis()}," +
            "$igSeen,$igWould,$igTapped,$igPartial,$waSeen,$waWould,$waSwiped,$waPartial,$learn"
        sp(c).edit().putString("beta_reports", gson.toJson(m)).apply()
    }

    fun resetCount(c: Context) {
        saveTimestamps(c, emptyList())
        sp(c).edit().putInt("count", 0)
            .putInt("ig_seen", 0).putInt("ig_would", 0).putInt("ig_tapped", 0)
            .putInt("ig_actionable", 0).putInt("ig_partial", 0)
            .putInt("wa_seen", 0).putInt("wa_would", 0).putInt("wa_swiped", 0)
            .putInt("wa_partial", 0).putInt("ln_would", 0)
            .apply()
        SkipWidgetProvider.update(c)
    }

    // Instagram Reels: off / learn (count only) / active (swipe past ad)
    fun igMode(c: Context) = sp(c).getString("ig_mode", "learn") ?: "learn"
    fun setIgMode(c: Context, v: String) = sp(c).edit().putString("ig_mode", v).apply()
    fun igSeen(c: Context) = sp(c).getInt("ig_seen", 0)
    fun bumpIgSeen(c: Context) = sp(c).edit().putInt("ig_seen", igSeen(c) + 1).apply()
    fun igWould(c: Context) = sp(c).getInt("ig_would", 0)
    fun bumpIgWould(c: Context) = sp(c).edit().putInt("ig_would", igWould(c) + 1).apply()
    fun igTapped(c: Context) = sp(c).getInt("ig_tapped", 0)
    fun bumpIgTapped(c: Context) = sp(c).edit().putInt("ig_tapped", igTapped(c) + 1).apply()
    fun igActionable(c: Context) = sp(c).getInt("ig_actionable", 0)
    fun bumpIgActionable(c: Context) = sp(c).edit().putInt("ig_actionable", igActionable(c) + 1).apply()
    fun igPartial(c: Context) = sp(c).getInt("ig_partial", 0)
    fun bumpIgPartial(c: Context) = sp(c).edit().putInt("ig_partial", igPartial(c) + 1).apply()

    // WhatsApp Status: off / learn (count only) / active (swipe left past ad)
    fun waMode(c: Context) = sp(c).getString("wa_mode", "learn") ?: "learn"
    fun setWaMode(c: Context, v: String) = sp(c).edit().putString("wa_mode", v).apply()
    fun waSeen(c: Context) = sp(c).getInt("wa_seen", 0)
    fun bumpWaSeen(c: Context) = sp(c).edit().putInt("wa_seen", waSeen(c) + 1).apply()
    fun waWould(c: Context) = sp(c).getInt("wa_would", 0)
    fun bumpWaWould(c: Context) = sp(c).edit().putInt("wa_would", waWould(c) + 1).apply()
    fun waSwiped(c: Context) = sp(c).getInt("wa_swiped", 0)
    fun bumpWaSwiped(c: Context) = sp(c).edit().putInt("wa_swiped", waSwiped(c) + 1).apply()
    fun waPartial(c: Context) = sp(c).getInt("wa_partial", 0)
    fun bumpWaPartial(c: Context) = sp(c).edit().putInt("wa_partial", waPartial(c) + 1).apply()
    fun waDump(c: Context) = sp(c).getString("wa_dump", "") ?: ""
    fun setWaDump(c: Context, v: String) = sp(c).edit().putString("wa_dump", v.take(8000)).apply()

    // Auto-learning for the fixed social/video app list. One JSON string:
    // {"reviews":0,"done":false,"apps":{"pkg":{"n":0,"mode":"learn","c":{}}}}
    fun learnJson(c: Context) = sp(c).getString("learn", "") ?: ""
    fun setLearnJson(c: Context, v: String) = sp(c).edit().putString("learn", v).apply()
    fun learnWould(c: Context) = sp(c).getInt("ln_would", 0)
    fun bumpLearnWould(c: Context) = sp(c).edit().putInt("ln_would", learnWould(c) + 1).apply()
    fun resetLearnWould(c: Context) = sp(c).edit().putInt("ln_would", 0).apply()
    fun resetIgWaSeen(c: Context) = sp(c).edit().putInt("ig_seen", 0).putInt("wa_seen", 0).apply()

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

    // Labeled events override: 1 = correct, 0/2 = wrong or missed.
    // Unlabeled events count as correct only when the skip/close click succeeded.
    fun getSuccessRate(c: Context): Double {
        val events = getEvents(c)
        if (events.isEmpty()) return 1.0
        val correct = events.count {
            when (it.userLabel) {
                1 -> true
                0, 2 -> false
                else -> it.wasClicked
            }
        }
        return correct.toDouble() / events.size
    }

    // --- Backup / restore / export ---
    fun countBetween(c: Context, from: Long, to: Long): Int =
        getTimestamps(c).count { it >= from && it < to }

    fun backupJson(c: Context): String {
        val root = JSONObject()
        for ((k, v) in sp(c).all) {
            val o = JSONObject()
            when (v) {
                is Boolean -> { o.put("t", "b"); o.put("v", v) }
                is Int -> { o.put("t", "i"); o.put("v", v) }
                is Long -> { o.put("t", "l"); o.put("v", v) }
                is Float -> { o.put("t", "f"); o.put("v", v.toDouble()) }
                is String -> { o.put("t", "s"); o.put("v", v) }
                is Set<*> -> {
                    val a = JSONArray()
                    v.forEach { a.put(it.toString()) }
                    o.put("t", "ss"); o.put("v", a)
                }
                else -> continue
            }
            root.put(k, o)
        }
        root.put("_backup_version", 1)
        return root.toString(2)
    }

    fun restoreJson(c: Context, json: String): Int {
        val root = JSONObject(json)
        val e = sp(c).edit()
        e.clear()
        var n = 0
        for (k in root.keys()) {
            if (k.startsWith("_")) continue
            val o = root.optJSONObject(k) ?: continue
            when (o.optString("t")) {
                "b" -> e.putBoolean(k, o.optBoolean("v"))
                "i" -> e.putInt(k, o.optInt("v"))
                "l" -> e.putLong(k, o.optLong("v"))
                "f" -> e.putFloat(k, o.optDouble("v").toFloat())
                "s" -> e.putString(k, o.optString("v"))
                "ss" -> {
                    val a = o.optJSONArray("v") ?: JSONArray()
                    val set = mutableSetOf<String>()
                    for (i in 0 until a.length()) set.add(a.optString(i))
                    e.putStringSet(k, set)
                }
                else -> continue
            }
            n++
        }
        e.apply()
        SkipWidgetProvider.update(c)
        return n
    }
}
