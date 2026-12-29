package com.demon.nothingassistant.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import com.demon.nothingassistant.core.LastAnswer
import com.demon.nothingassistant.core.UiState

/**
 * The small assistant window over whatever app you were in: a glass chat card and one input pill
 * (see [ChatPanel]). Tap outside, drag the handle down, or press back to dismiss.
 */
@Composable
fun PanelScreen(
    ui: UiState,
    amplitude: FloatState,
    palette: GlyphPalette,
    perf: PerfMode,
    onTapLine: () -> Unit,
    onConfirm: () -> Unit,
    onDismissConfirm: () -> Unit,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    answer: LastAnswer? = null,
    history: Boolean = false,
    onSubmit: (String) -> Unit = {},
    onMic: () -> Unit = {},
    onStop: () -> Unit = {},
    onSilence: () -> Unit = {},
    onReplay: () -> Unit = {},
    onTyping: () -> Unit = {},
    trail: com.demon.nothingassistant.agent.TaskTrail? = null,
    showMe: Boolean = false,
    onShowMe: (Boolean) -> Unit = {},
    onInsert: (String) -> Unit = {}
) {
    ChatPanel(
        ui = ui,
        amplitude = amplitude,
        palette = palette,
        answer = answer,
        history = history,
        onTapLine = onTapLine,
        onConfirm = onConfirm,
        onDismissConfirm = onDismissConfirm,
        onExpand = onExpand,
        onClose = onClose,
        onSubmit = onSubmit,
        onMic = onMic,
        onStop = onStop,
        onSilence = onSilence,
        onReplay = onReplay,
        onTyping = onTyping,
        trail = trail,
        showMe = showMe,
        onShowMe = onShowMe,
        onInsert = onInsert
    )
}
