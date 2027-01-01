package com.demon.nothingassistant.ui

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The few shapes the companion is made of, so one drawing serves the floating bubble, the task window and the app. */
interface Pen {
    fun oval(x: Float, y: Float, rx: Float, ry: Float, color: Int)
    /** The soft gumdrop shape of the body and hands, lit from the upper left. */
    fun drop(x: Float, y: Float, rx: Float, ry: Float, light: Int, dark: Int)
    /** Degrees, clockwise from three o'clock. */
    fun arc(x: Float, y: Float, r: Float, start: Float, sweep: Float, width: Float, color: Int)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, color: Int)
    /** A rounded rectangle around its centre. */
    fun box(x: Float, y: Float, w: Float, h: Float, round: Float, color: Int)
    fun tilt(degrees: Float, x: Float, y: Float)
    fun untilt()
}

/** What the companion is busy with. */
enum class Mood {
    IDLE, LISTENING, THINKING, SPEAKING, WORKING, TYPING, SCROLLING, TAPPING, OPENING, ASKING, DONE, FAILED;

    companion object {
        /** The mood for a status line such as "Tapping Wi-Fi" or "type 'hi'". */
        fun of(status: String): Mood {
            val s = status.lowercase()
            return when {
                Regex("\\btyp|\\bwriting").containsMatchIn(s) -> TYPING
                Regex("\\bscroll|looking for|\\bfinding|\\bsearch|\\bcollect|reading the list").containsMatchIn(s) -> SCROLLING
                Regex("^open|\\bopening|\\blaunch").containsMatchIn(s) -> OPENING
                Regex("\\btap|\\bpress|\\bclick|\\bswitch|\\bturn|\\benabl|\\bdisabl|\\bselect|\\bhold").containsMatchIn(s) -> TAPPING
                Regex("think|reading|asking|looking|understanding|working it out").containsMatchIn(s) -> THINKING
                else -> WORKING
            }
        }
    }
}

/**
 * A glossy little gumdrop in the accent colour, with big eyes, two floating hands and a springy antenna.
 * It breathes, bounces, looks around and acts out whatever the assistant is doing.
 */
object Buddy {
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val INK = 0xFF1C1420.toInt()
    private const val GOLD = 0xFFFFD45C.toInt()
    private const val MINT = 0xFF52E0A4.toInt()
    private const val SKY = 0xFF6FC3FF.toInt()
    private const val PI2 = 6.2831855f

