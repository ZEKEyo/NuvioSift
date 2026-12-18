@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamDebridCacheState
import com.nuvio.tv.ui.theme.NuvioTheme

enum class SiftStreamSort(val label: String) {
    DEFAULT("Smart"),
    DUAL_AUDIO("Dual Audio"),
    QUALITY("Quality"),
    SIZE_DESC("Size ↓"),
    SIZE_ASC("Size ↑"),
    MOST_BADGES("Most Badges"),
}

data class SiftBadgeFilterOption(
    val key: String,
    val label: String,
    val count: Int,
    val isFusionBadge: Boolean,
)

/**
 * Nuvio Sift: source selector sort (Dual Audio, Quality, Size, Most Badges) and strict multi-badge
 * AND filter (only streams matching ALL selected badges) for Android TV.
 */
object SiftTvStreamSortFilter {
    fun normalizeBadgeKey(raw: String): String =
        raw.trim().lowercase().replace(Regex("\\s+"), " ")

    fun parseSizeBytes(stream: Stream): Long {
        stream.behaviorHints?.videoSize?.takeIf { it > 0L }?.let { return it }
        stream.clientResolve?.stream?.raw?.size?.takeIf { it > 0L }?.let { return it }
        return parseSizeBytesFromText(siftStreamText(stream))
    }

    fun parseSizeBytesFromText(text: String): Long {
        var best = 0L
        var i = 0
        val n = text.length
        while (i < n) {
            if (text[i].isDigit()) {
                val start = i
                var dotSeen = false
                while (i < n && (text[i].isDigit() || (!dotSeen && text[i] == '.'))) {
                    if (text[i] == '.') dotSeen = true
                    i++
                }
                val numStr = text.substring(start, i)
                var j = i
                while (j < n && (text[j] == ' ' || text[j] == '\u00A0')) j++
                val unitStart = j
                while (j < n && text[j].isLetter()) j++
                val unit = text.substring(unitStart, j).lowercase()
                val mult = when (unit) {
                    "tb", "tib" -> 1_099_511_627_776.0
                    "gb", "gib" -> 1_073_741_824.0
                    "mb", "mib" -> 1_048_576.0
                    "kb", "kib" -> 1_024.0
                    else -> 0.0
                }
                if (mult > 0.0) {
                    val value = numStr.toDoubleOrNull()
                    if (value != null && value > 0.0 && value < 50_000.0) {
                        val bytes = (value * mult).toLong()
                        if (bytes > best) best = bytes
                    }
                }
            } else {
                i++
            }
        }
        return best
    }

    fun qualityScore(stream: Stream): Int {
        val lower = siftStreamText(stream).lowercase()
        var score = 0
        if (stream.debridCacheStatus?.state == StreamDebridCacheState.CACHED || stream.isDirectDebrid()) {
            score += 15
        }
        score += when {
            containsWord(lower, "2160p") || containsWord(lower, "4k") || containsWord(lower, "uhd") -> 40
            containsWord(lower, "1080p") -> 30
            containsWord(lower, "720p") -> 20
            containsWord(lower, "576p") || containsWord(lower, "480p") -> 10
            else -> 0
        }
        score += when {
            containsWord(lower, "remux") || containsWord(lower, "bdremux") -> 12
            containsWord(lower, "bluray") || containsWord(lower, "blu-ray") || containsWord(lower, "bdrip") -> 10
            lower.contains("web-dl") || containsWord(lower, "webdl") -> 8
            containsWord(lower, "webrip") || containsWord(lower, "web") -> 6
            containsWord(lower, "hdtv") -> 3
            containsWord(lower, "cam") || containsWord(lower, "hdcam") || containsWord(lower, "telesync") -> -20
            else -> 0
        }
        if (containsWord(lower, "dv") || lower.contains("dolby vision") || containsWord(lower, "hdr") || containsWord(lower, "hdr10")) {
            score += 4
        }
        if (containsWord(lower, "hevc") || containsWord(lower, "x265") || containsWord(lower, "h265") || containsWord(lower, "10bit") || containsWord(lower, "av1")) {
            score += 2
        }
        return score
    }

    fun streamBadgeKeys(stream: Stream): Set<String> {
        val out = LinkedHashSet<String>()
        for (badge in stream.badges) {
            val key = normalizeBadgeKey(badge.name)
            if (key.isNotEmpty() && key != "last used") out.add(key)
        }
        for (tag in detectBuiltInTags(stream)) {
            out.add(normalizeBadgeKey(tag))
        }
        return out
    }

