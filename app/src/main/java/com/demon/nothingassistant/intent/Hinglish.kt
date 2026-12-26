package com.demon.nothingassistant.intent

/** A few everyday Hinglish screen phrases, put into the words the offline grammar knows. Whole sentences only. */
object Hinglish {
    private val rules = listOf(
        "(?:thoda |thora )?(?:neeche|niche) (?:ko )?(?:scroll )?(?:karo|kar do|jao)" to "scroll down",
        "(?:thoda |thora )?(?:upar|uper) (?:ko )?(?:scroll )?(?:karo|kar do|jao)" to "scroll up",
        "(?:wapas|waapas|peeche|piche) (?:jao|jaao|chalo)" to "go back",
        "home (?:screen )?(?:pe |par )?(?:jao|jaao|chalo|chale jao)" to "go home",
        "screenshot (?:lo|le lo|lelo|lijiye)" to "take a screenshot",
        "(.+?) (?:pe|par) (?:click|tap) (?:karo|kar do)" to "tap $1",
        "(.+?) (?:ko )?(?:dabao|dabado|daba do)" to "tap $1"
    ).map { Regex(it.first, RegexOption.IGNORE_CASE) to it.second }

    fun toEnglish(s: String): String {
        val t = s.trim()
        for ((rx, to) in rules) {
            val m = rx.matchEntire(t) ?: continue
            return if (m.groupValues.size > 1) to.replace("$1", m.groupValues[1]) else to
        }
        return s
    }
}