    private fun alpha(color: Int, a: Float) = (color and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)
    private fun mix(a: Int, b: Int, k: Float): Int {
        fun part(shift: Int) = ((((a shr shift) and 255) * (1 - k) + ((b shr shift) and 255) * k).toInt()) shl shift
        return (255 shl 24) or part(16) or part(8) or part(0)
    }
    private fun wave(t: Long, period: Long) = sin((t % period) / period.toFloat() * PI2)
    private fun frac(t: Long, period: Long) = (t % period) / period.toFloat()
    private fun ease(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    private fun noise(i: Long): Float { val v = sin(i * 12.9898) * 43758.5453; return ((v - Math.floor(v)) * 2 - 1).toFloat() }

    private class Look(val light: Int, val main: Int, val dark: Int, val edge: Int)

    /**
     * @param r half the width the whole figure may use.
     * @param age milliseconds since [mood] began.
     * @param level how loud the microphone or the voice is, 0 to 1.
     */
    fun draw(p: Pen, cx: Float, cy: Float, r: Float, mood: Mood, t: Long, age: Long, level: Float, accent: Int) {
        val loud = level.coerceIn(0f, 1f)
        val look = Look(mix(accent, WHITE, 0.46f), accent, mix(accent, INK, 0.3f), mix(accent, INK, 0.55f))

        // How it moves: a breathing squash and stretch, with jumps, shakes and leans on top.
        val breath = wave(t, 2100L)
        var rx = r * 0.6f * (1f + breath * 0.022f)
        var ry = r * 0.57f * (1f - breath * 0.028f)
        var x = cx
        var lift = -breath * r * 0.022f
        var lean = 0f
        var yaw = 0f
        var pitch = 0f
        when (mood) {
            Mood.IDLE -> {
                val i = t / 2400L
                val k = ease((t % 2400L) / 320f)
                yaw = noise(i - 1) + (noise(i) - noise(i - 1)) * k
                pitch = (noise(i + 40) + (noise(i + 41) - noise(i + 40)) * k) * 0.6f
                lean = yaw * 3.5f
                // A small hop now and then.
                val hop = t % 7000L
                if (hop < 520L) {
                    val s = sin(hop / 520f * 3.1416f)
                    lift += s * r * 0.11f; rx *= 1f - s * 0.05f; ry *= 1f + s * 0.07f
                }
            }
            Mood.LISTENING -> { lean = 5f + wave(t, 3000L) * 2f; rx *= 1f + loud * 0.04f; ry *= 1f + loud * 0.06f; yaw = 0.15f }
            Mood.THINKING -> { yaw = 0.55f + wave(t, 2600L) * 0.3f; pitch = -0.8f; lean = -5f }
            Mood.SPEAKING -> { yaw = wave(t, 3200L) * 0.3f; lean = wave(t, 1500L) * 3f; ry *= 1f + loud * 0.05f }
            Mood.WORKING -> { lean = wave(t, 640L) * 5f; lift += abs(wave(t, 640L)) * r * 0.035f; pitch = 0.25f }
            Mood.TYPING -> { pitch = 0.9f; yaw = wave(t, 1100L) * 0.4f; lift += abs(wave(t, 260L)) * r * 0.012f }
            Mood.SCROLLING -> { yaw = 0.75f; pitch = 0.35f + wave(t, 900L) * 0.25f; lean = 4f }
            Mood.TAPPING -> { yaw = 0.7f; pitch = 0.55f; lean = 5f + if (frac(t, 750L) < 0.3f) 4f else 0f }
            Mood.OPENING -> {
                val s = sin(min(age / 420f, 1f) * 3.1416f)
                rx *= 1f + s * 0.14f; ry *= 1f + s * 0.14f; lift += s * r * 0.08f
            }
            Mood.ASKING -> { lean = -11f + wave(t, 2400L) * 2f; yaw = -0.35f; pitch = -0.2f }
            Mood.DONE -> {
                val fade = max(0f, 1f - age / 2200f)
                val s = abs(sin(age / 150f))
                lift += s * r * 0.17f * fade
                rx *= 1f + (0.5f - s) * 0.12f * fade; ry *= 1f - (0.5f - s) * 0.16f * fade
                lean = sin(age / 150f) * 5f * fade
            }
            Mood.FAILED -> {
                val k = ease(age / 350f)
                rx *= 1f + 0.07f * k; ry *= 1f - 0.09f * k; pitch = 0.6f
                if (age < 650) x += sin(age / 30f) * r * 0.07f * (1f - age / 650f)
            }
        }
        val floor = cy + r * 0.72f
        val y = floor - ry - lift

        // Shadow on the floor, smaller the higher it jumps.
        val near = 1f - (lift / r).coerceIn(0f, 0.3f) * 2f
        p.oval(x, floor + r * 0.07f, rx * 0.82f * near, r * 0.07f * near, 0x38000000)

        behind(p, x, y, r, rx, ry, mood, t, age, loud, look)

        p.tilt(lean, x, floor)
        antenna(p, x, y - ry * 0.93f, r, mood, t, age, loud, look)
        p.drop(x, y, rx + r * 0.022f, ry + r * 0.022f, look.edge, look.edge)
        p.drop(x, y, rx, ry, look.light, look.dark)
        // The shine that makes it look wet and round.
        p.oval(x - rx * 0.44f, y - ry * 0.55f, rx * 0.2f, ry * 0.13f, 0x66FFFFFF)
        p.oval(x - rx * 0.66f, y - ry * 0.27f, rx * 0.06f, ry * 0.07f, 0x4DFFFFFF)
        face(p, x, y, rx, ry, r, mood, t, age, loud, yaw.coerceIn(-1f, 1f), pitch.coerceIn(-1f, 1f), look)
        p.untilt()

        front(p, x, y, cy, r, rx, ry, mood, t, age, loud, look)
    }

    private fun antenna(p: Pen, x: Float, top: Float, r: Float, mood: Mood, t: Long, age: Long, loud: Float, look: Look) {
        val sway = when (mood) {
            Mood.WORKING -> wave(t, 420L) * 0.11f
            Mood.DONE -> sin(age / 90f) * 0.14f * max(0f, 1f - age / 2000f)
            Mood.FAILED -> 0.2f * ease(age / 300f)
            else -> wave(t, 1900L) * 0.06f
        }
        val droop = if (mood == Mood.FAILED) 0.1f * ease(age / 300f) else 0f
        val tx = x + r * sway
        val ty = top - r * (0.2f - droop)
        p.line(x, top + r * 0.02f, x + (tx - x) * 0.35f, top - r * 0.11f, r * 0.045f, look.edge)
        p.line(x + (tx - x) * 0.35f, top - r * 0.11f, tx, ty, r * 0.045f, look.edge)
        val glow = when (mood) { Mood.DONE -> MINT; Mood.FAILED -> mix(look.main, INK, 0.2f); Mood.THINKING, Mood.WORKING -> SKY; else -> GOLD }
        val pulse = if (mood == Mood.LISTENING) loud else 0.5f + 0.5f * wave(t, 1600L)
        p.oval(tx, ty, r * (0.11f + pulse * 0.03f), r * (0.11f + pulse * 0.03f), alpha(glow, 0.28f))
        p.oval(tx, ty, r * 0.068f, r * 0.068f, glow)
        p.oval(tx - r * 0.022f, ty - r * 0.024f, r * 0.022f, r * 0.022f, 0xCCFFFFFF.toInt())
    }

    private fun face(p: Pen, x: Float, y: Float, rx: Float, ry: Float, r: Float, mood: Mood, t: Long, age: Long, loud: Float, yaw: Float, pitch: Float, look: Look) {
        val fx = x + yaw * rx * 0.2f
        val fy = y + pitch * ry * 0.13f
        val line = r * 0.045f
        val blink = mood != Mood.DONE && (t % 3700L < 120L || (t % 11100L) in 260L..370L)
        for (side in intArrayOf(-1, 1)) {
            // The eye on the far side of a turned head looks narrower.
            var w = rx * 0.215f * (1f - max(0f, -side * yaw) * 0.22f)
            var h = ry * 0.29f
            if (mood == Mood.LISTENING) { w *= 1.08f + loud * 0.1f; h *= 1.08f + loud * 0.1f }
            if (mood == Mood.ASKING && side > 0) { w *= 1.14f; h *= 1.14f }
            if (mood == Mood.TYPING || mood == Mood.TAPPING) h *= 0.82f
            val ex = fx + side * rx * 0.33f
            val ey = fy - ry * 0.04f
            when {
                mood == Mood.DONE -> p.arc(ex, ey + h * 0.35f, w * 0.95f, 198f, 144f, line * 1.35f, INK)
                blink -> p.arc(ex, ey - h * 0.45f, w, 40f, 100f, line, INK)
                else -> {
                    p.oval(ex, ey, w + r * 0.016f, h + r * 0.016f, look.edge)
                    p.oval(ex, ey, w, h, WHITE)
                    val pr = min(w, h) * 0.68f
                    val px = ex + yaw * (w - pr) * 0.95f
                    val py = ey + pitch * (h - pr) * 0.95f
                    p.oval(px, py, pr, pr * 1.08f, INK)
                    p.oval(px - pr * 0.34f, py - pr * 0.4f, pr * 0.34f, pr * 0.34f, WHITE)
                    p.oval(px + pr * 0.36f, py + pr * 0.38f, pr * 0.15f, pr * 0.15f, 0xCCFFFFFF.toInt())
                }
            }
            // Brows: worried, determined or curious. -side*w is the end nearest the nose.
            val top = ey - h - r * 0.07f
            val inner = ex - side * w * 0.8f
            val outer = ex + side * w * 0.8f
            when (mood) {
                Mood.FAILED -> p.line(inner, top - r * 0.03f, outer, top + r * 0.045f, line, look.edge)
                Mood.WORKING -> p.line(inner, top + r * 0.045f, outer, top - r * 0.005f, line, look.edge)
                Mood.ASKING -> if (side > 0) p.arc(ex, top + w * 0.7f, w, 225f, 90f, line, look.edge) else p.line(inner, top + r * 0.03f, outer, top + r * 0.03f, line, look.edge)
                else -> Unit
            }
            // Cheeks.
            p.oval(fx + side * rx * 0.6f, fy + ry * 0.29f, rx * 0.11f, ry * 0.065f, 0x73FF9BB5)
        }
        val mx = fx
        val my = fy + ry * if (mood == Mood.TYPING) 0.3f else 0.4f
        fun open(w: Float, h: Float) {
            p.oval(mx, my + h * 0.3f, w, h, INK)
            if (h > ry * 0.06f) p.oval(mx, my + h * 0.3f + h * 0.42f, w * 0.62f, h * 0.42f, 0xFFFF7D93.toInt())
        }
        when (mood) {
            Mood.SPEAKING -> open(rx * 0.12f, ry * (0.035f + loud * 0.13f * abs(sin(t / 92f))))
            Mood.LISTENING -> open(rx * 0.07f, ry * (0.055f + loud * 0.04f))
            Mood.DONE -> open(rx * 0.19f, ry * 0.14f)
            Mood.OPENING -> open(rx * 0.11f, ry * 0.11f)
            Mood.FAILED -> p.arc(mx, my + ry * 0.2f, rx * 0.14f, 225f, 90f, line, INK)
            Mood.THINKING -> p.line(mx + rx * 0.02f, my + ry * 0.03f, mx + rx * 0.18f, my - ry * 0.01f, line, INK)
            // Tongue out while it concentrates.
            Mood.TYPING, Mood.TAPPING -> {
                p.oval(mx + rx * 0.07f, my + ry * 0.075f, rx * 0.055f, ry * 0.055f, 0xFFFF7D93.toInt())
                p.arc(mx, my - ry * 0.07f, rx * 0.13f, 40f, 100f, line, INK)
            }
            Mood.ASKING -> p.oval(mx, my + ry * 0.03f, rx * 0.045f, ry * 0.05f, INK)
            else -> p.arc(mx, my - ry * 0.09f, rx * 0.14f, 35f, 110f, line, INK)
        }
    }

    /** Waves and rings that sit under the body. */
    private fun behind(p: Pen, x: Float, y: Float, r: Float, rx: Float, ry: Float, mood: Mood, t: Long, age: Long, loud: Float, look: Look) {
        when (mood) {
            Mood.LISTENING, Mood.SPEAKING -> for (i in 0..1) {
                val k = frac(t + i * 600L, 1200L)
                val reach = rx + r * (0.08f + 0.3f * k)
                val color = alpha(look.light, (1f - k) * (0.45f + 0.55f * loud))
                p.arc(x, y, reach, 160f, 40f, r * 0.05f, color)
                p.arc(x, y, reach, -20f, 40f, r * 0.05f, color)
            }
            Mood.OPENING -> {
                val k = frac(t, 800L)
                val s = rx * 1.6f + r * 0.7f * k
                val color = alpha(SKY, 1f - k)
                for (side in intArrayOf(-1, 1)) for (v in intArrayOf(-1, 1)) {
                    val px = x + side * s / 2
                    val py = y + v * s / 2
                    p.line(px, py, px - side * r * 0.13f, py, r * 0.05f, color)
                    p.line(px, py, px, py - v * r * 0.13f, r * 0.05f, color)
                }
            }
            else -> Unit
        }
    }

    private fun hand(p: Pen, x: Float, y: Float, r: Float, look: Look, size: Float = 1f) {
        val s = r * 0.125f * size
        p.drop(x, y, s + r * 0.022f, s + r * 0.022f, look.edge, look.edge)
        p.drop(x, y, s, s, look.light, look.main)
    }

    private fun sparkle(p: Pen, x: Float, y: Float, s: Float, color: Int) {
        p.line(x - s, y, x + s, y, s * 0.42f, color)
        p.line(x, y - s, x, y + s, s * 0.42f, color)
    }

    /** Hands and whatever it is holding. */
    private fun front(p: Pen, x: Float, y: Float, cy: Float, r: Float, rx: Float, ry: Float, mood: Mood, t: Long, age: Long, loud: Float, look: Look) {
        val lx = x - rx * 1.07f
        val rxx = x + rx * 1.07f
        val low = y + ry * 0.42f
        val float = wave(t, 2100L) * r * 0.03f
        when (mood) {
            Mood.IDLE -> {
                hand(p, lx, low + float, r, look)
                // Every so often it waves.
                val w = t % 9000L
                if (w in 3200L..4600L) hand(p, rxx + wave(t, 350L) * r * 0.08f, y - ry * 0.3f, r, look) else hand(p, rxx, low - float, r, look)
            }
            Mood.LISTENING -> { hand(p, lx, low + float, r, look); hand(p, rxx - r * 0.02f, y - ry * 0.22f - loud * r * 0.04f, r, look) }
            Mood.THINKING -> {
                hand(p, lx, low + float, r, look)
                hand(p, x + rx * 0.45f + wave(t, 900L) * r * 0.025f, y + ry * 0.72f, r, look)
                for (i in 0..2) {
                    val up = max(0f, sin(frac(t - i * 180L + 100_000L, 1200L) * PI2)) * r * 0.05f
                    val bx = x + rx * (0.78f + i * 0.24f)
                    val by = y - ry * (0.86f + i * 0.2f) - up
                    val s = r * (0.04f + i * 0.026f)
                    p.oval(bx, by, s + r * 0.018f, s + r * 0.018f, look.edge)
                    p.oval(bx, by, s, s, WHITE)
                }
            }
            Mood.SPEAKING -> {
                hand(p, lx - abs(wave(t, 900L)) * r * 0.04f, low - abs(wave(t, 900L)) * r * 0.2f, r, look)
                hand(p, rxx + abs(wave(t, 1300L)) * r * 0.04f, low - abs(wave(t, 1300L)) * r * 0.2f, r, look)
            }
            Mood.WORKING -> {
                val s = wave(t, 640L)
                hand(p, lx, low - s * r * 0.16f, r, look)
                hand(p, rxx, low + s * r * 0.16f, r, look)
                // A spinning cog.
                val gx = x + rx * 1.05f
                val gy = y - ry * 0.95f
                val turn = frac(t, 2400L) * PI2
                for (i in 0 until 8) {
                    val a = turn + i * PI2 / 8
                    p.line(gx, gy, gx + cos(a) * r * 0.16f, gy + sin(a) * r * 0.16f, r * 0.055f, SKY)
                }
                p.oval(gx, gy, r * 0.105f, r * 0.105f, SKY)
                p.oval(gx, gy, r * 0.045f, r * 0.045f, INK)
            }
            Mood.TYPING -> {
                val top = y + ry * 0.98f
                p.box(x, top, rx * 1.9f, r * 0.27f, r * 0.08f, INK)
                val lit = ((t / 110L) * 5 % 14).toInt()
                for (i in 0 until 14) {
                    val kx = x + (i % 7 - 3) * rx * 0.245f
                    val ky = top + (if (i < 7) -r * 0.055f else r * 0.055f)
                    p.box(kx, ky, rx * 0.17f, r * 0.07f, r * 0.02f, if (i == lit) GOLD else 0xFF6B6478.toInt())
                }
                val a = max(0f, wave(t, 260L))
                val b = max(0f, -wave(t, 260L))
                hand(p, x - rx * 0.55f, top - r * 0.06f - a * r * 0.13f, r, look, 0.95f)
                hand(p, x + rx * 0.55f, top - r * 0.06f - b * r * 0.13f, r, look, 0.95f)
            }
            Mood.SCROLLING -> {
                hand(p, lx, low + float, r, look)
                // A little phone with its list going by.
                val px = x + rx * 0.98f
                val py = y + ry * 0.35f
                val h = r * 0.58f
                p.box(px, py, r * 0.38f, h + r * 0.04f, r * 0.08f, look.edge)
                p.box(px, py, r * 0.34f, h, r * 0.06f, 0xFFF5F2FA.toInt())
                for (i in 0..3) {
                    val k = (i / 4f + 1f - frac(t, 900L)) % 1f
                    val ly = py - h * 0.4f + k * h * 0.8f
                    p.box(px, ly, r * 0.24f, r * 0.055f, r * 0.027f, if (i % 2 == 0) look.main else 0xFFBDB6C9.toInt())
                }
                val swipe = frac(t, 900L)
                hand(p, px + r * 0.12f, py + h * 0.42f - ease(swipe * 1.6f) * r * 0.3f, r, look, 0.9f)
            }
            Mood.TAPPING -> {
                hand(p, lx, low + float, r, look)
                val k = frac(t, 750L)
                val press = if (k < 0.3f) sin(k / 0.3f * 3.1416f) else 0f
                val bx = x + rx * 0.82f
                val by = y + ry * 0.82f
                p.box(bx, by + r * 0.025f * press, r * 0.42f, r * 0.2f, r * 0.1f, look.edge)
                p.box(bx, by - r * 0.02f + r * 0.035f * press, r * 0.38f, r * 0.15f, r * 0.075f, mix(MINT, WHITE, press * 0.6f))
                if (k in 0.15f..0.75f) {
                    val g = (k - 0.15f) / 0.6f
                    p.arc(bx, by - r * 0.04f, r * (0.14f + g * 0.2f), 205f, 130f, r * 0.04f, alpha(WHITE, 1f - g))
                }
                hand(p, bx + r * 0.05f, by - r * 0.27f + press * r * 0.17f, r, look)
            }
            Mood.OPENING -> {
                val s = ease(age / 500f)
                hand(p, lx - r * 0.02f, low - s * r * 0.34f, r, look)
                hand(p, rxx + r * 0.02f, low - s * r * 0.34f, r, look)
            }
            Mood.ASKING -> {
                hand(p, lx, low + float, r, look)
                hand(p, rxx, y - ry * 0.34f + wave(t, 1100L) * r * 0.03f, r, look)
                val bx = x + rx * 1.02f
                val by = y - ry * 1.04f + wave(t, 1500L) * r * 0.035f
                p.oval(bx, by, r * 0.225f, r * 0.225f, look.edge)
                p.oval(bx, by, r * 0.2f, r * 0.2f, WHITE)
                p.arc(bx, by - r * 0.045f, r * 0.075f, 180f, 255f, r * 0.05f, INK)
                p.line(bx + r * 0.022f, by + r * 0.027f, bx, by + r * 0.055f, r * 0.05f, INK)
                p.oval(bx, by + r * 0.125f, r * 0.03f, r * 0.03f, INK)
            }
            Mood.DONE -> {
                val w = wave(t, 420L) * r * 0.06f
                hand(p, lx + w, y - ry * 0.5f, r, look)
                hand(p, rxx - w, y - ry * 0.5f, r, look)
                // Confetti, then a couple of twinkles that stay.
                val k = age / 900f
                if (k < 1f) for (i in 0 until 14) {
                    val a = i * PI2 / 14 + 0.3f
                    val d = r * (0.66f + 0.34f * ease(k)) * (0.9f + 0.1f * abs(noise(i.toLong())))
                    val color = intArrayOf(GOLD, MINT, SKY, 0xFFFF7D93.toInt())[i % 4]
                    p.box(x + cos(a) * d, y + sin(a) * d * 0.9f + k * k * r * 0.25f, r * 0.07f, r * 0.045f, r * 0.012f, alpha(color, 1f - k * k))
                }
                else {
                    sparkle(p, x - rx * 1.05f, y - ry * 1.02f, r * 0.07f * (0.6f + 0.4f * wave(t, 700L)), GOLD)
                    sparkle(p, x + rx * 1.1f, y - ry * 0.95f, r * 0.055f * (0.6f - 0.4f * wave(t, 700L)), GOLD)
                }
            }
            Mood.FAILED -> {
                val k = ease(age / 350f)
                hand(p, lx + r * 0.08f * k, low + r * 0.14f * k, r, look)
                hand(p, rxx - r * 0.08f * k, low + r * 0.14f * k, r, look)
                // A drop of sweat sliding down.
                val s = frac(t, 1500L)
                val dx = x + rx * 0.8f
                val dy = y - ry * 0.72f + s * ry * 0.45f
                p.line(dx, dy - r * 0.075f, dx, dy, r * 0.04f, alpha(SKY, 1f - s * s))
                p.oval(dx, dy, r * 0.048f, r * 0.055f, alpha(SKY, 1f - s * s))
            }
        }
    }
}