    fun badgeCount(stream: Stream): Int {
        val fusionKeys = LinkedHashSet<String>()
        for (badge in stream.badges) {
            val key = normalizeBadgeKey(badge.name)
            if (key.isNotEmpty() && key != "last used") fusionKeys.add(key)
        }
        if (fusionKeys.isNotEmpty()) return fusionKeys.size
        return detectBuiltInTags(stream).size
    }

    fun availableBadgeOptions(
        streams: List<Stream>,
        selectedBadges: Set<String> = emptySet(),
    ): List<SiftBadgeFilterOption> {
        val fusionCounts = LinkedHashMap<String, Int>()
        val fusionLabels = LinkedHashMap<String, String>()
        val virtualCounts = LinkedHashMap<String, Int>()
        val virtualLabels = LinkedHashMap<String, String>()

        for (stream in streams) {
            val seenFusion = HashSet<String>()
            for (badge in stream.badges) {
                val label = badge.name.trim()
                val key = normalizeBadgeKey(label)
                if (key.isEmpty() || key == "last used") continue
                if (seenFusion.add(key)) {
                    fusionCounts[key] = (fusionCounts[key] ?: 0) + 1
                    fusionLabels.putIfAbsent(key, label)
                }
            }
            val seenVirtual = HashSet<String>()
            for (tag in detectBuiltInTags(stream)) {
                val key = normalizeBadgeKey(tag)
                if (seenVirtual.add(key)) {
                    virtualCounts[key] = (virtualCounts[key] ?: 0) + 1
                    virtualLabels.putIfAbsent(key, tag)
                }
            }
        }

        val result = ArrayList<SiftBadgeFilterOption>()
        val usedKeys = HashSet<String>()
        fusionCounts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .forEach { (key, count) ->
                usedKeys.add(key)
                result.add(SiftBadgeFilterOption(key, fusionLabels[key] ?: key, count, isFusionBadge = true))
            }
        virtualCounts.entries
            .filter { it.key !in usedKeys }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .forEach { (key, count) ->
                usedKeys.add(key)
                result.add(SiftBadgeFilterOption(key, virtualLabels[key] ?: key, count, isFusionBadge = false))
            }
        for (sel in selectedBadges) {
            if (sel !in usedKeys) {
                usedKeys.add(sel)
                result.add(
                    0,
                    SiftBadgeFilterOption(
                        key = sel,
                        label = sel.replaceFirstChar { it.uppercaseChar() },
                        count = 0,
                        isFusionBadge = false,
                    ),
                )
            }
        }
        return result
    }

    fun apply(
        streams: List<Stream>,
        sortMode: SiftStreamSort,
        selectedBadges: Set<String>,
    ): List<Stream> {
        if (streams.isEmpty()) return streams
        if (sortMode == SiftStreamSort.DEFAULT && selectedBadges.isEmpty()) return streams

        val required = if (selectedBadges.isEmpty()) {
            emptySet()
        } else {
            selectedBadges.mapTo(HashSet()) { normalizeBadgeKey(it) }
        }

        val filtered = if (required.isEmpty()) {
            streams
        } else {
            streams.filter { stream ->
                val keys = streamBadgeKeys(stream)
                required.all { it in keys }
            }
        }
        if (filtered.size <= 1 || sortMode == SiftStreamSort.DEFAULT) return filtered

        return when (sortMode) {
            SiftStreamSort.DEFAULT -> filtered
            SiftStreamSort.DUAL_AUDIO -> {
                val dubs = filtered.map { siftDubScore(it) }
                val quals = filtered.map { qualityScore(it) }
                val sizes = filtered.map { parseSizeBytes(it) }
                filtered.indices.sortedWith(
                    compareByDescending<Int> { dubs[it] }
                        .thenByDescending { quals[it] }
                        .thenByDescending { sizes[it] },
                ).map { filtered[it] }
            }
            SiftStreamSort.QUALITY -> {
                val quals = filtered.map { qualityScore(it) }
                val sizes = filtered.map { parseSizeBytes(it) }
                filtered.indices.sortedWith(
                    compareByDescending<Int> { quals[it] }
                        .thenByDescending { sizes[it] },
                ).map { filtered[it] }
            }
            SiftStreamSort.SIZE_DESC -> {
                val sizes = filtered.map { parseSizeBytes(it) }
                val quals = filtered.map { qualityScore(it) }
                filtered.indices.sortedWith(
                    compareByDescending<Int> { sizes[it] }
                        .thenByDescending { quals[it] },
                ).map { filtered[it] }
            }
            SiftStreamSort.SIZE_ASC -> {
                val sizes = filtered.map { parseSizeBytes(it) }
                val quals = filtered.map { qualityScore(it) }
                filtered.indices.sortedWith(
                    compareBy<Int> { if (sizes[it] > 0L) 0 else 1 }
                        .thenBy { sizes[it] }
                        .thenByDescending { quals[it] },
                ).map { filtered[it] }
            }
            SiftStreamSort.MOST_BADGES -> {
                val counts = filtered.map { badgeCount(it) }
                val quals = filtered.map { qualityScore(it) }
                val sizes = filtered.map { parseSizeBytes(it) }
                filtered.indices.sortedWith(
                    compareByDescending<Int> { counts[it] }
                        .thenByDescending { quals[it] }
                        .thenByDescending { sizes[it] },
                ).map { filtered[it] }
            }
        }
    }

