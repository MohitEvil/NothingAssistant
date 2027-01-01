package com.demon.nothingassistant.intent

/**
 * "Enable the Chrome app", "disable Facebook in settings": turning whole apps on and off.
 * Only sentences that say an app is meant ("… app", "… in settings") are claimed here. A bare "enable Chrome"
 * stays a switch on screen, and is treated as an app only when an installed app has that name.
 */
object AppControlPhrases {
    private val I = RegexOption.IGNORE_CASE

    /** Words that name phone switches and features, never an app. */
    private val features = Regex(
        "\\b(wi[- ]?fi|wifi|bluetooth|blue tooth|location|gps|nfc|data|hotspot|tethering|airplane|aeroplane|flight mode|dark|light|theme|disturb|dnd|torch|flashlight|" +
            "rotation|rotate|saver|developer|debugging|vpn|roaming|captions?|animations?|notifications?|keyboard|brightness|volume|sound|vibrat\\w*|silent|sync|backup|" +
            "lock|screen|display|assistant|mode|permissions?|access)\\b", I
    )

    private val shape = Regex(
        "^(?:(?:please|can you|could you|go to (?:the )?settings and|open (?:the )?settings and)\\s+)*" +
            "(re-?enable|enable|disable|unfreeze|freeze|activate|deactivate|turn on|switch on)\\s+(?:the\\s+|my\\s+)?(.+?)" +
            "(\\s+(?:app|application))?" +
            "(\\s+(?:in|from|via|through|inside|using)\\s+(?:the\\s+)?(?:phone\\s+|system\\s+|android\\s+)?(?:settings?|apps?(?: list)?)(?:\\s+app)?)?$", I
    )

    /** "Chrome is disabled, we have to enable it". */
    private val isOff = Regex("^(?:the\\s+|my\\s+)?(.+?)(?:\\s+app)?\\s+(?:is|has been|got)\\s+(?:disabled|frozen)\\b.*\\b(?:enable|unfreeze|turn (?:it )?on)\\b.*$", I)

    fun parse(s: String): Command? {
        val t = s.trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
        isOff.find(t)?.let { m ->
            val name = m.groupValues[1].trim()
            if (name.split(' ').size <= 3 && !features.containsMatchIn(name) && name.lowercase() !in setOf("it", "this", "that")) return Command.AppAction(AppOp.ENABLE, name)
        }
        val m = shape.find(t) ?: return null
        val verb = m.groupValues[1].lowercase()
        val name = m.groupValues[2].trim()
        val saysApp = m.groupValues[3].isNotEmpty()
        val inSettings = m.groupValues[4].isNotEmpty()
        val plainSwitch = verb == "turn on" || verb == "switch on"
        if (!saysApp && !(inSettings && !plainSwitch)) return null
        if (name.isEmpty() || name.split(' ').size > 4 || features.containsMatchIn(name) || name.lowercase() in setOf("it", "this", "that", "them")) return null
        val off = verb.startsWith("dis") || verb.startsWith("deact") || verb == "freeze"
        return Command.AppAction(if (off) AppOp.DISABLE else AppOp.ENABLE, name)
    }
}
