package com.demon.nothingassistant.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.demon.nothingassistant.access.NothingAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.graphics.toArgb
import com.demon.nothingassistant.NothingApp
import com.demon.nothingassistant.agent.TaskTrail
import com.demon.nothingassistant.ui.AccentChoices

/**
 * A small dot-matrix blob that stays on screen while the assistant works through other apps.
 * Tap it: stop the task. Press and hold it: choose DROP (stop) or CHANGE (stop and say something else). Drag it anywhere.
 * It lives in an accessibility overlay window of our own app, so the screen reader tools never see it, and it hides itself
 * for the instant a screenshot is taken and steps aside when a tap is about to land under it.
 */
object TaskBlob {
    private val main = Handler(Looper.getMainLooper())
    private var view: BlobView? = null
    private var wm: WindowManager? = null
    private var lp: WindowManager.LayoutParams? = null
    private var appCtx: Context? = null
    private var cap: TaskCard? = null
    private var capLp: WindowManager.LayoutParams? = null

    /** Wired by the controller. */
    @Volatile var onStop: () -> Unit = {}
    /** Press and hold: the user wants to say something about the running task (drop it, change it, or nothing). */
    @Volatile var onHold: () -> Unit = {}

    val showing: Boolean get() = view != null && !finishing

    /** True for the second or so in which the blob shows how the task ended, before it leaves. */
    @Volatile var finishing = false
        private set
    private val leave = Runnable { remove() }

    /** Shows the blob and its step card for the task in [trail], or refreshes them. */
    fun show(ctx: Context, trail: TaskTrail) {
        main.post {
            appCtx = ctx.applicationContext
            // A result still on show from the last task makes way for the new one.
            if (finishing) remove()
            view?.let { it.thinking = trail.thinking; it.invalidate(); cap?.refresh(); cap?.post { place() }; return@post }
            val svc = NothingAccess.instance
            val base: Context = svc ?: ctx.applicationContext
            val type = if (svc != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else if (android.provider.Settings.canDrawOverlays(ctx)) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else return@post
            val d = base.resources.displayMetrics.density
            val m = base.resources.displayMetrics
            val w = (64 * d).toInt()
            val p = WindowManager.LayoutParams(
                w, w, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            )
            p.gravity = Gravity.TOP or Gravity.START
            p.x = m.widthPixels - w - (10 * d).toInt()
            p.y = (m.heightPixels * 0.62f).toInt()
            val settings = (ctx.applicationContext as NothingApp).settings
            val accent = (AccentChoices.firstOrNull { it.first == settings.accent } ?: AccentChoices.first()).second.toArgb()
            val v = BlobView(base, d, accent)
            v.thinking = trail.thinking
            runCatching {
                val manager = base.getSystemService(WindowManager::class.java)
                manager.addView(v, p)
                wm = manager; lp = p; view = v
                v.begin()
                addCard(base, manager, TaskCard(base, trail, accent, settings.stepList))
            }
        }
    }

    /** Draws a tick or a "!" on the blob for a moment, then removes it. */
    fun finish(ok: Boolean) {
        main.post {
            val v = view ?: return@post
            finishing = true
            cap?.let { c -> runCatching { wm?.removeView(c) } }
            cap = null; capLp = null
            v.result(ok)
            main.postDelayed(leave, 1200)
        }
    }

    /** The step card under (or over) the blob. It never takes touches. */
    private fun addCard(base: Context, manager: WindowManager, card: TaskCard) {
        val type = lp?.type ?: return
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        runCatching { manager.addView(card, p); cap = card; capLp = p; place() }
    }

    /** Puts the caption just below the bubble (above it near the bottom), kept inside the screen. */
    private fun place() {
        val t = cap ?: return
        val p = capLp ?: return
        val b = lp ?: return
        val v = view ?: return
        val m = v.resources.displayMetrics
        val d = v.d
        t.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels - (16 * d).toInt(), View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED)
        val cw = t.measuredWidth; val ch = t.measuredHeight
        val lo = (8 * d).toInt()
        p.x = (b.x + v.width / 2 - cw / 2).coerceIn(lo, (m.widthPixels - cw - lo).coerceAtLeast(lo))
        val below = b.y + v.height + (6 * d).toInt()
        p.y = if (below + ch < m.heightPixels - (48 * d).toInt()) below else (b.y - ch - 6 * d).toInt().coerceAtLeast(0)
        runCatching { wm?.updateViewLayout(t, p) }
    }

    /** Called when the bubble moves (dragged or stepping aside). */
    fun follow() { main.post { place() } }

    fun hide() { main.post { remove() } }

    private fun remove() {
        main.removeCallbacks(leave)
        finishing = false
        val v = view ?: return
        view = null
        v.end()
        runCatching { wm?.removeView(v) }
        cap?.let { c -> runCatching { wm?.removeView(c) } }
        cap = null; capLp = null
    }

    /** Runs [block] with the blob invisible (so it never appears in a screenshot or is read as text on screen). */
    suspend fun <T> hidden(block: suspend () -> T): T {
        val v = view ?: return block()
        withContext(Dispatchers.Main) { v.alpha = 0f; cap?.alpha = 0f }
        delay(70)
        try { return block() } finally { withContext(Dispatchers.Main) { v.alpha = 1f; cap?.alpha = 1f } }
    }

