package com.nuvio.sift.core

/**
 * Sift's own settings that follow the account (Setup Sync and backups).
 *
 * Each app keeps them under its own names. In a saved setup they have one shared name, so a choice made
 * on the TV also arrives on the phone and the PC: `sift_setting_v1_<name>`, with `_p<N>` for the other
 * profiles, as `{"t": "b" | "i" | "str", "v": …}`. Only choices somebody made are saved, never defaults,
 * and a missing one never means "back to the default".
 *
 * Left out on purpose, because they depend on the device: listening to the audio, the head start,
 * connections, caches, seek previews and scanning the picture.
 */
object SiftSyncedSettings {
    const val PREFIX = "sift_setting_v1_"

    enum class Kind(val wire: String) { SWITCH("b"), NUMBER("i"), CHOICE("str") }

    class Setting internal constructor(
        val name: String,
        val kind: Kind,
        private val range: IntRange = IntRange.EMPTY,
        private val choices: Set<String> = emptySet(),
    ) {
        /** True when [value] (a Boolean, an Int or a String) is one this setting can have. */
        fun accepts(value: Any?): Boolean = when (kind) {
            Kind.SWITCH -> value is Boolean
            Kind.NUMBER -> value is Int && value in range
            Kind.CHOICE -> value is String && value in choices
        }
    }

    private fun switch(name: String) = Setting(name, Kind.SWITCH)

    val all: List<Setting> = listOf(
        // Profanity
        switch("remove_profanity"),
        switch("mute_swears"),
        switch("expect_swears"),
        switch("noisy_whole_line"),
        switch("no_profanity_filter_for_anime"),
        // Captions
        switch("dubtitles"),
        switch("dubtitles_anime_only"),
        switch("dubtitle_auto_switch"),
        switch("ai_live_captions"),
        switch("share_ai_captions"),
        switch("ai_proofreader"),
        // Sources, subtitles and search
        switch("prefer_dub_sources"),
        switch("foreign_audio_last"),
        switch("sift_subtitles_first"),
        switch("anime_arc_seasons"),
        switch("smart_search"),
        switch("last_used"),
        switch("dead_link_skip"),
        switch("show_finish_time"),
        switch("show_rejected_subtitles"),
        Setting("subtitles_per_addon", Kind.NUMBER, range = 0..50),
        // Scene skipping
        switch("scene_skip"),
        Setting("scene_skip_action", Kind.CHOICE, choices = setOf("prompt", "auto_skip", "hide_mute")),
        switch("scene_skip_subtitle_clues"),
        switch("scene_skip_community"),
        switch("scene_skip_off_for_anime"),
        switch("scene_skip_ai_summary"),
    )

    private val byName = all.associateBy { it.name }

    fun named(name: String): Setting? = byName[name]

    /** The name of [name] for [profile] in a saved setup. */
    fun key(name: String, profile: Int): String = PREFIX + name + if (profile == 1) "" else "_p$profile"

    fun isKey(key: String): Boolean = key.startsWith(PREFIX)

    /** The setting and the profile a saved name stands for, or null when this version doesn't know it. */
    fun parse(key: String): Pair<Setting, Int>? {
        if (!isKey(key)) return null
        val name = key.removePrefix(PREFIX)
        byName[name]?.let { return it to 1 }
        val profile = name.substringAfterLast("_p", "").toIntOrNull()?.takeIf { it in 2..MAX_PROFILE } ?: return null
        val setting = byName[name.substringBeforeLast("_p")] ?: return null
        return setting to profile
    }

    /** Higher than either app's profile limit. */
    private const val MAX_PROFILE = 20
}
