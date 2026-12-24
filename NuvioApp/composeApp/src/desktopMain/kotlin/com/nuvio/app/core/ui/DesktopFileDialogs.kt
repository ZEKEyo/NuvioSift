package com.nuvio.app.core.ui

import com.nuvio.app.features.player.desktop.DesktopHostOs
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.nio.file.Path
import javax.swing.SwingUtilities

/** The system's own "Open" and "Save" windows. Call from a background thread; null when cancelled. */
internal object DesktopFileDialogs {
    /** [extensions] without the dot ("xml", "gz"). */
    fun open(title: String, extensions: List<String>): Path? = show(title, FileDialog.LOAD) {
        // Windows takes a pattern as the suggested name; the others take a filter.
        if (DesktopHostOs.current == DesktopHostOs.WINDOWS) file = extensions.joinToString(";") { "*.$it" }
        else setFilenameFilter { _, name -> extensions.any { name.endsWith(".$it", ignoreCase = true) } }
    }

    fun save(title: String, suggestedName: String): Path? = show(title, FileDialog.SAVE) { file = suggestedName }

    private fun show(title: String, mode: Int, prepare: FileDialog.() -> Unit): Path? {
        var picked: Path? = null
        val open = Runnable {
            val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow as? Frame
            val dialog = FileDialog(owner, title, mode)
            try {
                dialog.prepare()
                dialog.isVisible = true
                picked = dialog.file?.let { Path.of(dialog.directory.orEmpty(), it) }
            } finally {
                dialog.dispose()
            }
        }
        if (SwingUtilities.isEventDispatchThread()) open.run() else SwingUtilities.invokeAndWait(open)
        return picked
    }
}
