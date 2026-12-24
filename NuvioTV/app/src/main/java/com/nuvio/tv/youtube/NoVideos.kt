/** Stand-ins for Nuvio + IPTV's YouTube page, which Sift leaves out (see NoMediaExtras.kt). */
package com.nuvio.tv.youtube

import android.content.Context

internal class YouTubeHistoryItem

internal object YouTubeProgress {
    @Suppress("UNUSED_PARAMETER")
    fun localPercent(context: Context, videoId: String?): Int = 0
}

internal object YouTubeSettings {
    fun notifyHomeRowChanged() = Unit
}
