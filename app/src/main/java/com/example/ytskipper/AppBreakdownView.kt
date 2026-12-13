package com.example.ytskipper

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.jvm.JvmOverloads

class AppBreakdownView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val dp = { v: Float -> v * density }

    private val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_primary)
        textSize = dp(13f)
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_muted)
        textSize = dp(12f)
        textAlign = Paint.Align.RIGHT
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.divider) }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.red) }

    private var names: Array<String> = arrayOf()
    private var counts: IntArray = intArrayOf()
    private var maxCount = 1
    private var progress = 1f
    private var animator: ValueAnimator? = null

    fun setData(names: Array<String>, counts: IntArray) {
        this.names = names
        this.counts = counts
        maxCount = counts.maxOrNull()?.coerceAtLeast(1) ?: 1
        animator?.cancel()
        progress = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 650
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (counts.isEmpty()) return

        val rows = counts.size.coerceAtMost(5)
        val rowH = height.toFloat() / rows
        val barH = dp(8f)
        val radius = barH / 2f
        for (i in 0 until rows) {
            val top = rowH * i
            val centerY = top + rowH / 2f
            val nameY = centerY - dp(6f)
            canvas.drawText(names.getOrElse(i) { "" }, 0f, nameY, namePaint)
            canvas.drawText(counts[i].toString(), width.toFloat(), nameY, valuePaint)

            val barTop = centerY + dp(6f)
            canvas.drawRoundRect(0f, barTop, width.toFloat(), barTop + barH, radius, radius, trackPaint)
            val factor = ((progress - i * 0.08f) / 0.76f).coerceIn(0f, 1f)
            val eased = 1f - (1f - factor) * (1f - factor)
            val fillW = width.toFloat() * counts[i] / maxCount * eased
            if (fillW > 0f) {
                canvas.drawRoundRect(0f, barTop, fillW.coerceAtLeast(barH), barTop + barH, radius, radius, fillPaint)
            }
        }
    }
}
