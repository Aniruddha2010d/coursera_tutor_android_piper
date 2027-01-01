package com.tutor.coursera

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * ============================================================================
 * Coursera Tutor — Production Neural TTS & Hardware-Clock Audio Engine
 * File: app/src/main/java/com/tutor/coursera/PiperEngine.kt
 * ============================================================================
 *
 * Designed specifically to eliminate the OOM crashes, JNI SIGABRT faults,
 * multi-core CPU saturation, and clunky playback controls observed when
 * running Kokoro (kokoro-en-v0_19) and Piper VITS models on Android.
 *
 * Core Engineering Guarantees:
 *  1. SINGLE-THREAD NATIVE ACTOR:
 *     All sherpa-onnx OfflineTts lifecycle & synthesis calls execute strictly
 *     on one dedicated worker thread ("tutor-tts-synth"). No concurrent native
 *     calls, no JNI callback threading SIGABRT (avoids generateWithCallback
 *     JNI issues), and deterministic release ordering.
 *  2. BOUNDED MEMORY FOOTPRINT (NEVER LOADS WHOLE LESSONS AT ONCE):
 *     - Prefers INT8 Kokoro (model.int8.onnx) when available.
 *     - Clamps ONNX threads (max 2 on normal devices, 1 on low-RAM/thermal)
 *       and sets maxNumSentences = 1 to prevent CPU saturation and arena spikes.
 *     - Splits every .tutorpack segment on [pause=ms] directives and natural
 *       punctuation into micro-chunks <= 165 chars (well below Kokoro's 510
 *       phoneme limit).
 *     - Bounded producer-consumer queue of capacity 2 (current + 1 lookahead).
 *     - Persistent disk LRU cache storing compact PCM16 (never FloatArrays in RAM).
 *     - Idle native model unload watchdog + ComponentCallbacks2.onTrimMemory().
 *  3. YOUTUBE-GRADE PLAYBACK RESPONSIVENESS:
 *     - Monotonic epoch cancellation flushes AudioTrack in <15ms on Pause,
 *       Stop, Seek, Skip, or Speed change.
 *     - True exact-sample Pause & Resume (never restarts the sentence).
 *     - Intra-segment and inter-segment seeking (seekToSegment, seekByMs,
 *       seekToSceneFraction) with smooth 6ms anti-click fade ramps.
 *     - Hardware-clock synchronized progress ticks (segmentIndex, positionMs,
 *       durationMs, segmentFraction 0..1) so stage_engine.js Manim-lite
 *       timelines (startSeg / startFrac..endFrac) stay locked to narration.
 *     - Android AudioFocus (auto-ducking & transient pause/resume) +
 *       ACTION_AUDIO_BECOMING_NOISY (instant pause on headphone unplug).
 *     - Graceful fallback to Android TextToSpeech if no ONNX model is present
 *       or native init fails under severe memory pressure.
 */

enum class TtsBackend(val wireName: String) {
    KITTEN_SHREDDED("kitten_shredded"),
    KOKORO_SHREDDED("kokoro_shredded"),
    KOKORO("kokoro"),
    PIPER_VITS("piper"),
    ANDROID_FALLBACK("android_tts"),
    NONE("none")
}

enum class EngineState(val wireName: String) {
    UNINITIALIZED("uninitialized"),
    INITIALIZING("initializing"),
    READY("ready"),
    BUFFERING("buffering"),
    PLAYING("playing"),
    PAUSED("paused"),
    IDLE_UNLOADED("idle_unloaded"),
    ERROR("error"),
    RELEASED("released")
}

enum class AudioFocusPolicy {
    STRICT_MEDIA,
    DUCK_AND_RESUME,
    IGNORE
}

data class EngineConfig(
    val preferInt8Model: Boolean = true,
    val maxKokoroThreads: Int = 2,
    val maxPiperThreads: Int = 2,
    val lowRamDeviceThresholdMb: Long = 4200L,
    val maxChunkChars: Int = 165,
    val maxPrefetchChunks: Int = 2,
    val diskCacheMaxBytes: Long = 48L * 1024L * 1024L,
    val idleUnloadTimeoutMs: Long = 5L * 60_000L,
    val audioWriteSliceMs: Int = 40,
    val progressDispatchIntervalMs: Long = 40L,
    val waveformDispatchIntervalMs: Long = 60L,
    val fadeEdgeMs: Int = 6,
    val defaultSpeed: Float = 1.0f,
    val minSpeed: Float = 0.50f,
    val maxSpeed: Float = 2.25f,
    val defaultVolume: Float = 1.0f,
    val duckVolumeMultiplier: Float = 0.25f,
    val enableSoftLimiter: Boolean = true,
    val enableRmsNormalization: Boolean = true,
    val targetRmsLevel: Float = 0.19f,
    val enableDsaSpeechNormalization: Boolean = true,
    val enableAndroidFallback: Boolean = true,
    val audioFocusPolicy: AudioFocusPolicy = AudioFocusPolicy.DUCK_AND_RESUME
)

data class ModelDescriptor(
    val id: String,
    val displayName: String,
    val backend: TtsBackend,
    val rootDir: File,
    val modelFile: File,
    val voicesFile: File?,
    val tokensFile: File,
    val dataDir: File?,
    val lexiconFile: File?,
    val isInt8: Boolean,
    val modelSizeBytes: Long,
    val isShredded: Boolean = false,
    val convPostFp32Safe: Boolean = false,
    val isBundled: Boolean = false,
    val speakerLabels: List<String> = emptyList()
) {
    val signature: String
        get() = "${backend.wireName}:${modelFile.name}:${modelSizeBytes}:${voicesFile?.length() ?: 0L}"

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("displayName", displayName)
        put("backend", backend.wireName)
        put("rootDir", rootDir.absolutePath)
        put("modelFile", modelFile.name)
        put("isInt8", isInt8)
        put("isShredded", isShredded)
        put("convPostFp32Safe", convPostFp32Safe)
        put("isBundled", isBundled)
        put("speakerLabels", JSONArray(speakerLabels))
        put("sizeMb", (modelSizeBytes / (1024.0 * 1024.0) * 10.0).roundToInt() / 10.0)
    }
}

/**
 * Maps 1:1 to a Tutorpack v2 scene segment (`lessons/Lxx.json -> scenes[].segments[]`).
 */
data class NarrationSegment(
    val index: Int,
    val text: String,
    val bullet: Int = -1,
    val stage: Int = 0,
    val id: String = "seg_$index"
) {
    companion object {
        fun fromJsonArray(json: String): List<NarrationSegment> {
            val arr = JSONArray(json)
            val result = ArrayList<NarrationSegment>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                result.add(
                    NarrationSegment(
                        index = obj.optInt("index", i),
                        text = obj.optString("text", ""),
                        bullet = obj.optInt("bullet", -1),
                        stage = obj.optInt("stage", 0),
                        id = obj.optString("id", "seg_$i")
                    )
                )
            }
            return result
        }
    }
}

data class EngineError(
    val code: String,
    val message: String,
    val recoverable: Boolean = true,
    val causeSummary: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("code", code)
        put("message", message)
        put("recoverable", recoverable)
        if (causeSummary != null) put("cause", causeSummary)
    }
}

data class PlaybackSnapshot(
    val sessionId: Long,
    val state: EngineState,
    val backend: TtsBackend,
    val modelName: String,
    val isInt8Model: Boolean,
    val segmentIndex: Int,
    val segmentCount: Int,
    val bulletIndex: Int,
    val stageIndex: Int,
    val segmentPositionMs: Long,
    val segmentDurationMs: Long,
    val segmentFraction: Float,
    val scenePositionMs: Long,
    val sceneDurationMs: Long,
    val sceneFraction: Float,
    val speed: Float,
    val volume: Float,
    val speakerId: Int,
    val numSpeakers: Int,
    val speakerLabels: List<String> = emptyList(),
    val isBundledModel: Boolean = false,
    val sampleRate: Int,
    val isBuffering: Boolean,
    val cacheHits: Long,
    val cacheMisses: Long,
    val cacheDiskBytes: Long,
    val nativeHeapMb: Int,
    val lowMemoryWarning: Boolean,
    val activeSubChunkText: String,
    val activeWordIndex: Int = -1,
    val activeWord: String = "",
    val audioLatencyMs: Long = 0L,
    val syncOffsetMs: Int = 0,
    val hwTimestampSynced: Boolean = false,
    val abLoopStartMs: Long = -1L,
    val abLoopEndMs: Long = -1L,
    val lastError: EngineError?
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("sessionId", sessionId)
        put("state", state.wireName)
        put("backend", backend.wireName)
        put("modelName", modelName)
        put("isInt8Model", isInt8Model)
        put("segmentIndex", segmentIndex)
        put("segmentCount", segmentCount)
        put("bulletIndex", bulletIndex)
        put("stageIndex", stageIndex)
        put("segmentPositionMs", segmentPositionMs)
        put("segmentDurationMs", segmentDurationMs)
        put("segmentFraction", segmentFraction.toDouble())
        put("scenePositionMs", scenePositionMs)
        put("sceneDurationMs", sceneDurationMs)
        put("sceneFraction", sceneFraction.toDouble())
        put("speed", speed.toDouble())
        put("volume", volume.toDouble())
        put("speakerId", speakerId)
        put("numSpeakers", numSpeakers)
        put("speakerLabels", JSONArray(speakerLabels))
        put("isBundledModel", isBundledModel)
        put("sampleRate", sampleRate)
        put("isBuffering", isBuffering)
        put("cacheHits", cacheHits)
        put("cacheMisses", cacheMisses)
        put("cacheDiskMb", (cacheDiskBytes / (1024.0 * 1024.0) * 100.0).roundToInt() / 100.0)
        put("nativeHeapMb", nativeHeapMb)
        put("lowMemoryWarning", lowMemoryWarning)
        put("activeSubChunkText", activeSubChunkText)
        put("activeWordIndex", activeWordIndex)
        put("activeWord", activeWord)
        put("audioLatencyMs", audioLatencyMs)
        put("syncOffsetMs", syncOffsetMs)
        put("hwTimestampSynced", hwTimestampSynced)
        put("abLoopStartMs", abLoopStartMs)
        put("abLoopEndMs", abLoopEndMs)
        if (lastError != null) put("lastError", lastError.toJson())
    }
}

interface EngineListener {
    fun onStateChanged(snapshot: PlaybackSnapshot) {}
    fun onSegmentStarted(
        sessionId: Long,
        segmentIndex: Int,
        bulletIndex: Int,
        stageIndex: Int,
        estimatedDurationMs: Long
    ) {}
    fun onProgress(
        sessionId: Long,
        segmentIndex: Int,
        segmentPositionMs: Long,
        segmentDurationMs: Long,
        segmentFraction: Float,
        scenePositionMs: Long,
        sceneDurationMs: Long,
        activeClause: String,
        activeWordIndex: Int = -1,
        segmentWordIndex: Int = -1,
        activeWord: String = "",
        audioLatencyMs: Long = 0L,
        hwSynced: Boolean = false
    ) {}
    fun onSegmentCompleted(sessionId: Long, segmentIndex: Int) {}
    fun onQueueCompleted(sessionId: Long) {}
    fun onWaveformLevel(sessionId: Long, rmsNormalized: Float, peakNormalized: Float) {}
    fun onError(error: EngineError) {}
}

// ============================================================================
// SUBSYSTEM 1: DEVICE MEMORY & THREAD BUDGET GUARD
// ============================================================================

internal class MemoryBudgetMonitor(
    private val context: Context,
    private val config: EngineConfig
) {
    data class MemoryStatus(
        val totalRamMb: Long,
        val availRamMb: Long,
        val nativeHeapMb: Int,
        val isLowMemory: Boolean,
        val isLowRamDevice: Boolean
    )

    fun snapshot(): MemoryStatus {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        val totalMb = info.totalMem / (1024L * 1024L)
        val availMb = info.availMem / (1024L * 1024L)
        val nativeMb = (Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)).toInt()
        val isLowRam = (am?.isLowRamDevice == true) ||
            (totalMb in 1L..config.lowRamDeviceThresholdMb)
        return MemoryStatus(
            totalRamMb = totalMb,
            availRamMb = availMb,
            nativeHeapMb = nativeMb,
            isLowMemory = info.lowMemory || availMb < 320L,
            isLowRamDevice = isLowRam
        )
    }

    /**
     * Clamps ONNX threads aggressively to avoid spinning efficiency cores
     * (the primary driver of 1.7x CPU-to-wall-time battery drain on Android).
     */
    fun recommendedThreads(backend: TtsBackend, isInt8: Boolean): Int {
        val status = snapshot()
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val cap = when (backend) {
            TtsBackend.KOKORO, TtsBackend.KOKORO_SHREDDED, TtsBackend.KITTEN_SHREDDED -> config.maxKokoroThreads
            TtsBackend.PIPER_VITS -> config.maxPiperThreads
            else -> 1
        }
        if (status.isLowMemory || status.isLowRamDevice || cpuCores <= 4) {
            return 1
        }
        // Full FP32 Kokoro allocates larger per-thread scratch arenas; stay <= 2
        val safeCap = if (backend == TtsBackend.KOKORO && !isInt8 && status.availRamMb < 900L) {
            1
        } else {
            cap
        }
        return min(safeCap, max(1, cpuCores / 4)).coerceIn(1, cap)
    }
}

