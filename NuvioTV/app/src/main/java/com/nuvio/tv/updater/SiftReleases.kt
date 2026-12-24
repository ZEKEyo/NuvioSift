package com.nuvio.tv.updater

import com.nuvio.tv.data.remote.dto.GitHubAssetDto
import com.nuvio.tv.data.remote.dto.GitHubReleaseDto

/**
 * Nuvio Sift's releases are numbered: "sift-34" is build 34, the same number on the TV, iPhone and Windows apps.
 * (Nuvio's own updater compares versions such as 1.2.0, which several Sift builds in a row share.)
 */
internal object SiftReleases {
    private val tagPattern = Regex("""sift-(\d{1,9})""")

    /** The build number in a release tag, or null for anything that isn't a TV release of Sift. */
    fun build(tag: String?): Int? = tag?.trim()?.let(tagPattern::matchEntire)?.groupValues?.get(1)?.toIntOrNull()

    /** Whether [tag] is newer than the [installed] build number. A copy built on a computer has none and never updates itself. */
    fun isNewer(tag: String?, installed: String?): Boolean {
        val remote = build(tag) ?: return false
        val current = installed?.trim()?.toIntOrNull() ?: return false
        return remote > current
    }

    /** The newest published TV release. The iPhone and Windows releases live in the same place and are skipped. */
    fun newest(releases: List<GitHubReleaseDto>): GitHubReleaseDto? = releases
        .filter { !it.draft && !it.prerelease && build(it.tagName) != null }
        .maxByOrNull { build(it.tagName) ?: 0 }

    /** The app files this copy can install: the Play Store edition next to them is only a spare. */
    fun apks(release: GitHubReleaseDto): List<GitHubAssetDto> = release.assets.filter {
        it.name.endsWith(".apk", ignoreCase = true) && !it.name.startsWith("playstore", ignoreCase = true)
    }
}
