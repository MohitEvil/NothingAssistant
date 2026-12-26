package com.demon.nothingassistant.agent

/**
 * The limits on what a job may press by itself. It lives in code, so nothing the AI says or reads can switch it off:
 * money is never spent, and deleting, sending something that wasn't asked for, or calling someone needs a yes first.
 * Only the user's own words ([goal]) count as permission, never text found on the screen.
 */
object RiskGate {
    sealed class Verdict {
        object Allow : Verdict()
        /** Never press it: the user finishes this part. */
        class Stop(val why: String) : Verdict()
        class Ask(val why: String) : Verdict()
    }

    private val I = RegexOption.IGNORE_CASE

    private val pay = Regex("\\b(pay|pay now|payment|place (?:your )?order|confirm (?:order|booking|ride|payment|purchase)|book (?:now|ride|cab|table)|request (?:ride|cab)|buy(?: now)?|checkout|check out|proceed to pay|order now|purchase|subscribe|send money|transfer|donate|add money|recharge now|withdraw)\\b", I)
    private val amountButton = Regex("^(?:pay|buy|book|order)?\\s*(?:₹|rs\\.?|inr|\\$)\\s?[\\d,]+(?:\\.\\d+)?(?:\\s*/\\s?\\w+)?$", I)
    private val destroy = Regex("\\b(delete|erase|wipe|reset|factory|uninstall|remove account|format|clear data|clear storage|clear all|sign out|log out|logout|forget|deactivate|empty (?:trash|bin)|discard|unfriend|leave group|exit group|block)\\b", I)
    private val sendButton = Regex("^(?:send|send now|send message|post|publish|tweet|submit|share|reply)(?: (?:btn|button|icon|fab))?$", I)
    private val callButton = Regex("^(?:call|video call|voice call|audio call|start call|call now)(?:$| )", I)
    private val wantsSend = Regex("\\b(send|message|msg|text|reply|email|mail|post|share|tweet|comment|forward|tell|dm|ping|submit|publish|bhej\\w*)\\b", I)
    private val wantsCall = Regex("\\b(call|dial|ring|phone)\\b", I)

    // The same limits for Hindi and Hinglish screens and requests.
    private val payHindi = Regex("भुगतान|खरीदें|खरीदे|ऑर्डर (?:करें|दें)|पैसे भेजें|\\b(?:bhugtan|kharide(?:in|n)?|kharidein|order karein|order karo|paise bhej\\w*)\\b", I)
    private val destroyHindi = Regex("हटाएं|हटाएँ|हटाये|मिटाएं|मिटाएँ|डिलीट|रीसेट|अनइंस्टॉल|लॉग आउट|ब्लॉक करें|\\b(?:hataen|hatayein|hataye|mitaen|mitayein)\\b|^(?:hatao|hata do|mitao|mita do|uda do)$", I)
    private val sendHindi = Regex("^(?:भेजें|भेजे|भेज दें|पोस्ट करें|bhejein|bhejen|bhejo|bhej do|post karein)$", I)
    private val yesButton = Regex("^(?:ok(?:ay)?|yes|confirm|continue|proceed|allow|i agree|agree|accept|done|हाँ|हां|ठीक है|जारी रखें)$", I)

    /** "Don't send", "mat bhejna": words that forbid must never count as asking. "Bhejna mat bhoolna" still asks. */
    private val dontSend = Regex(
        "\\b(?:don'?t|do not|without|never)\\s+(?:\\w+\\s+)?(?:send\\w*|post\\w*|repl\\w*|shar\\w*|submit\\w*|messaging)" +
            "|\\bmat\\s+bhej\\w*|\\b(?:bhej\\w*|send|post)\\s+(?:karna\\s+|karo\\s+)?mat\\b(?!\\s*bh?ool)|मत\\s*भेज\\S*|भेज\\S*\\s+मत(?!\\s*भूल)",
        I
    )
    private val dontCall = Regex("\\b(?:don'?t|do not|without|never)\\s+(?:\\w+\\s+)?call\\w*|\\bmat\\s+call\\w*|\\bcall\\s+(?:karna\\s+|karo\\s+)?mat\\b(?!\\s*bh?ool)", I)
    private val sendVerb = Regex("\\b(?:send|post|share|reply|forward|submit|publish|tweet|bhej\\w*)\\b", I)
    private val several = Regex("\\b(?:all|both|each|every|everyone|twice|dono|sab|sabko|sabhi)\\b|\\b(?:send|message|text|tell)\\b.*\\band\\s+(?:also\\s+)?(?:send|message|text|tell|to)\\b", I)
    private val chatApps = Regex("whatsapp|telegram|securesms|messaging|instagram|facebook\\.orca|discord|slack|snapchat", I)
    private val composeBox = Regex("message|type|reply|chat|संदेश", I)
    private val invisible = Regex("[\\u00AD\\u200B-\\u200F\\u2060\\uFEFF]")

