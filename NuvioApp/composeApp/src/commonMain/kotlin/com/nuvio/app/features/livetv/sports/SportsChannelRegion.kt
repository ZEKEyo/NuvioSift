package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.model.LiveChannel
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.iptv_sports_region_all
import nuvio.composeapp.generated.resources.lang_arabic
import nuvio.composeapp.generated.resources.lang_dutch
import nuvio.composeapp.generated.resources.lang_english
import nuvio.composeapp.generated.resources.lang_french
import nuvio.composeapp.generated.resources.lang_german
import nuvio.composeapp.generated.resources.lang_italian
import nuvio.composeapp.generated.resources.lang_polish
import nuvio.composeapp.generated.resources.lang_russian
import nuvio.composeapp.generated.resources.lang_spanish
import nuvio.composeapp.generated.resources.lang_turkish
import nuvio.composeapp.generated.resources.livetv_country_au
import nuvio.composeapp.generated.resources.livetv_country_ca
import nuvio.composeapp.generated.resources.livetv_country_gb
import nuvio.composeapp.generated.resources.livetv_country_ie
import nuvio.composeapp.generated.resources.livetv_country_us
import nuvio.composeapp.generated.resources.livetv_sports_language_portuguese
import nuvio.composeapp.generated.resources.livetv_sports_region_australia_nz
import nuvio.composeapp.generated.resources.livetv_sports_region_english_all
import nuvio.composeapp.generated.resources.livetv_sports_region_uk_short
import nuvio.composeapp.generated.resources.livetv_sports_region_usa_short
import org.jetbrains.compose.resources.StringResource

/**
 * "Channels from": which region's (or language's) channels a game's list shows.
 *
 * Worked out from what's already matched to a game (a dozen channels at most), never by
 * searching the guide again, so changing it is instant and costs no loading time. Saved in
 * [SportsSettings.channelRegion]: "" = all, "UK"/"US"/"IE"/"CA"/"AU", "EN" = any of those, or
 * "lang:es" and the like for a language.
 */
internal object ChannelRegions {
    const val ENGLISH = "EN"
    private val ENGLISH_REGIONS = setOf("UK", "US", "IE", "CA", "AU")

    private val LANGUAGES = listOf(
        "es" to Res.string.lang_spanish, "fr" to Res.string.lang_french, "de" to Res.string.lang_german,
        "it" to Res.string.lang_italian, "pt" to Res.string.livetv_sports_language_portuguese,
        "nl" to Res.string.lang_dutch, "pl" to Res.string.lang_polish, "tr" to Res.string.lang_turkish,
        "ar" to Res.string.lang_arabic, "ru" to Res.string.lang_russian
    )

    /** Every choice, for Sports settings (the game page offers only the ones its channels have). */
    val all: List<Pair<String, StringResource>> = listOf(
        "" to Res.string.iptv_sports_region_all,
        ENGLISH to Res.string.livetv_sports_region_english_all,
        "UK" to Res.string.livetv_country_gb,
        "US" to Res.string.livetv_country_us,
        "IE" to Res.string.livetv_country_ie,
        "CA" to Res.string.livetv_country_ca,
        "AU" to Res.string.livetv_sports_region_australia_nz
    ) + LANGUAGES.map { (code, name) -> "lang:$code" to name }

    fun name(code: String): StringResource = all.firstOrNull { it.first == code }?.second ?: Res.string.iptv_sports_region_all

    /** The short form, for the button on the game page. */
    fun shortName(code: String): StringResource = when (code) {
        "" -> Res.string.iptv_sports_region_all
        ENGLISH -> Res.string.lang_english
        "UK" -> Res.string.livetv_sports_region_uk_short
        "US" -> Res.string.livetv_sports_region_usa_short
        "AU" -> Res.string.livetv_country_au
        else -> name(code)
    }

    /** Does a channel from [channelCode] (see [SportsMatcher.channelRegionCode]) belong to [choice]? */
    fun includes(channelCode: String?, choice: String): Boolean = when {
        choice.isBlank() -> true
        channelCode == null -> false
        choice == ENGLISH -> channelCode in ENGLISH_REGIONS
        else -> channelCode == choice
    }

    fun includes(ch: LiveChannel, choice: String): Boolean =
        choice.isBlank() || includes(SportsMatcher.channelRegionCode(ch), choice)

    /**
     * [list] with the chosen region's channels moved up (your own picks stay on top; the order
     * is otherwise kept). Used for every game, so reminders, Watch now and the home rows pick a
     * channel from your region too.
     */
    fun regionFirst(list: List<ChannelMatch>, choice: String): List<ChannelMatch> {
        if (choice.isBlank() || list.size < 2) return list
        return list.sortedWith(
            compareByDescending<ChannelMatch> { if (it.score >= 150) 1 else 0 }
                .thenByDescending { if (includes(it.channel, choice)) 1 else 0 }
        )
    }

    /** The choices a game's channels offer, with how many of its channels each one has. */
    fun choicesFor(codes: Collection<String?>, current: String): List<Pair<String, Int>> {
        val counts = codes.filterNotNull().groupingBy { it }.eachCount()
        val out = ArrayList<Pair<String, Int>>()
        val english = codes.count { it != null && it in ENGLISH_REGIONS }
        // "English" is worth offering when it groups more than one region, or sets them apart from other languages.
        val englishRegions = counts.keys.count { it in ENGLISH_REGIONS }
        if (english > 0 && (englishRegions > 1 || counts.keys.any { it !in ENGLISH_REGIONS })) out += ENGLISH to english
        counts.entries.sortedByDescending { it.value }.forEach { (code, n) -> out += code to n }
        if (current.isNotBlank() && out.none { it.first == current }) out += current to 0
        return out
    }
}
