package com.nuvio.app.features.livetv.data

/** Shares equal guide text within one parse or bulk read, without retaining an entire feed's vocabulary. */
internal class GuideStrings {
    private val slots = arrayOfNulls<String>(8_192)

    fun reuse(value: String): String {
        val hash = value.hashCode()
        val index = (hash xor (hash ushr 16)) and (slots.size - 1)
        val previous = slots[index]
        if (previous != null && previous == value) return previous
        slots[index] = value
        return value
    }

    fun reuseNullable(value: String?): String? = value?.let { reuse(it) }
}
