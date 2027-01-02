package com.demon.nothingassistant.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.compose.runtime.mutableFloatStateOf
import androidx.core.content.ContextCompat
import com.demon.nothingassistant.MainActivity
import com.demon.nothingassistant.PanelActivity
import com.demon.nothingassistant.action.ActionEngine
import com.demon.nothingassistant.action.ActionResult
import com.demon.nothingassistant.action.ContactLookup
import com.demon.nothingassistant.ai.Brain
import com.demon.nothingassistant.ai.SmallTalk
import com.demon.nothingassistant.ai.Turn
import com.demon.nothingassistant.audio.SpeechEngine
import com.demon.nothingassistant.audio.NeuralVoice
import com.demon.nothingassistant.audio.VoiceCatalog
import com.demon.nothingassistant.audio.VoiceHub
import com.demon.nothingassistant.data.Settings
import com.demon.nothingassistant.debug.AppLog
import com.demon.nothingassistant.feedback.HapticController
import com.demon.nothingassistant.intent.Affirmation
import com.demon.nothingassistant.intent.Command
import com.demon.nothingassistant.intent.Habits
import com.demon.nothingassistant.intent.IntentEngine
import com.demon.nothingassistant.intent.Wrapup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single source of truth for assistant state.
 *
 * IDLE -> LISTENING -> RECOGNIZING -> THINKING -> one of:
 *   EXECUTING -> SUCCESS | FAILURE                      (phone command)
 *   CONFIRMING (spoken question, listens for yes/no)    (needs a yes first)
 *   SPEAKING (answer) -> LISTENING again for a follow-up (conversation)
 */
class AssistantController(private val context: Context, val settings: Settings) {

    private enum class Mode { COMMAND, FOLLOWUP, CONFIRM }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val haptics = HapticController(context, settings)
    val actions = ActionEngine(context)
        .also { it.musicApp = { settings.musicApp }; it.videoApp = { settings.videoApp }; it.brainProvider = { brain }; it.visionProvider = { settings.aiVision } }
    /** Offline neural voice, with the device voice as a fallback. Also used by the Voice settings screen. */
    val voice = VoiceHub(context, settings)
    private val brain = Brain(settings).also { it.genderProvider = { voice.gender() } }
    private val planner = com.demon.nothingassistant.agent.Planner(context, brain).also { it.vision = { settings.aiVision } }

    // ---- Live mode: a hands-free spoken conversation that keeps listening after every answer ----
    class LiveLine(val user: Boolean, val text: String)
    val liveLog = androidx.compose.runtime.mutableStateListOf<LiveLine>()
    private val liveOn = androidx.compose.runtime.mutableStateOf(false)
    private val livePause = androidx.compose.runtime.mutableStateOf(false)
    val live: Boolean get() = liveOn.value
    val livePaused: Boolean get() = livePause.value
    private var liveFails = 0

    private fun liveAdd(user: Boolean, text: String) {
        val t = text.trim()
        if (!liveOn.value || t.isEmpty()) return
        val last = liveLog.lastOrNull()
        if (last != null && last.user == user && last.text == t) return
        liveLog.add(LiveLine(user, t))
        while (liveLog.size > 80) liveLog.removeAt(0)
    }

    fun startLive() {
        if (!hasMicPermission()) return
        liveOn.value = true; livePause.value = false; liveFails = 0; liveLog.clear()
        inSession = true
        beginListening(Mode.FOLLOWUP)
    }

    fun stopLive() {
        liveOn.value = false; livePause.value = false
        cancel()
    }

    fun liveResume() {
        if (!liveOn.value || !hasMicPermission()) return
        livePause.value = false; liveFails = 0; inSession = true
        beginListening(Mode.FOLLOWUP)
    }

    fun livePauseNow() {
        if (!liveOn.value) return
        livePause.value = true
        cancel()
    }

    /** Text typed in Live mode goes through exactly the same brain as speech. */
    fun liveSend(text: String) {
        val t = text.trim()
        if (t.isEmpty() || !liveOn.value) return
        silenceInput()
        livePause.value = false; inSession = true
        process(t)
    }

    /** True while the window stays open between tasks (the "stay open" setting). */
    private var inSession = false
    private var sessionBlank = 0

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    /**
     * Smoothed microphone level, 0..1. Kept as Compose state that is only read while drawing,
     * so updating it redraws the glyph without recomposing any layout.
     */
    val amplitude = mutableFloatStateOf(0f)

    /** The last spoken answer, shown under the glyph with copy / share / follow-up actions until the next request. */
    val lastAnswer = androidx.compose.runtime.mutableStateOf<LastAnswer?>(null)

    private var workJob: Job? = null
    private var resetJob: Job? = null
    private var panelHidden = false
    private var panelHideJob: Job? = null
    private var speakJob: Job? = null

    /** Bumped whenever a new flow starts, so late callbacks from an older flow are ignored. */
    private var flow = 0
    private var mode = Mode.COMMAND
    private var micActive = false
    private var retried = false
    private var lastRmsAt = 0L
    private var engineRetries = 0
    private var lastActive = 0L
    /** True right after "anything else?", so a bare yes / no / stop is read as an answer to it. */
    private var awaitingMore = false

    /** Saved on the phone: survives restarts, so follow-ups keep their context. */
    private val history = com.demon.nothingassistant.ai.ChatHistory(context)
    /** The steps of the task in hand, shown on the floating card and in the small window. */
    val trail = com.demon.nothingassistant.agent.TaskTrail { SystemClock.uptimeMillis() }
    private var confirmJob: kotlinx.coroutines.Job? = null
    private var confirmTries = 0

    private val speech: SpeechEngine = SpeechEngine(context, object : SpeechEngine.Listener {
        override fun onPartial(text: String) {
            if (!micActive) return
            if (mode == Mode.CONFIRM) {
                _ui.update { it.copy(transcript = text) }
            } else {
                transition(AssistantState.RECOGNIZING, "Processing your speech…", text, micOpen = true)
            }
        }

        override fun onFinal(text: String) {
            if (!micActive) return
            micActive = false
            amplitude.floatValue = 0f
            when (mode) {
                Mode.COMMAND -> if (text.isBlank()) noMatch() else heard(text)
                Mode.FOLLOWUP -> if (text.isBlank()) { noteSilentWindow(); if (inSession && sessionBlank++ < 1) beginListening(Mode.FOLLOWUP) else endQuiet() } else { sessionBlank = 0; heard(text) }
                Mode.CONFIRM -> if (text.isBlank() && relistenConfirm()) Unit else handleConfirmAnswer(text)
            }
        }

        override fun onRms(db: Float) {
            if (!micActive || _ui.value.state != AssistantState.LISTENING) return
            val now = SystemClock.uptimeMillis()
            if (now - lastRmsAt < 60) return // ~16 updates per second is plenty
            lastRmsAt = now
            val level = ((db + 2f) / 12f).coerceIn(0f, 1f)
            amplitude.floatValue = amplitude.floatValue * 0.55f + level * 0.45f
        }

        override fun onError(code: Int) {
            if (!micActive) return
            // The recognition service dropped (client error, too many requests, server disconnected).
            // Rebuild the recognizer and try again quietly, up to twice.
            if ((code == 5 || code == 10 || code == 11) && engineRetries < 2) {
                engineRetries++
                val token = flow
                speech.release()
                scope.launch {
                    delay(400)
                    if (micActive && token == flow) speech.start(settings.language, settings.preferOffline, settings.asrEngine)
                }
                return
            }
            micActive = false
            amplitude.floatValue = 0f
            val silent = code == 6 || code == 7 // SPEECH_TIMEOUT, NO_MATCH
            when (mode) {
                Mode.COMMAND -> if (silent) noMatch() else fail(errorMessage(code))
                Mode.FOLLOWUP -> if (silent) { noteSilentWindow(); if (inSession && sessionBlank++ < 1) beginListening(Mode.FOLLOWUP) else endQuiet() } else fail(errorMessage(code))
                Mode.CONFIRM -> {
                    val pending = _ui.value.pending
                    if (silent && pending != null) { if (!relistenConfirm()) decline(pending) } else fail(errorMessage(code))
                }
            }
        }
    })

    private fun errorMessage(code: Int) = when (code) {
        8 -> "The recognizer is busy. Try again in a moment."
        9 -> "Microphone permission needed."
        1, 2, 4 -> "Speech recognition needs internet right now. Try again online."
        5, 10, 11 -> "The speech service dropped. Tap the glyph to try again."
        12, 13 -> "Google could not use that language here. Pick another in Voice settings, or download it for offline use."
        SpeechEngine.ERROR_UNAVAILABLE -> "No speech recognition service found on this phone. Download an on-device speech model in Voice settings."
        SpeechEngine.ERROR_NOMODEL -> "I can't find a speech recogniser on this phone. Open Voice settings: I'll walk you through installing Google's, or you can download my offline one."
        SpeechEngine.ERROR_ENGINE -> "The on-device speech engine couldn't start. Try another engine in Voice settings."
        else -> "Speech error ($code). Tap to try again."
    }

    // ---- Public controls ----

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Tap on the glyph: start from rest, finish speaking, interrupt the answer, or answer a question. */
    fun onGlyphTap() {
        when (_ui.value.state) {
            AssistantState.IDLE, AssistantState.SUCCESS, AssistantState.FAILURE -> startListening()
            AssistantState.LISTENING, AssistantState.RECOGNIZING -> speech.stopListening()
            AssistantState.SPEAKING -> beginListening(Mode.FOLLOWUP) // barge-in: stop talking, listen
            AssistantState.CONFIRMING ->
                if (micActive) speech.stopListening() else beginListening(Mode.CONFIRM)
            else -> Unit
        }
    }

    /** The person spoke over the assistant's voice: stop talking and listen. */
    fun bargeIn() {
        when (_ui.value.state) {
            AssistantState.SPEAKING -> beginListening(Mode.FOLLOWUP)
            AssistantState.SUCCESS, AssistantState.FAILURE -> beginListening(Mode.COMMAND)
            AssistantState.CONFIRMING -> if (!micActive) beginListening(Mode.CONFIRM)
            else -> Unit
        }
    }

    /** Starts a new request. The recent conversation is kept for two minutes so follow-ups still make sense. */
    fun startListening() {
        beginListening(Mode.COMMAND)
    }

    /** A request typed or tapped instead of spoken (suggestion chips, follow-up buttons, the text box). */
    fun submitText(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        haptics.veryLightTap()
        stopEverything()
        lastInputTyped = true
        runCatching { brain.warmUp() }
        process(t)
    }

    /** Stops the voice right now without touching the rest of the conversation. */
    fun silenceVoice() { voice.stop() }

    /** Says the last answer again. */
    fun repeatLast() {
        val a = lastAnswer.value ?: return
        stopEverything()
        pendingSources = a.sources; pendingQuery = a.query; pendingTitle = a.title
        respond(a.question, a.answer)
    }

    /** Cancel from any state; always releases the microphone and silences the voice. */
    /** The blob was tapped: stop the task right now and stay out of the way. Nothing reopens afterwards. */
    fun interruptTask() {
        scope.launch {
            flow++
            workJob?.cancel()
            speakJob?.cancel()
            voice.stop()
            com.demon.nothingassistant.service.TaskBlob.hide()
            com.demon.nothingassistant.service.WindowAnchor.release()
            haptics.cancel()
            com.demon.nothingassistant.audio.Cue.closing()
            transition(AssistantState.IDLE, "", "")
        }
    }

    /** The task being held while the user says something about it. Silence puts it back; "forget it" drops it; anything else replaces it. */
    @Volatile private var heldTask: String? = null

    /** Pressed and held the blob: pause the job and listen. Saying nothing carries on; saying "forget it", "drop it" or "don't do this" ends it; saying something else does that instead. */
    fun holdTask() {
        scope.launch {
            val t = _ui.value.transcript
            if (t.isBlank()) { interruptTask(); return@launch }
            heldTask = t
            heldJob = actions.jobs.busy
            flow++
            workJob?.cancel()
            speakJob?.cancel()
            voice.stop()
            com.demon.nothingassistant.service.TaskBlob.hide()
            haptics.lightTap()
            kotlinx.coroutines.delay(200)
            if (!MainActivity.resumed && !PanelActivity.visible) {
                com.demon.nothingassistant.service.WindowAnchor.hold(context, 30_000L)
                PanelActivity.show(context)
                var waited = 0
                while (!PanelActivity.visible && waited < 2200) { kotlinx.coroutines.delay(40); waited += 40 }
            }
            beginListening(Mode.COMMAND)
        }
    }

