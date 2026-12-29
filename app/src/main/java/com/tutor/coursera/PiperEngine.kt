package com.tutor.coursera

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class PiperEngine(
    private val context: Context,
    private val onStatus: (String) -> Unit,
    private val onSpeakingChanged: (Boolean, Int) -> Unit
) {
    private val initExecutor = Executors.newSingleThreadExecutor()
    private val speakExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var tts: OfflineTts? = null

    @Volatile
    var ready: Boolean = false
        private set

    @Volatile
    var activeModelName: String = "Initializing Piper..."
        private set

    private val speechToken = AtomicInteger(0)
    private val stopRequested = AtomicBoolean(false)

    @Volatile
    private var activeTrack: AudioTrack? = null

    fun piperRootDir(): File = File(context.filesDir, "piper").apply { mkdirs() }

    /**
     * Unpacks bundled assets/piper/ (en_US-ryan-medium.onnx, tokens.txt, espeak-ng-data/)
     * to internal storage once, then initializes the Piper VITS neural engine on CPU.
     */
    fun initAsync() {
        initExecutor.execute {
            try {
                onStatus("Preparing offline Piper neural voice...")
                val root = piperRootDir()
                if (findOnnxFile(root) == null) {
                    copyAssetFolder("piper", root)
                }
                loadFromDirectory(root)
            } catch (e: Exception) {
                ready = false
                activeModelName = "Piper unavailable (${e.message})"
                onStatus("Piper init error: ${e.message}")
            }
        }
    }

    fun reloadFromDirectoryAsync(dir: File) {
        initExecutor.execute {
            try {
                stop()
                tts?.release()
                tts = null
                ready = false
                loadFromDirectory(dir)
            } catch (e: Exception) {
                ready = false
                onStatus("Piper reload error: ${e.message}")
            }
        }
    }

    private fun loadFromDirectory(root: File) {
        val onnx = findOnnxFile(root)
        if (onnx == null) {
            ready = false
            activeModelName = "No Piper .onnx found (import a .tar.bz2 voice)"
            onStatus(activeModelName)
            return
        }
        val modelDir = onnx.parentFile ?: root
        val tokens = File(modelDir, "tokens.txt")
        val espeakDir = File(modelDir, "espeak-ng-data")
        if (!tokens.exists() || !espeakDir.exists()) {
            ready = false
            activeModelName = "Incomplete Piper folder (need tokens.txt & espeak-ng-data)"
            onStatus(activeModelName)
            return
        }

        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = onnx.absolutePath,
                    lexicon = "",
                    tokens = tokens.absolutePath,
                    dataDir = espeakDir.absolutePath
                ),
                numThreads = 2,
                debug = false,
                provider = "cpu"
            )
        )

        tts = OfflineTts(assetManager = null, config = config)
        ready = true
        activeModelName = onnx.nameWithoutExtension
        onStatus("Piper Neural Ready: $activeModelName (${tts?.sampleRate() ?: 22050} Hz)")
    }

    fun speak(rawText: String, speed: Float) {
        val engine = tts ?: return
        val myToken = speechToken.incrementAndGet()
        stopRequested.set(false)
        stopAudioTrackOnly()

        speakExecutor.execute {
            if (myToken != speechToken.get()) return@execute
            val sr = engine.sampleRate().coerceAtLeast(16000)
            val spd = speed.coerceIn(0.75f, 2.0f)

            // Use our Rust core to normalize chemistry terms & split into fast streaming sentences
            val sentencesJson = RustBridge.nativePreparePiperSentences(rawText)
            val arr = JSONArray(sentencesJson)
            if (arr.length() == 0) return@execute

            val minBuf = AudioTrack.getMinBufferSize(
                sr,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_FLOAT
            ).coerceAtLeast(sr / 2)

            val track = AudioTrack(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
                minBuf * 2,
                AudioTrack.MODE_STREAM,
                AudioManager.AUDIO_SESSION_ID_GENERATE
            )

            activeTrack = track
            if (myToken == speechToken.get()) onSpeakingChanged(true, myToken)

            try {
                track.play()
                for (i in 0 until arr.length()) {
                    if (stopRequested.get() || myToken != speechToken.get()) break
                    val sentence = arr.optString(i, "").trim()
                    if (sentence.isEmpty()) continue

                    engine.generateWithCallback(
                        text = sentence,
                        sid = 0,
                        speed = spd
                    ) { samples: FloatArray ->
                        if (stopRequested.get() || myToken != speechToken.get()) {
                            0 // Abort generation immediately
                        } else {
                            if (samples.isNotEmpty()) {
                                track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                            }
                            1 // Continue
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    if (!stopRequested.get() && myToken == speechToken.get()) {
                        track.stop()
                    } else {
                        track.pause()
                        track.flush()
                    }
                } catch (_: Exception) {}
                try { track.release() } catch (_: Exception) {}
                if (activeTrack === track) activeTrack = null
                if (myToken == speechToken.get()) {
                    onSpeakingChanged(false, myToken)
                }
            }
        }
    }

    fun stop() {
        speechToken.incrementAndGet()
        stopRequested.set(true)
        stopAudioTrackOnly()
    }

    fun isSpeechTokenCurrent(token: Int): Boolean = token == speechToken.get()

    private fun stopAudioTrackOnly() {
        val t = activeTrack
        activeTrack = null
        if (t != null) {
            try {
                t.pause()
                t.flush()
            } catch (_: Exception) {}
        }
    }

    fun release() {
        stop()
        try { tts?.release() } catch (_: Exception) {}
        tts = null
        ready = false
    }

    private fun findOnnxFile(dir: File): File? {
        if (!dir.exists()) return null
        dir.walkTopDown().forEach { f ->
            if (f.isFile && f.name.endsWith(".onnx")) return f
        }
        return null
    }

    private fun copyAssetFolder(assetPath: String, dstDir: File) {
        val list = context.assets.list(assetPath) ?: return
        if (list.isEmpty()) {
            // Leaf file
            if (assetPath.endsWith("/.keep")) return
            dstDir.parentFile?.mkdirs()
            context.assets.open(assetPath).use { inp ->
                FileOutputStream(dstDir).use { out -> inp.copyTo(out) }
            }
        } else {
            dstDir.mkdirs()
            for (child in list) {
                if (child == ".keep") continue
                copyAssetFolder("$assetPath/$child", File(dstDir, child))
            }
        }
    }
}
