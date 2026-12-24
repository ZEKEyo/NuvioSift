package com.nuvio.app.features.player

/** Append one literal field per command. This keeps commas and backslashes in the value,
 * and works on libmpv builds where the command-line -append option is unavailable via C. */
internal fun applyMpvRequestHeaders(headers: Map<String, String>, command: (Array<String>) -> Int): Boolean {
    for ((name, value) in sanitizePlaybackHeaders(headers)) {
        if (name.any { it !in '!'..'~' || it == ':' } || value.any { it == '\r' || it == '\n' || it == '\u0000' }) return false
        val args = when {
            name.equals("User-Agent", ignoreCase = true) -> arrayOf("set", "user-agent", value)
            name.equals("Referer", ignoreCase = true) -> arrayOf("set", "referrer", value)
            else -> arrayOf("change-list", "http-header-fields", "append", "$name: $value")
        }
        if (command(args) < 0) return false
    }
    return true
}
