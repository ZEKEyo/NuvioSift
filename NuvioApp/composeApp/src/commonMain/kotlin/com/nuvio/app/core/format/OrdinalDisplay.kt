package com.nuvio.app.core.format

/** The place ("1st", "1er", "1.") in the language on screen. */
expect fun formatOrdinal(n: Int): String

/** English ordinal ("1st", "2nd", "3rd", "4th"), the fallback when a platform has none. */
fun englishOrdinal(n: Int): String {
    val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
    return "$n$suffix"
}