    private fun detectBuiltInTags(stream: Stream): List<String> {
        val lower = siftStreamText(stream).lowercase()
        val tags = ArrayList<String>(8)
        if (stream.debridCacheStatus?.state == StreamDebridCacheState.CACHED || stream.isDirectDebrid()) {
            tags.add("Cached")
        }
        if (containsSeparatedPair(lower, "dual", "audio") || containsSeparatedPair(lower, "multi", "audio") ||
            containsPlusLang(lower, "eng", "jpn") || containsPlusLang(lower, "eng", "jap") ||
            containsPlusLang(lower, "en", "ja")
        ) {
            tags.add("Dual Audio")
        } else if (siftDubScore(stream) > 0) {
            tags.add("English Dub")
        }
        when {
            containsWord(lower, "2160p") || containsWord(lower, "4k") || containsWord(lower, "uhd") -> tags.add("4K")
            containsWord(lower, "1080p") -> tags.add("1080p")
            containsWord(lower, "720p") -> tags.add("720p")
        }
        if (containsWord(lower, "dv") || lower.contains("dolby vision") || containsWord(lower, "dovi")) tags.add("DV")
        if (containsWord(lower, "hdr10+") || lower.contains("hdr10plus")) {
            tags.add("HDR10+")
        } else if (containsWord(lower, "hdr") || containsWord(lower, "hdr10")) {
            tags.add("HDR")
        }
        if (containsWord(lower, "atmos")) tags.add("Atmos")
        if (containsWord(lower, "truehd")) tags.add("TrueHD")
        if (containsWord(lower, "dts") || lower.contains("dts-hd") || lower.contains("dts:x")) tags.add("DTS")
        when {
            containsWord(lower, "remux") || containsWord(lower, "bdremux") -> tags.add("REMUX")
            containsWord(lower, "bluray") || containsWord(lower, "blu-ray") || containsWord(lower, "bdrip") -> tags.add("BluRay")
            lower.contains("web-dl") || containsWord(lower, "webdl") -> tags.add("WEB-DL")
        }
        if (containsWord(lower, "hevc") || containsWord(lower, "x265") || containsWord(lower, "h265")) tags.add("HEVC")
        return tags
    }

    private fun containsSeparatedPair(s: String, first: String, second: String): Boolean {
        var from = 0
        while (true) {
            val i = s.indexOf(first, from)
            if (i < 0) return false
            val startOk = i == 0 || !s[i - 1].isLetterOrDigit()
            if (startOk) {
                var p = i + first.length
                if (p < s.length && (s[p] == ' ' || s[p] == '.' || s[p] == '_' || s[p] == '-')) p++
                if (s.startsWith(second, p)) {
                    val end = p + second.length
                    if (end >= s.length || !s[end].isLetterOrDigit()) return true
                }
            }
            from = i + 1
        }
    }

    private fun containsPlusLang(s: String, a: String, b: String): Boolean {
        var from = 0
        while (true) {
            val i = s.indexOf(a, from)
            if (i < 0) return false
            val startOk = i == 0 || !s[i - 1].isLetterOrDigit()
            if (startOk) {
                var p = i + a.length
                while (p < s.length && s[p] == ' ') p++
                if (p < s.length && s[p] == '+') {
                    p++
                    while (p < s.length && s[p] == ' ') p++
                    if (s.startsWith(b, p)) {
                        val end = p + b.length
                        if (end >= s.length || !s[end].isLetterOrDigit()) return true
                    }
                }
            }
            from = i + 1
        }
    }

    private fun containsWord(text: String, word: String): Boolean {
        var from = 0
        while (true) {
            val i = text.indexOf(word, from)
            if (i < 0) return false
            val startOk = i == 0 || !text[i - 1].isLetterOrDigit()
            val end = i + word.length
            val endOk = end >= text.length || !text[end].isLetterOrDigit()
            if (startOk && endOk) return true
            from = i + 1
        }
    }
}

