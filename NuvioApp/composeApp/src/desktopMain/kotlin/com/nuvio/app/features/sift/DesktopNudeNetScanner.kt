package com.nuvio.app.features.sift

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import co.touchlab.kermit.Logger
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.player.desktop.NativePlayerBridge
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.min

/**
 * High-accuracy Desktop PC Neural Nudity Detector powered by **NudeNet v3 YOLOv8m (`640m.onnx`, 103 MB)**
 * (with automatic fallback to `320n.onnx`) running natively on ONNX Runtime (`com.microsoft.onnxruntime:onnxruntime`).
 *
 * Unlike skin-color heuristics, NudeNet explicitly classifies all 18 anatomical classes (ignoring faces,
 * arms, hands, feet, shirtless men, and clothed beaches) with high recall even on wide-angle movie shots.
 *
 * Supports:
 * 1. **Automatic Live Look-Ahead Scanning** during Desktop playback (scans 4 s – 210 s ahead of
 *    the playhead on a dedicated warm libmpv instance so skips trigger BEFORE explicit frames appear).
 * 2. **Full-Title Background Pre-Scan** across the entire movie/episode, feeding all detected
 *    timestamps into [SiftSceneSkip] ready to sync to iPhone & Android TV.
 */
internal object DesktopNudeNetScanner {
    private val log = Logger.withTag("SiftNudeNet")

    private const val MODEL_640_MIN_BYTES = 40_000_000L
    private const val MODEL_320_MIN_BYTES = 8_000_000L
    private val MODEL_640_URLS = listOf(
        "https://huggingface.co/zhangsongbo365/nudenet_onnx/resolve/main/640m.onnx",
        "https://huggingface.co/spaces/xxparthparekhxx/NudeNet-FastAPI/resolve/main/640m.onnx",
    )
    private val MODEL_320_URLS = listOf(
        "https://huggingface.co/zhangsongbo365/nudenet_onnx/resolve/main/320n.onnx",
        "https://huggingface.co/deepghs/nudenet_onnx/resolve/main/320n.onnx",
    )

    // The mirrors above are unofficial, so a download is kept only if its SHA-256 matches a known
    // copy of the official notAI-tech/NudeNet v3.4 weights: the original file (ONNX IR version 10)
    // or the same file with its IR version lowered to 9, which is what the first mirror serves.
    private val MODEL_640_SHA256 = setOf(
        "04fe3d77980780c1f8297dc6d7f942fd5b3abe6942a188f742a85241e4f634eb",
        "5fd488c39acfb268efb4a92bce4fbc95967c059bd7ee1c01026fcaf81aec5c9e",
    )
    private val MODEL_320_SHA256 = setOf(
        "c15d8273adad2d0a92f014cc69ab2d6c311a06777a55545f2c4eb46f51911f0f",
        "776773dd37d99aa2ffe63bec9f92a835d82f3e40d627ffb47d9c3455aec600aa",
    )

