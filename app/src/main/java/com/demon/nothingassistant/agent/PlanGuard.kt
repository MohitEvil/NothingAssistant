package com.demon.nothingassistant.agent

import com.demon.nothingassistant.intent.Command

/**
 * A small model can pick a wrong tool ("change default assistant to Google" -> update_app Google).
 * Before a plan from Needle or the cloud runs, every step that changes something must be backed by words the user actually said.
 */
object PlanGuard {
    private val I = RegexOption.IGNORE_CASE
    private fun has(t: String, rx: String) = Regex(rx, I).containsMatchIn(t)

    private fun flat(c: Command): List<Command> = if (c is Command.Chain) c.steps.flatMap { flat(it) } else listOf(c)

    fun ok(text: String, plan: Command): Boolean {
        val t = text.lowercase()
        // A few words with nothing to do in them are talk or a mishearing, not an order.
        if (t.trim().split(Regex("\\s+")).size <= 4 && !com.demon.nothingassistant.intent.Habits.looksLikeOrder(t)) return false
        for (c in flat(plan)) {
            val good = when (c) {
                is Command.InstallApp -> has(t, "\\b(install|download|get|add|setup|set up)\\b")
                is Command.UpdateApp -> has(t, "\\b(update|upgrade|updates)\\b")
                is Command.Call -> has(t, "\\b(call|dial|ring|phone|contact)\\b")
                is Command.SendSms, is Command.ComposeSms, is Command.UiMessage, is Command.UiSend -> has(t, "\\b(message|msg|text|sms|send|tell|say|reply|whatsapp|telegram|write|type|dm)\\b")
                is Command.Priv -> has(t, "\\b(clear|force|kill|revoke|remove|disable|enable|turn|switch|reset|animation|storage|permission|permissions|audit|location|cache|data|wifi|wi-fi|bluetooth|airplane|mobile)\\b")
                // A timer, alarm or reminder must have been asked for. "set screen time out to 15 seconds" is not a 15 second timer.
                is Command.SetTimer -> has(t, "\\b(timers?|countdown|count down|stopwatch|remind|reminder)\\b")
                is Command.SetAlarm -> has(t, "\\b(alarms?|wake|remind|reminder|snooze)\\b")
                is Command.Reminder -> has(t, "\\b(remind|reminder|remember|alert me|tell me to)\\b")
                is Command.Flashlight -> has(t, "\\b(flash ?light|torch|flash|light|lamp)\\b")
                is Command.Volume -> has(t, "\\b(volume|loud|louder|quiet|quieter|mute|unmute|sound|silent|ring|media|alarm|call|notification)\\b")
                is Command.Brightness -> has(t, "\\b(bright|brighter|brightness|dim|dimmer|light|darker|screen|display)\\b")
                is Command.ScreenTimeout -> has(t, "\\b(screen|display|time ?out|sleep|off|lock|awake|backlight)\\b")
                is Command.Dnd -> has(t, "\\b(dnd|disturb|silent|quiet|focus|mute)\\b")
                is Command.Rotation -> has(t, "\\b(rotat|auto.?rotate|portrait|landscape|orientation)")
                // "Listen to me" is not a request for music.
                is Command.PlayIn -> has(t, "\\b(play|put on|stream|watch|chalao|bajao|sunao|song|songs|music|gaana|video)\\b|\\blisten to (?!me\\b)")
                is Command.DeleteScreenshot -> has(t, "\\b(delete|remove|erase|trash)\\b")
                is Command.AppAction -> has(t, "\\b(uninstall|remove|force|stop|clear|cache|info|details|kill|enable|disable|freeze|unfreeze|activate|deactivate|turn on|switch on)\\b")
                else -> true
            }
            if (!good) return false
        }
        return true
    }
}
