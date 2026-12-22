package com.nuvio.app.features.tmdb

import kotlin.test.Test
import kotlin.test.assertEquals

class TmdbSearchKeyTest {
    @Test
    fun ownKeyIsUsedOnlyWhenAllowed() {
        assertEquals("mine", TmdbSettings(apiKey = "mine", useKeyForSearch = true).searchApiKey("shared"))
        assertEquals("shared", TmdbSettings(apiKey = "mine", useKeyForSearch = false).searchApiKey("shared"))
    }

    @Test
    fun theOtherKeyIsTheBackup() {
        assertEquals("shared", TmdbSettings(apiKey = "", useKeyForSearch = true).searchApiKey("shared"))
        assertEquals("mine", TmdbSettings(apiKey = "mine", useKeyForSearch = false).searchApiKey(""))
    }
}
