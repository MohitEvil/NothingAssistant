package com.demon.nothingassistant.service

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.demon.nothingassistant.access.NothingAccess
import com.demon.nothingassistant.ui.NFont

/** The red ring that shows where to press, or the arrow that says which way to scroll. It never takes touches. */
object Pointer {
    private val main = Handler(Looper.getMainLooper())
    private var view: PointerView? = null
    private var wm: WindowManager? = null

    /** Circles [target] (screen coordinates) and writes [label] beside it. */
    fun ring(target: Rect, label: String) = show { it.aim(Rect(target), label, 0) }

    fun arrow(down: Boolean, label: String) = show { it.aim(null, label, if (down) 1 else -1) }

    fun hide() {
        main.post {
            view?.let { v -> runCatching { wm?.removeView(v) } }
            view = null
        }
    }

    private fun show(set: (PointerView) -> Unit) {
        main.post {
            val svc = NothingAccess.instance ?: return@post
            val v = view ?: run {
                val fresh = PointerView(svc)
                val p = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                )
                p.gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= 28) p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                runCatching {
                    val manager = svc.getSystemService(WindowManager::class.java)
                    manager.addView(fresh, p)
                    wm = manager
                    view = fresh
                }
                view ?: return@post
            }
            set(v)
            v.invalidate()
        }
    }

    private class PointerView(ctx: android.content.Context) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density
        private val red = 0xFFD71921.toInt()
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = red; style = Paint.Style.STROKE; strokeWidth = 3 * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = red; style = Paint.Style.STROKE; strokeWidth = 2 * d }
        private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF0000000.toInt() }
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF; style = Paint.Style.STROKE; strokeWidth = d }
        private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 14 * d; typeface = NFont.native; textAlign = Paint.Align.CENTER }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = red }
        private val at = IntArray(2)
        private var target: Rect? = null
        private var label = ""
        private var scroll = 0

        fun aim(rect: Rect?, text: String, direction: Int) {
            target = rect
            label = if (text.length > 28) text.take(27) + "…" else text
            scroll = direction
        }

        override fun onDraw(canvas: Canvas) {
            getLocationOnScreen(at)
            val pulse = (SystemClock.uptimeMillis() % 1100L) / 1100f
            val t = target
            if (t != null) {
                val r = RectF(t.left - at[0] - 5 * d, t.top - at[1] - 5 * d, t.right - at[0] + 5 * d, t.bottom - at[1] + 5 * d)
                val corner = minOf(18 * d, r.height() / 2)
                canvas.drawRoundRect(r, corner, corner, line)
                halo.alpha = ((1f - pulse) * 200).toInt()
                val grow = pulse * 14 * d
                canvas.drawRoundRect(RectF(r.left - grow, r.top - grow, r.right + grow, r.bottom + grow), corner + grow, corner + grow, halo)
                if (label.isNotEmpty()) {
                    val above = r.top > 96 * d
                    val edge = if (above) r.top else r.bottom
                    val y = if (above) edge - 40 * d else edge + 40 * d
                    val x = drawPill(canvas, r.centerX(), y)
                    canvas.drawLine(x, if (above) y + 16 * d else y - 16 * d, r.centerX(), edge, line)
                    canvas.drawCircle(r.centerX(), edge, 4 * d, dot)
                }
            } else if (scroll != 0) {
                val cx = width / 2f
                val cy = if (scroll > 0) height * 0.74f else height * 0.26f
                val slide = pulse * 18 * d * scroll
                val tip = cy + 26 * d * scroll + slide
                val arrow = Path()
                arrow.moveTo(cx, cy - 26 * d * scroll + slide); arrow.lineTo(cx, tip)
                arrow.moveTo(cx - 14 * d, tip - 14 * d * scroll); arrow.lineTo(cx, tip); arrow.lineTo(cx + 14 * d, tip - 14 * d * scroll)
                canvas.drawPath(arrow, line)
                if (label.isNotEmpty()) drawPill(canvas, cx, cy - 60 * d * scroll)
            }
            if (t != null || scroll != 0) postInvalidateDelayed(32)
        }

        /** Returns where the pill ended up, kept inside the screen. */
        private fun drawPill(canvas: Canvas, wanted: Float, y: Float): Float {
            val half = words.measureText(label) / 2 + 14 * d
            val x = wanted.coerceIn(half + 8 * d, (width - half - 8 * d).coerceAtLeast(half + 8 * d))
            val box = RectF(x - half, y - 16 * d, x + half, y + 16 * d)
            canvas.drawRoundRect(box, 16 * d, 16 * d, pill)
            canvas.drawRoundRect(box, 16 * d, 16 * d, rim)
            canvas.drawText(label, x, y - (words.ascent() + words.descent()) / 2, words)
            return x
        }
    }
}
