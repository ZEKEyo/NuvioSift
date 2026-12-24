package com.nuvio.sift.core

/** Finds stage directions in closed captions. Ordinary dialogue is only used for context. */
object SiftSubtitleScenes {
    enum class Kind { INTIMATE, SEX, NUDITY }
    data class Range(val startMs: Long, val endMs: Long, val kind: Kind)

    private val tag = Regex("""\[([^\[\]]{1,160})]|\(([^()]{1,160})\)""")
    private val spaces = Regex("""[^\p{L}\p{N}]+""")
    private val nudity = Regex("""^(?:(?:full frontal|brief|partial|male|female|explicit) )*(?:nudity|nude scene|naked|nude|topless)$|^(?:he|she|they|man|woman) (?:is |are |stands? |lies? |lying |standing |completely )*(?:nude|naked|topless)$""")
    private val explicit = Regex("""\b(?:lovemaking|making love|having sex|sex scene|orgasm|climaxing|sexual (?:moaning|grunting)|(?:sensual|erotic|ecstatic) moaning|(?:kissing|groaning|panting|sighs|moaning) passionately|sensual music)\b""")
    private val strong = Regex("""\b(?:moans?|moaning|beds? (?:squeaking|creaking|squeaks|creaks)|bedsqueaking|rhythmic thumping)\b""")
    private val soft = Regex("""\b(?:pants|panting|heavy breathing|breathing (?:heavily|hard)|kissing|smooching|breathless|gasping softly|whispering intimately|sighing softly|clothes rustling|zipper|unzipping|grunting softly)\b""")
    private val otherContext = Regex("""\b(?:fight|fighting|punch|kick|shoot|shot|gun|gunshots?|gunfire|bullet|sword|knife|blood|bleeding|hurt|pain|painfully|wound|wounded|doctor|hospital|ambulance|medic|run|running|chase|chasing|monster|attack|kill|killing|dying|battle|enemy|enemies|army|soldier|police|bomb|explosion|fire|train|training|workout|race|finish line|cpr|breathe|inhaler)\b""")

    private fun classify(text: String): Kind? {
        var best: Kind? = null
        for (match in tag.findAll(text)) {
            val label = spaces.replace(match.value.lowercase(), " ").trim()
            when {
                nudity.matches(label) -> return Kind.NUDITY
                explicit.containsMatchIn(label) -> best = Kind.SEX
                strong.containsMatchIn(label) -> best = Kind.SEX
                best == null && soft.containsMatchIn(label) -> best = Kind.INTIMATE
            }
        }
        return best
    }

    fun <T> detect(cues: List<T>, startUs: (T) -> Long, endUs: (T) -> Long, text: (T) -> String): List<Range> {
        val hits = mutableListOf<Range>()
        val ordered = if (cues.indices.any { it > 0 && startUs(cues[it]) < startUs(cues[it - 1]) }) {
            cues.sortedBy(startUs)
        } else cues
        var left = 0
        for ((index, cue) in ordered.withIndex()) {
            val line = text(cue)
            if ('[' !in line && '(' !in line) continue
            val kind = classify(line) ?: continue
            val start = startUs(cue)
            if (endUs(cue) <= start) continue
            // Check the full time window, even when short captions occupy more than six rows.
            if (kind != Kind.NUDITY && tag.findAll(line).none { explicit.containsMatchIn(it.value.lowercase()) }) {
                while (left < index && startUs(ordered[left]) < start - 20_000_000L) left++
                var j = left
                var unrelated = false
                while (j < ordered.size && startUs(ordered[j]) <= start + 20_000_000L) {
                    if (otherContext.containsMatchIn(text(ordered[j++]).lowercase())) {
                        unrelated = true
                        break
                    }
                }
                if (unrelated) continue
            }
            hits.add(Range(start / 1_000L, endUs(cue) / 1_000L, kind))
        }

        val scenes = mutableListOf<Range>()
        var i = 0
        while (i < hits.size) {
            val first = hits[i++]
            var end = first.endMs
            var kind = first.kind
            var distinct = false
            while (i < hits.size && hits[i].startMs <= end + 18_000L) {
                val next = hits[i++]
                if (next.startMs != first.startMs) distinct = true
                end = maxOf(end, next.endMs)
                kind = maxOf(kind, next.kind)
            }
            // A lone ambiguous sound (or two tracks showing it at once) is not enough.
            if (kind == Kind.INTIMATE && !distinct) continue
            val start = (first.startMs - 2_000L).coerceAtLeast(0L)
            scenes.add(Range(start, maxOf(end + 3_000L, start + 6_000L), kind))
        }
        return scenes
    }
}
