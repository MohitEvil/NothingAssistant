package com.demon.nothingassistant.action

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Quick answers from the web without an AI: Google News headlines, DuckDuckGo and Wikipedia. */
object WebInfo {
    private fun get(url: String, timeout: Int = 6000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeout
            c.readTimeout = timeout
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) NothingAssistant/1.0")
            c.setRequestProperty("Accept-Language", "en")
            if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }

    private fun unescape(s: String): String = s
        .replace("<![CDATA[", "").replace("]]>", "")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        .replace(Regex("<[^>]+>"), " ").let { com.demon.nothingassistant.ai.TextClean.decode(it) }

    class Headline(val title: String, val source: String, val link: String = "")

    private fun feed(url: String): List<Headline> {
        val xml = get(url, 7000)
        val out = ArrayList<Headline>()
        for (m in Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL).findAll(xml)) {
            val item = m.groupValues[1]
            var title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(item)?.groupValues?.get(1)?.let(::unescape) ?: continue
            var source = Regex("<source[^>]*>(.*?)</source>", RegexOption.DOT_MATCHES_ALL).find(item)?.groupValues?.get(1)?.let(::unescape).orEmpty()
            if (source.isNotEmpty() && title.endsWith(" - $source")) title = title.removeSuffix(" - $source")
            else if (source.isEmpty() && title.contains(" - ")) { source = title.substringAfterLast(" - "); title = title.substringBeforeLast(" - ") }
            val link = Regex("<link>(.*?)</link>", RegexOption.DOT_MATCHES_ALL).find(item)?.groupValues?.get(1)?.trim().orEmpty()
            out.add(Headline(title.trim(), source.trim(), link))
        }
        return out
    }

    /** Different stories, not the same one from ten outlets. */
    private fun distinct(list: List<Headline>, n: Int): List<Headline> {
        val out = ArrayList<Headline>()
        val seen = ArrayList<Set<String>>()
        for (h in list) {
            val words = h.title.lowercase(Locale.ROOT).split(Regex("\\W+")).filter { it.length > 3 }.toSet()
            if (words.isEmpty()) continue
            if (seen.any { o -> val common = o.intersect(words).size; common.toDouble() / minOf(o.size, words.size) > 0.55 }) continue
            seen.add(words)
            out.add(h)
            if (out.size >= n) break
        }
        return out
    }

    /** The distinct top stories for [topic] (the front page when blank), or null when the news can't be reached. */
    suspend fun newsItems(topic: String, count: Int = 10): List<Headline>? = withContext(Dispatchers.IO) {
        val region = "hl=en-IN&gl=IN&ceid=IN:en"
        val url = if (topic.isBlank()) "https://news.google.com/rss?$region"
        else "https://news.google.com/rss/search?q=${URLEncoder.encode(topic, "UTF-8")}&$region"
        runCatching { distinct(feed(url), count) }.getOrNull()
    }

    /** A spoken briefing of up to [count] headlines, about [topic] when given. */
    suspend fun news(topic: String, count: Int = 10): String = withContext(Dispatchers.IO) {
        val region = "hl=en-IN&gl=IN&ceid=IN:en"
        val url = if (topic.isBlank()) "https://news.google.com/rss?$region"
        else "https://news.google.com/rss/search?q=${URLEncoder.encode(topic, "UTF-8")}&$region"
        val list = runCatching { feed(url) }.getOrElse {
            return@withContext "I couldn't reach the news right now. Check your internet and try again."
        }
        val picks = distinct(list, count)
        if (picks.isEmpty()) return@withContext if (topic.isBlank()) "I couldn't find any headlines right now." else "I couldn't find any news about $topic."
        val head = if (topic.isBlank()) "Here are the top ${picks.size} headlines." else "Here's the latest on $topic."
        head + " " + picks.mapIndexed { i, h -> "${i + 1}. ${h.title.trimEnd('.')}" + if (h.source.isNotEmpty()) ", ${h.source}." else "." }.joinToString(" ")
    }

    private fun firstSentences(t: String, n: Int, max: Int = 360): String {
        val parts = t.replace(Regex("\\s*\\([^)]*\\)"), "").split(Regex("(?<=[.!?])\\s+(?=[A-Z])"))
        var out = ""
        for (p in parts.take(n)) { if ((out + p).length > max && out.isNotEmpty()) break; out += (if (out.isEmpty()) "" else " ") + p }
        return out.ifEmpty { t.take(max) }
    }

    private fun clean(q: String): String = q.trim().trimEnd('?', '.', '!')
        .replace(Regex("^(?:hey |ok |please )+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("^(?:what(?:'s| is| are| was| were)|who(?:'s| is| was| are)|where(?:'s| is)|when (?:is|was|did)|tell me about|tell me|explain|define|meaning of|what does .+ mean|about|can you tell me|do you know|i want to know|search for|look up|google)\\s+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("^(?:a |an |the )", RegexOption.IGNORE_CASE), "").trim()

    private val stop = setOf("a", "an", "the", "is", "are", "was", "were", "of", "in", "on", "at", "to", "for", "and", "or", "what", "whats", "who", "whom", "which",
        "when", "where", "why", "how", "does", "do", "did", "me", "tell", "about", "please", "can", "you", "i", "my", "its", "it", "this", "that", "there", "with", "by", "s", "be", "as", "from", "know", "want", "explain")

    private fun stem(w: String): String {
        var x = w.lowercase()
        if (x.length > 4 && x.endsWith("ies")) x = x.dropLast(3) + "y"
        else if (x.length > 3 && x.endsWith("s") && !x.endsWith("ss")) x = x.dropLast(1)
        if (x.length > 5 && x.endsWith("ian")) x = x.dropLast(3)
        if (x.length > 4 && x.endsWith("an") && x != "japan") x = x.dropLast(2)
        return x
    }

    private fun tokens(q: String): List<String> = q.lowercase().replace("'", "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    private fun keywords(q: String): List<String> = tokens(q).filter { it !in stop && (it.length > 1 || it[0].isDigit()) }.map(::stem).distinct()

    /** "and its value?" after "what's the speed of light" becomes "speed of light value". Only chat turns count, not phone jobs. */
    fun standalone(question: String, lastQuestion: String?): String {
        val q = question.trim().trimEnd('?', '.', '!')
        val prev = lastQuestion?.let { clean(it) }?.takeIf { it.isNotBlank() } ?: return q
        val ql = q.lowercase().replace("’", "'")
        // "how old is he?" after an answer about Narendra Modi: he = the person the last answer was about.
        lastSubject?.let { subj ->
            if (Regex("\\b(he|she|him|his|her|hers|they|their|them)\\b").containsMatchIn(ql) && !Regex("\\b(it|that|this)\\b").containsMatchIn(ql.substringBefore("?"))) {
                return ql.replace(Regex("\\b(his|hers|her|their)\\b"), "$subj's").replace(Regex("\\b(he|she|him|they|them)\\b"), subj)
            }
        }
        val pronoun = Regex("\\b(it|its|it's|that|this|those|these|they|their|them|he|his|him|she|her|there)\\b")
        val connector = Regex("^(?:and|also|then|so|but|what about|how about|what else|why|how come|and what|and how|and why|more|tell me more|explain more)\\b")
        // "what about China?" after "population of India": swap the subject, keep the question
        Regex("^(?:and |so )?(?:what|how) about (.+)$").find(ql)?.let { m ->
            val subj = m.groupValues[1].trim()
            val marks = listOf(" of ", " in ", " for ", " at ", " about ")
            var cut = -1; var len = 0
            for (mk in marks) { val i = prev.lowercase().lastIndexOf(mk); if (i > cut) { cut = i; len = mk.length } }
            return if (cut >= 0) prev.substring(0, cut + len) + subj else prev.split(' ').dropLast(1).joinToString(" ").ifBlank { prev } + " " + subj
        }
        val own = keywords(q)
        val shortAsk = ql.split(Regex("\\s+")).size <= 4 && !Regex("\\b(of|in|for|about|between)\\b").containsMatchIn(ql)
        val follow = pronoun.containsMatchIn(ql) || connector.containsMatchIn(ql) || own.size <= 1 || (shortAsk && own.size <= 2)
        if (!follow) return q
        // Already mentions the earlier subject? Then it stands on its own.
        val pk = keywords(prev)
        if (pk.isNotEmpty() && own.count { it in pk } >= minOf(2, pk.size) && own.size > pk.size) return q
        val stripped = ql.replace(Regex("^(?:and|also|then|so|but|what about|how about|and what about)\\s+"), "")
        return if (pronoun.containsMatchIn(stripped)) stripped.replace(pronoun, prev) else "$prev $stripped"
    }

    private val wantsNumber = Regex("\\b(value|number|speed|height|weight|population|price|cost|how (?:many|much|far|tall|long|old|fast|big|hot|heavy)|distance|age|year|date|when|size|area|length|temperature|percent|percentage|rate|count|total|born|died|founded)\\b")

    private fun sentences(t: String): List<String> =
        t.replace(Regex("\\s*\\[[^\\]]*]"), "").replace(Regex("\\s*\\([^)]*\\)"), "").split(Regex("(?<=[.!?])\\s+(?=[A-Z0-9\"'])")).map { it.trim() }.filter { it.length > 15 }

    private class Cand(val text: String, val score: Double)

    private fun rank(text: String, kws: List<String>, nums: List<String>, number: Boolean, bonus: Double): Cand? {
        val low = tokens(text).map(::stem).toSet()
        if (kws.isEmpty()) return null
        var hit = kws.count { it in low || text.lowercase().contains(it) }.toDouble() / kws.size
        if (nums.isNotEmpty() && !nums.all { text.contains(it) }) hit *= 0.25
        if (number && Regex("\\d").containsMatchIn(text)) hit += 0.3
        if (text.length > 420) hit -= 0.1
        return Cand(text, hit + bonus)
    }

    /** The person or thing the last answer was about ("Narendra Modi"), so he / she / his / they in the next question have someone to mean. */
    @Volatile private var lastSubject: String? = null
    private val subjectRx = Regex("^((?:[A-Z][\\p{L}.'-]+)(?:\\s+(?:[A-Z][\\p{L}.'-]+|of|the|de|bin|van|von|al)){0,4})\\s+(?:is|was|are|were|has|had|born|serves|served|became|became|founded|wrote|directed)\\b")

    @Volatile private var lastSentences: List<String> = emptyList()
    @Volatile private var lastIdx = 0

    private val moreRegex = Regex("^(?:tell me more|more|more please|go on|continue|elaborate|explain (?:more|further)|more details|keep going|what else|anything else about (?:it|that))[.!?]*$", RegexOption.IGNORE_CASE)
    fun isMore(t: String) = moreRegex.matches(t.trim())

    /** The next few sentences of the page the last answer came from ("tell me more"), or null if there is nothing left or no page. */
    fun more(): String? {
        val l = lastSentences
        if (lastIdx >= l.size) return null
        var out = ""
        var i = lastIdx
        while (i < l.size && (out.length < 120 || out.length + l[i].length < 360) && i < lastIdx + 3) { out += (if (out.isEmpty()) "" else " ") + l[i]; i++ }
        lastIdx = i
        return out.ifBlank { null }
    }

    /** A short factual answer for [question], or null when nothing good turns up. [lastQuestion] resolves follow-ups. */
    suspend fun answer(question: String, lastQuestion: String? = null): String? = withContext(Dispatchers.IO) {
        val full = standalone(question, lastQuestion)
        val q = clean(full).ifBlank { full }
        val kws = keywords(q)
        val nums = Regex("\\d+").findAll(q).map { it.value }.toList()
        val number = wantsNumber.containsMatchIn(q.lowercase())
        val pool = ArrayList<Cand>()
        var wikiList: List<String> = emptyList()
        coroutineScope {
            val a = async { runCatching { ddgInstant(full) }.getOrNull().orEmpty() }
            val b = async { runCatching { ddgHtml(full) }.getOrNull().orEmpty() }
            val c = async { runCatching { wikiSentences(q, kws, nums) }.getOrNull().orEmpty() }
            val d = async { runCatching { bingSnippets(full) }.getOrNull().orEmpty() }
            for (t in a.await()) rank(t, kws, nums, number, 0.15)?.let(pool::add)
            for (t in b.await()) rank(t, kws, nums, number, 0.1)?.let(pool::add)
            wikiList = c.await()
            for (t in wikiList) rank(t, kws, nums, number, 0.05)?.let(pool::add)
            for (t in d.await()) rank(t, kws, nums, number, 0.08)?.let(pool::add)
        }
        val best = pool.maxByOrNull { it.score } ?: return@withContext null
        if (best.score < 0.45) return@withContext null
        // A real summary, not one raw snippet: the best sentence plus one more fact from a different source,
        // chosen to add something new (and to answer the question), then trimmed to what is worth saying aloud.
        val bestWords = com.demon.nothingassistant.ai.Summarizer.words(best.text).toSet()
        val extra = pool.filter { it !== best && it.score >= maxOf(0.55, best.score * 0.75) }
            .filter { c -> val w = com.demon.nothingassistant.ai.Summarizer.words(c.text).toSet(); w.isNotEmpty() && w.count { it in bestWords }.toDouble() / minOf(w.size, bestWords.size).coerceAtLeast(1) < 0.5 }
            .maxByOrNull { it.score }
        var out = shorten(best.text)
        if (extra != null && out.length < 230) out = com.demon.nothingassistant.ai.Summarizer.summarize(out + " " + shorten(extra.text), 380, 3, q)
        lastSubject = subjectRx.find(out.trim())?.groupValues?.get(1)?.takeIf { it.lowercase() !in setOf("it", "the", "this", "there", "india") || false }
        val at = wikiList.indexOf(best.text)
        if (at >= 0) { lastSentences = wikiList; lastIdx = at + maxOf(1, sentences(out).size) } else { lastSentences = emptyList(); lastIdx = 0 }
        out
    }

    // ---- Reading the web: results, then the pages themselves ----

    /** What a web search found. [corpus] is the text to read from (snippets and the top pages); [offline] is a summary that needs no AI. */
    class WebRead(val sources: List<com.demon.nothingassistant.core.WebSource>, val corpus: String, val offline: String, val paragraphs: List<String>)

    @Volatile var lastQuery: String? = null

    /** Remembers the page text read for the last search, so "tell me more" carries on from it. */
    fun continueFrom(paragraphs: List<String>, from: Int) { lastSentences = paragraphs; lastIdx = from }

    private fun hostOf(u: String): String = runCatching { URL(u).host.removePrefix("www.").removePrefix("m.") }.getOrDefault("")

    private fun ddgResults(q: String): List<com.demon.nothingassistant.core.WebSource> {
        val html = get("https://html.duckduckgo.com/html/?q=${URLEncoder.encode(q, "UTF-8")}", 7000)
        val out = ArrayList<com.demon.nothingassistant.core.WebSource>()
        val blocks = Regex("<div class=\"[^\"]*result__body[^\"]*\".*?(?=<div class=\"[^\"]*result__body|\\z)", RegexOption.DOT_MATCHES_ALL).findAll(html)
        for (b in blocks) {
            val v = b.value
            val a = Regex("class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(v) ?: continue
            var url = a.groupValues[1].replace("&amp;", "&")
            Regex("uddg=([^&]+)").find(url)?.let { url = java.net.URLDecoder.decode(it.groupValues[1], "UTF-8") }
            if (url.startsWith("//")) url = "https:$url"
            if (!url.startsWith("http") || url.contains("duckduckgo.com/y.js")) continue
            val title = unescape(a.groupValues[2]).trim()
            val snip = Regex("class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(v)?.groupValues?.get(1)?.let(::unescape)?.trim().orEmpty()
            if (title.isNotEmpty()) out.add(com.demon.nothingassistant.core.WebSource(title.take(110), hostOf(url), url, snip))
            if (out.size >= 7) break
        }
        return out
    }

    private fun bingResults(q: String): List<com.demon.nothingassistant.core.WebSource> {
        val html = get("https://www.bing.com/search?q=${URLEncoder.encode(q, "UTF-8")}&setlang=en&cc=IN", 7000)
        val out = ArrayList<com.demon.nothingassistant.core.WebSource>()
        for (m in Regex("<li class=\"b_algo\".*?</li>", RegexOption.DOT_MATCHES_ALL).findAll(html)) {
            val a = Regex("<h2[^>]*><a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(m.value) ?: continue
            val url = a.groupValues[1].replace("&amp;", "&")
            if (!url.startsWith("http")) continue
            val snip = Regex("<p[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL).find(m.value)?.groupValues?.get(1)?.let(::unescape)?.replace(Regex("^[A-Z][a-z]{2} \\d{1,2}, \\d{4}\\s*[·\\-–]\\s*"), "")?.trim().orEmpty()
            out.add(com.demon.nothingassistant.core.WebSource(unescape(a.groupValues[2]).trim().take(110), hostOf(url), url, snip))
            if (out.size >= 7) break
        }
        return out
    }

    /** Texts from the web that may hold the steps for [query]: result snippets that show a path, then numbered lists on the pages. */
    suspend fun instructions(query: String): List<String> = withContext(Dispatchers.IO) {
        val results = runCatching { ddgResults(query) }.getOrDefault(emptyList()).ifEmpty { runCatching { bingResults(query) }.getOrDefault(emptyList()) }
        val out = ArrayList<String>()
        val path = Regex("(?:Open |Go to |Head to )?Settings\\s*(?:→|>|›|»|->)[^.!?\\n]{3,120}")
        for (r in results.take(5)) path.find(r.snippet)?.let { out.add(it.value) }
        for (r in results.take(2)) {
            val html = runCatching { get(r.url, 3500) }.getOrNull() ?: continue
            for (list in Regex("(?is)<ol[^>]*>(.*?)</ol>").findAll(html).take(6)) {
                val items = Regex("(?is)<li[^>]*>(.*?)</li>").findAll(list.groupValues[1])
                    .map { unescape(it.groupValues[1].replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.toList()
                if (items.size in 2..12 && items.any { it.contains("settings", true) }) out.add(items.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString("\n"))
            }
        }
        out
    }

    /** The readable paragraphs of a page: no menus, scripts, forms or footers. */
    private fun pageParagraphs(url: String): List<String> {
        val html = get(url, 4500)
        val body = html.replace(Regex("(?is)<(script|style|nav|header|footer|aside|form|noscript|svg|iframe)[^>]*>.*?</\\1>"), " ")
        val out = ArrayList<String>()
        for (m in Regex("(?is)<p[^>]*>(.*?)</p>").findAll(body)) {
            val t = unescape(m.groupValues[1]).replace(Regex("\\s+"), " ").trim()
            if (t.length >= 70 && t.count { it == ' ' } >= 10 && !Regex("(?i)cookie|subscribe|sign up|all rights reserved|privacy policy|javascript").containsMatchIn(t)) out.add(t)
            if (out.size >= 14) break
        }
        return out
    }

    /** The readable paragraphs of one page, for "read the second one". Empty when the page can't be read. */
    suspend fun readPage(url: String): List<String> = withContext(Dispatchers.IO) {
        kotlinx.coroutines.withTimeoutOrNull(7000) { runCatching { pageParagraphs(url) }.getOrNull() }.orEmpty()
    }

    /** Searches the web, reads the best pages and boils them down. Null only when the web can't be reached at all. */
    suspend fun research(question: String): WebRead? = withContext(Dispatchers.IO) {
        val q = clean(question).ifBlank { question }.trim()
        val kws = keywords(q)
        var results: List<com.demon.nothingassistant.core.WebSource> = emptyList()
        var direct: String? = null
        var pages: List<List<String>> = emptyList()
        coroutineScope {
            val a = async { runCatching { ddgResults(q) }.getOrNull().orEmpty() }
            val b = async { runCatching { bingResults(q) }.getOrNull().orEmpty() }
            val c = async { runCatching { kotlinx.coroutines.withTimeoutOrNull(6000) { answer(question, null) } }.getOrNull() }
            val merged = ArrayList<com.demon.nothingassistant.core.WebSource>()
            val seen = HashSet<String>()
            for (s in a.await() + b.await()) if (seen.add(s.domain + s.title.take(24).lowercase())) merged.add(s)
            // Pages that match the words asked, and that give a reason to read them, first.
            val ranked = merged.sortedByDescending { s -> kws.count { s.title.lowercase().contains(it) || s.snippet.lowercase().contains(it) } * 2 + (if (s.snippet.length > 60) 1 else 0) }.take(6)
            results = ranked
            // The two best pages are read while the quick answer is still being looked up, and nothing waits long.
            val readers = ranked.filter { !it.domain.contains("youtube") && !it.domain.contains("facebook") && !it.domain.contains("instagram") && !it.domain.contains("twitter") && !it.domain.endsWith("x.com") }
                .take(2).map { s -> async { kotlinx.coroutines.withTimeoutOrNull(5000) { runCatching { pageParagraphs(s.url) }.getOrNull() }.orEmpty() } }
            direct = c.await()
            pages = readers.map { it.await() }
        }
        if (results.isEmpty() && direct == null) return@withContext null
        val paragraphs = pages.flatten()
        val corpus = buildString {
            direct?.let { append(it).append("\n") }
            for (s in results.take(5)) if (s.snippet.isNotBlank()) append(s.snippet).append("\n")
            for (p in paragraphs.take(10)) append(p.take(420)).append("\n")
        }.trim()
        val offline = com.demon.nothingassistant.ai.Summarizer.summarize(corpus, 520, 4, q).ifBlank { direct ?: results.firstOrNull()?.snippet.orEmpty() }
        WebRead(results, corpus, offline, paragraphs)
    }

    private fun shorten(t: String): String {
        val parts = sentences(t)
        if (parts.size <= 1) return t.take(380)
        var out = ""
        for (p in parts) { if ((out + p).length > 330 && out.isNotEmpty()) break; out += (if (out.isEmpty()) "" else " ") + p; if (out.length > 200) break }
        return out.ifEmpty { t.take(380) }
    }

    private fun ddgInstant(q: String): List<String> {
        val j = JSONObject(get("https://api.duckduckgo.com/?q=${URLEncoder.encode(q, "UTF-8")}&format=json&no_html=1&skip_disambig=1&no_redirect=1"))
        val out = ArrayList<String>()
        j.optString("Answer").trim().takeIf { it.isNotEmpty() }?.let(out::add)
        j.optString("Definition").trim().takeIf { it.isNotEmpty() }?.let(out::add)
        j.optString("AbstractText").trim().takeIf { it.isNotEmpty() }?.let { out.addAll(sentences(it).ifEmpty { listOf(it) }) }
        return out
    }

    private fun ddgHtml(q: String): List<String> {
        val html = get("https://html.duckduckgo.com/html/?q=${URLEncoder.encode(q, "UTF-8")}", 7000)
        val out = ArrayList<String>()
        for (m in Regex("class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html)) {
            val t = unescape(m.groupValues[1])
            if (t.length > 25) out.add(t)
            if (out.size >= 6) break
        }
        return out
    }

    private fun bingSnippets(q: String): List<String> {
        val html = get("https://www.bing.com/search?q=${URLEncoder.encode(q, "UTF-8")}&setlang=en&cc=IN", 7000)
        val out = ArrayList<String>()
        for (m in Regex("<li class=\"b_algo\".*?</li>", RegexOption.DOT_MATCHES_ALL).findAll(html)) {
            val p = Regex("<p[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL).find(m.value)?.groupValues?.get(1) ?: continue
            val t = unescape(p).replace(Regex("^[A-Z][a-z]{2} \\d{1,2}, \\d{4}\\s*[·\\-–]\\s*"), "")
            if (t.length > 25) out.add(t)
            if (out.size >= 5) break
        }
        return out
    }

    /** Looks at the top five Wikipedia matches, keeps the one whose title and snippet fit every key word and number, and returns its intro sentences. */
    private fun wikiSentences(q: String, kws: List<String>, nums: List<String>): List<String> {
        val s = JSONObject(get("https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=${URLEncoder.encode(q, "UTF-8")}&format=json&srlimit=5"))
        val arr = s.getJSONObject("query").getJSONArray("search")
        var bestTitle: String? = null
        var bestScore = -1.0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val title = o.getString("title")
            val hay = (title + " " + unescape(o.optString("snippet"))).lowercase()
            var sc = kws.count { hay.contains(it) }.toDouble() / maxOf(1, kws.size)
            if (kws.any { title.lowercase().contains(it) }) sc += 0.2
            if (nums.isNotEmpty() && !nums.all { hay.contains(it) }) sc -= 0.6
            sc -= i * 0.02
            if (sc > bestScore) { bestScore = sc; bestTitle = title }
        }
        val title = bestTitle ?: return emptyList()
        val r = JSONObject(get("https://en.wikipedia.org/w/api.php?action=query&prop=extracts&exintro=1&explaintext=1&redirects=1&exsentences=14&titles=${URLEncoder.encode(title, "UTF-8")}&format=json"))
        val pages = r.getJSONObject("query").getJSONObject("pages")
        val page = pages.getJSONObject(pages.keys().next())
        val text = page.optString("extract").trim()
        return if (text.isEmpty()) emptyList() else sentences(text)
    }
}
