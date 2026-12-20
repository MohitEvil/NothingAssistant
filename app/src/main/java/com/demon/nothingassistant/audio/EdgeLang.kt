package com.demon.nothingassistant.audio

import org.json.JSONArray
import java.io.File
import java.util.Locale

/**
 * Language handling for the free Edge voices: which language a piece of text is in, which Edge voice should read it,
 * and how to cut a reply into pieces so the first sound starts early and each piece is read in its own language's voice.
 * Only the Edge voice uses this; every other voice reads what it is given.
 */
object EdgeLang {
    /** One thing to synthesise. [lang] is "" when the voice the person chose should be used as it is. */
    class Piece(val text: String, val lang: String)

    // ---- detecting the language ----

    private fun scriptOf(c: Char): String = when (c.code) {
        in 0x0900..0x097F -> "hi"
        in 0x0980..0x09FF -> "bn"
        in 0x0A00..0x0A7F -> "pa"
        in 0x0A80..0x0AFF -> "gu"
        in 0x0B80..0x0BFF -> "ta"
        in 0x0C00..0x0C7F -> "te"
        in 0x0C80..0x0CFF -> "kn"
        in 0x0D00..0x0D7F -> "ml"
        in 0x0E00..0x0E7F -> "th"
        in 0xAC00..0xD7AF, in 0x1100..0x11FF -> "ko"
        in 0x3040..0x30FF -> "ja"
        in 0x4E00..0x9FFF -> "zh"
        in 0x0600..0x06FF -> "ar"
        in 0x0400..0x04FF -> "ru"
        in 0x0370..0x03FF -> "el"
        in 0x0590..0x05FF -> "he"
        else -> if (c.isLetter() && c.code < 0x250) "latin" else ""
    }

    private val stop = mapOf(
        "es" to setOf("el", "la", "los", "las", "de", "que", "y", "en", "un", "una", "es", "por", "con", "para", "no", "se", "lo", "como", "pero", "más", "esto", "está", "tengo", "puedo", "hola", "gracias", "cómo", "qué", "estoy", "muy", "bien", "abrir"),
        "fr" to setOf("le", "la", "les", "de", "des", "et", "est", "un", "une", "que", "pour", "pas", "vous", "je", "il", "elle", "nous", "dans", "sur", "avec", "ce", "mais", "merci", "bonjour", "comment", "ouvrir", "suis", "très", "oui"),
        "de" to setOf("der", "die", "das", "und", "ist", "nicht", "ich", "sie", "es", "ein", "eine", "mit", "für", "auf", "den", "dem", "zu", "von", "auch", "wie", "danke", "bitte", "hallo", "was", "kann", "habe", "sehr"),
        "pt" to setOf("o", "a", "os", "as", "de", "que", "e", "em", "um", "uma", "não", "com", "para", "por", "é", "mais", "como", "isso", "está", "obrigado", "obrigada", "olá", "você", "tenho", "posso", "muito", "abrir"),
        "it" to setOf("il", "lo", "la", "gli", "le", "di", "che", "e", "è", "un", "una", "per", "non", "con", "sono", "come", "ma", "più", "questo", "grazie", "ciao", "ho", "posso", "molto", "aprire", "anche"),
        "id" to setOf("yang", "dan", "di", "ke", "dari", "ini", "itu", "untuk", "dengan", "tidak", "saya", "anda", "ada", "akan", "bisa", "terima", "kasih", "selamat", "apa", "bagaimana", "buka", "sudah", "juga"),
        "tr" to setOf("ve", "bir", "bu", "için", "ile", "değil", "ben", "sen", "var", "mi", "mı", "çok", "ama", "nasıl", "evet", "hayır", "teşekkürler", "merhaba", "açmak", "tamam"),
        "nl" to setOf("de", "het", "een", "en", "van", "is", "niet", "ik", "je", "dat", "op", "te", "met", "voor", "ze", "maar", "dank", "alsjeblieft", "hallo", "hoe", "kan", "heb", "zeer")
    )