    private fun sha256Hex(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    // Exact official notAI-tech/NudeNet v3 18-class YOLOv8 label order (rows 4..21 of output tensor):
    //  0: FEMALE_GENITALIA_COVERED   6: ANUS_EXPOSED          12: FACE_MALE
    //  1: FACE_FEMALE                7: FEET_EXPOSED          13: BELLY_EXPOSED
    //  2: BUTTOCKS_EXPOSED           8: BELLY_COVERED         14: MALE_GENITALIA_EXPOSED
    //  3: FEMALE_BREAST_EXPOSED      9: FEET_COVERED          15: ANUS_COVERED
    //  4: FEMALE_GENITALIA_EXPOSED  10: ARMPITS_COVERED       16: FEMALE_BREAST_COVERED
    //  5: MALE_BREAST_EXPOSED       11: ARMPITS_EXPOSED       17: BUTTOCKS_COVERED
    private val CLASS_NAMES: Array<String> = arrayOf(
        "FEMALE_GENITALIA_COVERED",
        "FACE_FEMALE",
        "BUTTOCKS_EXPOSED",
        "FEMALE_BREAST_EXPOSED",
        "FEMALE_GENITALIA_EXPOSED",
        "MALE_BREAST_EXPOSED",
        "ANUS_EXPOSED",
        "FEET_EXPOSED",
        "BELLY_COVERED",
        "FEET_COVERED",
        "ARMPITS_COVERED",
        "ARMPITS_EXPOSED",
        "FACE_MALE",
        "BELLY_EXPOSED",
        "MALE_GENITALIA_EXPOSED",
        "ANUS_COVERED",
        "FEMALE_BREAST_COVERED",
        "BUTTOCKS_COVERED",
    )

    // High-precision explicit thresholds (eliminates clothed-skin/shadow/hand false positives!)
    // paired with multi-frame confirmation (>=2 frames OR >=0.72f peak) and full-scene burst tracing.
    // Lead-in classes ONLY pull confirmed explicit scene starts earlier — never trigger on their own!
    private val EXPLICIT_CLASS_THRESHOLDS: Map<Int, Pair<String, Float>> = mapOf(
        2 to ("BUTTOCKS_EXPOSED" to 0.50f),
        3 to ("FEMALE_BREAST_EXPOSED" to 0.42f),
        4 to ("FEMALE_GENITALIA_EXPOSED" to 0.42f),
        6 to ("ANUS_EXPOSED" to 0.45f),
        14 to ("MALE_GENITALIA_EXPOSED" to 0.45f),
    )

    private val LEAD_IN_CLASS_THRESHOLDS: Map<Int, Pair<String, Float>> = mapOf(
        0 to ("FEMALE_GENITALIA_COVERED" to 0.36f),
        13 to ("BELLY_EXPOSED" to 0.46f),
        15 to ("ANUS_COVERED" to 0.40f),
        16 to ("FEMALE_BREAST_COVERED" to 0.36f),
        17 to ("BUTTOCKS_COVERED" to 0.40f),
    )

    private const val SINGLE_FRAME_HIGH_CONF = 0.72f
    private const val CLEAN_TAIL_BREAK_SECS = 45L
    private const val MAX_SCENE_TRACE_SECS = 360L
    private const val BACKWARD_REFINE_SECS = 24L

    data class FrameDetection(
        val explicit: Boolean,
        val confidence: Float,
        val topLabel: String?,
        val category: SceneSkipCategory,
        val leadIn: Boolean = false,
        val leadInConfidence: Float = 0f,
        val topLeadInLabel: String? = null,
    )

    @Suppress("FunctionName")
    private interface ScanLibMpv : Library {
        fun mpv_create(): Pointer?
        fun mpv_initialize(ctx: Pointer): Int
        fun mpv_set_option_string(ctx: Pointer, name: String, data: String): Int
        fun mpv_command(ctx: Pointer, args: Array<String?>): Int
        fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer
        fun mpv_terminate_destroy(ctx: Pointer)
    }

    private val scanMpv: ScanLibMpv? by lazy {
        runCatching {
            NativePlayerBridge.ensureLoaded()
            val dir = NativePlayerBridge.nativeLibraryDirectory
            val candidates = when (DesktopHostOs.current) {
                DesktopHostOs.WINDOWS -> listOfNotNull(dir?.resolve("libmpv-2.dll")?.absolutePath, "libmpv-2.dll")
                DesktopHostOs.MACOS -> listOfNotNull(dir?.resolve("libmpv.2.dylib")?.absolutePath, "libmpv.2.dylib")
                DesktopHostOs.LINUX -> listOf("libmpv.so.2", "libmpv.so")
                DesktopHostOs.UNKNOWN -> emptyList()
            }
            candidates.firstNotNullOfOrNull { path ->
                runCatching {
                    Native.load(path, ScanLibMpv::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"))
                }.getOrNull()
            }
        }.getOrNull()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ortLock = Any()
    private var ortEnv: OrtEnvironment? = null
    private var ortSession: OrtSession? = null
    private var inputName: String = "images"
    private var activeInputSize: Int = 640

    private var lookAheadJob: Job? = null
    private var fullScanJob: Job? = null

    fun model640File(): File = DesktopStorage.rootDir.resolve("sift/nudenet/640m.onnx").toFile()
    fun model320File(): File = DesktopStorage.rootDir.resolve("sift/nudenet/320n.onnx").toFile()

    fun modelFile(): File {
        val m640 = model640File()
        return if (m640.isFile && m640.length() > MODEL_640_MIN_BYTES) m640 else model320File()
    }

    fun isModelReady(): Boolean {
        val m640 = model640File()
        if (m640.isFile && m640.length() > MODEL_640_MIN_BYTES) return true
        val m320 = model320File()
        return m320.isFile && m320.length() > MODEL_320_MIN_BYTES
    }

    private fun downloadModelFile(
        urls: List<String>,
        target: File,
        minBytes: Long,
        allowedSha256: Set<String>,
        label: String,
    ): Boolean {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.part")
        for (rawUrl in urls) {
            SiftSceneSkip.updateVisualScanStatus("Downloading PC AI nudity model ($label)…", active = true)
            val ok = runCatching {
                var loc = URL(rawUrl)
                var redirects = 0
                var conn: HttpURLConnection
                while (true) {
                    conn = (loc.openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 15_000
                        readTimeout = 90_000
                    }
                    if (conn.responseCode !in 300..399) break
                    if (++redirects > 6) error("too many redirects")
                    val next = conn.getHeaderField("Location") ?: error("missing redirect")
                    conn.disconnect()
                    loc = URL(loc, next)
                }
                if (conn.responseCode !in 200..299) {
                    conn.disconnect()
                    return@runCatching false
                }
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { out ->
                        input.copyTo(out, 64 * 1024)
                    }
                }
                conn.disconnect()
                if (tmp.length() <= minBytes) return@runCatching false
                val hash = sha256Hex(tmp)
                if (hash !in allowedSha256) {
                    log.w { "NudeNet ${target.name} from $rawUrl has an unknown SHA-256 ($hash); discarded" }
                    SiftDiagnostics.record("NudeNet", "${target.name} download rejected: checksum mismatch")
                    return@runCatching false
                }
                true
            }.getOrDefault(false)
            if (ok) {
                if (target.exists()) target.delete()
                if (tmp.renameTo(target)) {
                    log.i { "NudeNet ${target.name} downloaded (${target.length()} bytes)" }
                    SiftDiagnostics.record("NudeNet", "${target.name} ready (${target.length() / 1_048_576} MB)")
                    return true
                }
            }
            tmp.delete()
        }
        return false
    }

    fun ensureModelDownloaded(): Boolean {
        val m640 = model640File()
        if (m640.isFile && m640.length() > MODEL_640_MIN_BYTES) return true
        if (downloadModelFile(MODEL_640_URLS, m640, MODEL_640_MIN_BYTES, MODEL_640_SHA256, "640m high-accuracy")) return true
        val m320 = model320File()
        if (m320.isFile && m320.length() > MODEL_320_MIN_BYTES) return true
        if (downloadModelFile(MODEL_320_URLS, m320, MODEL_320_MIN_BYTES, MODEL_320_SHA256, "320n fallback")) return true
        SiftSceneSkip.updateVisualScanStatus("PC AI model download failed", active = false)
        return false
    }

    private fun ensureSession(): OrtSession? = synchronized(ortLock) {
        ortSession?.let { return it }
        if (!ensureModelDownloaded()) return null
        return runCatching {
            // CRITICAL: Load sherpa-onnx's newer bundled onnxruntime.dll (1.28.x) FIRST and disable
            // redundant auto-loads so Windows binds BOTH sherpa-onnx-jni.dll and onnxruntime4j_jni.dll
            // to the newer backwards-compatible onnxruntime.dll (preventing ABI clash crashes!).
            runCatching {
                com.k2fsa.sherpa.onnx.LibraryUtils.load()
                com.k2fsa.sherpa.onnx.LibraryLoader.setAutoLoadEnabled(false)
            }
            val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads((Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 6))
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val chosen = modelFile()
            val session = env.createSession(chosen.absolutePath, opts)
            inputName = session.inputNames.firstOrNull() ?: "images"
            activeInputSize = if (chosen.name.startsWith("640")) 640 else 320
            ortSession = session
            log.i { "NudeNet ONNX session ready: ${chosen.name} (${activeInputSize}x${activeInputSize})" }
            session
        }.onFailure { err ->
            log.w(err) { "Failed to initialize NudeNet ONNX session" }
            SiftDiagnostics.record("NudeNet", "ONNX init failed: ${err.message}")
        }.getOrNull()
    }

    /** Runs NudeNet YOLOv8 inference on a single decoded JPEG frame. */
    fun analyzeJpeg(jpegBytes: ByteArray): FrameDetection {
        val img = runCatching { ImageIO.read(ByteArrayInputStream(jpegBytes)) }.getOrNull()
            ?: return FrameDetection(false, 0f, null, SceneSkipCategory.NUDITY)
        return analyzeImage(img)
    }

    fun analyzeImage(src: BufferedImage): FrameDetection {
        val session = ensureSession() ?: return FrameDetection(false, 0f, null, SceneSkipCategory.NUDITY)
        val env = ortEnv ?: return FrameDetection(false, 0f, null, SceneSkipCategory.NUDITY)
        val inputSize = activeInputSize

        // Letterbox resize to inputSize x inputSize RGB (640x640 for 640m.onnx, 320x320 for 320n.onnx)
        val canvas = BufferedImage(inputSize, inputSize, BufferedImage.TYPE_INT_RGB)
        val g = canvas.createGraphics()
        g.color = Color.BLACK
        g.fillRect(0, 0, inputSize, inputSize)
        val scale = min(inputSize.toFloat() / max(1, src.width), inputSize.toFloat() / max(1, src.height))
        val nw = max(1, (src.width * scale).toInt())
        val nh = max(1, (src.height * scale).toInt())
        val ox = (inputSize - nw) / 2
        val oy = (inputSize - nh) / 2
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(src, ox, oy, nw, nh, null)
        g.dispose()

        val planeSize = inputSize * inputSize
        val chw = FloatArray(3 * planeSize)
        val pixels = IntArray(planeSize)
        canvas.getRGB(0, 0, inputSize, inputSize, pixels, 0, inputSize)
        for (i in 0 until planeSize) {
            val rgb = pixels[i]
            chw[i] = ((rgb ushr 16) and 0xFF) / 255f
            chw[planeSize + i] = ((rgb ushr 8) and 0xFF) / 255f
            chw[2 * planeSize + i] = (rgb and 0xFF) / 255f
        }

        val shape = longArrayOf(1L, 3L, inputSize.toLong(), inputSize.toLong())
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), shape)
        return try {
            session.run(mapOf(inputName to tensor)).use { results ->
                val raw = results[0].value
                decodeYoloOutput(raw)
            }
        } catch (err: Throwable) {
            log.w(err) { "NudeNet inference failed" }
            FrameDetection(false, 0f, null, SceneSkipCategory.NUDITY)
        } finally {
            tensor.close()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun decodeYoloOutput(raw: Any?): FrameDetection {
        // NudeNet YOLOv8n output is typically float[1][22][2100] (channels-first: 4 box + 18 classes),
        // or transposed float[1][2100][22] on some exports — handle both safely.
        val batch = raw as? Array<Array<FloatArray>> ?: return FrameDetection(false, 0f, null, SceneSkipCategory.NUDITY)
        if (batch.isEmpty()) return FrameDetection(false, 0f, null, SceneSkipCategory.NUDITY)
        val matrix = batch[0]
        if (matrix.isEmpty() || matrix[0].isEmpty()) return FrameDetection(false, 0f, null, SceneSkipCategory.NUDITY)

        var bestConf = 0f
        var bestLabel: String? = null
        var bestClassId = -1
        var bestLeadInConf = 0f
        var bestLeadInLabel: String? = null

        val channelsFirst = matrix.size <= 32 && matrix[0].size > 32
        if (channelsFirst) {
            val numAnchors = matrix[0].size
            for ((classIdx, meta) in EXPLICIT_CLASS_THRESHOLDS) {
                val row = 4 + classIdx
                if (row >= matrix.size) continue
                val scores = matrix[row]
                val threshold = meta.second
                for (a in 0 until numAnchors) {
                    val s = scores[a]
                    if (s >= threshold && s > bestConf) {
                        bestConf = s
                        bestLabel = meta.first
                        bestClassId = classIdx
                    }
                }
            }
            for ((classIdx, meta) in LEAD_IN_CLASS_THRESHOLDS) {
                val row = 4 + classIdx
                if (row >= matrix.size) continue
                val scores = matrix[row]
                val threshold = meta.second
                for (a in 0 until numAnchors) {
                    val s = scores[a]
                    if (s >= threshold && s > bestLeadInConf) {
                        bestLeadInConf = s
                        bestLeadInLabel = meta.first
                    }
                }
            }
        } else {
            val cols = matrix[0].size
            for (a in matrix.indices) {
                val anchor = matrix[a]
                for ((classIdx, meta) in EXPLICIT_CLASS_THRESHOLDS) {
                    val col = 4 + classIdx
                    if (col >= cols) continue
                    val s = anchor[col]
                    if (s >= meta.second && s > bestConf) {
                        bestConf = s
                        bestLabel = meta.first
                        bestClassId = classIdx
                    }
                }
                for ((classIdx, meta) in LEAD_IN_CLASS_THRESHOLDS) {
                    val col = 4 + classIdx
                    if (col >= cols) continue
                    val s = anchor[col]
                    if (s >= meta.second && s > bestLeadInConf) {
                        bestLeadInConf = s
                        bestLeadInLabel = meta.first
                    }
                }
            }
        }

        val cat = if (bestClassId == 4 || bestClassId == 14 || bestClassId == 6) {
            SceneSkipCategory.SEX
        } else {
            SceneSkipCategory.NUDITY
        }
        return FrameDetection(
            explicit = bestLabel != null,
            confidence = bestConf,
            topLabel = bestLabel,
            category = cat,
            leadIn = bestLeadInConf > 0f,
            leadInConfidence = bestLeadInConf,
            topLeadInLabel = bestLeadInLabel,
        )
    }

    /** Starts continuous PC AI look-ahead scanning (15s..115s ahead of playback) for the active stream. */
    fun startLookAhead(
        sourceUrl: String,
        sourceHeaders: Map<String, String>,
        positionMsProvider: () -> Long,
        durationMsProvider: () -> Long,
    ) {
        stopLookAhead()
        if (!(sourceUrl.startsWith("http://", ignoreCase = true) ||
                sourceUrl.startsWith("https://", ignoreCase = true) ||
                sourceUrl.startsWith("file://", ignoreCase = true))
        ) return

        lookAheadJob = scope.launch {
            // Brief 1.5 s delay so playback starts smoothly, then scan fast keyframe probes far ahead!
            delay(1_500L)
            if (ensureSession() == null) return@launch
            val scannedBuckets = HashSet<Long>()
            val reader = DedicatedScanGrabber(sourceUrl, sourceHeaders)

            /**
             * Once an explicit frame is seen at [seedSec], immediately trace the COMPLETE scene:
             * 1. Probe backwards in 2 s steps (up to 24 s) to catch the exact start (including lead-in)
             *    BEFORE full exposure appears.
             * 2. Probe forwards in 3 s steps bridging all 1–45 s camera cuts / dead zones until 45 s
             *    of consecutive clean frames appear.
             * 3. Require confirmation (>=2 explicit hits OR peak >=0.72) so isolated single-frame
             *    glitches never false-skip, then publish the ENTIRE start..end interval ALL AT ONCE!
             */
            fun traceCompleteSceneFrom(seedSec: Long, seedDet: FrameDetection, maxSec: Long) {
                var sceneStartSec = seedSec
                var sceneEndSec = seedSec + 3L
                var hitCount = 1
                var peakConf = seedDet.confidence
                var peakCat = seedDet.category
                var peakLabel = seedDet.topLabel.orEmpty()

                // 1. Backwards boundary refinement (2 s steps up to 24 s back)
                var cleanBackStreak = 0
                var backSec = seedSec - 2L
                val minBack = max(0L, seedSec - BACKWARD_REFINE_SECS)
                while (backSec >= minBack && cleanBackStreak < 4 && isActive) {
                    scannedBuckets.add(backSec)
                    val jpg = reader.grab(backSec * 1_000L)
                    if (jpg != null) {
                        val d = analyzeJpeg(jpg)
                        if (d.explicit) {
                            sceneStartSec = backSec
                            hitCount++
                            if (d.confidence > peakConf) {
                                peakConf = d.confidence
                                peakCat = d.category
                                peakLabel = d.topLabel.orEmpty()
                            }
                            cleanBackStreak = 0
                        } else if (d.leadIn) {
                            sceneStartSec = backSec
                            cleanBackStreak = 0
                        } else {
                            cleanBackStreak++
                        }
                    } else {
                        cleanBackStreak++
                    }
                    backSec -= 2L
                }

                // 2. Forwards complete-scene trace (3 s steps, bridges all 1–45 s dead zones!)
                var lastExplicitSec = seedSec
                var fwdSec = seedSec + 3L
                val maxFwd = min(maxSec, seedSec + MAX_SCENE_TRACE_SECS)
                while (fwdSec <= maxFwd && (fwdSec - lastExplicitSec) <= CLEAN_TAIL_BREAK_SECS && isActive) {
                    scannedBuckets.add(fwdSec)
                    val jpg = reader.grab(fwdSec * 1_000L)
                    if (jpg != null) {
                        val d = analyzeJpeg(jpg)
                        if (d.explicit) {
                            lastExplicitSec = fwdSec
                            sceneEndSec = max(sceneEndSec, fwdSec + 3L)
                            hitCount++
                            if (d.confidence > peakConf) {
                                peakConf = d.confidence
                                peakCat = d.category
                                peakLabel = d.topLabel.orEmpty()
                            }
                        } else if (d.leadIn && (fwdSec - lastExplicitSec) <= 12L) {
                            sceneEndSec = max(sceneEndSec, fwdSec + 2L)
                        }
                    }
                    fwdSec += 3L
                }

                // 3. Confirmation gate: eliminate single-frame false positives!
                if (hitCount >= 2 || peakConf >= SINGLE_FRAME_HIGH_CONF) {
                    SiftSceneSkip.addVisualDetection(
                        startMs = sceneStartSec * 1_000L,
                        endMs = max(sceneEndSec * 1_000L, sceneStartSec * 1_000L + 6_000L),
                        confidence = peakConf,
                        category = peakCat,
                        note = "PC AI ($peakLabel ${(peakConf * 100).toInt()}%, $hitCount hits)",
                    )
                }
            }

            fun inspectSecond(sec: Long, maxSec: Long) {
                val jpg = reader.grab(sec * 1_000L) ?: return
                val det = analyzeJpeg(jpg)
                if (det.explicit) {
                    traceCompleteSceneFrom(sec, det, maxSec)
                }
            }

            try {
                SiftSceneSkip.updateVisualScanStatus("PC AI visual look-ahead active (640m)", active = true)
                while (isActive) {
                    if (fullScanJob?.isActive == true) {
                        delay(1_000L)
                        continue
                    }
                    val posMs = positionMsProvider()
                    val durMs = durationMsProvider()
                    if (durMs <= 0L) {
                        delay(800L)
                        continue
                    }
                    val maxSec = (durMs - 2_000L) / 1_000L

                    // Priority 0: If a community/subtitle segment exists in the next 3 min, trace around it
                    // first so short community flags automatically expand to the full scene BEFORE arrival!
                    val upcomingKnown = SiftSceneSkip.activeSegmentsSnapshot()
                        .firstOrNull { seg ->
                            seg.source != SceneSkipSource.VISUAL.id &&
                                seg.startMs > posMs &&
                                seg.startMs <= posMs + 180_000L
                        }
                    if (upcomingKnown != null) {
                        val probeSec = ((upcomingKnown.startMs / 1_000L) + 2L).coerceIn(0L, maxSec)
                        if (scannedBuckets.add(probeSec)) {
                            inspectSecond(probeSec, maxSec)
                        }
                    }

                    // Priority 1: immediate 6 s .. 90 s ahead in 3 s steps so complete scenes are traced BEFORE arrival!
                    val nearFrom = ((posMs + 6_000L) / 3_000L) * 3L
                    val nearTo = min(maxSec, (posMs + 90_000L) / 1_000L)
                    var scannedAny = false
                    var sec = nearFrom
                    while (sec <= nearTo && isActive) {
                        if (kotlin.math.abs(positionMsProvider() - posMs) > 12_000L) break
                        if (scannedBuckets.add(sec)) {
                            scannedAny = true
                            inspectSecond(sec, maxSec)
                        }
                        sec += 3L
                    }
                    // Priority 2: extended 93 s .. 240 s ahead in 4 s steps.
                    val farFrom = ((posMs + 93_000L) / 4_000L) * 4L
                    val farTo = min(maxSec, (posMs + 240_000L) / 1_000L)
                    var fSec = farFrom
                    while (fSec <= farTo && isActive) {
                        if (kotlin.math.abs(positionMsProvider() - posMs) > 12_000L) break
                        if (scannedBuckets.add(fSec)) {
                            scannedAny = true
                            inspectSecond(fSec, maxSec)
                        }
                        fSec += 4L
                    }
                    delay(if (scannedAny) 350L else 1_200L)
                }
            } finally {
                reader.close()
                if (fullScanJob?.isActive != true) {
                    SiftSceneSkip.updateVisualScanStatus("", active = false)
                }
            }
        }
    }

    /** Full-title PC pre-scan (1 frame every 3 s across entire movie/episode) for high-accuracy skips + TV/Phone sync. */
    fun startFullTitleScan(
        sourceUrl: String,
        sourceHeaders: Map<String, String>,
        durationMs: Long,
        onComplete: (foundCount: Int) -> Unit = {},
    ) {
        fullScanJob?.cancel()
        if (durationMs <= 10_000L) return
        fullScanJob = scope.launch {
            if (ensureSession() == null) {
                onComplete(0)
                return@launch
            }
            val reader = DedicatedScanGrabber(sourceUrl, sourceHeaders)
            var foundCount = 0
            var hitStartMs = -1L
            var hitEndMs = -1L
            var hitCount = 0
            var hitPeakConf = 0f
            var hitCat = SceneSkipCategory.NUDITY
            var hitLabel = ""

            fun flushCluster() {
                if (hitStartMs >= 0L && (hitCount >= 2 || hitPeakConf >= SINGLE_FRAME_HIGH_CONF)) {
                    SiftSceneSkip.addVisualDetection(
                        startMs = hitStartMs,
                        endMs = max(hitEndMs, hitStartMs + 6_000L),
                        confidence = hitPeakConf,
                        category = hitCat,
                        note = "PC AI Full Scan ($hitLabel ${(hitPeakConf * 100).toInt()}%, $hitCount hits)",
                    )
                    foundCount++
                }
                hitStartMs = -1L
                hitEndMs = -1L
                hitCount = 0
                hitPeakConf = 0f
            }

            try {
                val totalSec = (durationMs / 1_000L).coerceAtLeast(10L)
                var sec = 5L
                while (sec < totalSec - 5L && isActive) {
                    val pct = ((sec * 100L) / totalSec).toInt().coerceIn(0, 99)
                    SiftSceneSkip.updateVisualScanStatus(
                        "PC AI Full Scan: $pct% ($foundCount scene${if (foundCount == 1) "" else "s"} found)",
                        active = true,
                    )
                    val jpg = reader.grab(sec * 1_000L)
                    if (jpg != null) {
                        val det = analyzeJpeg(jpg)
                        if (det.explicit) {
                            val tMs = sec * 1_000L
                            if (hitStartMs < 0L) {
                                hitStartMs = tMs
                                hitEndMs = tMs + 3_000L
                                hitCount = 1
                                hitPeakConf = det.confidence
                                hitCat = det.category
                                hitLabel = det.topLabel.orEmpty()
                            } else if (tMs - hitEndMs <= 90_000L) {
                                hitEndMs = tMs + 3_000L
                                hitCount++
                                if (det.confidence > hitPeakConf) {
                                    hitPeakConf = det.confidence
                                    hitCat = det.category
                                    hitLabel = det.topLabel.orEmpty()
                                }
                            } else {
                                flushCluster()
                                hitStartMs = tMs
                                hitEndMs = tMs + 3_000L
                                hitCount = 1
                                hitPeakConf = det.confidence
                                hitCat = det.category
                                hitLabel = det.topLabel.orEmpty()
                            }
                        } else if (hitStartMs >= 0L && sec * 1_000L - hitEndMs > 90_000L) {
                            flushCluster()
                        }
                    }
                    sec += 3L
                }
                flushCluster()
                SiftSceneSkip.updateVisualScanStatus(
                    "PC AI Scan complete: $foundCount scene${if (foundCount == 1) "" else "s"} found",
                    active = false,
                )
                onComplete(foundCount)
            } finally {
                reader.close()
            }
        }
    }

    fun stopAll() {
        val running = listOfNotNull(lookAheadJob, fullScanJob)
        stopLookAhead()
        fullScanJob?.cancel()
        fullScanJob = null
        SiftSceneSkip.updateVisualScanStatus("", active = false)
        // The ONNX session holds a few hundred MB; free it when playback ends instead of keeping
        // it for the rest of the app's life. It reloads in about a second the next time it's needed.
        scope.launch {
            running.forEach { it.join() }
            if (lookAheadJob == null && fullScanJob == null) releaseSession()
        }
    }

    private fun releaseSession() = synchronized(ortLock) {
        val session = ortSession ?: return@synchronized
        ortSession = null
        runCatching { session.close() }
        log.i { "NudeNet ONNX session released" }
    }

    fun stopLookAhead() {
        lookAheadJob?.cancel()
        lookAheadJob = null
    }

    private class DedicatedScanGrabber(
        private val url: String,
        private val headers: Map<String, String>,
    ) {
        private var handle: Pointer? = null
        private var outDir: File? = null

        private fun ensureOpen(): Boolean {
            if (handle != null) return true
            val lib = scanMpv ?: return false
            val dir = DesktopStorage.cacheDir.resolve("nudenet-scan/run-${System.nanoTime()}").toFile().also { it.mkdirs() }
            val ctx = lib.mpv_create() ?: run {
                dir.deleteRecursively()
                return false
            }
            val opts = buildList {
                add("config" to "no")
                add("terminal" to "no")
                add("idle" to "yes")
                add("keep-open" to "yes")
                add("pause" to "yes")
                add("ytdl" to "no")
                add("load-scripts" to "no")
                add("input-default-bindings" to "no")
                add("ao" to "null")
                add("aid" to "no")
                add("sid" to "no")
                add("hwdec" to "no")
                add("vd-lavc-fast" to "yes")
                add("vd-lavc-skipframe" to "nonkey")
                add("vd-lavc-skiploopfilter" to "all")
                add("vd-lavc-threads" to "4")
                add("sws-fast" to "yes")
                add("hr-seek" to "no")
                add("cache" to "yes")
                add("demuxer-max-bytes" to "8MiB")
                add("demuxer-max-back-bytes" to "0")
                add("demuxer-readahead-secs" to "0")
                add("network-timeout" to "8")
                add("vo" to "image")
                add("vo-image-format" to "jpg")
                add("vo-image-jpeg-quality" to "75")
                add("vo-image-outdir" to dir.absolutePath)
                add("vf" to "scale=$activeInputSize:-2:flags=fast_bilinear")
                headers.entries.forEach { (k, v) ->
                    when {
                        k.equals("User-Agent", ignoreCase = true) -> add("user-agent" to v)
                        k.equals("Referer", ignoreCase = true) -> add("referrer" to v)
                        else -> add("http-header-fields-append" to "$k: $v")
                    }
                }
            }
            opts.forEach { (k, v) -> lib.mpv_set_option_string(ctx, k, v) }
            if (lib.mpv_initialize(ctx) < 0 || lib.mpv_command(ctx, arrayOf("loadfile", url, null)) < 0) {
                runCatching { lib.mpv_terminate_destroy(ctx) }
                dir.deleteRecursively()
                return false
            }
            val deadline = System.currentTimeMillis() + 8_000L
            var ok = false
            while (System.currentTimeMillis() < deadline) {
                val id = lib.mpv_wait_event(ctx, 0.05).getInt(0)
                if (id == 8) { ok = true; break }
                if (id == 1 || id == 7) break
            }
            if (!ok) {
                runCatching { lib.mpv_terminate_destroy(ctx) }
                dir.deleteRecursively()
                return false
            }
            handle = ctx
            outDir = dir
            return true
        }

        fun grab(positionMs: Long): ByteArray? {
            if (!ensureOpen()) return null
            val lib = scanMpv ?: return null
            val h = handle ?: return null
            val dir = outDir ?: return null
            dir.listFiles()?.forEach { runCatching { it.delete() } }
            val sec = String.format(Locale.US, "%.3f", positionMs.coerceAtLeast(0L) / 1000.0)
            if (lib.mpv_command(h, arrayOf("seek", sec, "absolute+keyframes", null)) < 0) {
                close()
                return null
            }
            var restarted = false
            val deadline = System.currentTimeMillis() + 3_500L
            while (System.currentTimeMillis() < deadline) {
                val id = lib.mpv_wait_event(h, 0.04).getInt(0)
                if (id == 1) { close(); return null }
                if (id == 21 && !restarted) {
                    restarted = true
                    readCompleteJpeg(dir)?.let { return it }
                    lib.mpv_command(h, arrayOf("frame-step", null))
                }
                if (restarted) {
                    readCompleteJpeg(dir)?.let { return it }
                }
            }
            return if (restarted) readCompleteJpeg(dir) else null
        }

        private fun readCompleteJpeg(dir: File): ByteArray? {
            val f = dir.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".jpg", true) && it.length() > 120L }
                ?: return null
            val b = runCatching { f.readBytes() }.getOrNull() ?: return null
            if (b.size < 120) return null
            val soi = (b[0].toInt() and 0xFF) == 0xFF && (b[1].toInt() and 0xFF) == 0xD8
            val eoi = (b[b.size - 2].toInt() and 0xFF) == 0xFF && (b[b.size - 1].toInt() and 0xFF) == 0xD9
            return if (soi && eoi) b else null
        }

        fun close() {
            val lib = scanMpv
            handle?.let { runCatching { lib?.mpv_terminate_destroy(it) } }
            handle = null
            outDir?.let { runCatching { it.deleteRecursively() } }
            outDir = null
        }
    }
}
