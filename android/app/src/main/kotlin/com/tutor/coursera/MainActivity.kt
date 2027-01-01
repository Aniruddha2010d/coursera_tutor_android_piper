package com.tutor.coursera

import android.app.ActivityManager
import android.app.PictureInPictureParams
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Rational
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

class MainActivity : FlutterActivity(), EngineListener {
    companion object {
        private const val METHOD_CHANNEL = "com.tutor.coursera/voice"
        private const val EVENT_CHANNEL = "com.tutor.coursera/voice_events"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "tutor-io").apply { isDaemon = true } }
    private lateinit var piperEngine: PiperEngine
    private var eventSink: EventChannel.EventSink? = null
    private var mediaSession: MediaSession? = null

    @Volatile private var activeCourse = "Coursera Tutor"
    @Volatile private var activeLesson = "Offline Studio"
    @Volatile private var activeScene = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        piperEngine = PiperEngine.getInstance(applicationContext)
        piperEngine.addListener(this)
        setupMediaSession()

        // First-launch extraction of APK-bundled shredded Kokoro -> instant startup
        ioExecutor.execute {
            val bundled = BundledVoiceInstaller.ensureInstalled(applicationContext) { pct, msg ->
                emit("bundledVoiceProgress", JSONObject().put("percent", pct).put("message", msg))
            }
            if (bundled.freshlyExtracted) {
                emit("bundledVoiceProgress", JSONObject().put("percent", 100).put("done", true).put("message", "${bundled.displayName} ready"))
            }
            piperEngine.initializeAsync(modelDir = bundled.modelDir) { ok, desc ->
                emit("ttsReady", JSONObject().apply {
                    put("ok", ok)
                    put("bundledInstalled", bundled.available)
                    if (desc != null) put("model", desc.toJson())
                    put("snapshot", piperEngine.getSnapshot().toJson())
                })
            }
        }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        EventChannel(flutterEngine.dartExecutor.binaryMessenger, EVENT_CHANNEL).setStreamHandler(
            object : EventChannel.StreamHandler {
                override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                    eventSink = events
                    emit("ttsState", piperEngine.getSnapshot().toJson())
                }
                override fun onCancel(arguments: Any?) {
                    eventSink = null
                }
            }
        )

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, METHOD_CHANNEL).setMethodCallHandler { call, result ->
            when (call.method) {
                "getSnapshotJson" -> result.success(piperEngine.getSnapshotJson())
                "listModelsJson" -> {
                    val arr = JSONArray()
                    piperEngine.discoverAvailableModels().forEach { arr.put(it.toJson()) }
                    result.success(arr.toString())
                }
                "getDiagnosticsJson" -> result.success(buildDiagnostics().toString())
                "speakSegmentsJson" -> {
                    val json = call.argument<String>("segmentsJson") ?: "[]"
                    val start = call.argument<Int>("startIndex") ?: 0
                    val speed = (call.argument<Double>("speed") ?: 1.0).toFloat()
                    val sid = call.argument<Int>("speakerId") ?: 0
                    result.success(piperEngine.speakSegmentsJson(json, start, speed, sid).toInt())
                }
                "pauseAudio" -> { piperEngine.pause(); result.success(null) }
                "resumeAudio" -> { piperEngine.resume(); result.success(null) }
                "stopAudio" -> { piperEngine.stop(); result.success(null) }
                "seekToSegment" -> {
                    val idx = call.argument<Int>("segmentIndex") ?: 0
                    val off = (call.argument<Number>("offsetMs") ?: 0).toLong()
                    result.success(piperEngine.seekToSegment(idx, off).toInt())
                }
                "seekToSceneFraction" -> {
                    val f = (call.argument<Double>("fraction") ?: 0.0).toFloat()
                    result.success(piperEngine.seekToSceneFraction(f).toInt())
                }
                "setSpeed" -> { piperEngine.setSpeed((call.argument<Double>("speed") ?: 1.0).toFloat()); result.success(null) }
                "setVolume" -> { piperEngine.setVolume((call.argument<Double>("volume") ?: 1.0).toFloat()); result.success(null) }
                "setSpeakerId" -> { piperEngine.setSpeakerId(call.argument<Int>("speakerId") ?: 0); result.success(null) }
                "setSyncOffsetMs" -> { piperEngine.setSyncOffsetMs(call.argument<Int>("offsetMs") ?: 0); result.success(null) }
                "setAbLoop" -> {
                    val a = (call.argument<Number>("startMs") ?: -1).toLong()
                    val b = (call.argument<Number>("endMs") ?: -1).toLong()
                    piperEngine.setAbLoop(a, b); result.success(null)
                }
                "clearAbLoop" -> { piperEngine.clearAbLoop(); result.success(null) }
                "clearAudioCache" -> { piperEngine.clearDiskCache(); result.success(null) }
                "selectModel" -> {
                    val dir = File(call.argument<String>("modelDir") ?: "")
                    if (dir.exists()) piperEngine.initializeAsync(modelDir = dir)
                    result.success(null)
                }
                "importModelZip" -> {
                    val path = call.argument<String>("path") ?: ""
                    ioExecutor.execute {
                        val ok = extractModelZip(File(path))
                        mainHandler.post { result.success(ok) }
                    }
                }
                "setNowPlayingMetadata" -> {
                    activeCourse = call.argument<String>("course") ?: activeCourse
                    activeLesson = call.argument<String>("lesson") ?: activeLesson
                    activeScene = call.argument<String>("scene") ?: activeScene
                    syncMediaSession(piperEngine.getSnapshot())
                    result.success(null)
                }
                "setFullscreen" -> {
                    applyFullscreen(call.argument<Boolean>("enabled") ?: false)
                    result.success(null)
                }
                "enterPip" -> {
                    result.success(enterPipMode())
                }
                "performHaptic" -> {
                    performHaptic(call.argument<String>("kind") ?: "tick")
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        piperEngine.onTrimMemory(level)
    }

    override fun onDestroy() {
        piperEngine.removeListener(this)
        mediaSession?.isActive = false
        mediaSession?.release()
        ioExecutor.shutdownNow()
        if (isFinishing) piperEngine.stop()
        super.onDestroy()
    }

    override fun onStateChanged(snapshot: PlaybackSnapshot) {
        if (snapshot.state == EngineState.PLAYING) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        syncMediaSession(snapshot)
        emit("ttsState", snapshot.toJson())
    }

    override fun onSegmentStarted(sessionId: Long, segmentIndex: Int, bulletIndex: Int, stageIndex: Int, estimatedDurationMs: Long) {
        emit("ttsSegmentStart", JSONObject().put("sessionId", sessionId).put("segmentIndex", segmentIndex))
    }

    override fun onProgress(
        sessionId: Long,
        segmentIndex: Int,
        segmentPositionMs: Long,
        segmentDurationMs: Long,
        segmentFraction: Float,
        scenePositionMs: Long,
        sceneDurationMs: Long,
        activeClause: String,
        activeWordIndex: Int,
        segmentWordIndex: Int,
        activeWord: String,
        audioLatencyMs: Long,
        hwSynced: Boolean
    ) {
        emit("ttsProgress", JSONObject().apply {
            put("sessionId", sessionId)
            put("segmentIndex", segmentIndex)
            put("segmentPositionMs", segmentPositionMs)
            put("segmentDurationMs", segmentDurationMs)
            put("segmentFraction", segmentFraction.toDouble())
            put("scenePositionMs", scenePositionMs)
            put("sceneDurationMs", sceneDurationMs)
            put("activeClause", activeClause)
            put("activeWordIndex", activeWordIndex)
            put("segmentWordIndex", segmentWordIndex)
            put("audioLatencyMs", audioLatencyMs)
            put("hwSynced", hwSynced)
        })
    }

    override fun onQueueCompleted(sessionId: Long) {
        emit("ttsQueueDone", JSONObject().put("sessionId", sessionId))
    }

    override fun onError(error: EngineError) {
        emit("ttsError", error.toJson())
    }

    private fun emit(type: String, data: JSONObject) {
        val payload = JSONObject().put("type", type).put("data", data).toString()
        mainHandler.post { eventSink?.success(payload) }
    }

    private fun extractModelZip(src: File): Boolean {
        if (!src.exists()) return false
        val root = File(filesDir, "models").apply { mkdirs() }
        val dest = File(root, src.nameWithoutExtension.replace(Regex("[^A-Za-z0-9._-]"), "_")).apply { mkdirs() }
        return try {
            ZipInputStream(BufferedInputStream(FileInputStream(src), 64 * 1024)).use { zis ->
                val buf = ByteArray(64 * 1024)
                var e = zis.nextEntry
                while (e != null) {
                    val name = e.name.trimStart('/')
                    if (!name.contains("..")) {
                        val out = File(dest, name)
                        if (out.canonicalPath.startsWith(dest.canonicalPath)) {
                            if (e.isDirectory) out.mkdirs()
                            else {
                                out.parentFile?.mkdirs()
                                BufferedOutputStream(FileOutputStream(out), 64 * 1024).use { bos ->
                                    while (true) {
                                        val n = zis.read(buf)
                                        if (n <= 0) break
                                        bos.write(buf, 0, n)
                                    }
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
            piperEngine.initializeAsync(modelDir = dest)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun setupMediaSession() {
        val s = MediaSession(this, "CourseraTutorV8")
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { piperEngine.resume() }
            override fun onPause() { piperEngine.pause() }
            override fun onStop() { piperEngine.stop() }
            override fun onSkipToNext() { piperEngine.skipNextSegment() }
            override fun onSkipToPrevious() { piperEngine.skipPreviousSegment() }
            override fun onFastForward() { piperEngine.seekByMs(10_000L) }
            override fun onRewind() { piperEngine.seekByMs(-10_000L) }
        })
        s.isActive = true
        mediaSession = s
    }

    private fun syncMediaSession(snap: PlaybackSnapshot) {
        val s = mediaSession ?: return
        val pb = when (snap.state) {
            EngineState.PLAYING -> PlaybackState.STATE_PLAYING
            EngineState.BUFFERING -> PlaybackState.STATE_BUFFERING
            EngineState.PAUSED -> PlaybackState.STATE_PAUSED
            else -> PlaybackState.STATE_STOPPED
        }
        val acts = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
        s.setPlaybackState(PlaybackState.Builder().setActions(acts).setState(pb, snap.scenePositionMs, if (pb == PlaybackState.STATE_PLAYING) snap.speed else 0f).build())
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, activeScene.ifBlank { activeLesson })
                .putString(MediaMetadata.METADATA_KEY_ARTIST, activeCourse)
                .build()
        )
    }

    private fun applyFullscreen(enable: Boolean) {
        val ctrl = WindowInsetsControllerCompat(window, window.decorView)
        if (enable) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            ctrl.hide(WindowInsetsCompat.Type.systemBars())
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            WindowCompat.setDecorFitsSystemWindows(window, true)
            ctrl.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun enterPipMode(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        return try {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
        } catch (_: Exception) { false }
    }

    private fun performHaptic(kind: String) {
        try {
            if (kind == "tick" || kind == "seek") window.decorView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            else {
                val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vib?.vibrate(VibrationEffect.createOneShot(16L, VibrationEffect.DEFAULT_AMPLITUDE))
                else { @Suppress("DEPRECATION") vib?.vibrate(16L) }
            }
        } catch (_: Exception) {}
    }

    private fun buildDiagnostics(): JSONObject {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mi)
        return JSONObject().apply {
            put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("totalRamMb", mi.totalMem / (1024L * 1024L))
            put("availRamMb", mi.availMem / (1024L * 1024L))
            put("nativeHeapMb", (Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)).toInt())
        }
    }
}