    private val hinglish = setOf(
        "hai", "hain", "kya", "nahi", "nahin", "aap", "mera", "meri", "mere", "tum", "karo", "kar", "karna", "raha", "rahi", "rahe", "hoon", "ho", "bhi", "aur", "toh", "ka", "ki", "ke", "ko", "se", "mein", "main",
        "kaise", "kyun", "kyon", "abhi", "theek", "thik", "accha", "achha", "haan", "ji", "bhai", "chalo", "bolo", "batao", "bata", "dikhao", "khol", "kholo", "band", "chalu", "kuch", "koi", "yeh", "ye", "woh", "wo", "hum", "apna", "apne", "liye", "wala", "wali", "sab", "bahut", "zyada", "thoda"
    )

    private fun words(t: String) = Regex("[\\p{L}']+").findAll(t.lowercase()).map { it.value }.toList()

    /** Language code of [text] ("hi", "ar", "es", "en", "en-IN" for romanised Hindi…), or "" when it is too short to tell. */
    fun detect(text: String): String {
        val letters = text.filter { it.isLetter() }
        if (letters.length < 2) return ""
        val counts = HashMap<String, Int>()
        for (c in letters) { val s = scriptOf(c); if (s.isNotEmpty()) counts[s] = (counts[s] ?: 0) + 1 }
        if (counts.isEmpty()) return ""
        val top = counts.maxByOrNull { it.value }!!
        if (top.key != "latin") {
            // Han with any kana is Japanese; Arabic letters only Urdu uses make it Urdu; Cyrillic with Ukrainian letters is Ukrainian.
            if (top.key == "zh" && (counts["ja"] ?: 0) > 0) return "ja"
            if (top.key == "ja" || top.key == "ko" || top.key == "zh") return top.key
            if (top.key == "ar" && letters.any { it in "ٹڈڑںےھگچپ" }) return "ur"
            if (top.key == "ru" && letters.any { it in "іїєґІЇЄҐ" }) return "uk"
            return top.key
        }
        val w = words(text)
        if (w.size < 2) return ""
        val hits = w.count { it in hinglish }
        if (hits >= 2 && hits * 100 / w.size >= 22) return "en-IN"
        var best = ""
        var bestHits = 0
        for ((lang, set) in stop) {
            val h = w.count { it in set }
            if (h > bestHits) { best = lang; bestHits = h }
        }
        if (bestHits >= 2 && bestHits * 100 / w.size >= 20 && text.any { it.code > 0x7F || bestHits >= 3 }) return best
        return "en"
    }

    // ---- choosing the voice ----

    private val table: Map<String, Pair<String, String>> = mapOf(
        // language -> (female, male)
        "hi" to ("hi-IN-SwaraNeural" to "hi-IN-MadhurNeural"),
        "bn" to ("bn-IN-TanishaaNeural" to "bn-IN-BashkarNeural"),
        "ta" to ("ta-IN-PallaviNeural" to "ta-IN-ValluvarNeural"),
        "te" to ("te-IN-ShrutiNeural" to "te-IN-MohanNeural"),
        "gu" to ("gu-IN-DhwaniNeural" to "gu-IN-NiranjanNeural"),
        "kn" to ("kn-IN-SapnaNeural" to "kn-IN-GaganNeural"),
        "ml" to ("ml-IN-SobhanaNeural" to "ml-IN-MidhunNeural"),
        "mr" to ("mr-IN-AarohiNeural" to "mr-IN-ManoharNeural"),
        "pa" to ("pa-IN-VaaniNeural" to "pa-IN-OjasNeural"),
        "ur" to ("ur-IN-GulNeural" to "ur-IN-SalmanNeural"),
        "ar" to ("ar-SA-ZariyahNeural" to "ar-SA-HamedNeural"),
        "ru" to ("ru-RU-SvetlanaNeural" to "ru-RU-DmitryNeural"),
        "uk" to ("uk-UA-PolinaNeural" to "uk-UA-OstapNeural"),
        "es" to ("es-ES-ElviraNeural" to "es-ES-AlvaroNeural"),
        "fr" to ("fr-FR-DeniseNeural" to "fr-FR-HenriNeural"),
        "de" to ("de-DE-KatjaNeural" to "de-DE-ConradNeural"),
        "it" to ("it-IT-ElsaNeural" to "it-IT-DiegoNeural"),
        "pt" to ("pt-BR-FranciscaNeural" to "pt-BR-AntonioNeural"),
        "nl" to ("nl-NL-ColetteNeural" to "nl-NL-MaartenNeural"),
        "ja" to ("ja-JP-NanamiNeural" to "ja-JP-KeitaNeural"),
        "ko" to ("ko-KR-SunHiNeural" to "ko-KR-InJoonNeural"),
        "zh" to ("zh-CN-XiaoxiaoNeural" to "zh-CN-YunxiNeural"),
        "th" to ("th-TH-PremwadeeNeural" to "th-TH-NiwatNeural"),
        "tr" to ("tr-TR-EmelNeural" to "tr-TR-AhmetNeural"),
        "id" to ("id-ID-GadisNeural" to "id-ID-ArdiNeural"),
        "el" to ("el-GR-AthinaNeural" to "el-GR-NestorasNeural"),
        "he" to ("he-IL-HilaNeural" to "he-IL-AvriNeural"),
        "en-IN" to ("en-IN-NeerjaNeural" to "en-IN-PrabhatNeural"),
        "en" to ("en-US-AriaNeural" to "en-US-GuyNeural")
    )

