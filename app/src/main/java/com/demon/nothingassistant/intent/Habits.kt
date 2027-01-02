package com.demon.nothingassistant.intent

/**
 * How the person wants things answered. "For weather, open the Weather app", said in English or Hinglish,
 * "check it on the weather app", "that's not accurate": heard here, before anything is run.
 */
object Habits {
    enum class Kind { SERVICE, APP, WEB }

    data class Way(val kind: Kind, val app: String? = null) {
        fun code() = when (kind) { Kind.APP -> "app:" + app.orEmpty(); Kind.WEB -> "web"; Kind.SERVICE -> "service" }

        companion object {
            fun of(code: String?): Way? = when {
                code == null -> null
                code == "web" -> Way(Kind.WEB)
                code == "service" -> Way(Kind.SERVICE)
                code.startsWith("app:") && code.length > 4 -> Way(Kind.APP, code.substring(4))
                else -> null
            }
        }
    }

    data class Rule(val topic: String, val way: Way)

    private val I = RegexOption.IGNORE_CASE

    private val hindi = listOf(
        "जब भी" to "whenever", "मौसम" to "weather", "वेदर" to "weather", "समाचार" to "news", "खबर" to "news", "ऐप" to "app", "एप" to "app",
        "खोलकर" to "open", "खोलना" to "open", "खोलो" to "open", "बताना" to "tell", "बताओ" to "tell", "अभी" to "abhi", "पूछूं" to "ask", "पूछूँ" to "ask",
        "सुनो" to "suno"
    )

    private val spoken = listOf(
        "\\b(?:vedar|wedar|veder|weder|vedhar|wether|mausam|mosam|mousam)\\b" to "weather",
        // The recogniser often writes "weather" as "whether".
        "\\b(ask|about|for|the|tell|check) whether\\b" to "$1 weather",
        "\\bwhether app\\b" to "weather app",
        "\\bjab bhi\\b" to "whenever",
        "\\bjab (?:main|mai|mein)\\b" to "when i",
        "\\b(?:puchu|puchun|puchoon|poochu|poochun|poochoon|puchhu|puchhun|poochha|poochhun|pucha|puchha|puche|poocha|pooche)\\b" to "ask",
        "\\b(?:kholke|khol ke|khol kar|kholkar|khol do|kholo|kholna|khol|open karo|open karna|open kar do|open karke)\\b" to "open",
        "\\b(?:batana|bataana|batao|bata do|batado|bata|sunao|dikhao)\\b" to "tell",
        "\\b(?:dekh ?kar|dekh ?ke|dekho|dekhna)\\b" to "look",
        "\\b(?:vahan|wahan|udhar|usme|usmein|us mein) se\\b" to "from there",
        "\\bna ?ki\\b" to "not",
        "\\b(?:abhi|abhee)\\b" to "now",
        "\\b(?:ke liye|ke baare mein|ke baare me|ke bare mein|ke bare me)\\b" to "for"
    ).map { Regex(it.first, I) to it.second }

