package com.nuvio.app.features.livetv.record

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Recordings aren't converted to a smaller format on the PC. */
internal actual object RecordingOptimizationPlatform {
    /** A PC keeps working with the window in the background, so moving recordings is always allowed. */
    actual val foreground: StateFlow<Boolean> = MutableStateFlow(true)
    actual fun unavailableReason(): String? = HevcSkipReason.IOS_UNAVAILABLE.name
    actual suspend fun convert(recording: LiveTvRecording, progress: (Int) -> Unit) =
        RecordingOptimizationState("SKIPPED", reasonCode = HevcSkipReason.IOS_UNAVAILABLE.name)
}
