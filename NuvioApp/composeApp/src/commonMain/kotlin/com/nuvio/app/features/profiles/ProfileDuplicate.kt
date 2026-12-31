package com.nuvio.app.features.profiles

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.core.sync.MediaServerSync
import com.nuvio.app.core.sync.ProfileSettingsSync
import com.nuvio.app.core.sync.ProviderCredentialSync
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.autosync.AutoSyncPreferencesRepository
import com.nuvio.app.features.calendar.CalendarStorage
import com.nuvio.app.features.calendar.CalendarViewMode
import com.nuvio.app.features.collection.CollectionSyncService
import com.nuvio.app.features.details.SeasonViewMode
import com.nuvio.app.features.details.SeasonViewModeStorage
import com.nuvio.app.features.home.HomeCatalogSettingsSyncService
import com.nuvio.app.features.library.LibraryDisplaySettingsStorage
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.p2p.P2pCacheSize
import com.nuvio.app.features.p2p.P2pSettingsStorage
import com.nuvio.app.features.p2p.P2pTorrentProfile
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.search.DiscoverSelectionStorage
import com.nuvio.app.features.search.SearchHistoryRepository
import com.nuvio.app.features.search.SearchHistoryStorage
import com.nuvio.app.features.sharing.SharingController
import com.nuvio.app.features.sift.SiftPreferencesRepository
import com.nuvio.app.features.usenet.UsenetRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val log = Logger.withTag("ProfileDuplicate")

/** What [duplicateProfile] copies, in the order it does. */
enum class ProfileDuplicatePart { SETTINGS, KEYS, ADDONS, PLUGINS, COLLECTIONS, HOME, SERVERS, USENET }

/**
 * "Duplicate Everything": makes [targetProfileId] the same as [sourceProfileId], so two people
 * can start from one setup and each keep their own tracking. Returns the parts that failed
 * (empty when all of it was copied); one failing part doesn't stop the others.
 *
 * Never copied, because it is or feeds someone's watch history: progress, watched marks,
 * Continue Watching, the library, search history, reminders, tracking sign-ins (Trakt, Simkl,
 * MDBList), and media servers that bring in their own watch history. The PIN stays too.
 */
suspend fun duplicateProfile(sourceProfileId: Int, targetProfileId: Int): Set<ProfileDuplicatePart> =
    withContext(Dispatchers.Default) {
        require(sourceProfileId != targetProfileId)
        val failed = mutableSetOf<ProfileDuplicatePart>()
        suspend fun part(part: ProfileDuplicatePart, copy: suspend () -> Unit) {
            try {
                copy()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log.e(error) { "Could not copy $part from $sourceProfileId to $targetProfileId" }
                failed += part
            }
        }

        part(ProfileDuplicatePart.SETTINGS) {
            leaveOtherMatches(sourceProfileId, targetProfileId)
            copyLiveTvChoices(sourceProfileId, targetProfileId)
            ProfileSettingsSync.copyProfileSetup(sourceProfileId, targetProfileId, everyApp = true).getOrThrow()
            copyDeviceSettings(sourceProfileId, targetProfileId)
        }
        part(ProfileDuplicatePart.KEYS) {
            ProfileSettingsSync.replaceProviderCredentialsLocally(sourceProfileId, targetProfileId)
            if (signedIn()) ProviderCredentialSync.copyProfile(sourceProfileId, targetProfileId)
        }

        // A profile can use the main profile's addons and plugins; the copy does whatever its source does.
        val source = ProfileRepository.state.value.profiles.firstOrNull { it.profileIndex == sourceProfileId }
        val sharesAddons = sourceProfileId != 1 && source?.usesPrimaryAddons == true
        val sharesPlugins = sourceProfileId != 1 && source?.usesPrimaryPlugins == true
        var flagsSaved = true
        if (targetProfileId != 1) {
            flagsSaved = ProfileRepository.setUsesPrimary(targetProfileId, addons = sharesAddons, plugins = sharesPlugins)
        }
        part(ProfileDuplicatePart.ADDONS) {
            check(flagsSaved) { "The profile could not be updated." }
            if (!sharesAddons) AddonRepository.copyProfile(sourceProfileId, targetProfileId)
        }
        if (AppFeaturePolicy.pluginsEnabled) {
            part(ProfileDuplicatePart.PLUGINS) {
                check(flagsSaved) { "The profile could not be updated." }
                if (!sharesPlugins) PluginRepository.copyProfile(sourceProfileId, targetProfileId)
            }
        }
        part(ProfileDuplicatePart.COLLECTIONS) { CollectionSyncService.copyProfile(sourceProfileId, targetProfileId) }
        // Before Home, whose rows can come from a server.
        part(ProfileDuplicatePart.SERVERS) { MediaServerSync.copyProfile(sourceProfileId, targetProfileId) }
        part(ProfileDuplicatePart.HOME) { HomeCatalogSettingsSyncService.copyProfile(sourceProfileId, targetProfileId) }
        if (UsenetRepository.isSupported) {
            part(ProfileDuplicatePart.USENET) { UsenetRepository.copyProfile(sourceProfileId, targetProfileId) }
        }

        if (ProfileRepository.activeProfileId == targetProfileId) reloadProfileInUse(targetProfileId)
        LiveTvPreferences.platformSettingsChanged()
        failed
    }

