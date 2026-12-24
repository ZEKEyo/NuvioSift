package com.nuvio.app.features.livetv.sports

/** The PC has no lock-screen style live-score notice. */
internal actual object SportsLivePlatform {
    actual val supported: Boolean = false
    actual fun show(title: String, text: String, openUrl: String?): Boolean = false
    actual fun stop() = Unit
    actual fun openNotificationSettings() = Unit
}