// ============================================================================
// SUBSYSTEM 2: MODEL RESOLVER (KOKORO v0.19 & PIPER VITS)
// ============================================================================

internal class ModelResolver(
    private val context: Context,
    private val config: EngineConfig
) {
    companion object {
        private const val TAG = "PiperModelResolver"
    }

    fun discoverModels(extraSearchDirs: List<File> = emptyList()): List<ModelDescriptor> {
        val roots = LinkedHashSet<File>()
        extraSearchDirs.forEach { if (it.exists()) roots.add(it) }
        listOfNotNull(
            File(context.filesDir, "models"),
            File(context.filesDir, "tts"),
            context.getExternalFilesDir("models"),
            context.getExternalFilesDir("tts"),
            context.getExternalFilesDir(null)
        ).forEach { if (it.exists()) roots.add(it) }

        val discovered = ArrayList<ModelDescriptor>()
        val visited = HashSet<String>()

        for (root in roots) {
            inspectDirectoryRecursive(root, depth = 0, maxDepth = 3, visited = visited, out = discovered)
        }

        // Rank: Shredded Tutor Kokoro > KittenTTS Shredded (<24MB) > INT8 Kokoro > FP32 Kokoro > Piper
        return discovered.sortedWith(
            compareByDescending<ModelDescriptor> {
                when (it.backend) {
                    TtsBackend.KOKORO_SHREDDED -> 5
                    TtsBackend.KITTEN_SHREDDED -> 4
                    TtsBackend.KOKORO -> if (config.preferInt8Model && it.isInt8) 3 else 2
                    TtsBackend.PIPER_VITS -> 1
                    else -> 0
                }
            }.thenBy { it.modelSizeBytes }
        )
    }

    fun resolveExplicitDirectory(dir: File): ModelDescriptor? {
        if (!dir.exists() || !dir.isDirectory) return null
        val out = ArrayList<ModelDescriptor>()
        inspectDirectory(dir, out)
        if (out.isEmpty()) {
            inspectDirectoryRecursive(dir, 0, 2, HashSet(), out)
        }
        return out.sortedWith(
            compareByDescending<ModelDescriptor> { if (config.preferInt8Model) it.isInt8 else !it.isInt8 }
                .thenByDescending { it.backend == TtsBackend.KOKORO }
        ).firstOrNull()
    }

    private fun inspectDirectoryRecursive(
        dir: File,
        depth: Int,
        maxDepth: Int,
        visited: MutableSet<String>,
        out: MutableList<ModelDescriptor>
    ) {
        val canonical = try {
            dir.canonicalPath
        } catch (_: Exception) {
            dir.absolutePath
        }
        if (!visited.add(canonical)) return

        inspectDirectory(dir, out)
        if (depth >= maxDepth) return

        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory && !child.name.startsWith(".") && child.name != "espeak-ng-data") {
                inspectDirectoryRecursive(child, depth + 1, maxDepth, visited, out)
            }
        }
    }

    private fun inspectDirectory(dir: File, out: MutableList<ModelDescriptor>) {
        val files = dir.listFiles() ?: return
        val onnxFiles = files.filter { it.isFile && it.name.endsWith(".onnx", ignoreCase = true) && it.length() > 1024L }
        if (onnxFiles.isEmpty()) return

        val tokensFile = files.firstOrNull { it.isFile && it.name.equals("tokens.txt", ignoreCase = true) && it.length() > 0L }
            ?: return

        val voicesFile = files.firstOrNull {
            it.isFile && (it.name.equals("voices.tutor.bin", ignoreCase = true) || it.name.equals("voices.bin", ignoreCase = true)) && it.length() > 0L
        }
        val tutorMetaFile = files.firstOrNull { it.isFile && it.name.equals("tutor_voice.json", ignoreCase = true) }
        val tutorMeta = tutorMetaFile?.let { try { JSONObject(it.readText()) } catch (_: Exception) { null } }
        val dataDir = files.firstOrNull { it.isDirectory && it.name.equals("espeak-ng-data", ignoreCase = true) }
        val lexiconFile = files.firstOrNull {
            it.isFile && it.name.contains("lexicon", ignoreCase = true) && it.name.endsWith(".txt", ignoreCase = true)
        }

        val isKitten = dir.name.contains("kitten", ignoreCase = true) ||
            onnxFiles.any { it.name.contains("kitten", ignoreCase = true) } ||
            (tutorMeta?.optString("arch") == "kitten")
        val isShreddedKokoro = !isKitten && (
            tutorMeta?.optBoolean("shredded", false) == true ||
                onnxFiles.any { it.name.contains("tutor", ignoreCase = true) || it.name.contains("shred", ignoreCase = true) } ||
                (voicesFile != null && voicesFile.name.equals("voices.tutor.bin", ignoreCase = true))
            )
        val isKokoro = !isKitten && (isShreddedKokoro || voicesFile != null || dir.name.contains("kokoro", ignoreCase = true))
        if ((isKokoro || isKitten) && voicesFile == null) {
            Log.w(TAG, "Skipping incomplete Kokoro/Kitten dir (missing voices.bin): ${dir.absolutePath}")
            return
        }

        // Prefer shredded tutor int8 -> generic int8 -> fp32
        val sortedOnnx = onnxFiles.sortedWith(
            compareByDescending<File> { it.name.contains("tutor", ignoreCase = true) || it.name.contains("shred", ignoreCase = true) }
                .thenByDescending {
                    val int8 = it.name.contains("int8", ignoreCase = true) || it.name.contains("quant", ignoreCase = true)
                    if (config.preferInt8Model) int8 else !int8
                }
                .thenBy { it.length() }
        )

        val chosen = sortedOnnx.first()
        val isInt8 = chosen.name.contains("int8", ignoreCase = true) || chosen.name.contains("quant", ignoreCase = true)
        val convPostSafe = (tutorMeta?.optBoolean("conv_post_fp32", false) == true) || !isInt8 || isKitten
        val backend = when {
            isKitten -> TtsBackend.KITTEN_SHREDDED
            isShreddedKokoro -> TtsBackend.KOKORO_SHREDDED
            isKokoro -> TtsBackend.KOKORO
            else -> TtsBackend.PIPER_VITS
        }

        out.add(
            ModelDescriptor(
                id = "${dir.name}/${chosen.name}",
                displayName = buildString {
                    append(tutorMeta?.optString("display_name")?.takeIf { it.isNotBlank() } ?: dir.name)
                    when (backend) {
                        TtsBackend.KITTEN_SHREDDED -> append(" · Shredded Nano")
                        TtsBackend.KOKORO_SHREDDED -> append(" · Shredded Tutor INT8")
                        else -> if (isInt8) append(" (INT8)") else append(" (FP32)")
                    }
                },
                backend = backend,
                rootDir = dir,
                modelFile = chosen,
                voicesFile = voicesFile,
                tokensFile = tokensFile,
                dataDir = dataDir,
                lexiconFile = lexiconFile,
                isInt8 = isInt8,
                modelSizeBytes = chosen.length(),
                isShredded = isKitten || isShreddedKokoro,
                convPostFp32Safe = convPostSafe,
                isBundled = dir.name.equals("kokoro_bundled", ignoreCase = true) || (tutorMeta?.optBoolean("bundled", false) == true),
                speakerLabels = buildList {
                    val arr = tutorMeta?.optJSONArray("speaker_labels")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val lbl = arr.optString(i, "").trim()
                            if (lbl.isNotEmpty()) add(lbl)
                        }
                    }
                }
            )
        )
    }

    fun buildSherpaConfig(descriptor: ModelDescriptor, numThreads: Int): OfflineTtsConfig {
        val modelConfig = when (descriptor.backend) {
            TtsBackend.KITTEN_SHREDDED -> buildKittenOrKokoroModelConfig(descriptor, numThreads)

            TtsBackend.KOKORO_SHREDDED, TtsBackend.KOKORO -> OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = descriptor.modelFile.absolutePath,
                    voices = descriptor.voicesFile?.absolutePath ?: "",
                    tokens = descriptor.tokensFile.absolutePath,
                    dataDir = descriptor.dataDir?.absolutePath ?: "",
                    lexicon = descriptor.lexiconFile?.absolutePath ?: "",
                    lengthScale = 1.0f
                ),
                numThreads = numThreads,
                debug = false,
                provider = "cpu"
            )

            TtsBackend.PIPER_VITS -> OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = descriptor.modelFile.absolutePath,
                    lexicon = descriptor.lexiconFile?.absolutePath ?: "",
                    tokens = descriptor.tokensFile.absolutePath,
                    dataDir = descriptor.dataDir?.absolutePath ?: "",
                    noiseScale = 0.667f,
                    noiseScaleW = 0.8f,
                    lengthScale = 1.0f
                ),
                numThreads = numThreads,
                debug = false,
                provider = "cpu"
            )

            else -> throw IllegalArgumentException("Unsupported sherpa backend: ${descriptor.backend}")
        }

        // maxNumSentences = 1 prevents sherpa-onnx from internally batching long paragraphs
        // into giant ONNX activation tensors.
        return OfflineTtsConfig(
            model = modelConfig,
            maxNumSentences = 1
        )
    }

    private fun buildKittenOrKokoroModelConfig(descriptor: ModelDescriptor, numThreads: Int): OfflineTtsModelConfig {
        try {
            val kittenCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig")
            val kittenCfg = kittenCls.getDeclaredConstructor().newInstance()
            fun setProp(name: String, value: Any) {
                try {
                    val f = kittenCls.getDeclaredField(name)
                    f.isAccessible = true
                    f.set(kittenCfg, value)
                } catch (_: Throwable) {}
            }
            setProp("model", descriptor.modelFile.absolutePath)
            setProp("voices", descriptor.voicesFile?.absolutePath ?: "")
            setProp("tokens", descriptor.tokensFile.absolutePath)
            setProp("dataDir", descriptor.dataDir?.absolutePath ?: "")
            setProp("lengthScale", 1.0f)

            val mc = OfflineTtsModelConfig(numThreads = numThreads, debug = false, provider = "cpu")
            val kittenField = mc.javaClass.getDeclaredField("kitten")
            kittenField.isAccessible = true
            kittenField.set(mc, kittenCfg)
            return mc
        } catch (t: Throwable) {
            Log.w(TAG, "OfflineTtsKittenModelConfig unavailable in current sherpa-onnx AAR; falling back to Kokoro loader: ${t.message}")
            return OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = descriptor.modelFile.absolutePath,
                    voices = descriptor.voicesFile?.absolutePath ?: "",
                    tokens = descriptor.tokensFile.absolutePath,
                    dataDir = descriptor.dataDir?.absolutePath ?: "",
                    lexicon = descriptor.lexiconFile?.absolutePath ?: "",
                    lengthScale = 1.0f
                ),
                numThreads = numThreads,
                debug = false,
                provider = "cpu"
            )
        }
    }
}

// ============================================================================
// SUBSYSTEM 3: TUTORPACK SPEECH PREPROCESSOR & MICRO-CHUNKER
// ============================================================================

internal sealed class SpeechAtom {
    data class Spoken(
        val segmentIndex: Int,
        val atomIndexInSegment: Int,
        val spokenText: String,
        val displayClause: String,
        val estimatedMs: Long,
        val clauseWordOffset: Int = 0
    ) : SpeechAtom()

    data class Silence(
        val segmentIndex: Int,
        val atomIndexInSegment: Int,
        val durationMs: Long
    ) : SpeechAtom()
}

internal data class CompiledSegment(
    val segment: NarrationSegment,
    val atoms: List<SpeechAtom>,
    val estimatedDurationMs: Long
)

internal class SpeechTextPreprocessor(private val config: EngineConfig) {
    @Volatile
    private var customPronunciations: List<Pair<Regex, String>> = emptyList()

