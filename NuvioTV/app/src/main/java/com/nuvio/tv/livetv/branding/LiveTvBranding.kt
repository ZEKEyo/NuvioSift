package com.nuvio.tv.livetv.branding

/**
 * The name and logo on the Live TV screens and phone pages. Nuvio + IPTV shows its own logo here; Sift keeps Nuvio's
 * wordmark in the theme's colors, like the rest of the app.
 */
object LiveTvBranding {
    const val APP_NAME = "Nuvio Sift"

    fun iptvWordmark(nuvioWordmark: Int): Int = nuvioWordmark
}