    /** Whether the held task was a screen job, which carries on from where it was instead of starting over. */
    @Volatile private var heldJob = false

    private fun resumeHeld() {
        val t = heldTask ?: return
        heldTask = null
        if (heldJob && actions.jobs.resumable) runJob("[resume]", t) else runCommand(t)
    }

    private fun runJob(goal: String, said: String) {
        workJob?.cancel()
        flow++
        lastActive = SystemClock.uptimeMillis()
        workJob = scope.launch { execute(Command.Task(goal), said) }
    }

    /** The answer to a question the job asked, "continue", or "I've logged in". */
    private fun jobReply(raw: String): Boolean {
        val jobs = actions.jobs
        if (!jobs.resumable) return false
        val t = raw.trim().trimEnd('.', '!', '?')
        if (jobs.asking) {
            if (com.demon.nothingassistant.agent.JobTalk.stops(t)) { jobs.drop(); success("Okay, I've dropped it.", raw); return true }
            // A whole new command is a new command, not the answer.
            val c = IntentEngine.parse(t)
            val command = t.split(Regex("\\s+")).size >= 2 && c !is Command.Unknown && c !is Command.Question && c !is Command.OpenApp
            if (!command) { runJob("[resume] answer: $t", raw); return true }
            jobs.drop()
            return false
        }
        if (com.demon.nothingassistant.agent.JobTalk.continues(t) || (jobs.handedOver && com.demon.nothingassistant.agent.JobTalk.finishedMyPart(t))) {
            runJob("[resume]", raw)
            return true
        }
        // "You can see it right there, it's called …": advice on the job that just stalled.
        if (com.demon.nothingassistant.intent.TaskHint.matches(t)) {
            runJob("[resume] also: $t", raw)
            return true
        }
        return false
    }

    /** The last command that failed, and when: advice said right after it belongs to it. */
    @Volatile private var lastFailed: Pair<String, Long>? = null

    private fun hintReply(raw: String): Boolean {
        val (what, at) = lastFailed ?: return false
        if (SystemClock.uptimeMillis() - at > 120_000L || !brain.configured() || !com.demon.nothingassistant.intent.TaskHint.matches(raw)) return false
        lastFailed = null
        runJob("$what. The user adds: ${raw.trim()}", raw)
        return true
    }

    /** A question from the job: say it, then listen for the answer. */
    private fun askUser(question: String, said: String) {
        val token = ++flow
        transition(AssistantState.SPEAKING, "", said, reply = question)
        haptics.lightTap()
        say(question) { if (token == flow && hasMicPermission()) continueSession() }
    }

    fun cancel() {
        stopEverything()
        if (_ui.value.state != AssistantState.IDLE) haptics.cancel()
        transition(AssistantState.IDLE, "", "")
    }

    /** Called when the screen goes away: stop the mic and any spoken answer, keep finished results. */
    fun onUiHidden() {
        when (_ui.value.state) {
            AssistantState.LISTENING, AssistantState.RECOGNIZING, AssistantState.THINKING,
            AssistantState.SPEAKING, AssistantState.CONFIRMING -> {
                stopEverything()
                speech.release()
                transition(AssistantState.IDLE, "", "")
            }
            else -> Unit
        }
    }

    /** "Continue" button on the confirmation card. */
    fun confirmPending() {
        val pending = _ui.value.pending ?: return
        silenceInput()
        runPending(pending)
    }

    /** "Cancel" button on the confirmation card. */
    fun dismissPending() {
        val pending = _ui.value.pending
        silenceInput()
        if (pending != null) decline(pending) else cancel()
    }

    /** Used by the Test buttons in Settings: asks the AI one thing and returns its answer or the error. */
    suspend fun fetchModels(p: com.demon.nothingassistant.data.Provider): Result<List<String>> = brain.fetchModels(p)

    fun modelAlwaysThinks(p: com.demon.nothingassistant.data.Provider): Boolean = brain.alwaysThinks(p)

    /** Tests one provider on its own (no fallback), so the result says exactly which one works. */
    suspend fun fetchVoiceModels(p: com.demon.nothingassistant.data.Provider) = voice.fetchCloudModels(p)
    suspend fun fetchVoiceVoices(p: com.demon.nothingassistant.data.Provider) = voice.fetchCloudVoices(p)

    suspend fun testVoiceProvider(p: com.demon.nothingassistant.data.Provider): String = voice.testCloud(p)

    suspend fun testProvider(p: com.demon.nothingassistant.data.Provider): String {
        if (!p.ready) return "Fill in the API key, address and model first."
        val r = brain.askOne(p, emptyList(), "Say hello in five words.")
        return r.getOrNull() ?: (r.exceptionOrNull()?.message ?: "No answer.")
    }

    suspend fun testAi(prompt: String): String {
        if (!settings.aiEnabled) return "AI chat is switched off."
        if (!brain.configured()) return "Add an API key first."
        val result = brain.ask(emptyList(), prompt)
        return result.getOrNull() ?: (result.exceptionOrNull()?.message ?: "No answer.")
    }

    // ---- Listening ----

    /** The other language(s) to understand besides the main one. */
    private fun secondLangs(): List<String> {
        if (!settings.bilingual || settings.secondLang == "none") return emptyList()
        if (settings.secondLang != "auto") return listOf(settings.secondLang)
        val primary = settings.language.substringBefore('-').lowercase()
        val pool = settings.googleOffline + com.demon.nothingassistant.audio.VoskAsr.get(context).installedModels().map { it.tag }
        return pool.filter { it.substringBefore('-').lowercase() != primary }.distinctBy { it.substringBefore('-').lowercase() }.take(2)
    }

    init {
        speech.extraLanguages = { secondLangs() }
        com.demon.nothingassistant.service.TaskBlob.onStop = { interruptTask() }
        com.demon.nothingassistant.service.TaskBlob.onHold = { holdTask() }
        com.demon.nothingassistant.ai.Mem.init(context)
        com.demon.nothingassistant.ai.Mem.on = { settings.memoryOn }
        com.demon.nothingassistant.ai.Mem.seed(context, settings.userName, settings.language)
        speech.whisperConfig = {
            val k = settings.whisperKey()
            if (!settings.whisperOn || k.isBlank()) null
            else com.demon.nothingassistant.audio.SpeechEngine.WhisperConfig(k, settings.whisperModel, com.demon.nothingassistant.audio.WhisperAsr.GROQ, com.demon.nothingassistant.ai.Mem.vocabulary())
        }
    }

    private fun beginListening(m: Mode) {
        // A window the assistant opens by itself (follow-up, yes/no) never cuts off what is still being said: it waits for the voice to finish.
        if ((m == Mode.FOLLOWUP || m == Mode.CONFIRM) && voice.isSpeaking) {
            val t = flow
            speakJob?.cancel()
            speakJob = scope.launch {
                var w = 0
                while (voice.isSpeaking && w < 25_000 && t == flow) { delay(100); w += 100 }
                if (t == flow) beginListening(m)
            }
            return
        }
        resetJob?.cancel()
        workJob?.cancel()
        speakJob?.cancel()
        voice.stop()
        flow++
        if (!hasMicPermission()) {
            fail("Microphone permission needed.")
            return
        }
        mode = m
        if (m == Mode.FOLLOWUP) curKind = nextKind
        retried = false
        engineRetries = 0
        speech.swapLanguage = false
        amplitude.floatValue = 0f
        when (m) {
            Mode.CONFIRM -> _ui.update { it.copy(micOpen = true, transcript = "") } // keep the question on screen
            Mode.COMMAND -> transition(AssistantState.LISTENING, "Speak naturally…", "", micOpen = true)
            Mode.FOLLOWUP -> transition(AssistantState.LISTENING, "Go ahead, I'm listening…", "", micOpen = true)
        }
        haptics.lightTap()
        micActive = true
        com.demon.nothingassistant.audio.Cue.listening()
        speech.start(settings.language, settings.preferOffline, settings.asrEngine)
        runCatching { brain.warmUp() }
        runCatching { voice.warmUp() }
        ensureWindow()
    }

    /** Listening with no window on screen is never wanted: bring the panel back, and if that is impossible stop listening. */
    private fun ensureWindow() {
        scope.launch {
            repeat(2) {
                delay(1500)
                val st = _ui.value.state
                if ((st == AssistantState.LISTENING || st == AssistantState.RECOGNIZING) && !liveOn.value &&
                    !com.demon.nothingassistant.PanelActivity.visible && !com.demon.nothingassistant.MainActivity.resumed
                ) {
                    if (it == 0) com.demon.nothingassistant.PanelActivity.show(context) else cancel()
                } else return@launch
            }
        }
    }

    private fun noMatch() {
        if (heldTask != null && retried) { resumeHeld(); return }
        if (!retried) {
            retried = true
            // Bilingual: the second try listens in the other language.
            if (secondLangs().isNotEmpty()) speech.swapLanguage = true
            transition(AssistantState.LISTENING, "Didn't catch that. Listening again…", "", micOpen = true)
            micActive = true
            scope.launch {
                delay(150)
                if (micActive && _ui.value.state == AssistantState.LISTENING) {
                    speech.start(settings.language, settings.preferOffline, settings.asrEngine)
                }
            }
        } else {
            fail("Didn't catch that. Tap the glyph to try again.")
        }
    }

    private fun heard(text: String) {
        autoSilence = 0
        lastInputTyped = false
        if (mode == Mode.FOLLOWUP) learnWindow(true)
        haptics.veryLightTap()
        process(text)
    }

    /** Stops the microphone and the voice without changing what is on screen. */
    private fun silenceInput() {
        flow++
        speakJob?.cancel()
        speech.cancel()
        micActive = false
        amplitude.floatValue = 0f
        voice.stop()
    }

    private fun stopEverything() {
        resetJob?.cancel()
        workJob?.cancel()
        silenceInput()
    }

    // ---- Understanding and doing ----

    private fun process(raw: String) {
        listenCmd = null
        if (settings.memoryOn) { com.demon.nothingassistant.ai.Mem.seed(context, settings.userName, settings.language); com.demon.nothingassistant.ai.Mem.observe(raw, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) }
        com.demon.nothingassistant.action.SmartUi.rejected.clear()
        heldTask?.let { held ->
            heldTask = null
            val t = raw.trim().trimEnd('.', '!', '?')
            val drop = Regex("^(?:(?:ok(?:ay)?|no|nah|hey|please)[ ,]+)*(?:forget (?:it|that|about it)|drop (?:it|that)|never ?mind|leave it|cancel(?: it| that| this)?|stop(?: it| that| this)?|don'?t (?:do )?(?:this|that|it)|do not (?:do )?(?:this|that|it)|that'?s wrong|not that|ignore (?:it|that))$", RegexOption.IGNORE_CASE)
            if (drop.matches(t)) { if (heldJob) actions.jobs.drop(); closeConversation(); return }
            // "Also …", "and then …": added to the job in hand, which carries on from where it was.
            if (heldJob && actions.jobs.resumable && com.demon.nothingassistant.agent.JobTalk.adds(t)) { liveAdd(true, raw); runJob("[resume] also: $t", held); return }
            // "do this instead: …", "actually …", "no, …": the new instruction replaces the old one.
            val instead = Regex("^(?:(?:no|nope|wait|actually|rather|instead|do this instead|do that instead)[ ,:]+)+(.{3,})$", RegexOption.IGNORE_CASE).find(t)?.groupValues?.get(1)
            val dontThen = Regex("^(?:don'?t|do not) .{2,40}?[,;]\\s*(.{3,})$", RegexOption.IGNORE_CASE).find(t)?.groupValues?.get(1)
            process(instead ?: dontThen ?: raw)
            return
        }
        lastAnswer.value = null
        liveAdd(true, raw)
        liveFails = 0
        val awaiting = awaitingMore
        awaitingMore = false
        if (jobReply(raw) || hintReply(raw)) return
        // Dictating a notification reply: "ok" or "thanks" may be the reply itself, never an exit.
        if (com.demon.nothingassistant.intent.NotifyState.active()) { runCommand(raw); return }
        if (com.demon.nothingassistant.intent.DictState.active()) {
            if (com.demon.nothingassistant.intent.DictState.isCancel(raw)) {
                com.demon.nothingassistant.intent.DictState.clear()
                success("Okay, cancelled.", raw)
            } else {
                val cmd = com.demon.nothingassistant.intent.DictState.finish(raw)
                workJob?.cancel(); flow++
                workJob = scope.launch { execute(cmd, raw) }
            }
            return
        }
        // A saved shortcut wins over small talk: "good night" may be one of them.
        if (com.demon.nothingassistant.intent.Shortcuts.match(raw, com.demon.nothingassistant.auto.ShortcutStore.all(context)) != null) { runCommand(raw); return }
        if (inSession && Wrapup.endsSession(raw)) {
            if (Wrapup.isThanks(raw)) {
                val reply = Wrapup.welcome.random()
                val token = ++flow
                transition(AssistantState.SPEAKING, "", raw, reply = reply)
                say(reply) { if (token == flow) closeConversation() }
            } else closeConversation()
            return
        }
        when (val w = Wrapup.classify(raw, awaiting)) {
            Wrapup.Result.Dismiss -> {
                // "Close the app" outside a wrap-up means go home; inside one it just ends the chat.
                if (!awaiting && IntentEngine.parse(raw) is Command.GlobalAction) runCommand(raw) else closeConversation()
                return
            }
            Wrapup.Result.Yes -> { beginListening(Mode.FOLLOWUP); return }
            Wrapup.Result.Thanks -> { thanksReply(raw); return }
            is Wrapup.Result.Rest -> runCommand(w.text)
        }
    }

