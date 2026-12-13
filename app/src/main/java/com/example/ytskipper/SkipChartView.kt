package com.example.ytskipper

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.jvm.JvmOverloads

class SkipChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val dp = { v: Float -> v * density }

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.tropical_cyclone) }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.red) }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.divider)
        strokeWidth = 1f
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_muted)
        textSize = dp(9f)
        textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_muted)
        textSize = dp(10f)
        textAlign = Paint.Align.CENTER
    }

    private var data: IntArray = intArrayOf()
    private var labels: Array<String> = arrayOf()
    private var maxValue = 1
    private var animProgress = 1f
    private var animator: ValueAnimator? = null

    fun setData(data: IntArray, labels: Array<String>) {
        this.data = data
        this.labels = labels
        maxValue = data.maxOrNull()?.coerceAtLeast(1) ?: 1

        animator?.cancel()
        animProgress = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                animProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (data.isEmpty()) return

        val width = width.toFloat()
        val height = height.toFloat()
        val padding = dp(16f)
        val bottomPadding = dp(24f)
        val topPadding = dp(16f)
        val chartWidth = width - 2 * padding
        val chartHeight = height - topPadding - bottomPadding

        val barWidth = chartWidth / data.size * 0.6f
        val spacing = chartWidth / data.size
        val peak = data.indices.maxByOrNull { data[it] } ?: 0

        // Quiet grid, no debug labels
        val gridLines = 3
        for (i in 0..gridLines) {
            val y = topPadding + chartHeight * i / gridLines
            canvas.drawLine(padding, y, width - padding, y, gridPaint)
            val value = maxValue * (gridLines - i) / gridLines
            canvas.drawText(value.toString(), padding - dp(4f), y + valuePaint.textSize / 3, valuePaint)
        }

        // Bars: one neutral step, the peak carries the accent
        val n = data.size
        val staggerUnit = if (n > 1) 0.5f / (n - 1) else 0f
        val animScale = 1f + 0.5f
        for (i in data.indices) {
            val x = padding + spacing * i + (spacing - barWidth) / 2
            val factor = ((animProgress * animScale - i * staggerUnit) / 0.5f).coerceIn(0f, 1f)
            val eased = 1f - (1f - factor) * (1f - factor)
            val fullHeight = (data[i] / maxValue.toFloat()) * chartHeight
            val barHeight = fullHeight * eased
            val y = topPadding + chartHeight - barHeight
            val paint = if (i == peak && data[i] > 0) peakPaint else barPaint
            canvas.drawRect(x, y, x + barWidth, topPadding + chartHeight, paint)

            if (i < labels.size) {
                canvas.drawText(labels[i], x + barWidth / 2, height - dp(4f), labelPaint)
            }
        }
    }
}
