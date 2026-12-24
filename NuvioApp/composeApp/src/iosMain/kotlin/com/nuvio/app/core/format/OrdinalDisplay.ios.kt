package com.nuvio.app.core.format

import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterOrdinalStyle

actual fun formatOrdinal(n: Int): String = NSNumberFormatter().apply {
    numberStyle = NSNumberFormatterOrdinalStyle
}.stringFromNumber(NSNumber(n)) ?: englishOrdinal(n)
