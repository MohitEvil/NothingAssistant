package com.demon.nothingassistant.agent

/** The steps of the task in hand and how long each one took, ready to be drawn anywhere. */
class TaskTrail(private val now: () -> Long) {

    class Step(val text: String, val startedAt: Long) {
        var endedAt = 0L
        var times = 1
        fun ms(at: Long): Long = (if (endedAt > 0L) endedAt else at) - startedAt
        fun label(): String = if (times > 1) "$text ×$times" else text
    }

    private val all = ArrayList<Step>()
    private var startedAt = 0L
    private var endedAt = 0L

    var goal = ""
        private set
    /** "2/5" while the job follows a plan, else empty. */
    var plan = ""
        private set
    /** Looking at the screen or waiting for the AI, between two moves. */
    var thinking = false
        private set
    var active = false
        private set
    /** Goes up on every change, so a view knows when to lay itself out again. */
    var version = 0
        private set

    val steps: List<Step> @Synchronized get() = ArrayList(all)

    /** A new status line from the running task. Starts a task if none is running. */
    @Synchronized
    fun step(task: String, status: String) {
        val t = now()
        if (!active) {
            all.clear(); plan = ""; goal = task.trim().removePrefix(ScreenAgent.GUIDE); startedAt = t; endedAt = 0L; active = true
        }
        version++
        var s = status.trim()
        PLAN.find(s)?.let { plan = it.groupValues[1]; s = s.substring(it.value.length) }
        s = s.trimEnd('…', '.', ' ')
        if (s.isEmpty() || THINKING.containsMatchIn(s)) { thinking = true; return }
        val wasThinking = thinking
        thinking = false
        val last = all.lastOrNull()
        if (last != null && last.text == s) {
            // The same move again after another look at the screen counts; a repeated status line doesn't.
            if (wasThinking) last.times++
            return
        }
        last?.let { it.endedAt = t }
        all.add(Step(s, t))
        while (all.size > MAX_STEPS) all.removeAt(0)
    }

    @Synchronized
    fun finish() {
        if (!active) return
        val t = now()
        all.lastOrNull()?.let { if (it.endedAt == 0L) it.endedAt = t }
        endedAt = t
        active = false
        thinking = false
        version++
    }

    fun elapsed(at: Long = now()): Long = (if (active) at else endedAt) - startedAt

    companion object {
        const val MAX_STEPS = 40
        private val PLAN = Regex("^(\\d{1,2}/\\d{1,2}) · ")
        private val THINKING = Regex("^(?:reading the screen|looking at the screen|thinking|asking the ai|the ai needs|understanding|working (?:on|it|through)|show me how)", RegexOption.IGNORE_CASE)

        /** "0.9 s", "12 s", "1:05". */
        fun span(ms: Long): String {
            val v = ms.coerceAtLeast(0L)
            return when {
                v < 9_950L -> ((v + 50) / 100).let { "${it / 10}.${it % 10} s" }
                v < 59_500L -> "${(v + 500) / 1000} s"
                else -> ((v + 500) / 1000).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }
            }
        }
    }
}
