package com.demon.nothingassistant.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The assistant's memory, kept as small named files, the way a person keeps notes:
 *   profile            who the user is (identity, work, tastes, routines, how they like to be spoken to)
 *   topics/<name>      things they care about, by subject
 *   areas/<name>       ongoing things in their life (a project, a trip, an exam)
 *   system/settings    where settings live on THIS phone and how each one is really changed
 *   system/apps        the apps they use and how often
 *   system/commands    commands that worked and how, so they can be repeated faster
 * The AI decides what is worth keeping after each conversation; nobody has to say "remember". It is never announced.
 * Everything stays on the phone and can be read, edited or deleted on the Memory files page.
 */
object Mem {
    class MFile(val path: String, var desc: String, var body: String, var updated: Long) {
        val lines: List<String> get() = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val count: Int get() = lines.size
    }

    private var sp: android.content.SharedPreferences? = null
    private val files = LinkedHashMap<String, MFile>()
    @Volatile var on: () -> Boolean = { true }
    @Volatile var version = 0
        private set
    private var lastLearn = 0L
    private val pending = ArrayList<Pair<String, String>>()

    val SYSTEM_DESC = mapOf(
        "system/settings" to "Where settings live on this phone and how each one is really changed (switch, menu or its own page).",
        "system/apps" to "The apps you open, and how often.",
        "system/commands" to "Commands that worked and how they were done, so they can be repeated faster."
    )

