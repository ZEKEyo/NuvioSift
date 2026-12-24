package com.nuvio.tv.livetv.sync

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf

/** A TV where nobody chose any of Sift's own settings. */
internal fun noSiftSettings(): SiftSettingsSync = mockk(relaxed = true) { every { changes } returns flowOf(Unit) }