    fun loadPronunciationsFromDir(modelDir: File?) {
        if (modelDir == null) {
            customPronunciations = emptyList()
            return
        }
        val file = File(modelDir, "tutor_pronunciations.json")
        if (!file.exists() || !file.isFile) return
        try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val rep = root.optJSONObject("replacements") ?: return
            val compiled = ArrayList<Pair<Regex, String>>()
            val keys = rep.keys()
            while (keys.hasNext()) {
                val term = keys.next()
                val spoken = rep.optString(term, "").trim()
                if (term.isNotBlank() && spoken.isNotBlank()) {
                    compiled.add(Regex("""\b${Regex.escape(term)}\b""") to spoken)
                }
            }
            customPronunciations = compiled
        } catch (_: Exception) {}
    }
    companion object {
        private val PAUSE_TAG_REGEX = Regex("""\[pause\s*=\s*(\d{2,4})\s*]""", RegexOption.IGNORE_CASE)
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
        private val SENTENCE_SPLIT_REGEX = Regex("""(?<=[.?!;:])\s+""")
        private val CLAUSE_SPLIT_REGEX = Regex("""(?<=[,\u2014\u2013])\s+""")

        // Technical DSA / C / Python / Big-O replacements so espeak-ng + Kokoro read smoothly
        private val BIG_O_REGEX = Regex("""\bO\(([^)]{1,32})\)""")
        private val RANGE_REGEX = Regex("""\[([A-Za-z0-9_+-]+)\.\.([A-Za-z0-9_+-]+)]""")
        private val SHIFT_LEFT_REGEX = Regex("""(\w+)\s*<<\s*(\w+)""")
        private val SHIFT_RIGHT_REGEX = Regex("""(\w+)\s*>>\s*(\w+)""")
        private val SIZEOF_REGEX = Regex("""\bsizeof\(([^)]{1,28})\)""")
        private val TIMES_APPROX_REGEX = Regex("""~(\d+(?:\.\d+)?)x\b""")
        private val BYTES_SHORT_REGEX = Regex("""\b(\d+)\s*B\b""")
        private val POWER_REGEX = Regex("""(\w+)\^(\w+)""")
        private val SLICE_MID_REGEX = Regex("""\[:(\w+)]""")
        private val PRE_DEC_REGEX = Regex("""--([A-Za-z_]\w*)""")
        private val PRE_INC_REGEX = Regex("""\+\+([A-Za-z_]\w*)""")
        private val POST_INC_REGEX = Regex("""([A-Za-z_]\w*)\+\+""")
        private val POST_DEC_REGEX = Regex("""([A-Za-z_]\w*)--""")
        private val POINTER_TYPE_REGEX = Regex("""\b([A-Za-z_]\w*)\*""")
    }

    fun compileSegments(segments: List<NarrationSegment>, speed: Float): List<CompiledSegment> {
        val safeSpeed = speed.coerceIn(config.minSpeed, config.maxSpeed)
        return segments.mapIndexed { idx, seg ->
            val atoms = compileSingleSegment(idx, seg.text, safeSpeed)
            val estTotal = atoms.sumOf { atom ->
                when (atom) {
                    is SpeechAtom.Spoken -> atom.estimatedMs
                    is SpeechAtom.Silence -> atom.durationMs
                }
            }.coerceAtLeast(250L)
            CompiledSegment(
                segment = seg.copy(index = idx),
                atoms = atoms,
                estimatedDurationMs = estTotal
            )
        }
    }

    private fun compileSingleSegment(segmentIndex: Int, rawText: String, speed: Float): List<SpeechAtom> {
        if (rawText.isBlank()) {
            return listOf(SpeechAtom.Silence(segmentIndex, 0, 250L))
        }

        val atoms = ArrayList<SpeechAtom>()
        var atomCounter = 0
        var wordCursor = 0
        var cursor = 0

        for (match in PAUSE_TAG_REGEX.findAll(rawText)) {
            val before = rawText.substring(cursor, match.range.first)
            if (before.isNotBlank()) {
                val res = appendSpokenChunks(segmentIndex, before, speed, atomCounter, wordCursor, atoms)
                atomCounter = res.first
                wordCursor = res.second
            }
            val pauseMs = (match.groupValues[1].toLongOrNull() ?: 300L).coerceIn(60L, 2500L)
            // Scale pause gently with playback speed so 1.5x feels snappy
            val scaledPauseMs = (pauseMs / sqrt(speed.toDouble())).toLong().coerceIn(50L, 2500L)
            atoms.add(SpeechAtom.Silence(segmentIndex, atomCounter++, scaledPauseMs))
            cursor = match.range.last + 1
        }

        if (cursor < rawText.length) {
            val tail = rawText.substring(cursor)
            if (tail.isNotBlank()) {
                appendSpokenChunks(segmentIndex, tail, speed, atomCounter, wordCursor, atoms)
            }
        }

        if (atoms.isEmpty()) {
            atoms.add(SpeechAtom.Silence(segmentIndex, 0, 250L))
        }
        return atoms
    }

    private fun appendSpokenChunks(
        segmentIndex: Int,
        rawFragment: String,
        speed: Float,
        startAtomIdx: Int,
        startWordOffset: Int,
        out: MutableList<SpeechAtom>
    ): Pair<Int, Int> {
        var atomIdx = startAtomIdx
        var wordOff = startWordOffset
        val displayNormalized = MULTI_SPACE_REGEX.replace(rawFragment.trim(), " ")
        val sentences = SENTENCE_SPLIT_REGEX.split(displayNormalized).filter { it.isNotBlank() }

        for (sentence in sentences) {
            val clauses = splitToBudget(sentence, config.maxChunkChars)
            for (clause in clauses) {
                val spoken = if (config.enableDsaSpeechNormalization) {
                    normalizeForSpeech(clause)
                } else {
                    clause
                }
                if (spoken.isBlank()) continue
                val estMs = estimateSpeechDurationMs(spoken, speed)
                val clauseWordCount = clause.trim().split(MULTI_SPACE_REGEX).count { it.isNotBlank() }
                out.add(
                    SpeechAtom.Spoken(
                        segmentIndex = segmentIndex,
                        atomIndexInSegment = atomIdx++,
                        spokenText = spoken,
                        displayClause = clause,
                        estimatedMs = estMs,
                        clauseWordOffset = wordOff
                    )
                )
                wordOff += clauseWordCount
            }
        }
        return atomIdx to wordOff
    }

    private fun splitToBudget(text: String, maxChars: Int): List<String> {
        val clean = text.trim()
        if (clean.length <= maxChars) return listOf(clean)

        val result = ArrayList<String>()
        val clauseParts = CLAUSE_SPLIT_REGEX.split(clean).filter { it.isNotBlank() }
        val buffer = StringBuilder()

        fun flushBuffer() {
            if (buffer.isNotEmpty()) {
                result.add(buffer.toString().trim())
                buffer.setLength(0)
            }
        }

        for (part in clauseParts) {
            if (part.length > maxChars) {
                flushBuffer()
                // Hard word-boundary wrap for very long single clauses
                val words = part.split(' ')
                for (w in words) {
                    if (w.isEmpty()) continue
                    if (buffer.isNotEmpty() && buffer.length + 1 + w.length > maxChars) {
                        flushBuffer()
                    }
                    if (buffer.isNotEmpty()) buffer.append(' ')
                    buffer.append(w)
                }
                flushBuffer()
            } else if (buffer.isEmpty()) {
                buffer.append(part)
            } else if (buffer.length + 1 + part.length <= maxChars) {
                buffer.append(' ').append(part)
            } else {
                flushBuffer()
                buffer.append(part)
            }
        }
        flushBuffer()
        return result
    }

    internal fun normalizeForSpeech(input: String): String {
        var s = input

        // Strip markdown emphasis/code ticks
        s = s.replace("`", "")
            .replace("**", "")
            .replace("__", "")

        // Custom bundled tutor_pronunciations.json overrides
        for ((pattern, spoken) in customPronunciations) {
            s = pattern.replace(s, spoken)
        }

        // Common C / Python / DSA idioms
        s = s.replace("C++", "C plus plus")
            .replace("C11", "C eleven")
            .replace("PyLong", "Pie Long")
            .replace("PyObject", "Pie Object")
            .replace("MAXN", "max N")
            .replace("[:]", "full slice")

        s = TIMES_APPROX_REGEX.replace(s) { m -> "about ${m.groupValues[1]} times" }
        s = BYTES_SHORT_REGEX.replace(s) { m -> "${m.groupValues[1]} bytes" }

        s = BIG_O_REGEX.replace(s) { m ->
            val inner = m.groupValues[1]
                .replace("log n", "log n")
                .replace("+", " plus ")
                .replace("*", " times ")
                .replace("^2", " squared")
                .replace("^3", " cubed")
            "big O of $inner"
        }

        s = SIZEOF_REGEX.replace(s) { m ->
            val inner = m.groupValues[1].replace("[", " array of ").replace("]", "")
            "size of $inner"
        }

        s = RANGE_REGEX.replace(s) { m ->
            "from ${m.groupValues[1]} to ${m.groupValues[2]}"
        }

        s = SLICE_MID_REGEX.replace(s) { m -> "slice up to ${m.groupValues[1]}" }
        s = SHIFT_LEFT_REGEX.replace(s) { m -> "${m.groupValues[1]} shifted left by ${m.groupValues[2]}" }
        s = SHIFT_RIGHT_REGEX.replace(s) { m -> "${m.groupValues[1]} shifted right by ${m.groupValues[2]}" }

        s = PRE_DEC_REGEX.replace(s) { m -> "decrement ${m.groupValues[1]}" }
        s = PRE_INC_REGEX.replace(s) { m -> "increment ${m.groupValues[1]}" }
        s = POST_INC_REGEX.replace(s) { m -> "${m.groupValues[1]} plus plus" }
        s = POST_DEC_REGEX.replace(s) { m -> "${m.groupValues[1]} minus minus" }
        s = POINTER_TYPE_REGEX.replace(s) { m -> "${m.groupValues[1]} pointer" }

        s = POWER_REGEX.replace(s) { m ->
            when (m.groupValues[2]) {
                "2" -> "${m.groupValues[1]} squared"
                "3" -> "${m.groupValues[1]} cubed"
                else -> "${m.groupValues[1]} to the power of ${m.groupValues[2]}"
            }
        }

        // Operators
        s = s.replace("!=", " not equal to ")
            .replace("==", " equals ")
            .replace("<=", " less than or equal to ")
            .replace(">=", " greater than or equal to ")
            .replace("->", " arrow ")
            .replace("::", " scope ")
            .replace("&&", " and ")
            .replace("||", " or ")
            .replace("|", ", ")
            .replace("·", ", ")

        // Remove leftover bare brackets while keeping inner words readable
        s = s.replace("[", " ").replace("]", " ")
            .replace("{", " ").replace("}", " ")

        return MULTI_SPACE_REGEX.replace(s.trim(), " ")
    }

    private fun estimateSpeechDurationMs(spokenText: String, speed: Float): Long {
        val words = spokenText.split(' ').count { it.isNotBlank() }.coerceAtLeast(1)
        // Average natural English TTS rate ~155 words/min = ~387 ms/word at 1.0x
        val baseMs = (words * 385.0 / speed.toDouble()).toLong()
        return baseMs.coerceIn(320L, 18_000L)
    }
}

// ============================================================================
// SUBSYSTEM 4: CRASH-SAFE PERSISTENT DISK LRU PCM16 CACHE
// ============================================================================

