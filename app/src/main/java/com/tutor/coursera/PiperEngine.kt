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
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class PiperEngine(
    private val context: Context,
    private val onStatus: (String) -> Unit,
    private val onSpeakingChanged: (Boolean, Int) -> Unit,
    numThreads: Int = 2,
    pauseMs: Long = 280L
) {
    private val initExecutor = Executors.newSingleThreadExecutor()
    private val speakExecutor = Executors.newSingleThreadExecutor()
    private val prefetchExecutor = Executors.newSingleThreadExecutor()
    private val synthesisLock = Any()
    private val cacheLock = Any()
    private val maxCacheBytes = 75L * 1024L * 1024L

    @Volatile
    var numThreads: Int = numThreads.coerceIn(1, 4)
        private set

    @Volatile
    var pauseMs: Long = pauseMs.coerceIn(0L, 800L)
        private set

    @Volatile
    private var tts: OfflineTts? = null

    @Volatile
    private var activeModelDir: File? = null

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
                synchronized(synthesisLock) {
                    tts?.release()
                    tts = null
                    ready = false
                }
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
                numThreads = numThreads,
                debug = false,
                provider = "cpu"
            )
        )

        tts = OfflineTts(assetManager = null, config = config)
        activeModelDir = modelDir
        ready = true
        activeModelName = onnx.nameWithoutExtension
        onStatus("Piper Neural Ready: $activeModelName (${tts?.sampleRate() ?: 22050} Hz)")
    }

    fun speak(rawText: String, speed: Float) = speak(rawText, speed, "")

    fun speak(rawText: String, speed: Float, subject: String) {
        val engine = tts ?: return
        val myToken = speechToken.incrementAndGet()
        stopRequested.set(false)
        stopAudioTrackOnly()

        speakExecutor.execute {
            if (myToken != speechToken.get()) return@execute
            val sr = engine.sampleRate().coerceAtLeast(16000)
            val spd = speed.coerceIn(0.75f, 2.0f)

            val sentences = normalizedSentences(rawText, subject)
            if (sentences.isEmpty()) return@execute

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
                for ((index, sentence) in sentences.withIndex()) {
                    if (stopRequested.get() || myToken != speechToken.get()) break
                    if (sentence.isEmpty()) continue
                    val key = cacheKey(sentence, spd)
                    val cached = readCache(key)
                    if (cached != null) {
                        writeSamples(track, cached)
                    } else {
                        val pcm = ByteArrayOutputStream()
                        var cancelled = false
                        synchronized(synthesisLock) {
                            engine.generateWithCallback(
                                text = sentence,
                                sid = 0,
                                speed = spd
                            ) { samples: FloatArray ->
                                if (stopRequested.get() || myToken != speechToken.get()) {
                                    cancelled = true
                                    0
                                } else {
                                    if (samples.isNotEmpty()) {
                                        pcm.write(floatBytes(samples))
                                        track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                                    }
                                    1
                                }
                            }
                        }
                        if (!cancelled && myToken == speechToken.get()) writeCache(key, pcm.toByteArray())
                    }
                    if (index < sentences.lastIndex && pauseMs > 0L && myToken == speechToken.get()) {
                        Thread.sleep(pauseMs)
                    }
                }
            } catch (e: Exception) {
                if (myToken == speechToken.get() && !stopRequested.get()) {
                    onStatus("Piper playback failed: ${e.message}")
                }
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

    fun prefetch(rawText: String, speed: Float, subject: String = "") {
        val engine = tts ?: return
        val spd = speed.coerceIn(0.75f, 2.0f)
        val sentences = normalizedSentences(rawText, subject)
        if (sentences.isEmpty()) return
        prefetchExecutor.execute {
            for (sentence in sentences) {
                if (Thread.currentThread().isInterrupted || !ready || tts !== engine) return@execute
                val key = cacheKey(sentence, spd)
                if (readCache(key) != null) continue
                val pcm = ByteArrayOutputStream()
                synchronized(synthesisLock) {
                    if (Thread.currentThread().isInterrupted || tts !== engine) return@synchronized
                    if (readCache(key) == null) {
                        engine.generateWithCallback(
                            text = sentence,
                            sid = 0,
                            speed = spd
                        ) { samples: FloatArray ->
                            if (Thread.currentThread().isInterrupted || tts !== engine) {
                                0
                            } else {
                                if (samples.isNotEmpty()) pcm.write(floatBytes(samples))
                                1
                            }
                        }
                    }
                }
                if (pcm.size() > 0 && ready && tts === engine) writeCache(key, pcm.toByteArray())
            }
        }
    }

    fun setTuning(threads: Int, pause: Long) {
        val nextThreads = threads.coerceIn(1, 4)
        val threadsChanged = nextThreads != numThreads
        numThreads = nextThreads
        pauseMs = pause.coerceIn(0L, 800L)
        val modelDir = activeModelDir
        if (threadsChanged && ready && modelDir != null) reloadFromDirectoryAsync(modelDir)
    }

    fun cacheStatsJson(): String = synchronized(cacheLock) {
        val files = cacheDirectory().listFiles()
            ?.filter { it.isFile && it.extension == "pcm" }
            .orEmpty()
        val bytes = files.sumOf { it.length() }
        JSONObject()
            .put("files", files.size)
            .put("megabytes", bytes.toDouble() / (1024.0 * 1024.0))
            .toString()
    }

    fun clearCache() {
        synchronized(cacheLock) {
            val dir = cacheDirectory()
            dir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }

    private fun normalizedSentences(rawText: String, subject: String): List<String> {
        return try {
            val json = RustBridge.nativePreparePiperSentencesForSubject(rawText, subject)
            val arr = JSONArray(json)
            (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotEmpty() }
        } catch (e: Exception) {
            onStatus("Piper text normalization failed: ${e.message}")
            emptyList()
        }
    }

    private fun cacheDirectory(): File = File(context.cacheDir, "piper_cache").apply { mkdirs() }

    private fun cacheKey(sentence: String, speed: Float): String {
        val speedRounded = String.format(Locale.US, "%.2f", speed)
        val source = "$activeModelName\u001f$speedRounded\u001f$sentence"
        return MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun cacheFile(key: String) = File(cacheDirectory(), "$key.pcm")

    private fun readCache(key: String): FloatArray? = synchronized(cacheLock) {
        val file = cacheFile(key)
        if (!file.isFile || file.length() == 0L || file.length() % Float.SIZE_BYTES != 0L) return@synchronized null
        val bytes = file.readBytes()
        file.setLastModified(System.currentTimeMillis())
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val samples = FloatArray(buffer.remaining())
        buffer.get(samples)
        samples
    }

    private fun writeCache(key: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size.toLong() > maxCacheBytes) return
        synchronized(cacheLock) {
            val target = cacheFile(key)
            if (target.isFile && target.length() > 0L) return
            val temporary = File(target.parentFile, "${target.name}.tmp")
            try {
                FileOutputStream(temporary).use { it.write(bytes) }
                if (!temporary.renameTo(target)) {
                    temporary.copyTo(target, overwrite = true)
                    temporary.delete()
                }
                evictOldCacheFiles()
            } catch (e: Exception) {
                temporary.delete()
                onStatus("Piper cache write failed: ${e.message}")
            }
        }
    }

    private fun evictOldCacheFiles() {
        val files = cacheDirectory().listFiles()
            ?.filter { it.isFile && it.extension == "pcm" }
            ?.sortedBy { it.lastModified() }
            .orEmpty()
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxCacheBytes) break
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    private fun floatBytes(samples: FloatArray): ByteArray {
        val bytes = ByteArray(samples.size * Float.SIZE_BYTES)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().put(samples)
        return bytes
    }

    private fun writeSamples(track: AudioTrack, samples: FloatArray) {
        var offset = 0
        while (offset < samples.size) {
            val count = minOf(4096, samples.size - offset)
            track.write(samples, offset, count, AudioTrack.WRITE_BLOCKING)
            offset += count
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
        ready = false
        initExecutor.shutdownNow()
        speakExecutor.shutdownNow()
        prefetchExecutor.shutdownNow()
        synchronized(synthesisLock) {
            try { tts?.release() } catch (_: Exception) {}
            tts = null
            ready = false
        }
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
