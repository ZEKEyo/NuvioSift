package com.nuvio.app.features.livetv.multiview

import androidx.compose.ui.unit.IntSize
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.player.LivePlayRequest
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class WindowsMultiviewTest {
    private fun channel(id: String, url: String) = LiveChannel(
        key = id, sourceId = "test", sourceName = "Local", name = id, tvgId = null, tvgName = null,
        logo = null, groupId = "group", group = "group", number = 1, url = url,
        headers = mapOf("X-Test-Pane" to id, "X-Test-List" to "one, two"),
    )

    @Test
    fun twoPanesRenderFromSeparateConnectionsAndReleaseIndependently() = runBlocking {
        val video = File("src/androidHostTest/resources/autosync/video_srt.mkv").readBytes()
        val received = ConcurrentHashMap.newKeySet<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.use {
                val id = it.requestURI.path.removePrefix("/")
                if (it.requestHeaders.getFirst("X-Test-Pane") != id ||
                    it.requestHeaders.getFirst("X-Test-List") != "one, two"
                ) {
                    it.sendResponseHeaders(403, -1)
                } else {
                    received.add(id)
                    it.responseHeaders.set("Content-Type", "video/x-matroska")
                    it.sendResponseHeaders(200, video.size.toLong())
                    it.responseBody.write(video)
                }
            }
        }
        server.start()
        try {
            withContext(Dispatchers.Main) {
                val panes = List(2) { WindowsMultiviewPlayer({ true }, { true }) }
                try {
                    for ((index, pane) in panes.withIndex()) {
                        pane.resize(IntSize(320, 180))
                        pane.setStarted(true)
                        pane.play(channel("$index", "http://127.0.0.1:${server.address.port}/$index"))
                    }
                    withTimeout(25_000) {
                        while (panes.any { !it.state.value.hasRenderedVideoFrame && !it.state.value.failed }) delay(50)
                    }
                    assertEquals(setOf("0", "1"), received.toSet())
                    for (pane in panes) {
                        assertTrue(pane.state.value.isPlaying, pane.state.value.toString())
                        assertNotNull(pane.surface?.currentFrame)
                    }
                    panes[0].setMuted(false)
                    panes[0].setMuted(true)
                    panes[1].setMuted(false)
                    panes[0].releaseAndJoin()
                    assertNull(panes[0].surface)
                    assertTrue(panes[1].state.value.isPlaying)
                    panes[1].setPaused(true)
                    assertNull(panes[1].surface)
                } finally {
                    panes.forEach { it.releaseAndJoin() }
                }
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun staleSelectionAndRevokedPermissionNeverStartAStream() = runBlocking {
        withContext(Dispatchers.Main) {
            var allowed = true
            val ask = CompletableDeferred<LivePlayRequest>()
            var calls = 0
            val pane = WindowsMultiviewPlayer({ allowed }, { true }) {
                calls++
                ask.await()
            }
            try {
                val first = channel("one", "https://example.invalid/one")
                pane.play(first)
                assertEquals(0, calls)
                pane.setStarted(true)
                pane.resize(IntSize(320, 180))
                assertEquals(1, calls)
                pane.play(first.copy(key = "two"))
                assertEquals(2, calls)
                allowed = false
                ask.complete(LivePlayRequest(first.url, emptyMap(), null))
                delay(50)
                assertNull(pane.surface)
                assertFalse(pane.state.value.isLoading)
                pane.release()
                pane.play(first)
                assertEquals(2, calls)
            } finally {
                pane.releaseAndJoin()
            }
        }
    }
}
