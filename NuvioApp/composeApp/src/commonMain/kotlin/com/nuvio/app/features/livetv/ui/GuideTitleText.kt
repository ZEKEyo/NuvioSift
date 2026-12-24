package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import com.nuvio.app.features.livetv.record.RecordingRules
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_guide_new_mark
import nuvio.composeapp.generated.resources.livetv_guide_no_info
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * A guide title as shown on screen. The stored title is never changed: the English
 * sentinels ("No information", "(New)") stay in the guide data, so guide matching, the
 * recording scheduler and SportsMatcher keep seeing them. They are mapped to the phone's
 * language only where the title is displayed — one mapping for the guide screen, search,
 * player overlay, Live TV rows, sports rows and player launches alike.
 */
internal fun guideTitleShown(title: String, newMark: String, noInfo: String): String {
    val shown = RecordingRules.shownTitle(title)
    if (shown.trim().equals("No information", ignoreCase = true)) return noInfo
    return if (shown.endsWith(" (New)")) shown.removeSuffix(" (New)") + " " + newMark else shown
}

/** [guideTitleShown] with the words resolved for a composable. */
@Composable
internal fun localizedGuideTitle(title: String): String =
    guideTitleShown(title, stringResource(Res.string.livetv_guide_new_mark), stringResource(Res.string.livetv_guide_no_info))

/**
 * [guideTitleShown] with the words resolved from a suspend site (player launches). Falls back
 * to the English sentinels when resources are unavailable (host tests), same as
 * [com.nuvio.app.features.livetv.record.LiveTvRecorder.text].
 */
internal suspend fun localizedGuideTitleSuspend(title: String): String =
    guideTitleShown(
        title,
        runCatching { getString(Res.string.livetv_guide_new_mark) }.getOrDefault("(New)"),
        runCatching { getString(Res.string.livetv_guide_no_info) }.getOrDefault("No information"),
    )
