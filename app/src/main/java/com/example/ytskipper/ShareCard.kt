package com.example.ytskipper

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

object ShareCard {
    private const val W = 1080
    private const val H = 1920
    private const val ACCENT = 0xFFFF3B30.toInt()

    fun share(activity: Activity) {
        val bitmap = render(activity)
        val dir = File(activity.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "adskipper_stats.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
        val caption = "AD SKIPPER \u2014 ${format(Prefs.lifetime(activity))} ads skipped, ${Prefs.weekCount(activity)} this week. Private by design: no internet, no tracking."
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
        val week = Prefs.weekCount(activity)
        val lifetime = Prefs.lifetime(activity)
        val labeled = Prefs.labeledCount(activity)
        val accuracy = if (labeled > 0) "${(Prefs.getSuccessRate(activity) * 100).toInt()}%" else "\u2014"

        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawPaint(Paint().apply {
            shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(),
                intArrayOf(0xFF160708.toInt(), 0xFF0A0A0A.toInt(), 0xFF0A0A0A.toInt()),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(W / 2f, -180f, 620f, Paint().apply {
            color = 0x33FF3B30
            style = Paint.Style.FILL
        })

        val icon = activity.packageManager.getApplicationIcon(activity.packageName)
        val iconSize = 170
        icon.setBounds((W - iconSize) / 2, 120, (W + iconSize) / 2, 120 + iconSize)
        icon.draw(c)

        val sans = Typeface.create("sans-serif", Typeface.NORMAL)
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val bold = Typeface.create("sans-serif-black", Typeface.BOLD)
        val center = Paint.Align.CENTER

        draw(c, "AD SKIPPER", 540f, 400f, 62f, Color.WHITE, bold, center)
        draw(c, "Skip ads. Stay private.", 540f, 458f, 32f, 0xFF9A9A9A.toInt(), sans, center)

        val card = RectF(72f, 560f, W - 72f, 1600f)
        c.drawRoundRect(card, 56f, 56f, Paint().apply {
            color = 0xFF141414.toInt()
            style = Paint.Style.FILL
        })
        c.drawRoundRect(card, 56f, 56f, Paint().apply {
            color = 0xFF2A2A2A.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2f
        })

        draw(c, format(lifetime), 540f, 830f, 200f, Color.WHITE, bold, center)
        draw(c, "ALL-TIME", 540f, 895f, 36f, 0xFF9A9A9A.toInt(), medium, center)

        c.drawLine(200f, 985f, W - 200f, 985f, Paint().apply { color = 0xFF2A2A2A.toInt(); strokeWidth = 2f })

        draw(c, format(week), 340f, 1115f, 80f, Color.WHITE, bold, center)
        draw(c, "THIS WEEK", 340f, 1170f, 30f, 0xFF9A9A9A.toInt(), medium, center)
        draw(c, accuracy, 740f, 1115f, 80f, Color.WHITE, bold, center)
        draw(c, "ACCURACY", 740f, 1170f, 30f, 0xFF9A9A9A.toInt(), medium, center)

        c.drawLine(200f, 1245f, W - 200f, 1245f, Paint().apply { color = 0xFF2A2A2A.toInt(); strokeWidth = 2f })

        draw(c, "TOP APPS", 150f, 1310f, 26f, 0xFF9A9A9A.toInt(), medium, Paint.Align.LEFT)
        val top = Prefs.appSkips(activity).entries.sortedByDescending { it.value }.take(3)
        if (top.isEmpty()) {
            draw(c, "No app activity yet", 540f, 1400f, 32f, 0xFF9A9A9A.toInt(), sans, center)
        } else {
            var y = 1385f
            for ((pkg, n) in top) {
                draw(c, appLabel(activity, pkg), 150f, y, 34f, Color.WHITE, medium, Paint.Align.LEFT)
                draw(c, format(n), 930f, y, 34f, 0xFF9A9A9A.toInt(), sans, Paint.Align.RIGHT)
                y += 72f
            }
        }

        draw(c, "No internet. No tracking.", 540f, 1700f, 40f, Color.WHITE, medium, center)
        draw(c, "Private by design \u00b7 ad skipper for Android", 540f, 1760f, 30f, 0xFF9A9A9A.toInt(), sans, center)
        return bmp
    }

    private fun appLabel(activity: Activity, pkg: String): String = try {
        activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg.substringAfterLast('.')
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
