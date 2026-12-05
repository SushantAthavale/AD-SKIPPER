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

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF3B30") }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A2A2A")
        strokeWidth = 1f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9A9A9A")
        textSize = 28f
        textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9A9A9A")
        textSize = 24f
        textAlign = Paint.Align.CENTER
    }
    private val maxLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF3B30")
        textSize = 24f
        textAlign = Paint.Align.LEFT
    }

    private var data: IntArray = intArrayOf()
    private var labels: Array<String> = arrayOf()
    private var title = ""
    private var maxValue = 1
    private var animProgress = 1f
    private var animator: ValueAnimator? = null

    fun setData(data: IntArray, labels: Array<String>, title: String) {
        this.data = data
        this.labels = labels
        this.title = title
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
        val padding = 48f
        val bottomPadding = 64f
        val topPadding = 48f
        val chartWidth = width - 2 * padding
        val chartHeight = height - topPadding - bottomPadding

        val barWidth = chartWidth / data.size * 0.6f
        val spacing = chartWidth / data.size

        // Draw grid lines and Y labels
        val gridLines = 4
        for (i in 0..gridLines) {
            val y = topPadding + chartHeight * i / gridLines
            canvas.drawLine(padding, y, width - padding, y, gridPaint)
            val value = maxValue * (gridLines - i) / gridLines
            canvas.drawText(value.toString(), padding - 8, y + textPaint.textSize / 3, textPaint)
        }

        // Draw bars (staggered grow-from-baseline animation)
        val n = data.size
        val staggerUnit = if (n > 1) 0.5f / (n - 1) else 0f
        val animScale = 1f + 0.5f  // allow stagger tail
        for (i in data.indices) {
            val x = padding + spacing * i + (spacing - barWidth) / 2
            val factor = ((animProgress * animScale - i * staggerUnit) / 0.5f).coerceIn(0f, 1f)
            // per-bar decelerate
            val eased = 1f - (1f - factor) * (1f - factor)
            val fullHeight = (data[i] / maxValue.toFloat()) * chartHeight
            val barHeight = fullHeight * eased
            val y = topPadding + chartHeight - barHeight
            canvas.drawRect(x, y, x + barWidth, topPadding + chartHeight, barPaint)

            // Label
            if (i < labels.size) {
                canvas.drawText(labels[i], x + barWidth / 2, height - 8, labelPaint)
            }
        }

        // Title
        if (title.isNotEmpty()) {
            canvas.drawText(title, width / 2, topPadding / 2, textPaint)
        }

        // Max value label
        canvas.drawText("Max: $maxValue", padding, topPadding - 8, maxLabelPaint)
    }
}
