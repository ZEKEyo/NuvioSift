package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream

/**
 * Nuvio Sift: for anime, sources that look like an English dub ("Dual Audio", "Dub", multi-audio)
 * come first within each addon, those also mentioning English subtitles first of all.
 * Set by the stream screen from the setting "Prefer English dub sources for anime".
 */
@Volatile internal var siftPreferDubStreams: Boolean = false

/** What is being opened, so only sources of that show and episode are floated (see SourceEpisodeMatcher). */
@Volatile internal var siftWantedTitle: String = ""
@Volatile internal var siftWantedSeason: Int? = null
@Volatile internal var siftWantedEpisode: Int? = null

private val DUB_HINT = Regex(
    "dual[ ._-]?audio|multi[ ._-]?audio|\\b(eng(lish)?[ ._-]?)?dub(bed|s)?\\b|\\beng\\s*\\+\\s*(jpn|jap)|\\ben\\s*\\+\\s*ja\\b",
    RegexOption.IGNORE_CASE
)
private val ENGLISH_SUB_HINT = Regex(
    "(eng(lish)?[ ._-]?subs?|multi[ ._-]?subs?|\\bsubs?[ ._-]?eng)",
    RegexOption.IGNORE_CASE
)

// Streaming-service web rips of dubs (Hulu, Funimation, Netflix...) usually carry the service's
// English closed captions inside the file: a dubtitle that already fits the file.
private val CAPTIONED_WEB_RIP = Regex(
    "\\b(hulu|hu|funi(mation)?|amzn|nf|netflix|dsnp|hidive|hidi)\\b.*web|web.*\\b(hulu|funi(mation)?|amzn|nf|netflix|dsnp|hidive)\\b|\\b(cc|sdh)\\b",
    RegexOption.IGNORE_CASE
)

internal fun siftDubScore(stream: Stream): Int {
    val text = listOfNotNull(stream.name, stream.title, stream.description, stream.behaviorHints?.filename)
        .joinToString(" ")
    // Another show (Shippuden for Naruto) or another episode: never floated, listed after the rest.
    val episodeMatch = SourceEpisodeMatcher.match(text, siftWantedTitle, siftWantedSeason, siftWantedEpisode)
    if (episodeMatch == SourceEpisodeMatcher.MISMATCH) return -1
    if (!DUB_HINT.containsMatchIn(text)) return 0
    var score = 1
    if (ENGLISH_SUB_HINT.containsMatchIn(text)) score += 1
    if (CAPTIONED_WEB_RIP.containsMatchIn(text)) score += 2
    // Confirmed to be this very episode (not a batch or an unlabelled file): ahead of the rest.
    if (episodeMatch == SourceEpisodeMatcher.MATCH) score += 1
    return score
}

/** Nuvio Sift: the source used last for this show; the most alike one is listed first, "Last used". */
@Volatile internal var siftLastUsedSource: com.nuvio.tv.core.sift.SiftLastUsed.Entry? = null
@Volatile internal var siftLastUsedStream: Stream? = null

internal fun siftStreamText(stream: Stream): String =
    listOfNotNull(stream.name, stream.title, stream.description, stream.behaviorHints?.filename).joinToString("\n")

internal fun groupStreamsByProvider(streams: List<Stream>): List<Stream> {
    val grouped = groupStreamsByProviderInOrder(streams)
    val last = siftLastUsedSource ?: return grouped.also { siftLastUsedStream = null }
    val best = grouped
        .filter {
            SourceEpisodeMatcher.match(siftStreamText(it), siftWantedTitle, siftWantedSeason, siftWantedEpisode) !=
                SourceEpisodeMatcher.MISMATCH
        }
        .maxByOrNull { com.nuvio.tv.core.sift.LastUsedMatcher.score(last.addon, last.text, it.addonName, siftStreamText(it)) }
        ?.takeIf {
            com.nuvio.tv.core.sift.LastUsedMatcher.score(last.addon, last.text, it.addonName, siftStreamText(it)) >=
                com.nuvio.tv.core.sift.LastUsedMatcher.SAME
        }
    siftLastUsedStream = best
    return if (best == null) grouped else listOf(best) + (grouped - best)
}

private fun groupStreamsByProviderInOrder(streams: List<Stream>): List<Stream> =
    (if (siftPreferDubStreams) streams.sortedByDescending(::siftDubScore) else streams)
        // Built-in Usenet results arrive already ranked across addons: kept in that order.
        .groupBy { stream -> stream.addonName.takeIf { stream.builtInUsenetRank == null } }
        .flatMap { (addonName, addonStreams) ->
            if (addonName == null) return@flatMap addonStreams
            addonStreams.groupBy { it.pluginSourceName?.takeIf(String::isNotBlank) ?: it.addonName }
                .entries.sortedBy { it.key.lowercase() }
                .flatMap { it.value }
        }

internal fun streamProviderHeader(stream: Stream, previous: Stream? = null): String? =
    stream.pluginSourceName?.takeIf {
        it.isNotBlank() && it != stream.addonName &&
            (previous?.addonName != stream.addonName || previous.pluginSourceName != it)
    }
