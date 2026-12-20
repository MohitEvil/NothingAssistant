package com.demon.nothingassistant.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demon.nothingassistant.core.AssistantState
import com.demon.nothingassistant.core.LastAnswer
import com.demon.nothingassistant.core.UiState
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

private val ChipBlue = Color(0xFF35568A)
private val LinkBlue = Color(0xFF8FB4FF)

/** What the chat card is showing: what was asked, what came back, and whether it went wrong. */
private data class Held(val question: String, val body: String, val failed: Boolean, val answer: LastAnswer?)

/** Smoked glass: a dark (or pale) translucent body with a soft light rim. */
private fun Modifier.smoke(p: GlyphPalette, shape: Shape): Modifier = this
    .clip(shape)
    .background(if (p.isDark) Color(0xFF17171B).copy(alpha = 0.82f) else Color(0xFFF7F5F1).copy(alpha = 0.88f))
    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (p.isDark) 0.07f else 0.40f), Color.Transparent)))
    .border(0.8.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (p.isDark) 0.30f else 0.90f), Color.White.copy(alpha = 0.06f))), shape)

/** Long replies fade out softly at the top and bottom edge while they scroll. */
private fun Modifier.fadeEdges(edge: Dp = 16.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val f = edge.toPx() / size.height
        if (f.isFinite() && f < 0.5f) {
            drawRect(
                Brush.verticalGradient(0f to Color.Transparent, f to Color.Black, 1f - f to Color.Black, 1f to Color.Transparent),
                blendMode = BlendMode.DstIn
            )
        }
    }

enum class PIc { Mic, Send, Stop, Speaker, SpeakerOff, Copy, Retry, Up, Down, Check }

/** The small line icons of the chat window, drawn here so no icon library is needed. */
@Composable
fun PIcon(kind: PIc, color: Color, modifier: Modifier = Modifier, dp: Dp = 20.dp) {
    Canvas(modifier.size(dp)) {
        val u = size.minDimension / 24f
        val sw = 1.9f * u
        val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun pt(x: Float, y: Float) = Offset(x * u, y * u)
        fun speaker() {
            val p = Path().apply {
                moveTo(3.5f * u, 9.5f * u); lineTo(7.5f * u, 9.5f * u); lineTo(12f * u, 5.5f * u)
                lineTo(12f * u, 18.5f * u); lineTo(7.5f * u, 14.5f * u); lineTo(3.5f * u, 14.5f * u); close()
            }
            drawPath(p, color, style = st)
        }
        when (kind) {
            PIc.Mic -> {
                drawRoundRect(color, pt(9f, 3f), Size(6f * u, 11f * u), CornerRadius(3f * u), style = st)
                drawArc(color = color, startAngle = 0f, sweepAngle = 180f, useCenter = false, topLeft = pt(5f, 7f), size = Size(14f * u, 12f * u), style = st)
                drawLine(color, pt(12f, 19f), pt(12f, 22f), sw, StrokeCap.Round)
            }
            PIc.Send -> {
                drawLine(color, pt(12f, 19f), pt(12f, 6f), sw, StrokeCap.Round)
                val p = Path().apply { moveTo(6f * u, 11.5f * u); lineTo(12f * u, 5.5f * u); lineTo(18f * u, 11.5f * u) }
                drawPath(p, color, style = st)
            }
            PIc.Stop -> drawRoundRect(color, pt(6.5f, 6.5f), Size(11f * u, 11f * u), CornerRadius(2.5f * u))
            PIc.Speaker -> {
                speaker()
                drawArc(color = color, startAngle = -50f, sweepAngle = 100f, useCenter = false, topLeft = pt(8f, 8f), size = Size(8f * u, 8f * u), style = st)
                drawArc(color = color, startAngle = -50f, sweepAngle = 100f, useCenter = false, topLeft = pt(4.5f, 4.5f), size = Size(15f * u, 15f * u), style = st)
            }
            PIc.SpeakerOff -> {
                speaker()
                drawLine(color, pt(15.5f, 9.5f), pt(21f, 15f), sw, StrokeCap.Round)
                drawLine(color, pt(21f, 9.5f), pt(15.5f, 15f), sw, StrokeCap.Round)
            }
            PIc.Copy -> {
                drawRoundRect(color, pt(9f, 8f), Size(11f * u, 12.5f * u), CornerRadius(2.5f * u), style = st)
                val back = Path().apply {
                    moveTo(6f * u, 15.5f * u); lineTo(6f * u, 5.5f * u)
                    quadraticBezierTo(6f * u, 4f * u, 7.5f * u, 4f * u)
                    lineTo(15f * u, 4f * u); quadraticBezierTo(16.5f * u, 4f * u, 16.5f * u, 5.5f * u); lineTo(16.5f * u, 6f * u)
                }
                drawPath(back, color, style = st)
            }
            PIc.Retry -> {
                drawArc(color = color, startAngle = -50f, sweepAngle = 290f, useCenter = false, topLeft = pt(5f, 5f), size = Size(14f * u, 14f * u), style = st)
                val head = Path().apply { moveTo(16.5f * u, 2.8f * u); lineTo(15.8f * u, 6.2f * u); lineTo(19.2f * u, 7f * u) }
                drawPath(head, color, style = st)
            }
            PIc.Up, PIc.Down -> {
                val flip = kind == PIc.Down
                val draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
                    val hand = Path().apply {
                        moveTo(8f * u, 11f * u); lineTo(12f * u, 3.5f * u)
                        cubicTo(14f * u, 3f * u, 15.2f * u, 5f * u, 14.2f * u, 8f * u)
                        lineTo(19.5f * u, 8f * u)
                        cubicTo(21f * u, 8f * u, 22f * u, 9.2f * u, 21.6f * u, 10.6f * u)
                        lineTo(20.2f * u, 18.6f * u)
                        cubicTo(20f * u, 19.8f * u, 19f * u, 20.5f * u, 18f * u, 20.5f * u)
                        lineTo(8f * u, 20.5f * u); close()
                    }
                    drawPath(hand, color, style = st)
                    drawRoundRect(color, pt(3f, 11f), Size(5f * u, 9.5f * u), CornerRadius(1.2f * u), style = st)
                }
                if (flip) scale(1f, -1f, pivot = Offset(size.width / 2f, size.height / 2f)) { draw() } else draw()
            }
            PIc.Check -> {
                val p = Path().apply { moveTo(5f * u, 12.5f * u); lineTo(10f * u, 17.5f * u); lineTo(19f * u, 7f * u) }
                drawPath(p, color, style = st)
            }
        }
    }
}

