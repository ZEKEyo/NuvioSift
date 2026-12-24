package com.nuvio.tv.updater

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.remote.api.GitHubReleaseApi
import com.nuvio.tv.updater.model.AppUpdate
import javax.inject.Inject
import javax.inject.Singleton

internal class NoEligibleUpdateException :
    IllegalStateException("No Nuvio Sift release found")

/** Finds the newest Nuvio Sift release for this TV (see [SiftReleases]). */
@Singleton
class UpdateRepository @Inject constructor(
    private val gitHubReleaseApi: GitHubReleaseApi
) {

    suspend fun getLatestUpdate(): Result<AppUpdate> = runCatching {
        val owner = BuildConfig.GITHUB_OWNER
        val repo = BuildConfig.GITHUB_REPO

        // "Latest" is always a TV release. Should that ever slip, the list of recent releases still has it.
        val latest = gitHubReleaseApi.getLatestRelease(owner = owner, repo = repo)
        if (!latest.isSuccessful && latest.code() != 404) error("GitHub API error: ${latest.code()}")
        val release = latest.body()?.let { SiftReleases.newest(listOf(it)) } ?: run {
            val recent = gitHubReleaseApi.getReleases(owner = owner, repo = repo)
            if (!recent.isSuccessful) error("GitHub API error: ${recent.code()}")
            SiftReleases.newest(recent.body().orEmpty())
        } ?: throw NoEligibleUpdateException()

        val tag = release.tagName ?: throw NoEligibleUpdateException()
        val apk = AbiSelector.chooseBestApkAsset(SiftReleases.apks(release)) ?: throw NoEligibleUpdateException()
        AppUpdate(
            tag = tag,
            title = release.name?.takeIf { it.isNotBlank() } ?: tag,
            notes = release.body.orEmpty(),
            releaseUrl = release.htmlUrl,
            assetName = apk.name,
            assetUrl = apk.browserDownloadUrl,
            assetSizeBytes = apk.size,
            assetSha256 = Checksum.fromDigest(apk.digest)
        )
    }
}