    @Synchronized fun init(ctx: Context) {
        if (sp != null) return
        sp = ctx.applicationContext.getSharedPreferences("assistant_memory", Context.MODE_PRIVATE)
        runCatching {
            val a = JSONArray(sp!!.getString("files", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                files[o.getString("p")] = MFile(o.getString("p"), o.optString("d"), o.optString("b"), o.optLong("u"))
            }
        }
        // Notes from the first version of memory (a flat list of facts) become the start of the profile.
        if (files.isEmpty()) runCatching {
            val old = JSONArray(sp!!.getString("facts", "[]"))
            val sb = StringBuilder()
            for (i in 0 until old.length()) sb.append("- ").append(old.getJSONObject(i).getString("t")).append('\n')
            if (sb.isNotBlank()) files["profile"] = MFile("profile", "Who the user is.", sb.toString().trim(), System.currentTimeMillis())
        }
    }

    private val saver = android.os.Handler(android.os.Looper.getMainLooper())
    private val flushNow = Runnable { flush() }

    /** Writes are batched: many small notes in a row become one disk write. */
    private fun save() {
        version++
        saver.removeCallbacks(flushNow)
        saver.postDelayed(flushNow, 700)
    }

    @Synchronized private fun flush() {
        val a = JSONArray()
        files.values.forEach { a.put(JSONObject().put("p", it.path).put("d", it.desc).put("b", it.body).put("u", it.updated)) }
        sp?.edit()?.putString("files", a.toString())?.apply()
    }

    // ---- Reading ----

    private fun order(p: String) = when { p == "profile" -> 0; p.startsWith("topics/") -> 1; p.startsWith("areas/") -> 2; p.startsWith("people/") -> 3; p.startsWith("apps/") -> 4; else -> 5 }
    @Synchronized fun list(): List<MFile> = files.values.sortedWith(compareBy({ order(it.path) }, { it.path }))
    @Synchronized fun get(path: String): MFile? = files[path]
    @Synchronized fun total(): Int = files.values.sumOf { it.count }
    fun title(path: String) = if (path == "profile") "Profile" else path.substringAfter('/').replace('-', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() }
    fun group(path: String) = when (order(path)) { 0 -> "You"; 1 -> "Topics"; 2 -> "Areas"; 3 -> "People"; 4 -> "Apps"; else -> "System" }

    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.toSet()
    private fun similar(a: String, b: String): Boolean {
        val x = words(a); val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return a.equals(b, true)
        return x.intersect(y).size.toDouble() / minOf(x.size, y.size) >= 0.75
    }

    // ---- Writing ----

    private fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(32)

    @Synchronized fun addLine(path0: String, line0: String, desc: String = "") {
        val line = line0.trim().trimStart('-', '*', '•', ' ').trimEnd('.').take(200)
        if (line.length < 4) return
        val path = normPath(path0)
        val f = files.getOrPut(path) { MFile(path, desc.ifBlank { SYSTEM_DESC[path] ?: defaultDesc(path) }, "", System.currentTimeMillis()) }
        if (desc.isNotBlank() && f.desc.isBlank()) f.desc = desc
        val ls = f.lines.toMutableList()
        val i = ls.indexOfFirst { similar(it.removePrefix("- "), line) }
        val text = "- $line"
        if (i >= 0) ls[i] = text else ls.add(text)
        val cap = if (path == "profile") 90 else 60
        while (ls.size > cap) ls.removeAt(0)
        f.body = ls.joinToString("\n")
        f.updated = System.currentTimeMillis()
        save()
    }

    private fun normPath(p: String): String {
        val t = p.trim().lowercase()
        return when {
            t == "profile" || t == "me" || t == "user" -> "profile"
            t.startsWith("system/") -> if (t in SYSTEM_DESC) t else "system/commands"
            t.startsWith("topics/") -> "topics/" + slug(t.substringAfter('/')).ifBlank { "general" }
            t.startsWith("areas/") -> "areas/" + slug(t.substringAfter('/')).ifBlank { "general" }
            t.startsWith("people/") -> "people/" + slug(t.substringAfter('/')).ifBlank { "someone" }
            t.startsWith("apps/") -> "apps/" + slug(t.substringAfter('/')).ifBlank { "app" }
            else -> "topics/" + slug(t).ifBlank { "general" }
        }
    }

    private fun defaultDesc(path: String) = when (order(path)) {
        0 -> "Who the user is: identity, work, tastes, routines and how they like to be spoken to."
        1 -> "What the user knows or cares about in this subject."
        2 -> "An ongoing part of the user's life."
        3 -> "Someone in the user's life and how they relate."
        4 -> "How this app works, learned while doing things in it."
        else -> ""
    }

    @Synchronized fun setBody(path: String, body: String) {
        val f = files[path] ?: return
        f.body = body.trim(); f.updated = System.currentTimeMillis(); save()
    }

    @Synchronized fun delete(path: String) { if (files.remove(path) != null) save() }
    @Synchronized fun clear() { files.clear(); pending.clear(); save() }

    /** Removes lines (outside the system files) that mention the words in [what]. Returns how many went. */
    @Synchronized fun forget(what: String): Int {
        val w = words(what)
        if (w.isEmpty()) return 0
        var n = 0
        for (f in files.values.filter { !it.path.startsWith("system/") }) {
            val keep = f.lines.filter { l -> (words(l).intersect(w).size < minOf(w.size, 2).coerceAtLeast(1)).also { if (!it) n++ } }
            if (keep.size != f.lines.size) { f.body = keep.joinToString("\n"); f.updated = System.currentTimeMillis() }
        }
        files.values.removeAll { it.body.isBlank() && !it.path.startsWith("system/") }
        if (n > 0) save()
        return n
    }

    /** Sets one keyed line ("Name: Demon") in a file, replacing the earlier value of the same key. */
    @Synchronized fun upsert(path: String, key: String, value: String, desc: String = "") {
        val f = files.getOrPut(path) { MFile(path, desc.ifBlank { defaultDesc(path) }, "", System.currentTimeMillis()) }
        val line = "- $key: $value"
        val ls = f.lines.toMutableList()
        val i = ls.indexOfFirst { it.startsWith("- $key:") }
        if (i >= 0) { if (ls[i] == line) return; ls[i] = line } else ls.add(0, line)
        f.body = ls.joinToString("\n"); f.updated = System.currentTimeMillis(); save()
    }

    /** What the phone itself says about the user: the name given at setup, where the phone is set, the language they speak to it in. */
    fun seed(ctx: Context, name: String, speechTag: String) {
        if (!on()) return
        if (name.isNotBlank()) upsert("profile", "Name", name.trim())
        val loc = java.util.Locale.getDefault()
        val region = loc.displayCountry.ifBlank { null }
        if (region != null) upsert("profile", "Phone region", region)
        upsert("profile", "Time zone", java.util.TimeZone.getDefault().id)
        val spoken = java.util.Locale.forLanguageTag(speechTag)
        upsert("profile", "Speaks to the assistant in", spoken.displayName.ifBlank { speechTag })
        if (spoken.country.isNotBlank()) upsert("profile", "Accent / variety of speech", spoken.displayName)
    }

    private val hindiWords = setOf("kya", "hai", "hain", "karo", "kar", "karna", "mujhe", "mera", "meri", "mere", "batao", "bata", "nahi", "nahin", "haan", "bhai", "yaar", "kaise", "kyun", "kab", "kaun", "abhi", "chalo", "dikhao", "lagao", "band", "khol", "bhejo", "dena", "de", "do", "wala", "wali", "aur", "mat", "thoda", "bohot", "bahut", "acha", "accha", "theek", "sunao", "chala", "bol", "bolo", "ko", "ka", "ki", "se", "pe", "mein")
    private val politeWords = Regex("\\b(please|thanks|thank you|thankyou|kindly|shukriya|dhanyavaad|dhanyavad|sorry|could you|would you)\\b", RegexOption.IGNORE_CASE)

    /** Counts how the user talks and when, with no AI call, and turns the counts into a few plain lines every so often. */
    fun observe(text: String, hour: Int) {
        if (!on()) return
        val p = sp ?: return
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return
        val e = p.edit()
        fun inc(k: String, by: Int = 1) { e.putInt(k, p.getInt(k, 0) + by) }
        inc("o_n"); inc("o_words", words.size)
        if (text.any { it in '\u0900'..'\u097F' }) inc("o_deva")
        else if (words.count { it.lowercase().trim(',', '.', '?', '!') in hindiWords } >= 2) inc("o_hinglish") else inc("o_english")
        if (politeWords.containsMatchIn(text)) inc("o_polite")
        if (text.trim().endsWith("?") || Regex("^(what|who|when|where|why|how|kya|kaise|kyun|kab|kaun)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text.trim())) inc("o_q") else inc("o_cmd")
        inc(when (hour) { in 5..11 -> "o_morning"; in 12..16 -> "o_afternoon"; in 17..21 -> "o_evening"; else -> "o_night" })
        inc("o_h$hour"); inc(if (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK).let { it == java.util.Calendar.SATURDAY || it == java.util.Calendar.SUNDAY }) "o_weekend" else "o_weekday")
        e.apply()
        val n = p.getInt("o_n", 0)
        if (n % 12 != 0) return
        val deva = p.getInt("o_deva", 0); val hing = p.getInt("o_hinglish", 0); val eng = p.getInt("o_english", 0)
        val tot = (deva + hing + eng).coerceAtLeast(1)
        val lang = when {
            deva * 100 / tot >= 40 -> "Speaks Hindi (Devanagari) most of the time"
            (hing + deva) * 100 / tot >= 35 -> "Mixes Hindi and English (Hinglish), about ${(hing + deva) * 100 / tot}% of what they say"
            else -> "Speaks mostly English"
        }
        upsert("topics/how-they-talk", "Language", lang, "How the user speaks: language mix, length, tone and politeness.")
        val avg = p.getInt("o_words", 0).toDouble() / n
        upsert("topics/how-they-talk", "Length", if (avg <= 4.5) "Short, direct commands (about ${avg.toInt()} words)" else if (avg <= 9) "Brief natural sentences" else "Full, detailed sentences")
        upsert("topics/how-they-talk", "Tone", if (p.getInt("o_polite", 0) * 100 / n >= 15) "Polite with the assistant (please, thanks)" else "Direct and to the point, rarely adds please or thanks")
        val q = p.getInt("o_q", 0); val c = p.getInt("o_cmd", 0)
        upsert("topics/with-the-assistant", "Mostly", if (q > c) "Asks questions more than giving commands" else "Gives commands more than asking questions")
        val slots = listOf("morning" to p.getInt("o_morning", 0), "afternoon" to p.getInt("o_afternoon", 0), "evening" to p.getInt("o_evening", 0), "night" to p.getInt("o_night", 0))
        slots.maxByOrNull { it.second }?.let { if (it.second * 3 >= n) upsert("topics/with-the-assistant", "Usually active", it.first, "How and when the user uses the assistant.") }
        val hours = (0..23).map { it to p.getInt("o_h$it", 0) }.filter { it.second > 0 }.sortedByDescending { it.second }
        if (n >= 24 && hours.isNotEmpty()) {
            val top = hours.take(3).map { it.first }.sorted()
            upsert("topics/daily-rhythm", "Most active around", top.joinToString(", ") { h -> (if (h % 12 == 0) 12 else h % 12).toString() + if (h < 12) " am" else " pm" }, "When the user is up and about, from when they use the phone.")
            val late = (0..4).sumOf { p.getInt("o_h$it", 0) }
            if (late * 100 / n >= 12) upsert("topics/daily-rhythm", "Night owl", "Often on the phone after midnight")
            val early = (5..7).sumOf { p.getInt("o_h$it", 0) }
            if (early * 100 / n >= 15) upsert("topics/daily-rhythm", "Early riser", "Often up and using the phone before 8")
            val we = p.getInt("o_weekend", 0); val wd = p.getInt("o_weekday", 0)
            if (we + wd >= 20) upsert("topics/daily-rhythm", "Weekends", if (we * 100 / (we + wd) >= 40) "Uses the assistant as much on weekends as on weekdays" else "Mostly a weekday user")
        }
    }

    // ---- Things the assistant learns by doing (no AI call) ----

    /** [kind]: "settings" or "commands" or "apps". */
    fun learnHow(kind: String, line: String) { if (on()) addLine("system/$kind", line) }

    @Synchronized fun noteApp(name: String) {
        if (!on()) return
        val n = name.trim().replaceFirstChar { it.uppercase() }
        if (n.length < 2) return
        val f = files.getOrPut("system/apps") { MFile("system/apps", SYSTEM_DESC.getValue("system/apps"), "", System.currentTimeMillis()) }
        val ls = f.lines.toMutableList()
        val re = Regex("^- (.+?) — opened (\\d+) times?$")
        val i = ls.indexOfFirst { re.find(it)?.groupValues?.get(1)?.equals(n, true) == true }
        val c = if (i >= 0) (re.find(ls[i])!!.groupValues[2].toInt() + 1) else 1
        val line = "- $n — opened $c time" + if (c == 1) "" else "s"
        if (i >= 0) ls[i] = line else ls.add(line)
        while (ls.size > 40) ls.remove(ls.minByOrNull { re.find(it)?.groupValues?.get(2)?.toIntOrNull() ?: 0 }!!)
        f.body = ls.joinToString("\n"); f.updated = System.currentTimeMillis()
        save()
    }

    private val kinds = listOf(
        "Music and videos" to Regex("\\b(play|song|music|video|youtube|spotify|gaana|playlist|gana)\\b", RegexOption.IGNORE_CASE),
        "Messaging and calls" to Regex("\\b(call|message|text|sms|whatsapp|reply|dial|email|mail)\\b", RegexOption.IGNORE_CASE),
        "Navigation and travel" to Regex("\\b(navigate|direction|route|map|distance|nearby|metro|train|flight|cab|uber|ola)\\b", RegexOption.IGNORE_CASE),
        "News, weather and facts" to Regex("\\b(news|weather|score|match|price|who is|what is|define|meaning)\\b", RegexOption.IGNORE_CASE),
        "Phone settings" to Regex("\\b(wifi|bluetooth|brightness|volume|dark mode|theme|silent|dnd|torch|flashlight|rotation|timeout|airplane|hotspot|battery)\\b", RegexOption.IGNORE_CASE),
        "Alarms, timers and reminders" to Regex("\\b(alarm|timer|remind|reminder|schedule|event|calendar|agenda)\\b", RegexOption.IGNORE_CASE),
        "Shopping and food" to Regex("\\b(order|buy|amazon|flipkart|zomato|swiggy|food|restaurant|recipe)\\b", RegexOption.IGNORE_CASE),
        "Study and work" to Regex("\\b(exam|study|notes|pdf|meeting|assignment|homework|syllabus|class)\\b", RegexOption.IGNORE_CASE)
    )

    /** Counts what the user asks the phone to do (kind of job, people they reach, things they search) and files short lines about it. No AI call. */
    @Synchronized fun noteUse(text: String, who: String = "", topic: String = "") {
        if (!on()) return
        val p = sp ?: return
        val e = p.edit()
        for ((k, re) in kinds) if (re.containsMatchIn(text)) e.putInt("u_k_$k", p.getInt("u_k_$k", 0) + 1)
        val w = who.trim().lowercase().take(30)
        if (w.length >= 2 && w.any { it.isLetter() }) e.putInt("u_c_$w", p.getInt("u_c_$w", 0) + 1)
        val t = topic.trim().lowercase().take(40)
        if (t.length >= 3) e.putInt("u_t_$t", p.getInt("u_t_$t", 0) + 1)
        val n = p.getInt("u_n", 0) + 1
        e.putInt("u_n", n); e.apply()
        if (n % 6 != 0) return
        val all = p.all
        fun top(prefix: String, min: Int, take: Int) = all.filterKeys { it.startsWith(prefix) }.mapNotNull { (k, v) -> (v as? Int)?.takeIf { it >= min }?.let { k.removePrefix(prefix) to it } }.sortedByDescending { it.second }.take(take)
        val ks = top("u_k_", 3, 4)
        if (ks.isNotEmpty()) upsert("topics/phone-habits", "Uses the assistant most for", ks.joinToString(", ") { it.first.lowercase() }, "What the user does with the phone and the assistant, most often first.")
        val cs = top("u_c_", 2, 5)
        if (cs.isNotEmpty()) upsert("topics/people-they-reach", "Reaches most often", cs.joinToString(", ") { it.first.replaceFirstChar { c -> c.uppercase() } }, "The people the user calls or messages through the assistant.")
        val ts = top("u_t_", 2, 6)
        if (ts.isNotEmpty()) upsert("topics/interests", "Keeps looking up", ts.joinToString(", ") { it.first }, "Subjects the user searches or asks about again and again.")
    }

    @Synchronized fun topApps(n: Int = 3): List<String> {
        val re = Regex("^- (.+?) — opened (\\d+) times?$")
        return files["system/apps"]?.lines?.mapNotNull { re.find(it)?.let { m -> m.groupValues[1] to m.groupValues[2].toInt() } }
            ?.filter { it.second >= 3 }?.sortedByDescending { it.second }?.take(n)?.map { it.first.lowercase() } ?: emptyList()
    }

    /** People the user reaches most often (two or more times). */
    fun topContacts(n: Int = 2): List<String> {
        val p = sp ?: return emptyList()
        if (!on()) return emptyList()
        return p.all.filterKeys { it.startsWith("u_c_") }.mapNotNull { (k, v) -> (v as? Int)?.takeIf { it >= 2 }?.let { k.removePrefix("u_c_") to it } }
            .sortedByDescending { it.second }.take(n).map { it.first.replaceFirstChar { c -> c.uppercase() } }
    }

    /** Examples for the idle screen that fit this user: their usual apps and people. Empty until something has been learned. */
    fun suggestions(): List<String> {
        if (!on()) return emptyList()
        val out = mutableListOf<String>()
        topApps(3).forEach { out.add("open $it") }
        topContacts(2).forEach { out.add("call $it") }
        return out
    }

    // ---- Using memory ----

    /** For the AI's instructions when chatting: the profile, then notes that share words with what was just said. */
    @Synchronized fun block(query: String, budget: Int = 900): String {
        if (!on() || files.isEmpty()) return ""
        val q = words(query)
        val sb = StringBuilder(" What you know about the user (use it naturally when it helps; never recite it and never mention that you keep notes): ")
        files["profile"]?.lines?.forEach { if (sb.length + it.length < budget * 2 / 3) sb.append(it.removePrefix("- ")).append("; ") }
        val rel = files.values.filter { !it.path.startsWith("system/") && !it.path.startsWith("apps/") && it.path != "profile" }.flatMap { f -> f.lines.map { it to f.path } }
            .map { (l, p) -> Triple(l, p, words(l).intersect(q).size) }.filter { it.third > 0 }.sortedByDescending { it.third }
        for ((l, _, _) in rel) { if (sb.length + l.length > budget) break; sb.append(l.removePrefix("- ")).append("; ") }
        listOf("topics/how-they-talk", "topics/with-the-assistant").forEach { p -> files[p]?.lines?.forEach { l -> if (sb.length + l.length < budget + 260) sb.append(l.removePrefix("- ")).append("; ") } }
        topApps().takeIf { it.isNotEmpty() }?.let { sb.append("They often open ").append(it.joinToString(", ")).append('.') }
        return if (sb.length < 120) "" else sb.toString()
    }

    /** For the screen-working AI: what has already been learned about this phone that bears on the task. */
    @Synchronized fun systemBlock(task: String, budget: Int = 700): String {
        if (!on()) return ""
        val q = words(task)
        val lines = files.values.filter { it.path.startsWith("system/") && it.path != "system/apps" }.flatMap { it.lines }
            .map { it to words(it).intersect(q).size }.filter { it.second > 0 }.sortedByDescending { it.second }
        if (lines.isEmpty()) return ""
        val sb = StringBuilder("\nKNOWN ON THIS PHONE (learned earlier, use it to go straight to the right place):\n")
        for ((l, _) in lines) { if (sb.length + l.length > budget) break; sb.append(l).append('\n') }
        return sb.toString()
    }

    /** One tip about how an app works. A handful are kept per app, for the dozen apps used most recently. */
    @Synchronized fun appNote(app: String, tip: String) {
        if (!on() || sp == null || slug(app).isEmpty()) return
        val path = "apps/" + slug(app)
        addLine(path, tip, "How $app works, learned while doing things in it.")
        files[path]?.let { f -> if (f.lines.size > 5) f.body = f.lines.takeLast(5).joinToString("\n") }
        files.values.filter { it.path.startsWith("apps/") }.sortedByDescending { it.updated }.drop(12).map { it.path }.forEach { files.remove(it) }
        save()
    }

    /** The tips for the app now in front, and no other. */
    @Synchronized fun appBlock(app: String): String {
        if (!on()) return ""
        val f = files["apps/" + slug(app)] ?: return ""
        return "\nTIPS FOR THIS APP from earlier jobs (hints only, check them against the screen):\n" + f.body + "\n"
    }

    /** Names and words to help the speech recogniser (Whisper prompt). */
    @Synchronized fun vocabulary(): String {
        if (!on()) return ""
        val names = files.values.filter { !it.path.startsWith("system/") && !it.path.startsWith("apps/") }.flatMap { f -> Regex("\\b[A-Z][a-zA-Z]{2,}\\b").findAll(f.body).map { it.value }.toList() }.distinct().take(20)
        return (names + topApps(6)).joinToString(", ")
    }

    // ---- The AI decides what to keep ----

    private val personal = Regex(
        "\\b(my|i am|i'm|i m|i live|i work|i like|i love|i hate|i prefer|i usually|i always|i never|call me|mera|meri|mere|main|mujhe|i have|i study|i drive|i wake|i sleep|i need|i want|i use|i play|i watch|i listen|i'm learning|i am learning|preparing|exam|my name)\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * After a chat turn: keeps the exchange, and when it looks personal (or a few turns have gathered) asks the AI, in fast mode and
     * never more than every 30 seconds, which lasting facts to file where, and which old notes are now wrong. Silent.
     */
    suspend fun learn(brain: Brain, user: String, reply: String) {
        if (!on() || !brain.configured()) return
        synchronized(this) { pending.add(user to reply); while (pending.size > 6) pending.removeAt(0) }
        val hit = personal.containsMatchIn(user) && user.length in 8..400
        val now = System.currentTimeMillis()
        val due = hit || pending.size >= 4
        if (!due || now - lastLearn < 30_000) return
        lastLearn = now
        val turns = synchronized(this) { pending.toList().also { pending.clear() } }
        val have = synchronized(this) {
            "PROFILE NOW:\n" + (files["profile"]?.body?.take(1400) ?: "(empty)") + "\nOTHER FILES: " + files.keys.filter { !it.startsWith("system/") && !it.startsWith("apps/") && it != "profile" }.joinToString(", ").ifBlank { "(none)" }
        }
        val convo = turns.joinToString("\n") { "USER: ${it.first.take(300)}\nASSISTANT: ${it.second.take(200)}" }
        val sys = "You keep a private, deep memory about the user of a voice assistant, the way a close, observant friend would, so that every answer can be shaped to them. " +
            "From the conversation, decide what is worth remembering for months or years. Think wide: name, nicknames, age group, where they are from and live, languages and accent, work, study, exams and goals, skills, money habits they state, " +
            "family, friends, partners, who they are close to and how they talk about each person, pets, what they love and hate, food and diet, music, shows, games, sports, hobbies, humour, values, opinions, fears, " +
            "daily routine, sleep, health habits they state about themselves, devices and apps they rely on, how they like answers (short, detailed, Hindi, Hinglish, formal, jokes, blunt), pet peeves with the assistant, and how they behave and feel when talking to it. " +
            "Also note corrections the user makes to the assistant. Skip small talk, one-off questions, commands, temporary moods, and anything already filed. Lines are short, third person, factual, e.g. 'Preparing for the CDS exam.' " +
            "Output one operation per line, at most 8, nothing else:\n" +
            "ADD profile | <fact about who they are>\nADD topics/<subject> | <fact: tastes, habits, opinions, style>\nADD areas/<ongoing-thing> | <fact>\nADD people/<first-name> | <relationship and what matters about them>\n" +
            "DEL <file> | <words of an old note that is now wrong or contradicted>\nIf nothing is worth keeping output exactly NONE."
        val out = brain.ask(emptyList(), have + "\n\nCONVERSATION:\n" + convo, system = sys, fast = true).getOrNull()?.trim().orEmpty()
        if (out.isEmpty() || out.startsWith("NONE", true)) return
        for (raw in out.lines().take(10)) {
            val l = raw.trim().trimStart('-', '*', '•', ' ')
            val m = Regex("^(ADD|DEL)\\s+([^|]+)\\|\\s*(.+)$", RegexOption.IGNORE_CASE).find(l) ?: continue
            val path = m.groupValues[2].trim()
            val txt = m.groupValues[3].trim()
            if (path.startsWith("system", true) || path.startsWith("apps/", true)) continue
            if (m.groupValues[1].equals("ADD", true)) addLine(path, txt) else removeLike(normPath(path), txt)
        }
    }

    @Synchronized private fun removeLike(path: String, text: String) {
        val f = files[path] ?: return
        val keep = f.lines.filterNot { similar(it.removePrefix("- "), text) }
        if (keep.size != f.lines.size) { f.body = keep.joinToString("\n"); f.updated = System.currentTimeMillis(); if (f.body.isBlank()) files.remove(path); save() }
    }

    // ---- Spoken commands ----

    private val rememberRe = Regex("^(?:please )?(?:remember|note|save|yaad rakh(?:o|na)?|yaad rakho)(?: that| ki)? (.{3,})$", RegexOption.IGNORE_CASE)
    private val forgetRe = Regex("^(?:please )?(?:forget|delete|remove|bhool ja(?:o|na)?) (?:that |about |what i said about )?(.{3,})$", RegexOption.IGNORE_CASE)
    private val listRe = Regex("^(?:what do you (?:remember|know) about me|what have you learned about me|tell me what you remember)\\??$", RegexOption.IGNORE_CASE)

    /** "remember that…", "forget…", "what do you know about me". Returns the spoken answer, or null if it isn't a memory command. */
    fun command(raw: String): String? {
        val t = raw.trim().trimEnd('.', '!')
        if (listRe.matches(t)) {
            val l = files["profile"]?.lines?.take(6).orEmpty()
            return if (l.isEmpty()) "Not much yet. The more we talk, the more I'll know." else "Here's what I know. " + l.joinToString(" ") { it.removePrefix("- ").trimEnd('.') + "." }
        }
        rememberRe.find(t)?.let { m ->
            val what = m.groupValues[1].trim()
            if (what.startsWith("to ", true) || what.split(' ').size < 2) return null // "remember to call mom" is a reminder
            addLine("profile", what.replaceFirstChar { it.uppercase() })
            return "Noted."
        }
        forgetRe.find(t)?.let { m ->
            val what = m.groupValues[1]
            if (Regex("^(?:what you|your |the (?:chat|conversation)|this chat|skills|everything$)", RegexOption.IGNORE_CASE).containsMatchIn(what)) return null
            return if (forget(what) == 0) "I don't have anything like that." else "Done."
        }
        return null
    }
}
