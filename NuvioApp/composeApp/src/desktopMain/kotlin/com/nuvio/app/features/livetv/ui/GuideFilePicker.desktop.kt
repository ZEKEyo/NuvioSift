package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.nuvio.app.core.ui.DesktopFileDialogs
import com.nuvio.app.features.livetv.data.GuideFiles
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Files
import kotlin.random.Random

/** The picked file isn't a TV guide (XMLTV), or couldn't be read in full. */
internal class NotAGuideFile : Exception("The file isn't a TV guide (XMLTV) or couldn't be read")

@Composable
internal actual fun rememberGuideFilePicker(onResult: (Result<String?>) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    return {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val path = DesktopFileDialogs.open("TV guide", listOf("xml", "gz", "xmltv")) ?: return@runCatching null
                    val id = (1..4).joinToString("") { Random.nextLong().toULong().toString(16) }.take(24)
                    val stored = Files.newInputStream(path).use { input ->
                        LiveTvFiles.storeGuideFile(input, LiveTvDirs.EPG, GuideFiles.pendingName(id), GuideFiles.MAX_BYTES)
                    }
                    if (!stored) throw NotAGuideFile()
                    GuideFiles.SCHEME + id
                }
            }
            latestResult.value(result)
        }
    }
}
