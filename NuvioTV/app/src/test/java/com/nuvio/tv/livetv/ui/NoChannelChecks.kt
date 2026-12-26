package com.nuvio.tv.livetv.ui

import com.nuvio.sift.core.SiftChannelCheckProgress
import com.nuvio.sift.core.SiftChannelHealth
import com.nuvio.tv.livetv.data.ChannelPlayChecks
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow

/** Channel checks that know nothing and hide nothing. */
internal fun noChannelChecks(): ChannelPlayChecks = mockk(relaxed = true) {
    every { health } returns MutableStateFlow(SiftChannelHealth())
    every { progress } returns MutableStateFlow(SiftChannelCheckProgress())
}
