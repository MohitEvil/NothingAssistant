package com.demon.nothingassistant.ai

/**
 * The offline voice of the assistant: the same fact said the way a person would say it, with a little variety and no repeats
 * back to back. It only rewords short stock lines ("Done.", "Opening X.", "I couldn't find…"); anything else (answers, summaries,
 * questions) passes through untouched. No model, no network, so it costs nothing.
 */
object Humanize {
    private val last = HashMap<String, Int>()

    private fun pick(key: String, options: List<String>): String {
        if (options.size == 1) return options[0]
        var i = options.indices.random()
        repeat(4) { if (i == last[key]) i = options.indices.random() }
        last[key] = i
        return options[i]
    }

    private val hinglish = Regex("\\b(?:karo|kar do|kardo|kholo|chalu|band karo|lagao|bhejo|dikhao|batao|sunao|bajao|mujhe|mera|meri|abhi|jaldi|zara|nahi|haan|theek|bhai|yaar|kya)\\b", RegexOption.IGNORE_CASE)
    private val please = Regex("\\b(?:please|pls|kindly|zara)\\b", RegexOption.IGNORE_CASE)
    private val thanks = Regex("\\b(?:thanks|thank you|thx|shukriya|dhanyavaad)\\b", RegexOption.IGNORE_CASE)

    /** raha/rahi for the voice in use; unknown stays masculine, the assistant's common default in Hindi. */
    private fun ing(gender: String) = if (gender == "female") "rahi" else "raha"

    /** A stock success line said more naturally. [user] is what the person said (to mirror their language), [gender] the voice's. */
    fun success(msg: String, user: String, gender: () -> String = { "" }): String {
        val m = msg.trim()
        if (m.isEmpty() || m.contains('?') || m.length > 90) return msg
        val hi = hinglish.containsMatchIn(user)
        val g = if (hi) runCatching(gender).getOrDefault("") else ""
        val polite = please.containsMatchIn(user)
        Regex("^Done\\.?$", RegexOption.IGNORE_CASE).find(m)?.let {
            return if (hi) pick("done_hi", listOf("Ho gaya.", "Kar diya.", "Theek hai, ho gaya."))
            else pick("done", listOf("Done.", "All set.", "Okay, done.", "There you go.", "Done, just like that.", "Sorted."))
        }
        Regex("^Opening (.{1,50}?)[.…]*$").find(m)?.let { r ->
            val x = r.groupValues[1]
            return if (hi) pick("open_hi", listOf("$x khol ${ing(g)} hoon.", "Ji, $x khol ${ing(g)} hoon.", "Abhi $x khol deta hoon.".let { if (g == "female") "Abhi $x khol deti hoon." else it }))
            else pick("open", (if (polite) listOf("Sure, opening $x.") else emptyList()) + listOf("Opening $x.", "Sure, opening $x.", "On it. Opening $x.", "Okay, $x coming right up.", "Here's $x.", "Opening $x for you."))
        }
        Regex("^Calling (.{1,40}?)[.…]*$").find(m)?.let { r ->
            val x = r.groupValues[1]
            return if (hi) pick("call_hi", listOf("$x ko call kar ${ing(g)} hoon.", "Ji, $x ko call lagata hoon.".let { if (g == "female") "Ji, $x ko call lagati hoon." else it }))
            else pick("call", listOf("Calling $x.", "Okay, calling $x.", "Calling $x now.", "Ringing $x."))
        }
        if (Regex("^Copied\\.?$").matches(m)) return if (hi) "Copy kar diya." else pick("copied", listOf("Copied.", "Copied it.", "Got it, copied."))
        if (Regex("^Sharing it\\.?$").matches(m)) return pick("share", listOf("Sharing it.", "Okay, sharing it.", "Sending it over to share."))
        if (Regex("^Okay, cancelled\\.?$").matches(m)) return pick("cancel", listOf("Okay, cancelled.", "No problem, cancelled.", "Alright, I've dropped it."))
        if (thanks.containsMatchIn(user) && m.length < 40 && !m.contains(' ')) return m
        return msg
    }

    /** A stock failure line said the way a person would own up to it. */
    fun failure(msg: String, user: String, gender: () -> String = { "" }): String {
        val m = msg.trim()
        if (m.isEmpty() || m.contains('?') || m.length > 140) return msg
        val hi = hinglish.containsMatchIn(user)
        Regex("^I couldn't find an app called (.+?)\\.?$").find(m)?.let { r ->
            val x = r.groupValues[1]
            return if (hi) pick("noapp_hi", listOf("Mujhe $x naam ka app nahi mila.", "$x naam ka koi app nahi dikha."))
            else pick("noapp", listOf("Hmm, I couldn't find an app called $x. Is it installed?", "I can't find an app called $x on this phone.", "There's no app called $x here, as far as I can see."))
        }
        Regex("^I couldn't (find|open|do|reach|read|turn|set|change|get)\\b(.*)$").find(m)?.let { r ->
            val rest = r.groupValues[1] + r.groupValues[2]
            return pick("couldnt", listOf("Sorry, I couldn't $rest", "Hmm, I couldn't $rest", "I couldn't $rest", "I tried, but I couldn't $rest"))
        }
        Regex("^I can't see (.+)$").find(m)?.let { r ->
            return pick("cantsee", listOf("I can't see ${r.groupValues[1]}", "Hmm, I can't see ${r.groupValues[1]}", "I don't see ${r.groupValues[1]}"))
        }
        if (Regex("^Not something I can do here\\.?$").matches(m)) return pick("notdo", listOf("That's not something I can do from here.", "Sorry, I can't do that one from here.", "I can't do that here, sorry."))
        if (Regex("^Nothing to scroll here\\.?$").matches(m)) return pick("noscroll", listOf("Nothing to scroll here.", "There's nothing more to scroll.", "This page doesn't scroll any further."))
        if (Regex("^That didn't work on this screen\\.?$").matches(m)) return pick("didnt", listOf("That didn't work on this screen.", "Hmm, that didn't do anything here.", "That didn't take on this screen."))
        return msg
    }
}
