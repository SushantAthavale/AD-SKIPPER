package com.example.ytskipper

import android.content.Context
import android.util.Base64
import org.json.JSONObject

// Beta access codes + offline activity reports.
// No network anywhere: the tester types an access code once in the beta app, and the beta
// app spits out a report string the owner pastes into the main app.
object Beta {
    private const val SECRET = "ADSKIPPER-BETA-7Q2V9X"
    private const val ALPHA = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    private fun checksum(body: String): Char {
        var h = 7
        for (i in body.indices) h = (h * 31 + body[i].code + SECRET[i % SECRET.length].code) and 0x7fffffff
        return ALPHA[h % ALPHA.length]
    }

    fun normalize(raw: String): String = raw.trim().uppercase().replace(" ", "")

    fun valid(raw: String): Boolean {
        val s = normalize(raw)
        val body = s.removePrefix("AS-").replace("-", "")
        if (body.length != 8) return false
        if (body.any { ALPHA.indexOf(it) < 0 }) return false
        return checksum(body.substring(0, 7)) == body[7]
    }

    // Report = ADSK1|code|skips|events|labels|correct|learned|ig|ig|ig|ig|wa|wa|wa|wa|learnB64
    fun report(c: Context, code: String): String {
        val learned = Prefs.allLearned(c).entries
            .filter { it.value.isNotEmpty() }
            .joinToString(";") { (pkg, ids) -> pkg + "=" + ids.joinToString(",") }
        return "ADSK1|$code|${Prefs.count(c)}|${Prefs.eventCount(c)}|" +
            "${Prefs.labeledCount(c)}|${Prefs.correctCount(c)}|$learned|" +
            "${Prefs.igSeen(c)}|${Prefs.igWould(c)}|${Prefs.igTapped(c)}|${Prefs.igPartial(c)}|" +
            "${Prefs.waSeen(c)}|${Prefs.waWould(c)}|${Prefs.waSwiped(c)}|${Prefs.waPartial(c)}|" +
            learnSummary(c)
    }

    private fun learnSummary(c: Context): String {
        val d = AdLearner.load(c)
        val root = JSONObject()
        root.put("reviews", d.reviews)
        root.put("done", d.done)
        val apps = JSONObject()
        for ((pkg, app) in d.apps ?: emptyMap<String, AdLearner.LearnApp>()) {
            val o = JSONObject()
            o.put("n", app.n)
            AdLearner.ruleFor(app)?.let { o.put("rule", it.toString()) }
            apps.put(pkg, o)
        }
        root.put("apps", apps)
        return Base64.encodeToString(root.toString().toByteArray(), Base64.NO_WRAP)
    }

    // Returns the accepted code, or null when the report is malformed
    fun apply(c: Context, raw: String): String? {
        val parts = raw.trim().split("|")
        if (parts.size < 7 || parts[0] != "ADSK1") return null
        val code = normalize(parts[1])
        if (!valid(code)) return null
        val skips = parts[2].toIntOrNull() ?: return null
        val events = parts[3].toIntOrNull() ?: return null
        val labels = parts[4].toIntOrNull() ?: return null
        val correct = parts[5].toIntOrNull() ?: return null
        if (parts[6].isNotBlank() && parts[6] != "-") {
            val map = mutableMapOf<String, MutableSet<String>>()
            for (entry in parts[6].split(";")) {
                val eq = entry.indexOf('=')
                if (eq <= 0) continue
                val ids = entry.substring(eq + 1).split(",").filter { it.isNotBlank() }
                if (ids.isNotEmpty()) map[entry.substring(0, eq)] = ids.toMutableSet()
            }
            Prefs.mergeLearned(c, map)
        }
        val igSeen = parts.getOrNull(7)?.toIntOrNull() ?: 0
        val igWould = parts.getOrNull(8)?.toIntOrNull() ?: 0
        val igTapped = parts.getOrNull(9)?.toIntOrNull() ?: 0
        val igPartial = parts.getOrNull(10)?.toIntOrNull() ?: 0
        val waSeen = parts.getOrNull(11)?.toIntOrNull() ?: 0
        val waWould = parts.getOrNull(12)?.toIntOrNull() ?: 0
        val waSwiped = parts.getOrNull(13)?.toIntOrNull() ?: 0
        val waPartial = parts.getOrNull(14)?.toIntOrNull() ?: 0
        val learn = parts.getOrNull(15).orEmpty().take(12000)
        Prefs.saveBetaReport(
            c, code, skips, events, labels, correct,
            igSeen, igWould, igTapped, igPartial, waSeen, waWould, waSwiped, waPartial, learn
        )
        return code
    }
}
