package com.example.ytskipper

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.jvm.JvmOverloads

/**
 * Accuracy trend for labeled skips, newest on the right.
 * Values are 0..1. Purely local: drawn from the same counters the app already stores.
 */
class AgentPerfView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val dp = { v: Float -> v * density }
    private val red = context.getColor(R.color.red)

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.divider)
        strokeWidth = 1f
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.red)
        strokeWidth = dp(2.5f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.red) }
    private val endPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.surface) }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_muted)
        textSize = dp(9f)
        textAlign = Paint.Align.RIGHT
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_muted)
        textSize = dp(12f)
        textAlign = Paint.Align.CENTER
    }

    private var data = FloatArray(0)
    private var progress = 1f
    private var animator: ValueAnimator? = null

    fun setData(values: FloatArray) {
        data = values
        animator?.cancel()
        progress = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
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
        val w = width.toFloat()
        val h = height.toFloat()
        val left = dp(34f)
        val right = dp(12f)
        val top = dp(14f)
        val bottom = dp(18f)
        val chartW = w - left - right
        val chartH = h - top - bottom
        if (chartW <= 0 || chartH <= 0) return

        for (i in 0..2) {
            val y = top + chartH * i / 2
            canvas.drawLine(left, y, w - right, y, gridPaint)
            canvas.drawText("${100 - i * 50}%", left - dp(6f), y + axisPaint.textSize / 3, axisPaint)
        }

        if (data.isEmpty()) {
            canvas.drawText("No labeled skips yet", w / 2, h / 2, emptyPaint)
            return
        }

        fun xAt(i: Int): Float =
            if (data.size == 1) left + chartW / 2 else left + chartW * i / (data.size - 1)
        fun yAt(v: Float): Float = top + chartH * (1f - v.coerceIn(0f, 1f))

        val reveal = left + chartW * progress
        canvas.save()
        canvas.clipRect(left, 0f, reveal, h)

        if (data.size > 1) {
            val line = Path()
            val fill = Path()
            line.moveTo(xAt(0), yAt(data[0]))
            fill.moveTo(xAt(0), top + chartH)
            fill.lineTo(xAt(0), yAt(data[0]))
            for (i in 1 until data.size) {
                val x = xAt(i)
                val y = yAt(data[i])
                line.lineTo(x, y)
                fill.lineTo(x, y)
            }
            fill.lineTo(xAt(data.size - 1), top + chartH)
            fill.close()
            fillPaint.shader = LinearGradient(
                0f, top, 0f, top + chartH,
                (red and 0x00FFFFFF) or 0x55000000, red and 0x00FFFFFF,
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(fill, fillPaint)
            canvas.drawPath(line, linePaint)

            val step = if (data.size > 60) data.size / 40 else 1
            for (i in data.indices step step) {
                canvas.drawCircle(xAt(i), yAt(data[i]), dp(2.5f), dotPaint)
            }
        }

        val lastX = xAt(data.size - 1)
        val lastY = yAt(data.last())
        canvas.drawCircle(lastX, lastY, dp(5f), endPaint)
        canvas.drawCircle(lastX, lastY, dp(3f), dotPaint)
        canvas.restore()
    }
}
