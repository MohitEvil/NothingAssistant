package com.demon.nothingassistant.action

import android.content.Context
import com.demon.nothingassistant.access.NothingAccess
import com.demon.nothingassistant.ai.Summarizer

/**
 * Turns what is on the screen into a summary a person would give: which app, what kind of screen, what it is about and the facts that matter.
 * Buttons, menus, the clock and other chrome are left out. With AI on, the same cleaned text goes to the AI; this file also writes the offline version.
 */
object ScreenSummary {
    class Snap(val pkg: String, val app: String, val lines: List<String>, val viaOcr: Boolean)

    private val I = RegexOption.IGNORE_CASE

    private val chrome = Regex(
        "^(?:\\d{1,2}:\\d{2}(?: ?[ap]\\.?m\\.?)?|\\d{1,3} ?%|wi-?fi|5g\\+?|4g|lte|vo(?:lte|nr)|search|menu|home|back|more options?|navigate up|settings|share|like|likes?|comment|comments|reply|ok|okay|cancel|done|next|previous|skip|close|open|save|edit|add|new|refresh|filter|sort|view all|see all|show more|more|less|follow|following|subscribe|install|update|allow|deny|yes|no|\\d+[kmb]?|[•·|…>‹›←→↑↓+×✕])$", I
    )
    private val chatApps = Regex("whatsapp|telegram|messaging|\\.mms|signal|messenger|sms|conversations|viber|line\\.android|instagram", I)
    private val browserApps = Regex("chrome|firefox|brave|opera|edge|browser|duckduckgo|samsung\\.android\\.app\\.sbrowser", I)
    private val settingsApps = Regex("\\.settings|systemui", I)
    private val mailApps = Regex("gm\\b|gmail|mail|outlook", I)
    private val videoApps = Regex("youtube|netflix|hotstar|primevideo|mxtech|vlc|jiocinema", I)
    private val shopApps = Regex("amazon|flipkart|myntra|meesho|swiggy|zomato|blinkit|zepto|ajio|bigbasket", I)

