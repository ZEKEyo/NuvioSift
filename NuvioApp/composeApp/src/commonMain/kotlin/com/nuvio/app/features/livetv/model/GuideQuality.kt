package com.nuvio.app.features.livetv.model

import com.nuvio.app.features.livetv.sports.matchQualityTier

// QualityGuess ported from Nuvio + IPTV TV (4d186923e). Mobile guide integration by ghbarker.
// https://github.com/homelessbrian/NuvioPlusIPTV/blob/a5f5e5166/app/src/main/java/com/nuvio/tv/livetv/model/QualityGuess.kt
// SPDX-License-Identifier: GPL-3.0-only

/**
 * The picture quality a channel's own name or category announces ("BEIN SPORTS 1 FHD", "Canal+ ᴴᴰ",
 * "4K | Movies"), as the same SD / HD / FHD / 4K labels the played quality uses. This costs no
 * network connection (opening every stream to look would use up a provider's connection limit), so the
 * badges can be on every row before anything plays. What a channel really played at, once it has
 * played, always wins over this guess.
 */
internal object GuideQuality {
    private val uhd = Regex("""(?<![A-Za-z0-9])(4K|UHD|2160P?)(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val fhd = Regex("""(?<![A-Za-z0-9])(FHD|FULL[ _-]?HD|1080[PI]?)(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val hd = Regex("""(?<![A-Za-z0-9])(HD|HEVC[ _-]?HD|720P?)(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val sd = Regex("""(?<![A-Za-z0-9])(SD|LQ|480P?|576P?)(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)

    /** A copied channel uses its original stream's measurements, including Mobile's dimensions. */
    fun lastPlayed(channel: LiveChannel, played: Map<String, String>): String? =
        played[channel.key] ?: played[ChannelPlacement.baseKeyOf(channel.key)]

    fun badge(channel: LiveChannel, saved: String?): String? {
        return when (val tier = saved?.let(::matchQualityTier)) {
            "4K", "FHD", "HD", "SD" -> tier
            "UHD" -> "4K"
            else -> of(channel.name, channel.group)
        }
    }

    /** The label announced by [name] (first) or else [group]; null when neither says. */
    fun of(name: String, group: String? = null): String? = from(name) ?: group?.let { from(it) }

    private fun from(text: String): String? {
        if (text.isBlank()) return null
        // Playlist lists often write the tag in small raised letters: ᴴᴰ, ᶠᴴᴰ, ᵁᴴᴰ, ⁴ᴷ, ˢᴰ.
        val t = text
            .replace("ᵁᴴᴰ", " UHD ").replace("⁴ᴷ", " 4K ").replace("ᶠᴴᴰ", " FHD ")
            .replace("ᴴᴰ", " HD ").replace("ˢᴰ", " SD ")
        return when {
            uhd.containsMatchIn(t) -> "4K"
            fhd.containsMatchIn(t) -> "FHD"
            hd.containsMatchIn(t) -> "HD"
            sd.containsMatchIn(t) -> "SD"
            else -> null
        }
    }
}
