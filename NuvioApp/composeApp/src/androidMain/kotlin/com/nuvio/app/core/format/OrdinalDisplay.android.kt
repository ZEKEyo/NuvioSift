package com.nuvio.app.core.format

import android.icu.text.MessageFormat
import java.util.Locale

actual fun formatOrdinal(n: Int): String = runCatching {
    // ICU knows "1er", "1.", "第1"…; English when it fails.
    MessageFormat("{0,ordinal}", Locale.getDefault()).format(arrayOf<Any>(n))
}.getOrDefault(englishOrdinal(n))