    /** If a tap or swipe is about to land where the blob is, move the blob to the other end of the screen. */
    fun dodge(x: Float, y: Float): Boolean {
        val v = view ?: return false
        val p = lp ?: return false
        val pad = 28 * v.d
        if (!(x >= p.x - pad && x <= p.x + v.width + pad && y >= p.y - pad && y <= p.y + v.height + pad)) return false
        val h = v.resources.displayMetrics.heightPixels
        main.post {
            p.y = if (y < h / 2f) (h * 0.78f).toInt() else (h * 0.14f).toInt()
            runCatching { wm?.updateViewLayout(v, p) }
            place()
        }
        return true
    }
    /** Called from gesture code on a worker thread: steps the blob aside and gives the window a moment to move. */
    fun clear(x: Float, y: Float) { if (dodge(x, y)) try { Thread.sleep(120) } catch (_: InterruptedException) { } }

    private class BlobView(ctx: Context, val d: Float, private val accent: Int) : View(ctx) {
        var thinking = false
        /** null while running; then true for done, false for failed. */
        private var ok: Boolean? = null
        private var resultAt = 0L
        private var running = false
        private var downAt = 0L
        private var sx = 0f; private var sy = 0f; private var startX = 0; private var startY = 0
        private var moved = false
        private var long = false
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 1.5f * d }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val arc = RectF()
        private val holdCheck = Runnable {
            if (!moved) { long = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onHold() }
        }
        private var frame = 0
        private val tick = object : Runnable {
            override fun run() {
                if (!running) return
                invalidate()
                // The card's clock only needs a few redraws a second.
                if (++frame % 6 == 0) cap?.invalidate()
                main.postDelayed(this, 40)
            }
        }

        fun result(success: Boolean) {
            ok = success; resultAt = SystemClock.uptimeMillis()
            main.removeCallbacks(holdCheck)
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }

        fun begin() { running = true; main.post(tick) }
        fun end() { running = false; main.removeCallbacks(tick); main.removeCallbacks(holdCheck) }

        override fun onDraw(c: Canvas) {
            val t = SystemClock.uptimeMillis()
            val cx = width / 2f; val cy = height / 2f; val r = width / 2f - 2 * d
            val pulse = 0.5f + 0.5f * sin(t / 420.0).toFloat()
            ok?.let { drawResult(c, it, cx, cy, r, t - resultAt); return }
            c.drawCircle(cx, cy, r, fill)
            rim.alpha = (120 + 100 * pulse).toInt()
            c.drawCircle(cx, cy, r, rim)
            val n = 14
            val ring = r * 0.62f
            val spin = (t / 1600.0 * 2 * Math.PI).toFloat()
            for (i in 0 until n) {
                val a = spin + (2 * Math.PI * i / n).toFloat()
                val wave = 0.5f + 0.5f * sin(a * 1f + t / 300.0).toFloat()
                dot.alpha = (90 + 165 * wave).toInt()
                c.drawCircle(cx + cos(a) * ring, cy + sin(a) * ring, (1.3f + 1.2f * wave) * d, if (i == 0) red else dot)
            }
            dot.alpha = 255
            c.drawCircle(cx, cy, (2.4f + 1.2f * pulse) * d, dot)
            // A blue arc sweeping the rim: looking and deciding, nothing is being touched.
            if (thinking) {
                mark.color = 0xFF7EAFFF.toInt(); mark.strokeWidth = 2.4f * d
                arc.set(cx - r, cy - r, cx + r, cy + r)
                c.drawArc(arc, (t % 1100L) / 1100f * 360f, 80f, false, mark)
            }
        }

        private fun drawResult(c: Canvas, success: Boolean, cx: Float, cy: Float, r: Float, age: Long) {
            val k = (age / 320f).coerceIn(0f, 1f)
            val tint = if (success) 0xFF38C98B.toInt() else 0xFFFF5577.toInt()
            // One short shake for a failure.
            val x = cx + if (!success && age < 400L) sin(age / 25.0).toFloat() * 4f * d * (1f - age / 400f) else 0f
            c.drawCircle(x, cy, r, fill)
            mark.color = tint; mark.strokeWidth = 2.2f * d
            c.drawCircle(x, cy, r, mark)
            mark.strokeWidth = 3.4f * d
            if (success) {
                val a = (k / 0.4f).coerceAtMost(1f)
                val b = ((k - 0.4f) / 0.6f).coerceIn(0f, 1f)
                c.drawLine(x - 11 * d, cy + 1 * d, x - 11 * d + 7 * d * a, cy + 1 * d + 7 * d * a, mark)
                if (b > 0f) c.drawLine(x - 4 * d, cy + 8 * d, x - 4 * d + 15 * d * b, cy + 8 * d - 16 * d * b, mark)
            } else {
                c.drawLine(x, cy - 10 * d, x, cy + 2 * d, mark)
                c.drawPoint(x, cy + 10 * d, mark)
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            val p = lp ?: return false
            if (ok != null) return true
            val m = resources.displayMetrics
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downAt = SystemClock.uptimeMillis(); moved = false; long = false
                    sx = e.rawX; sy = e.rawY; startX = p.x; startY = p.y
                    main.postDelayed(holdCheck, 450)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx; val dy = e.rawY - sy
                    if (abs(dx) > 14 * d || abs(dy) > 14 * d) { moved = true; main.removeCallbacks(holdCheck) }
                    if (moved) {
                        p.x = (startX + dx).toInt().coerceIn(0, m.widthPixels - width)
                        p.y = (startY + dy).toInt().coerceIn(0, m.heightPixels - height)
                        runCatching { wm?.updateViewLayout(this, p) }
                        follow()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(holdCheck)
                    if (!moved && !long) onStop()
                }
                MotionEvent.ACTION_CANCEL -> main.removeCallbacks(holdCheck)
            }
            return true
        }
    }
}
