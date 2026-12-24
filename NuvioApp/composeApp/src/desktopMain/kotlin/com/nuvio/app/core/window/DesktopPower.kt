package com.nuvio.app.core.window

import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.sun.jna.Function
import com.sun.jna.WString
import java.util.concurrent.Executors

/** Small Windows calls for work that goes on without the player: recordings in the background. */
internal object DesktopPower {
    private const val ES_CONTINUOUS = 0x80000000.toInt()
    private const val ES_SYSTEM_REQUIRED = 0x00000001
    private const val DRIVE_REMOVABLE = 2
    private const val DRIVE_FIXED = 3

    /** Windows ties "don't sleep" to the thread that asked, so one thread is kept for it. */
    private val thread by lazy {
        Executors.newSingleThreadExecutor { task -> Thread(task, "sift-keep-awake").apply { isDaemon = true } }
    }
    private var awake = false

    /** Keeps the PC from going to sleep (the screen may still turn off). */
    @Synchronized
    fun keepAwake(on: Boolean) {
        if (awake == on || DesktopHostOs.current != DesktopHostOs.WINDOWS) return
        awake = on
        thread.execute {
            runCatching {
                Function.getFunction("kernel32", "SetThreadExecutionState")
                    .invokeInt(arrayOf(if (on) ES_CONTINUOUS or ES_SYSTEM_REQUIRED else ES_CONTINUOUS))
            }
        }
    }

    /** A built-in or USB drive ("D:\"), not a disc or a network drive. */
    fun isLocalDrive(root: String): Boolean {
        if (DesktopHostOs.current != DesktopHostOs.WINDOWS) return false
        val type = runCatching { Function.getFunction("kernel32", "GetDriveTypeW").invokeInt(arrayOf(WString(root))) }.getOrDefault(0)
        return type == DRIVE_FIXED || type == DRIVE_REMOVABLE
    }
}
