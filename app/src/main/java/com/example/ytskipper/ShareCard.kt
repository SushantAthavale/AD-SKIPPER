package com.example.ytskipper

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object ShareCard {
    private const val W = 1080
    private const val H = 1920
    private const val S = 2f

    private val sans = Typeface.create("sans-serif", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private var bgTop = 0
    private var bgMid = 0
    private var bgBot = 0
    private var cardFill = 0
    private var stroke = 0
    private var ink = 0
    private var muted = 0
    private var faint = 0
    private var today = 0
    private var barIdle = 0
    private var track = 0
    private var fill = 0
    private var glowTint = 0
    private var heroFrom = 0
    private var heroTo = 0
    private var placeholder = 0

    private fun applyPalette(activity: Activity) {
        if (Prefs.oldTheme(activity)) {
            bgTop = 0xFFEDECE8.toInt()
            bgMid = 0xFFF8F7F5.toInt()
            bgBot = 0xFFFFFFFF.toInt()
            cardFill = 0xFFFFFFFF.toInt()
            stroke = 0x14000000
            ink = 0xFF21201E.toInt()
            muted = 0xFF6B6A67.toInt()
            faint = 0xFF959695.toInt()
            today = 0xFF1D1C1D.toInt()
            barIdle = 0x2E403F3D
            track = 0x1A21201E
            fill = 0xFF21201E.toInt()
            glowTint = 0x0A000000
            heroFrom = 0xFF21201E.toInt()
            heroTo = 0xFF75736D.toInt()
            placeholder = 0xFFECEBE8.toInt()
        } else {
            bgTop = 0xFF121214.toInt()
            bgMid = 0xFF050506.toInt()
            bgBot = 0xFF000000.toInt()
            cardFill = 0xFF0A0A0B.toInt()
            stroke = 0x1FFFFFFF
            ink = 0xFFF2F2F4.toInt()
            muted = 0xFF8A8A92.toInt()
            faint = 0xFF56565E.toInt()
            today = 0xFFEDEDF0.toInt()
            barIdle = 0x33FFFFFF
            track = 0x1FFFFFFF
            fill = 0xFFEDEDF0.toInt()
            glowTint = 0x16FFFFFF
            heroFrom = 0xFFFFFFFF.toInt()
            heroTo = 0xFFA7A7B0.toInt()
            placeholder = 0xFF1C1C1E.toInt()
        }
    }

    fun share(activity: Activity) {
        val bitmap = render(activity)
        val dir = File(activity.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "adskipper_stats.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
        val caption = "Ad Skipper \u2014 ${format(Prefs.lifetime(activity))} ads skipped, ${Prefs.weekCount(activity)} this week. Private by design: no internet, no tracking."
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, caption)
            clipData = ClipData.newRawUri("AD SKIPPER stats", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activity.startActivity(Intent.createChooser(send, "Share your stats"))
    }

    private fun render(activity: Activity): Bitmap {
        applyPalette(activity)
        val brand = ResourcesCompat.getFont(activity, R.font.bruno_ace_sc) ?: medium
        val week = Prefs.weekCount(activity)
        val lifetime = Prefs.lifetime(activity)
        val accuracy = if (Prefs.eventCount(activity) > 0) "${Math.round(Prefs.getSuccessRate(activity) * 100)}%" else "\u2014"
        val days = lastSevenDays(activity)

        val bmp = Bitmap.createBitmap((W * S).toInt(), (H * S).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(S, S)

        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply {
            shader = LinearGradient(
                0f, 0f, W.toFloat(), H.toFloat(),
                intArrayOf(bgTop, bgMid, bgBot), floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        })
        glow(c, 180f, 160f, 640f)
        glow(c, 980f, 1740f, 720f)

        val y = 120f
        val icon = activity.packageManager.getApplicationIcon(activity.packageName)
        c.save()
        c.clipPath(roundPath(72f, y, 72f + 96f, y + 96f, 26f))
        icon.setBounds(72, y.toInt(), 168, (y + 96).toInt())
        icon.draw(c)
        c.restore()

        draw(c, "AD SKIPPER", 196f, 168f, 32f, ink, brand, Paint.Align.LEFT)
        draw(c, "Skip ads. Stay private.", 196f, 210f, 28f, muted, sans, Paint.Align.LEFT)

        val grad = LinearGradient(
            0f, 300f, 0f, 510f,
            intArrayOf(heroFrom, heroTo),
            null, Shader.TileMode.CLAMP
        )
        c.drawText(format(lifetime), 72f, 500f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = 210f
            typeface = medium
            textAlign = Paint.Align.LEFT
            shader = grad
        })
        draw(c, "ads skipped all-time", 76f, 560f, 36f, muted, sans, Paint.Align.LEFT)

        val chart = RectF(72f, 640f, W - 72f, 1060f)
        card(c, chart, 40f)
        draw(c, "Last 7 days", 112f, 706f, 30f, muted, sans, Paint.Align.LEFT)
        val weekTotal = days.sum()
        draw(c, "${format(weekTotal)} ${if (weekTotal == 1) "skip" else "skips"}", 968f, 706f, 30f, ink, medium, Paint.Align.RIGHT)

        val maxDay = (days.maxOrNull() ?: 0).coerceAtLeast(1)
        val barW = 72f
        val gap = (856f - barW * 7) / 6f
        val baseY = 972f
        val maxH = 190f
        val df = SimpleDateFormat("EEE", Locale.US)
        val dayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        for (i in 0..6) {
            val x = 112f + i * (barW + gap)
            val v = days[i]
            val h = if (v == 0) 10f else maxH * v / maxDay
            c.drawRoundRect(x, baseY - h, x + barW, baseY, barW / 2f, barW / 2f, Paint().apply {
                color = if (i == 6) today else barIdle
                isAntiAlias = true
            })
            if (v > 0 && i == 6) {
                draw(c, format(v), x + barW / 2f, baseY - h - 22f, 26f, ink, medium, Paint.Align.CENTER)
            }
            val dayMs = dayStart.timeInMillis - (6 - i) * 86400000L
            draw(c, df.format(Date(dayMs)), x + barW / 2f, 1024f, 24f, faint, sans, Paint.Align.CENTER)
        }

        statPill(c, RectF(72f, 1100f, 520f, 1240f), "This week", format(week))
        statPill(c, RectF(560f, 1100f, 1008f, 1240f), "Accuracy", accuracy)

        val apps = RectF(72f, 1280f, W - 72f, 1660f)
        card(c, apps, 40f)
        draw(c, "Top apps", 112f, 1346f, 30f, muted, sans, Paint.Align.LEFT)
        val top = Prefs.appSkips(activity).entries.sortedByDescending { it.value }.take(3)
        if (top.isEmpty()) {
            draw(c, "No app activity yet", 540f, 1480f, 32f, muted, sans, Paint.Align.CENTER)
        } else {
            val topMax = (top.maxOfOrNull { it.value } ?: 1).coerceAtLeast(1)
            for ((idx, entry) in top.withIndex()) {
                val cy = 1404f + idx * 92f
                appRow(c, activity, entry.key, entry.value, topMax, cy)
            }
        }

        draw(c, "No internet. No tracking.", 540f, 1740f, 38f, ink, medium, Paint.Align.CENTER)
        draw(c, "Private by design \u00b7 ad skipper for Android", 540f, 1792f, 26f, muted, sans, Paint.Align.CENTER)

        val badge = RectF(300f, 1818f, W - 300f, 1872f)
        c.drawRoundRect(badge, 27f, 27f, outline())
        draw(c, "100% offline \u00b7 nothing leaves your phone", 540f, 1852f, 24f, faint, sans, Paint.Align.CENTER)
        return bmp
    }

    private fun lastSevenDays(activity: Activity): IntArray {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val todayStart = cal.timeInMillis
        return IntArray(7) { i ->
            val from = todayStart - (6 - i) * 86400000L
            Prefs.countBetween(activity, from, from + 86400000L)
        }
    }

    private fun statPill(c: Canvas, rect: RectF, label: String, value: String) {
        card(c, rect, 36f)
        draw(c, label, rect.left + 40f, rect.top + 48f, 28f, muted, sans, Paint.Align.LEFT)
        draw(c, value, rect.left + 38f, rect.bottom - 28f, 58f, ink, medium, Paint.Align.LEFT)
    }

    private fun appRow(c: Canvas, activity: Activity, pkg: String, n: Int, max: Int, cy: Float) {
        val icon = try {
            activity.packageManager.getApplicationIcon(pkg)
        } catch (e: Exception) {
            null
        }
        if (icon != null) {
            c.save()
            c.clipPath(roundPath(112f, cy - 22f, 112f + 44f, cy + 22f, 12f))
            icon.setBounds(112, (cy - 22f).toInt(), 156, (cy + 22f).toInt())
            icon.draw(c)
            c.restore()
        } else {
            c.drawRoundRect(112f, cy - 22f, 156f, cy + 22f, 12f, 12f, Paint().apply {
                color = placeholder
                isAntiAlias = true
            })
            val label = appLabel(activity, pkg)
            draw(c, label.take(1).uppercase(Locale.US), 134f, cy + 12f, 26f, muted, medium, Paint.Align.CENTER)
        }
        draw(c, appLabel(activity, pkg), 176f, cy + 10f, 32f, ink, medium, Paint.Align.LEFT)
        draw(c, format(n), 968f, cy + 10f, 30f, muted, sans, Paint.Align.RIGHT)
        val trackL = 176f
        val trackR = 860f
        c.drawRoundRect(trackL, cy + 26f, trackR, cy + 34f, 4f, 4f, Paint().apply {
            color = track
            isAntiAlias = true
        })
        val fillW = (trackR - trackL) * n / max
        c.drawRoundRect(trackL, cy + 26f, trackL + fillW.coerceAtLeast(12f), cy + 34f, 4f, 4f, Paint().apply {
            color = fill
            isAntiAlias = true
        })
    }

    private fun glow(c: Canvas, cx: Float, cy: Float, radius: Float) {
        c.drawCircle(cx, cy, radius, Paint().apply {
            shader = RadialGradient(cx, cy, radius, glowTint, glowTint and 0x00FFFFFF, Shader.TileMode.CLAMP)
        })
    }

    private fun card(c: Canvas, rect: RectF, radius: Float) {
        c.drawRoundRect(rect, radius, radius, Paint().apply {
            color = cardFill
            isAntiAlias = true
        })
        c.drawRoundRect(rect, radius, radius, outline())
    }

    private fun outline() = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = stroke
        isAntiAlias = true
    }

    private fun roundPath(l: Float, t: Float, r: Float, b: Float, radius: Float): Path =
        Path().apply { addRoundRect(RectF(l, t, r, b), radius, radius, Path.Direction.CW) }

    private fun appLabel(activity: Activity, pkg: String): String = try {
        activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        when {
            Config.isLearnApp(pkg) -> Config.appName(pkg)
            pkg.contains("whatsapp") -> "WhatsApp"
            pkg.contains("instagram") -> "Instagram"
            pkg.contains("youtube") -> "YouTube"
            pkg.contains("facebook") -> "Facebook"
            else -> pkg.substringAfterLast('.')
        }
    }

    private fun draw(c: Canvas, text: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface, align: Paint.Align) {
        c.drawText(text, x, y, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            typeface = tf
            textAlign = align
        })
    }

    private fun format(n: Int) = String.format(Locale.US, "%,d", n)
}