private fun signedIn(): Boolean {
    val state = AuthRepository.state.value
    return state is AuthState.Authenticated && !state.isAnonymous
}

/** A target kept matched with someone else would hand this copy to them too, or lose it to them. */
private suspend fun leaveOtherMatches(source: Int, target: Int) {
    val group = LiveTvPreferences.profileMatchGroups.first().firstOrNull { target in it } ?: return
    if (source !in group) LiveTvPreferences.stopMatching(target, keepCopy = true)
}

/** Settings with a copy per profile that the account's settings copy leaves out. */
internal fun copyDeviceSettings(source: Int, target: Int) {
    copyValue(source, target, { LibraryDisplaySettingsStorage.loadPayload().orEmpty() }, LibraryDisplaySettingsStorage::savePayload)
    copyValue(source, target, { SeasonViewModeStorage.load() ?: SeasonViewMode.Posters }, SeasonViewModeStorage::save)
    copyValue(source, target, { CalendarStorage.loadViewMode() ?: CalendarViewMode.MONTH.name }, CalendarStorage::saveViewMode)
    copyValue(source, target, { DiscoverSelectionStorage.loadCatalogKey().orEmpty() }, DiscoverSelectionStorage::saveCatalogKey)
    // Only whether searches are remembered. The searches stay each person's own.
    copyValue(source, target, { SearchHistoryStorage.loadEnabled() ?: true }, SearchHistoryStorage::saveEnabled)
    copyValue(source, target, { P2pSettingsStorage.loadP2pEnabled() ?: false }, P2pSettingsStorage::saveP2pEnabled)
    copyValue(source, target, { P2pSettingsStorage.loadEnableUpload() ?: true }, P2pSettingsStorage::saveEnableUpload)
    copyValue(source, target, { P2pSettingsStorage.loadHideTorrentStats() ?: false }, P2pSettingsStorage::saveHideTorrentStats)
    copyValue(source, target, { P2pSettingsStorage.loadTorrentProfile() ?: P2pTorrentProfile.BALANCED.name }, P2pSettingsStorage::saveTorrentProfile)
    copyValue(source, target, { P2pSettingsStorage.loadCacheSize() ?: P2pCacheSize.GB_2.name }, P2pSettingsStorage::saveCacheSize)
    AutoSyncPreferencesRepository.copyProfile(source, target)
    SiftPreferencesRepository.copyProfile(source, target)
}

private fun <T> copyValue(source: Int, target: Int, read: () -> T, write: (T) -> Unit) {
    val value = ProfileScopedKey.withProfile(source, read)
    ProfileScopedKey.withProfile(target) { write(value) }
}

private suspend fun reloadProfileInUse(profileId: Int) {
    SharingController.reloadActive()
    SearchHistoryRepository.onProfileChanged()
    if (!signedIn()) return
    // Covers a source this device never opened: the account has its setup, this device doesn't.
    CollectionSyncService.pullFromServer(profileId)
    HomeCatalogSettingsSyncService.pullFromServer(profileId)
    if (AppFeaturePolicy.pluginsEnabled) PluginRepository.pullFromServer(profileId)
    runCatching { ProviderCredentialSync.syncFromRemote(profileId) }
        .onFailure { if (it is CancellationException) throw it }
}
