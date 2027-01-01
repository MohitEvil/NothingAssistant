package com.demon.nothingassistant.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader

/** [Pen] on an Android canvas. Set [canvas] before each frame. */
class AndroidPen : Pen {
    lateinit var canvas: Canvas
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glass = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    /** The gumdrop outline, 100 units from the middle to each side. */
    private val gumdrop = Path().apply {
        moveTo(0f, -100f)
        cubicTo(62f, -100f, 100f, -50f, 100f, 15f)
        cubicTo(100f, 75f, 66f, 100f, 0f, 100f)
        cubicTo(-66f, 100f, -100f, 75f, -100f, 15f)
        cubicTo(-100f, -50f, -62f, -100f, 0f, -100f)
        close()
    }
    /** One shading per colour pair, made once and then only moved and stretched. */
    private val shades = HashMap<Long, Shader>()

    override fun oval(x: Float, y: Float, rx: Float, ry: Float, color: Int) {
        fill.color = color
        rect.set(x - rx, y - ry, x + rx, y + ry)
        canvas.drawOval(rect, fill)
    }

    override fun drop(x: Float, y: Float, rx: Float, ry: Float, light: Int, dark: Int) {
        glass.shader = shades.getOrPut((light.toLong() shl 32) or (dark.toLong() and 0xFFFFFFFFL)) {
            RadialGradient(-38f, -48f, 175f, light, dark, Shader.TileMode.CLAMP)
        }
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(rx / 100f, ry / 100f)
        canvas.drawPath(gumdrop, glass)
        canvas.restore()
    }

    override fun arc(x: Float, y: Float, r: Float, start: Float, sweep: Float, width: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = width
        rect.set(x - r, y - r, x + r, y + r)
        canvas.drawArc(rect, start, sweep, false, stroke)
    }

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = width
        canvas.drawLine(x1, y1, x2, y2, stroke)
    }

    override fun box(x: Float, y: Float, w: Float, h: Float, round: Float, color: Int) {
        fill.color = color
        rect.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
        canvas.drawRoundRect(rect, round, round, fill)
    }

    override fun tilt(degrees: Float, x: Float, y: Float) {
        canvas.save()
        canvas.rotate(degrees, x, y)
    }

    override fun untilt() = canvas.restore()
}
