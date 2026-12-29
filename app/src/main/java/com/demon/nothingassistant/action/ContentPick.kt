package com.demon.nothingassistant.action

/**
 * "The third video": which boxes on screen are the content, in reading order. Toolbars, bottom bars, chips,
 * ads and the small buttons inside a card are left out, so counting matches what a person would count.
 */
object ContentPick {
    class Box(val label: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
        fun holds(o: Box) = left <= o.left && top <= o.top && right >= o.right && bottom >= o.bottom
    }

    val nouns = setOf(
        "video", "videos", "song", "songs", "track", "reel", "short", "clip", "episode", "movie",
        "result", "post", "story", "photo", "picture", "image", "chat", "conversation", "email", "mail", "item", "card", "link", "product"
    )
    private val playable = setOf("video", "videos", "song", "songs", "track", "reel", "short", "clip", "episode", "movie")

    private val I = RegexOption.IGNORE_CASE
    private val media = Regex("\\b\\d{1,2}:\\d{2}\\b|\\bviews?\\b|\\bminutes?\\b|\\bseconds?\\b|\\bplays\\b|\\bplay (?:video|song|short)\\b", I)
    private val advert = Regex("\\bsponsored\\b|^ad\\b|\\bad ·|\\bpromoted\\b", I)

    /** Indexes into [boxes] of the content items for [noun] on a [w] x [h] screen, top to bottom. */
    fun pick(boxes: List<Box>, noun: String, w: Int, h: Int): List<Int> {
        var keep = boxes.indices.filter { i ->
            val b = boxes[i]
            b.top >= h * 0.09f && b.top <= h * 0.86f && b.bottom <= h * 0.98f && b.width >= w * 0.28f && b.height >= h * 0.055f && !advert.containsMatchIn(b.label)
        }
        // A wrapper around a whole list is not an item.
        keep = keep.filter { i ->
            val inner = keep.count { j -> j != i && boxes[i].holds(boxes[j]) && boxes[j].height < boxes[i].height * 0.6f }
            inner < 3 && !(inner >= 1 && boxes[i].height > h * 0.6f)
        }
        // The parts inside one card are one item.
        keep = keep.filter { i ->
            keep.none { j ->
                j != i && boxes[j].holds(boxes[i]) && !(boxes[i].holds(boxes[j]) && j > i)
            }
        }
        if (noun in playable) keep.filter { media.containsMatchIn(boxes[it].label) }.takeIf { it.isNotEmpty() }?.let { keep = it }
        return keep.sortedWith(compareBy({ boxes[it].top / 60 }, { boxes[it].left }))
    }
}
