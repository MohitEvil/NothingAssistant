package com.demon.nothingassistant.intent

/**
 * Advice about a job that just went wrong: "you can see it right there", "it's called Chrome browser",
 * "if you see All apps, every app is already listed". Said after a task, it steers that task instead of starting a chat.
 */
object TaskHint {
    private val shape = Regex(
        "^(?:(?:no|nope|hey|bro|dude|ok|okay|but|so|arre)[ ,]+)*(?:" +
            "(?:you|u) (?:could|can|should|need to|have to|must|didn'?t|are not|aren'?t)\\b|" +
            "(?:try|just) (?:open|opening|go|going|tap|tapping|click|clicking|search|searching|scroll|scrolling)\\b|" +
            "if (?:you|u) (?:see|look|go|open|scroll|check)\\b|" +
            "it(?:'?s| is) (?:named|called|right|there|under|inside|in the|listed)\\b|" +
            "there(?:'?s| is) (?:a|an|the)\\b|" +
            "(?:that|this)(?:'?s| is) (?:wrong|not (?:it|right|that))|not that\\b|wrong (?:one|app|button|place)\\b|" +
            "look (?:at|for|under|in|inside)\\b|" +
            "the (?:button|option|app|switch|toggle) (?:is|you)\\b" +
            ")", RegexOption.IGNORE_CASE
    )

    fun matches(text: String): Boolean {
        val t = text.trim().replace('’', '\'')
        return t.length >= 8 && shape.containsMatchIn(t)
    }
}