/** A ring of dots that chases round: the "Thinking" spinner. */
@Composable
fun DotSpinner(color: Color, modifier: Modifier = Modifier, dp: Dp = 18.dp) {
    val tr = rememberInfiniteTransition(label = "spin")
    val t by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "t")
    Canvas(modifier.size(dp)) {
        val n = 10
        val r = size.minDimension / 2f
        val dot = r * 0.17f
        for (i in 0 until n) {
            val a = (i.toFloat() / n) * 6.2831855f - 1.5707964f
            val k = (((t * n) - i) % n + n) % n / n
            val al = 1f - k * 0.85f
            drawCircle(color.copy(alpha = al), dot * (0.7f + 0.3f * al), Offset(r + (r - dot) * kotlin.math.cos(a), r + (r - dot) * kotlin.math.sin(a)))
        }
    }
}


/** A bright arc that travels round the pill's edge while the assistant listens or works. [level] (0..1) makes it brighter with your voice. */
private fun Modifier.aura(active: Boolean, color: Color, level: Float = 0f): Modifier = composed {
    val tr = rememberInfiniteTransition(label = "aura")
    val phase by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "ph")
    val on by animateFloatAsState(if (active) 1f else 0f, tween(320), label = "auraOn")
    drawWithContent {
        drawContent()
        if (on > 0.01f) {
            val n = 24
            val head = phase
            val colors = List(n + 1) { i ->
                val x = (i % n) / n.toFloat()
                val d0 = abs(x - head)
                val d = min(d0, 1f - d0)
                val al = (1f - d * 4.2f).coerceIn(0.10f, 1f) * (0.65f + 0.35f * level.coerceIn(0f, 1f))
                color.copy(alpha = al * on)
            }
            val sw = 2.2.dp.toPx()
            val brush = Brush.sweepGradient(colors, center = Offset(size.width / 2f, size.height / 2f))
            drawRoundRect(brush, topLeft = Offset(sw / 2f, sw / 2f), size = Size(size.width - sw, size.height - sw), cornerRadius = CornerRadius(size.height / 2f), style = Stroke(sw))
        }
    }
}

