package com.demon.nothingassistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A piece of a long answer, so it can be laid out as a heading, a bullet, a numbered point or a short paragraph. */
sealed class Block {
    class Heading(val text: String) : Block()
    class Bullet(val lead: String, val text: String) : Block()
    class Numbered(val n: Int, val lead: String, val text: String) : Block()
    class Para(val text: String) : Block()
}

object ReplyBlocks {
    private val inlineNumbers = Regex("(?<=\\S)\\s+(?=\\d{1,2}[.)]\\s+[\\p{Lu}\"“‘(])")
    private val mdHeading = Regex("^#{1,6}\\s+(.*)$")
    private val boldLine = Regex("^(?:\\*\\*|__)(.+?)(?:\\*\\*|__):?$")
    private val bullet = Regex("^[-*•–—]\\s+(.*)$")
    private val numbered = Regex("^(\\d{1,2})[.)]\\s+(.*)$")
    private val lead = Regex("^(.{3,42}?):\\s+(.+)$")
    private val sentenceEnd = Regex("(?<=[.!?।])\\s+(?=[\\p{Lu}\"“‘(\\d])")

    private fun strip(s: String) = s.replace(Regex("(\\*\\*|__|`+|~~)"), "").replace(Regex("\\s+"), " ").trim()

    /** Splits an answer into blocks. A single short sentence stays one paragraph. */
    fun parse(raw: String): List<Block> {
        var t = raw.replace("\r", "").trim()
        // "Here are the headlines. 1. A. 2. B." on one line becomes a numbered list.
        if (!t.contains('\n') && Regex("(?:^|\\s)1[.)]\\s").containsMatchIn(t) && Regex("\\s2[.)]\\s").containsMatchIn(t)) t = inlineNumbers.replace(t, "\n")
        val out = ArrayList<Block>()
        for (line0 in t.split('\n')) addLine(line0.trim(), out)
        return out
    }

    private fun addLine(line: String, out: MutableList<Block>) {
        if (line.isEmpty()) return
            mdHeading.find(line)?.let { out.add(Block.Heading(strip(it.groupValues[1]).trimEnd(':'))) ; return }
            boldLine.find(line)?.let { out.add(Block.Heading(strip(it.groupValues[1]).trimEnd(':'))) ; return }
            bullet.find(line)?.let { m -> val s = strip(m.groupValues[1]); val l = lead.find(s); out.add(if (l != null) Block.Bullet(l.groupValues[1], l.groupValues[2]) else Block.Bullet("", s)) ; return }
            numbered.find(line)?.let { m -> val s = strip(m.groupValues[2]); val l = lead.find(s); out.add(if (l != null) Block.Numbered(m.groupValues[1].toInt(), l.groupValues[1], l.groupValues[2]) else Block.Numbered(m.groupValues[1].toInt(), "", s)) ; return }
            val s = strip(line)
            if (s.endsWith(":") && s.length <= 70 && !s.contains(". ")) { out.add(Block.Heading(s.trimEnd(':'))) ; return }
            // A long paragraph is cut into short ones, two sentences each.
            val parts = s.split(sentenceEnd)
            if (s.length > 260 && parts.size >= 3) {
                var i = 0
                while (i < parts.size) { out.add(Block.Para(parts.subList(i, minOf(i + 2, parts.size)).joinToString(" "))); i += 2 }
            } else out.add(Block.Para(s))
    }

    /** Whether an answer is long or shaped enough to deserve the reading layout instead of one big centred line. */
    fun worthReading(raw: String): Boolean = raw.length > 170 || raw.count { it == '\n' } >= 2 || Regex("(?m)^\\s*(?:[-*•]|\\d+[.)])\\s").containsMatchIn(raw)
}

/** A long answer laid out to be read: headings, bullets and numbered points, short paragraphs, left-aligned. */
@Composable
fun ReadingView(text: String, palette: GlyphPalette, modifier: Modifier = Modifier, maxHeight: Dp = 300.dp) {
    val blocks = remember(text) { ReplyBlocks.parse(text) }
    val mono = NFont.label
    Column(modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        blocks.forEachIndexed { i, b ->
            when (b) {
                is Block.Heading -> {
                    if (i > 0) Spacer(Modifier.height(10.dp))
                    Text(b.text.uppercase(), color = palette.muted, fontFamily = mono, fontSize = 10.sp, letterSpacing = 2.sp)
                    Spacer(Modifier.height(2.dp))
                }
                is Block.Bullet -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                    Text("•", color = palette.red, fontSize = 16.sp, modifier = Modifier.width(20.dp))
                    PointText(b.lead, b.text, palette, Modifier.weight(1f))
                }
                is Block.Numbered -> Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                    Text("%02d".format(b.n), color = palette.muted, fontFamily = mono, fontSize = 11.sp, modifier = Modifier.width(32.dp).padding(top = 3.dp))
                    PointText(b.lead, b.text, palette, Modifier.weight(1f))
                }
                is Block.Para -> Text(b.text, color = palette.fg, fontFamily = NFont.headline, fontSize = 15.sp, lineHeight = 23.sp, modifier = Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

@Composable
private fun PointText(lead: String, body: String, palette: GlyphPalette, modifier: Modifier) {
    Text(
        buildAnnotatedString {
            if (lead.isNotEmpty()) {
                withStyle(SpanStyle(color = palette.fg)) { append(lead) }
                withStyle(SpanStyle(color = palette.muted)) { append("  ") }
            }
            withStyle(SpanStyle(color = if (lead.isNotEmpty()) palette.fg.copy(alpha = 0.82f) else palette.fg)) { append(body) }
        },
        fontFamily = NFont.headline, fontSize = 15.sp, lineHeight = 22.sp, modifier = modifier
    )
}
