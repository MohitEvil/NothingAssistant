package com.demon.nothingassistant.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp

/** A small companion with its own frame clock, for the corners of the app's windows. */
@Composable
fun BuddyView(mood: Mood, dp: Dp, accent: Color, modifier: Modifier = Modifier, level: () -> Float = { 0f }) {
    val pen = remember { AndroidPen() }
    var now by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    val since = remember(mood) { SystemClock.uptimeMillis() }
    LaunchedEffect(Unit) {
        while (true) withFrameMillis { now = SystemClock.uptimeMillis() }
    }
    Canvas(modifier.size(dp)) {
        val t = now
        drawIntoCanvas {
            pen.canvas = it.nativeCanvas
            Buddy.draw(pen, size.width / 2f, size.height / 2f, size.minDimension / 2f, mood, t, (t - since).coerceAtLeast(0L), level(), accent.toArgb())
        }
    }
}
