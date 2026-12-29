package com.demon.nothingassistant.core

import android.os.SystemClock
import com.demon.nothingassistant.intent.Command

/** The assistant's visible states. The UI mirrors real events, never arbitrary timers. */
enum class AssistantState {
    IDLE,
    LISTENING,
    RECOGNIZING,
    THINKING,
    SPEAKING,
    CONFIRMING,
    EXECUTING,
    SUCCESS,
    FAILURE
}

/** How long a yes / no question waits before it counts as "no". */
const val CONFIRM_MS = 30_000L

/** A question the user must answer (yes / no, by voice or by tapping) before [command] runs. */
data class PendingConfirm(
    val title: String,
    val detail: String,
    val spoken: String,
    val command: Command,
    val declineMessage: String,
    /** True shows the decline as a failure ("couldn't find the app"); false just says it and closes. */
    val declineAsFailure: Boolean = true,
    /** uptimeMillis at which an unanswered question counts as "no". */
    val deadline: Long = 0L
)

/** The last thing the assistant said, kept on screen after it finishes speaking so it can be copied, shared or followed up. */
/** One web result shown under an answer: tap to open it. */
data class WebSource(val title: String, val domain: String, val url: String, val snippet: String = "")

data class LastAnswer(val question: String, val answer: String, val sources: List<WebSource> = emptyList(), val query: String? = null, val title: String? = null)

data class UiState(
    val state: AssistantState = AssistantState.IDLE,
    /** uptimeMillis when [state] was entered; lets one-shot animations (check, shake) time themselves. */
    val since: Long = SystemClock.uptimeMillis(),
    /** What the user said (live while recognizing). */
    val transcript: String = "",
    /** Short status line under the glyph. */
    val status: String = "",
    /** The assistant's spoken answer, shown while SPEAKING. */
    val reply: String = "",
    val pending: PendingConfirm? = null,
    /** True while the microphone is open, including when listening for a yes / no. */
    val micOpen: Boolean = false
)
