package com.nuvio.app.features.updater

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

// Nuvio Sift: Windows follows one release line (every desktop-sift-N build), so there is no
// Stable/Beta choice to make there.
internal class UpdatePreferences {
    private val singleChannel = AppUpdaterPlatform.hasSingleUpdateChannel
    private val _channel = MutableStateFlow(readChannel())
    val channel = _channel.asStateFlow()

    init {
        if (AppUpdaterPlatform.isSupported && AppUpdaterPlatform.getUpdateChannel() != _channel.value.storedValue) {
            AppUpdaterPlatform.setUpdateChannel(_channel.value.storedValue)
        }
    }

    fun setChannel(channel: UpdateChannel) {
        val selectedChannel = if (singleChannel) UpdateChannel.ALL_RELEASES else channel
        if (_channel.value == selectedChannel) return
        AppUpdaterPlatform.setUpdateChannel(selectedChannel.storedValue)
        AppUpdaterPlatform.setIgnoredTag(null)
        _channel.value = selectedChannel
    }

    /** A restored backup writes the saved channel behind this object's back. */
    fun reloadAfterRestore() {
        _channel.value = readChannel()
    }

    private fun readChannel(): UpdateChannel = if (singleChannel) {
        UpdateChannel.ALL_RELEASES
    } else {
        UpdateChannel.fromStoredValue(AppUpdaterPlatform.getUpdateChannel()) ?: UpdateChannel.STABLE
    }

    companion object {
        val shared by lazy { UpdatePreferences() }
    }
}