@Composable
internal fun SiftTvStreamSortFilterBar(
    sortMode: SiftStreamSort,
    onSortModeSelected: (SiftStreamSort) -> Unit,
    badgeOptions: List<SiftBadgeFilterOption>,
    selectedBadges: Set<String>,
    onToggleBadge: (String) -> Unit,
    onClearAll: () -> Unit,
    matchedStreamCount: Int,
    totalStreamCount: Int,
    modifier: Modifier = Modifier,
) {
    if (totalStreamCount <= 0 && selectedBadges.isEmpty() && sortMode == SiftStreamSort.DEFAULT) return
    val hasActive = sortMode != SiftStreamSort.DEFAULT || selectedBadges.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "sort_label") {
                Text(
                    text = "Sort",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NuvioTheme.extendedColors.textSecondary,
                )
            }
            items(SiftStreamSort.entries, key = { "sort_${it.name}" }) { option ->
                TvCompactFilterChip(
                    label = option.label,
                    selected = option == sortMode,
                    onClick = { onSortModeSelected(option) },
                )
            }
            if (hasActive) {
                item(key = "reset_all") {
                    TvCompactFilterChip(
                        label = if (selectedBadges.isNotEmpty()) {
                            "Reset ($matchedStreamCount/$totalStreamCount)"
                        } else {
                            "Reset"
                        },
                        selected = false,
                        isReset = true,
                        onClick = onClearAll,
                    )
                }
            }
        }

        if (badgeOptions.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "badges_label") {
                    Text(
                        text = if (selectedBadges.size > 1) "All (${selectedBadges.size})" else "Badges",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selectedBadges.isNotEmpty()) NuvioTheme.colors.Secondary else NuvioTheme.extendedColors.textSecondary,
                    )
                }
                items(badgeOptions, key = { "badge_${it.key}" }) { option ->
                    val isSelected = option.key in selectedBadges
                    TvCompactFilterChip(
                        label = if (isSelected) "✓ ${option.label}" else option.label,
                        selected = isSelected,
                        onClick = { onToggleBadge(option.key) },
                    )
                }
            }
        }

        if (selectedBadges.isNotEmpty() && matchedStreamCount == 0 && totalStreamCount > 0) {
            var focused by remember { mutableStateOf(false) }
            Card(
                onClick = onClearAll,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
                colors = CardDefaults.colors(
                    containerColor = Color(0x33FF8A65),
                    focusedContainerColor = NuvioTheme.colors.Secondary,
                ),
                border = CardDefaults.border(
                    border = Border(BorderStroke(1.dp, Color(0x66FF8A65)), shape = RoundedCornerShape(10.dp)),
                    focusedBorder = Border(NuvioTheme.focusRing.border(2.dp), shape = RoundedCornerShape(10.dp)),
                ),
                shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
                scale = CardDefaults.scale(focusedScale = 1.01f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "No sources match all ${selectedBadges.size} selected badges",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (focused) NuvioTheme.colors.OnSecondary else NuvioTheme.colors.TextPrimary,
                    )
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (focused) NuvioTheme.colors.OnSecondary else NuvioTheme.colors.Secondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvCompactFilterChip(
    label: String,
    selected: Boolean,
    isReset: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        isReset -> Color(0x33EF5350)
        selected -> NuvioTheme.colors.Secondary.copy(alpha = 0.85f)
        else -> NuvioTheme.colors.BackgroundCard.copy(alpha = 0.72f)
    }
    val textColor = when {
        focused -> NuvioTheme.colors.OnSecondary
        isReset -> Color(0xFFFF8A80)
        selected -> NuvioTheme.colors.OnSecondary
        else -> NuvioTheme.colors.TextPrimary
    }
    Card(
        onClick = onClick,
        modifier = Modifier.onFocusChanged { focused = it.isFocused },
        colors = CardDefaults.colors(
            containerColor = bg,
            focusedContainerColor = NuvioTheme.colors.Secondary,
        ),
        border = CardDefaults.border(
            border = Border(
                border = BorderStroke(
                    width = 1.dp,
                    color = when {
                        isReset -> Color(0x66EF5350)
                        selected -> NuvioTheme.colors.Secondary
                        else -> Color.White.copy(alpha = 0.14f)
                    },
                ),
                shape = shape,
            ),
            focusedBorder = Border(
                border = NuvioTheme.focusRing.border(2.dp),
                shape = shape,
            ),
        ),
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.04f),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}
