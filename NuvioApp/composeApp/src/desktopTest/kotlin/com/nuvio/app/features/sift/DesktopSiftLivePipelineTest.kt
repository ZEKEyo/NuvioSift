package com.nuvio.app.features.sift

import com.nuvio.app.features.audiosync.AudioSyncRecognizers
import com.nuvio.app.features.audiosync.AudioSyncSpotRequest
import com.nuvio.app.features.audiosync.AudioSyncSpotSink
import com.nuvio.app.features.audiosync.DesktopAsrModel
import com.nuvio.app.features.audiosync.LibmpvSpotReader
import com.nuvio.app.features.audiosync.asr.AsrHotwordEncoder
import com.nuvio.app.features.audiosync.asr.AsrModelFiles
import com.nuvio.app.features.audiosync.asr.AsrTokens
import com.nuvio.app.features.audiosync.asr.SpeechToText
import com.nuvio.app.features.sift.dubtitle.AutoDubtitle
import com.nuvio.app.features.sift.dubtitle.DubtitleScorer
import com.nuvio.app.features.sift.dubtitle.DubtitleStatus
import com.nuvio.app.features.sift.dubtitle.SiftDubtitleCoordinator
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.groupedEpisodesWithLabelsForDisplay
import com.nuvio.app.features.player.AddonSubtitle
import com.nuvio.app.features.player.isSiftSubtitle
import com.nuvio.app.features.search.SiftSmartSearch
import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamsUiState
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DesktopSiftLivePipelineTest {

    private val testMkv = File(
        "C:\\Users\\zeket\\.t3\\userdata\\providers\\antigravity\\ac0a3dfd6dddb20962cecff6ee5fe65e19d3923be20e52c5ab52ff877f7e4c32\\antigravity-acp\\brain\\fcfaa4aa-be42-43a3-bfe4-6281900807f8\\scratch\\sift-test-dual-audio.mkv",
    )

    private val parakeetDir = listOf("Nuvio Sift", "Nuvio").map {
        File(
            System.getenv("USERPROFILE") ?: System.getProperty("user.home"),
            "AppData\\Roaming\\$it\\audiosync\\asr\\${AsrModelFiles.PARAKEET_VERSION}",
        )
    }.let { dirs -> dirs.firstOrNull { it.isDirectory } ?: dirs.first() }

    private fun startRangeServer(file: File, extraRoutes: Map<String, String> = emptyMap()): Pair<HttpServer, Int> {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.createContext("/video.mkv") { ex ->
            val len = file.length()
            val method = ex.requestMethod
            val rangeHeader = ex.requestHeaders.getFirst("Range")
            var start = 0L
            var end = len - 1
            var status = 200
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val spec = rangeHeader.removePrefix("bytes=").split("-", limit = 2)
                start = spec[0].toLongOrNull() ?: 0L
                end = spec.getOrNull(1)?.toLongOrNull()?.coerceAtMost(len - 1) ?: (len - 1)
                status = 206
                ex.responseHeaders.add("Content-Range", "bytes $start-$end/$len")
            }
            val count = (end - start + 1).coerceAtLeast(0L)
            ex.responseHeaders.add("Accept-Ranges", "bytes")
            ex.responseHeaders.add("Content-Type", "video/x-matroska")
            if (method.equals("HEAD", ignoreCase = true)) {
                ex.sendResponseHeaders(status, -1)
                ex.close()
                return@createContext
            }
            ex.sendResponseHeaders(status, count)
            runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    raf.seek(start)
                    val buf = ByteArray(64 * 1024)
                    var remaining = count
                    ex.responseBody.use { out ->
                        while (remaining > 0L) {
                            val read = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            remaining -= read
                        }
                    }
                }
            }
        }
        extraRoutes.forEach { (path, body) ->
            server.createContext(path) { ex ->
                val bytes = body.toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
        }
        server.start()
        return server to server.address.port
    }

    @Test
    fun liveSeekThumbnailGrabAndDecode() {
        if (!testMkv.isFile) return
        val (server, port) = startRangeServer(testMkv)
        try {
            val url = "http://127.0.0.1:$port/video.mkv"
            val t0 = System.currentTimeMillis()
            val jpeg1 = siftGrabSeekThumbnailJpeg(url, emptyMap(), 1_000L)
            val dt1 = System.currentTimeMillis() - t0
            assertNotNull(jpeg1, "First warm thumbnail returned null")
            val t1 = System.currentTimeMillis()
            val jpeg2 = siftGrabSeekThumbnailJpeg(url, emptyMap(), 4_000L)
            val dt2 = System.currentTimeMillis() - t1
            val t2 = System.currentTimeMillis()
            val jpeg3 = siftGrabSeekThumbnailJpeg(url, emptyMap(), 9_000L)
            val dt3 = System.currentTimeMillis() - t2
            println("[LIVE-THUMB] cold=${jpeg1.size}B(${dt1}ms), warm1=${jpeg2?.size}B(${dt2}ms), warm2=${jpeg3?.size}B(${dt3}ms)")
            assertNotNull(jpeg2, "Second warm thumbnail returned null")
            assertNotNull(jpeg3, "Third warm thumbnail returned null")
            assertTrue(dt2 < 1_500L && dt3 < 1_500L, "Expected fast warm thumbnails (<1500ms), got ${dt2}ms, ${dt3}ms")
            assertTrue(!jpeg1.contentEquals(jpeg2), "Expected different video frames at 1s vs 4s")
            assertTrue(!jpeg2.contentEquals(jpeg3), "Expected different video frames at 4s vs 9s")
            val bmp = siftDecodeImageBitmap(jpeg2)
            assertNotNull(bmp, "siftDecodeImageBitmap failed to decode JPEG")
            println("[LIVE-THUMB] decoded ImageBitmap ${bmp.width}x${bmp.height}")
            assertTrue(bmp.width > 0 && bmp.height > 0)
        } finally {
            DesktopFastFrameGrabber.release()
            server.stop(0)
        }
    }

    @Test
    fun liveLibmpvSpotReaderSelectsEnglishAndDecodesAudio() {
        if (!testMkv.isFile) return
        val (server, port) = startRangeServer(testMkv)
        try {
            val url = "http://127.0.0.1:$port/video.mkv"
            var totalSamples = 0
            var maxAmp = 0f
            val res = LibmpvSpotReader.read(
                request = AudioSyncSpotRequest(
                    url = url,
                    headers = emptyMap(),
                    spotsMs = listOf(0L),
                    spotMs = 8_000L,
                    targetBytes = 50_000_000L,
                    maxBytes = 50_000_000L,
                    minSpotMs = 4_000L,
                    audioLanguage = "eng",
                ),
                sink = object : AudioSyncSpotSink {
                    override fun isCancelled(): Boolean = false
                    override fun onPcm(samples: FloatArray, count: Int, sampleRate: Int, timeUs: Long) {
                        totalSamples += count
                        for (i in 0 until count) {
                            val a = abs(samples[i])
                            if (a > maxAmp) maxAmp = a
                        }
                    }
                    override fun onSpotEnd() = Unit
                },
            )
            println("[LIVE-SPOT] sampled=${res.sampled}, bytes=${res.bytes}, failure=${res.failure}, totalSamples=$totalSamples, maxAmp=$maxAmp")
            assertEquals(null, res.failure, "LibmpvSpotReader failed: ${res.failure}")
            assertTrue(res.sampled >= 1, "Expected >=1 spot sampled")
            assertTrue(totalSamples > 16_000 * 3, "Expected >3s PCM samples, got $totalSamples")
            assertTrue(maxAmp > 0.05f, "Expected audible English speech (not silent jpn track!), maxAmp=$maxAmp")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun liveParakeetAsrLiveCaptionsDubtitleAndProfanityEndToEnd() = runBlocking {
        if (!testMkv.isFile || !parakeetDir.isDirectory) {
            println("[LIVE-ASR] Skipping: testMkv=${testMkv.isFile}, parakeetDir=${parakeetDir.isDirectory}")
            return@runBlocking
        }
        val matchingSrt = """
            1
            00:00:00,100 --> 00:00:04,500
            Hello everyone, welcome to Nuvio Sift live captions.

            2
            00:00:04,600 --> 00:00:08,500
            Killua and Gon are ready for the Hunter exam.

            3
            00:00:08,600 --> 00:00:12,000
            The Wolf of Wall Street is a famous movie. That was damn crazy.
        """.trimIndent()
        val wrongSrt = """
            1
            00:00:00,100 --> 00:00:04,500
            Completely unrelated Japanese translation line about spaceships.

            2
            00:00:04,600 --> 00:00:08,500
            Another totally different sentence with zero matching words.

            3
            00:00:08,600 --> 00:00:12,000
            Pirates sailed across the purple ocean yesterday afternoon.
        """.trimIndent()

        val (server, port) = startRangeServer(
            testMkv,
            extraRoutes = mapOf(
                "/match.srt" to matchingSrt,
                "/wrong.srt" to wrongSrt,
            ),
        )

        val encoderFile = File(parakeetDir, "encoder.int8.onnx")
        val decoderFile = File(parakeetDir, "decoder.int8.onnx")
        val joinerFile = File(parakeetDir, "joiner.int8.onnx")
        val tokensFile = File(parakeetDir, "tokens.txt")
        assertTrue(encoderFile.isFile && decoderFile.isFile && joinerFile.isFile && tokensFile.isFile)

        val hotwordEncoder = AsrHotwordEncoder.fromTokensText(tokensFile.readText())
        val offlineRecognizer = OfflineRecognizer(
            OfflineRecognizerConfig.builder()
                .setFeatureConfig(FeatureConfig.builder().setSampleRate(16_000).setFeatureDim(80).build())
                .setOfflineModelConfig(
                    OfflineModelConfig.builder()
                        .setTransducer(
                            OfflineTransducerModelConfig.builder()
                                .setEncoder(encoderFile.absolutePath)
                                .setDecoder(decoderFile.absolutePath)
                                .setJoiner(joinerFile.absolutePath)
                                .build(),
                        )
                        .setTokens(tokensFile.absolutePath)
                        .setNumThreads(4)
                        .setModelType(AsrModelFiles.PARAKEET_MODEL_TYPE)
                        .setProvider("cpu")
                        .build(),
                )
                .setDecodingMethod("modified_beam_search")
                .setMaxActivePaths(4)
                .setHotwordsScore(AsrHotwordEncoder.PARAKEET_HOTWORDS_SCORE)
                .build(),
        )
        val liveStt = object : SpeechToText {
            override fun transcribe(samples: FloatArray): List<Pair<Double, String>> = transcribe(samples, emptyList())
            override fun transcribe(samples: FloatArray, hotwords: Collection<String>): List<Pair<Double, String>> {
                val encoded = if (hotwords.isNotEmpty()) hotwordEncoder.encode(hotwords) else ""
                val stream = if (encoded.isNotEmpty()) {
                    runCatching { offlineRecognizer.createStream(encoded) }.getOrElse { offlineRecognizer.createStream() }
                } else {
                    offlineRecognizer.createStream()
                }
                try {
                    stream.acceptWaveform(samples, 16_000)
                    offlineRecognizer.decode(stream)
                    val res = offlineRecognizer.getResult(stream)
                    return AsrTokens.merge(res.tokens.asList(), res.timestamps.map { it.toDouble() })
                } finally {
                    stream.release()
                }
            }
        }
        val recognizers = object : AudioSyncRecognizers {
            override fun isModelReady(): Boolean = true
            override fun acquire(): SpeechToText = liveStt
            override fun release() = Unit
        }

        val engine = SiftEngine()
        engine.setOptions(
            matcher = ProfanityMatcher(mild = true, moderate = true, strong = true, blasphemy = false),
            listening = true,
            listenAll = true,
            padMs = 120L,
        )
        AutoDubtitle.clearTranscript()
        AutoDubtitle.clearReference()
        AutoDubtitle.setShowGlossary(listOf("Killua", "Gon", "Hunter"))
        AutoDubtitle.active = true

        val heardAll = mutableListOf<HeardWord>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = SiftDubtitleCoordinator(
            scope = scope,
            initialContentKey = "live-test:ep1",
            sourceUrl = "http://127.0.0.1:$port/video.mkv",
            onAutoSwitch = { url, score -> println("[LIVE-DUBTITLE] autoSwitch -> $url (${score.percent}%)") },
            log = { println("[LIVE-DUBTITLE-LOG] $it") },
        )
        coordinator.setAnimeContent(true)
        coordinator.isEnglishAudio = true
        coordinator.updateCandidates(
            listOf(
                SiftDubtitleCoordinator.Candidate("http://127.0.0.1:$port/match.srt", "Match", "eng"),
                SiftDubtitleCoordinator.Candidate("http://127.0.0.1:$port/wrong.srt", "Wrong", "eng"),
            ),
        )

        val listener = SiftAudioListener(
            engine = engine,
            reader = LibmpvSpotReader,
            recognizers = recognizers,
            sourceUrl = "http://127.0.0.1:$port/video.mkv",
            sourceHeaders = emptyMap(),
            selectedAudioLanguage = { "eng" },
            isPlaying = { true },
            isOpening = { false },
            durationMs = { 14_000L },
            wantsDubtitleAudio = { false },
            isAutoDubtitleActive = { true },
            onHeardWords = { words ->
                synchronized(heardAll) { heardAll.addAll(words) }
            },
            onAudioUnavailable = { reason -> println("[LIVE-ASR-ERR] audio unavailable: $reason") },
            log = { println("[LIVE-LISTENER] $it") },
        )

        try {
            listener.playheadUs = 0L
            listener.start()
            val deadline = System.currentTimeMillis() + 30_000L
            while (System.currentTimeMillis() < deadline) {
                val count = synchronized(heardAll) { heardAll.size }
                if (count >= 12 && listener.coveredUntilUs >= 10_000_000L) break
                delay(250L)
            }
            val transcript = synchronized(heardAll) { heardAll.joinToString(" ") { it.text } }
            val firstWordsTs = synchronized(heardAll) { heardAll.take(6).joinToString(", ") { "${it.text}@${it.startUs / 1000}..${it.endUs / 1000}ms" } }
            println("[LIVE-ASR] heard ${heardAll.size} words: \"$transcript\"")
            println("[LIVE-ASR-TS] $firstWordsTs")
            assertTrue(heardAll.size >= 10, "Expected >=10 transcribed words from Parakeet Pro, got ${heardAll.size}: \"$transcript\"")
            assertTrue(
                transcript.lowercase().contains("wolf") || transcript.lowercase().contains("wall") || transcript.lowercase().contains("hello"),
                "Expected recognizable English words in transcript: \"$transcript\"",
            )

            // Verify AutoDubtitle produces real formatted live captions!
            val recentWords = engine.heardBetween(0L, Long.MAX_VALUE)
            AutoDubtitle.update(
                words = recentWords,
                playheadUs = 2_000_000L,
                censor = null,
                coveredUntilUs = listener.coveredUntilUs,
            )
            val captionAt2s = AutoDubtitle.line.value
            println("[LIVE-CAPTION] @2s = \"$captionAt2s\"")
            assertNotNull(captionAt2s, "AutoDubtitle.line was null at 2s despite heard words!")
            assertTrue(captionAt2s.isNotBlank(), "AutoDubtitle.line was blank!")

            // Verify silence shows NOTHING (no "AI Live Captions — listening..." placeholder!)
            AutoDubtitle.update(
                words = recentWords,
                playheadUs = 17_000_000L,
                censor = null,
                coveredUntilUs = 18_000_000L,
            )
            val captionDuringSilence = AutoDubtitle.line.value
            println("[LIVE-CAPTION] @17s (silence) = $captionDuringSilence")
            assertEquals(null, captionDuringSilence, "Expected null caption during silence, got \"$captionDuringSilence\"")

            // Verify DubtitleScorer scores the matching SRT high and wrong SRT low!
            val heardDubWords = heardAll.map { DubtitleScorer.Word(it.startUs / 1_000L, it.text) }
            val matchScore = DubtitleScorer.score(heardDubWords, DubtitleScorer.cuesToWords(CleanCue.parse(matchingSrt)), minUseful = 8)
            val wrongScore = DubtitleScorer.score(heardDubWords, DubtitleScorer.cuesToWords(CleanCue.parse(wrongSrt)), minUseful = 8)
            println("[LIVE-DUBSCORE] match=${matchScore?.percent}% vs wrong=${wrongScore?.percent}%")
            assertNotNull(matchScore, "Expected non-null matchScore")
            assertTrue(matchScore.percent >= 70, "Expected matching SRT >= 70%, got ${matchScore.percent}%")
            assertTrue((wrongScore?.percent ?: 0) < 40, "Expected wrong SRT < 40%, got ${wrongScore?.percent}%")

            // Verify SiftEngine scheduled a mute on "damn"!
            val damnWord = heardAll.firstOrNull { it.text.lowercase().contains("damn") }
            if (damnWord != null) {
                val muted = engine.schedule.isMuted((damnWord.startUs + damnWord.endUs) / 2L)
                println("[LIVE-PROFANITY] heard 'damn' at ${damnWord.startUs / 1000}ms, muted=$muted")
                assertTrue(muted, "Expected SiftEngine to mute heard swear 'damn'")
            }
        } finally {
            listener.release()
            coordinator.release()
            AutoDubtitle.active = false
            // setAnimeContent(true) is global: reset it so later scene-skip tests don't see "anime".
            DubtitleStatus.isAnimeContent = false
            offlineRecognizer.release()
            server.stop(0)
        }
    }

    @Test
    fun liveSceneSkipWolfOfWallStreetHubAndModes() = runBlocking {
        DubtitleStatus.isAnimeContent = false
        SiftSceneSkip.clearAll()
        SiftSceneSkip.prepareForContent("tt0993846", fetchCommunity = true)
        val deadline = System.currentTimeMillis() + 8_000L
        while (System.currentTimeMillis() < deadline && SiftSceneSkip.activeSegmentsSnapshot().isEmpty()) {
            delay(200L)
        }
        val segs = SiftSceneSkip.activeSegmentsSnapshot()
        println("[LIVE-SCENESKIP] tt0993846 loaded ${segs.size} segment(s): $segs")
        assertTrue(segs.isNotEmpty(), "Expected live community scene for Wolf of Wall Street (tt0993846) from Vercel hub")
        val first = segs.first()

        // Feed sample subtitle cues during the scene so we can verify missed dialogue & extractive summary
        SiftSceneSkip.setSubtitleCues(
            cues = listOf(
                CleanCue(first.startMs * 1_000L + 500_000L, first.startMs * 1_000L + 2_500_000L, "Jordan, we need to talk about the SEC investigation."),
                CleanCue(first.startMs * 1_000L + 2_600_000L, first.startMs * 1_000L + 4_500_000L, "Don't worry, everything is handled."),
            ),
            detectClues = true,
        )

        val baseSettings = SiftSettingsSnapshot(
            sceneSkipEnabled = true,
            sceneSkipAction = SceneSkipAction.PROMPT.id,
            sceneSkipCommunity = true,
            sceneSkipSubtitleClues = true,
            sceneSkipAiSummary = true,
        )

        // 1. Prompt mode at 8s lead-in (updated 10s lead-in!)
        val promptState = SiftSceneSkip.tick(first.startMs - 8_000L, baseSettings, null)
        assertNotNull(promptState.upcomingPrompt, "Expected upcomingPrompt 8s before Wolf of Wall Street scene")
        assertTrue(promptState.sourceBreakdown.communityCount >= 1, "Expected communityCount >= 1 in breakdown")

        // 2. Hide & Mute mode pre-triggers 1.0s EARLY (before startMs!) so zero flash frames appear
        val hideSettings = baseSettings.copy(sceneSkipAction = SceneSkipAction.HIDE_MUTE.id)
        SiftSceneSkip.tick(first.startMs - 900L, hideSettings, null)
        delay(450L)
        val hideState = SiftSceneSkip.tick(first.startMs - 500L, hideSettings, null)
        assertNotNull(hideState.hiddenScene, "Expected early hiddenScene 0.5s BEFORE startMs in HIDE_MUTE mode")
        assertTrue(hideState.muteAudio, "Expected early muteAudio=true BEFORE scene starts")
        assertNotNull(hideState.activeAiSummary, "Expected non-null scene summary on Desktop fallback")
        assertTrue(!hideState.activeAiSummaryPending, "Expected summary NOT stuck in pending state")
        println("[LIVE-SCENESKIP] early hide summary = \"${hideState.activeAiSummary}\" breakdown=${hideState.sourceBreakdown}")

        // 3. Auto-skip mode pre-triggers 1.2s EARLY with protective dark shield + mute while seeking
        val autoSettings = baseSettings.copy(sceneSkipAction = SceneSkipAction.AUTO_SKIP.id)
        val autoState = SiftSceneSkip.tick(first.startMs - 1_200L, autoSettings, null)
        assertNotNull(autoState.pendingAutoSeekMs, "Expected early pendingAutoSeekMs 1.2s BEFORE startMs in AUTO_SKIP mode")
        assertNotNull(autoState.hiddenScene, "Expected protective dark shield during auto-skip seek transition")
        assertNotNull(autoState.skippedSummaryCard, "Expected skippedSummaryCard after auto-skip")
        assertNotNull(autoState.skippedSummaryCard.aiSummary, "Expected summary on skippedSummaryCard")
        println("[LIVE-SCENESKIP] early autoSkip target=${autoState.pendingAutoSeekMs}ms, summary=\"${autoState.skippedSummaryCard.aiSummary}\"")

        // 4. Flag / Edit / Delete round-trip
        val flagged = SiftSceneSkip.flagRange(
            startMs = 600_000L,
            endMs = 630_000L,
            category = SceneSkipCategory.NUDITY,
            note = "Test scene",
            shareToCommunity = false,
        )
        assertTrue(SiftSceneSkip.allSavedUserSegments()["tt0993846"]?.any { it.id == flagged.id } == true)
        assertTrue(SiftSceneSkip.updateUserSegment("tt0993846", flagged.id, 605_000L, 635_000L, SceneSkipCategory.INTIMATE, "Edited"))
        assertTrue(SiftSceneSkip.deleteUserSegment("tt0993846", flagged.id))
        assertTrue(SiftSceneSkip.allSavedUserSegments()["tt0993846"].isNullOrEmpty())
    }

    @Test
    fun liveSmartSearchZeroKeyEndToEnd() = runBlocking {
        // Test real live zero-key Smart Search for anime, horror, foreign film, Wolf of Wall Street, Hunter x Hunter!
        val animeSections = SiftSmartSearch.fetchSmartSections("anime")
        val animeItems = animeSections.flatMap { it.items }
        println("[LIVE-SEARCH] 'anime' -> ${animeItems.size} items: ${animeItems.take(5).map { it.name }}")
        assertTrue(animeItems.size >= 10, "Expected >=10 real anime titles for 'anime', got ${animeItems.size}")
        assertTrue(animeItems.take(5).none { it.name.lowercase().startsWith("anime") }, "Top anime results should NOT be literal 'Anime...' titles")

        val horrorSections = SiftSmartSearch.fetchSmartSections("horror")
        val horrorItems = horrorSections.flatMap { it.items }
        println("[LIVE-SEARCH] 'horror' -> ${horrorItems.size} items: ${horrorItems.take(5).map { it.name }}")
        assertTrue(horrorItems.size >= 10, "Expected >=10 real horror titles for 'horror', got ${horrorItems.size}")

        val foreignSections = SiftSmartSearch.fetchSmartSections("foreign film")
        val foreignItems = foreignSections.flatMap { it.items }
        println("[LIVE-SEARCH] 'foreign film' -> ${foreignItems.size} items: ${foreignItems.take(8).map { it.name }}")
        assertTrue(foreignItems.size >= 10, "Expected >=10 real foreign films for 'foreign film', got ${foreignItems.size}")

        val wolfSections = SiftSmartSearch.fetchSmartSections("wolf of wall street")
        val wolfBest = SiftSmartSearch.buildUnifiedBestMatchSection("wolf of wall street", emptyList(), wolfSections.flatMap { it.items })
        println("[LIVE-SEARCH] 'wolf of wall street' -> top=${wolfBest?.items?.take(3)?.map { "${it.name} (${it.id})" }}")
        assertNotNull(wolfBest, "Expected Best Match for 'wolf of wall street'")
        assertTrue(
            wolfBest.items.first().name.contains("Wolf of Wall Street", ignoreCase = true),
            "Expected 'The Wolf of Wall Street' #1, got ${wolfBest.items.first().name}",
        )

        val hxhSections = SiftSmartSearch.fetchSmartSections("hunter x hunter")
        val hxhBest = SiftSmartSearch.buildUnifiedBestMatchSection("hunter x hunter", emptyList(), hxhSections.flatMap { it.items })
        println("[LIVE-SEARCH] 'hunter x hunter' -> top=${hxhBest?.items?.take(3)?.map { "${it.name} (${it.id})" }}")
        assertNotNull(hxhBest, "Expected Best Match for 'hunter x hunter'")
        assertTrue(
            hxhBest.items.first().name.contains("Hunter", ignoreCase = true),
            "Expected 'Hunter x Hunter' #1, got ${hxhBest.items.first().name}",
        )
    }

    @Test
    fun liveNudeNetOnnxModelDownloadAndInference() {
        if (!testMkv.isFile) return
        val (server, port) = startRangeServer(testMkv)
        try {
            val ready = DesktopNudeNetScanner.ensureModelDownloaded()
            assertTrue(ready, "NudeNet 320n.onnx download/init failed")
            val jpeg = siftGrabSeekThumbnailJpeg("http://127.0.0.1:$port/video.mkv", emptyMap(), 2_000L)
            assertNotNull(jpeg, "Expected test frame JPEG")
            val t0 = System.currentTimeMillis()
            val det = DesktopNudeNetScanner.analyzeJpeg(jpeg)
            val dt = System.currentTimeMillis() - t0
            val t1 = System.currentTimeMillis()
            val det2 = DesktopNudeNetScanner.analyzeJpeg(jpeg)
            val dt2 = System.currentTimeMillis() - t1
            println("[LIVE-NUDENET] cold=${dt}ms warm=${dt2}ms explicit=${det.explicit} conf=${det.confidence} label=${det.topLabel}")
            assertTrue(!det.explicit && !det2.explicit, "Color-bar test frame should NOT false-positive as explicit nudity!")
            assertTrue(dt2 < 500L, "Expected fast warm PC ONNX inference (<500ms), took ${dt2}ms")
        } finally {
            DesktopFastFrameGrabber.release()
            server.stop(0)
        }
    }

    @Test
    fun liveLastUsedRealDuckStreamsAndSiftSubtitlePriority() {
        val wolfText = "4K DV / HDR\n▫ BluRay Remux · 90 GB\n▫ DTS-HD MA · DD 5.1\n▫ [TB] StremThru Torz\nThe.Wolf.of.Wall.Street.2013.PROPER.UHD.BluRay.2160p.DTS-HD.MA.5.1.DV.HEVC.REMUX-FraMeSToR.mkv"
        val wolfBinge = "aiostreamsfortheweebsstable.midnightignite.me|2160p|BluRay REMUX|FraMeSToR"
        val otherStream = StreamItem(
            name = "1080p WEB-DL",
            title = "The.Wolf.of.Wall.Street.2013.1080p.WEB-DL.x264.mkv",
            addonName = "Duck Streams (AIOStreams)",
            addonId = "duck",
            url = "https://example.com/1080p.mkv",
        )
        val wolfStream = StreamItem(
            name = "4K DV / HDR",
            description = "▫ BluRay Remux · 90 GB\n▫ DTS-HD MA · DD 5.1\n▫ [TB] StremThru Torz",
            addonName = "Duck Streams (AIOStreams)",
            addonId = "duck",
            url = "https://example.com/remux.mkv",
            behaviorHints = StreamBehaviorHints(
                filename = "The.Wolf.of.Wall.Street.2013.PROPER.UHD.BluRay.2160p.DTS-HD.MA.5.1.DV.HEVC.REMUX-FraMeSToR.mkv",
                bingeGroup = wolfBinge,
            ),
        )
        val showKey = LastUsedMatcher.showKey("tt0993846")
        SiftLastUsed.rememberSource(showKey, "Duck Streams (AIOStreams)", wolfText, wolfBinge)
        val ordered = SiftStreamOrdering.applyToUiState(
            uiState = StreamsUiState(
                groups = listOf(AddonStreamGroup(addonId = "duck", addonName = "Duck Streams (AIOStreams)", streams = listOf(otherStream, wolfStream))),
            ),
            showKey = showKey,
            wantedTitle = "The Wolf of Wall Street",
            wantedSeason = null,
            wantedEpisode = null,
            preferDubSources = true,
            rememberLastUsed = true,
        )
        val top = ordered.groups.first().streams.first()
        val hasLastUsed = top.badges.any { it.name.equals("LAST USED", ignoreCase = true) }
        println("[LIVE-LASTUSED] top=${top.behaviorHints.filename} badges=${top.badges.map { it.name }}")
        assertTrue(hasLastUsed, "Expected LAST USED badge on remembered Wolf of Wall Street Remux stream")
        assertEquals(wolfStream.url, top.url, "Expected remembered stream floated to #1")

        // Verify Sift addon subtitle detection
        val siftSub = AddonSubtitle(
            id = "sift-en-1",
            url = "https://sift-nuvio.vercel.app/sub/1.srt",
            language = "en",
            display = "English (Sift)",
            addonName = "Nuvio Sift",
        )
        val otherSub = AddonSubtitle(
            id = "os-en-1",
            url = "https://opensubtitles.example.com/1.srt",
            language = "en",
            display = "English",
            addonName = "OpenSubtitles",
        )
        assertTrue(siftSub.isSiftSubtitle(), "Expected Nuvio Sift addon subtitle to be recognized as Sift subtitle")
        assertTrue(!otherSub.isSiftSubtitle(), "Expected OpenSubtitles NOT to be recognized as Sift subtitle")
    }

    @Test
    fun liveLanTvSceneSyncPostEndpoint() = runBlocking {
        // Spin up a local mock HTTP server matching Android TV SiftCompanionServer POST /scenes
        var receivedBody = ""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/scenes") { ex ->
            receivedBody = ex.requestBody.bufferedReader().readText()
            val resp = """{"ok":true,"imported":1}""".toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
        server.start()
        try {
            SiftSceneSkip.clearAll()
            SiftSceneSkip.prepareForContent("tt0993846", fetchCommunity = false)
            SiftSceneSkip.addVisualDetection(
                startMs = 3_475_000L,
                endMs = 3_505_000L,
                confidence = 0.87f,
                category = SceneSkipCategory.NUDITY,
                note = "PC AI Visual Test",
            )
            val (hubCount, lanOk) = SiftSceneSkip.syncActiveScenesToHubAndLan(
                lanTvIp = "127.0.0.1:${server.address.port}",
                uploadToHub = false,
            )
            println("[LIVE-LANSYNC] hub=$hubCount lanOk=$lanOk receivedLen=${receivedBody.length}")
            assertTrue(lanOk, "Expected LAN TV POST /scenes to succeed")
            // addVisualDetection intentionally pads 6.0s early (3475000 -> 3469000) so skips trigger well BEFORE explicit frames!
            assertTrue(receivedBody.contains("tt0993846") && receivedBody.contains("3469000"), "Expected 6s early-padded scene payload sent to TV, got: $receivedBody")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun livePeopleSearchZeroKeyAndExactTitleMode() = runBlocking {
        val sections = SiftSmartSearch.fetchSmartSections("Leonardo DiCaprio")
        println("[LIVE-PEOPLE] 'Leonardo DiCaprio' -> sections=${sections.map { "${it.key}:${it.title}(${it.items.size})" }}")
        assertTrue(sections.isNotEmpty(), "Expected smart sections for Leonardo DiCaprio")
        assertTrue(
            SiftSmartSearch.isPersonCatalogSection(sections.first()),
            "Expected People Search filmography FIRST for 'Leonardo DiCaprio', got ${sections.first().key}",
        )
        val personItems = sections.first().items
        println("[LIVE-PEOPLE] top credits: ${personItems.take(6).map { "${it.name} (${it.releaseInfo})" }}")
        assertTrue(personItems.size >= 5, "Expected >=5 real filmography credits for Leonardo DiCaprio, got ${personItems.size}")

        val exact = SiftSmartSearch.filterExactTitleSections("wolf of wall street", SiftSmartSearch.fetchSmartSections("wolf of wall street"))
        println("[LIVE-EXACT] 'wolf of wall street' -> ${exact.firstOrNull()?.items?.take(3)?.map { it.name }}")
        assertTrue(exact.isNotEmpty() && exact.first().items.all { it.name.contains("wolf of wall street", ignoreCase = true) })
    }

    @Test
    fun liveAnimeArcsSelectableSeasons() {
        val narutoEps = (1..220).map { ep ->
            MetaVideo(id = "tt0409591:1:$ep", title = "Episode $ep", season = 1, episode = ep)
        }
        val narutoMeta = MetaDetails(
            id = "tt0409591",
            type = "series",
            name = "Naruto",
            genres = listOf("Animation", "Anime"),
            videos = narutoEps,
        )
        val (grouped, labels) = narutoMeta.groupedEpisodesWithLabelsForDisplay()
        println("[LIVE-ARCS] Naruto -> ${labels.values}")
        assertEquals(6, grouped.size, "Expected 6 Naruto story arcs")
        assertTrue(labels.values.any { it.contains("Land of Waves (1–19)") })
        assertTrue(labels.values.any { it.contains("Chunin Exams (20–67)") })
        // Episode 42 must land in Chunin Exams!
        val ep42Arc = SiftAnimeArcs.findArcKeyForEpisode(grouped, 1, 42)
        assertTrue(labels[ep42Arc]?.contains("Chunin Exams") == true, "Expected ep 42 in Chunin Exams, got ${labels[ep42Arc]}")

        val hxhEps = (1..148).map { ep ->
            MetaVideo(id = "kitsu:6448:$ep", title = "Episode $ep", season = 1, episode = ep)
        }
        val hxhMeta = MetaDetails(id = "kitsu:6448", type = "series", name = "Hunter x Hunter", videos = hxhEps)
        val (hxhGrouped, hxhLabels) = hxhMeta.groupedEpisodesWithLabelsForDisplay()
        println("[LIVE-ARCS] HxH -> ${hxhLabels.values}")
        assertEquals(7, hxhGrouped.size, "Expected 7 Hunter x Hunter arcs")
        assertTrue(hxhLabels.values.any { it.contains("Chimera Ant (76–136)") })
    }

    @Test
    fun liveNarutoRealForeignReleasesSunkUnderQualitySort() {
        val russianZr = StreamItem(
            name = "FHD",
            description = "BluRay Remux · 6 GB · DTS-HD MA 2.0",
            addonName = "Duck Streams (AIOStreams)",
            addonId = "duck",
            url = "https://example.com/zr.mkv",
            behaviorHints = StreamBehaviorHints(filename = "Naruto S01E01 2002 1080i Bluray REMUX AVC DTS HD MA 2.0 Dual Audio -ZR-.mkv"),
        )
        val italianUbi = StreamItem(
            name = "FHD",
            description = "BluRay · 1 GB · FLAC 2.0",
            addonName = "Duck Streams (AIOStreams)",
            addonId = "duck",
            url = "https://example.com/ita.mkv",
            behaviorHints = StreamBehaviorHints(filename = "Naruto.1x01.Arriva.Naruto.ITA.JPN.Repack.2.1080p.BDRip.FLAC.x264-UBi.mkv"),
        )
        val frenchOtosan = StreamItem(
            name = "FHD",
            description = "BluRay · 2 GB · DD 2.0",
            addonName = "Duck Streams (AIOStreams)",
            addonId = "duck",
            url = "https://example.com/fr.mkv",
            behaviorHints = StreamBehaviorHints(filename = "Naruto 001 REMASTERED (BDRip 1080p x264 AC3 Multi) - Otosan 88.mkv"),
        )
        val englishJySzE = StreamItem(
            name = "480p",
            description = "DVD Rip · 1 GB · FLAC 2.0 · SeaDex",
            addonName = "Duck Streams (AIOStreams)",
            addonId = "duck",
            url = "https://example.com/jysze.mkv",
            behaviorHints = StreamBehaviorHints(filename = "Naruto.001.v4.480p.DVD.Dual-Audio.FLAC2.0.Hi10P.x264-JySzE.mkv"),
        )
        val ui = StreamsUiState(
            groups = listOf(
                AddonStreamGroup("duck", "Duck Streams (AIOStreams)", listOf(russianZr, italianUbi, frenchOtosan, englishJySzE)),
            ),
        )
        val qualitySorted = SiftStreamOrdering.applyToUiState(
            uiState = ui,
            showKey = "tt0409591",
            wantedTitle = "Naruto",
            wantedSeason = 1,
            wantedEpisode = 1,
            preferDubSources = true,
            rememberLastUsed = false,
            sortMode = SiftStreamSort.QUALITY,
        )
        val first = qualitySorted.groups.first().streams.first()
        println("[LIVE-NARUTO-SORT] #1 under Quality = ${first.behaviorHints.filename}")
        assertEquals(englishJySzE.url, first.url, "Expected English Dual-Audio JySzE #1 above Russian/Italian/French 1080p releases!")

        val englishOnlyFiltered = SiftStreamOrdering.applyToUiState(
            uiState = ui,
            showKey = "tt0409591",
            wantedTitle = "Naruto",
            wantedSeason = 1,
            wantedEpisode = 1,
            preferDubSources = true,
            rememberLastUsed = false,
            sortMode = SiftStreamSort.QUALITY,
            selectedBadges = setOf("english audio"),
        )
        val remaining = englishOnlyFiltered.groups.first().streams
        println("[LIVE-NARUTO-EN] English Audio filter kept ${remaining.size}: ${remaining.map { it.behaviorHints.filename }}")
        assertEquals(1, remaining.size, "Expected English Audio filter to reject -ZR-, ITA.JPN, and Otosan 88!")
        assertEquals(englishJySzE.url, remaining.first().url)
    }

    @Test
    fun liveSceneSkipCoalescesNearbySkipsIntoOneContinuousSkip() {
        SiftSceneSkip.clearAll()
        SiftSceneSkip.prepareForContent("tt_coalesce_test", fetchCommunity = false)
        SiftSceneSkip.addVisualDetection(startMs = 600_000L, endMs = 615_000L, confidence = 0.72f, note = "Hit 1")
        SiftSceneSkip.addVisualDetection(startMs = 660_000L, endMs = 685_000L, confidence = 0.81f, note = "Hit 2")
        val merged = SiftSceneSkip.activeSegmentsSnapshot()
        println("[LIVE-COALESCE] 2 hits 45s apart -> ${merged.size} segment(s): $merged")
        assertEquals(1, merged.size, "Expected 2 visual hits 45s apart (one scene) to coalesce into ONE continuous skip")
        assertEquals(594_000L, merged.first().startMs, "Expected 6s early start pad (600s -> 594s)")
        assertEquals(690_000L, merged.first().endMs, "Expected 5s tail pad (685s -> 690s)")
    }

    @Test
    fun liveStoryboardPreloadProvidesZeroMsLookup() = runBlocking {
        if (!testMkv.isFile) return@runBlocking
        val (server, port) = startRangeServer(testMkv)
        try {
            val url = "http://127.0.0.1:$port/video.mkv"
            DesktopFastFrameGrabber.startStoryboardPreload(url, emptyMap()) { 18_000L }
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline && SiftStoryboardCache.countForUrl(url) < 4) {
                delay(150L)
            }
            val count = SiftStoryboardCache.countForUrl(url)
            val t0 = System.nanoTime()
            val hit = SiftStoryboardCache.nearest(url, 9L, maxDeltaSec = 10L)
            val elapsedUs = (System.nanoTime() - t0) / 1_000L
            println("[LIVE-STORYBOARD] preloaded=$count frames, lookup@9s=${elapsedUs}us hit=${hit != null}")
            assertTrue(count >= 4, "Expected >=4 storyboard frames preloaded, got $count")
            assertNotNull(hit, "Expected instant 0ms storyboard hit near 9s")
        } finally {
            DesktopFastFrameGrabber.release()
            server.stop(0)
        }
    }

    @Test
    fun liveRealWolfOfWallStreetMargotRobbieNudeNetAndThumbnails() = runBlocking {
        // Locally inspect Profile Spin's configured AIOStreams addon (never prints URLs/tokens!)
        // to test REAL Wolf of Wall Street (tt0993846) Margot Robbie scene 57:30..58:45!
        val roaming = File(System.getenv("USERPROFILE") ?: return@runBlocking, "AppData\\Roaming")
        val appData = listOf("Nuvio Sift", "Nuvio").map { File(roaming, "$it\\nuvio_addons.properties") }
            .firstOrNull { it.isFile } ?: File(roaming, "Nuvio Sift\\nuvio_addons.properties")
        if (!appData.isFile) return@runBlocking
        val line = appData.readLines().firstOrNull { it.startsWith("installed_addon_urls_1=") } ?: return@runBlocking
        val rawJson = line.substringAfter('=').replace("\\:", ":").replace("\\=", "=").replace("\\\"", "\"")
        val urls = Regex("\"([^\"]+)\"").findAll(rawJson).map { it.groupValues[1] }.toList()
        val aioManifest = urls.firstOrNull { it.contains("aiostreams", ignoreCase = true) } ?: return@runBlocking
        val base = aioManifest.replace(Regex("/manifest\\.json.*$"), "")
        val streamJson = runCatching {
            val conn = (java.net.URL("$base/stream/movie/tt0993846.json").openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 12_000
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull() ?: return@runBlocking
        // Pick a fast 1080p stream (around 2-15 GB) so remote probing completes quickly in CI/local test!
        val root = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.parseToJsonElement(streamJson)
        val streams = (root as? kotlinx.serialization.json.JsonObject)?.get("streams") as? kotlinx.serialization.json.JsonArray ?: return@runBlocking
        val picked = streams.firstOrNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@firstOrNull false
            val u = (obj["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            val desc = (obj["description"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            u.startsWith("http") && (desc.contains("1080") || desc.contains("GB")) && !desc.contains("90 GB")
        } ?: streams.firstOrNull { el ->
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return@firstOrNull false
            (obj["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty().startsWith("http")
        } ?: return@runBlocking
        val streamUrl = ((picked as kotlinx.serialization.json.JsonObject)["url"] as kotlinx.serialization.json.JsonPrimitive).content
        val streamName = ((picked)["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.replace('\n', ' ').orEmpty()
        println("[LIVE-WOLF-REAL] Probing real Wolf of Wall Street stream ($streamName) across 57:30..58:45...")

        try {
            SiftSceneSkip.clearAll()
            SiftSceneSkip.prepareForContent("tt0993846", fetchCommunity = false)
            var explicitHits = 0
            var leadInHits = 0
            var grabSuccesses = 0
            var totalGrabMs = 0L
            var totalInferMs = 0L
            // Probe 57:20 (3440s) .. 59:15 (3555s) in 3s steps using fast keyframe grabber + NudeNet 640m!
            val totalProbes = ((3555L - 3440L) / 3L + 1L).toInt()
            for (sec in 3440L..3555L step 3L) {
                val t0 = System.currentTimeMillis()
                val jpg = DesktopFastFrameGrabber.grabJpeg(streamUrl, emptyMap(), sec * 1_000L, scale = "640:-2", timeoutMs = 4_000L)
                val dt = System.currentTimeMillis() - t0
                if (jpg != null) {
                    grabSuccesses++
                    totalGrabMs += dt
                    val ti0 = System.currentTimeMillis()
                    val det = DesktopNudeNetScanner.analyzeJpeg(jpg)
                    val inferMs = System.currentTimeMillis() - ti0
                    totalInferMs += inferMs
                    if (det.explicit || det.leadIn) {
                        val clock = SiftSceneSkip.formatClock(sec * 1_000L)
                        println("[LIVE-WOLF-REAL] @$clock (grab=${dt}ms infer=${inferMs}ms): explicit=${det.explicit} (${det.topLabel} ${(det.confidence * 100).toInt()}%) leadIn=${det.leadIn} (${det.topLeadInLabel} ${(det.leadInConfidence * 100).toInt()}%)")
                    }
                    if (det.explicit) {
                        explicitHits++
                        SiftSceneSkip.addVisualDetection(
                            startMs = sec * 1_000L,
                            endMs = (sec + 3L) * 1_000L,
                            confidence = det.confidence,
                            category = det.category,
                            note = "PC AI (${det.topLabel} ${(det.confidence * 100).toInt()}%)",
                        )
                    } else if (det.leadIn) {
                        leadInHits++
                    }
                }
            }
            val avgGrabMs = if (grabSuccesses > 0) totalGrabMs / grabSuccesses else -1L
            val avgInferMs = if (grabSuccesses > 0) totalInferMs / grabSuccesses else -1L
            val segs = SiftSceneSkip.activeSegmentsSnapshot()
            println("[LIVE-WOLF-REAL] SUMMARY: model=${DesktopNudeNetScanner.modelFile().name} grabbed=$grabSuccesses/$totalProbes avgGrab=${avgGrabMs}ms avgInfer=${avgInferMs}ms explicitHits=$explicitHits leadInHits=$leadInHits mergedSegments=${segs.map { "${SiftSceneSkip.formatClock(it.startMs)}-${SiftSceneSkip.formatClock(it.endMs)} (${it.note})" }}")
            assertTrue(grabSuccesses >= 15, "Expected real remote Wolf of Wall Street frames to grab cleanly, got $grabSuccesses/$totalProbes")
            assertTrue(explicitHits >= 1, "Expected NudeNet 640m to detect Margot Robbie nude scene in Wolf of Wall Street (57:20-59:15), got explicitHits=$explicitHits")
            assertEquals(1, segs.size, "Expected all detections in 57:20-59:15 to coalesce into ONE continuous skip, got ${segs.size}")
        } finally {
            DesktopFastFrameGrabber.release()
        }
    }

    @Test
    fun liveSmartSearchGenreForeignAndTitleIntent() {
        val anime = SiftSmartSearch.parseSmartQuery("anime")
        assertTrue(anime.isStructuredDiscovery, "Expected 'anime' to be pure structured discovery")
        assertTrue(anime.filter.animeOnly, "Expected animeOnly=true")
        assertEquals("", anime.residualTitleTerms, "Expected empty residual title terms for 'anime'")

        val horror = SiftSmartSearch.parseSmartQuery("horror")
        assertTrue(horror.isStructuredDiscovery, "Expected 'horror' to be pure structured discovery")
        assertEquals("horror", horror.filter.genreKey)
        assertEquals("", horror.residualTitleTerms)

        val foreign = SiftSmartSearch.parseSmartQuery("foreign film")
        assertTrue(foreign.isStructuredDiscovery, "Expected 'foreign film' to be pure structured discovery")
        assertEquals("foreign", foreign.filter.language)
        assertEquals("movie", foreign.filter.mediaType)

        val wolf = SiftSmartSearch.parseSmartQuery("wolf of wall street")
        assertTrue(!wolf.isStructuredDiscovery, "Expected title search for 'wolf of wall street'")
        assertTrue(wolf.residualTitleTerms.contains("wolf", ignoreCase = true))
    }

    @Test
    fun liveSceneSkipDisabledOnAnimeAndDefaultSortMaxQualityAndEpisodeCountLabel() {
        val defaults = SiftSettingsSnapshot()
        assertTrue(!defaults.preferDubSources, "Default preferDubSources must be false so max quality/size sorts first")
        assertTrue(defaults.sceneSkipDisableOnAnime, "Scene skipping must be disabled on anime by default")
        assertTrue(!defaults.sceneSkipSubtitleClues, "Subtitle SDH clues must be off by default to prevent false positives")
        assertTrue(!defaults.effectiveSceneSkip(isAnime = true), "effectiveSceneSkip must be false on anime by default")
        assertTrue(defaults.effectiveSceneSkip(isAnime = false), "effectiveSceneSkip must be true on live-action movies/TV")

        SiftSceneSkip.clearAll()
        SiftSceneSkip.prepareForContent("kitsu:11:65", fetchCommunity = false)
        SiftSceneSkip.addVisualDetection(startMs = 100_000L, endMs = 120_000L, confidence = 0.85f, note = "Test")
        val animeTick = SiftSceneSkip.tick(posMs = 105_000L, settings = defaults, isAnime = true)
        assertTrue(!animeTick.enabled, "SceneSkip tick must stay disabled on anime when sceneSkipDisableOnAnime=true")
        assertEquals(null, animeTick.pendingAutoSeekMs)

        // Default sort (preferDubSources=false): 1080p high-bitrate English/neutral beats 480p Dual Audio!
        val big1080 = com.nuvio.app.features.streams.StreamItem(
            name = "1080p BluRay",
            title = "Show.S01E01.1080p.BluRay.REMUX.12.4GB.mkv",
            addonName = "TorBox",
            addonId = "tb",
            url = "https://example.com/big.mkv",
        )
        val small480Dual = com.nuvio.app.features.streams.StreamItem(
            name = "480p DVD",
            title = "Show.S01E01.480p.DVD.Dual-Audio.1.1GB.mkv",
            addonName = "TorBox",
            addonId = "tb",
            url = "https://example.com/dual.mkv",
        )
        val ordered = SiftStreamOrdering.applyToUiState(
            uiState = com.nuvio.app.features.streams.StreamsUiState(
                groups = listOf(com.nuvio.app.features.streams.AddonStreamGroup("t", "TorBox", listOf(small480Dual, big1080))),
            ),
            showKey = null,
            wantedTitle = "Show",
            wantedSeason = 1,
            wantedEpisode = 1,
            preferDubSources = defaults.preferDubSources,
            rememberLastUsed = false,
            sortMode = SiftStreamSort.DEFAULT,
        ).groups.first().streams
        assertEquals(big1080.url, ordered.first().url, "Default sort must put highest quality/size stream at #1")

        // Season count label includes total episodes next to seasons
        val multiSeasonMeta = com.nuvio.app.features.details.MetaDetails(
            id = "tt5626028",
            type = "series",
            name = "My Hero Academia",
            videos = (1..7).flatMap { s ->
                (1..25).map { e ->
                    com.nuvio.app.features.details.MetaVideo(id = "tt5626028:$s:$e", title = "Ep $e", season = s, episode = e)
                }
            },
        )
        val label = com.nuvio.app.features.details.components.desktopSeasonCountLabel(multiSeasonMeta)
        assertEquals("7 Seasons · 175 Episodes", label)
    }
}
