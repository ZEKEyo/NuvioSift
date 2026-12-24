package com.nuvio.app.features.sift

import com.nuvio.app.features.player.applyMpvRequestHeaders
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DesktopSceneSamplesTest {
    private fun hit(score: Float = 0.55f) = DesktopNudeNetScanner.FrameDetection(
        score > 0f, score, null, SceneSkipCategory.NUDITY,
    )

    @Test
    fun isolatedWeakHitsNeverConfirmOneAnotherAcrossTheTitle() {
        val times = mutableListOf<Long>()
        val samples = DesktopSceneSamples(
            read = { ms -> if (ms == 0L || ms == 40_000L) hit() else hit(0f) },
            report = { start, _, _ -> times.add(start) },
        )
        for (ms in listOf(0L, 0L, 40_000L)) samples.inspect(ms, 50_000L)
        assertTrue(times.isEmpty())
        assertEquals(5, samples.checked)
    }

    @Test
    fun checksNeighborsAndPublishesBeforeReadingTheRestOfTheTitle() {
        val reports = mutableListOf<LongRange>()
        val samples = DesktopSceneSamples(
            read = { ms -> if (ms in 1_000L..2_000L) hit() else hit(0f) },
            report = { start, end, _ -> reports.add(start..end) },
        )
        samples.inspect(2_000L, 120_000L)
        assertEquals(listOf(1_000L..4_000L), reports)
        assertEquals(3, samples.checked)
    }

    @Test
    fun missingFramesAreRetriedAndNeverCountedAsClean() {
        val samples = DesktopSceneSamples({ null }) { _, _, _ -> error("No valid samples") }
        repeat(5) { samples.inspect(0L, 10_000L) }
        assertEquals(0, samples.checked)
        assertEquals(1, samples.unreadable)
        assertEquals(2, samples.consecutiveFailures)
        assertFalse(samples.needsSample(0L))
    }

    @Test
    fun aLateHitFromAnotherTitleIsIgnored() {
        SiftSceneSkip.prepareForContent("next", false)
        SiftSceneSkip.addVisualDetection(0L, 5_000L, 0.92f, expectedContentKey = "previous")
        assertTrue(SiftSceneSkip.activeSegmentsSnapshot().isEmpty())
    }

    @Test
    fun eachSamplerOwnsItsRangeAndRejectsInvalidHeaders() {
        val commands = mutableListOf<List<String>>()
        val record: (Array<String>) -> Int = { commands.add(it.toList()); 0 }
        assertTrue(applyMpvRequestHeaders(mapOf("Range" to "bytes=400-", "X-Test" to "ok"), record))
        assertEquals(listOf(listOf("change-list", "http-header-fields", "append", "X-Test: ok")), commands)
        assertFalse(applyMpvRequestHeaders(mapOf("X-Test" to "field\r\nNew: value"), record))
        assertFalse(applyMpvRequestHeaders(mapOf("X-Test:" to "field"), record))
        assertEquals(1, commands.size)
        assertFalse(applyMpvRequestHeaders(mapOf("X-Test" to "field")) { -1 })
    }

    @Test
    fun scannerCanSeekOnAStreamRequiringSeveralLiteralHeaders() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        val video = File("../testFixtures/subtitles/video.mp4").readBytes()
        val headers = mapOf(
            "X-Test-List" to "one, two",
            "X-Test-Path" to "left\\right",
            "User-Agent" to "LocalScannerTest",
            "Referer" to "https://example.invalid/",
        )
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/clip.mp4") { exchange ->
            exchange.use {
                if (headers.any { (name, value) -> it.requestHeaders.getFirst(name) != value }) {
                    it.sendResponseHeaders(403, -1)
                    return@use
                }
                val range = it.requestHeaders.getFirst("Range")
                val start = range?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull() ?: 0
                if (start !in video.indices) {
                    it.sendResponseHeaders(416, -1)
                    return@use
                }
                it.responseHeaders.add("Accept-Ranges", "bytes")
                it.responseHeaders.add("Content-Type", "video/mp4")
                if (range != null) it.responseHeaders.add("Content-Range", "bytes $start-${video.lastIndex}/${video.size}")
                it.sendResponseHeaders(if (range == null) 200 else 206, (video.size - start).toLong())
                it.responseBody.write(video, start, video.size - start)
            }
        }
        server.start()
        val reader = DesktopNudeNetScanner.DedicatedScanGrabber("http://127.0.0.1:${server.address.port}/clip.mp4", headers)
        try {
            assertNotNull(reader.grab(5_000L))
            assertEquals(5_000L, reader.lastTimestampMs)
        } finally {
            reader.close()
            server.stop(0)
        }
    }

    @Test
    fun scannerReadsDistinctFramesBetweenKeyframesWithBundledPlayer() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        val fixture = File("../testFixtures/subtitles/video.mp4").canonicalFile
        assertTrue(fixture.isFile)
        val reader = DesktopNudeNetScanner.DedicatedScanGrabber(fixture.absolutePath, emptyMap())
        try {
            // The only keyframes are at 0 and 10.417 seconds. A keyframe seek reads frame 0 three times.
            for (ms in listOf(2_000L, 5_000L, 8_000L, 17_000L, 0L)) {
                assertNotNull(reader.grab(ms), "No sample for $ms ms")
                assertEquals(ms, reader.lastTimestampMs)
            }
        } finally {
            reader.close()
        }
    }
}
