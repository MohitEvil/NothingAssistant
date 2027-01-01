package com.demon.nothingassistant.intent

/** "Show me how to…": the person wants to learn it, not have it done for them. */
object GuidePhrases {
    /** [explicit] when they asked to be shown, rather than just asking how. */
    class Ask(val task: String, val explicit: Boolean)

    private val I = RegexOption.IGNORE_CASE
    private val shown = Regex("^(?:(?:please|hey|can you|could you)\\s+)*(?:show me how (?:to|i can|do i)|guide me (?:to|through|on how to|how to)|walk me through|teach me (?:how )?to|point out how to)\\s+(.{3,})$", I)
    private const val VERBS = "(?:turn|switch|enable|disable|change|set|add|remove|delete|connect|disconnect|pair|block|unblock|hide|send|share|update|install|uninstall|clear|reset|open|find|check|mute|unmute|create|record|take|schedule|back ?up|forward|pin|archive|download|upload|lock|unlock)"
    private val how = Regex("^how (?:do (?:i|we|you) |can (?:i|we|you) |to )($VERBS\\b.{2,})$", I)
    private val kaise = Regex("^.{2,}\\bkaise\\b.*?(?:kar(?:e|en|ein|u|un|oon|te hai|te hain|na hai)|lagaye|lagau|badle|badlu|hataye|hatau|bheje|bheju)$", I)
    private val kaise2 = Regex("^.{2,}\\b(?:kaise (?:kare|karte) (?:sikhao|batao|dikhao)|karna (?:sikhao|dikhao))$", I)
    private val onPhone = Regex("\\b(settings?|phone|apps?|wi-?fi|bluetooth|hotspot|wallpaper|ringtone|notifications?|screen|battery saver|sim|mobile data|lock|password|fingerprint|alarm|dark mode|brightness|storage|update|permission|language|keyboard|whatsapp|instagram|youtube|telegram|gmail|chrome|maps|camera|glyph|widget|backup|account|vpn|nfc|tethering|airplane|do not disturb|contact|sms|status|reel|story|snapchat|facebook|screenshot)\\b", I)

    private const val CHANGES = "(?:turn|switch|enable|disable|change|set|add|remove|connect|disconnect|pair|forget|block|unblock|hide|mute|unmute|clear|reset|lock|unlock|allow|deny|activate|deactivate|show|stop)"
    private val order = Regex("^(?:(?:please|hey|now|can you|could you)\\s+)*$CHANGES\\b.{2,}$", I)
    private val broken = Regex("\\bis (?:turned off|switched off|disabled|off)\\b.*\\b(?:enable|turn (?:it )?on)\\b", I)

    private val phoneThings = Regex("\\b(developer|debugging|refresh rate|font|display|sound|vibration|gesture|theme|navigation|location|network|sync|privacy|security|accessibility|default|timeout|sleep|data|volume|rotation|animation)\\b", I)

    /** An order to change something on the phone: the kind of job that written steps can finish. */
    fun task(raw: String): Boolean {
        val t = raw.trim().trimEnd('.', '!', '?')
        return (order.matches(t) || broken.containsMatchIn(t)) && (onPhone.containsMatchIn(t) || phoneThings.containsMatchIn(t))
    }

    fun parse(raw: String): Ask? {
        val t = raw.trim().trimEnd('.', '!', '?')
        shown.find(t)?.let { return Ask(it.groupValues[1].trim(), true) }
        if (!onPhone.containsMatchIn(t)) return null
        how.find(t)?.let { return Ask(it.groupValues[1].trim(), false) }
        if (kaise.matches(t) || kaise2.matches(t)) return Ask(t, false)
        return null
    }
}