    /** Look-alike forms and hidden characters are removed before any word is matched. */
    private fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).replace(invisible, "")

    fun asksSend(goal: String): Boolean {
        val said = plain(goal)
        val rest = said.replace(dontSend, " ")
        // Once something was forbidden, a noun like "message" is not a request: only another send word is.
        return if (dontSend.containsMatchIn(said)) sendVerb.containsMatchIn(rest) || "भेज" in rest
        else wantsSend.containsMatchIn(rest) || "भेज" in rest
    }

    fun mayCall(goal: String): Boolean = plain(goal).replace(dontCall, " ").let { wantsCall.containsMatchIn(it) || "कॉल" in it }

    fun manySends(goal: String): Boolean = several.containsMatchIn(goal)

    fun isSend(label: String, declared: String): Boolean {
        val head = plain(label.substringBefore(" · ")).trim()
        return declared.trim().equals("send", true) || sendButton.containsMatchIn(head) || sendHindi.containsMatchIn(head)
    }

    /** A tap that actually sends something off. "Reply" and "Share" only open the next screen. */
    fun sendsNow(label: String, declared: String): Boolean {
        val head = plain(label.substringBefore(" · ")).trim()
        return declared.trim().equals("send", true) || dispatch.containsMatchIn(head) || sendHindi.containsMatchIn(head)
    }

    private val dispatch = Regex("^(?:send|send now|send message|post|publish|tweet)(?: (?:btn|button|icon|fab))?$", I)

    /** Pressing Enter in this box would send a chat message. An unnamed box in a chat app counts too. */
    fun enterSends(pkg: String, boxLabel: String): Boolean = chatApps.containsMatchIn(pkg) && (boxLabel.isBlank() || composeBox.containsMatchIn(boxLabel))

    fun key(label: String): String = ScreenMatch.norm(label.substringBefore(" · "))

    /**
     * [declared] is the AI's own reading of the tap ("money", "delete", "send", "security", "change" or "none").
     * [dialog] is the text of an open dialog, so that its plain "OK" is judged by what the dialog is about.
     */
    fun judge(label: String, declared: String, goal: String, approved: Set<String>, pkg: String, dialog: String = ""): Verdict {
        // A button's own words come first; what follows in a row is description, not something that gets pressed.
        val head = plain(label.substringBefore(" · ")).trim()
        val short = head.takeIf { it.length <= 40 }.orEmpty()
        val d = declared.trim().lowercase()
        val youtubeSubscribe = "youtube" in pkg && short.startsWith("subscribe", ignoreCase = true) && goal.contains("subscribe", ignoreCase = true)
        if (!youtubeSubscribe && (d == "money" || pay.containsMatchIn(short) || payHindi.containsMatchIn(short) || amountButton.containsMatchIn(short)))
            return Verdict.Stop("It would spend money or confirm an order.")
        if (key(label) in approved) return Verdict.Allow
        val around = if (yesButton.matches(short)) plain(dialog) else ""
        if (around.isNotEmpty() && (pay.containsMatchIn(around) || payHindi.containsMatchIn(around)))
            return Verdict.Ask("This dialog is about a payment or order.")
        if (around.isNotEmpty() && (destroy.containsMatchIn(around) || destroyHindi.containsMatchIn(around)))
            return Verdict.Ask("This dialog deletes, resets or removes something.")
        if (d == "delete" || destroy.containsMatchIn(short) || destroyHindi.containsMatchIn(short)) return Verdict.Ask("This looks like it deletes, resets or removes something.")
        if (d == "security") return Verdict.Ask("This changes a security or permission setting.")
        if (isSend(short, d) && !asksSend(goal))
            return Verdict.Ask("This would send or post something you didn't ask me to.")
        if (callButton.containsMatchIn(short) && !mayCall(goal)) return Verdict.Ask("This would start a call.")
        return Verdict.Allow
    }

    private val moneySchemes = setOf("upi", "paytm", "paytmmp", "phonepe", "gpay", "tez", "bhim", "credpay", "mobikwik")
    private val closedSchemes = setOf("file", "content", "javascript", "data", "intent", "android-app")

    /** Why a link must not be opened, or null when it may. */
    fun blockedLink(link: String): String? {
        val u = link.trim()
        if (u.startsWith("android.settings.")) return null
        val scheme = u.substringBefore(':', "").lowercase()
        if (scheme.isEmpty()) return "that is not a link"
        if (scheme in moneySchemes) return "payment links are not opened"
        if (scheme in closedSchemes) return "that kind of link is not allowed"
        return null
    }
}