    /** [raw] with Hindi words and the recogniser's spellings put into plain English. */
    fun plain(raw: String): String {
        var s = raw.trim().trimEnd('.', '!', '?', '।').lowercase().replace('’', '\'')
        for ((from, to) in hindi) s = s.replace(from, " $to ")
        for ((rx, to) in spoken) s = rx.replace(s, to)
        return s.replace(Regex("[,;]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    private val topics = listOf(
        "weather" to Regex("\\b(?:weather|temperature|forecast|raining|umbrella|humidity|air quality|aqi)\\b|\\brain (?:today|tomorrow|now)\\b|\\bwill it rain\\b"),
        "news" to Regex("\\b(?:news|headlines)\\b"),
        "scores" to Regex("\\b(?:score|scores|who won|ipl)\\b"),
        "prices" to Regex("\\b(?:price of|gold rate|silver rate|petrol|diesel|share price|stock price|exchange rate|bitcoin)\\b")
    )

    /** What [p] (already [plain]) is about, when it is something that changes by the hour. */
    fun topic(p: String): String? = topics.firstOrNull { it.second.containsMatchIn(p) }?.first

    private const val NOT_NAMES = "the|this|that|a|an|my|your|any|some|which|another|other|same|open|in|on|from|use|using|to|of|is|it|and|new|weather's"
    private const val NAME = "(?!(?:$NOT_NAMES)\\b)([\\p{L}\\p{N}]{2,20})"
    private const val THE = "(?:the |my |your )?"

    private val avoid = Regex("\\b(?:don'?t|do not|never|stop|quit) (?:use|using|open|opening|check|checking)\\b.{0,20}\\bapp\\b|\\bapp (?:mat|nahi|nahin)\\b")
    private val appCues = listOf(
        "\\b(?:check|see|look|read|get|find|tell|show|search)\\b.{0,24}?\\b(?:on|in|from|using|with) $THE$NAME app\\b",
        "\\b(?:use|using) $THE$NAME app\\b",
        "\\b(?:open|check) $THE$NAME app\\b.{0,40}?\\b(?:from there|and (?:tell|see|look|read|say|check)|tell)\\b",
        // Hindi puts the app first: "weather app open hai aur from there …".
        "\\b$NAME app\\b.{0,30}?\\b(?:open|look|from there|tell|se)\\b",
        "^(?:no )?(?:from|on|in|using|with) $THE$NAME app$"
    ).map { Regex(it) }

    // "…and not from web services": what is ruled out must not count as asked for.
    private val ruledOut = Regex("\\b(?:not|never|instead of|rather than)(?: from| on| the| using| a)* (?:web ?services?|web|internet|google|online)(?: se)?\\b|\\b(?:web ?services?|web|internet|google) (?:se )?(?:nahi|nahin|mat)\\b")
    private val web = Regex("\\bgoogle (?:it|that)\\b|\\b(?:on|from|in) (?:the )?(?:web|internet|google)\\b|\\b(?:search|check|look)(?: it| that| this)?(?: up)? online\\b|\\bweb search\\b|\\b(?:google|web|internet) se\\b")
    private val service = Regex("\\buse (?:the )?(?:weather )?(?:service|api|web ?services?)\\b")

    /** The way of finding out that [p] asks for, if it names one. */
    fun how(p: String): Way? {
        if (avoid.containsMatchIn(p)) return Way(Kind.SERVICE)
        val left = ruledOut.replace(p, " ")
        for (rx in appCues) rx.find(left)?.let { return Way(Kind.APP, it.groupValues[1]) }
        if (service.containsMatchIn(left)) return Way(Kind.SERVICE)
        if (web.containsMatchIn(left)) return Way(Kind.WEB)
        return null
    }

    private val filler = setOf(
        "no", "not", "please", "plz", "ok", "okay", "hey", "just", "instead", "check", "see", "look", "read", "get", "find", "tell", "show", "search", "use", "using",
        "open", "it", "that", "this", "me", "on", "in", "from", "with", "there", "the", "my", "your", "a", "app", "and", "then", "again", "now", "up", "online",
        "web", "internet", "google", "bro", "you", "should", "can", "do", "go", "via", "se", "hai", "kar", "kya", "ko", "aur"
    )

    /** True when [p] is nothing but a way of finding out, so it is about whatever was asked last. */
    fun bare(p: String): Boolean {
        val app = how(p)?.app
        return p.split(' ').none { it.isNotBlank() && it !in filler && it != app }
    }

    private val standing = Regex("\\b(?:whenever|every ?time|each time|from now on|next time|always|when i (?:ask|say)|i told you|kaha tha)\\b|\\bfor (?:the )?(?:weather|news|scores?)\\b.{0,20}\\buse\\b|\\buse\\b.{0,30}\\bapp for\\b")

    /**
     * "Whenever I ask about the weather, use the Weather app." [lastApp] is what "use it" points to.
     */
    fun teach(p: String, lastApp: String?): Rule? {
        if (!standing.containsMatchIn(p)) return null
        val topic = topic(p) ?: return null
        val way = how(p)
            ?: Regex("\\b$NAME app\\b").find(ruledOut.replace(p, " "))?.let { Way(Kind.APP, it.groupValues[1]) }
            ?: if (Regex("\\buse (?:it|that)\\b|\\b(?:open|check) it\\b").containsMatchIn(p)) Way(Kind.APP, lastApp ?: topic) else null
        return way?.let { Rule(topic, it) }
    }

    private val wrong = Regex(
        "\\b(?:that'?s|that is|it'?s|it is|this is|you'?re|you are|answer is) (?:not (?:even )?(?:accurate|correct|right|true)|(?:totally |completely |so )?(?:wrong|incorrect|inaccurate|outdated|old data|fake))\\b" +
            "|^(?:no )?(?:wrong|not accurate|not correct|incorrect|galat|galat hai)$|\\bnot (?:even )?accurate\\b|\\bare you (?:stupid|dumb|mad)\\b|\\b(?:chutiya|bewakoof|pagal) (?:hai|ho)\\b"
    )
    fun complaint(p: String): Boolean = wrong.containsMatchIn(p)

    private val repeated = Regex("\\bthat'?s what i(?:'m| am| was| have been|'ve been)? (?:telling|saying|asking|told|said)\\b|\\bthat is what i (?:am |was )?(?:telling|saying|asking|told|said)\\b|\\bi (?:already |just )?told you\\b|\\b(?:wahi|vahi) to\\b")
    fun again(p: String): Boolean = repeated.containsMatchIn(p)

    private val hark = Regex("^(?:after |hey |ok |okay |please )?(?:listen to me|listen|meri baat suno|meri suno|suno)(?: now| please| first)?$")
    fun attention(p: String): Boolean = hark.matches(p)

    private val asking = Regex("\\b(?:now|today|tonight|tomorrow|tell|kaisa|kya|how is|how's|what'?s|what is|current)\\b")
    /** A question about the weather as it is, not about weather in general. */
    fun asksWeather(p: String): Boolean = Regex("\\b(?:weather|temperature|forecast)\\b").containsMatchIn(p) && asking.containsMatchIn(p)

    private val current = Regex("\\b(?:latest|right now|currently|as of now|today'?s|live|this (?:week|morning|evening)|breaking|recent(?:ly)?)\\b")
    /** True when a model's memory can't answer [p]: it has to be looked up. */
    fun needsFresh(p: String): Boolean = topic(p) != null || current.containsMatchIn(p)

    /** The next thing to try when [was] didn't satisfy. */
    fun next(topic: String, was: Way): Way = when {
        topic != "weather" -> if (was.kind == Kind.WEB) Way(Kind.SERVICE) else Way(Kind.WEB)
        was.kind == Kind.SERVICE -> Way(Kind.APP, "weather")
        was.kind == Kind.APP -> Way(Kind.WEB)
        else -> Way(Kind.SERVICE)
    }

    private val doing = Regex(
        "\\b(?:open|close|play|pause|stop|send|call|set|turn|switch|show|search|find|take|go|read|reply|message|text|add|create|make|remind|enable|disable|install|uninstall|update|delete|remove|clear|increase|decrease|raise|lower|mute|unmute|scroll|tap|click|type|listen|watch|stream|book|order|navigate|start|check|get|put|change|lock|share|copy|record|save|wake|on|off|up|down|full|max|min|higher|lower|brighter|louder|quieter|kholo|karo|bhejo|chalao|bajao|lagao|band|chalu|batao|dikhao|sunao|jalao|bujhao|badhao|ghatao|apri|chiudi|manda|chiama|metti|accendi|spegni)\\b|खोलो|करो|भेजो|चलाओ|बजाओ|लगाओ|बंद|चालू|बताओ|दिखाओ"
    )
    /** False for a few words with nothing to do in them ("life is hot"): most likely misheard or just talk. */
    fun looksLikeOrder(raw: String): Boolean = doing.containsMatchIn(raw.lowercase())
}