internal class DiskPcmLruCache(
    private val cacheDir: File,
    private val maxBytes: Long
) {
    data class CachedAudio(
        val sampleRate: Int,
        val samples: ShortArray
    )

    companion object {
        private const val TAG = "PiperDiskCache"
        private const val MAGIC = 0x5450434D // "TPCM"
        private const val FORMAT_VERSION = 1
        private const val HEADER_BYTES = 16
    }

    private val lock = ReentrantLock()
    private val hits = AtomicLong(0L)
    private val misses = AtomicLong(0L)
    private val totalBytes = AtomicLong(0L)

    init {
        if (!cacheDir.exists()) cacheDir.mkdirs()
        recalculateSizeLocked()
    }

    fun buildKey(modelSignature: String, speakerId: Int, speed: Float, spokenText: String): String {
        val quantizedSpeed = (speed * 20.0f).roundToInt() // 0.05x buckets
        val payload = "$modelSignature|$speakerId|$quantizedSpeed|$spokenText"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(32)
        for (i in 0 until 16) { // 128-bit hex key is collision-safe and compact on FAT/ext4
            sb.append(String.format(Locale.US, "%02x", digest[i]))
        }
        return sb.toString()
    }

    fun get(key: String): CachedAudio? {
        val file = File(cacheDir, "$key.tpcm")
        if (!file.exists() || file.length() < HEADER_BYTES) {
            misses.incrementAndGet()
            return null
        }

        return try {
            DataInputStream(BufferedInputStream(FileInputStream(file), 16 * 1024)).use { input ->
                val magic = input.readInt()
                val version = input.readInt()
                val sampleRate = input.readInt()
                val sampleCount = input.readInt()

                if (magic != MAGIC || version != FORMAT_VERSION ||
                    sampleRate !in 8000..96000 || sampleCount !in 1..(sampleRate * 45)
                ) {
                    file.delete()
                    misses.incrementAndGet()
                    return null
                }

                val expectedBytes = HEADER_BYTES.toLong() + sampleCount.toLong() * 2L
                if (file.length() != expectedBytes) {
                    file.delete()
                    misses.incrementAndGet()
                    return null
                }

                val rawBytes = ByteArray(sampleCount * 2)
                input.readFully(rawBytes)
                val samples = ShortArray(sampleCount)
                var bi = 0
                for (i in 0 until sampleCount) {
                    val lo = rawBytes[bi++].toInt() and 0xFF
                    val hi = rawBytes[bi++].toInt()
                    samples[i] = ((hi shl 8) or lo).toShort()
                }

                // Touch mtime for LRU tracking
                file.setLastModified(System.currentTimeMillis())
                hits.incrementAndGet()
                CachedAudio(sampleRate = sampleRate, samples = samples)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Corrupt cache entry removed ($key): ${e.message}")
            file.delete()
            misses.incrementAndGet()
            null
        }
    }

    fun put(key: String, sampleRate: Int, samples: ShortArray) {
        if (samples.isEmpty()) return
        val byteLen = HEADER_BYTES.toLong() + samples.size.toLong() * 2L
        if (byteLen > maxBytes / 4L) return // never let one outlier wipe the cache

        val target = File(cacheDir, "$key.tpcm")
        val tmp = File(cacheDir, "$key.tmp.${Process.myTid()}")

        try {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 16 * 1024)).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(FORMAT_VERSION)
                out.writeInt(sampleRate)
                out.writeInt(samples.size)

                val buf = ByteArray(min(samples.size * 2, 16 * 1024))
                var sampleIdx = 0
                while (sampleIdx < samples.size) {
                    var bi = 0
                    while (sampleIdx < samples.size && bi + 1 < buf.size) {
                        val s = samples[sampleIdx++].toInt()
                        buf[bi++] = (s and 0xFF).toByte()
                        buf[bi++] = ((s ushr 8) and 0xFF).toByte()
                    }
                    out.write(buf, 0, bi)
                }
            }

            lock.withLock {
                val oldLen = if (target.exists()) target.length() else 0L
                if (target.exists()) target.delete()
                if (tmp.renameTo(target)) {
                    totalBytes.addAndGet(byteLen - oldLen)
                    if (totalBytes.get() > maxBytes) {
                        evictLruLocked((maxBytes * 80L) / 100L)
                    }
                } else {
                    tmp.delete()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cache write failed ($key): ${e.message}")
            tmp.delete()
        }
    }

    fun clearAll() {
        lock.withLock {
            cacheDir.listFiles()?.forEach { it.delete() }
            totalBytes.set(0L)
            hits.set(0L)
            misses.set(0L)
        }
    }

    fun trimToFraction(fraction: Float) {
        val target = (maxBytes * fraction.coerceIn(0f, 1f)).toLong()
        lock.withLock {
            evictLruLocked(target)
        }
    }

    fun hitCount(): Long = hits.get()
    fun missCount(): Long = misses.get()
    fun currentBytes(): Long = totalBytes.get().coerceAtLeast(0L)

    private fun recalculateSizeLocked() {
        lock.withLock {
            var sum = 0L
            cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".tpcm")) {
                    sum += f.length()
                } else if (f.isFile && f.name.contains(".tmp.")) {
                    f.delete() // clean orphaned temp files from crashes
                }
            }
            totalBytes.set(sum)
            if (sum > maxBytes) {
                evictLruLocked((maxBytes * 85L) / 100L)
            }
        }
    }

    private fun evictLruLocked(targetBytes: Long) {
        val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".tpcm") } ?: return
        files.sortBy { it.lastModified() }
        var current = files.sumOf { it.length() }
        for (file in files) {
            if (current <= targetBytes) break
            val len = file.length()
            if (file.delete()) {
                current -= len
            }
        }
        totalBytes.set(current.coerceAtLeast(0L))
    }
}

// ============================================================================
// SUBSYSTEM 5: CLICK-FREE PCM DSP PROCESSOR
// ============================================================================

internal class PcmDspProcessor(private val config: EngineConfig) {

    data class LevelReading(val rms: Float, val peak: Float)

    /**
     * Detects sherpa-onnx #3754 ARM INT8 rail-pinned garbage outputs where
     * samples stick near +/-1.0 or saturate DC bias instead of speech.
     */
    fun isRailPinnedOrDegenerate(floats: FloatArray): Boolean {
        if (floats.size < 160) return true
        var pinned = 0
        var nonFinite = 0
        var sum = 0.0
        val step = if (floats.size > 4096) 2 else 1
        var inspected = 0
        var i = 0
        while (i < floats.size) {
            val v = floats[i]
            if (!v.isFinite()) nonFinite++
            else {
                if (abs(v) >= 0.985f) pinned++
                sum += v.toDouble()
            }
            inspected++
            i += step
        }
        if (inspected == 0 || nonFinite > 0) return true
        val pinnedFrac = pinned.toDouble() / inspected.toDouble()
        val dcMean = abs(sum / inspected.toDouble())
        return pinnedFrac >= 0.22 || dcMean >= 0.45
    }

    /**
     * Ultra-lightweight 2-pole biquad notch filter at sampleRate/5 (4800 Hz at 24 kHz)
     * to suppress the sherpa-onnx #4590 iSTFT quantization tone on unpatched generic
     * INT8 Kokoro models without affecting voice clarity.
     */
    fun applyIstftDeWhineNotchInPlace(floats: FloatArray, sampleRate: Int) {
        if (floats.size < 64 || sampleRate < 16000) return
        val notchFreq = sampleRate / 5.0 // 4800 Hz for 24 kHz Kokoro
        val w0 = 2.0 * Math.PI * notchFreq / sampleRate.toDouble()
        val cosW0 = kotlin.math.cos(w0)
        val alpha = kotlin.math.sin(w0) / (2.0 * 28.0) // narrow Q=28 notch
        val b0 = 1.0
        val b1 = -2.0 * cosW0
        val b2 = 1.0
        val a0 = 1.0 + alpha
        val a1 = -2.0 * cosW0
        val a2 = 1.0 - alpha

        val nb0 = b0 / a0; val nb1 = b1 / a0; val nb2 = b2 / a0
        val na1 = a1 / a0; val na2 = a2 / a0
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in floats.indices) {
            val x0 = floats[i].toDouble()
            val y0 = nb0 * x0 + nb1 * x1 + nb2 * x2 - na1 * y1 - na2 * y2
            x2 = x1; x1 = x0
            y2 = y1; y1 = y0
            floats[i] = y0.toFloat()
        }
    }


    /**
     * Converts ONNX FloatArray [-1..1] to compact PCM16 ShortArray with:
     * - Trim leading/trailing dead silence (> -52dB) for tight sentence pacing
     * - Optional gentle RMS loudness normalization
     * - Soft-knee tanh limiter to avoid digital clipping
     * - 6ms fade-in & fade-out edge ramps to eliminate AudioTrack clicks
     */
    fun floatToProcessedPcm16(floats: FloatArray, sampleRate: Int): ShortArray {
        if (floats.isEmpty()) return ShortArray(0)

        // 1. Trim excessive silence margins while keeping 18ms breath room
        val pad = ((sampleRate * 18L) / 1000L).toInt()
        val threshold = 0.0025f
        var start = 0
        while (start < floats.size && abs(floats[start]) < threshold) start++
        var end = floats.size - 1
        while (end > start && abs(floats[end]) < threshold) end--

        if (start >= end) {
            return ShortArray(min(floats.size, (sampleRate / 10).coerceAtLeast(160)))
        }
        start = max(0, start - pad)
        end = min(floats.size - 1, end + pad)
        val count = end - start + 1

        // 2. Compute RMS gain if enabled
        var gain = 1.0f
        if (config.enableRmsNormalization) {
            var sumSq = 0.0
            for (i in start..end) {
                val v = floats[i].toDouble()
                sumSq += v * v
            }
            val rms = sqrt(sumSq / count).toFloat()
            if (rms > 0.015f) {
                gain = (config.targetRmsLevel / rms).coerceIn(0.65f, 1.85f)
            }
        }

        // 3. Convert with soft limiter + edge fades
        val out = ShortArray(count)
        val fadeSamples = ((sampleRate.toLong() * config.fadeEdgeMs) / 1000L).toInt()
            .coerceIn(1, max(1, count / 4))

        for (i in 0 until count) {
            var sample = floats[start + i] * gain
            if (config.enableSoftLimiter && abs(sample) > 0.88f) {
                sample = tanh(sample.toDouble()).toFloat()
            } else {
                sample = sample.coerceIn(-1.0f, 1.0f)
            }

            if (i < fadeSamples) {
                sample *= i.toFloat() / fadeSamples.toFloat()
            } else if (i >= count - fadeSamples) {
                sample *= (count - 1 - i).toFloat() / fadeSamples.toFloat()
            }

            out[i] = (sample * 32767.0f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    fun generateSilencePcm16(sampleRate: Int, durationMs: Long): ShortArray {
        val count = ((sampleRate.toLong() * durationMs.coerceAtLeast(10L)) / 1000L).toInt()
        return ShortArray(count)
    }

    fun measureSliceLevel(samples: ShortArray, offset: Int, length: Int): LevelReading {
        if (length <= 0) return LevelReading(0f, 0f)
        var sumSq = 0.0
        var peak = 0
        val step = if (length > 512) 2 else 1 // subsample fast for low CPU
        var measured = 0
        var i = offset
        val limit = min(samples.size, offset + length)
        while (i < limit) {
            val s = samples[i].toInt()
            val a = abs(s)
            if (a > peak) peak = a
            val norm = s / 32768.0
            sumSq += norm * norm
            measured++
            i += step
        }
        val rms = if (measured > 0) sqrt(sumSq / measured).toFloat() else 0f
        val peakNorm = (peak / 32768.0f).coerceIn(0f, 1f)
        // Map RMS onto perceptual 0..1 bar height (-50dB..0dB)
        val db = if (rms > 1e-5f) (20.0 * log10(rms.toDouble())).toFloat() else -60f
        val perceptual = ((db + 50f) / 50f).coerceIn(0f, 1f)
        return LevelReading(rms = perceptual, peak = peakNorm)
    }
}

// ============================================================================
// SUBSYSTEM 6: AUDIO FOCUS & HEADPHONE UNPLUG ("BECOMING NOISY") CONTROLLER
// ============================================================================

internal class AudioSessionController(
    private val context: Context,
    private val policy: AudioFocusPolicy,
    private val onPauseRequested: (reason: String) -> Unit,
    private val onResumeRequested: () -> Unit,
    private val onDuckChanged: (ducked: Boolean) -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var hasFocus = false
    private var resumeOnFocusGain = false
    private var noisyReceiverRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                onPauseRequested("audio_becoming_noisy")
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                resumeOnFocusGain = false
                onDuckChanged(false)
                onPauseRequested("audio_focus_loss")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = true
                onDuckChanged(false)
                onPauseRequested("audio_focus_loss_transient")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (policy == AudioFocusPolicy.DUCK_AND_RESUME) {
                    onDuckChanged(true)
                } else {
                    resumeOnFocusGain = true
                    onPauseRequested("audio_focus_duck_pause")
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                onDuckChanged(false)
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    onResumeRequested()
                }
            }
        }
    }

    fun acquireForPlayback(): Boolean {
        registerNoisyReceiver()
        if (policy == AudioFocusPolicy.IGNORE) return true
        if (hasFocus) return true

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(policy == AudioFocusPolicy.STRICT_MEDIA)
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            )
        }
        hasFocus = (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        return hasFocus
    }

    fun releaseAfterStop() {
        unregisterNoisyReceiver()
        onDuckChanged(false)
        resumeOnFocusGain = false
        if (!hasFocus) return
        hasFocus = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        try {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(noisyReceiver, filter)
            }
            noisyReceiverRegistered = true
        } catch (_: Exception) {}
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        try {
            context.unregisterReceiver(noisyReceiver)
        } catch (_: Exception) {}
        noisyReceiverRegistered = false
    }
}

// ============================================================================
// SUBSYSTEM 7: ANDROID SYSTEM TTS FALLBACK ADAPTER
// ============================================================================

internal class AndroidTtsFallback(
    private val context: Context,
    private val onUtteranceDone: (utteranceId: String) -> Unit,
    private val onUtteranceError: (utteranceId: String, msg: String) -> Unit
) {
    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var ready = false

    fun ensureInitialized(onReady: (Boolean) -> Unit) {
        if (ready && tts != null) {
            onReady(true)
            return
        }
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale.US
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            if (utteranceId != null) onUtteranceDone(utteranceId)
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId != null) onUtteranceError(utteranceId, "Android TTS error")
                        }
                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId != null) onUtteranceError(utteranceId, "Android TTS error $errorCode")
                        }
                    })
                    ready = true
                    onReady(true)
                } else {
                    ready = false
                    onReady(false)
                }
            }
        } catch (_: Exception) {
            ready = false
            onReady(false)
        }
    }

    fun speak(text: String, speed: Float, utteranceId: String) {
        val engine = tts ?: return
        if (!ready) return
        engine.setSpeechRate(speed.coerceIn(0.5f, 2.25f))
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stop() {
        try {
            tts?.stop()
        } catch (_: Exception) {}
    }

    fun release() {
        ready = false
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
    }
}

