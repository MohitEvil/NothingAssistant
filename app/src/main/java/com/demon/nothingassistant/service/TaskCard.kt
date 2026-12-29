package com.demon.nothingassistant.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.demon.nothingassistant.agent.TaskTrail
import com.demon.nothingassistant.ui.NFont
import kotlin.math.sin

/**
 * The small card beside the floating blob: what was asked, how long it has been running, the last few steps with their
 * times and the one happening now. It never takes touches.
 */
internal class TaskCard(ctx: Context, private val trail: TaskTrail, private val accent: Int, private val full: Boolean) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val cardW = minOf((244 * d).toInt(), resources.displayMetrics.widthPixels - (24 * d).toInt())
    private val pad = 12 * d
    private val headH = 22 * d
    private val rowH = 23 * d
    private var rows = -1

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF217191F.toInt() }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = d; color = 0x2EFFFFFF }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; textSize = 13 * d; typeface = NFont.native }
    private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12 * d; typeface = NFont.native }
    private val time = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK3; textSize = 11 * d; typeface = NFont.native; textAlign = Paint.Align.RIGHT }

    /** Done steps first, then the live line. */
    private fun lines(): List<Pair<String, TaskTrail.Step?>> {
        val steps = trail.steps
        val out = ArrayList<Pair<String, TaskTrail.Step?>>()
        val thinking = trail.thinking || steps.isEmpty()
        val keep = if (!full) 0 else if (thinking) 2 else 3
        val done = if (thinking) steps else steps.dropLast(1)
        done.takeLast(keep).forEach { out.add(it.label() to it) }
        if (thinking) out.add("Thinking" to null) else steps.last().let { out.add(it.label() to it) }
        return out
    }

    /** Asks for a new size only when the number of rows changed. */
    fun refresh() {
        val n = lines().size
        if (n != rows) requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        rows = lines().size
        setMeasuredDimension(cardW, (pad * 2 + headH + rows * rowH).toInt())
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val w = width.toFloat()
        val box = RectF(d / 2, d / 2, w - d / 2, height - d / 2)
        c.drawRoundRect(box, 18 * d, 18 * d, fill)
        c.drawRoundRect(box, 18 * d, 18 * d, line)

        val elapsed = TaskTrail.span(trail.elapsed(now))
        val right = w - pad
        val headY = pad + 12 * d
        c.drawText(elapsed, right, headY, time)
        var left = pad
        if (trail.plan.isNotEmpty()) {
            mark.style = Paint.Style.FILL; mark.color = accent
            c.drawText(trail.plan, left, headY, mark.apply { textSize = 12 * d; typeface = NFont.native })
            left += mark.measureText(trail.plan) + 7 * d
        }
        val room = right - time.measureText(elapsed) - 8 * d - left
        c.drawText(TextUtils.ellipsize(trail.goal.ifBlank { "Working" }, head, room.coerceAtLeast(0f), TextUtils.TruncateAt.END).toString(), left, headY, head)

        val list = lines()
        var y = pad + headH
        list.forEachIndexed { i, (text, step) ->
            val live = i == list.lastIndex
            val cx = pad + 7 * d
            val cy = y + rowH / 2
            if (i < list.lastIndex) { mark.style = Paint.Style.STROKE; mark.strokeWidth = d; mark.color = 0x26FFFFFF; c.drawLine(cx, cy + 8 * d, cx, cy + rowH - 8 * d, mark) }
            if (live) {
                val pulse = 0.5f + 0.5f * sin(now / 240.0).toFloat()
                val tint = if (step == null) THINK else accent
                mark.style = Paint.Style.STROKE; mark.strokeWidth = 1.6f * d; mark.color = tint; mark.alpha = (110 + 145 * pulse).toInt()
                c.drawCircle(cx, cy, 6 * d, mark)
                mark.style = Paint.Style.FILL; mark.alpha = 255
                c.drawCircle(cx, cy, 2.4f * d, mark)
            } else {
                mark.style = Paint.Style.FILL; mark.color = OK; mark.alpha = 40
                c.drawCircle(cx, cy, 7 * d, mark)
                mark.alpha = 255; mark.style = Paint.Style.STROKE; mark.strokeWidth = 1.6f * d
                c.drawLine(cx - 3 * d, cy + 0.2f * d, cx - 0.8f * d, cy + 2.4f * d, mark)
                c.drawLine(cx - 0.8f * d, cy + 2.4f * d, cx + 3.2f * d, cy - 2.2f * d, mark)
            }
            val t = step?.let { TaskTrail.span(it.ms(now)) }.orEmpty()
            body.color = if (live) INK else INK3
            val space = right - (pad + 20 * d) - (if (t.isEmpty()) 0f else time.measureText(t) + 8 * d)
            c.drawText(TextUtils.ellipsize(text, body, space.coerceAtLeast(0f), TextUtils.TruncateAt.END).toString(), pad + 20 * d, cy + 4.2f * d, body)
            if (t.isNotEmpty()) c.drawText(t, right, cy + 4 * d, time)
            y += rowH
        }
    }

    private companion object {
        const val INK = 0xFFF3F4F7.toInt()
        const val INK3 = 0xFF9095A3.toInt()
        const val OK = 0xFF38C98B.toInt()
        const val THINK = 0xFF7EAFFF.toInt()
    }
}
