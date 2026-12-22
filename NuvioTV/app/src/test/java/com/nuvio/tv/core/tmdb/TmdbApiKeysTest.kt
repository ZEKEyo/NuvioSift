package com.nuvio.tv.core.tmdb

import org.junit.Assert.assertEquals
import org.junit.Test

class TmdbApiKeysTest {
    @Test
    fun `own key is used for search only when allowed`() {
        assertEquals("mine", TmdbApiKeys.searchKey("mine", useForSearch = true, builtInKey = "shared"))
        assertEquals("shared", TmdbApiKeys.searchKey("mine", useForSearch = false, builtInKey = "shared"))
    }

    @Test
    fun `the other key is the backup`() {
        assertEquals("shared", TmdbApiKeys.searchKey("", useForSearch = true, builtInKey = "shared"))
        assertEquals("mine", TmdbApiKeys.searchKey("mine", useForSearch = false, builtInKey = ""))
    }
}
