package com.nuvio.app.features.sift

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo

/**
 * Nuvio Sift: Anime Story Arcs as selectable "Seasons" in Media Details.
 *
 * Long-running anime (Naruto, Naruto Shippuden, One Piece, Hunter x Hunter, Bleach, Dragon Ball Z,
 * Fairy Tail, Black Clover, Boruto, etc.) often come from metadata addons as a single "Season 1"
 * with 150–1100+ episodes. This database splits them into named story arcs while preserving each
 * episode's real `season`, `episode`, and `id` untouched for stream lookup & watch progress.
 */
object SiftAnimeArcs {
    const val ARC_KEY_BASE = 10_001

    data class AnimeArc(
        val name: String,
        val startEpisode: Int,
        val endEpisode: Int,
        val isFiller: Boolean = false,
    ) {
        fun chipLabel(actualEnd: Int = endEpisode): String {
            val end = actualEnd.coerceAtLeast(startEpisode)
            return "$name ($startEpisode–$end)"
        }
    }

    private data class ShowArcSet(
        val ids: Set<String>,
        val titleAliases: Set<String>,
        val arcs: List<AnimeArc>,
    )

    private val DATABASE: List<ShowArcSet> = listOf(
        ShowArcSet(
            ids = setOf("tt0409591", "kitsu:11", "mal:20"),
            titleAliases = setOf("naruto"),
            arcs = listOf(
                AnimeArc("Land of Waves", 1, 19),
                AnimeArc("Chunin Exams", 20, 67),
                AnimeArc("Konoha Crush", 68, 80),
                AnimeArc("Search for Tsunade", 81, 100),
                AnimeArc("Sasuke Recovery", 101, 135),
                AnimeArc("Post-Recovery Missions", 136, 220, isFiller = true),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt0988824", "kitsu:1555", "mal:1735"),
            titleAliases = setOf("naruto shippuden", "naruto: shippuden", "naruto shippuuden"),
            arcs = listOf(
                AnimeArc("Kazekage Rescue", 1, 32),
                AnimeArc("Tenchi Bridge", 33, 53),
                AnimeArc("Twelve Guardian Ninja", 54, 71, isFiller = true),
                AnimeArc("Akatsuki Suppression", 72, 88),
                AnimeArc("Three-Tails", 89, 112, isFiller = true),
                AnimeArc("Itachi Pursuit", 113, 143),
                AnimeArc("Pain's Assault", 144, 175),
                AnimeArc("Past Arc: Konoha", 176, 196, isFiller = true),
                AnimeArc("Five Kage Summit", 197, 221),
                AnimeArc("Paradise on a Boat", 222, 242, isFiller = true),
                AnimeArc("Shinobi War: Countdown", 243, 260),
                AnimeArc("Shinobi War: Confrontation", 261, 321),
                AnimeArc("Shinobi War: Climax", 322, 348),
                AnimeArc("Kakashi ANBU", 349, 361),
                AnimeArc("Ten-Tails Jinchuriki", 362, 393),
                AnimeArc("Chunin Exams: Past", 394, 413, isFiller = true),
                AnimeArc("Infinite Tsukuyomi", 414, 450),
                AnimeArc("Itachi Shinden", 451, 458),
                AnimeArc("Kaguya Otsutsuki Strikes", 459, 479),
                AnimeArc("Final Battle & Epilogue", 480, 500),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt2098220", "kitsu:6448", "mal:11061"),
            titleAliases = setOf("hunter x hunter", "hunter x hunter (2011)", "hunter × hunter"),
            arcs = listOf(
                AnimeArc("Hunter Exam", 1, 21),
                AnimeArc("Zoldyck Family", 22, 26),
                AnimeArc("Heavens Arena", 27, 36),
                AnimeArc("Yorknew City", 37, 58),
                AnimeArc("Greed Island", 59, 75),
                AnimeArc("Chimera Ant", 76, 136),
                AnimeArc("Chairman Election", 137, 148),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt0388629", "kitsu:12", "mal:21"),
            titleAliases = setOf("one piece"),
            arcs = listOf(
                AnimeArc("East Blue", 1, 61),
                AnimeArc("Alabasta", 62, 135),
                AnimeArc("Sky Island", 136, 206),
                AnimeArc("Water 7 & Enies Lobby", 207, 325),
                AnimeArc("Thriller Bark", 326, 381),
                AnimeArc("Summit War / Marineford", 382, 516),
                AnimeArc("Fish-Man Island", 517, 574),
                AnimeArc("Punk Hazard", 575, 628),
                AnimeArc("Dressrosa", 629, 746),
                AnimeArc("Zou", 747, 782),
                AnimeArc("Whole Cake Island", 783, 877),
                AnimeArc("Levely", 878, 889),
                AnimeArc("Wano Country", 890, 1085),
                AnimeArc("Egghead Island", 1086, 1300),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt0434665", "kitsu:244", "mal:269"),
            titleAliases = setOf("bleach"),
            arcs = listOf(
                AnimeArc("Agent of the Shinigami", 1, 20),
                AnimeArc("Soul Society: Sneak Entry", 21, 41),
                AnimeArc("Soul Society: The Rescue", 42, 63),
                AnimeArc("The Bount", 64, 109, isFiller = true),
                AnimeArc("Arrancar: Arrival", 110, 131),
                AnimeArc("Hueco Mundo", 132, 167),
                AnimeArc("Shusuke Amagai", 168, 189, isFiller = true),
                AnimeArc("Fake Karakura Town", 190, 229),
                AnimeArc("Zanpakuto Tales", 230, 265, isFiller = true),
                AnimeArc("Arrancar: Downfall", 266, 316),
                AnimeArc("Gotei 13 Invading Army", 317, 342, isFiller = true),
                AnimeArc("Lost Substitute Shinigami", 343, 366),
                AnimeArc("Thousand-Year Blood War", 367, 450),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt0214341", "kitsu:720", "mal:813"),
            titleAliases = setOf("dragon ball z", "dragon ball z kai"),
            arcs = listOf(
                AnimeArc("Saiyan Saga", 1, 39),
                AnimeArc("Namek & Frieza Saga", 40, 107),
                AnimeArc("Garlic Jr. Saga", 108, 117, isFiller = true),
                AnimeArc("Androids & Cell Saga", 118, 194),
                AnimeArc("Great Saiyaman", 195, 209),
                AnimeArc("Majin Buu Saga", 210, 291),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt0088509", "kitsu:199", "mal:223"),
            titleAliases = setOf("dragon ball"),
            arcs = listOf(
                AnimeArc("Emperor Pilaf", 1, 13),
                AnimeArc("21st Tournament", 14, 28),
                AnimeArc("Red Ribbon Army", 29, 83),
                AnimeArc("22nd Tournament", 84, 101),
                AnimeArc("King Piccolo", 102, 122),
                AnimeArc("Piccolo Jr.", 123, 153),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt4644488", "kitsu:10879", "mal:30694"),
            titleAliases = setOf("dragon ball super"),
            arcs = listOf(
                AnimeArc("Battle of Gods", 1, 14),
                AnimeArc("Resurrection 'F'", 15, 27),
                AnimeArc("Universe 6", 28, 46),
                AnimeArc("Goku Black / Future Trunks", 47, 76),
                AnimeArc("Tournament of Power", 77, 131),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt7441658", "kitsu:13209", "mal:34572"),
            titleAliases = setOf("black clover"),
            arcs = listOf(
                AnimeArc("Magic Knights Entrance", 1, 19),
                AnimeArc("Eye of the Midnight Sun", 20, 39),
                AnimeArc("Seabed Temple", 40, 50),
                AnimeArc("Witches' Forest", 51, 65),
                AnimeArc("Royal Knights", 66, 84),
                AnimeArc("Elf Reincarnation", 85, 129),
                AnimeArc("Spade Kingdom", 130, 170),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt1528406", "kitsu:4666", "mal:6702"),
            titleAliases = setOf("fairy tail"),
            arcs = listOf(
                AnimeArc("Macao & Eisenwald", 1, 20),
                AnimeArc("Phantom Lord & Tower of Heaven", 21, 48),
                AnimeArc("Oracion Seis", 49, 68),
                AnimeArc("Edolas & Tenrou Island", 69, 124),
                AnimeArc("Grand Magic Games", 125, 203),
                AnimeArc("Sun Village & Tartaros", 204, 265),
                AnimeArc("Zero & Alvarez Empire", 266, 328),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt6342474", "kitsu:13033", "mal:34566"),
            titleAliases = setOf("boruto: naruto next generations", "boruto"),
            arcs = listOf(
                AnimeArc("Academy Entrance", 1, 50),
                AnimeArc("Versus Momoshiki", 51, 66),
                AnimeArc("Mitsuki & Time Slip", 67, 140),
                AnimeArc("Kara & Kawaki", 141, 220),
                AnimeArc("Chunin Re-Exam & Code", 221, 293),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt1355642", "kitsu:3936", "mal:5114"),
            titleAliases = setOf("fullmetal alchemist: brotherhood"),
            arcs = listOf(
                AnimeArc("Introduction & Lab 5", 1, 14),
                AnimeArc("Rush Valley & Briggs", 15, 38),
                AnimeArc("The Promised Day", 39, 64),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt0185133", "kitsu:360", "mal:392"),
            titleAliases = setOf("yu yu hakusho", "yuyu hakusho"),
            arcs = listOf(
                AnimeArc("Spirit Detective", 1, 25),
                AnimeArc("Dark Tournament", 26, 66),
                AnimeArc("Chapter Black", 67, 94),
                AnimeArc("Three Kings", 95, 112),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt0290223", "kitsu:224", "mal:249"),
            titleAliases = setOf("inuyasha"),
            arcs = listOf(
                AnimeArc("Sacred Jewel Shards", 1, 34),
                AnimeArc("Naraku's Incarnations", 35, 82),
                AnimeArc("Band of Seven", 83, 126),
                AnimeArc("Mount Hakurei & Finale", 127, 167),
            ),
        ),
        ShowArcSet(
            ids = setOf("tt0988818", "kitsu:818", "mal:918"),
            titleAliases = setOf("gintama"),
            arcs = listOf(
                AnimeArc("Odd Jobs & Benizakura", 1, 62),
                AnimeArc("Yagyu & Shinsengumi Crisis", 63, 105),
                AnimeArc("Yoshiwara & Four Devas", 106, 214),
                AnimeArc("Baragaki & Courtesan", 215, 265),
                AnimeArc("Shogun Assassination & Farewell", 266, 316),
                AnimeArc("Rakuyo & Silver Soul", 317, 367),
            ),
        ),
    )

    private fun normalizeTitle(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    fun isArcKey(seasonKey: Int): Boolean = seasonKey >= ARC_KEY_BASE

    fun findCuratedArcs(meta: MetaDetails): List<AnimeArc>? {
        val rawIds = listOfNotNull(meta.id, meta.imdbId)
            .map { it.trim().lowercase() }
            .flatMap { id ->
                val prefix = LastUsedMatcher.showKey(id)
                listOfNotNull(id, prefix)
            }
            .toSet()
        val normTitle = normalizeTitle(meta.name)
        return DATABASE.firstOrNull { entry ->
            entry.ids.any { it in rawIds } || entry.titleAliases.any { normalizeTitle(it) == normTitle }
        }?.arcs
    }

    private fun isLikelyAnime(meta: MetaDetails): Boolean {
        val idLower = meta.id.lowercase()
        if (idLower.startsWith("kitsu:") || idLower.startsWith("mal:") || idLower.startsWith("anilist:") || idLower.startsWith("anidb:")) {
            return true
        }
        val genres = meta.genres.map { it.lowercase() }
        if (genres.any { it.contains("anime") }) return true
        val country = meta.country.orEmpty().lowercase()
        val lang = meta.language.orEmpty().lowercase()
        return genres.any { it.contains("animation") } &&
            (country.contains("japan") || country == "jp" || lang.contains("japanese") || lang == "ja")
    }

    /**
     * If [meta] is a long-running anime (either in our curated arc DB OR a single-season anime
     * with >= 45 episodes), returns a map of synthetic arc keys (`10001+`) -> episodes alongside
     * their display labels. Otherwise returns `null` so normal Season 1/2/3 tabs are used.
     */
    fun resolveArcGroups(
        meta: MetaDetails,
        rawSeasonGroups: Map<Int, List<MetaVideo>>,
    ): Pair<Map<Int, List<MetaVideo>>, Map<Int, String>>? {
        if (!SiftPreferencesRepository.settings.value.animeArcSeasons) return null
        val nonSpecialSeasons = rawSeasonGroups.filterKeys { it > 0 }
        if (nonSpecialSeasons.isEmpty()) return null
        val allRegular = nonSpecialSeasons.values.flatten()
        val curated = findCuratedArcs(meta)

        // Apply curated arcs whenever this anime is in our DB and either has 1 giant season OR
        // has >= 40 total episodes (even if Netflix/TVDB made up arbitrary seasons!).
        val useCurated = curated != null && (nonSpecialSeasons.size == 1 || allRegular.size >= 40)
        // Auto-chunk unknown long single-season anime (>= 45 episodes in 1 season) into 25-ep arcs.
        val useAutoChunk = !useCurated && nonSpecialSeasons.size == 1 && allRegular.size >= 45 && isLikelyAnime(meta)
        if (!useCurated && !useAutoChunk) return null

        // Assign sequential absolute episode index (1..N) while keeping original MetaVideo untouched.
        val sortedRegular = allRegular.sortedWith(
            compareBy<MetaVideo>({ it.season ?: 1 }, { it.episode ?: Int.MAX_VALUE }, { it.released ?: "" }),
        )
        // If episodes are already numbered 1..N (single season), honor their exact episode number;
        // if split across synthetic seasons (e.g. S1E1..S5E220), use 1-based running index.
        val useDirectNumber = nonSpecialSeasons.size == 1 &&
            sortedRegular.count { (it.episode ?: 0) > 0 } >= (sortedRegular.size * 0.8).toInt()

        val indexed = sortedRegular.mapIndexed { idx, video ->
            val absEp = if (useDirectNumber) (video.episode ?: (idx + 1)) else (idx + 1)
            absEp to video
        }
        val maxAbs = indexed.maxOfOrNull { it.first } ?: return null

        val arcs: List<AnimeArc> = if (useCurated) {
            curated!!
        } else {
            val step = if (maxAbs > 200) 50 else 25
            buildList {
                var start = 1
                var arcNum = 1
                while (start <= maxAbs) {
                    val end = minOf(maxAbs, start + step - 1)
                    add(AnimeArc("Arc $arcNum", start, end))
                    start = end + 1
                    arcNum++
                }
            }
        }

        val groups = LinkedHashMap<Int, List<MetaVideo>>()
        val labels = LinkedHashMap<Int, String>()
        val assigned = HashSet<String>()

        arcs.forEachIndexed { i, arc ->
            val eps = indexed.filter { (ep, _) -> ep in arc.startEpisode..arc.endEpisode }.map { it.second }
            if (eps.isNotEmpty()) {
                val key = ARC_KEY_BASE + i
                groups[key] = eps
                val actualEnd = indexed.filter { (ep, _) -> ep in arc.startEpisode..arc.endEpisode }.maxOf { it.first }
                labels[key] = arc.chipLabel(actualEnd)
                eps.forEach { assigned.add(it.id) }
            }
        }

        val overflow = sortedRegular.filter { it.id !in assigned }
        if (overflow.isNotEmpty()) {
            val key = ARC_KEY_BASE + arcs.size
            groups[key] = overflow
            labels[key] = "Later Episodes (${overflow.size})"
        }

        // Preserve Specials (Season 0) at the end if present.
        rawSeasonGroups[0]?.takeIf { it.isNotEmpty() }?.let { specials ->
            groups[0] = specials
            labels[0] = "Specials"
        }

        return if (groups.size >= 2) (groups to labels) else null
    }

    /** Finds which arc key contains a given (season, episode) so Continue Watching lands on the right arc. */
    fun findArcKeyForEpisode(
        grouped: Map<Int, List<MetaVideo>>,
        seasonNumber: Int?,
        episodeNumber: Int?,
    ): Int? {
        if (episodeNumber == null) return null
        return grouped.entries.firstOrNull { (_, eps) ->
            eps.any { ep ->
                ep.episode == episodeNumber && (seasonNumber == null || ep.season == seasonNumber)
            }
        }?.key
    }
}
