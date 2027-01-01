package com.demon.nothingassistant.agent

/** One thing to do on screen, read out of written instructions. */
data class Step(val kind: Kind, val target: String = "", val times: Int = 1) {
    enum class Kind { SETTINGS, APP, TAP, ON, OFF, USER }
}

/**
 * Reads written instructions, either a path ("Settings → Apps → Chrome → Enable") or a numbered list, into steps.
 * Only "open", "tap" and "turn on/off" are understood. Anything else in the text is ignored, so whatever a web page
 * or a model writes can never become more than a tap on a named thing.
 */
object Steps {
    private const val MAX = 10
    private val I = RegexOption.IGNORE_CASE
    private val arrow = Regex("\\s*(?:→|➜|⟶|›|»|->|=>|\\s>\\s)\\s*")
    private val bullet = Regex("^(?:step\\s*\\d+\\s*[:.)]|\\d{1,2}\\s*[.)]|[-*•·])\\s*", I)
    private val verbs = "(?:tap|click|press|select|choose|open|go to|go into|navigate to|head to|find|search for and tap|scroll (?:down )?(?:to|and (?:tap|select|find|choose|open)))"
    private val sentenceBreak = Regex("(?<=[a-z)\"”])\\.\\s+(?=(?:then |now |next )?$verbs\\b|turn |toggle |switch |enable |disable )|,?\\s+(?:and )?then\\s+|\\s+and\\s+(?=(?:tap|click|press|select|choose|open|turn|toggle)\\b)", I)
    private val chatter = Regex("^(?:you(?:'ll| will| should| can| may|r)?\\b|this |that |it |note\\b|tip\\b|done\\b|here\\b|these |alternatively\\b|if you |after |once |to )", I)
    private val optional = Regex("\\bif (?:prompted|asked|required|needed|any)\\b", I)
    private val secret = Regex("^(?:enter|type|confirm|verify|unlock|authenticate|scan)\\b.*\\b(?:pin|password|passcode|pattern|fingerprint|otp|face)\\b", I)
    private val settingsRoot = Regex("^(?:open|go to|go into|go back to|return to|launch|head to|navigate to|tap|in)?\\s*(?:the |your |on your )?(?:phone(?:'s)? |system |android |device )?settings(?: app| menu| screen)?(?: on your (?:phone|device))?$", I)
    private val moving = Regex("^(?:scroll|swipe)(?: (?:up|down|to the (?:bottom|top)))?(?: a (?:bit|little))?$|^(?:go back|wait)(?: a (?:moment|second))?$", I)
    private val buttons = setOf("enable", "disable", "disable app", "force stop", "ok", "clear cache", "clear storage", "uninstall", "allow", "storage", "storage & cache", "storage and cache")
    private val numbers = mapOf("two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10)
    private val times = Regex("\\b(\\d{1,2}|${numbers.keys.joinToString("|")})\\s+times\\b|\\brepeatedly\\b", I)

    fun parse(text: String): List<Step> {
        val clean = text.replace("**", "").replace("__", "").replace("`", "").replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        val lines = clean.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val listed = lines.filter { bullet.containsMatchIn(it) }
        val source = if (listed.size >= 2) listed.map { it.replace(bullet, "") }
        else listOfNotNull(lines.firstOrNull { arrow.containsMatchIn(it) }?.replace(bullet, ""))
        val out = ArrayList<Step>()
        for (line in source) {
            // Full stops inside the line separate sentences; a path in it separates levels.
            for (sentence in line.split(sentenceBreak)) for (part in sentence.split(arrow)) {
                val s = step(part, first = out.isEmpty()) ?: continue
                val last = out.lastOrNull()
                if (last != null && last.kind == s.kind && last.target.equals(s.target, true)) continue
                out.add(s)
                if (s.kind == Step.Kind.USER || out.size >= MAX) return out
            }
        }
        return out
    }

    private fun step(part: String, first: Boolean): Step? {
        var t = part.trim().trimEnd('.', ':', ';', ',', '!').replace(Regex("\\s*\\([^)]*\\)"), "").trim()
        t = t.replace(Regex("^(?:(?:first|then|now|next|finally|and|also|in settings,?)[ ,]+)+", I), "")
        // "…: Settings" at the end of a sentence that leads into a path.
        t = t.substringAfterLast(": ").trim()
        if (t.isEmpty() || t.length > 90 || optional.containsMatchIn(t) || chatter.containsMatchIn(t)) return null
        if (secret.containsMatchIn(t)) return Step(Step.Kind.USER)
        // Moving about is the runner's own job.
        if (moving.matches(t)) return null
        if (settingsRoot.matches(t)) return Step(Step.Kind.SETTINGS)

        var count = 1
        times.find(t)?.let { m ->
            count = m.groupValues[1].let { n -> n.toIntOrNull() ?: numbers[n.lowercase()] ?: 7 }.coerceIn(1, 10)
            t = t.removeRange(m.range).trim()
        }

        if (first) Regex("^(?:open|launch|start)\\s+(?:the )?(.+?)(?:\\s+app)?$", I).find(t)?.let { m ->
            val name = m.groupValues[1].trim()
            if (name.split(' ').size <= 3) return Step(Step.Kind.APP, name)
        }
        val tapped = Regex("^$verbs\\s+(?:on\\s+)?(.+)$", I).find(t)?.groupValues?.get(1)
        val bare = name(tapped ?: t) ?: return null
        if (bare.lowercase() in buttons) return Step(Step.Kind.TAP, bare, count)

        if (tapped == null) {
            Regex("^(?:turn on|switch on|toggle on|enable|activate)\\s+(.+)$", I).find(t)?.let { m -> return name(m.groupValues[1])?.let { Step(Step.Kind.ON, it) } }
            Regex("^(?:turn off|switch off|toggle off|disable|deactivate)\\s+(.+)$", I).find(t)?.let { m -> return name(m.groupValues[1])?.let { Step(Step.Kind.OFF, it) } }
            Regex("^(?:turn|switch|toggle|set)\\s+(.+?)\\s+(on|off)$", I).find(t)?.let { m ->
                return name(m.groupValues[1])?.let { Step(if (m.groupValues[2].equals("on", true)) Step.Kind.ON else Step.Kind.OFF, it) }
            }
            // A level in a path is a short name, not a sentence.
            if (bare.split(' ').size > 5) return null
        }
        if (bare.equals("settings", true)) return Step(Step.Kind.SETTINGS)
        return Step(Step.Kind.TAP, bare, count)
    }

    /** "the “Build number” option to open it" -> "Build number". Null when nothing name-like is left. */
    private fun name(raw: String): String? {
        var x = raw.trim().replace(Regex("[\"“”‘’]"), "").replace(Regex("^'|'$"), "")
        x = x.replace(Regex("\\s+(?:to (?:open|turn|enable|disable|see|view|access|finish|confirm|continue)\\b.*|(?:at|near) the (?:bottom|top)\\b.*|from the list\\b.*|and (?:tap|then|select)\\b.*)$", I), "")
        x = x.replace(Regex("^(?:the|your|a)\\s+", I), "")
        x = x.replace(Regex("\\s+(?:option|button|menu|tab|section|row|icon|entry|toggle|switch|page|screen)$", I), "").trim().trimEnd('.', ',')
        return x.takeIf { it.length in 2..48 && it.split(' ').size <= 7 }
    }

    fun show(steps: List<Step>): String = steps.joinToString(" → ") {
        when (it.kind) {
            Step.Kind.SETTINGS -> "Settings"
            Step.Kind.APP -> "Open ${it.target}"
            Step.Kind.ON -> "Turn on ${it.target}"
            Step.Kind.OFF -> "Turn off ${it.target}"
            Step.Kind.USER -> "your PIN"
            Step.Kind.TAP -> it.target + if (it.times > 1) " ×${it.times}" else ""
        }
    }

    fun encode(steps: List<Step>): String = steps.joinToString("\n") { "${it.kind}|${it.times}|${it.target}" }

    fun decode(text: String): List<Step> = text.lines().mapNotNull { line ->
        val p = line.split('|', limit = 3)
        if (p.size < 3) return@mapNotNull null
        val kind = Step.Kind.values().firstOrNull { it.name == p[0] } ?: return@mapNotNull null
        Step(kind, p[2], p[1].toIntOrNull() ?: 1)
    }

    /** Things a guide may only press when the request itself asked for them. */
    private val harmful = listOf(
        "factory|erase|wipe|format" to "factory|erase|wipe|format",
        "\\breset\\b" to "\\breset",
        "\\b(?:delete|remove)\\b" to "\\b(?:delete|remove|forget|unpair|clear)",
        "\\buninstall\\b" to "\\b(?:uninstall|remove|delete)",
        "clear (?:storage|data|all)" to "\\b(?:clear|erase|delete)",
        "sign ?out|log ?out|remove account" to "sign ?out|log ?out|remove .*account",
        "\\b(?:pay|buy|purchase|subscribe|send money|place order)\\b" to "(?!)",
        "oem unlock|bootloader" to "oem|bootloader"
    ).map { Regex(it.first, I) to Regex(it.second, I) }

    fun safe(goal: String, steps: List<Step>): Boolean = steps.none { s -> harmful.any { (what, asked) -> what.containsMatchIn(s.target) && !asked.containsMatchIn(goal) } }

    private val same = listOf(
        setOf("apps", "apps and notifications"),
        setOf("see all apps", "all apps", "app info", "see all app info", "manage apps"),
        setOf("about phone", "about device"),
        setOf("software information", "software info"),
        setOf("network and internet", "wi fi and internet", "network"),
        setOf("developer options", "developer settings"),
        setOf("storage and cache", "storage")
    )

    private fun norm(s: String) = s.lowercase().replace("&", " and ").replace(Regex("\\d+"), " ").replace(Regex("[^\\p{L} ]"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * How well a label on screen stands for the name in a step: 100 the same, 96 another word for it, about 88 the same with
     * a word or two more, 0 not it. Counts are ignored, so "See all 142 apps" is "See all apps".
     */
    fun match(target: String, label: String): Int {
        val a = norm(target)
        val b = norm(label)
        if (a.isEmpty() || b.isEmpty()) return 0
        if (a == b) return 100
        if (same.any { a in it && b in it }) return 96
        val wa = a.split(' ')
        val wb = b.split(' ')
        return if (wa.size >= 2 && wb.containsAll(wa) && wb.size <= wa.size + 2) 90 - (wb.size - wa.size) * 2 else 0
    }
}
