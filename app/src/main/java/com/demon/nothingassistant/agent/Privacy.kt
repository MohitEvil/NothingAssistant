package com.demon.nothingassistant.agent

/** What never leaves the phone: card and ID numbers, one-time codes and keys are blanked before screen text is sent to the AI. */
object Privacy {
    private val card = Regex("(?<![\\d])(?:\\d[ -]?){12,18}\\d(?![\\d])")
    private val aadhaar = Regex("(?<![\\d])\\d{4}[ -]\\d{4}[ -]\\d{4}(?![\\d])")
    private val pan = Regex("\\b[A-Z]{5}\\d{4}[A-Z]\\b")
    private val secret = Regex("\\b(?:sk|rk|pk|gsk)[-_][A-Za-z0-9_-]{16,}|\\bgh[pousr]_[A-Za-z0-9]{20,}|\\bAIza[0-9A-Za-z_-]{30,}|\\bAKIA[0-9A-Z]{16}\\b")
    private val account = Regex("\\b((?:a/c|acct|account)(?: ?(?:no|number))?\\.?\\s*[:#-]?\\s*)([Xx*]*\\d[Xx*\\d]{5,17})", RegexOption.IGNORE_CASE)
    private val codeWords = Regex("\\b(?:otp|one[- ]?time|verification|security code|login code|passcode|cvv|pin)\\b|ओटीपी", RegexOption.IGNORE_CASE)
    private val code = Regex("(?<![\\d₹$.,/:-])\\d{3,8}(?![\\d/:-])(?![.,]\\d)")

    private val privateApps = Regex(
        "bank|\\.upi|upi\\.|paytm|phonepe|nbu\\.paisa|bhim|mobikwik|freecharge|dreamplug|lotusintouch|snapwork\\.hdfc|csam\\.icici|axis\\.mobile|msf\\.kbank|" +
            "1password|onepassword|bitwarden|lastpass|keepass|dashlane|proton\\.android\\.pass|authenticator|aegis|authy",
        RegexOption.IGNORE_CASE
    )

    /** Banking, payment, password and code apps: their screen is never sent as a picture. */
    fun privateApp(pkg: String): Boolean = privateApps.containsMatchIn(pkg)

    fun mask(s: String): String {
        if (s.length < 3) return s
        var t = s
        if (codeWords.containsMatchIn(t)) t = code.replace(t, "[code]")
        t = card.replace(t) { if (luhn(it.value)) "[card number]" else it.value }
        t = aadhaar.replace(t, "[ID number]")
        t = pan.replace(t, "[ID number]")
        t = secret.replace(t, "[secret key]")
        t = account.replace(t) { it.groupValues[1] + "[account number]" }
        return t
    }

    private fun luhn(value: String): Boolean {
        val d = value.filter { it.isDigit() }
        if (d.length !in 13..19) return false
        var sum = 0
        for ((i, c) in d.reversed().withIndex()) {
            var n = c - '0'
            if (i % 2 == 1) { n *= 2; if (n > 9) n -= 9 }
            sum += n
        }
        return sum % 10 == 0
    }
}
