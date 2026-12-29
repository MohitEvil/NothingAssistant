package com.demon.nothingassistant.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demon.nothingassistant.core.CONFIRM_MS
import com.demon.nothingassistant.core.PendingConfirm
import kotlinx.coroutines.delay

/** The yes / no question. Works by tapping, and by voice while the microphone is open. */
@Composable
fun ConfirmContent(
    pending: PendingConfirm,
    micOpen: Boolean,
    palette: GlyphPalette,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mono = NFont.label
    var left by remember(pending.deadline) { mutableLongStateOf((pending.deadline - SystemClock.uptimeMillis()).coerceIn(0L, CONFIRM_MS)) }
    LaunchedEffect(pending.deadline) {
        while (left > 0L) {
            delay(100)
            left = (pending.deadline - SystemClock.uptimeMillis()).coerceIn(0L, CONFIRM_MS)
        }
    }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(pending.title, color = palette.fg, fontFamily = mono, fontSize = 16.sp, modifier = Modifier.weight(1f))
            if (pending.deadline > 0L) Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize()) {
                    val w = 2.5.dp.toPx()
                    val inset = Offset(w / 2, w / 2)
                    val arc = Size(size.width - w, size.height - w)
                    drawArc(palette.dim, 0f, 360f, false, inset, arc, style = Stroke(w))
                    drawArc(palette.warn, -90f, 360f * left / CONFIRM_MS, false, inset, arc, style = Stroke(w, cap = StrokeCap.Round))
                }
                Text(((left + 999) / 1000).toString(), color = palette.fg, fontFamily = mono, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(pending.detail, color = palette.fg, fontSize = 15.sp)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("NO", filled = false, palette, onDismiss, Modifier.weight(1f))
            PillButton("YES", filled = true, palette, onConfirm, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        if (pending.deadline > 0L) {
            Text("No answer means no.", color = palette.muted, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
        }
        Text(
            if (micOpen) "● LISTENING. SAY YES OR NO (HAAN / NAHI)" else "TAP A BUTTON, OR TAP THE GLYPH TO ANSWER BY VOICE",
            color = if (micOpen) palette.red else palette.muted,
            fontFamily = mono,
            fontSize = 10.sp,
            letterSpacing = 1.sp
        )
    }
}
