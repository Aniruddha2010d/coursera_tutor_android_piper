package com.tutor.coursera

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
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
import java.util.concurrent.atomic.AtomicLong

data class PiperStatusSnapshot(
    val ready: Boolean,
    val modelName: String,
    val statusMessage: String,
    val sampleRate: Int,
    val threads: Int,
    val pauseMs: Long,
    val cacheFiles: Int,
    val cacheMb: Double
)

data class TtsStateEvent(
    val utteranceId: String,
    val state: String,
    val backend: String = "piper",
    val error: String? = null
)

data class TtsProgressEvent(
    val utteranceId: String,
    val sentenceIndex: Int,
    val sentenceCount: Int,
    val charStart: Int,
    val charEnd: Int,
    val elapsedMs: Long,
    val durationMs: Long,
    val fraction: Double
)

private data class PlannedSentence(
    val index: Int,
    val text: String,
    val charStart: Int,
    val charEnd: Int,
    val estMs: Long
)

private data class LoadedPiperModel(
    val engine: OfflineTts,
    val modelDir: File,
    val modelName: String,
    val modelKey: String,
    val sampleRate: Int
)

class PiperEngine(
    private val context: Context,
    private val onStatusChanged: (PiperStatusSnapshot) -> Unit,
    private val onStateChanged: (TtsStateEvent) -> Unit,
    private val onProgress: (TtsProgressEvent) -> Unit,
    numThreads: Int = 2,
    pauseMs: Long = 280L
) {
    private val initExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "piper-init").apply { isDaemon = true }
    }
    private val synthExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "piper-synth").apply { isDaemon = true }
    }
    private val audioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "piper-audio").apply { isDaemon = true }
    }
    private val prefetchExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "piper-prefetch").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }

    private val initDispatcher = initExecutor.asCoroutineDispatcher()
    private val synthDispatcher = synthExecutor.asCoroutineDispatcher()
    private val audioDispatcher = audioExecutor.asCoroutineDispatcher()
    private val prefetchDispatcher = prefetchExecutor.asCoroutineDispatcher()

    private val initScope = CoroutineScope(SupervisorJob() + initDispatcher)
    private val synthScope = CoroutineScope(SupervisorJob() + synthDispatcher)
    private val audioScope = CoroutineScope(SupervisorJob() + audioDispatcher)
    private val prefetchScope = CoroutineScope(SupervisorJob() + prefetchDispatcher)

    private val synthesisLock = Any()
    private val stateLock = Any()
    private val cacheLock = Any()

    private val maxCacheBytes = 75L * 1024L * 1024L
    private val speechGeneration = AtomicLong(0L)
    private val foregroundDemand = AtomicInteger(0)
    private val released = AtomicBoolean(false)

    @Volatile
    private var loadedModel: LoadedPiperModel? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var prefetchJob: Job? = null

    @Volatile
    private var currentUtteranceId: String? = null

    @Volatile
    private var isPaused: Boolean = false

    private var pauseGate: CompletableDeferred<Unit>? = null

    @Volatile
    var numThreads: Int = numThreads.coerceIn(1, 4)
        private set

    @Volatile
    var pauseMs: Long = pauseMs.coerceIn(0L, 800L)
        private set

    @Volatile
    var statusMessage: String = "Initializing offline Piper voice\u2026"
        private set

    @Volatile
    var activeSpeed: Float = 1.0f
        private set

    @Volatile
    var activeVolume: Float = 1.0f
        private set

    @Volatile
    private var activeUtteranceSynthSpeed: Float = 1.0f

    val ready: Boolean
        get() = loadedModel != null && !released.get()

    val activeModelName: String
        get() = loadedModel?.modelName ?: statusMessage

    val sampleRate: Int
        get() = loadedModel?.sampleRate ?: 22050

    fun piperRootDir(): File = File(context.filesDir, "piper").apply { mkdirs() }

    fun snapshot(): PiperStatusSnapshot {
        val (files, mb) = cacheStats()
        val model = loadedModel
        return PiperStatusSnapshot(
            ready = model != null && !released.get(),
            modelName = model?.modelName ?: "Unavailable",
            statusMessage = statusMessage,
            sampleRate = model?.sampleRate ?: 22050,
            threads = numThreads,
            pauseMs = pauseMs,
            cacheFiles = files,
            cacheMb = mb
        )
    }

    fun initAsync() {
        if (released.get()) return
        initScope.launch {
            try {
                updateStatus("Preparing offline Piper neural voice\u2026")
                val customDir = File(context.filesDir, "piper_custom")
                if (isModelDirValid(customDir)) {
                    loadFromDirectory(customDir)
                    return@launch
                }
                val root = piperRootDir()
                if (!isModelDirValid(root)) {
                    extractBundledAssetsAtomically(root)
                }
                loadFromDirectory(root)
            } catch (e: Exception) {
                if (!released.get()) {
                    updateStatus("Piper init error: ${e.message ?: "unknown error"}")
                }
            }
        }
    }

    fun reloadFromDirectoryAsync(dir: File) {
        if (released.get()) return
        stop()
        initScope.launch {
            try {
                updateStatus("Loading Piper voice model\u2026")
                loadFromDirectory(dir)
            } catch (e: Exception) {
                if (!released.get()) {
                    updateStatus("Piper reload error: ${e.message ?: "unknown error"}")
                }
            }
        }
    }

    fun speak(utteranceId: String, rawText: String, speed: Float, subject: String = "") {
        if (released.get()) return
        val clampedSpeed = speed.coerceIn(0.5f, 2.0f)
        activeSpeed = clampedSpeed
        activeUtteranceSynthSpeed = clampedSpeed

        val model = loadedModel
        if (model == null) {
            onStateChanged(
                TtsStateEvent(
                    utteranceId = utteranceId,
                    state = "error",
                    error = "Piper neural voice model is not ready."
                )
            )
            return
        }

        val myGen = cancelActivePlayback(emitStoppedForPrevious = false)
        currentUtteranceId = utteranceId
        onStateChanged(TtsStateEvent(utteranceId = utteranceId, state = "buffering"))

        activeJob = audioScope.launch {
            var track: AudioTrack? = null
            var completedNormally = false
            try {
                val sentences = buildSpeechPlan(rawText, subject)
                if (sentences.isEmpty()) {
                    completedNormally = true
                    if (isCurrentGeneration(myGen)) {
                        onStateChanged(TtsStateEvent(utteranceId = utteranceId, state = "completed"))
                    }
                    return@launch
                }

                val sr = model.sampleRate.coerceAtLeast(16000)
                val minBuf = AudioTrack.getMinBufferSize(
                    sr,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_FLOAT
                ).coerceAtLeast(sr)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                activeTrack = track
                if (!isCurrentGeneration(myGen)) return@launch

                try {
                    track.setVolume(activeVolume)
                } catch (_: Exception) {}
                track.play()
                onStateChanged(TtsStateEvent(utteranceId = utteranceId, state = "playing"))

                val totalEstimatedMs = sentences.sumOf { it.estMs }.coerceAtLeast(1L)
                var playedMsBeforeSentence = 0L

                for ((index, sentence) in sentences.withIndex()) {
                    if (!isActive || !isCurrentGeneration(myGen)) break
                    awaitIfPaused(myGen)
                    if (!isActive || !isCurrentGeneration(myGen)) break

                    val remainingEstMs = sentences.drop(index + 1).sumOf { it.estMs }
                    val key = cacheKey(model.modelKey, sentence.text, clampedSpeed)
                    val cached = readCache(key)
                    val sentenceDurationMs: Long

                    if (cached != null) {
                        val exactMs = ((cached.size.toDouble() / sr.toDouble()) * 1000.0).toLong().coerceAtLeast(1L)
                        val totalDurationEstimate = (playedMsBeforeSentence + exactMs + remainingEstMs)
                            .coerceAtLeast(totalEstimatedMs)
                        onProgress(
                            TtsProgressEvent(
                                utteranceId = utteranceId,
                                sentenceIndex = index,
                                sentenceCount = sentences.size,
                                charStart = sentence.charStart,
                                charEnd = sentence.charEnd,
                                elapsedMs = playedMsBeforeSentence,
                                durationMs = totalDurationEstimate,
                                fraction = (playedMsBeforeSentence.toDouble() / totalDurationEstimate.toDouble()).coerceIn(0.0, 1.0)
                            )
                        )
                        val ok = writeSamplesCancellable(
                            track = track,
                            samples = cached,
                            sampleRate = sr,
                            generation = myGen,
                            utteranceId = utteranceId,
                            sentence = sentence,
                            sentenceIndex = index,
                            sentenceCount = sentences.size,
                            baseElapsedMs = playedMsBeforeSentence,
                            totalDurationMs = totalDurationEstimate
                        )
                        if (!ok) break
                        sentenceDurationMs = exactMs
                    } else {
                        val streamedMs = streamSynthesizedSentence(
                            model = model,
                            track = track,
                            sampleRate = sr,
                            sentence = sentence,
                            sentenceIndex = index,
                            sentenceCount = sentences.size,
                            speed = clampedSpeed,
                            cacheKeyValue = key,
                            generation = myGen,
                            utteranceId = utteranceId,
                            baseElapsedMs = playedMsBeforeSentence,
                            remainingEstMs = remainingEstMs,
                            totalEstimatedMs = totalEstimatedMs
                        )
                        if (streamedMs < 0L) break
                        sentenceDurationMs = streamedMs
                    }

                    playedMsBeforeSentence += sentenceDurationMs

                    if (index < sentences.lastIndex && pauseMs > 0L && isCurrentGeneration(myGen)) {
                        val pauseTarget = pauseMs
                        var waited = 0L
                        while (waited < pauseTarget && isActive && isCurrentGeneration(myGen)) {
                            awaitIfPaused(myGen)
                            val step = minOf(40L, pauseTarget - waited)
                            delay(step)
                            waited += step
                        }
                    }
                }

                if (isActive && isCurrentGeneration(myGen)) {
                    completedNormally = true
                    val last = sentences.last()
                    onProgress(
                        TtsProgressEvent(
                            utteranceId = utteranceId,
                            sentenceIndex = sentences.lastIndex,
                            sentenceCount = sentences.size,
                            charStart = last.charStart,
                            charEnd = last.charEnd,
                            elapsedMs = playedMsBeforeSentence,
                            durationMs = playedMsBeforeSentence.coerceAtLeast(1L),
                            fraction = 1.0
                        )
                    )
                    onStateChanged(TtsStateEvent(utteranceId = utteranceId, state = "completed"))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (isCurrentGeneration(myGen) && !released.get()) {
                    onStateChanged(
                        TtsStateEvent(
                            utteranceId = utteranceId,
                            state = "error",
                            error = e.message ?: "Piper playback error"
                        )
                    )
                }
            } finally {
                val t = track
                if (t != null) {
                    try {
                        if (completedNormally) {
                            t.stop()
                        } else {
                            t.pause()
                            t.flush()
                            t.stop()
                        }
                    } catch (_: Exception) {}
                    try {
                        t.release()
                    } catch (_: Exception) {}
                }
                if (activeTrack === track) activeTrack = null
                if (currentUtteranceId == utteranceId && isCurrentGeneration(myGen)) {
                    currentUtteranceId = null
                }
            }
        }
    }

    fun pause() {
        val uid = synchronized(stateLock) {
            val id = currentUtteranceId ?: return
            if (isPaused) return
            isPaused = true
            pauseGate = CompletableDeferred()
            id
        }
        try {
            activeTrack?.pause()
        } catch (_: Exception) {}
        onStateChanged(TtsStateEvent(utteranceId = uid, state = "paused"))
    }

    fun resume() {
        val uid = synchronized(stateLock) {
            val id = currentUtteranceId ?: return
            if (!isPaused) return
            isPaused = false
            pauseGate?.complete(Unit)
            pauseGate = null
            id
        }
        try {
            val t = activeTrack
            if (t != null) {
                t.setVolume(activeVolume)
                t.play()
                val ratio = (activeSpeed / activeUtteranceSynthSpeed.coerceAtLeast(0.5f)).coerceIn(0.5f, 2.0f)
                if (kotlin.math.abs(ratio - 1.0f) > 0.01f) {
                    t.playbackParams = PlaybackParams().setSpeed(ratio)
                }
            }
        } catch (_: Exception) {}
        onStateChanged(TtsStateEvent(utteranceId = uid, state = "playing"))
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        activeSpeed = clamped
        val t = activeTrack ?: return
        try {
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                val ratio = (clamped / activeUtteranceSynthSpeed.coerceAtLeast(0.5f)).coerceIn(0.5f, 2.0f)
                t.playbackParams = PlaybackParams().setSpeed(ratio)
            }
        } catch (_: Exception) {}
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0.0f, 1.0f)
        activeVolume = clamped
        val t = activeTrack ?: return
        try {
            t.setVolume(clamped)
        } catch (_: Exception) {}
    }

    fun stop() {
        cancelActivePlayback(emitStoppedForPrevious = true)
    }

    fun prefetch(rawText: String, speed: Float, subject: String = "") {
        if (released.get()) return
        val model = loadedModel ?: return
        val clampedSpeed = speed.coerceIn(0.5f, 2.0f)

        prefetchJob?.cancel()
        prefetchJob = prefetchScope.launch {
            val sentences = buildSpeechPlan(rawText, subject)
            for (sentence in sentences) {
                if (!isActive || released.get() || loadedModel !== model) return@launch
                if (foregroundDemand.get() > 0) return@launch
                val key = cacheKey(model.modelKey, sentence.text, clampedSpeed)
                if (readCache(key) != null) continue

                val pcm = ByteArrayOutputStream()
                var aborted = false
                synchronized(synthesisLock) {
                    if (!isActive || released.get() || loadedModel !== model || foregroundDemand.get() > 0) {
                        aborted = true
                        return@synchronized
                    }
                    if (readCache(key) != null) {
                        aborted = true
                        return@synchronized
                    }
                    model.engine.generateWithCallback(
                        text = sentence.text,
                        sid = 0,
                        speed = clampedSpeed
                    ) { chunk: FloatArray ->
                        if (!isActive || released.get() || loadedModel !== model || foregroundDemand.get() > 0) {
                            aborted = true
                            0
                        } else {
                            if (chunk.isNotEmpty()) pcm.write(floatBytes(chunk))
                            1
                        }
                    }
                }
                if (!aborted && pcm.size() > 0 && loadedModel === model) {
                    writeCache(key, pcm.toByteArray())
                }
            }
        }
    }

    fun setTuning(threads: Int, pause: Long) {
        val nextThreads = threads.coerceIn(1, 4)
        val threadsChanged = nextThreads != numThreads
        numThreads = nextThreads
        pauseMs = pause.coerceIn(0L, 800L)
        val currentDir = loadedModel?.modelDir
        if (threadsChanged && currentDir != null && !released.get()) {
            reloadFromDirectoryAsync(currentDir)
        } else {
            onStatusChanged(snapshot())
        }
    }

    fun clearCacheAsync(onComplete: (() -> Unit)? = null) {
        if (released.get()) return
        initScope.launch {
            synchronized(cacheLock) {
                cacheDirectory().listFiles()?.forEach { file ->
                    if (file.isFile) file.delete()
                }
            }
            onStatusChanged(snapshot())
            onComplete?.invoke()
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        cancelActivePlayback(emitStoppedForPrevious = false)
        prefetchJob?.cancel()
        synthScope.cancel()
        audioScope.cancel()
        prefetchScope.cancel()

        initScope.launch {
            try {
                synchronized(synthesisLock) {
                    try {
                        loadedModel?.engine?.release()
                    } catch (_: Exception) {}
                    loadedModel = null
                }
            } finally {
                initScope.cancel()
                synthExecutor.shutdownNow()
                audioExecutor.shutdownNow()
                prefetchExecutor.shutdownNow()
                initExecutor.shutdown()
            }
        }
    }

    private fun cancelActivePlayback(emitStoppedForPrevious: Boolean): Long {
        val nextGen = speechGeneration.incrementAndGet()
        val prevUtterance = synchronized(stateLock) {
            isPaused = false
            pauseGate?.cancel()
            pauseGate = null
            val prev = currentUtteranceId
            currentUtteranceId = null
            prev
        }
        activeJob?.cancel()
        stopAudioTrackOnly()
        if (emitStoppedForPrevious && prevUtterance != null) {
            onStateChanged(TtsStateEvent(utteranceId = prevUtterance, state = "stopped"))
        }
        return nextGen
    }

    private suspend fun awaitIfPaused(generation: Long) {
        val gate = synchronized(stateLock) { pauseGate }
        if (gate != null && isCurrentGeneration(generation)) {
            gate.await()
        }
    }

    private fun isCurrentGeneration(gen: Long): Boolean =
        gen == speechGeneration.get() && !released.get()

    private suspend fun streamSynthesizedSentence(
        model: LoadedPiperModel,
        track: AudioTrack,
        sampleRate: Int,
        sentence: PlannedSentence,
        sentenceIndex: Int,
        sentenceCount: Int,
        speed: Float,
        cacheKeyValue: String,
        generation: Long,
        utteranceId: String,
        baseElapsedMs: Long,
        remainingEstMs: Long,
        totalEstimatedMs: Long
    ): Long {
        val chunkChannel = Channel<FloatArray>(Channel.UNLIMITED)
        foregroundDemand.incrementAndGet()

        val producerJob = synthScope.launch {
            val pcm = ByteArrayOutputStream()
            var cancelled = false
            try {
                synchronized(synthesisLock) {
                    if (!isCurrentGeneration(generation) || loadedModel !== model) {
                        cancelled = true
                        return@synchronized
                    }
                    model.engine.generateWithCallback(
                        text = sentence.text,
                        sid = 0,
                        speed = speed
                    ) { chunk: FloatArray ->
                        if (!isCurrentGeneration(generation) || loadedModel !== model) {
                            cancelled = true
                            0
                        } else {
                            if (chunk.isNotEmpty()) {
                                val copy = chunk.copyOf()
                                pcm.write(floatBytes(copy))
                                chunkChannel.trySend(copy)
                            }
                            1
                        }
                    }
                }
                if (!cancelled && isCurrentGeneration(generation) && pcm.size() > 0) {
                    writeCache(cacheKeyValue, pcm.toByteArray())
                }
            } catch (t: Throwable) {
                chunkChannel.close(t)
                return@launch
            } finally {
                foregroundDemand.decrementAndGet()
                chunkChannel.close()
            }
        }

        var playedSamples = 0L
        var lastEmitSamples = 0L
        val emitIntervalSamples = (sampleRate * 0.12).toLong().coerceAtLeast(1024L)
        val initialTotal = (baseElapsedMs + sentence.estMs + remainingEstMs).coerceAtLeast(totalEstimatedMs)

        onProgress(
            TtsProgressEvent(
                utteranceId = utteranceId,
                sentenceIndex = sentenceIndex,
                sentenceCount = sentenceCount,
                charStart = sentence.charStart,
                charEnd = sentence.charEnd,
                elapsedMs = baseElapsedMs,
                durationMs = initialTotal,
                fraction = (baseElapsedMs.toDouble() / initialTotal.toDouble()).coerceIn(0.0, 1.0)
            )
        )

        try {
            val writeBlock = 1024
            for (chunk in chunkChannel) {
                var offset = 0
                while (offset < chunk.size) {
                    if (!isCurrentGeneration(generation)) {
                        producerJob.cancel()
                        return -1L
                    }
                    awaitIfPaused(generation)
                    if (!isCurrentGeneration(generation)) {
                        producerJob.cancel()
                        return -1L
                    }
                    val count = minOf(writeBlock, chunk.size - offset)
                    val written = track.write(chunk, offset, count, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) {
                        producerJob.cancel()
                        return -1L
                    }
                    offset += written
                    playedSamples += written.toLong()

                    if (playedSamples - lastEmitSamples >= emitIntervalSamples) {
                        lastEmitSamples = playedSamples
                        val sentenceElapsedMs = ((playedSamples.toDouble() / sampleRate.toDouble()) * 1000.0).toLong()
                        val elapsed = baseElapsedMs + sentenceElapsedMs
                        val estTotal = maxOf(initialTotal, elapsed + remainingEstMs)
                        onProgress(
                            TtsProgressEvent(
                                utteranceId = utteranceId,
                                sentenceIndex = sentenceIndex,
                                sentenceCount = sentenceCount,
                                charStart = sentence.charStart,
                                charEnd = sentence.charEnd,
                                elapsedMs = elapsed,
                                durationMs = estTotal,
                                fraction = (elapsed.toDouble() / estTotal.toDouble().coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
                            )
                        )
                    }
                }
            }
            producerJob.join()
            return ((playedSamples.toDouble() / sampleRate.toDouble()) * 1000.0).toLong().coerceAtLeast(1L)
        } catch (ce: CancellationException) {
            producerJob.cancel()
            throw ce
        } finally {
            if (producerJob.isActive) producerJob.cancel()
            chunkChannel.cancel()
        }
    }

    private suspend fun writeSamplesCancellable(
        track: AudioTrack,
        samples: FloatArray,
        sampleRate: Int,
        generation: Long,
        utteranceId: String,
        sentence: PlannedSentence,
        sentenceIndex: Int,
        sentenceCount: Int,
        baseElapsedMs: Long,
        totalDurationMs: Long
    ): Boolean {
        val chunkSize = 1024
        var offset = 0
        var lastEmitOffset = 0
        val emitIntervalSamples = (sampleRate * 0.12).toInt().coerceAtLeast(chunkSize)

        while (offset < samples.size) {
            if (!isCurrentGeneration(generation)) return false
            awaitIfPaused(generation)
            if (!isCurrentGeneration(generation)) return false

            val count = minOf(chunkSize, samples.size - offset)
            val written = track.write(samples, offset, count, AudioTrack.WRITE_BLOCKING)
            if (written < 0) return false
            offset += written

            if (offset - lastEmitOffset >= emitIntervalSamples || offset >= samples.size) {
                lastEmitOffset = offset
                val sentenceElapsedMs = ((offset.toDouble() / sampleRate.toDouble()) * 1000.0).toLong()
                val elapsed = baseElapsedMs + sentenceElapsedMs
                val duration = maxOf(totalDurationMs, elapsed)
                onProgress(
                    TtsProgressEvent(
                        utteranceId = utteranceId,
                        sentenceIndex = sentenceIndex,
                        sentenceCount = sentenceCount,
                        charStart = sentence.charStart,
                        charEnd = sentence.charEnd,
                        elapsedMs = elapsed,
                        durationMs = duration,
                        fraction = (elapsed.toDouble() / duration.toDouble().coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
                    )
                )
            }
        }
        return true
    }

    private fun buildSpeechPlan(rawText: String, subject: String): List<PlannedSentence> {
        val result = RustBridge.prepareSpeechPlan(rawText, subject)
        if (result.ok && result.data != null) {
            val arr = result.data.optJSONArray("sentences") ?: JSONArray()
            val out = ArrayList<PlannedSentence>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val text = item.optString("text").trim()
                if (text.isEmpty()) continue
                out.add(
                    PlannedSentence(
                        index = item.optInt("index", out.size),
                        text = text,
                        charStart = item.optInt("char_start", 0),
                        charEnd = item.optInt("char_end", text.length),
                        estMs = item.optLong("est_ms", 1800L).coerceAtLeast(400L)
                    )
                )
            }
            if (out.isNotEmpty()) return out
        }

        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return emptyList()
        val words = trimmed.split(Regex("\\s+")).size.coerceAtLeast(1)
        val estMs = ((words / 2.55).coerceAtLeast(1.2) * 1000.0).toLong()
        return listOf(PlannedSentence(0, trimmed, 0, trimmed.length, estMs))
    }

    private fun loadFromDirectory(root: File) {
        val onnx = findOnnxFile(root)
        if (onnx == null) {
            swapModel(null, "No Piper .onnx model found (import a .tar.bz2 voice).")
            return
        }
        val modelDir = onnx.parentFile ?: root
        val tokens = File(modelDir, "tokens.txt")
        val espeakDir = File(modelDir, "espeak-ng-data")
        if (!tokens.isFile || !espeakDir.isDirectory) {
            swapModel(null, "Incomplete Piper model folder (need tokens.txt & espeak-ng-data).")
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

        val newEngine = OfflineTts(assetManager = null, config = config)
        val sr = newEngine.sampleRate().coerceAtLeast(16000)
        val modelName = onnx.nameWithoutExtension
        val modelKey = "${onnx.canonicalPath}|${onnx.length()}|${onnx.lastModified()}"
        val loaded = LoadedPiperModel(
            engine = newEngine,
            modelDir = modelDir,
            modelName = modelName,
            modelKey = modelKey,
            sampleRate = sr
        )

        if (released.get()) {
            try {
                newEngine.release()
            } catch (_: Exception) {}
            return
        }
        swapModel(loaded, "Piper Neural Ready: $modelName ($sr Hz)")
    }

    private fun swapModel(next: LoadedPiperModel?, message: String) {
        val previous: LoadedPiperModel?
        synchronized(synthesisLock) {
            previous = loadedModel
            loadedModel = next
        }
        if (previous != null && previous !== next) {
            try {
                previous.engine.release()
            } catch (_: Exception) {}
        }
        updateStatus(message)
    }

    private fun updateStatus(message: String) {
        statusMessage = message
        onStatusChanged(snapshot())
    }

    private fun isModelDirValid(root: File): Boolean {
        val onnx = findOnnxFile(root) ?: return false
        val modelDir = onnx.parentFile ?: root
        return File(modelDir, "tokens.txt").isFile && File(modelDir, "espeak-ng-data").isDirectory
    }

    private fun extractBundledAssetsAtomically(targetDir: File) {
        val bundled = context.assets.list("piper")
        if (bundled.isNullOrEmpty()) return
        val staging = File(context.filesDir, "piper_staging_${System.nanoTime()}")
        try {
            copyAssetFolder("piper", staging)
            if (!isModelDirValid(staging)) {
                staging.deleteRecursively()
                return
            }
            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!staging.renameTo(targetDir)) {
                staging.copyRecursively(targetDir, overwrite = true)
                staging.deleteRecursively()
            }
        } catch (e: Exception) {
            staging.deleteRecursively()
            throw e
        }
    }

    private fun stopAudioTrackOnly() {
        val t = activeTrack
        if (t != null) {
            try {
                t.pause()
                t.flush()
            } catch (_: Exception) {}
        }
    }

    private fun cacheDirectory(): File = File(context.cacheDir, "piper_cache").apply { mkdirs() }

    private fun cacheStats(): Pair<Int, Double> = synchronized(cacheLock) {
        val files = cacheDirectory().listFiles()
            ?.filter { it.isFile && it.extension == "pcm" }
            .orEmpty()
        val bytes = files.sumOf { it.length() }
        files.size to (bytes.toDouble() / (1024.0 * 1024.0))
    }

    private fun cacheKey(modelKey: String, sentence: String, speed: Float): String {
        val speedRounded = String.format(Locale.US, "%.2f", speed)
        val source = "$modelKey\u001f$speedRounded\u001f$sentence"
        return MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun cacheFile(key: String) = File(cacheDirectory(), "$key.pcm")

    private fun readCache(key: String): FloatArray? = synchronized(cacheLock) {
        val file = cacheFile(key)
        if (!file.isFile || file.length() == 0L || file.length() % Float.SIZE_BYTES != 0L) {
            return@synchronized null
        }
        val bytes = file.readBytes()
        file.setLastModified(System.currentTimeMillis())
        bytesToFloats(bytes)
    }

    private fun writeCache(key: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size.toLong() > maxCacheBytes) return
        synchronized(cacheLock) {
            val target = cacheFile(key)
            if (target.isFile && target.length() > 0L) return
            val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
            try {
                FileOutputStream(tmp).use { it.write(bytes) }
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                evictOldCacheFiles()
            } catch (_: Exception) {
                tmp.delete()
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

    private fun bytesToFloats(bytes: ByteArray): FloatArray {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val samples = FloatArray(buffer.remaining())
        buffer.get(samples)
        return samples
    }

    private fun findOnnxFile(dir: File): File? {
        if (!dir.exists()) return null
        dir.walkTopDown().forEach { f ->
            if (f.isFile && f.name.endsWith(".onnx", ignoreCase = true)) return f
        }
        return null
    }

    private fun copyAssetFolder(assetPath: String, dstDir: File) {
        val list = context.assets.list(assetPath) ?: return
        if (list.isEmpty()) {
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