    /** Well-known male Edge voice names, used when the voice list has not been downloaded yet. */
    private val maleNames = setOf("Guy", "Davis", "Eric", "Christopher", "Brian", "Andrew", "Ryan", "Roger", "Steffan", "Tony", "Jason", "Jacob", "Prabhat", "Madhur", "Henri", "Conrad", "Alvaro", "Diego", "Antonio", "Dmitry", "Hamed", "Keita", "InJoon", "Yunxi", "Ahmet", "Niwat", "Ardi", "Mohan", "Valluvar", "Salman", "Ostap", "Maarten")

    private class Listed(val shortName: String, val locale: String, val gender: String)

    private fun listed(cache: File): List<Listed>? = runCatching {
        val arr = JSONArray(File(cache, "edge_voices.json").readText())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val s = o.optString("ShortName")
            if (s.isBlank()) null else Listed(s, o.optString("Locale"), o.optString("Gender"))
        }.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** The Edge voice that should read [lang]: the person's own pick when it already fits (or reads many languages), else a voice of that language with the same gender. */
    fun voiceFor(lang: String, base: String, cache: File): String {
        if (lang.isBlank() || base.isBlank()) return base
        val baseLoc = base.split('-').take(2).joinToString("-")
        val baseLang = baseLoc.substringBefore('-').lowercase(Locale.ROOT)
        if (base.contains("Multilingual", true)) return base
        val want = lang.substringBefore('-').lowercase(Locale.ROOT)
        // Already the right language (and for romanised Hindi, already an Indian English voice).
        if (lang == "en-IN") { if (baseLoc.equals("en-IN", true)) return base }
        else if (baseLang == want) return base
        val list = listed(cache)
        val gender = list?.firstOrNull { it.shortName == base }?.gender?.lowercase(Locale.ROOT).orEmpty()
        val male = gender == "male" || (gender.isEmpty() && base.substringAfterLast('-').removeSuffix("Neural") in maleNames)
        // English for someone with an Indian voice: keep the Indian accent.
        val key = if (lang == "en" && baseLoc.endsWith("-IN", true)) "en-IN" else lang
        val pick = table[key] ?: table[want] ?: return base
        val preferred = if (male) pick.second else pick.first
        if (list == null) return preferred
        if (list.any { it.shortName == preferred }) return preferred
        val alt = list.firstOrNull { it.locale.substringBefore('-').equals(want, true) && it.gender.equals(if (male) "Male" else "Female", true) }
            ?: list.firstOrNull { it.locale.substringBefore('-').equals(want, true) }
        return alt?.shortName ?: base
    }

    // ---- cutting a reply into pieces ----

    private val sentenceEnd = Regex("(?<=[.!?\u0964\u0965\u061F\u3002\uFF01\uFF1F])\\s+|\\n+")
    private val clauseEnd = Regex("(?<=[,;:\u2014\u2013\u060C])\\s+")

