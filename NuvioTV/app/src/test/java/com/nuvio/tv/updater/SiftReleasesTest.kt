package com.nuvio.tv.updater

import com.nuvio.tv.data.remote.dto.GitHubAssetDto
import com.nuvio.tv.data.remote.dto.GitHubReleaseDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiftReleasesTest {
    private fun release(tag: String?, draft: Boolean = false, prerelease: Boolean = false, vararg files: String) =
        GitHubReleaseDto(
            tagName = tag, draft = draft, prerelease = prerelease,
            assets = files.map { GitHubAssetDto(name = it, browserDownloadUrl = "https://example.test/$it") }
        )

    @Test
    fun `a higher build number is newer`() {
        assertTrue(SiftReleases.isNewer("sift-34", "33"))
        assertTrue(SiftReleases.isNewer("sift-100", "99"))
        assertFalse(SiftReleases.isNewer("sift-33", "33"))
        assertFalse(SiftReleases.isNewer("sift-32", "33"))
    }

    @Test
    fun `other apps' releases and copies built on a computer are never offered`() {
        assertFalse(SiftReleases.isNewer("ios-sift-40", "33"))
        assertFalse(SiftReleases.isNewer("desktop-sift-40", "33"))
        assertFalse(SiftReleases.isNewer("ios-latest", "33"))
        assertFalse(SiftReleases.isNewer("1.2.0", "33"))
        assertFalse(SiftReleases.isNewer(null, "33"))
        assertFalse(SiftReleases.isNewer("sift-34", "local"))
        assertFalse(SiftReleases.isNewer("sift-34", null))
    }

    @Test
    fun `the newest TV release is picked by number, not by order`() {
        val releases = listOf(
            release("ios-sift-36"), release("sift-9"), release("sift-34"), release("sift-35", draft = true),
            release("sift-36", prerelease = true), release("desktop-sift-37"), release("sift-33"), release(null)
        )
        assertEquals("sift-34", SiftReleases.newest(releases)?.tagName)
        assertNull(SiftReleases.newest(listOf(release("ios-sift-36"))))
    }

    @Test
    fun `the spare Play Store edition is not the download`() {
        val release = release("sift-34", files = arrayOf("playstore-backup-nuvio-sift.apk", "nuvio-sift.apk", "notes.txt"))
        assertEquals(listOf("nuvio-sift.apk"), SiftReleases.apks(release).map { it.name })
    }
}
