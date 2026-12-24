package com.nuvio.app.core.format

expect fun formatLocalDateTime(epochMs: Long): String

expect fun formatLocalTime(epochMs: Long): String

/** The time in the device's language, always in 12-hour form ("7:30 PM", "7:30 下午"). */
expect fun formatLocalTime12h(epochMs: Long): String