// ============================================================================
// MAIN ENGINE: PiperEngine (Kokoro v0.19 + Piper VITS + Hardware-Clock Player)
// ============================================================================

class PiperEngine(
    context: Context,
    private val config: EngineConfig = EngineConfig()
) {
    companion object {
        private const val TAG = "PiperEngine"

        @Volatile
        private var sharedInstance: PiperEngine? = null

        /**
         * Process-wide singleton accessor so Activity rotations or fullscreen
         * transitions never duplicate 300MB–800MB native Kokoro models in RAM.
         */
        fun getInstance(context: Context, config: EngineConfig = EngineConfig()): PiperEngine {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: PiperEngine(context.applicationContext, config).also {
                    sharedInstance = it
                }
            }
        }
    }

    private sealed class QueuedAudioFrame {
        data class Chunk(
            val epoch: Long,
            val sessionId: Long,
            val segmentIndex: Int,
            val atomIndexInSegment: Int,
            val totalAtomsInSegment: Int,
            val bulletIndex: Int,
            val stageIndex: Int,
            val displayClause: String,
            val clauseWordOffset: Int = 0,
            val sampleRate: Int,
            val samples: ShortArray,
            val startOffsetSamples: Int = 0,
            val isSilence: Boolean = false
        ) : QueuedAudioFrame()

        data class EndOfStream(val epoch: Long, val sessionId: Long) : QueuedAudioFrame()
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<EngineListener>()

    private val memoryMonitor = MemoryBudgetMonitor(appContext, config)
    private val modelResolver = ModelResolver(appContext, config)
    private val preprocessor = SpeechTextPreprocessor(config)
    private val dsp = PcmDspProcessor(config)
    private val syncClock = VoiceSyncClock()
    @Volatile private var currentWordIndex: Int = -1
    @Volatile private var currentWord: String = ""
    @Volatile private var lastAudioLatencyMs: Long = 0L
    @Volatile private var lastHwSynced: Boolean = false
    @Volatile private var abLoopStartMs: Long = -1L
    @Volatile private var abLoopEndMs: Long = -1L
    private val diskCache = DiskPcmLruCache(
        cacheDir = File(appContext.cacheDir, "tutor_tts_pcm16_v2"),
        maxBytes = config.diskCacheMaxBytes
    )

    // Strictly isolated single-thread actors
    private val synthExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tutor-tts-synth").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }
    private val playExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tutor-tts-audio").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY - 1
        }
    }
    private val watchdogExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "tutor-tts-watchdog").apply { isDaemon = true }
    }

    // Native TTS state — touched ONLY on synthExecutor
    private var nativeTts: OfflineTts? = null

    // Playback state — synchronized via atomics & stateLock
    private val stateLock = ReentrantLock()
    private val pauseLock = Object()
    private val playbackEpoch = AtomicLong(0L)
    private val sessionCounter = AtomicLong(0L)
    private val isPaused = AtomicBoolean(false)
    private val isReleased = AtomicBoolean(false)
    private val isBuffering = AtomicBoolean(false)
    private val isDucked = AtomicBoolean(false)

    // Strictly bounded queue: current chunk + 1 prefetched chunk (NEVER whole lesson!)
    private val audioQueue = ArrayBlockingQueue<QueuedAudioFrame>(config.maxPrefetchChunks.coerceIn(1, 3))

    // AudioTrack owned by playExecutor (pause/flush safely synchronized)
    private val trackLock = ReentrantLock()
    @Volatile private var audioTrack: AudioTrack? = null
    @Volatile private var activeSampleRate: Int = 24000

    // Runtime configuration & descriptor
    @Volatile private var activeDescriptor: ModelDescriptor? = null
    @Volatile private var activeBackend: TtsBackend = TtsBackend.NONE
    @Volatile private var engineState: EngineState = EngineState.UNINITIALIZED
    @Volatile private var numSpeakers: Int = 1
    @Volatile private var speakerId: Int = 0
    @Volatile private var playbackSpeed: Float = config.defaultSpeed
    @Volatile private var volumeLevel: Float = config.defaultVolume
    @Volatile private var lastError: EngineError? = null

    // Active scene / queue timeline state
    @Volatile private var compiledSegments: List<CompiledSegment> = emptyList()
    @Volatile private var segmentObservedDurationsMs: LongArray = LongArray(0)
    @Volatile private var currentSegmentIndex: Int = 0
    @Volatile private var currentAtomIndex: Int = 0
    @Volatile private var currentSegmentPositionMs: Long = 0L
    @Volatile private var currentSegmentDurationMs: Long = 0L
    @Volatile private var currentActiveClause: String = ""

    private var idleUnloadFuture: ScheduledFuture<*>? = null
    private val activeAndroidFallback = AtomicBoolean(false)
    private val androidFallbackQueueIdx = AtomicInteger(0)

    private val audioSessionController = AudioSessionController(
        context = appContext,
        policy = config.audioFocusPolicy,
        onPauseRequested = { reason ->
            Log.i(TAG, "System requested pause: $reason")
            if (engineState == EngineState.PLAYING || engineState == EngineState.BUFFERING) {
                pause()
            }
        },
        onResumeRequested = {
            if (engineState == EngineState.PAUSED) {
                resume()
            }
        },
        onDuckChanged = { ducked ->
            isDucked.set(ducked)
            applyTrackVolume()
        }
    )

    private val androidFallback = AndroidTtsFallback(
        context = appContext,
        onUtteranceDone = { utteranceId ->
            handleAndroidFallbackDone(utteranceId)
        },
        onUtteranceError = { _, msg ->
            reportError(EngineError("ANDROID_TTS_ERR", msg, recoverable = true))
        }
    )

    // ------------------------------------------------------------------------
    // LISTENER MANAGEMENT
    // ------------------------------------------------------------------------

    fun addListener(listener: EngineListener) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: EngineListener) {
        listeners.remove(listener)
    }

    // ------------------------------------------------------------------------
    // INITIALIZATION & MODEL LOADING (NON-BLOCKING)
    // ------------------------------------------------------------------------

    fun discoverAvailableModels(extraDirs: List<File> = emptyList()): List<ModelDescriptor> {
        return modelResolver.discoverModels(extraDirs)
    }

    /**
     * Loads a specific model directory or auto-discovers the best Kokoro/Piper model.
     * Safe to call from UI thread; all heavy ONNX initialization happens on synthExecutor.
     */
    fun initializeAsync(
        modelDir: File? = null,
        preferredSpeakerId: Int? = null,
        preferredSpeed: Float? = null,
        onComplete: ((Boolean, ModelDescriptor?) -> Unit)? = null
    ) {
        if (isReleased.get()) {
            onComplete?.invoke(false, null)
            return
        }
        if (preferredSpeakerId != null) speakerId = preferredSpeakerId.coerceAtLeast(0)
        if (preferredSpeed != null) playbackSpeed = preferredSpeed.coerceIn(config.minSpeed, config.maxSpeed)

        cancelIdleUnloadTimer()
        transitionState(EngineState.INITIALIZING)

        synthExecutor.execute {
            if (isReleased.get()) return@execute
            try {
                val descriptor = if (modelDir != null) {
                    modelResolver.resolveExplicitDirectory(modelDir)
                } else {
                    modelResolver.discoverModels().firstOrNull()
                }

                if (descriptor == null) {
                    handleFallbackOrMissingModel(
                        reason = "No Kokoro or Piper model files found in app storage.",
                        onComplete = onComplete
                    )
                    return@execute
                }

                // Skip redundant reload if exact same model is already live
                if (nativeTts != null && activeDescriptor?.signature == descriptor.signature) {
                    transitionState(EngineState.READY)
                    notifyMain { onComplete?.invoke(true, descriptor) }
                    return@execute
                }

                releaseNativeTtsOnSynthThread()

                val memBefore = memoryMonitor.snapshot()
                val threads = memoryMonitor.recommendedThreads(descriptor.backend, descriptor.isInt8)
                Log.i(
                    TAG,
                    "Loading ${descriptor.displayName} | size=${descriptor.modelSizeBytes / (1024 * 1024)}MB | " +
                        "threads=$threads | availRam=${memBefore.availRamMb}MB | nativeHeap=${memBefore.nativeHeapMb}MB"
                )

                // Guard against loading FP32 Kokoro when system is already critically low on memory
                if (descriptor.backend == TtsBackend.KOKORO && !descriptor.isInt8 && memBefore.availRamMb in 1L..240L) {
                    reportError(
                        EngineError(
                            code = "LOW_MEMORY_FP32_WARNING",
                            message = "Low free RAM (${memBefore.availRamMb} MB) for FP32 Kokoro. Switch to model.int8.onnx for crash-free playback.",
                            recoverable = true
                        )
                    )
                }

                val sherpaConfig = modelResolver.buildSherpaConfig(descriptor, threads)
                val engine = OfflineTts(assetManager = null, config = sherpaConfig)

                nativeTts = engine
                activeDescriptor = descriptor
                activeBackend = descriptor.backend
                preprocessor.loadPronunciationsFromDir(descriptor.rootDir)
                activeSampleRate = engine.sampleRate().coerceIn(8000, 96000)
                numSpeakers = engine.numSpeakers().coerceAtLeast(1)
                speakerId = speakerId.coerceIn(0, numSpeakers - 1)
                activeAndroidFallback.set(false)
                lastError = null

                val memAfter = memoryMonitor.snapshot()
                Log.i(
                    TAG,
                    "Loaded ${descriptor.displayName} | sr=$activeSampleRate | speakers=$numSpeakers | " +
                        "nativeHeap=${memAfter.nativeHeapMb}MB"
                )

                transitionState(EngineState.READY)
                scheduleIdleUnloadTimer()
                notifyMain { onComplete?.invoke(true, descriptor) }
            } catch (t: Throwable) {
                Log.e(TAG, "Native TTS init failed", t)
                releaseNativeTtsOnSynthThread()
                reportError(
                    EngineError(
                        code = "NATIVE_INIT_FAILED",
                        message = "Failed to load neural TTS model: ${t.message ?: t.javaClass.simpleName}",
                        recoverable = true,
                        causeSummary = t.javaClass.simpleName
                    )
                )
                handleFallbackOrMissingModel(
                    reason = "Native init failed (${t.javaClass.simpleName}); falling back to Android TTS.",
                    onComplete = onComplete
                )
            }
        }
    }

    private fun handleFallbackOrMissingModel(
        reason: String,
        onComplete: ((Boolean, ModelDescriptor?) -> Unit)?
    ) {
        if (!config.enableAndroidFallback) {
            activeBackend = TtsBackend.NONE
            transitionState(EngineState.ERROR)
            notifyMain { onComplete?.invoke(false, null) }
            return
        }
        Log.w(TAG, reason)
        androidFallback.ensureInitialized { ok ->
            if (ok) {
                activeBackend = TtsBackend.ANDROID_FALLBACK
                activeAndroidFallback.set(true)
                numSpeakers = 1
                transitionState(EngineState.READY)
                notifyMain { onComplete?.invoke(true, null) }
            } else {
                activeBackend = TtsBackend.NONE
                transitionState(EngineState.ERROR)
                notifyMain { onComplete?.invoke(false, null) }
            }
        }
    }

    // ------------------------------------------------------------------------
    // PLAYBACK COMMANDS (NON-BLOCKING, INSTANT RESPONSE)
    // ------------------------------------------------------------------------

    /**
     * Convenience entry point to speak a single text string.
     */
    fun speakText(text: String, speed: Float = playbackSpeed, sid: Int = speakerId): Long {
        val seg = NarrationSegment(index = 0, text = text, bullet = -1, stage = 0)
        return speakSegments(listOf(seg), startSegmentIndex = 0, speed = speed, sid = sid)
    }

    /**
     * Main Tutorpack v2 entry point: plays a scene's `segments[]` list starting at
     * [startSegmentIndex] (and optional [startOffsetMs] within that segment).
     * Returns the monotonic `sessionId` for UI event correlation.
     */
    fun speakSegments(
        segments: List<NarrationSegment>,
        startSegmentIndex: Int = 0,
        startOffsetMs: Long = 0L,
        speed: Float = playbackSpeed,
        sid: Int = speakerId
    ): Long {
        if (isReleased.get() || segments.isEmpty()) return sessionCounter.get()

        cancelIdleUnloadTimer()
        playbackSpeed = speed.coerceIn(config.minSpeed, config.maxSpeed)
        speakerId = sid.coerceIn(0, max(0, numSpeakers - 1))

        val compiled = preprocessor.compileSegments(segments, playbackSpeed)
        val clampedStart = startSegmentIndex.coerceIn(0, compiled.lastIndex)

        stateLock.withLock {
            compiledSegments = compiled
            segmentObservedDurationsMs = LongArray(compiled.size) { i -> compiled[i].estimatedDurationMs }
            currentSegmentIndex = clampedStart
            currentAtomIndex = 0
            currentSegmentPositionMs = startOffsetMs.coerceAtLeast(0L)
            currentSegmentDurationMs = compiled[clampedStart].estimatedDurationMs
            currentActiveClause = ""
        }

        return startPipelineFrom(clampedStart, startOffsetMs.coerceAtLeast(0L))
    }

    /**
     * Speaks segments passed directly as a JSON array string from WebView JavascriptInterface.
     */
    fun speakSegmentsJson(
        segmentsJson: String,
        startSegmentIndex: Int = 0,
        speed: Float = playbackSpeed,
        sid: Int = speakerId
    ): Long {
        return try {
            val segments = NarrationSegment.fromJsonArray(segmentsJson)
            speakSegments(segments, startSegmentIndex, 0L, speed, sid)
        } catch (e: Exception) {
            reportError(EngineError("INVALID_SEGMENTS_JSON", "Malformed segments JSON: ${e.message}"))
            sessionCounter.get()
        }
    }

    /**
     * Pauses playback immediately (<10ms) while preserving exact sample position
     * so [resume] continues seamlessly without restarting the sentence.
     */
    fun pause() {
        if (isReleased.get()) return
        if (engineState != EngineState.PLAYING && engineState != EngineState.BUFFERING) return

        isPaused.set(true)
        if (activeAndroidFallback.get()) {
            androidFallback.stop()
        } else {
            trackLock.withLock {
                audioTrack?.let { track ->
                    try {
                        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                            track.pause()
                        }
                    } catch (_: IllegalStateException) {}
                }
            }
        }
        transitionState(EngineState.PAUSED)
        scheduleIdleUnloadTimer()
    }

    /**
     * Resumes from exact paused sample offset. Transparently reloads Kokoro if
     * the idle memory watchdog had unloaded the native model while paused.
     */
    fun resume() {
        if (isReleased.get()) return
        if (compiledSegments.isEmpty()) return

        cancelIdleUnloadTimer()

        if (engineState == EngineState.IDLE_UNLOADED) {
            val resumeSeg = currentSegmentIndex
            val resumePos = currentSegmentPositionMs
            initializeAsync(activeDescriptor?.rootDir) { ok, _ ->
                if (ok) startPipelineFrom(resumeSeg, resumePos)
            }
            return
        }

        if (activeAndroidFallback.get()) {
            isPaused.set(false)
            startAndroidFallbackFrom(currentSegmentIndex)
            return
        }

        if (isPaused.compareAndSet(true, false)) {
            audioSessionController.acquireForPlayback()
            trackLock.withLock {
                audioTrack?.let { track ->
                    try {
                        if (track.playState == AudioTrack.PLAYSTATE_PAUSED) {
                            track.play()
                        }
                    } catch (_: IllegalStateException) {}
                }
            }
            synchronized(pauseLock) {
                pauseLock.notifyAll()
            }
            transitionState(if (isBuffering.get()) EngineState.BUFFERING else EngineState.PLAYING)
        } else if (engineState == EngineState.READY) {
            startPipelineFrom(currentSegmentIndex, currentSegmentPositionMs)
        }
    }

    fun togglePlayPause(): Boolean {
        return when (engineState) {
            EngineState.PLAYING, EngineState.BUFFERING -> {
                pause()
                false
            }
            EngineState.PAUSED, EngineState.IDLE_UNLOADED, EngineState.READY -> {
                resume()
                true
            }
            else -> false
        }
    }

    fun stop() {
        if (isReleased.get()) return
        invalidateEpochAndFlushTrack()
        androidFallback.stop()
        audioSessionController.releaseAfterStop()
        isPaused.set(false)
        isBuffering.set(false)
        synchronized(pauseLock) { pauseLock.notifyAll() }
        if (engineState != EngineState.UNINITIALIZED && engineState != EngineState.IDLE_UNLOADED) {
            transitionState(EngineState.READY)
        }
        scheduleIdleUnloadTimer()
    }

    // ------------------------------------------------------------------------
    // YOUTUBE-GRADE SEEKING, SKIPPING, SPEED & VOLUME CONTROLS
    // ------------------------------------------------------------------------

    fun seekToSegment(segmentIndex: Int, offsetMs: Long = 0L): Long {
        val segs = compiledSegments
        if (segs.isEmpty()) return sessionCounter.get()
        val target = segmentIndex.coerceIn(0, segs.lastIndex)
        val clampedOffset = offsetMs.coerceIn(0L, max(0L, segs[target].estimatedDurationMs - 100L))
        return startPipelineFrom(target, clampedOffset)
    }

    fun skipNextSegment(): Long {
        val segs = compiledSegments
        if (segs.isEmpty()) return sessionCounter.get()
        val next = (currentSegmentIndex + 1).coerceAtMost(segs.lastIndex)
        return seekToSegment(next, 0L)
    }

    fun skipPreviousSegment(): Long {
        val segs = compiledSegments
        if (segs.isEmpty()) return sessionCounter.get()
        // YouTube-style: if > 2.2s into segment, restart current segment; else go to previous
        val target = if (currentSegmentPositionMs > 2200L) {
            currentSegmentIndex
        } else {
            (currentSegmentIndex - 1).coerceAtLeast(0)
        }
        return seekToSegment(target, 0L)
    }

    /**
     * Seeks relative to current scene timeline position (e.g., -10_000L or +10_000L ms).
     */
    fun seekByMs(deltaMs: Long): Long {
        val segs = compiledSegments
        if (segs.isEmpty()) return sessionCounter.get()
        val currentSceneMs = computeScenePositionMs()
        val totalSceneMs = computeSceneDurationMs()
        val targetSceneMs = (currentSceneMs + deltaMs).coerceIn(0L, max(0L, totalSceneMs - 150L))
        return seekToScenePositionMs(targetSceneMs)
    }

    /**
     * Seeks by normalized scrub bar fraction [0.0f..1.0f] across the entire active scene.
     */
    fun seekToSceneFraction(fraction: Float): Long {
        val totalMs = computeSceneDurationMs()
        if (totalMs <= 0L) return sessionCounter.get()
        val targetMs = (totalMs * fraction.coerceIn(0f, 1f)).toLong()
        return seekToScenePositionMs(targetMs)
    }

    fun seekToScenePositionMs(targetSceneMs: Long): Long {
        val segs = compiledSegments
        if (segs.isEmpty()) return sessionCounter.get()

        var acc = 0L
        for (i in segs.indices) {
            val dur = segmentDurationAt(i)
            if (targetSceneMs < acc + dur || i == segs.lastIndex) {
                val offsetInSeg = (targetSceneMs - acc).coerceIn(0L, max(0L, dur - 100L))
                return startPipelineFrom(i, offsetInSeg)
            }
            acc += dur
        }
        return sessionCounter.get()
    }

    fun setSpeed(newSpeed: Float) {
        val clamped = ((newSpeed.coerceIn(config.minSpeed, config.maxSpeed) * 20f).roundToInt() / 20f)
        if (abs(clamped - playbackSpeed) < 0.01f) return
        playbackSpeed = clamped

        val wasActive = engineState == EngineState.PLAYING || engineState == EngineState.BUFFERING
        val segs = compiledSegments
        if (segs.isNotEmpty()) {
            val rawSegments = segs.map { it.segment }
            val recompiled = preprocessor.compileSegments(rawSegments, playbackSpeed)
            val ratio = if (currentSegmentDurationMs > 0L) {
                currentSegmentPositionMs.toFloat() / currentSegmentDurationMs.toFloat()
            } else 0f

            stateLock.withLock {
                compiledSegments = recompiled
                segmentObservedDurationsMs = LongArray(recompiled.size) { i -> recompiled[i].estimatedDurationMs }
            }

            if (wasActive) {
                val targetIdx = currentSegmentIndex.coerceIn(0, recompiled.lastIndex)
                val targetOffset = (recompiled[targetIdx].estimatedDurationMs * ratio).toLong()
                startPipelineFrom(targetIdx, targetOffset)
                return
            }
        }
        dispatchSnapshot()
    }

    fun setSyncOffsetMs(offsetMs: Int) {
        syncClock.setManualOffsetMs(offsetMs)
        dispatchSnapshot()
    }

    fun getSyncOffsetMs(): Int = syncClock.getManualOffsetMs()

    fun setAbLoop(startMs: Long, endMs: Long) {
        if (startMs >= 0L && endMs > startMs + 400L) {
            abLoopStartMs = startMs
            abLoopEndMs = endMs
        } else {
            abLoopStartMs = -1L
            abLoopEndMs = -1L
        }
        dispatchSnapshot()
    }

    fun clearAbLoop() {
        abLoopStartMs = -1L
        abLoopEndMs = -1L
        dispatchSnapshot()
    }

    fun setVolume(newVolume: Float) {
        volumeLevel = newVolume.coerceIn(0.0f, 1.0f)
        applyTrackVolume()
        dispatchSnapshot()
    }

    fun setSpeakerId(newSpeakerId: Int) {
        val clamped = newSpeakerId.coerceIn(0, max(0, numSpeakers - 1))
        if (clamped == speakerId) return
        speakerId = clamped
        val wasActive = engineState == EngineState.PLAYING || engineState == EngineState.BUFFERING
        if (wasActive && compiledSegments.isNotEmpty()) {
            startPipelineFrom(currentSegmentIndex, currentSegmentPositionMs)
        } else {
            dispatchSnapshot()
        }
    }

    // ------------------------------------------------------------------------
    // MEMORY LIFECYCLE & TELEMETRY
    // ------------------------------------------------------------------------

    /**
     * Call from MainActivity.onTrimMemory(level). Proactively sheds buffers and
     * unloads idle native ONNX models before Android's Low Memory Killer sends SIGKILL.
     */
    fun onTrimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                Log.w(TAG, "onTrimMemory CRITICAL ($level): trimming cache & unloading if idle")
                diskCache.trimToFraction(0.4f)
                if (engineState != EngineState.PLAYING) {
                    unloadNativeModelKeepConfig()
                }
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                Log.w(TAG, "onTrimMemory LOW ($level): trimming cache")
                diskCache.trimToFraction(0.7f)
            }
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                if (engineState == EngineState.PAUSED || engineState == EngineState.READY) {
                    scheduleIdleUnloadTimer(overrideDelayMs = 45_000L)
                }
            }
        }
    }

    fun clearDiskCache() {
        diskCache.clearAll()
        dispatchSnapshot()
    }

    fun getSnapshot(): PlaybackSnapshot {
        val mem = memoryMonitor.snapshot()
        val segs = compiledSegments
        val segIdx = currentSegmentIndex.coerceIn(0, max(0, segs.lastIndex))
        val activeSeg = segs.getOrNull(segIdx)?.segment
        val segDur = currentSegmentDurationMs.coerceAtLeast(1L)
        val segPos = currentSegmentPositionMs.coerceIn(0L, segDur)
        val sceneDur = computeSceneDurationMs().coerceAtLeast(1L)
        val scenePos = computeScenePositionMs().coerceIn(0L, sceneDur)

        return PlaybackSnapshot(
            sessionId = sessionCounter.get(),
            state = engineState,
            backend = activeBackend,
            modelName = activeDescriptor?.displayName ?: activeBackend.wireName,
            isInt8Model = activeDescriptor?.isInt8 ?: false,
            segmentIndex = segIdx,
            segmentCount = segs.size,
            bulletIndex = activeSeg?.bullet ?: -1,
            stageIndex = activeSeg?.stage ?: 0,
            segmentPositionMs = segPos,
            segmentDurationMs = segDur,
            segmentFraction = (segPos.toFloat() / segDur.toFloat()).coerceIn(0f, 1f),
            scenePositionMs = scenePos,
            sceneDurationMs = sceneDur,
            sceneFraction = (scenePos.toFloat() / sceneDur.toFloat()).coerceIn(0f, 1f),
            speed = playbackSpeed,
            volume = volumeLevel,
            speakerId = speakerId,
            numSpeakers = numSpeakers,
            speakerLabels = activeDescriptor?.speakerLabels ?: emptyList(),
            isBundledModel = activeDescriptor?.isBundled ?: false,
            sampleRate = activeSampleRate,
            isBuffering = isBuffering.get(),
            cacheHits = diskCache.hitCount(),
            cacheMisses = diskCache.missCount(),
            cacheDiskBytes = diskCache.currentBytes(),
            nativeHeapMb = mem.nativeHeapMb,
            lowMemoryWarning = mem.isLowMemory,
            activeSubChunkText = currentActiveClause,
            activeWordIndex = currentWordIndex,
            activeWord = currentWord,
            audioLatencyMs = lastAudioLatencyMs,
            syncOffsetMs = syncClock.getManualOffsetMs(),
            hwTimestampSynced = lastHwSynced,
            abLoopStartMs = abLoopStartMs,
            abLoopEndMs = abLoopEndMs,
            lastError = lastError
        )
    }

    fun getSnapshotJson(): String = getSnapshot().toJson().toString()

    /**
     * Permanently shuts down executors, AudioTrack, and native ONNX memory.
     * Call only on Application exit (not Activity rotation).
     */
    fun release() {
        if (!isReleased.compareAndSet(false, true)) return
        cancelIdleUnloadTimer()
        invalidateEpochAndFlushTrack()
        audioSessionController.releaseAfterStop()
        androidFallback.release()

        synchronized(pauseLock) { pauseLock.notifyAll() }

        playExecutor.execute { releaseAudioTrackLocked() }
        synthExecutor.execute { releaseNativeTtsOnSynthThread() }

        playExecutor.shutdown()
        synthExecutor.shutdown()
        watchdogExecutor.shutdownNow()
        engineState = EngineState.RELEASED
        listeners.clear()
        synchronized(Companion) {
            if (sharedInstance === this) sharedInstance = null
        }
    }

    // ------------------------------------------------------------------------
    // INTERNAL PIPELINE: PRODUCER (synthExecutor) -> BOUNDED QUEUE -> CONSUMER (playExecutor)
    // ------------------------------------------------------------------------

    private fun startPipelineFrom(startSegmentIndex: Int, startOffsetMs: Long): Long {
        if (isReleased.get()) return sessionCounter.get()

        val mySession = sessionCounter.incrementAndGet()
        val myEpoch = invalidateEpochAndFlushTrack()
        isPaused.set(false)
        synchronized(pauseLock) { pauseLock.notifyAll() }

        currentSegmentIndex = startSegmentIndex
        currentSegmentPositionMs = startOffsetMs
        currentSegmentDurationMs = segmentDurationAt(startSegmentIndex)

        audioSessionController.acquireForPlayback()

        if (activeAndroidFallback.get()) {
            startAndroidFallbackFrom(startSegmentIndex)
            return mySession
        }

        // Lazy reload if model was unloaded during idle timeout
        if (nativeTts == null) {
            val targetDir = activeDescriptor?.rootDir
            isBuffering.set(true)
            transitionState(EngineState.BUFFERING)
            initializeAsync(targetDir) { ok, _ ->
                if (ok && playbackEpoch.get() == myEpoch) {
                    if (activeAndroidFallback.get()) {
                        startAndroidFallbackFrom(startSegmentIndex)
                    } else {
                        launchProducerAndConsumer(myEpoch, mySession, startSegmentIndex, startOffsetMs)
                    }
                }
            }
            return mySession
        }

        launchProducerAndConsumer(myEpoch, mySession, startSegmentIndex, startOffsetMs)
        return mySession
    }

    private fun launchProducerAndConsumer(
        myEpoch: Long,
        mySession: Long,
        startSegmentIndex: Int,
        startOffsetMs: Long
    ) {
        val segmentsSnapshot = compiledSegments
        if (segmentsSnapshot.isEmpty() || startSegmentIndex !in segmentsSnapshot.indices) {
            transitionState(EngineState.READY)
            return
        }

        val speedSnap = playbackSpeed
        val speakerSnap = speakerId
        val modelSig = activeDescriptor?.signature ?: "unknown"

        isBuffering.set(true)
        transitionState(EngineState.BUFFERING)

        // PRODUCER: Strictly 1 micro-chunk synthesized at a time on synthExecutor.
        // Uses synchronous nativeTts.generate() to avoid sherpa-onnx JNI callback SIGABRT bugs.
        synthExecutor.execute {
            val engine = nativeTts
            if (engine == null || playbackEpoch.get() != myEpoch || isReleased.get()) return@execute

            val sr = activeSampleRate
            try {
                for (segIdx in startSegmentIndex until segmentsSnapshot.size) {
                    if (playbackEpoch.get() != myEpoch || isReleased.get()) return@execute

                    val compiled = segmentsSnapshot[segIdx]
                    var remainingSkipMs = if (segIdx == startSegmentIndex) startOffsetMs else 0L

                    for (atomIdx in compiled.atoms.indices) {
                        if (playbackEpoch.get() != myEpoch || isReleased.get()) return@execute

                        // Pause-aware backpressure: do not synthesize ahead while paused
                        while (isPaused.get() && playbackEpoch.get() == myEpoch && !isReleased.get()) {
                            synchronized(pauseLock) {
                                try {
                                    pauseLock.wait(120L)
                                } catch (_: InterruptedException) {
                                    return@execute
                                }
                            }
                        }
                        if (playbackEpoch.get() != myEpoch || isReleased.get()) return@execute

                        val atom = compiled.atoms[atomIdx]
                        val pcm: ShortArray
                        val clauseLabel: String
                        val isSilenceAtom: Boolean

                        when (atom) {
                            is SpeechAtom.Silence -> {
                                if (remainingSkipMs >= atom.durationMs) {
                                    remainingSkipMs -= atom.durationMs
                                    continue
                                }
                                val effectiveMs = (atom.durationMs - remainingSkipMs).coerceAtLeast(20L)
                                remainingSkipMs = 0L
                                pcm = dsp.generateSilencePcm16(sr, effectiveMs)
                                clauseLabel = ""
                                isSilenceAtom = true
                            }

                            is SpeechAtom.Spoken -> {
                                // Fast skip whole atom if user scrubbed well past it
                                if (remainingSkipMs > atom.estimatedMs + 400L && atomIdx < compiled.atoms.lastIndex) {
                                    remainingSkipMs -= atom.estimatedMs
                                    continue
                                }

                                val cacheKey = diskCache.buildKey(modelSig, speakerSnap, speedSnap, atom.spokenText)
                                val cached = diskCache.get(cacheKey)
                                pcm = if (cached != null && cached.sampleRate == sr) {
                                    cached.samples
                                } else {
                                    // Synchronous single-chunk inference with #3754 ARM INT8 rail-pin retry + #4590 de-whine
                                    var generated = engine.generate(
                                        text = atom.spokenText,
                                        sid = speakerSnap,
                                        speed = speedSnap
                                    )
                                    if (playbackEpoch.get() != myEpoch || isReleased.get()) return@execute
                                    if (dsp.isRailPinnedOrDegenerate(generated.samples)) {
                                        Log.w(TAG, "Detected rail-pinned INT8 output (#3754); retrying chunk cleanly")
                                        val retryText = if (atom.spokenText.endsWith(".")) "${atom.spokenText} " else "${atom.spokenText}."
                                        generated = engine.generate(
                                            text = retryText,
                                            sid = speakerSnap,
                                            speed = (speedSnap * 1.015f).coerceIn(config.minSpeed, config.maxSpeed)
                                        )
                                        if (playbackEpoch.get() != myEpoch || isReleased.get()) return@execute
                                    }
                                    val samplesCopy = generated.samples
                                    val desc = activeDescriptor
                                    if (desc != null && desc.backend == TtsBackend.KOKORO && desc.isInt8 && !desc.convPostFp32Safe) {
                                        dsp.applyIstftDeWhineNotchInPlace(samplesCopy, generated.sampleRate)
                                    }
                                    val processed = if (dsp.isRailPinnedOrDegenerate(samplesCopy)) {
                                        dsp.generateSilencePcm16(generated.sampleRate, 240L)
                                    } else {
                                        dsp.floatToProcessedPcm16(samplesCopy, generated.sampleRate)
                                    }
                                    if (processed.size > sr / 5) {
                                        diskCache.put(cacheKey, generated.sampleRate, processed)
                                    }
                                    processed
                                }
                                clauseLabel = atom.displayClause
                                isSilenceAtom = false
                            }
                        }

                        if (pcm.isEmpty()) continue

                        var startOffsetSamples = 0
                        if (remainingSkipMs > 0L) {
                            val skipSamples = ((sr.toLong() * remainingSkipMs) / 1000L).toInt()
                            if (skipSamples >= pcm.size - (sr / 10) && atomIdx < compiled.atoms.lastIndex) {
                                remainingSkipMs -= (pcm.size * 1000L) / sr
                                continue
                            } else {
                                startOffsetSamples = skipSamples.coerceIn(0, max(0, pcm.size - 1))
                                remainingSkipMs = 0L
                            }
                        }

                        val frame = QueuedAudioFrame.Chunk(
                            epoch = myEpoch,
                            sessionId = mySession,
                            segmentIndex = segIdx,
                            atomIndexInSegment = atomIdx,
                            totalAtomsInSegment = compiled.atoms.size,
                            bulletIndex = compiled.segment.bullet,
                            stageIndex = compiled.segment.stage,
                            displayClause = clauseLabel,
                            clauseWordOffset = if (atom is SpeechAtom.Spoken) atom.clauseWordOffset else 0,
                            sampleRate = sr,
                            samples = pcm,
                            startOffsetSamples = startOffsetSamples,
                            isSilence = isSilenceAtom
                        )

                        // Bounded handoff: sleeps politely while consumer plays current chunk
                        while (playbackEpoch.get() == myEpoch && !isReleased.get()) {
                            if (audioQueue.offer(frame, 45L, TimeUnit.MILLISECONDS)) break
                        }
                    }
                }

                // Signal clean End-Of-Stream
                while (playbackEpoch.get() == myEpoch && !isReleased.get()) {
                    if (audioQueue.offer(QueuedAudioFrame.EndOfStream(myEpoch, mySession), 45L, TimeUnit.MILLISECONDS)) {
                        break
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Synthesis error in epoch=$myEpoch", t)
                reportError(
                    EngineError(
                        code = "SYNTHESIS_FAILED",
                        message = "Audio synthesis interrupted: ${t.message ?: t.javaClass.simpleName}",
                        recoverable = true,
                        causeSummary = t.javaClass.simpleName
                    )
                )
            }
        }

        // CONSUMER: Reuses a single AudioTrack, tracks exact sample position for smooth UI sync.
        playExecutor.execute {
            runPlaybackConsumerLoop(myEpoch, mySession, startOffsetMs)
        }
    }

    private fun runPlaybackConsumerLoop(myEpoch: Long, mySession: Long, initialOffsetMs: Long) {
        var activeSegIdx = -1
        var segStartOffsetMs = initialOffsetMs
        var segPlayedMs = initialOffsetMs
        var segBaseFrame = 0L
        var clockInitialized = false
        var lastProgressDispatchMs = 0L
        var lastWaveDispatchMs = 0L

        try {
            while (playbackEpoch.get() == myEpoch && !isReleased.get()) {
                val frame = audioQueue.poll(50L, TimeUnit.MILLISECONDS)
                if (frame == null) {
                    if (!isPaused.get() && !isBuffering.get() && playbackEpoch.get() == myEpoch) {
                        isBuffering.set(true)
                        transitionState(EngineState.BUFFERING)
                    }
                    continue
                }

                when (frame) {
                    is QueuedAudioFrame.EndOfStream -> {
                        if (frame.epoch != myEpoch) continue
                        if (activeSegIdx >= 0) {
                            updateObservedSegmentDuration(activeSegIdx, segPlayedMs)
                            val doneSeg = activeSegIdx
                            notifyMain { listeners.forEach { it.onSegmentCompleted(mySession, doneSeg) } }
                        }
                        isBuffering.set(false)
                        audioSessionController.releaseAfterStop()
                        transitionState(EngineState.READY)
                        notifyMain { listeners.forEach { it.onQueueCompleted(mySession) } }
                        scheduleIdleUnloadTimer()
                        return
                    }

                    is QueuedAudioFrame.Chunk -> {
                        if (frame.epoch != myEpoch) continue

                        // Transition segment boundary cleanly
                        if (frame.segmentIndex != activeSegIdx) {
                            if (activeSegIdx >= 0) {
                                updateObservedSegmentDuration(activeSegIdx, segPlayedMs)
                                val completedIdx = activeSegIdx
                                notifyMain { listeners.forEach { it.onSegmentCompleted(mySession, completedIdx) } }
                                segStartOffsetMs = 0L
                                segPlayedMs = 0L
                                segBaseFrame = syncClock.currentReading(audioTrack, frame.sampleRate).presentationFrame
                            }
                            activeSegIdx = frame.segmentIndex
                            currentSegmentIndex = activeSegIdx
                            currentSegmentDurationMs = segmentDurationAt(activeSegIdx)
                            val estDur = currentSegmentDurationMs
                            notifyMain {
                                listeners.forEach {
                                    it.onSegmentStarted(
                                        sessionId = mySession,
                                        segmentIndex = activeSegIdx,
                                        bulletIndex = frame.bulletIndex,
                                        stageIndex = frame.stageIndex,
                                        estimatedDurationMs = estDur
                                    )
                                }
                            }
                        }

                        currentAtomIndex = frame.atomIndexInSegment
                        if (frame.displayClause.isNotEmpty()) {
                            currentActiveClause = frame.displayClause
                        }

                        val track = ensureAudioTrackLocked(frame.sampleRate)
                        if (isBuffering.compareAndSet(true, false) && !isPaused.get()) {
                            transitionState(EngineState.PLAYING)
                        } else if (engineState != EngineState.PLAYING && !isPaused.get()) {
                            transitionState(EngineState.PLAYING)
                        }

                        if (!clockInitialized) {
                            syncClock.reset(track)
                            segBaseFrame = 0L
                            clockInitialized = true
                        }

                        val sliceSamples = ((frame.sampleRate.toLong() * config.audioWriteSliceMs) / 1000L)
                            .toInt()
                            .coerceIn(512, 4096)

                        var sampleCursor = frame.startOffsetSamples
                        val totalSamples = frame.samples.size
                        val chunkStartMs = segPlayedMs
                        val exactChunkDurMs = ((max(1, totalSamples - sampleCursor).toLong() * 1000L) / frame.sampleRate)
                        val wordTimeline = if (!frame.isSilence && frame.displayClause.isNotEmpty()) {
                            syncClock.buildWordTimeline(frame.displayClause, chunkStartMs, exactChunkDurMs)
                        } else emptyList()

                        while (sampleCursor < totalSamples && playbackEpoch.get() == myEpoch && !isReleased.get()) {
                            // Exact-sample pause gate
                            while (isPaused.get() && playbackEpoch.get() == myEpoch && !isReleased.get()) {
                                synchronized(pauseLock) {
                                    try {
                                        pauseLock.wait(80L)
                                    } catch (_: InterruptedException) {
                                        return
                                    }
                                }
                            }
                            if (playbackEpoch.get() != myEpoch || isReleased.get()) return

                            val toWrite = min(sliceSamples, totalSamples - sampleCursor)
                            val written = trackLock.withLock {
                                if (track.playState != AudioTrack.PLAYSTATE_PLAYING && !isPaused.get()) {
                                    try {
                                        track.play()
                                    } catch (_: IllegalStateException) {}
                                }
                                track.write(frame.samples, sampleCursor, toWrite, AudioTrack.WRITE_BLOCKING)
                            }

                            if (written <= 0) {
                                Thread.sleep(10L)
                                continue
                            }

                            sampleCursor += written
                            syncClock.recordWrittenFrames(written.toLong())

                            // Hardware presentation clock: compensates for AudioTrack & Bluetooth latency!
                            val clock = syncClock.currentReading(track, frame.sampleRate)
                            lastAudioLatencyMs = clock.estimatedLatencyMs
                            lastHwSynced = clock.usedHardwareTimestamp

                            val presentedInSegMs = segStartOffsetMs + ((max(0L, clock.presentationFrame - segBaseFrame) * 1000L) / frame.sampleRate)
                            val writtenSliceMs = (written * 1000L) / frame.sampleRate
                            segPlayedMs = if (clock.usedHardwareTimestamp) presentedInSegMs else (segPlayedMs + writtenSliceMs)
                            currentSegmentPositionMs = segPlayedMs

                            // Grow segment duration smoothly if actual audio exceeds estimate
                            if (segPlayedMs > currentSegmentDurationMs) {
                                currentSegmentDurationMs = segPlayedMs + 150L
                                updateObservedSegmentDuration(activeSegIdx, currentSegmentDurationMs)
                            }

                            // A-B Loop repeat boundary check (ideal for re-listening hard proofs/algorithms)
                            val loopA = abLoopStartMs
                            val loopB = abLoopEndMs
                            val scenePosNow = computeScenePositionMs()
                            if (loopA >= 0L && loopB > loopA + 400L && scenePosNow >= loopB) {
                                notifyMain { seekToScenePositionMs(loopA) }
                                return
                            }

                            val now = System.currentTimeMillis()
                            if (now - lastProgressDispatchMs >= config.progressDispatchIntervalMs) {
                                lastProgressDispatchMs = now
                                val segDur = currentSegmentDurationMs.coerceAtLeast(1L)
                                val segFrac = (segPlayedMs.toFloat() / segDur.toFloat()).coerceIn(0f, 1f)
                                val sceneDur = computeSceneDurationMs()
                                val clause = currentActiveClause
                                val wIdx = syncClock.activeWordIndexAt(wordTimeline, segPlayedMs)
                                val segWordIdx = if (wIdx >= 0) frame.clauseWordOffset + wIdx else -1
                                val wTxt = wordTimeline.getOrNull(wIdx)?.word ?: ""
                                currentWordIndex = wIdx
                                currentWord = wTxt
                                val latMs = lastAudioLatencyMs
                                val hwOk = lastHwSynced
                                notifyMain {
                                    listeners.forEach {
                                        it.onProgress(
                                            sessionId = mySession,
                                            segmentIndex = activeSegIdx,
                                            segmentPositionMs = segPlayedMs,
                                            segmentDurationMs = segDur,
                                            segmentFraction = segFrac,
                                            scenePositionMs = scenePosNow,
                                            sceneDurationMs = sceneDur,
                                            activeClause = clause,
                                            activeWordIndex = wIdx,
                                            segmentWordIndex = segWordIdx,
                                            activeWord = wTxt,
                                            audioLatencyMs = latMs,
                                            hwSynced = hwOk
                                        )
                                    }
                                }
                            }

                            if (!frame.isSilence && now - lastWaveDispatchMs >= config.waveformDispatchIntervalMs) {
                                lastWaveDispatchMs = now
                                val level = dsp.measureSliceLevel(frame.samples, sampleCursor - written, written)
                                notifyMain {
                                    listeners.forEach {
                                        it.onWaveformLevel(mySession, level.rms, level.peak)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Audio playback loop fault", t)
            reportError(
                EngineError(
                    code = "AUDIO_TRACK_ERROR",
                    message = "Audio output error: ${t.message ?: t.javaClass.simpleName}",
                    recoverable = true
                )
            )
        }
    }

    // ------------------------------------------------------------------------
    // ANDROID TTS FALLBACK LOOP
    // ------------------------------------------------------------------------

    private fun startAndroidFallbackFrom(segmentIndex: Int) {
        val segs = compiledSegments
        if (segmentIndex !in segs.indices) {
            transitionState(EngineState.READY)
            return
        }
        androidFallbackQueueIdx.set(segmentIndex)
        currentSegmentIndex = segmentIndex
        val seg = segs[segmentIndex]
        val plain = seg.atoms.filterIsInstance<SpeechAtom.Spoken>().joinToString(" ") { it.spokenText }
        val mySession = sessionCounter.get()
        transitionState(EngineState.PLAYING)
        notifyMain {
            listeners.forEach {
                it.onSegmentStarted(mySession, segmentIndex, seg.segment.bullet, seg.segment.stage, seg.estimatedDurationMs)
            }
        }
        androidFallback.speak(plain, playbackSpeed, "fb_${mySession}_$segmentIndex")
    }

    private fun handleAndroidFallbackDone(utteranceId: String) {
        if (!activeAndroidFallback.get() || isPaused.get()) return
        val mySession = sessionCounter.get()
        val expectedPrefix = "fb_${mySession}_"
        if (!utteranceId.startsWith(expectedPrefix)) return
        val finishedIdx = utteranceId.removePrefix(expectedPrefix).toIntOrNull() ?: return
        notifyMain { listeners.forEach { it.onSegmentCompleted(mySession, finishedIdx) } }

        val next = finishedIdx + 1
        if (next < compiledSegments.size) {
            startAndroidFallbackFrom(next)
        } else {
            audioSessionController.releaseAfterStop()
            transitionState(EngineState.READY)
            notifyMain { listeners.forEach { it.onQueueCompleted(mySession) } }
        }
    }

    // ------------------------------------------------------------------------
    // HARDWARE AUDIO TRACK & RESOURCE MANAGEMENT
    // ------------------------------------------------------------------------

    private fun ensureAudioTrackLocked(sampleRate: Int): AudioTrack {
        return trackLock.withLock {
            val existing = audioTrack
            if (existing != null &&
                existing.state == AudioTrack.STATE_INITIALIZED &&
                existing.sampleRate == sampleRate
            ) {
                return@withLock existing
            }

            releaseAudioTrackLocked()

            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            // 2x min buffer gives smooth glitch-free audio while keeping seek latency tiny (<60ms)
            val bufferBytes = max(minBuf * 2, (sampleRate * 2 * 80) / 1000)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            audioTrack = track
            activeSampleRate = sampleRate
            applyTrackVolumeLocked(track)
            track
        }
    }

    private fun applyTrackVolume() {
        trackLock.withLock {
            audioTrack?.let { applyTrackVolumeLocked(it) }
        }
    }

    private fun applyTrackVolumeLocked(track: AudioTrack) {
        val effective = if (isDucked.get()) {
            (volumeLevel * config.duckVolumeMultiplier).coerceIn(0f, 1f)
        } else {
            volumeLevel.coerceIn(0f, 1f)
        }
        try {
            track.setVolume(effective)
        } catch (_: IllegalStateException) {}
    }

    private fun invalidateEpochAndFlushTrack(): Long {
        val next = playbackEpoch.incrementAndGet()
        audioQueue.clear()
        trackLock.withLock {
            audioTrack?.let { track ->
                try {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.pause()
                    }
                    track.flush()
                } catch (_: IllegalStateException) {}
            }
        }
        return next
    }

    private fun releaseAudioTrackLocked() {
        trackLock.withLock {
            audioTrack?.let { track ->
                try {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
                    track.flush()
                    track.stop()
                    track.release()
                } catch (_: Exception) {}
            }
            audioTrack = null
        }
    }

    private fun releaseNativeTtsOnSynthThread() {
        try {
            nativeTts?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing OfflineTts: ${e.message}")
        } finally {
            nativeTts = null
        }
    }

    private fun unloadNativeModelKeepConfig() {
        if (nativeTts == null || activeAndroidFallback.get()) return
        synthExecutor.execute {
            if (engineState == EngineState.PLAYING || engineState == EngineState.BUFFERING) return@execute
            Log.i(TAG, "Unloading idle native TTS model to reclaim native heap RAM")
            releaseNativeTtsOnSynthThread()
            playExecutor.execute { releaseAudioTrackLocked() }
            if (!isReleased.get()) {
                transitionState(EngineState.IDLE_UNLOADED)
            }
        }
    }

    private fun scheduleIdleUnloadTimer(overrideDelayMs: Long? = null) {
        cancelIdleUnloadTimer()
        val delay = overrideDelayMs ?: config.idleUnloadTimeoutMs
        if (delay <= 0L || isReleased.get()) return
        try {
            idleUnloadFuture = watchdogExecutor.schedule(
                {
                    if (engineState == EngineState.PAUSED || engineState == EngineState.READY) {
                        unloadNativeModelKeepConfig()
                    }
                },
                delay,
                TimeUnit.MILLISECONDS
            )
        } catch (_: Exception) {}
    }

    private fun cancelIdleUnloadTimer() {
        idleUnloadFuture?.cancel(false)
        idleUnloadFuture = null
    }

    // ------------------------------------------------------------------------
    // TIMELINE MATH & STATE DISPATCH HELPERS
    // ------------------------------------------------------------------------

    private fun segmentDurationAt(index: Int): Long {
        val arr = segmentObservedDurationsMs
        if (index in arr.indices) return arr[index].coerceAtLeast(250L)
        return compiledSegments.getOrNull(index)?.estimatedDurationMs ?: 1000L
    }

    private fun updateObservedSegmentDuration(index: Int, durationMs: Long) {
        val arr = segmentObservedDurationsMs
        if (index in arr.indices) {
            arr[index] = durationMs.coerceAtLeast(250L)
        }
    }

    private fun computeSceneDurationMs(): Long {
        val arr = segmentObservedDurationsMs
        if (arr.isEmpty()) return 0L
        var total = 0L
        for (d in arr) total += d.coerceAtLeast(250L)
        return total
    }

    private fun computeScenePositionMs(): Long {
        val arr = segmentObservedDurationsMs
        if (arr.isEmpty()) return 0L
        val idx = currentSegmentIndex.coerceIn(0, arr.lastIndex)
        var acc = 0L
        for (i in 0 until idx) acc += arr[i].coerceAtLeast(250L)
        return acc + currentSegmentPositionMs.coerceIn(0L, arr[idx].coerceAtLeast(250L))
    }

    private fun transitionState(newState: EngineState) {
        engineState = newState
        dispatchSnapshot()
    }

    private fun dispatchSnapshot() {
        val snap = getSnapshot()
        notifyMain { listeners.forEach { it.onStateChanged(snap) } }
    }

    private fun reportError(error: EngineError) {
        lastError = error
        notifyMain { listeners.forEach { it.onError(error) } }
        dispatchSnapshot()
    }

    private inline fun notifyMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { block() }
        }
    }
}