    /** "No", "that's all", "stop listening", "close": stop the mic and close the panel. */
    private fun closeConversation() {
        stopEverything()
        com.demon.nothingassistant.audio.Cue.closing()
        haptics.veryLightTap()
        transition(AssistantState.IDLE, "", "")
    }

    /** "Thanks": answer politely, ask if there is more, and listen for the answer. */
    private fun thanksReply(heard: String) {
        val reply = Wrapup.welcome.random() + " " + Wrapup.askMore.random()
        val token = ++flow
        transition(AssistantState.SPEAKING, "", heard, reply = reply)
        haptics.veryLightTap()
        say(reply) { if (token == flow) listenForMore() }
    }

    private fun listenForMore() {
        if (hasMicPermission()) {
            awaitingMore = true
            beginListening(Mode.FOLLOWUP)
        } else {
            endQuiet()
        }
    }

    /** Speech recognition often mishears. If the top guess isn't a command, try the other guesses it offered. */
    private fun bestParse(text: String): Command {
        val first = IntentEngine.parse(text)
        if (first !is Command.Unknown && first !is Command.Question) return first
        for (alt in speech.alternatives) {
            if (alt.equals(text, ignoreCase = true)) continue
            val c = IntentEngine.parse(alt)
            if (c !is Command.Unknown && c !is Command.Question) return c
        }
        return first
    }