/** Slides up a little and fades in, once, whenever [key] changes. */
private fun Modifier.reveal(key: Any?): Modifier = composed {
    val a = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { a.animateTo(1f, tween(420)) }
    graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 22.dp.toPx() }
}

/** Pops in with a spring after [delayMs]. */
private fun Modifier.popIn(delayMs: Int): Modifier = composed {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(delayMs.toLong()); a.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)) }
    graphicsLayer { val s = 0.5f + 0.5f * a.value; scaleX = s; scaleY = s; alpha = a.value.coerceIn(0f, 1f) }
}

/** Voice bars that dance with the level of your voice. */
@Composable
private fun WaveBars(level: Float, color: Color, modifier: Modifier = Modifier) {
    val tr = rememberInfiniteTransition(label = "bars")
    val t by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "bt")
    Canvas(modifier.size(width = 30.dp, height = 22.dp)) {
        val n = 5
        val gap = size.width / n
        val bw = gap * 0.5f
        for (i in 0 until n) {
            val wob = abs(sin((t * 6.2831855f) + i * 1.3f))
            val h = size.height * (0.22f + 0.78f * (0.18f + 0.82f * level.coerceIn(0f, 1f)) * (0.35f + 0.65f * wob))
            val x = gap * i + gap / 2f
            drawLine(color.copy(alpha = 0.9f), Offset(x, (size.height - h) / 2f), Offset(x, (size.height + h) / 2f), bw, StrokeCap.Round)
        }
    }
}

