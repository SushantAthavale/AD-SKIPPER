package com.example.ytskipper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.jvm.JvmOverloads

class SkipChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B9CABE") }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2D2E2B")
        strokeWidth = 1f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#81938A")
        textSize = 28f
        textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#81938A")
        textSize = 24f
        textAlign = Paint.Align.CENTER
    }
    private val maxLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B9CABE")
        textSize = 24f
        textAlign = Paint.Align.LEFT
    }

    private var data: IntArray = intArrayOf()
    private var labels: Array<String> = arrayOf()
    private var title = ""
    private var maxValue = 1

    fun setData(data: IntArray, labels: Array<String>, title: String) {
        this.data = data
        this.labels = labels
        this.title = title
        maxValue = data.maxOrNull()?.coerceAtLeast(1) ?: 1
        invalidate()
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

        // Draw bars
        for (i in data.indices) {
            val x = padding + spacing * i + (spacing - barWidth) / 2
            val barHeight = (data[i] / maxValue.toFloat()) * chartHeight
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