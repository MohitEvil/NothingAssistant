package com.demon.nothingassistant.ui

import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demon.nothingassistant.agent.Privacy
import com.demon.nothingassistant.agent.TaskTrail
import com.demon.nothingassistant.debug.AppLog
import kotlinx.coroutines.delay
import kotlin.math.sin

enum class Mark { DONE, LIVE, FAILED, WAITING, STOPPED }

/** The one set of status marks: tick, pulsing ring, "!", pause and square. Same shapes and colours everywhere. */
@Composable
fun StatusMark(mark: Mark, p: GlyphPalette, modifier: Modifier = Modifier, tint: Color = p.red, pulse: Float = 1f) {
    Canvas(modifier.size(16.dp)) {
        val u = size.minDimension / 16f
        val c = Offset(size.width / 2f, size.height / 2f)
        val w = 1.7f * u
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Color) =
            drawLine(color, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), w, StrokeCap.Round)
        when (mark) {
            Mark.DONE -> {
                drawCircle(p.ok.copy(alpha = 0.16f), 7.5f * u, c)
                line(4.8f, 8.3f, 7f, 10.5f, p.ok); line(7f, 10.5f, 11.3f, 5.8f, p.ok)
            }
            Mark.LIVE -> {
                drawCircle(tint.copy(alpha = 0.35f + 0.65f * pulse), 6.5f * u, c, style = Stroke(w))
                drawCircle(tint, 2.4f * u, c)
            }
            Mark.FAILED -> {
                drawCircle(p.bad.copy(alpha = 0.16f), 7.5f * u, c)
                line(8f, 4.4f, 8f, 9f, p.bad); drawCircle(p.bad, 1.1f * u, Offset(8f * u, 11.6f * u))
            }
            Mark.WAITING -> {
                drawCircle(p.warn.copy(alpha = 0.16f), 7.5f * u, c)
                line(6.3f, 5.3f, 6.3f, 10.7f, p.warn); line(9.7f, 5.3f, 9.7f, 10.7f, p.warn)
            }
            Mark.STOPPED -> {
                drawCircle(p.muted.copy(alpha = 0.16f), 7.5f * u, c)
                drawRect(p.muted, Offset(5.5f * u, 5.5f * u), androidx.compose.ui.geometry.Size(5f * u, 5f * u))
            }
        }
    }
}

/** A "!" that shakes once when it appears. */
@Composable
fun FailMark(p: GlyphPalette, key: Any?, modifier: Modifier = Modifier) {
    val a = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { a.animateTo(1f, tween(420)) }
    StatusMark(Mark.FAILED, p, modifier.graphicsLayer { translationX = sin(a.value * 18.85f) * (1f - a.value) * 5.dp.toPx() })
}

/** The last steps of the running task with their times, and what is happening now. */
@Composable
fun LiveSteps(trail: TaskTrail, p: GlyphPalette, modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(120); now = SystemClock.uptimeMillis() } }
    val steps = trail.steps
    val thinking = trail.thinking || steps.isEmpty()
    val done = if (thinking) steps.takeLast(3) else steps.dropLast(1).takeLast(3)
    val current = if (thinking) null else steps.last()
    val pulse = 0.5f + 0.5f * sin(now / 240.0).toFloat()

    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (trail.plan.isEmpty()) "NOW" else "STEP ${trail.plan}", color = p.muted, fontFamily = NFont.label, fontSize = 10.sp, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Text(TaskTrail.span(trail.elapsed(now)), color = p.muted, fontFamily = NFont.label, fontSize = 11.sp)
        }
        @Composable
        fun line(mark: Mark, text: String, time: String, live: Boolean, tint: Color) {
            Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusMark(mark, p, tint = tint, pulse = pulse)
                Spacer(Modifier.width(10.dp))
                Text(
                    text, color = if (live) p.fg else p.muted, fontSize = if (live) 15.sp else 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                if (time.isNotEmpty()) Text(time, color = p.muted, fontFamily = NFont.label, fontSize = 11.sp)
            }
        }
        done.forEach { line(Mark.DONE, it.label(), TaskTrail.span(it.ms(now)), false, p.red) }
        if (current != null) line(Mark.LIVE, current.label(), TaskTrail.span(current.ms(now)), true, p.red)
        else line(Mark.LIVE, "Thinking", "", true, p.think)
    }
}

/** Ready-made requests shown under an empty window. */
private val SUGGESTIONS = listOf("What's on my screen", "Read my notifications", "Summarise this screen", "Turn on the torch", "What can you do")

/** Above the input when nothing is going on: act for me or show me how, and a few things to try. */
@Composable
fun IdleRow(p: GlyphPalette, showMe: Boolean, onShowMe: (Boolean) -> Unit, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    val surface = p.card.copy(alpha = 0.94f)
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.clip(shape).background(surface).border(1.dp, p.line, shape).padding(3.dp)) {
            listOf("Do it" to false, "Show me" to true).forEach { (label, value) ->
                val on = showMe == value
                Text(
                    label, color = if (on) p.bg else p.muted, fontSize = 13.sp,
                    modifier = Modifier.clip(shape).background(if (on) p.fg else Color.Transparent).squish { onShowMe(value) }.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
        SUGGESTIONS.forEach { s ->
            Spacer(Modifier.width(8.dp))
            Box(Modifier.clip(shape).background(surface).border(1.dp, p.line, shape).squish { onPick(s) }.padding(horizontal = 13.dp, vertical = 9.dp)) {
                Text(s, color = p.fg.copy(alpha = 0.9f), fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

/** The recent app log with numbers and keys hidden, for pasting into a bug report. */
fun problemReport(): String =
    "Nothing Assistant report\n${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n\n" +
        AppLog.snapshot().takeLast(80).joinToString("\n") { Privacy.mask(it) }
