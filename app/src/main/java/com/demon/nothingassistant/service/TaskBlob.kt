package com.demon.nothingassistant.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.PixelFormat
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
import androidx.compose.ui.graphics.toArgb
import com.demon.nothingassistant.NothingApp
import com.demon.nothingassistant.agent.TaskTrail
import com.demon.nothingassistant.ui.AccentChoices
import com.demon.nothingassistant.ui.AndroidPen
import com.demon.nothingassistant.ui.Buddy
import com.demon.nothingassistant.ui.Mood

/**
 * The companion, which stays on screen while the assistant works through other apps.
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
            view?.let { it.thinking = trail.thinking; it.trail = trail; it.invalidate(); cap?.refresh(); cap?.post { place() }; return@post }
            val svc = NothingAccess.instance
            val base: Context = svc ?: ctx.applicationContext
            val type = if (svc != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else if (android.provider.Settings.canDrawOverlays(ctx)) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else return@post
            val d = base.resources.displayMetrics.density
            val m = base.resources.displayMetrics
            val w = (76 * d).toInt()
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
            v.trail = trail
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
            main.postDelayed(leave, 1500)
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
        var trail: TaskTrail? = null
        private val pen = AndroidPen()
        private var shown: Mood? = null
        private var since = 0L
        /** null while running; then true for done, false for failed. */
        private var ok: Boolean? = null
        private var resultAt = 0L
        private var running = false
        private var downAt = 0L
        private var sx = 0f; private var sy = 0f; private var startX = 0; private var startY = 0
        private var moved = false
        private var long = false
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
            val status = trail?.steps?.lastOrNull()?.text.orEmpty()
            val mood = ok?.let { if (it) Mood.DONE else Mood.FAILED } ?: if (thinking) Mood.THINKING else Mood.of(status)
            if (mood != shown) { shown = mood; since = t }
            pen.canvas = c
            Buddy.draw(pen, width / 2f, height / 2f, width / 2f - 2 * d, mood, t, if (ok != null) t - resultAt else t - since, 0f, accent)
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