    fun label(ctx: Context, pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() })

    /** Reads the screen in order. Uses OCR only when the app gives no text at all. */
    suspend fun capture(ctx: Context): Snap? {
        val svc = NothingAccess.instance ?: return null
        val pkg = svc.frontPackage()
        var lines = svc.visibleText(160)
        var ocr = false
        if (lines.joinToString(" ").length < 80) {
            val o = com.demon.nothingassistant.access.Ocr.read(svc)
            if (!o.isNullOrEmpty()) { lines = o.map { it.text }; ocr = true }
        }
        return Snap(pkg, label(ctx, pkg), lines, ocr)
    }

    /** The lines that carry content: no clock, battery, buttons or one-word menu items. */
    fun content(lines: List<String>): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (raw in lines) {
            val t = raw.replace(Regex("\\s+"), " ").trim()
            if (t.length < 2 || chrome.matches(t)) continue
            if (!seen.add(t.lowercase())) continue
            out.add(t)
        }
        return out
    }

    private fun words(t: String) = t.split(' ').size
    private fun isBlock(t: String) = words(t) >= 7 && t.length >= 40

    /** The heading of the screen: the first short, non-sentence line that is not an app-bar word. */
    private fun title(lines: List<String>): String? =
        lines.take(8).firstOrNull { words(it) in 2..14 && !it.endsWith(".") && it.length in 8..110 && !chrome.matches(it) }
            ?: lines.take(4).firstOrNull { it.length in 3..60 }

    private fun join(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        2 -> items[0] + " and " + items[1]
        else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
    }

    /** The text a model should read: app, then cleaned lines, kept short. */
    fun forAi(s: Snap, maxChars: Int = 3200): String {
        val c = content(s.lines)
        val sb = StringBuilder("App: ${s.app}\n")
        for (l in c) { if (sb.length + l.length > maxChars) break; sb.append(com.demon.nothingassistant.agent.Privacy.mask(l.take(300))).append('\n') }
        return sb.toString()
    }

    /** A summary written without AI. */
    fun offline(s: Snap): String {
        val c = content(s.lines)
        if (c.isEmpty()) return ""
        val blocks = c.filter(::isBlock)
        val head = title(c)
        val where = s.app
        val total = blocks.sumOf { words(it) }
        val numbers = c.filter { Regex("(?:₹|rs\\.?|\\$|€|£)\\s?\\d|\\d+(?:\\.\\d+)?\\s?(?:%|km|kg|gb|mb|min|hrs?|°)", I).containsMatchIn(it) && words(it) <= 8 }.take(4)

        return when {
            // A conversation: who, and what was said last
            chatApps.containsMatchIn(s.pkg) && blocks.isNotEmpty() || (chatApps.containsMatchIn(s.pkg) && c.size >= 4) -> {
                val msgs = (if (blocks.isNotEmpty()) blocks else c.filter { words(it) >= 3 }).takeLast(3)
                val who = head?.takeIf { words(it) <= 4 }
                "This is a chat in $where" + (who?.let { " with $it" } ?: "") + ". " +
                    if (msgs.isNotEmpty()) "The latest messages say: " + msgs.joinToString(" ") { it.trimEnd('.', '!', '?').take(140) + "." } else "There are no messages to read yet."
            }
            // A long text: an article, a page or a long post
            total >= 60 -> {
                val body = Summarizer.summarize(blocks.joinToString(" "), 360, 2, head)
                val kind = if (browserApps.containsMatchIn(s.pkg)) "a page in $where" else "a long text in $where"
                "You're looking at $kind" + (head?.let { ", “" + it.trimEnd('.') + "”" } ?: "") + ". In short: " + body
            }
            // Settings: the page and what it offers
            settingsApps.containsMatchIn(s.pkg) -> {
                val opts = c.filter { words(it) in 1..5 && it != head }.take(5)
                "This is a settings page" + (head?.let { " called “$it”" } ?: "") + (if (opts.isNotEmpty()) ". It offers " + join(opts) + "." else ".")
            }
            // An email list or message
            mailApps.containsMatchIn(s.pkg) -> {
                val items = c.filter { words(it) in 3..14 }.take(4)
                "This is your mail in $where. " + (if (items.isNotEmpty()) "At the top: " + items.joinToString("; ") { it.trimEnd('.') + "" } + "." else "")
            }
            // Video / shopping: titles and prices
            videoApps.containsMatchIn(s.pkg) || shopApps.containsMatchIn(s.pkg) -> {
                val items = c.filter { words(it) in 2..12 && it != head && !numbers.contains(it) }.take(4)
                val what = if (videoApps.containsMatchIn(s.pkg)) "videos" else "products"
                "This is $where showing $what" + (if (items.isNotEmpty()) ", such as " + join(items.map { "“" + it.take(60) + "”" }) else "") +
                    (if (numbers.isNotEmpty()) ". Numbers on the screen include " + join(numbers.map { it.take(40) }) else "") + "."
            }
            // A short note or a few sentences
            blocks.isNotEmpty() -> "In $where: " + Summarizer.summarize(blocks.joinToString(" "), 300, 2, head)
            // A list of short items
            c.size >= 6 -> {
                val items = c.filter { it != head }.take(5)
                "This is $where" + (head?.let { ", on “$it”" } ?: "") + ", a list of items: " + join(items.map { it.take(40) }) + (if (c.size > 6) " and ${c.size - 6} more." else ".")
            }
            else -> "This is $where" + (head?.let { ", on “$it”" } ?: "") + (if (c.size > 1) ". It shows " + join(c.filter { it != head }.take(4).map { it.take(40) }) + "." else ".")
        }.replace(Regex("\\s+"), " ").trim()
    }
}
