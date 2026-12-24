package com.nuvio.app.core.window

import co.touchlab.kermit.Logger
import com.nuvio.app.core.deeplink.handleAppUrl
import com.nuvio.app.core.ui.NuvioToastController
import java.awt.EventQueue
import java.awt.Frame
import java.awt.Image
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.Window
import javax.imageio.ImageIO
import javax.swing.Timer

/**
 * Windows notifications (recordings, reminders, game alerts). They go through the tray icon when it is
 * shown, or through one that only stays for as long as the notification. With the app in front, the
 * message is shown inside the app instead.
 */
internal object DesktopNotifications {
    private const val TEMPORARY_ICON_MS = 20_000
    private const val IN_APP_MS = 6_000L

    /** Windows doesn't say whether the notification or the icon was clicked: later clicks only open the app. */
    private const val LINK_MS = 120_000L

    private val log = Logger.withTag("DesktopNotifications")
    private var trayIcon: TrayIcon? = null
    private var temporaryIcon: TrayIcon? = null
    private var removal: Timer? = null
    private var openUrl: String? = null
    private var openUrlUntil = 0L

    /** The app's own tray icon came (or went): notifications use it while it's there. */
    fun attach(icon: TrayIcon?) {
        trayIcon = icon
        if (icon != null) removeTemporary()
    }

    fun show(title: String, text: String, openUrl: String? = null) {
        EventQueue.invokeLater {
            if (appWindow()?.isActive == true) {
                NuvioToastController.show(if (text.isBlank()) title else "$title\n$text", IN_APP_MS)
                return@invokeLater
            }
            val icon = trayIcon ?: temporary()
            if (icon == null) {
                NuvioToastController.show(if (text.isBlank()) title else "$title\n$text", IN_APP_MS)
                return@invokeLater
            }
            this.openUrl = openUrl
            openUrlUntil = System.currentTimeMillis() + LINK_MS
            icon.displayMessage(title, text.ifBlank { " " }, TrayIcon.MessageType.NONE)
        }
    }

    /** The notification (or the tray icon) was clicked. */
    fun clicked() {
        bringToFront()
        openUrl?.takeIf { System.currentTimeMillis() < openUrlUntil }?.let(::handleAppUrl)
        openUrl = null
    }

    fun bringToFront() {
        val window = appWindow() ?: return
        window.isVisible = true
        if (window.extendedState and Frame.ICONIFIED != 0) window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
        window.toFront()
        window.requestFocus()
    }

    private fun appWindow(): Frame? = Window.getWindows().filterIsInstance<Frame>()
        .firstOrNull { it.isDisplayable && it.title?.startsWith("Nuvio Sift") == true }

    private fun temporary(): TrayIcon? {
        if (!SystemTray.isSupported()) return null
        removal?.stop()
        val icon = temporaryIcon ?: runCatching {
            val image = appImage() ?: return null
            TrayIcon(image, "Nuvio Sift").apply {
                isImageAutoSize = true
                addActionListener { clicked() }
                SystemTray.getSystemTray().add(this)
            }
        }.onFailure { log.w(it) { "could not show a notification" } }.getOrNull() ?: return null
        temporaryIcon = icon
        removal = Timer(TEMPORARY_ICON_MS) { removeTemporary() }.apply {
            isRepeats = false
            start()
        }
        return icon
    }

    private fun removeTemporary() {
        removal?.stop()
        removal = null
        temporaryIcon?.let { icon -> runCatching { SystemTray.getSystemTray().remove(icon) } }
        temporaryIcon = null
    }

    private fun appImage(): Image? = Thread.currentThread().contextClassLoader
        .getResourceAsStream("icons/app-icon-original-transparent.png")
        ?.use(ImageIO::read)
}
