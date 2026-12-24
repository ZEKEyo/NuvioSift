package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.nuvio.app.core.ui.DesktopFileDialogs
import com.nuvio.app.features.livetv.data.LIVE_TV_BACKUP_FILE_NAME
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

@Composable
internal actual fun rememberLiveTvBackupImporter(onResult: (Result<String?>) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    return {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val path = DesktopFileDialogs.open("Backup", listOf("json")) ?: return@runCatching null
                    require(Files.size(path) <= MAX_BACKUP_FILE_BYTES) { "The file is too large to be a backup" }
                    String(Files.readAllBytes(path), Charsets.UTF_8).removePrefix("\uFEFF")
                }
            }
            latestResult.value(result)
        }
    }
}

@Composable
internal actual fun rememberLiveTvBackupExporter(text: () -> String, onResult: (Result<Boolean>) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val latestText = rememberUpdatedState(text)
    val latestResult = rememberUpdatedState(onResult)
    return {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val picked = DesktopFileDialogs.save("Backup", LIVE_TV_BACKUP_FILE_NAME) ?: return@runCatching false
                    val path = if (picked.fileName.toString().endsWith(".json", ignoreCase = true)) picked
                    else Path.of("$picked.json")
                    Files.write(path, latestText.value().toByteArray(Charsets.UTF_8))
                    true
                }
            }
            latestResult.value(result)
        }
    }
}
