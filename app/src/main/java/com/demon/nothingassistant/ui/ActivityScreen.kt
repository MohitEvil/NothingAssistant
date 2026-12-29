package com.demon.nothingassistant.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demon.nothingassistant.agent.TaskTrail
import com.demon.nothingassistant.auto.ActivityStore
import com.demon.nothingassistant.data.Settings
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Recent tasks by day: how each one ended, how long it took, and every step with its time. */
@Composable
fun ActivityScreen(settings: Settings, palette: GlyphPalette, onRunAgain: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val mono = NFont.label
    val entries = remember(ActivityStore.version) { ActivityStore.all(ctx) }
    var open by remember { mutableStateOf<Long?>(null) }
    val clock = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Column(
        Modifier.fillMaxSize().glassBackdrop(palette).systemBarsPadding().padding(horizontal = 24.dp).verticalScroll(rememberScrollState())
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("NOTHING ASSISTANT", color = palette.muted, fontFamily = mono, fontSize = 11.sp, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Text("BACK", color = palette.muted, fontFamily = mono, fontSize = 11.sp, letterSpacing = 2.sp,
                modifier = Modifier.squish(onClick = onClose).padding(vertical = 8.dp, horizontal = 4.dp))
        }
        Spacer(Modifier.height(20.dp))
        DotText("ACTIVITY", palette.fg, palette.dim.copy(alpha = 0.45f), 5.dp)
        Spacer(Modifier.height(18.dp))
        Card(palette) {
            ToggleRow("Keep a record", "The last 40 tasks, stored on this phone only", settings.keepActivity, palette) { settings.setKeepActivity(it) }
        }

        if (entries.isEmpty()) {
            Spacer(Modifier.height(28.dp))
            Text("Nothing here yet. Tasks that work through other apps show up here with their steps.", color = palette.muted, fontSize = 14.sp, lineHeight = 21.sp)
        }

        val midnight = remember(entries) {
            Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        }
        val day = 86_400_000L
        listOf(
            "TODAY" to entries.filter { it.at >= midnight },
            "YESTERDAY" to entries.filter { it.at >= midnight - day && it.at < midnight },
            "EARLIER" to entries.filter { it.at < midnight - day }
        ).filter { it.second.isNotEmpty() }.forEach { (label, list) ->
            Spacer(Modifier.height(22.dp))
            SectionLabel(label, palette)
            Card(palette) {
                Column(Modifier.animateContentSize()) {
                    list.forEachIndexed { i, e ->
                        key(e.at) {
                            if (i > 0) Divider(palette)
                            EntryRow(e, clock.format(Date(e.at)), open == e.at, palette, { open = if (open == e.at) null else e.at }, onRunAgain)
                        }
                    }
                }
            }
        }

        if (entries.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text("CLEAR LIST", color = palette.muted, fontFamily = mono, fontSize = 11.sp, letterSpacing = 2.sp,
                modifier = Modifier.squish { ActivityStore.clear(ctx) }.padding(vertical = 8.dp))
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun EntryRow(e: ActivityStore.Entry, time: String, open: Boolean, p: GlyphPalette, onToggle: () -> Unit, onRunAgain: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    val mark = when (e.outcome) {
        ActivityStore.FAILED -> Mark.FAILED
        ActivityStore.STOPPED -> Mark.STOPPED
        ActivityStore.WAITING -> Mark.WAITING
        else -> Mark.DONE
    }
    val outcome = when (e.outcome) {
        ActivityStore.FAILED -> "failed"
        ActivityStore.STOPPED -> "stopped"
        ActivityStore.WAITING -> "waiting for you"
        else -> "done"
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 18.dp, vertical = 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusMark(mark, p)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.goal, color = p.fg, fontSize = 15.sp, maxLines = if (open) 6 else 1, overflow = TextOverflow.Ellipsis)
                Text("$time · $outcome · ${TaskTrail.span(e.ms)}", color = p.muted, fontSize = 12.sp)
            }
        }
        if (!open) return@Column
        val longest = e.steps.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
        Spacer(Modifier.height(10.dp))
        e.steps.forEach { s ->
            Column(Modifier.fillMaxWidth().padding(start = 28.dp, bottom = 9.dp)) {
                Row {
                    Text(s.text, color = p.fg.copy(alpha = 0.9f), fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(TaskTrail.span(s.ms), color = p.muted, fontFamily = NFont.label, fontSize = 11.sp)
                }
                Spacer(Modifier.height(4.dp))
                // How long this step took next to the slowest one.
                Box(
                    Modifier.fillMaxWidth((s.ms.toFloat() / longest).coerceIn(0.02f, 1f)).height(3.dp)
                        .clip(RoundedCornerShape(2.dp)).background(p.red.copy(alpha = 0.75f))
                )
            }
        }
        Row(Modifier.padding(start = 28.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // A goal with a blanked number cannot be run again as written.
            if (!e.goal.contains(Regex("\\[(?:code|card number|ID number|secret key|account number)]"))) Chip("RUN AGAIN", false, p) { onRunAgain(e.goal) }
            Chip("COPY", false, p) {
                clipboard.setText(AnnotatedString(e.goal + "\n" + e.steps.joinToString("\n") { "${it.text}  ${TaskTrail.span(it.ms)}" }))
            }
        }
    }
}
