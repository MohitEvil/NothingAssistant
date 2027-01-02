package com.demon.nothingassistant.intent

/**
 * Is the person asking something, or telling the phone to do something? Pure string checks, no model, microseconds.
 *
 * The fixed grammar is loose on purpose (it catches "control panel" anywhere), which is right for "open the control panel"
 * and wrong for "does CMF support separate notification and control panels". A question never runs a phone action;
 * it only keeps the read-only answers the grammar gives on purpose (time, battery, weather, "is bluetooth on").
 */
object Ask {
    enum class Kind { COMMAND, QUESTION, UNSURE }

    private val I = RegexOption.IGNORE_CASE

    private val fillers = Regex("^(?:(?:hey|hi|hello|ok|okay|so|um|uh|well|and|then|also|assistant|yo)[,]?\\s+)+", I)

    /** "can you open…", "could you please…", "i want you to…", "please…": a request in question clothes. */
    private val polite = Regex("^(?:(?:can|could|would|will|may)\\s+(?:you|u)\\s+(?:please\\s+|kindly\\s+|just\\s+)?(?!tell me|explain|say\\b|know|help me understand|recommend|suggest|give me (?:an? )?(?:idea|answer|explanation)|describe|define)|(?:i|we)\\s+(?:want|need|would like|'d like|wanna)\\s+(?:you\\s+)?to\\s+(?!know|understand|ask|learn)|please\\b|kindly\\b|do me a favou?r|go ahead and|let'?s\\b|i'?d like you to|you (?:should|can|could|must) (?:now )?(?:open|turn|set|call|play|go|start|take|send))", I)

    private val commandVerbs = Regex("^(?:open|launch|start|run|call|dial|ring|text|message|msg|send|reply|play|pause|resume|stop|skip|next|previous|turn|switch|set|increase|decrease|raise|lower|reduce|mute|unmute|silence|enable|disable|toggle|take|capture|click|tap|press|hold|double|long|scroll|swipe|zoom|go|back|home|close|exit|quit|kill|install|update|uninstall|delete|remove|clear|cancel|snooze|remind|wake|search|google|find|locate|show|read|share|copy|paste|cut|navigate|record|create|add|save|schedule|book|order|connect|disconnect|pair|lock|unlock|restart|reboot|shut|put|bring|summari[sz]e|translate|download|upload|rotate|flip|type|write|enter|submit|keep|stay|wait|change|dim|brighten|speak|say|repeat|undo|redo|check|look|list|tell|give|get|make|let|try|use|ask|forward|archive|mark|pin|unpin|silent|vibrate|flash|sync|backup|cast|mirror|print|screenshot)\\b", I)

    /** Words that begin a question. "do not disturb" and "how about…" are not questions. */
    private val interrogative = Regex("^(?:what|what's|whats|whatis|why|how|when|where|where's|wheres|who|whom|whose|which|is|isn't|isnt|are|aren't|arent|was|wasn't|were|am|do|does|did|don't|doesn't|didn't|has|have|had|hasn't|haven't|should|shall|shouldn't|can|can't|cant|could|couldn't|will|won't|would|wouldn't|may|might|must|explain|define|describe|compare|difference between|meaning of|is it possible|tell me (?:about|why|how|what|who|when|where|if)|do you know|any idea|i wonder|i'?m curious|just curious|curious)\\b", I)
    private val notQuestionStart = Regex("^(?:do not disturb|do not|don'?t disturb|how about|what about|what if i|is it possible to (?:turn|open|set|call|play|go|start|take|send|switch|enable|disable)|will you please|can you please)\\b", I)
    private val tellMe = Regex("^tell me (?:the )?(?:time|date|weather|news|battery|joke|a joke|my)\\b", I)

    private fun clean(text: String): String =
        fillers.replace(text.trim().replace('’', '\'').replace(Regex("\\s+"), " "), "").trim()

    fun kind(text: String): Kind {
        val l = clean(text)
        if (l.isEmpty()) return Kind.UNSURE
        if (polite.containsMatchIn(l)) return Kind.COMMAND
        if (tellMe.containsMatchIn(l)) return Kind.COMMAND
        if (notQuestionStart.containsMatchIn(l)) return Kind.UNSURE
        val q = l.endsWith("?")
        // "what"/"how" etc. beat a command verb in the same sentence only at the very start, so a verb start is checked first
        // unless it is a verb that is also a question opener ("tell me why…", "explain…", "describe…").
        if (interrogative.containsMatchIn(l)) return Kind.QUESTION
        if (commandVerbs.containsMatchIn(l)) return Kind.COMMAND
        if (q) return Kind.QUESTION
        return Kind.UNSURE
    }

    /** Read-only answers the grammar gives on purpose; these are fine to run for a question ("what's my battery?"). */
    private fun readsOnly(c: Command): Boolean = when (c) {
        is Command.Battery, is Command.TimeNow, is Command.DateToday, is Command.Status, is Command.Weather, is Command.News,
        is Command.ReadSms, is Command.UiFind, is Command.Find, is Command.Summarize, is Command.Say, is Command.ReadScreen,
        is Command.ReadClipboard, is Command.ShowAlarms, is Command.Agenda, is Command.Nav, is Command.Navigate,
        is Command.Question, is Command.Unknown, is Command.Undo -> true
        is Command.Checklist -> c.op == "READ" || c.op == "LEFT" || c.op == "LISTS"
        is Command.Notif -> c.op == NotifOp.SUMMARY || c.op == NotifOp.READ || c.op == NotifOp.READ_NTH || c.op == NotifOp.FROM || c.op == NotifOp.WHO || c.op == NotifOp.HISTORY || c.op == NotifOp.NEEDS_REPLY
        is Command.Notifications -> !c.clear
        is Command.AppAction -> c.op == AppOp.INFO
        else -> false
    }

    /**
     * True when the grammar matched an ACTION but the sentence is a question ("does X support the notification panel?"):
     * the action must not run, it goes to the answer path instead.
     */
    fun distrust(text: String, grammar: Command): Boolean {
        if (readsOnly(grammar)) return false
        // "Do it again" is an order, short as it is.
        if (grammar is Command.Chain || grammar is Command.UiRepeat) return false
        val l = clean(text)
        // "where is developer options": a request to be taken there, handled by the settings map and the grammar.
        if (Regex("^(?:where(?:'s| is| are)|how do i (?:get to|find|open|reach))\\b", I).containsMatchIn(l)) return false
        return kind(text) == Kind.QUESTION
    }

    /** A question with nothing the grammar knows: no planner, no screen agent, straight to answering. */
    fun answerOnly(text: String, grammar: Command): Boolean =
        grammar is Command.Unknown && kind(text) == Kind.QUESTION &&
            !Regex("^(?:where(?:'s| is| are)|how do i (?:get to|find|open|reach)|which (?:app|setting))\\b", I).containsMatchIn(clean(text))
}