    private fun breakLong(s: String, max: Int): List<String> {
        if (s.length <= max) return listOf(s)
        val out = ArrayList<String>()
        var cur = StringBuilder()
        for (part in s.split(clauseEnd)) {
            if (cur.isNotEmpty() && cur.length + part.length + 1 > max) { out.add(cur.toString().trim()); cur = StringBuilder() }
            cur.append(part).append(' ')
        }
        if (cur.isNotBlank()) out.add(cur.toString().trim())
        // A clause that is still too long is cut at a space.
        return out.flatMap { p ->
            if (p.length <= max * 3 / 2) listOf(p) else {
                val res = ArrayList<String>()
                var rest = p
                while (rest.length > max * 3 / 2) {
                    val cut = rest.lastIndexOf(' ', max).takeIf { it > max / 2 } ?: max
                    res.add(rest.substring(0, cut).trim()); rest = rest.substring(cut).trim()
                }
                if (rest.isNotEmpty()) res.add(rest)
                res
            }
        }
    }

    /**
     * The pieces to speak, in order. The first piece is short so sound starts early; the rest are grouped by language
     * (a Hindi sentence between English ones gets its own voice) up to about [group] characters each.
     * When [auto] is false the language is left blank and the chosen voice reads everything.
     */
    fun plan(text: String, auto: Boolean, group: Int = 230, firstMax: Int = 110): List<Piece> {
        val t = text.trim()
        if (t.length <= 70) return listOf(Piece(t, if (auto) detect(t) else ""))
        val sentences = t.split(sentenceEnd).map { it.trim() }.filter { it.isNotEmpty() }.flatMap { breakLong(it, 150) }
        if (sentences.isEmpty()) return listOf(Piece(t, ""))
        // A language per sentence; very short ones follow their neighbour so the voice does not flip for "Okay.".
        val langs = sentences.map { if (auto && words(it).size >= 3) detect(it) else "" }.toMutableList()
        for (i in langs.indices) if (auto && langs[i].isEmpty()) langs[i] = langs.getOrNull(i - 1)?.takeIf { it.isNotEmpty() } ?: langs.drop(i + 1).firstOrNull { it.isNotEmpty() } ?: ""
        val out = ArrayList<Piece>()
        var i = 0
        // First piece: the first sentence (joined with the next while it is tiny), never longer than firstMax.
        var first = sentences[0]
        var j = 1
        while (first.length < 14 && j < sentences.size && langs[j] == langs[0]) { first += " " + sentences[j]; j++ }
        if (first.length > firstMax) {
            val cut = first.lastIndexOf(' ', firstMax).takeIf { it > 30 } ?: firstMax
            val head = first.substring(0, cut).trim()
            val tail = first.substring(cut).trim()
            out.add(Piece(head, langs[0]))
            // the tail goes back in front of the next sentence
            val rebuilt = ArrayList<String>(); val rl = ArrayList<String>()
            rebuilt.add(tail); rl.add(langs[0])
            for (k in j until sentences.size) { rebuilt.add(sentences[k]); rl.add(langs[k]) }
            return out + group(rebuilt, rl, group)
        }
        out.add(Piece(first, langs[0]))
        i = j
        val rest = sentences.drop(i); val rl = langs.drop(i)
        return out + group(rest, rl, group)
    }

    private fun group(sentences: List<String>, langs: List<String>, max: Int): List<Piece> {
        val out = ArrayList<Piece>()
        var cur = StringBuilder()
        var curLang = ""
        for (k in sentences.indices) {
            val s = sentences[k]; val l = langs[k]
            if (cur.isNotEmpty() && (l != curLang || cur.length + s.length + 1 > max)) { out.add(Piece(cur.toString().trim(), curLang)); cur = StringBuilder() }
            if (cur.isEmpty()) curLang = l
            cur.append(s).append(' ')
        }
        if (cur.isNotBlank()) out.add(Piece(cur.toString().trim(), curLang))
        // A last scrap shorter than a few words joins the piece before it when the language is the same.
        if (out.size >= 2 && out.last().text.length < 24 && out[out.size - 2].lang == out.last().lang) {
            val last = out.removeAt(out.size - 1)
            val prev = out.removeAt(out.size - 1)
            out.add(Piece(prev.text + " " + last.text, prev.lang))
        }
        return out
    }
}