/** Text with a light that sweeps across it: the "Thinking" label. */
@Composable
private fun ShimmerLabel(text: String, color: Color, modifier: Modifier = Modifier) {
    val tr = rememberInfiniteTransition(label = "shim")
    val x by tr.animateFloat(-200f, 600f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "sx")
    val brush = Brush.linearGradient(
        listOf(color.copy(alpha = 0.45f), color.copy(alpha = 1f), color.copy(alpha = 0.45f)),
        start = Offset(x - 120f, 0f), end = Offset(x + 120f, 0f)
    )
    BasicText(text, modifier, style = TextStyle(brush = brush, fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A tick that draws itself. */
@Composable
private fun AnimatedCheck(color: Color, modifier: Modifier = Modifier) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(480)) }
    Canvas(modifier.size(22.dp)) {
        val u = size.minDimension / 24f
        val path = Path().apply { moveTo(5f * u, 12.5f * u); lineTo(10f * u, 17.5f * u); lineTo(19f * u, 7f * u) }
        val pm = PathMeasure()
        pm.setPath(path, false)
        val seg = Path()
        pm.getSegment(0f, pm.length * a.value, seg, true)
        drawCircle(color.copy(alpha = 0.12f * a.value), radius = size.minDimension / 2f)
        drawPath(seg, color, style = Stroke(2.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun Round(dp: Dp, bg: Color, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier.size(dp).clip(CircleShape).background(bg).squish(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

/**
 * The small chat window: a smoked-glass card (what you asked, the answer, the action row) above one rounded input pill.
 * The pill is the input, the listening indicator and the "Thinking" / "Working" indicator in one place.
 */
@Composable
fun ChatPanel(
    ui: UiState,
    amplitude: FloatState,
    palette: GlyphPalette,
    answer: LastAnswer?,
    history: Boolean,
    onTapLine: () -> Unit,
    onConfirm: () -> Unit,
    onDismissConfirm: () -> Unit,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    onSubmit: (String) -> Unit,
    onMic: () -> Unit,
    onStop: () -> Unit,
    onSilence: () -> Unit,
    onReplay: () -> Unit,
    onTyping: () -> Unit
) {
    val st = ui.state
    val working = st == AssistantState.THINKING || st == AssistantState.EXECUTING
    val hearing = st == AssistantState.LISTENING || st == AssistantState.RECOGNIZING
    val speaking = st == AssistantState.SPEAKING
    val pending = ui.pending
    val p = palette
    val glassShape = RoundedCornerShape(28.dp)
    val pillShape = RoundedCornerShape(26.dp)
    val soft = if (p.isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.07f)

    // What the card shows right now.
    val live: Held? = when {
        speaking && ui.reply.isNotBlank() -> Held(ui.transcript, ui.reply, false, answer)
        st == AssistantState.SUCCESS -> Held(ui.transcript, ui.status, false, null)
        st == AssistantState.FAILURE -> Held(ui.transcript, ui.status, true, null)
        st == AssistantState.EXECUTING -> Held(ui.transcript, ui.status, false, null)
        st == AssistantState.THINKING && ui.transcript.isNotBlank() -> Held(ui.transcript, "", false, null)
        else -> null
    }
    var held by remember { mutableStateOf<Held?>(null) }
    LaunchedEffect(live) {
        if (live != null && live.body.isNotBlank() && st != AssistantState.EXECUTING) held = live
    }
    val shown: Held? = live ?: if (history && !working) held else null
    var keep by remember { mutableStateOf<Held?>(null) }
    SideEffect { if (shown != null) keep = shown }
    val card = shown ?: keep
    val cardVisible = pending != null || shown != null

    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }

    var text by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    fun submit() {
        val t = text.trim()
        if (t.isEmpty()) return
        text = ""
        focus.clearFocus()
        onSubmit(t)
    }

    val scrim by animateFloatAsState(if (appeared) 0.16f else 0f, tween(280), label = "scrim")
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrim))
            .tap(onClose)
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .fillMaxWidth()
                .tap {} // taps inside the window must not dismiss it
        ) {
            // ---- the chat card ----
            AnimatedVisibility(
                visible = cardVisible,
                enter = fadeIn(tween(220)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { it / 3 } + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { it / 4 } + shrinkVertically(tween(200))
            ) {
                Column {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .smoke(p, glassShape)
                            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
                            .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 14.dp)
                    ) {
                        // grab handle: drag it down to close
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(24.dp)
                                .pointerInput(Unit) {
                                    var dy = 0f
                                    detectVerticalDragGestures(
                                        onDragStart = { dy = 0f },
                                        onDragEnd = { if (dy > 50f) onClose() },
                                        onVerticalDrag = { _, d -> dy += d }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(Modifier.width(34.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.fg.copy(alpha = 0.28f)))
                            Text(
                                "OPEN APP",
                                color = p.muted,
                                fontFamily = NFont.label,
                                fontSize = 9.sp,
                                letterSpacing = 1.5.sp,
                                modifier = Modifier.align(Alignment.CenterEnd).clickable(onClick = onExpand).padding(vertical = 4.dp, horizontal = 2.dp)
                            )
                        }
                        Spacer(Modifier.height(6.dp))

                        if (pending != null) {
                            ConfirmContent(pending = pending, micOpen = ui.micOpen, palette = p, onConfirm = onConfirm, onDismiss = onDismissConfirm)
                        } else if (card != null) {
                            // what you asked
                            if (card.question.isNotBlank()) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        card.question,
                                        color = if (p.isDark) Color.White.copy(alpha = 0.95f) else Color(0xFF10253F),
                                        fontSize = 16.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .popIn(0)
                                            .widthIn(max = 280.dp)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(if (p.isDark) ChipBlue.copy(alpha = 0.78f) else Color(0xFFD3E2FA))
                                            .padding(horizontal = 16.dp, vertical = 9.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Round(40.dp, soft, Modifier.popIn(90), onClick = onSilence) {
                                        PIcon(if (speaking) PIc.Speaker else PIc.SpeakerOff, p.fg.copy(alpha = if (speaking) 0.9f else 0.55f), dp = 20.dp)
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                            }

                            // the answer
                            val body = card.body
                            if (body.isNotBlank()) Column(Modifier.reveal(body)) {
                                val listed = card.answer?.takeIf { it.title != null && it.sources.isNotEmpty() }
                                if (st == AssistantState.EXECUTING && live != null) {
                                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        DotSpinner(p.fg.copy(alpha = 0.8f), dp = 16.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Text(body.trimEnd('…', '.', ' ') + "…", color = p.fg.copy(alpha = 0.92f), fontSize = 16.sp)
                                    }
                                } else if (listed != null) {
                                    Text(listed.title ?: "", color = p.muted, fontFamily = NFont.label, fontSize = 10.sp, letterSpacing = 2.sp)
                                    Spacer(Modifier.height(4.dp))
                                    StoryList(listed.sources, p, maxHeight = 300.dp)
                                } else if (!card.failed && ReplyBlocks.worthReading(body)) {
                                    ReadingView(body, p, modifier = Modifier.fadeEdges(), maxHeight = 300.dp)
                                    val src = card.answer?.sources.orEmpty()
                                    if (src.isNotEmpty()) {
                                        Spacer(Modifier.height(8.dp))
                                        Text("FROM " + src.take(3).joinToString(" · ") { it.domain.removePrefix("www.").uppercase() }, color = p.muted, fontFamily = NFont.label, fontSize = 9.sp, letterSpacing = 1.5.sp, maxLines = 1)
                                    }
                                } else {
                                    Row(verticalAlignment = Alignment.Top) {
                                        if (st == AssistantState.SUCCESS && live != null && !card.failed) {
                                            AnimatedCheck(p.fg.copy(alpha = 0.92f), Modifier.padding(top = 1.dp))
                                            Spacer(Modifier.width(10.dp))
                                        }
                                        Column(Modifier.weight(1f).heightIn(max = 260.dp).fadeEdges(10.dp).verticalScroll(rememberScrollState())) {
                                            TypeText(body, color = p.fg.copy(alpha = 0.94f), fontSize = 16.sp, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth(), lineHeight = 23.sp)
                                        }
                                    }
                                }
                                if (card.failed) {
                                    var why by remember { mutableStateOf(false) }
                                    Spacer(Modifier.height(14.dp))
                                    Text("Why?", color = LinkBlue, fontSize = 15.sp, modifier = Modifier.clickable { why = !why }.padding(vertical = 2.dp))
                                    AnimatedVisibility(visible = why, enter = fadeIn(tween(200)) + expandVertically(), exit = fadeOut(tween(120)) + shrinkVertically()) {
                                        Text(
                                            "I couldn’t turn that into something I can do or answer on this phone. Try different words, or turn on AI in Settings for open-ended requests.",
                                            color = p.muted,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp,
                                            modifier = Modifier.padding(top = 6.dp)
                                        )
                                    }
                                }
                            }

                            // actions
                            val canAct = body.isNotBlank() && !(st == AssistantState.EXECUTING && live != null)
                            if (canAct) {
                                val clip = LocalClipboardManager.current
                                var copied by remember(body) { mutableStateOf(false) }
                                var vote by remember(body) { mutableStateOf(0) }
                                LaunchedEffect(copied) { if (copied) { delay(1400); copied = false } }
                                Spacer(Modifier.height(14.dp))
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Round(40.dp, soft, Modifier.popIn(0), onClick = onReplay) { PIcon(PIc.Speaker, p.fg.copy(alpha = 0.8f), dp = 20.dp) }
                                    Spacer(Modifier.width(8.dp))
                                    Round(40.dp, soft, Modifier.popIn(60), onClick = { clip.setText(AnnotatedString(body)); copied = true }) {
                                        PIcon(if (copied) PIc.Check else PIc.Copy, p.fg.copy(alpha = 0.8f), dp = 20.dp)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Round(40.dp, soft, Modifier.popIn(120), onClick = { if (card.question.isNotBlank()) onSubmit(card.question) }) { PIcon(PIc.Retry, p.fg.copy(alpha = 0.8f), dp = 20.dp) }
                                    Spacer(Modifier.weight(1f))
                                    Round(40.dp, if (vote == 1) p.fg.copy(alpha = 0.22f) else soft, Modifier.popIn(180), onClick = { vote = if (vote == 1) 0 else 1 }) {
                                        PIcon(PIc.Up, p.fg.copy(alpha = if (vote == 1) 1f else 0.8f), dp = 20.dp)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Round(40.dp, if (vote == -1) p.fg.copy(alpha = 0.22f) else soft, Modifier.popIn(240), onClick = { vote = if (vote == -1) 0 else -1 }) {
                                        PIcon(PIc.Down, p.fg.copy(alpha = if (vote == -1) 1f else 0.8f), dp = 20.dp)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }

            // ---- the input pill ----
            AnimatedVisibility(
                visible = appeared,
                enter = fadeIn(tween(200)) + slideInVertically(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)) { it }
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // mic
                    val amp by animateFloatAsState(if (hearing) amplitude.floatValue.coerceIn(0f, 1f) else 0f, tween(90), label = "amp")
                    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                        if (hearing) Box(
                            Modifier.size(52.dp).graphicsLayer { val s = 1f + amp * 0.28f; scaleX = s; scaleY = s; alpha = 0.55f }.clip(CircleShape).background(p.red.copy(alpha = 0.55f))
                        )
                        Round(
                            52.dp,
                            if (hearing) p.red else if (p.isDark) Color(0xFF26262B).copy(alpha = 0.92f) else Color(0xFFE9E6E0),
                            onClick = { if (hearing) onTapLine() else onMic() }
                        ) { PIcon(PIc.Mic, if (hearing) Color.White else p.fg.copy(alpha = 0.9f), dp = 22.dp) }
                    }
                    Spacer(Modifier.width(8.dp))

                    Box(
                        Modifier
                            .weight(1f)
                            .height(52.dp)
                            .smoke(p, pillShape)
                            .aura(working || hearing, if (hearing) p.red else p.fg, amp)
                            .animateContentSize(spring(stiffness = Spring.StiffnessMedium)),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        val mode = if (working) 1 else if (hearing) 2 else 0
                        Crossfade(targetState = mode, animationSpec = tween(180), label = "pill") { m ->
                            when (m) {
                                1 -> Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                    DotSpinner(p.fg.copy(alpha = 0.9f), dp = 20.dp)
                                    Spacer(Modifier.width(12.dp))
                                    val label = if (st == AssistantState.THINKING) "Thinking" else ui.status.trimEnd('…', '.', ' ').ifBlank { "Working" }
                                    AnimatedContent(
                                        targetState = label,
                                        transitionSpec = { (slideInVertically(tween(220)) { it / 2 } + fadeIn(tween(220))) togetherWith (slideOutVertically(tween(160)) { -it / 2 } + fadeOut(tween(120))) },
                                        label = "status"
                                    ) { t -> ShimmerLabel(t, p.fg) }
                                }
                                2 -> Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val heard = st == AssistantState.RECOGNIZING && ui.transcript.isNotBlank()
                                    WaveBars(amp, p.red)
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        if (heard) ui.transcript else "Listening",
                                        color = p.fg.copy(alpha = if (heard) 0.95f else 0.7f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                                else -> Box(Modifier.fillMaxSize().padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
                                    if (text.isEmpty()) Text("Ask anything…", color = p.muted, fontFamily = NFont.body, fontSize = 16.sp)
                                    BasicTextField(
                                        value = text,
                                        onValueChange = { text = it },
                                        singleLine = true,
                                        textStyle = TextStyle(color = p.fg, fontSize = 16.sp, fontFamily = NFont.body),
                                        cursorBrush = SolidColor(p.fg),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, capitalization = KeyboardCapitalization.Sentences),
                                        keyboardActions = KeyboardActions(onSend = { submit() }),
                                        modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onTyping() }
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))

                    // send / stop
                    val canSend = text.isNotBlank()
                    val active = working || hearing
                    Round(
                        52.dp,
                        if (active) (if (p.isDark) Color(0xFF26262B).copy(alpha = 0.92f) else Color(0xFFE9E6E0)) else if (canSend) p.fg.copy(alpha = 0.92f) else if (p.isDark) Color(0xFF26262B).copy(alpha = 0.92f) else Color(0xFFE9E6E0),
                        onClick = { if (active) onStop() else if (canSend) submit() }
                    ) {
                        Crossfade(targetState = active, animationSpec = tween(140), label = "sendstop") { a ->
                            if (a) PIcon(PIc.Stop, p.fg.copy(alpha = 0.9f), dp = 22.dp)
                            else PIcon(PIc.Send, if (canSend) p.bg else p.fg.copy(alpha = 0.5f), dp = 22.dp)
                        }
                    }
                }
            }
        }
    }
}