    /** Runs a scheduled task by itself: no panel, the result is spoken. */
    fun runScheduled(text: String) {
        scope.launch {
            val cmd = IntentEngine.parse(text)
            if (cmd is Command.Unknown || cmd is Command.Question) {
                if (settings.speakReplies && voice.available) voice.speak("Scheduled task: $text. I couldn't work out how to do it.") {}
                return@launch
            }
            val quiet = cmd is Command.Say || cmd is Command.News || cmd is Command.Weather || cmd is Command.KeepAwake
            if (!quiet) runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                @Suppress("DEPRECATION")
                pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "nothing:macro").acquire(8000)
                delay(900)
            }
            when (val r = actions.runSuspend(cmd)) {
                is ActionResult.Success -> {
                    val go = r.launch
                    if (settings.speakReplies && voice.available && (quiet || go == null)) voice.speak(r.message) { go?.invoke() }
                    else go?.invoke()
                }
                is ActionResult.Failure -> if (settings.speakReplies && voice.available) voice.speak(r.message) {}
                is ActionResult.Confirm -> {}
            }
        }
    }

    private val chatty = Regex("^(?:hi|hello|hey|yo|thanks|thank you|good (?:morning|night|evening|afternoon)|how are you|how r u|who are you|what'?s your name|tell me a joke|i love you|i'?m (?:sad|bored|tired)|are you there|nice|great|cool|awesome|lol)\\b", RegexOption.IGNORE_CASE)
    private val forgetChat = Regex("^(?:clear|forget|delete|erase|reset)\\s+(?:our |the |my |all )?(?:chat |conversation |assistant )?(?:history|conversation|chat)$", RegexOption.IGNORE_CASE)

    /** The sentence and plan from Needle or the cloud, kept until it is known whether the plan worked. */
    /** Set when the assistant asked "which app?": the next short answer completes the command. */
    @Volatile private var awaitingApp: ((String) -> Command)? = null

    @Volatile private var pendingLearn: Pair<String, org.json.JSONArray?>? = null
    @Volatile private var replayPattern: String? = null

    private fun stepCount(c: Command): Int = if (c is Command.Chain) c.steps.size else 1

    /**
     * The hybrid brain: Needle 3 (offline) -> cloud AI (if it's on) -> fixed grammar -> a plain answer.
     * Needle and the cloud can plan several steps, waits included. The grammar is the safety net that always works offline,
     * and it still wins over a Needle guess that is unsure and does less than the grammar understood.
     */
    /**
     * Three speed tiers, cheapest first:
     *  1. Android intents and system APIs in Kotlin (call, alarm, toggles, volume, open app...): 0 ms, no model.
     *  2. The Kotlin fast router: one tap / scroll / type on screen, matched by fuzzy text and synonyms: milliseconds, no model.
     *  3. Anything multi-step or unclear: Needle 3 on the phone -> your cloud AI (if on) -> the grammar's chain -> a plain answer.
     * Needle 3 is kept for ambiguous or multi-step requests, where it helps most.
     */
    private suspend fun route(text: String, grammar: Command): Command? {
        val known = grammar !is Command.Unknown && grammar !is Command.Question
        if (chatty.containsMatchIn(text.trim()) && !known) return null
        // With the AI off, an order the grammar doesn't know can still be done from written steps.
        if (grammar is Command.Unknown && !brain.configured() && settings.guideOnline && com.demon.nothingassistant.intent.GuidePhrases.task(text)) return Command.Task(text)
        pendingLearn = null
        replayPattern = null
        com.demon.nothingassistant.agent.Skills.noteUtterance(text)
        com.demon.nothingassistant.agent.Routes.noteUtterance(text)
        // "Open pin media player settings", "where is private DNS": the settings map knows the way, so no planning and no waiting.
        run {
            val navable = grammar is Command.Unknown || grammar is Command.Task || grammar is Command.Search || grammar is Command.Find ||
                (grammar is Command.OpenApp && Regex("\\b(?:settings?|options?|page|menu)$", RegexOption.IGNORE_CASE).containsMatchIn(text.trim().trimEnd('.', '!', '?')))
            if (navable) com.demon.nothingassistant.action.SettingsMap.navGoal(text)?.let { m -> AppLog.d("route", "settings map: ${m.entry.crumbs}"); return Command.Task(text) }
            // "open display time out settings" parses as a named setting, and a loose name match would only ask "did you mean…?". A deeper option the map knows goes straight there.
            if (grammar is Command.OpenSetting) com.demon.nothingassistant.action.SettingsMap.navGoal(text)?.takeIf { it.entry.path.size >= 2 && it.entry.depth < it.entry.path.size }?.let { m -> AppLog.d("route", "settings map (named): ${m.entry.crumbs}"); return Command.Task(text) }
        }
        // A chain the grammar read in full runs as said, at once: a planner can only drop steps from it.
        val vagueStep = (grammar as? Command.Chain)?.steps?.any { it is Command.OpenApp && it.name.trim().split(Regex("\\s+")).size >= 3 } == true
        if (grammar is Command.Chain && !vagueStep) { AppLog.d("route", "tier1/2 chain of ${grammar.steps.size}"); return grammar }
        // A plan that worked before for this very sentence: replay it, offline, with no model.
        if (!known || grammar is Command.Chain) {
            com.demon.nothingassistant.agent.Skills.find(text)?.let { (pat, calls) ->
                val c = runCatching { com.demon.nothingassistant.agent.Skills.toCommand(calls) }.getOrNull()
                if (c != null) { replayPattern = pat; AppLog.d("route", "skill"); return c }
            }
        }
        // Tier 1 and 2: a command the fixed grammar already understands runs at once, whatever its length. It is exact, free and instant;
        // asking a model first only costs seconds (and a screenshot upload) and can turn a simple job into a guess.
        val vagueOpen = grammar is Command.OpenApp && (grammar.name.trim().split(Regex("\\s+")).size >= 3 || grammar.name.trim().startsWith("my ", true))
        val aiOn = brain.configured()
        val wordCount = text.trim().split(Regex("\\s+")).size
        if (known && grammar !is Command.Chain && grammar !is Command.Task && !vagueOpen && (!aiOn || wordCount <= 14)) { AppLog.d("route", "tier1/2 ${grammar.javaClass.simpleName}"); return grammar }

        // A job spelled out as one ("do this in the app: …", "order … on …") goes straight to the agent: planning it first only adds a wait.
        if (grammar is Command.Task && aiOn) return grammar

        // Anything else needs planning. Needle 3 (on the phone) and the cloud AI start together and the first good plan wins,
        // so a slow network never holds back what the phone can already work out.
        class Planned(val command: Command, val raw: org.json.JSONArray?)
        // A plan with fewer steps than the sentence asks for has left something out.
        val asked = com.demon.nothingassistant.intent.Chain.clauses(text)
        fun whole(c: Command) = c is Command.Task || stepCount(c) >= asked
        suspend fun cloudPlan(): Planned? {
            if (!aiOn) return null
            val c = runCatching { kotlinx.coroutines.withTimeoutOrNull(7_000L) { planner.cloud(text, history.recent()) } }.getOrNull()?.takeIf { com.demon.nothingassistant.agent.PlanGuard.ok(text, it.command) && whole(it.command) } ?: return null
            AppLog.d("route", "cloud"); return Planned(c.command, c.raw)
        }
        suspend fun needlePlan(): Planned? {
            val n = runCatching { planner.needle(text) }.getOrNull()?.takeIf { com.demon.nothingassistant.agent.PlanGuard.ok(text, it.command).also { ok -> if (!ok) AppLog.d("route", "needle plan rejected: not backed by the words said") } } ?: return null
            val better = whole(n.command) && (!known || n.confidence >= 0.8 || stepCount(n.command) > stepCount(grammar))
            if (!better) return null
            AppLog.d("route", "needle"); return Planned(n.command, n.raw)
        }
        if (aiOn) transition(AssistantState.THINKING, "Working it out…", text)
        // Own scope, so a native Needle call that cannot be interrupted never holds back a cloud plan that already won.
        val n = scope.async { needlePlan() }
        val c = scope.async { cloudPlan() }
        val first = kotlinx.coroutines.selects.select<Planned?> { n.onAwait { it }; c.onAwait { it } }
        val won: Planned? = if (first != null) { n.cancel(); c.cancel(); first } else n.await() ?: c.await()
        if (won != null) { pendingLearn = text to won.raw; return won.command }
        if (known) { AppLog.d("route", "grammar"); return grammar }
        // Several things were asked for and no plan covered them all: the screen agent takes the whole job.
        if (asked >= 2 && aiOn && com.demon.nothingassistant.intent.Chain.opensWithCommand(text)) return Command.Task(text)
        return null
    }

    private fun runCommand(said: String) {
        workJob?.cancel()
        flow++
        lastActive = SystemClock.uptimeMillis()
        workJob = scope.launch {
            transition(AssistantState.THINKING, "Understanding your request…", said)
            // Words dictated into a reply are the reply, not a shortcut.
            val dictating = com.demon.nothingassistant.intent.NotifyState.active()
            // "When I say weather, use the weather app" is a rule about looking things up, not a shortcut to save.
            if (!dictating && Habits.teach(Habits.plain(said), null) == null && manageShortcuts(said)) return@launch
            // A saved shortcut stands for the whole command behind it.
            val text = (if (dictating) null else com.demon.nothingassistant.intent.Shortcuts.match(said, com.demon.nothingassistant.auto.ShortcutStore.all(context))) ?: said
            if (Regex("^(?:forget|clear|reset|delete) (?:what you(?:'ve| have) learned|(?:your |the |all )?(?:learned )?skills)$", RegexOption.IGNORE_CASE).matches(text.trim())) {
                com.demon.nothingassistant.agent.Skills.clear()
                com.demon.nothingassistant.agent.Routes.clear()
                success("Done. I've forgotten the shortcuts I learned.", text)
                return@launch
            }
            com.demon.nothingassistant.ai.Mem.command(text)?.let { if (settings.memoryOn) { success(it, text); return@launch } }
            if (forgetChat.matches(text.trim())) {
                history.clear()
                success("Done. I've cleared our chat history.", text)
                return@launch
            }
            // The answer to "Which app do you mean?" is just a name.
            awaitingApp?.let { make ->
                awaitingApp = null
                val g = bestParse(text)
                val words = text.trim().trimEnd('.', '!', '?').split(Regex("\\s+"))
                if ((g is Command.Unknown || g is Command.OpenApp) && words.size <= 4 && !Regex("^(?:no|nope|cancel|stop|never ?mind|forget it)$", RegexOption.IGNORE_CASE).matches(text.trim().trimEnd('.', '!', '?'))) {
                    execute(make(words.joinToString(" ").removePrefix("the ").removeSuffix(" app").trim()), text)
                    return@launch
                }
            }
            // "Open the second result", "read the first one", "copy that", "share that": about the answer just shown.
            if (resultCommand(text)) return@launch
            // "For weather, use the Weather app", "check it there", "that's wrong": how things are to be looked up.
            if (!dictating && habitReply(text)) return@launch
            // "Do it again", "and Bluetooth too": built from what just worked.
            com.demon.nothingassistant.intent.FollowUp.resolve(text)?.let { if (settings.showMe && !onlyTells(it)) guideInstead(text) else execute(it, text); return@launch }
            // "Show me how…": point at the buttons instead of pressing them.
            com.demon.nothingassistant.intent.GuidePhrases.parse(text)?.let { ask ->
                val ready = com.demon.nothingassistant.access.NothingAccess.instance != null &&
                    (brain.configured() || com.demon.nothingassistant.action.SettingsMap.find(ask.task) != null)
                if (ready || ask.explicit) { execute(Command.Task(com.demon.nothingassistant.agent.ScreenAgent.GUIDE + ask.task), text); return@launch }
            }
            val parsed = bestParse(text)
            // A question never runs a phone action: "does CMF support a separate control panel?" is asked, not ordered.
            val grammar = if (com.demon.nothingassistant.intent.Ask.distrust(text, parsed)) { AppLog.d("route", "question, not a command (${parsed.javaClass.simpleName} ignored)"); Command.Question(text) } else parsed
            if (grammar is Command.Question) { chat(text, question = true); return@launch }
            // A question the grammar knows nothing about goes straight to answering: no planner, no screen agent, no waiting.
            val plan = if (com.demon.nothingassistant.intent.Ask.answerOnly(text, grammar)) null else route(text, grammar)
            when {
                plan == null -> chat(text, question = false)
                // "Show me" is switched on: whatever would have been done is pointed out instead.
                settings.showMe && !onlyTells(plan) -> guideInstead(text)
                plan is Command.SendSms -> prepareSms(plan, text)
                else -> execute(plan, text)
            }
        }
    }

    /** Requests that only read something out: they stay as they are while "Show me" is on. */
    private fun onlyTells(c: Command): Boolean =
        c is Command.Question || c is Command.Unknown || c is Command.News || c is Command.Weather || c is Command.Notifications ||
            c is Command.ReadScreen || c is Command.ReadSms || c is Command.Summarize || c is Command.Battery || c is Command.TimeNow ||
            c is Command.DateToday || c is Command.Agenda || c is Command.Status || c is Command.ReadClipboard || c is Command.ShowAlarms ||
            c is Command.Say || (c is Command.Search && !c.inBrowser)

    /** Points at the buttons for [text] without pressing any of them, or says why it can't. */
    private suspend fun guideInstead(text: String) {
        val ready = com.demon.nothingassistant.access.NothingAccess.instance != null &&
            (brain.configured() || com.demon.nothingassistant.action.SettingsMap.find(text) != null)
        if (ready) execute(Command.Task(com.demon.nothingassistant.agent.ScreenAgent.GUIDE + text), text)
        else fail("\"Show me\" needs phone control switched on, and AI for anything outside Settings. Nothing was done.", text)
    }

    /** Writes the answer into the text box of the app underneath; copies it when there is no box to write in. */
    fun insertAnswer(body: String) {
        val wasOpen = com.demon.nothingassistant.PanelActivity.hide()
        scope.launch {
            delay(if (wasOpen) 650L else 100L)
            val typed = com.demon.nothingassistant.access.NothingAccess.instance?.setText(body) == true
            if (!typed) {
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("answer", body))
                android.widget.Toast.makeText(context, "No text box found. Copied, so you can paste it.", android.widget.Toast.LENGTH_LONG).show()
            }
            com.demon.nothingassistant.service.WindowAnchor.release()
        }
    }

    /** Closes off the step trail: keeps a record of the task and lets the blob show how it went. */
    private fun endTrail(state: AssistantState) {
        trail.finish()
        val log = com.demon.nothingassistant.auto.ActivityStore
        val outcome = when {
            state == AssistantState.IDLE || state == AssistantState.LISTENING -> log.STOPPED
            state == AssistantState.FAILURE -> log.FAILED
            state == AssistantState.CONFIRMING || actions.jobs.asking || actions.jobs.resumable -> log.WAITING
            else -> log.DONE
        }
        if (settings.keepActivity && trail.goal.isNotBlank()) {
            val mask = { s: String -> com.demon.nothingassistant.agent.Privacy.mask(s) }
            log.add(context, com.demon.nothingassistant.auto.ActivityStore.Entry(
                System.currentTimeMillis(), mask(trail.goal), outcome, trail.elapsed(),
                trail.steps.map { com.demon.nothingassistant.auto.ActivityStore.Step(mask(it.label()), it.ms(SystemClock.uptimeMillis())) }
            ))
        }
        val blob = com.demon.nothingassistant.service.TaskBlob
        if (outcome == log.DONE || outcome == log.FAILED) blob.finish(outcome == log.DONE) else blob.hide()
    }

    /** Saving, listing and deleting shortcuts. True when [said] was about that. */
    private fun manageShortcuts(said: String): Boolean {
        val store = com.demon.nothingassistant.auto.ShortcutStore
        when (val ask = com.demon.nothingassistant.intent.Shortcuts.parse(said)) {
            null -> return false
            is com.demon.nothingassistant.intent.Shortcuts.Ask.Save -> {
                store.put(context, ask.name, ask.command)
                success("Saved. Say \"${ask.name}\" and I'll ${ask.command}.", said)
            }
            is com.demon.nothingassistant.intent.Shortcuts.Ask.Delete ->
                if (store.remove(context, ask.name)) success("Deleted the shortcut \"${ask.name}\".", said)
                else fail("There's no shortcut called \"${ask.name}\".", said)
            com.demon.nothingassistant.intent.Shortcuts.Ask.Show -> {
                val all = store.all(context)
                success(if (all.isEmpty()) "You have no shortcuts yet. Say: when I say good night, turn off wifi."
                else all.entries.sortedBy { it.key }.joinToString(". ") { "${it.key}: ${it.value}" }, said)
            }
        }
        return true
    }

    private suspend fun execute(cmd: Command, text: String) {
        // Something else is being done now, so "that's wrong" no longer means the last live answer.
        lastLive = null
        if (cmd is Command.Search && !cmd.inBrowser) { readWeb(text, cmd.query); return }
        if (cmd is Command.News) { readNews(text, cmd.topic); return }
        if (cmd is Command.Summarize && !Regex("^(?:message|sms|text)", RegexOption.IGNORE_CASE).containsMatchIn(cmd.what)) { summarizeScreen(text); return }
        haptics.lightTap()
        if (actions.isSlow(cmd)) transition(AssistantState.EXECUTING, cmd.describe(), text)
        val result = actions.runSuspend(cmd)
        AppLog.d("result", cmd.javaClass.simpleName + " -> " + com.demon.nothingassistant.agent.Privacy.mask(
            when (result) { is ActionResult.Success -> "done: ${result.message}"; is ActionResult.Failure -> "failed: ${result.message}"; is ActionResult.Confirm -> "asking: ${result.title}" }).take(160))
        when (result) {
            is ActionResult.Success -> {
                // A job waiting for the user (a question, a password, a pause) isn't finished, so nothing is learned from it yet.
                val teaching = cmd is Command.Task && cmd.goal.startsWith(com.demon.nothingassistant.agent.ScreenAgent.GUIDE)
                if (!teaching && ((cmd is Command.Task && actions.jobs.resumable) || actions.jobs.asking)) {
                    history.addPair(text, result.message, "action")
                    pendingLearn = null; replayPattern = null
                    if (actions.jobs.asking) { askUser(result.message, text); return }
                    // Say it and get out of the way, so the screen is free to use.
                    flow++
                    transition(AssistantState.SUCCESS, result.message, text)
                    haptics.lightTap()
                    speakStatus(result.message)
                    scheduleIdle(3200)
                    return
                }
                val launch = result.launch
                history.addPair(text, result.message.ifBlank { "Done." }, "action")
                // "Continue", a yes or an answer is not a request of its own, so there is nothing to remember it by.
                val carriedOn = teaching || (cmd is Command.Task && cmd.goal.startsWith("[resume]"))
                if (settings.memoryOn && !carriedOn) {
                    if (cmd is Command.OpenApp) com.demon.nothingassistant.ai.Mem.noteApp(cmd.name)
                    com.demon.nothingassistant.ai.Mem.noteUse(text,
                        who = when (cmd) { is Command.Call -> cmd.target; is Command.SendSms -> cmd.recipient; is Command.ComposeSms -> cmd.displayName; is Command.AskMessage -> cmd.contact; else -> "" },
                        topic = when (cmd) { is Command.Search -> cmd.query; is Command.SmartSearch -> cmd.query; is Command.News -> cmd.topic; is Command.AppSearch -> cmd.query; else -> "" })
                    scope.launch { runCatching { com.demon.nothingassistant.ai.Mem.learn(brain, text, result.message) } }
                    // Remember how a screen-driven job went, so the AI can go straight to it next time.
                    if (cmd is Command.Toggle || cmd is Command.SetValue || cmd is Command.UiSwitch || cmd is Command.OpenSetting || cmd is Command.Task)
                        com.demon.nothingassistant.ai.Mem.learnHow("commands", "\"${text.take(70)}\" worked: ${cmd.describe().take(80)}")
                }
                if (!carriedOn) com.demon.nothingassistant.intent.FollowUp.remember(text, cmd)
                pendingLearn?.let { (t, raw) -> if (t == text) com.demon.nothingassistant.agent.Skills.learn(t, raw) }
                replayPattern?.let { com.demon.nothingassistant.agent.Skills.succeeded(it) }
                pendingLearn = null; replayPattern = null
                listenCmd = cmd
                if (startsPlayback(cmd)) { playAndClose(launch); return }
                if (launch == null) success(result.message, text, askMore = !opensAnotherApp(cmd))
                else successLaunching(result.message, text, launch)
            }
            is ActionResult.Failure -> {
                // A tap or a setting that didn't work out: hand the job to the AI agent, which looks at the screen and finds another way.
                if ((brain.configured() || (settings.guideOnline && com.demon.nothingassistant.intent.GuidePhrases.task(text))) &&
                    cmd !is Command.Task && !result.message.startsWith("Which app") &&
                    (cmd is Command.Screen || cmd is Command.Toggle || cmd is Command.SetValue || cmd is Command.OpenSetting || cmd is Command.OpenSettings)
                ) {
                    execute(Command.Task(text), text)
                    return
                }
                history.addPair(text, result.message, "action")
                if (cmd is Command.Screen || cmd is Command.AppAction || cmd is Command.OpenSetting || cmd is Command.Task) lastFailed = text to SystemClock.uptimeMillis()
                replayPattern?.let { com.demon.nothingassistant.agent.Skills.failed(it) }
                pendingLearn = null; replayPattern = null
                awaitingApp = if (result.message.startsWith("Which app")) when (cmd) {
                    is Command.InstallApp -> { n: String -> Command.InstallApp(n) }
                    is Command.UpdateApp -> { n: String -> Command.UpdateApp(n) }
                    is Command.OpenApp -> { n: String -> Command.OpenApp(n) }
                    else -> null
                } else null
                fail(result.message, text, session = true)
            }
            is ActionResult.Confirm -> askConfirm(
                PendingConfirm(
                    title = result.title,
                    detail = result.detail,
                    spoken = result.spoken,
                    command = result.command,
                    declineMessage = result.declineMessage,
                    declineAsFailure = result.declineAsFailure
                ),
                text
            )
        }
    }

    private fun prepareSms(cmd: Command.SendSms, text: String) {
        when (val r = actions.findContact(cmd.recipient)) {
            is ContactLookup.Found -> {
                val c = r.contact
                val who = if (c.name == c.number) c.number else c.name
                askConfirm(
                    PendingConfirm(
                        title = "Send this message?",
                        detail = "To $who\n“${cmd.body}”",
                        spoken = "Message to $who: ${cmd.body}. Should I open it in Messages?",
                        command = Command.ComposeSms(c.number, c.name, cmd.body),
                        declineMessage = "Okay, I won't send it.",
                        declineAsFailure = false
                    ),
                    text
                )
            }
            is ContactLookup.Fuzzy -> askConfirm(
                PendingConfirm(
                    title = "Message ${r.contact.name}?",
                    detail = "I couldn't find “${cmd.recipient}”. Closest match is ${r.contact.name}.",
                    spoken = "Do you mean ${r.contact.name}?",
                    command = Command.SendSms(r.contact.name, cmd.body),
                    declineMessage = "Okay. I won't message anyone.",
                    declineAsFailure = false
                ),
                text
            )
            ContactLookup.NoPermission -> fail("Allow Contacts access to message by name.", text)
            ContactLookup.NotFound -> fail("I couldn't find “${cmd.recipient}” in your contacts.", text)
        }
    }

    // ---- Conversation ----

    private suspend fun chat(text: String, question: Boolean) {
        // Conversation about the conversation: uses the saved history instead of a search.
        val t = text.trim().trimEnd('.', '!', '?')
        if (Regex("^(?:repeat that|repeat|say that again|say it again|what did you say|come again|can you repeat that)$", RegexOption.IGNORE_CASE).matches(t)) {
            history.lastReply()?.let { respond(text, it); return }
        }
        if (Regex("^what (?:did i|was i) (?:just )?(?:ask|say|asking)(?: you)?(?: before)?$", RegexOption.IGNORE_CASE).matches(t)) {
            history.lastChatQuestion()?.let { respond(text, "You asked: $it"); return }
        }
        // "Maine abhi kya kaha tha", "usse pahle": what was said, asked in Hindi.
        val saidHindi = Regex("^(?:(?:maine|मैंने) )?(?:(?:abhi|अभी)[- ]?){0,2}(?:kya|क्या) (?:kaha|bola|pucha|कहा|बोला|पूछा) (?:tha|था)$", RegexOption.IGNORE_CASE).matches(t)
        val beforeThat = Regex("^(?:(?:aur )?(?:us ?se|उससे) (?:pahle|pehle|पहले)|(?:and )?before that)$", RegexOption.IGNORE_CASE).matches(t)
        if (saidHindi || beforeThat) {
            val mine = history.recent(30).filter { it.role == "user" }.map { it.text }
            val found = mine.getOrNull(mine.size - if (beforeThat) 2 else 1)
            respond(text, if (found != null) "You said: $found" else "I don't have anything from before that.")
            return
        }
        if (com.demon.nothingassistant.action.WebInfo.isMore(t)) {
            com.demon.nothingassistant.action.WebInfo.more()?.let { remember(text, it); respond(text, it); return }
        }
        // "Did it work?", "what did you just do?": answered from the action log.
        com.demon.nothingassistant.action.Blackboard.status(t)?.let { remember(text, it); respond(text, it); return }
        // Questions about the phone and the assistant, chit-chat, moods, jokes and maths are answered offline, instantly.
        // The AI is only for real knowledge questions, and only when it's switched on and set up.
        val small = com.demon.nothingassistant.ai.Knowledge.answer(text, brain.configured())
            ?: SmallTalk.reply(text, settings.userName) { settings.setUserName(it) }
        if (small != null) {
            remember(text, small)
            respond(text, small)
            return
        }
        // "What's on my screen?": the AI is shown a screenshot and answers about it.
        if (brain.configured() && settings.aiVision && Regex("^(?:what(?:'s| is)(?: on)?(?: my| the| this)? screen|what am i (?:looking at|seeing)|describe (?:my |the |this )?screen|explain (?:this|the) screen|(?:summari[sz]e|translate|explain) (?:this|the) (?:screen|page))$", RegexOption.IGNORE_CASE).matches(t)) {
            val svc = com.demon.nothingassistant.access.NothingAccess.instance
            if (svc != null) {
                transition(AssistantState.THINKING, "Looking at the screen…", text)
                val img = runCatching { com.demon.nothingassistant.access.Ocr.screenJpeg(svc) }.getOrNull()
                if (img != null) {
                    val r = brain.ask(emptyList(), text, "You are a voice assistant. The attached picture is the user's phone screen right now. Do what they ask about it in at most three short sentences, no markdown.", img).getOrNull()
                    if (r != null) { remember(text, r); respond(text, r); return }
                }
            }
        }
        lastLive = null
        val casual = com.demon.nothingassistant.ai.Banter.isCasual(text)
        var kbRef: String? = null
        // Scores, prices, headlines, "latest …": a model's memory is out of date, so these are answered only from what is fetched now.
        val fresh = !casual && Habits.needsFresh(Habits.plain(text))
        if (!brain.configured() || casual) {
            val acted = com.demon.nothingassistant.action.Blackboard.status("what did you just do") != null
            com.demon.nothingassistant.ai.Banter.reply(text, history.lastReply(), history.lastChatQuestion(), acted)?.let {
                remember(text, it); respond(text, it); return
            }
        }
        // Offline question-and-answer knowledge: instant, no network, and only when the match is solid.
        if (!casual && !fresh) {
            val kb = withContext(Dispatchers.Default) { runCatching { com.demon.nothingassistant.ai.OfflineQa.answer(text) }.getOrNull() }
            if (kb != null && !brain.configured()) { remember(text, kb); respond(text, kb); return }
            kbRef = kb
        }
        if (brain.configured()) {
            transition(AssistantState.THINKING, "Thinking…", text)
            // Fresh facts from the web, boiled down to a few sentences, so the AI answers from them instead of guessing.
            val factual = question || Regex("^(?:who|what|when|where|which|how (?:many|much|old|far|tall|long)|is|are|does|did|was|were)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)
            val ref = if (fresh) fetchedNow(text) else if (kbRef != null) kbRef else if (factual && t.split(Regex("\\s+")).size >= 3)
                runCatching { kotlinx.coroutines.withTimeoutOrNull(2500) { com.demon.nothingassistant.action.WebInfo.answer(text, history.lastChatQuestion()) } }.getOrNull() else null
            if (fresh && ref == null) {
                val none = "I couldn't get up-to-date information for that just now, so I won't guess. Try again in a moment."
                remember(text, none); respond(text, none)
                return
            }
            val chatty = "You are a warm, friendly voice assistant on the user's phone. Reply like a person in one or two short sentences, match the user's tone and language, no markdown, no lectures. For casual talk just chat naturally."
            val sys = if (casual) chatty else if (fresh) "You are a voice assistant. Answer in at most two short sentences, no markdown, using only this text fetched from the web just now. If the answer is not in it, say you couldn't find it. Never fill gaps from memory: $ref" else if (ref != null) "You are a voice assistant. Answer in at most two short sentences, no markdown. Use this web summary if it helps and say nothing about it being a summary: $ref" else null
            val reply = brain.ask(com.demon.nothingassistant.ai.Summarizer.compactHistory(history.recent()), text, sys).getOrNull()
            if (reply != null) {
                remember(text, reply)
                respond(text, reply)
                return
            }
            // The model didn't answer: what was fetched is still true.
            if (fresh && ref != null) { val found = ref.take(400); remember(text, found); respond(text, found); return }
        }
        // AI chat is off: look it up on the web instead (quick, no key needed).
        if (casual) {
            val c = com.demon.nothingassistant.ai.Banter.fallback(text)
            remember(text, c); respond(text, c); return
        }
        if (text.trim().split(Regex("\\s+")).size >= 2) {
            transition(AssistantState.THINKING, "Searching the web…", text)
            val web = com.demon.nothingassistant.action.WebInfo.answer(text, history.lastChatQuestion())
            if (web != null) {
                remember(text, web)
                respond(text, web)
                return
            }
        }
        // No answer I can give: decline gently and invite something else.
        respond(text, SmallTalk.fallback(question))
    }

    // ---- How the person wants things looked up ----

    /** The last question about something that changes by the hour, and how it was looked up: corrections belong to it. */
    private class Live(val topic: String, val question: String, val way: Habits.Way, val at: Long)
    @Volatile private var lastLive: Live? = null

    private val habits by lazy { context.getSharedPreferences("habits", Context.MODE_PRIVATE) }

    private fun wayFor(topic: String): Habits.Way = Habits.Way.of(habits.getString(topic, null)) ?: Habits.Way(Habits.Kind.SERVICE)

    private fun means(topic: String, way: Habits.Way) = when (way.kind) {
        Habits.Kind.APP -> "open your ${(way.app ?: topic).replaceFirstChar { it.uppercase() }} app and read it from there"
        Habits.Kind.WEB -> "search the web"
        Habits.Kind.SERVICE -> if (topic == "weather") "use the weather service" else "look it up the usual way"
    }

    /** Handles rules, corrections and live questions. False when [text] is none of these. */
    private suspend fun habitReply(text: String): Boolean {
        val p = Habits.plain(text)
        if (Habits.attention(p)) { askUser("I'm listening.", text); return true }
        val last = lastLive?.takeIf { SystemClock.uptimeMillis() - it.at < 5 * 60_000L }

        Habits.teach(p, last?.way?.app)?.let { rule ->
            habits.edit().putString(rule.topic, rule.way.code()).apply()
            AppLog.d("habit", "${rule.topic} -> ${rule.way.code()}")
            val ack = "Got it. For ${rule.topic} I'll ${means(rule.topic, rule.way)} from now on."
            val asked = last?.takeIf { it.topic == rule.topic }?.question
            val wantsNow = rule.topic == "weather" && Regex("\\b(?:kya|now)\\b").containsMatchIn(p)
            if (asked != null || wantsNow) answerLive(rule.topic, asked ?: "weather", rule.way, text, ack)
            else { remember(text, ack); respond(text, ack) }
            return true
        }

        // A message or a reminder that happens to mention the weather is still a message or a reminder.
        if (Regex("\\b(?:send|message|text|email|share|remind|reminder|alarm|call|note)\\b").containsMatchIn(p)) return false
        val parsed = IntentEngine.parse(text)
        val topic = Habits.topic(p)

        val how = Habits.how(p)
        if (how != null && (topic == "weather" || (last != null && Habits.bare(p)))) {
            val about = topic ?: last?.topic ?: return false
            val question = last?.question?.takeIf { topic == null || Habits.bare(p) } ?: if (Habits.bare(p)) "weather" else text
            var lead = ""
            // A one-off web search is not a standing choice; an app or the service named for the weather is.
            if (about == "weather" && how.kind != Habits.Kind.WEB && wayFor(about) != how) {
                habits.edit().putString(about, how.code()).apply()
                AppLog.d("habit", "$about -> ${how.code()}")
                lead = "I'll do it this way from now on."
            }
            answerLive(about, question, how, text, lead)
            return true
        }

        if (Habits.again(p) || Habits.complaint(p)) {
            if (last == null) {
                if (!Habits.complaint(p)) return false
                val sorry = "Sorry about that. Tell me again what you want, in a few words."
                remember(text, sorry); respond(text, sorry)
                return true
            }
            val saved = wayFor(last.topic)
            val next = if (Habits.again(p) && saved != last.way) saved else Habits.next(last.topic, last.way)
            answerLive(last.topic, last.question, next, text, "Sorry. Trying another way.")
            return true
        }

        val weatherAsked = parsed is Command.Weather || ((parsed is Command.Unknown || parsed is Command.Question) && topic == "weather" && Habits.asksWeather(p))
        if (weatherAsked) {
            // A town named out loud is looked up; the phone's weather app is about here.
            val elsewhere = (parsed as? Command.Weather)?.place != null
            answerLive("weather", text, if (elsewhere) Habits.Way(Habits.Kind.SERVICE) else wayFor("weather"), text)
            return true
        }
        return false
    }

    private suspend fun answerLive(topic: String, question: String, way: Habits.Way, said: String, lead: String = "") {
        lastLive = Live(topic, question, way, SystemClock.uptimeMillis())
        val before = if (lead.isEmpty()) "" else "$lead "
        val plain = Habits.plain(question)
        val asked = IntentEngine.parse(question) as? Command.Weather
        val tomorrow = asked?.tomorrow ?: Regex("\\btomorrow\\b").containsMatchIn(plain)
        val place = asked?.place
        if (way.kind == Habits.Kind.APP && place == null && !tomorrow) { readFromApp(topic, way.app ?: topic, question, said, before); return }
        if (way.kind == Habits.Kind.WEB || topic != "weather") {
            val words = if (topic != "weather") plain
            else {
                val town = place ?: withContext(Dispatchers.IO) { com.demon.nothingassistant.action.Whereabouts.here(context) }?.name.orEmpty()
                "weather ${if (tomorrow) "tomorrow" else "today"} $town".trim()
            }
            readWeb(said, words)
            return
        }
        val why = if (way.kind == Habits.Kind.APP && tomorrow) "The app's first page only shows today, so this is from the weather service. " else ""
        weatherFromService(place, tomorrow, said, before + why)
    }

    private suspend fun weatherFromService(place: String?, tomorrow: Boolean, said: String, before: String) {
        haptics.lightTap()
        transition(AssistantState.EXECUTING, "Checking the weather…", said)
        when (val r = actions.runSuspend(Command.Weather(place, tomorrow))) {
            is ActionResult.Success -> { val out = before + r.message; remember(said, out); respond(said, out) }
            is ActionResult.Failure -> fail(before + r.message, said, session = true)
            else -> Unit
        }
    }

    /** Opens the app, reads what it shows, brings this window back and says it. */
    private suspend fun readFromApp(topic: String, name: String, question: String, said: String, before: String) {
        haptics.lightTap()
        val label = name.replaceFirstChar { it.uppercase() }
        // EXECUTING, so hiding the window below is not taken for the person leaving.
        transition(AssistantState.EXECUTING, "Checking your $label app…", said)
        val wasOpen = com.demon.nothingassistant.PanelActivity.hide()
        com.demon.nothingassistant.service.WindowAnchor.hold(context, 40_000L)
        if (wasOpen) delay(300)
        val ready: (List<String>) -> Boolean =
            if (topic == "weather") { lines -> com.demon.nothingassistant.action.WeatherScreen.say(lines) != null } else { lines -> lines.size >= 6 }
        val seen = actions.readApp(name, ready)
        if (seen == null) {
            if (wasOpen) com.demon.nothingassistant.PanelActivity.show(context)
            val missing = "${before}I couldn't find a $label app on this phone."
            if (topic == "weather") weatherFromService(null, false, said, "$missing This is from the weather service instead.")
            else fail(missing, said, session = true)
            return
        }
        var answer = if (topic == "weather") com.demon.nothingassistant.action.WeatherScreen.say(seen.lines) else null
        if (answer == null && seen.lines.isNotEmpty() && brain.configured()) {
            val sys = "These are the words on the screen of the user's ${seen.label} app, top to bottom. Answer their question in one or two short sentences, " +
                "using only these words, no markdown. If the answer is not there, say so: " + com.demon.nothingassistant.agent.Privacy.mask(seen.lines.joinToString(" | ")).take(1500)
            answer = brain.ask(emptyList(), question, sys, fast = true).getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        }
        if (answer == null && seen.lines.isNotEmpty() && topic != "weather") answer = "Your ${seen.label} app shows: " + seen.lines.take(8).joinToString(". ")
        // Back on top, so the answer can be seen and talked back to.
        com.demon.nothingassistant.PanelActivity.show(context)
        var waited = 0
        while (!com.demon.nothingassistant.PanelActivity.visible && waited < 2200) { delay(40); waited += 40 }
        if (answer != null) {
            val out = before + answer
            remember(said, out); respond(said, out)
            return
        }
        val stuck = before + if (com.demon.nothingassistant.access.NothingAccess.instance == null)
            "I opened your $label app, but I need phone control (Accessibility) switched on to read it."
        else "I opened your $label app but couldn't read it."
        if (topic == "weather") weatherFromService(null, false, said, "$stuck This is from the weather service.")
        else fail(stuck, said, session = true)
    }

    /** Text fetched from the web just now about [text], for questions a model's memory can't answer. */
    private suspend fun fetchedNow(text: String): String? {
        val web = com.demon.nothingassistant.action.WebInfo
        runCatching { kotlinx.coroutines.withTimeoutOrNull(6_000L) { web.answer(text, history.lastChatQuestion()) } }.getOrNull()?.let { return it }
        val r = runCatching { kotlinx.coroutines.withTimeoutOrNull(9_000L) { web.research(text) } }.getOrNull() ?: return null
        return r.offline.ifBlank { r.corpus }.take(2500).takeIf { it.isNotBlank() }
    }

    private fun remember(user: String, reply: String) {
        history.addPair(user, reply, "chat")
        if (settings.memoryOn) scope.launch { runCatching { com.demon.nothingassistant.ai.Mem.learn(brain, user, reply) } }
    }

    /** Result list and search words that go with the next answer shown (a web search). */
    private var pendingSources: List<com.demon.nothingassistant.core.WebSource> = emptyList()
    private var pendingQuery: String? = null
    private var pendingTitle: String? = null
    /** The last answer was a web read with sources on screen: leave the screen to be read instead of opening the mic. */
    private var lastWasWeb = false

    /** "Search X": the web is searched, the best pages are read, and what they say is shown here with the sources. Google opens only when asked. */
    private suspend fun readWeb(text: String, queryIn: String) {
        val q = if (Regex("^(?:this|that|it)$", RegexOption.IGNORE_CASE).matches(queryIn.trim())) com.demon.nothingassistant.action.WebInfo.lastQuery ?: "" else queryIn.trim()
        if (q.isBlank()) { fail("What should I search for?", text, session = true); return }
        com.demon.nothingassistant.action.WebInfo.lastQuery = q
        haptics.lightTap()
        transition(AssistantState.THINKING, "Searching the web…", text)
        val r = runCatching { com.demon.nothingassistant.action.WebInfo.research(q) }.getOrNull()
        if (r == null || (r.sources.isEmpty() && r.corpus.isBlank())) {
            fail("I couldn't reach the web right now, or found nothing for “$q”. Check your internet and try again.", text); return
        }
        var summary: String? = null
        if (brain.configured()) {
            transition(AssistantState.THINKING, "Reading the results…", text)
            val sys = "You are a voice assistant. The user asked for a web search. Using ONLY the web text below, tell them what they asked in three to five short sentences: the direct answer first, then the most useful facts. Plain spoken language, no markdown, no bullet points, no links, and never say 'according to the results'. If the sources disagree or say little, say so in a few words. Answer in the user's language."
            summary = brain.ask(emptyList(), "Search: $q\n\nWeb text:\n" + r.corpus.take(3600), sys, fast = true).getOrNull()?.trim()?.takeIf { it.length > 20 }
        }
        val out = summary ?: r.offline.ifBlank { r.sources.firstOrNull()?.snippet.orEmpty() }
        if (out.isBlank()) { fail("I found pages for “$q” but couldn't read them. Say “search $q on Google” to open them.", text); return }
        com.demon.nothingassistant.action.WebInfo.continueFrom(r.paragraphs, 0)
        history.addPair(text, out, "chat")
        pendingSources = r.sources; pendingQuery = q
        webSources = r.sources; webQuery = q
        if (settings.memoryOn) com.demon.nothingassistant.ai.Mem.noteUse(text, topic = q)
        respond(text, out)
    }

    /** Sources of the last web read and the last answer shown; they outlive the next question so "open the second one" still works. */
    private var webSources: List<com.demon.nothingassistant.core.WebSource> = emptyList()
    private var lastShown: String = ""

    private val ordinals = mapOf("first" to 1, "1st" to 1, "top" to 1, "one" to 1, "1" to 1, "second" to 2, "2nd" to 2, "two" to 2, "2" to 2, "third" to 3, "3rd" to 3, "three" to 3, "3" to 3,
        "fourth" to 4, "4th" to 4, "four" to 4, "4" to 4, "fifth" to 5, "5th" to 5, "five" to 5, "5" to 5)
    private val resultRx = Regex("^(?:please )?(open|read|summari[sz]e|show|go to|visit)(?: me)?(?: the)? (?:(first|1st|second|2nd|third|3rd|fourth|4th|fifth|5th|top)(?: (?:one|result|link|source|page|site))?|(?:result|link|source|number|page) (one|two|three|four|five|[1-5]))$", RegexOption.IGNORE_CASE)
    private val copyShareRx = Regex("^(copy|share)(?: (?:this|that|it|the answer|the summary|the result))$", RegexOption.IGNORE_CASE)

    /** Commands about what is on screen: a numbered web result (open it, or read it here) and copy / share the answer. Returns true when it handled one. */
    private suspend fun resultCommand(text: String): Boolean {
        val t = text.trim().trimEnd('.', '!', '?')
        copyShareRx.find(t)?.let { m ->
            if (lastShown.isBlank()) return false
            if (m.groupValues[1].equals("copy", true)) {
                runCatching { context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Nothing Assistant", lastShown)) }
                success("Copied.", text)
            } else {
                runCatching {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, lastShown)
                    context.startActivity(android.content.Intent.createChooser(send, "Share answer").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                success("Sharing it.", text)
            }
            return true
        }
        val m = resultRx.find(t) ?: return false
        if (webSources.isEmpty()) return false
        val n = ordinals[(m.groupValues[2].ifEmpty { m.groupValues[3] }).lowercase()] ?: return false
        val src = webSources.getOrNull(n - 1) ?: run { fail("I only found ${webSources.size} results.", text, session = true); return true }
        val verb = m.groupValues[1].lowercase()
        if (verb == "open" || verb == "go to" || verb == "visit") {
            haptics.lightTap()
            val ok = runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(src.url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            if (ok) success("Opening ${src.domain}.", text) else fail("I couldn't open that page.", text)
            return true
        }
        // Read it here: the page's own text, boiled down.
        haptics.lightTap()
        transition(AssistantState.THINKING, "Reading ${src.domain}…", text)
        val paras = com.demon.nothingassistant.action.WebInfo.readPage(src.url)
        if (paras.isEmpty()) { fail("I couldn't read that page here. Say “open the ${verbOrdinal(n)} one” to see it in the browser.", text, session = true); return true }
        var out: String? = null
        if (brain.configured()) {
            val sys = "You are a voice assistant. Summarise this web page for the user in three to five short spoken sentences: what it is and the facts that matter. No markdown, no links."
            out = brain.ask(emptyList(), "Page: ${src.title}\n\n" + paras.joinToString("\n").take(3600), sys, fast = true).getOrNull()?.trim()?.takeIf { it.length > 20 }
        }
        val summary = out ?: com.demon.nothingassistant.ai.Summarizer.summarize(paras.joinToString(" "), 520, 4, webQuery)
        com.demon.nothingassistant.action.WebInfo.continueFrom(paras, 0)
        history.addPair(text, summary, "chat")
        pendingSources = webSources; pendingQuery = webQuery
        respond(text, summary)
        return true
    }

    private fun verbOrdinal(n: Int) = listOf("first", "second", "third", "fourth", "fifth").getOrElse(n - 1) { "first" }
    private var webQuery: String? = null

    /** The news as a tidy list on screen (tap a story to open it); only the first few are read out. */
    private suspend fun readNews(text: String, topic: String) {
        haptics.lightTap()
        transition(AssistantState.THINKING, "Getting the news…", text)
        val items = com.demon.nothingassistant.action.WebInfo.newsItems(topic)
        if (items == null) { fail("I couldn't reach the news right now. Check your internet and try again.", text); return }
        if (items.isEmpty()) { fail(if (topic.isBlank()) "I couldn't find any headlines right now." else "I couldn't find any news about $topic.", text); return }
        val spoken = (if (topic.isBlank()) "Here are the top stories. " else "Here's the latest on $topic. ") +
            items.take(4).mapIndexed { i, h -> listOf("First", "Second", "Third", "Fourth")[i] + ": " + h.title.substringBeforeLast(" - ").trimEnd('.') + "." + (if (h.source.isNotEmpty()) " Reported by ${h.source}." else "") }.joinToString(" ") +
            if (items.size > 4) " The rest are on screen." else ""
        val list = items.map { com.demon.nothingassistant.core.WebSource(it.title, it.source.ifBlank { "news" }, it.link) }
        webSources = list; webQuery = null
        history.addPair(text, spoken, "chat")
        pendingSources = list; pendingTitle = if (topic.isBlank()) "TOP STORIES" else "NEWS · " + topic.uppercase().take(24)
        if (settings.memoryOn) com.demon.nothingassistant.ai.Mem.noteUse(text, topic = topic)
        respond(text, spoken)
    }

    /** "Summarize this screen": said the way a person would, not a list of the words on it. */
    private suspend fun summarizeScreen(text: String) {
        haptics.lightTap()
        transition(AssistantState.THINKING, "Reading the screen…", text)
        val snap = com.demon.nothingassistant.action.ScreenSummary.capture(context)
        if (snap == null) { fail("Turn on Accessibility in Phone control access so I can read the screen.", text); return }
        val content = com.demon.nothingassistant.action.ScreenSummary.content(snap.lines)
        var out: String? = null
        if (brain.configured()) {
            val sparse = content.joinToString(" ").length < 120
            val img = if (sparse && settings.aiVision) com.demon.nothingassistant.access.NothingAccess.instance?.let { runCatching { com.demon.nothingassistant.access.Ocr.screenJpeg(it) }.getOrNull() } else null
            if (content.isNotEmpty() || img != null) {
                val sys = "You are a voice assistant summarising the user's phone screen, as a person looking over their shoulder would. In two to four short spoken sentences say what kind of screen it is (app and page), what it is about, and the facts that matter (names, numbers, dates, the latest messages, what needs attention). Never list buttons, menus or labels, never say 'the screen shows the text'. Use the language of the content. No markdown."
                val body = if (content.isEmpty()) "Summarise this screen." else com.demon.nothingassistant.action.ScreenSummary.forAi(snap)
                out = brain.ask(emptyList(), body, sys, img, fast = true).getOrNull()?.trim()?.takeIf { it.length > 15 }
            }
        }
        if (out == null) out = com.demon.nothingassistant.action.ScreenSummary.offline(snap).ifBlank { null }
        if (out == null) { fail("There isn't enough on this screen to summarise.", text); return }
        history.addPair(text, out, "chat")
        respond(text, out)
    }

    /** Shows and speaks an answer, then opens the mic again for a follow-up. */
    private fun respond(text: String, rawReply: String) {
        val reply = com.demon.nothingassistant.ai.TextClean.decode(rawReply)
        val token = ++flow
        lastQ = text; lastReply = reply
        lastAnswer.value = LastAnswer(text, reply, pendingSources, pendingQuery, pendingTitle)
        lastWasWeb = pendingSources.isNotEmpty()
        lastShown = reply
        pendingSources = emptyList(); pendingQuery = null; pendingTitle = null
        transition(AssistantState.SPEAKING, "", text, reply = reply)
        haptics.veryLightTap()
        say(reply) { if (token == flow) afterReply() }
    }

    private fun afterReply() {
        lastActive = SystemClock.uptimeMillis()
        if ((((settings.followUp || settings.stayOpen) && sensibleToOpen(lastReply.trim().endsWith("?")) && replyInvitesMore()) || liveOn.value) && hasMicPermission()) {
            speakJob = scope.launch {
                delay(60)
                beginListening(Mode.FOLLOWUP)
            }
        } else {
            // Keep the window up long enough to read: lists and web answers stay a minute, long replies scale with their length.
            val n = lastReply.length
            val hold = when {
                lastWasWeb -> 60_000L
                n > 180 -> (n * 20L).coerceIn(6_000L, 40_000L)
                else -> 600L
            }
            resetJob = scope.launch {
                delay(hold)
                if (_ui.value.state == AssistantState.SPEAKING) transition(AssistantState.IDLE, "", "")
            }
        }
    }

    /** No spoken follow-up needed: the conversation just ends and the screen closes. */
    private fun endQuiet() {
        if (liveOn.value && !livePause.value && hasMicPermission()) { beginListening(Mode.FOLLOWUP); return }
        flow++
        lastActive = SystemClock.uptimeMillis()
        transition(AssistantState.IDLE, "", "")
    }

    // ---- Confirmations ----

    /** A quiet or unclear answer to a question is not a "no": listen again, up to twice, before giving up. */
    private fun relistenConfirm(): Boolean {
        if (_ui.value.pending == null || confirmTries >= 2) return false
        confirmTries++
        beginListening(Mode.CONFIRM)
        return true
    }

    private fun askConfirm(question: PendingConfirm, text: String) {
        confirmTries = 0
        val token = ++flow
        val pending = question.copy(deadline = SystemClock.uptimeMillis() + CONFIRM_MS)
        transition(AssistantState.CONFIRMING, "", text, pending = pending)
        haptics.lightTap()
        // No answer in time counts as "no": a yes / no about paying or sending must not wait around.
        confirmJob?.cancel()
        confirmJob = scope.launch {
            delay(CONFIRM_MS)
            val open = _ui.value.pending
            if (open != null && open.deadline == pending.deadline) { silenceInput(); decline(open) }
        }
        // With voice on, ask out loud, then listen for yes / no. Otherwise the buttons do the job.
        if (settings.speakReplies && voice.available) {
            voice.speak(pending.spoken) { if (token == flow) beginListening(Mode.CONFIRM) }
        }
    }

    private fun handleConfirmAnswer(text: String) {
        val pending = _ui.value.pending
        if (pending == null) {
            endQuiet()
            return
        }
        haptics.veryLightTap()
        when (Affirmation.classify(text)) {
            Affirmation.Answer.YES -> runPending(pending)
            Affirmation.Answer.NO -> decline(pending)
            Affirmation.Answer.OTHER -> {
                // Maybe they just gave a new command ("open YouTube"). Otherwise treat it as not agreeing.
                val c = IntentEngine.parse(text)
                if (c !is Command.Unknown && c !is Command.Question) process(text)
                else if (!relistenConfirm()) decline(pending)
            }
        }
    }

    private fun runPending(pending: PendingConfirm) {
        workJob?.cancel()
        flow++
        val text = _ui.value.transcript
        workJob = scope.launch {
            val c = pending.command
            if (c is Command.SendSms) prepareSms(c, text) else execute(c, text)
        }
    }

    private fun decline(pending: PendingConfirm) {
        val c = pending.command
        // A "no" to a step of a job ends that job.
        if (c is Command.Task && c.goal.startsWith("[resume]")) actions.jobs.drop()
        val text = _ui.value.transcript
        // "No": that guess was wrong, not the whole job. Look for another way instead of giving up.
        val rejected = when (c) { is Command.UiSwitch -> c.label; is Command.UiSmart -> if (c.approved) null else c.target; is Command.UiTap -> c.label; else -> null }
        if (rejected != null && rejected.isNotBlank() && text.isNotBlank() && !pending.declineMessage.contains("didn't tap")) {
            com.demon.nothingassistant.action.SmartUi.rejected.add(rejected.trim().lowercase())
            flow++
            haptics.lightTap()
            val retry: Command = if (brain.configured()) Command.Task("$text (the user said it is NOT “$rejected”: find the right one another way)")
            else IntentEngine.parse(text).takeIf { it !is Command.Unknown && it !is Command.Question } ?: Command.Task(text)
            workJob?.cancel()
            workJob = scope.launch { execute(retry, text) }
            return
        }
        // A wrong guess at a contact: ask who they meant.
        if (c is Command.SendSms || c is Command.Call) {
            awaitingApp = if (c is Command.SendSms) { n: String -> Command.SendSms(n, c.body) } else { n: String -> Command.Call(n) }
            val token = ++flow
            transition(AssistantState.SPEAKING, "", text, reply = "Okay, who did you mean?")
            say("Okay, who did you mean?") { if (token == flow) listenForMore() }
            return
        }
        if (pending.declineAsFailure) {
            fail(pending.declineMessage)
        } else {
            flow++
            haptics.cancel()
            speakStatus(pending.declineMessage)
            transition(AssistantState.IDLE, "", "")
        }
    }

    // ---- Results ----

    /** Commands that put another app in front, where the mic can't keep listening. */
    private fun opensAnotherApp(c: Command) = c is Command.Screen || (c is Command.Search && c.inBrowser) || c is Command.Navigate || c is Command.Call ||
        c is Command.ComposeSms || c === Command.Camera || c is Command.OpenSettings || c is Command.OpenSetting ||
        c is Command.OpenUrl || c is Command.Email || c is Command.AddEvent || c === Command.Wallpaper ||
        c === Command.ShowAlarms || c is Command.OpenApp || c is Command.LaunchPackage || c is Command.PlayMusic ||
        c is Command.UiTap || c is Command.UiFind || c is Command.UiType || c is Command.UiScroll || c is Command.GlobalAction || c === Command.ReadScreen

    /** Starting a song or video: the music is the answer, so stop listening and get out of the way. */
    private fun startsPlayback(c: Command): Boolean = c is Command.PlayMusic || c is Command.PlayIn || c is Command.UiPlayRandom ||
        (c is Command.Chain && c.steps.any { startsPlayback(it) })

    private fun playAndClose(launch: (() -> Unit)?) {
        stopEverything()
        inSession = false
        awaitingMore = false
        haptics.success()
        launch?.invoke()
        transition(AssistantState.IDLE, "", "")
    }

    // ---- When to listen again ----

    @Volatile private var listenCmd: Command? = null
    private var lastQ = ""
    private var lastReply = ""

    /** Jobs that are finished once done: nothing more to say about them, so the mic stays closed. */
    private fun isTerminal(c: Command): Boolean = when (c) {
        is Command.Chain -> c.steps.lastOrNull()?.let { isTerminal(it) } ?: false
        is Command.Flashlight, is Command.SetTimer, is Command.SetAlarm, is Command.Volume, is Command.Media, is Command.Brightness,
        is Command.Rotation, is Command.ScreenTimeout, is Command.Dnd, is Command.Ringer, is Command.LockScreen, is Command.KeepAwake,
        is Command.Toggle, is Command.SetValue, is Command.TimeNow, is Command.DateToday, is Command.Camera, is Command.TakePhoto,
        is Command.CopyText, is Command.SetDefaultAssistant, is Command.Reminder, is Command.AddEvent, is Command.InstallApp,
        is Command.UpdateApp, is Command.Call, is Command.ComposeSms, is Command.Navigate, is Command.UiSend, is Command.PlayMusic,
        is Command.PlayIn, is Command.UiPlayRandom, is Command.DeleteScreenshot, is Command.GlobalAction, is Command.SharePhoto,
        is Command.Wallpaper, is Command.Email, is Command.OpenUrl, is Command.UiSwitch -> true
        else -> false
    }

    /** After a finished task: listen again only when it needs an answer, or when something more is likely to follow (a step in a chain, an app just opened). */
    /** Windows opened by the assistant itself that nobody answered, lately. A few in a row means the user is done, so it stops opening them. */
    private var autoSilence = 0
    private var autoSilenceAt = 0L
    private fun noteSilentWindow() { autoSilence++; autoSilenceAt = SystemClock.uptimeMillis(); learnWindow(false) }

    // ---- Auto listening learns from what the user does ----
    private val listenPrefs by lazy { context.getSharedPreferences("listen_learn", Context.MODE_PRIVATE) }
    /** What kind of window is about to open: "q" (a question was asked), "chat" (a conversation is going), "task" (a job just finished), "reply" (an answer that may invite more). */
    private var nextKind = "reply"
    private var curKind = "reply"
    private var probe = 0
    /** The last thing the user gave was typed: they are at the keyboard, so the mic is not opened for them. */
    @Volatile private var lastInputTyped = false
    /** Windows answered in a row: while that goes on, the conversation is clearly alive. */
    private var hitStreak = 0

    /** Headphones or a Bluetooth device are connected: talking is easy and likely. */
    private fun handsFree(): Boolean = runCatching {
        val am = context.getSystemService(android.media.AudioManager::class.java)
        am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
        }
    }.getOrDefault(false)

    private fun timeSlot(): String = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) { in 5..11 -> "m"; in 12..17 -> "a"; in 18..22 -> "e"; else -> "n" }

    /** Remember whether the user answered the window the assistant opened by itself, for this kind of window and time of day. */
    private fun learnWindow(answered: Boolean) {
        hitStreak = if (answered) hitStreak + 1 else 0
        runCatching {
            val e = listenPrefs.edit()
            for (key in listOf("k_$curKind", "t_${timeSlot()}")) {
                var h = listenPrefs.getInt("${key}_h", 0); var m = listenPrefs.getInt("${key}_m", 0)
                if (answered) h++ else m++
                if (h + m > 30) { h /= 2; m /= 2 } // old habits fade
                e.putInt("${key}_h", h).putInt("${key}_m", m)
            }
            e.apply()
        }
    }

    /** Should an auto window open for this kind, given how often the user has replied to such windows? Questions are always allowed; others need a reply rate of about one in four. */
    private fun learnedAllows(kind: String): Boolean {
        if (kind == "q" || hitStreak >= 2) return true
        return runCatching {
            fun rate(key: String): Pair<Int, Float> { val h = listenPrefs.getInt("${key}_h", 0); val m = listenPrefs.getInt("${key}_m", 0); return (h + m) to (if (h + m == 0) 1f else h.toFloat() / (h + m)) }
            val (n1, r1) = rate("k_$kind"); val (n2, r2) = rate("t_${timeSlot()}")
            val free = handsFree()
            val bad = if (free) (n1 >= 8 && r1 < 0.12f) else (n1 >= 4 && r1 < 0.25f) || (n2 >= 6 && r2 < 0.18f)
            if (!bad) true else { probe++; probe % 6 == 0 } // now and then try again, in case habits changed
        }.getOrDefault(true)
    }

    /** Is it a sensible moment to open the mic by itself? Not with the screen off or locked, during a call, over music (unless a question was asked), or after several unanswered windows. */
    private fun sensibleToOpen(question: Boolean): Boolean {
        if (liveOn.value) return true
        val always = settings.listenMode == "always"
        if (lastInputTyped && !always) return false
        if (SystemClock.uptimeMillis() - autoSilenceAt > 10 * 60_000L) autoSilence = 0
        if (autoSilence >= 3 && !question && !always) return false
        return runCatching {
            val pm = context.getSystemService(android.os.PowerManager::class.java)
            val km = context.getSystemService(android.app.KeyguardManager::class.java)
            val am = context.getSystemService(android.media.AudioManager::class.java)
            when {
                !pm.isInteractive -> false
                km.isKeyguardLocked -> false
                am.mode == android.media.AudioManager.MODE_IN_CALL || am.mode == android.media.AudioManager.MODE_IN_COMMUNICATION || am.mode == android.media.AudioManager.MODE_RINGTONE -> false
                !question && !always && am.isMusicActive -> false
                else -> true
            }
        }.getOrDefault(true)
    }

    private fun smartListen(message: String): Boolean {
        val c = listenCmd
        listenCmd = null
        if (!sensibleToOpen(message.trim().endsWith("?"))) return false
        if (message.trim().endsWith("?") || Regex("\\b(which one|what should|who did you mean|say confirm|tell me which)\\b", RegexOption.IGNORE_CASE).containsMatchIn(message)) { nextKind = "q"; return true }
        if (settings.listenMode == "always") { nextKind = "task"; return true }
        nextKind = if (inSession) "chat" else "task"
        return !(c != null && isTerminal(c)) && learnedAllows(nextKind)
    }

    /** After an answer: keep listening for a question back, a long explanation, or a conversation already under way; not for a quick fact. */
    private fun replyInvitesMore(): Boolean {
        val r = lastReply.trim()
        if (r.endsWith("?") || r.endsWith("؟")) { nextKind = "q"; return true }
        if (lastWasWeb && settings.listenMode != "always") return false
        if (settings.listenMode == "always") { nextKind = "reply"; return true }
        nextKind = if (inSession) "chat" else "reply"
        return replyInvitesMoreRaw(r) && learnedAllows(nextKind)
    }

    private fun replyInvitesMoreRaw(r: String): Boolean {
        val closed = Regex("^(?:what(?:'s| is) the (?:time|date|day)|what time|what day|how much is|how many|calculate|convert|what(?:'s| is) \\d|battery|how(?:'s| is) the weather|who (?:is|was|wrote|invented)|when (?:is|was|did)|where (?:is|was)|what(?:'s| is) the capital)", RegexOption.IGNORE_CASE)
        val words = r.split(Regex("\\s+")).size
        if (closed.containsMatchIn(lastQ.trim()) && words <= 30 && !inSession) return false
        if (Regex("\\b(should i|what do you think|help me|explain|why|how do i|how can i|suggest|recommend|advice|tell me about|story|any ideas|options)\\b", RegexOption.IGNORE_CASE).containsMatchIn(lastQ)) return true
        if (inSession) return true
        return words >= 18 || lastQ.trim().split(Regex("\\s+")).size >= 8
    }

    private fun success(message0: String, transcript: String, askMore: Boolean = false) {
        val message = com.demon.nothingassistant.ai.Humanize.success(message0, transcript) { voice.gender() }
        val token = ++flow
        transition(AssistantState.SUCCESS, message, transcript)
        haptics.success()
        val again = smartListen(message)
        if ((settings.stayOpen || liveOn.value) && hasMicPermission() && (again || liveOn.value)) {
            // Say what was done, then keep the window open and wait for the next task.
            say(message) { if (token == flow) continueSession() }
            return
        }
        if (again && askMore && settings.followUp && settings.speakReplies && voice.available && hasMicPermission()) {
            // Say what was done, then ask if there is anything else, then listen.
            voice.speak(message) {
                if (token != flow) return@speak
                val question = Wrapup.askMore.random()
                val t2 = ++flow
                transition(AssistantState.SPEAKING, "", transcript, reply = question)
                voice.speak(question) { if (t2 == flow) listenForMore() }
            }
            return
        }
        speakStatus(message)
        scheduleIdle(1800)
    }

    /** Shows and speaks the reply, and starts the action (opening an app) the moment the voice begins, so the two line up. */
    private fun successLaunching(message0: String, transcript: String, launch: () -> Unit) {
        val message = com.demon.nothingassistant.ai.Humanize.success(message0, transcript) { voice.gender() }
        flow++
        transition(AssistantState.SUCCESS, message, transcript)
        haptics.success()
        val fired = java.util.concurrent.atomic.AtomicBoolean(false)
        val keepOpen = settings.stayOpen && hasMicPermission() && smartListen(message)
        val token = flow
        val go = {
            if (fired.compareAndSet(false, true)) {
                launch()
                // Bring the panel back while the app is still opening, so it is already there when the voice finishes.
                if (keepOpen) scope.launch {
                    delay(450)
                    if (token == flow && !MainActivity.resumed && !PanelActivity.visible) PanelActivity.show(context)
                }
            }
        }
        if (settings.speakReplies && voice.available) {
            voice.speak(message, { go() }, { if (keepOpen && token == flow) continueSession() })
            scope.launch {
                delay(160) // never hold the action back longer than this if the voice is slow to start
                go()
            }
        } else {
            go()
            if (keepOpen) scope.launch { delay(600); if (token == flow) continueSession() }
        }
        if (!keepOpen) scheduleIdle(1800)
    }

    /** Between tasks: put the window back over the current app if it was hidden, and listen for the next instruction. */
    private fun continueSession() {
        inSession = true
        val t = ++flow
        speakJob?.cancel()
        speakJob = scope.launch {
            if (!MainActivity.resumed && !PanelActivity.visible) {
                PanelActivity.show(context)
                var waited = 0
                while (!PanelActivity.visible && waited < 2200) { delay(40); waited += 40 }
                if (!PanelActivity.visible) { if (t == flow) endQuiet(); return@launch } // never listen with nothing on screen
                delay(40)
            }
            if (t == flow) beginListening(Mode.FOLLOWUP)
        }
    }

    private fun fail(message0: String, transcript: String = _ui.value.transcript, session: Boolean = false) {
        val message = com.demon.nothingassistant.ai.Humanize.failure(message0, transcript) { voice.gender() }
        val token = ++flow
        transition(AssistantState.FAILURE, message, transcript)
        haptics.failure()
        if (session && settings.stayOpen && hasMicPermission()) {
            // Say what went wrong, then stay open so the user can say what to do next.
            say(message) { if (token == flow) continueSession() }
            return
        }
        speakStatus(message)
        scheduleIdle(3200)
    }

    /** Speaks a short status line if voice replies are on. Never starts a follow-up. */
    private fun speakStatus(message: String) {
        if (settings.speakReplies && voice.available) voice.speak(message) {}
    }

    /** Speaks [text] (or, with voice off, waits roughly as long as it takes to read) and then runs [then]. */
    private fun say(text: String, then: () -> Unit) {
        if (settings.speakReplies && voice.available) {
            voice.speak(text, then)
        } else {
            speakJob = scope.launch {
                delay(minOf(8000L, 1500L + text.length * 35L))
                then()
            }
        }
    }

    private fun scheduleIdle(ms: Long) {
        resetJob?.cancel()
        resetJob = scope.launch {
            delay(ms)
            var waited = 0L
            while (voice.isSpeaking && waited < 240_000) { // let a spoken status finish, however long it is
                delay(150)
                waited += 150
            }
            val s = _ui.value.state
            if (s == AssistantState.SUCCESS || s == AssistantState.FAILURE) {
                if (liveOn.value && !livePause.value && hasMicPermission() && !(s == AssistantState.FAILURE && ++liveFails >= 3)) {
                    beginListening(Mode.FOLLOWUP) // live mode: straight back to listening
                } else {
                    transition(AssistantState.IDLE, "", "")
                }
            }
        }
    }

    init {
        actions.onProgress = { status -> transition(AssistantState.EXECUTING, status, _ui.value.transcript) }
        actions.announce = { msg -> if (settings.speakReplies && voice.available) voice.speak(msg) {} }
        voice.onNeuralReady = { prewarmVoice() }
        voice.onBargeIn = { bargeIn() }
        if (voice.neural.phase == NeuralVoice.Phase.READY) prewarmVoice()
    }

    /** Renders the short fixed replies (and "Opening <app>.") ahead of time so they start with no wait. */
    private fun prewarmVoice() {
        val model = voice.selectedModel()
        val apps = actions.appLabels().take(if (model?.heavy == true) 100 else 60).map { "Opening $it." }
        voice.prewarm(VoiceCatalog.staticPhrases + Wrapup.askMore + Wrapup.welcome + apps)
    }

    private fun transition(
        state: AssistantState,
        status: String,
        transcript: String,
        pending: PendingConfirm? = null,
        reply: String = "",
        micOpen: Boolean = false
    ) {
        // The small blob stays on screen for the whole of a task, so it can always be stopped or changed.
        if (state == AssistantState.EXECUTING) {
            trail.step(transcript, status)
            com.demon.nothingassistant.service.TaskBlob.show(context, trail)
            // While a job runs through other screens the big window steps aside: the bubble and its live caption show the work.
            if (!panelHidden && PanelActivity.visible && panelHideJob?.isActive != true) {
                panelHideJob = scope.launch {
                    delay(900)
                    if (_ui.value.state == AssistantState.EXECUTING && PanelActivity.visible && PanelActivity.hide()) panelHidden = true
                }
            }
        } else {
            // A task that stops to think (reading web results, say) is still the same task.
            if (state == AssistantState.THINKING && trail.active) {
                trail.step(trail.goal, status)
                com.demon.nothingassistant.service.TaskBlob.show(context, trail)
            } else if (trail.active) endTrail(state)
            else if (!com.demon.nothingassistant.service.TaskBlob.finishing) com.demon.nothingassistant.service.TaskBlob.hide()
            panelHideJob?.cancel()
            if (panelHidden) {
                panelHidden = false
                // The job is over: the window comes back with the result so it can be read.
                if (state != AssistantState.IDLE && !MainActivity.resumed) scope.launch { delay(200); if (!PanelActivity.visible) PanelActivity.show(context) }
            }
        }
        if (state == AssistantState.IDLE) { inSession = false; sessionBlank = 0; if (liveOn.value) livePause.value = true }
        if (liveOn.value) {
            when (state) {
                AssistantState.SPEAKING -> liveAdd(false, reply)
                AssistantState.SUCCESS -> liveAdd(false, status)
                AssistantState.FAILURE -> if (transcript.isNotBlank()) liveAdd(false, status)
                else -> Unit
            }
        }
        _ui.update {
            UiState(
                state = state,
                since = if (it.state == state) it.since else SystemClock.uptimeMillis(),
                transcript = transcript,
                status = status,
                reply = reply,
                pending = pending,
                micOpen = micOpen
            )
        }
    }
}
