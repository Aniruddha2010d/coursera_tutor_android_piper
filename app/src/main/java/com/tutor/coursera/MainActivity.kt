package com.tutor.coursera

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.ByteArrayInputStream
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    companion object {
        private const val TAG = "CourseraTutor"
        private const val ASSET_ORIGIN = "https://appassets.androidplatform.net"
        private const val ENTRY_URL = "$ASSET_ORIGIN/assets/index.html"
        private const val ASR_SAMPLE_RATE = 16_000
        private const val MAX_PROGRESS_IMPORT_BYTES = 5 * 1024 * 1024
        private const val MAX_PENDING_JS_EVENTS = 64
    }

    private lateinit var rootContainer: FrameLayout
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var assetLoader: WebViewAssetLoader
    private lateinit var piper: PiperEngine

    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var androidTts: TextToSpeech? = null
    @Volatile private var androidTtsReady = false
    @Volatile private var voiceBackend: String = "piper"
    @Volatile private var currentPowerProfile: String = "balanced"

    private val audioLock = Any()
    private var mediaPlayer: MediaPlayer? = null
    private var mediaProgressJob: Job? = null
    private var speakDispatchJob: Job? = null

    private val speechGeneration = AtomicLong(0L)
    @Volatile private var activeUtteranceId: String? = null
    @Volatile private var activeBackend: String = "piper"
    @Volatile private var activeSpeed: Float = 1.0f
    @Volatile private var activeVolume: Float = 1.0f
    @Volatile private var pausedByAudioFocus: Boolean = false
    private val seedingComplete = CompletableDeferred<Unit>()

    private data class SystemTtsMeta(
        val utteranceId: String,
        val generation: Long,
        val sentenceIndex: Int,
        val sentenceCount: Int,
        val charStart: Int,
        val charEnd: Int,
        val estMs: Long,
        val baseElapsedMs: Long,
        val totalDurationMs: Long
    )

    private val systemTtsMap = ConcurrentHashMap<String, SystemTtsMeta>()

    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private var audioFocusRequest: AudioFocusRequest? = null
    @Volatile private var audioFocusHeld = false

    private val uiReady = AtomicBoolean(false)
    private val webViewDestroyed = AtomicBoolean(false)
    private val pendingJsEventsLock = Any()
    private val pendingJsEvents = ArrayDeque<Pair<String, JSONObject>>()

    private val asrListening = AtomicBoolean(false)
    @Volatile private var asrReady = false
    @Volatile private var asrModelName = "Not installed"
    @Volatile private var asrJob: Job? = null
    @Volatile private var activeAsrRequestId: String = ""
    @Volatile private var activeAsrMode: String = "command"
    @Volatile private var pendingAsrPermissionRequest: Pair<String, String>? = null

    @Volatile private var pendingCoursePickRequestId: String = ""
    @Volatile private var pendingVoicePickRequestId: String = ""
    @Volatile private var pendingProgressImportRequestId: String = ""
    @Volatile private var pendingProgressExport: Pair<String, String>? = null

    private var noisyReceiverRegistered = false
    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (activeUtteranceId != null) {
                    pauseActiveSpeechInternal(fromAudioFocus = false)
                }
                emitEvent("audioFocusChanged", JSONObject().put("state", "becoming_noisy"))
            }
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByAudioFocus = false
                stopAllSpeech(emitStopped = true)
                emitEvent("audioFocusChanged", JSONObject().put("state", "lost"))
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                pauseActiveSpeechInternal(fromAudioFocus = true)
                emitEvent("audioFocusChanged", JSONObject().put("state", "lost_transient"))
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                pauseActiveSpeechInternal(fromAudioFocus = true)
                emitEvent("audioFocusChanged", JSONObject().put("state", "ducked"))
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedByAudioFocus) {
                    pausedByAudioFocus = false
                    resumePausedSpeechInternal()
                }
                emitEvent("audioFocusChanged", JSONObject().put("state", "gained"))
            }
        }
    }

    private val pickCourseLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val reqId = pendingCoursePickRequestId
            pendingCoursePickRequestId = ""
            if (uri != null) {
                importCourseUri(reqId, uri)
            } else if (reqId.isNotEmpty()) {
                emitEvent(
                    "courseImported",
                    JSONObject()
                        .put("requestId", reqId)
                        .put("ok", false)
                        .put("filename", JSONObject.NULL)
                        .put("summary", JSONObject.NULL)
                        .put("error", "Import cancelled")
                )
            }
        }

    private val pickVoiceLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val reqId = pendingVoicePickRequestId
            pendingVoicePickRequestId = ""
            if (uri != null) {
                importPiperVoiceUri(reqId, uri)
            }
        }

    private val exportProgressLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
            val pending = pendingProgressExport
            pendingProgressExport = null
            if (pending == null) return@registerForActivityResult
            val (reqId, payloadJson) = pending
            if (uri == null) {
                emitEvent(
                    "progressExported",
                    JSONObject()
                        .put("requestId", reqId)
                        .put("ok", false)
                        .put("displayName", JSONObject.NULL)
                        .put("error", "Export cancelled")
                )
                return@registerForActivityResult
            }
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payloadJson.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException("Could not open destination document")
                    val name = queryDisplayName(uri)
                    emitEvent(
                        "progressExported",
                        JSONObject()
                            .put("requestId", reqId)
                            .put("ok", true)
                            .put("displayName", name)
                            .put("error", JSONObject.NULL)
                    )
                } catch (e: Exception) {
                    emitEvent(
                        "progressExported",
                        JSONObject()
                            .put("requestId", reqId)
                            .put("ok", false)
                            .put("displayName", JSONObject.NULL)
                            .put("error", e.message ?: "Export failed")
                    )
                }
            }
        }

    private val importProgressLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val reqId = pendingProgressImportRequestId
            pendingProgressImportRequestId = ""
            if (uri == null) {
                if (reqId.isNotEmpty()) {
                    emitEvent(
                        "progressImported",
                        JSONObject()
                            .put("requestId", reqId)
                            .put("ok", false)
                            .put("payload", JSONObject.NULL)
                            .put("error", "Import cancelled")
                    )
                }
                return@registerForActivityResult
            }
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val bytes = contentResolver.openInputStream(uri)?.use { inp ->
                        val data = inp.readBytes()
                        if (data.size > MAX_PROGRESS_IMPORT_BYTES) {
                            throw IllegalStateException("Backup file exceeds 5 MB limit")
                        }
                        data
                    } ?: throw IllegalStateException("Could not read selected backup file")
                    val parsed = JSONObject(bytes.toString(Charsets.UTF_8))
                    emitEvent(
                        "progressImported",
                        JSONObject()
                            .put("requestId", reqId)
                            .put("ok", true)
                            .put("payload", parsed)
                            .put("error", JSONObject.NULL)
                    )
                } catch (e: Exception) {
                    emitEvent(
                        "progressImported",
                        JSONObject()
                            .put("requestId", reqId)
                            .put("ok", false)
                            .put("payload", JSONObject.NULL)
                            .put("error", e.message ?: "Invalid progress backup JSON")
                    )
                }
            }
        }

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val pending = pendingAsrPermissionRequest
            pendingAsrPermissionRequest = null
            if (pending == null) return@registerForActivityResult
            val (reqId, mode) = pending
            if (granted) {
                beginAsrCapture(reqId, mode)
            } else {
                emitAsrState(
                    requestId = reqId,
                    state = "permission_required",
                    mode = mode,
                    rmsLevel = 0.0,
                    error = "Microphone permission denied."
                )
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureBlueWhiteSystemBars()

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#EFF6FF"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#EFF6FF"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        fullscreenContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        rootContainer.addView(webView)
        rootContainer.addView(fullscreenContainer)
        setContentView(rootContainer)

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { view, insets ->
            if (customFullscreenView != null) {
                view.setPadding(0, 0, 0, 0)
            } else {
                val sys = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                view.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            }
            insets
        }

        assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .addPathHandler(
                "/pack/",
                object : WebViewAssetLoader.PathHandler {
                    override fun handle(path: String): WebResourceResponse? {
                        val separator = path.indexOf('/')
                        if (separator <= 0 || separator == path.lastIndex) return null
                        val filename = Uri.decode(path.substring(0, separator))
                        val assetPath = Uri.decode(path.substring(separator + 1))
                        val course = resolveSafeCourseFile(filename) ?: return null
                        val bytes = RustBridge.readPackAsset(course.absolutePath, assetPath) ?: return null
                        val mimeType = when (assetPath.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                            "svg" -> "image/svg+xml"
                            "png" -> "image/png"
                            "webp" -> "image/webp"
                            "jpg", "jpeg" -> "image/jpeg"
                            "ogg", "opus" -> "audio/ogg"
                            "mp3" -> "audio/mpeg"
                            "json" -> "application/json"
                            "woff2" -> "font/woff2"
                            "ttf" -> "font/ttf"
                            else -> "application/octet-stream"
                        }
                        val encoding = if (mimeType.startsWith("text/") || mimeType == "application/json" ||
                            mimeType == "image/svg+xml"
                        ) "UTF-8" else null
                        return WebResourceResponse(mimeType, encoding, ByteArrayInputStream(bytes))
                    }
                }
            )
            .build()

        piper = PiperEngine(
            context = this,
            onStatusChanged = { snap -> emitPiperStatus(snap) },
            onStateChanged = { event ->
                if (event.utteranceId == activeUtteranceId) {
                    if (event.state in setOf("completed", "stopped", "error")) {
                        releasePlaybackAudioFocus()
                    }
                    emitEvent(
                        "ttsState",
                        JSONObject()
                            .put("utteranceId", event.utteranceId)
                            .put("state", event.state)
                            .put("backend", event.backend)
                            .put("error", event.error ?: JSONObject.NULL)
                    )
                }
            },
            onProgress = { prog ->
                if (prog.utteranceId == activeUtteranceId) {
                    emitEvent(
                        "ttsProgress",
                        JSONObject()
                            .put("utteranceId", prog.utteranceId)
                            .put("sentenceIndex", prog.sentenceIndex)
                            .put("sentenceCount", prog.sentenceCount)
                            .put("charStart", prog.charStart)
                            .put("charEnd", prog.charEnd)
                            .put("elapsedMs", prog.elapsedMs)
                            .put("durationMs", prog.durationMs)
                            .put("fraction", prog.fraction)
                    )
                }
            },
            onPrecacheProgress = { progress ->
                emitEvent(
                    "ttsPrecacheProgress",
                    JSONObject()
                        .put("requestId", progress.requestId)
                        .put("done", progress.done)
                        .put("total", progress.total)
                        .put(
                            "percent",
                            if (progress.total == 0) 0 else (progress.done * 100 / progress.total)
                        )
                        .put("cachedMb", progress.cachedMb)
                        .put("status", progress.status)
                )
            }
        )
        if (!noisyReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        }
        piper.initAsync()

        androidTts = TextToSpeech(this, this)
        seedBundledCoursesAsync()
        initTinyAsrAsync()

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mediaPlaybackRequiresUserGesture = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.builtInZoomControls = false
        settings.displayZoomControls = false

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url.toString()
                return !url.startsWith(ASSET_ORIGIN)
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null || customFullscreenView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customFullscreenView = view
                customViewCallback = callback
                fullscreenContainer.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                fullscreenContainer.visibility = View.VISIBLE
                rootContainer.setPadding(0, 0, 0, 0)
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }

            override fun onHideCustomView() {
                exitCustomFullscreen()
            }
        }

        val jsBridge = AndroidTutorBridge()
        webView.addJavascriptInterface(jsBridge, "AndroidBridge")
        webView.addJavascriptInterface(jsBridge, "AndroidTutor")

        if (savedInstanceState != null) {
            val restored = webView.restoreState(savedInstanceState)
            if (restored == null) {
                webView.loadUrl(ENTRY_URL)
            }
        } else {
            webView.loadUrl(ENTRY_URL)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customFullscreenView != null) {
                    exitCustomFullscreen()
                    return
                }
                if (webViewDestroyed.get()) {
                    finish()
                    return
                }
                webView.evaluateJavascript(
                    "(typeof window.handleAndroidBack === 'function' && window.handleAndroidBack()) === true"
                ) { consumed ->
                    if (isFinishing || isDestroyed) return@evaluateJavascript
                    if (consumed != "true") {
                        if (webView.canGoBack()) {
                            webView.goBack()
                        } else {
                            finish()
                        }
                    }
                }
            }
        })
    }

    @Suppress("DEPRECATION")
    private fun configureBlueWhiteSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.parseColor("#FFFFFF")
        window.navigationBarColor = Color.parseColor("#EFF6FF")
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
    }

    private fun exitCustomFullscreen() {
        val view = customFullscreenView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        customFullscreenView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        WindowInsetsControllerCompat(window, window.decorView).apply {
            show(WindowInsetsCompat.Type.systemBars())
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        ViewCompat.requestApplyInsets(rootContainer)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!webViewDestroyed.get()) {
            webView.saveState(outState)
        }
    }

    override fun onStart() {
        super.onStart()
        if (!webViewDestroyed.get()) {
            webView.onResume()
        }
    }

    override fun onPause() {
        stopAsrCaptureInternal(emitFinal = false)
        super.onPause()
    }

    override fun onStop() {
        if (!isChangingConfigurations && activeUtteranceId != null) {
            pauseActiveSpeechInternal(fromAudioFocus = false)
        }
        if (!webViewDestroyed.get()) {
            webView.onPause()
        }
        super.onStop()
    }

    override fun onDestroy() {
        webViewDestroyed.set(true)
        if (noisyReceiverRegistered) {
            try {
                unregisterReceiver(becomingNoisyReceiver)
            } catch (_: Exception) {}
            noisyReceiverRegistered = false
        }
        stopAsrCaptureInternal(emitFinal = false)
        stopAllSpeech(emitStopped = false)
        piper.release()
        try {
            androidTts?.stop()
            androidTts?.shutdown()
        } catch (_: Exception) {}
        androidTts = null

        try {
            RustBridge.asrRelease()
        } catch (_: Exception) {}

        try {
            webView.removeJavascriptInterface("AndroidBridge")
            webView.removeJavascriptInterface("AndroidTutor")
            webView.stopLoading()
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        } catch (_: Exception) {}

        super.onDestroy()
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            androidTtsReady = false
            return
        }
        androidTts?.language = Locale.US
        androidTtsReady = true
        androidTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val meta = utteranceId?.let { systemTtsMap[it] } ?: return
                if (meta.generation != speechGeneration.get()) return
                if (meta.sentenceIndex == 0) {
                    emitEvent(
                        "ttsState",
                        JSONObject()
                            .put("utteranceId", meta.utteranceId)
                            .put("state", "playing")
                            .put("backend", "system")
                            .put("error", JSONObject.NULL)
                    )
                }
                emitEvent(
                    "ttsProgress",
                    JSONObject()
                        .put("utteranceId", meta.utteranceId)
                        .put("sentenceIndex", meta.sentenceIndex)
                        .put("sentenceCount", meta.sentenceCount)
                        .put("charStart", meta.charStart)
                        .put("charEnd", meta.charEnd)
                        .put("elapsedMs", meta.baseElapsedMs)
                        .put("durationMs", meta.totalDurationMs)
                        .put(
                            "fraction",
                            (meta.baseElapsedMs.toDouble() / meta.totalDurationMs.toDouble().coerceAtLeast(1.0))
                                .coerceIn(0.0, 1.0)
                        )
                )
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                val meta = utteranceId?.let { systemTtsMap[it] } ?: return
                if (meta.generation != speechGeneration.get()) return
                val span = (meta.charEnd - meta.charStart).coerceAtLeast(1)
                val innerFrac = (end.toDouble() / span.toDouble()).coerceIn(0.0, 1.0)
                val elapsed = meta.baseElapsedMs + (meta.estMs * innerFrac).toLong()
                emitEvent(
                    "ttsProgress",
                    JSONObject()
                        .put("utteranceId", meta.utteranceId)
                        .put("sentenceIndex", meta.sentenceIndex)
                        .put("sentenceCount", meta.sentenceCount)
                        .put("charStart", meta.charStart + start.coerceAtLeast(0))
                        .put("charEnd", (meta.charStart + end).coerceAtMost(meta.charEnd))
                        .put("elapsedMs", elapsed)
                        .put("durationMs", meta.totalDurationMs)
                        .put(
                            "fraction",
                            (elapsed.toDouble() / meta.totalDurationMs.toDouble().coerceAtLeast(1.0))
                                .coerceIn(0.0, 1.0)
                        )
                )
            }

            override fun onDone(utteranceId: String?) {
                val meta = utteranceId?.let { systemTtsMap.remove(it) } ?: return
                if (meta.generation != speechGeneration.get()) return
                if (meta.sentenceIndex == meta.sentenceCount - 1) {
                    releasePlaybackAudioFocus()
                    emitEvent(
                        "ttsProgress",
                        JSONObject()
                            .put("utteranceId", meta.utteranceId)
                            .put("sentenceIndex", meta.sentenceIndex)
                            .put("sentenceCount", meta.sentenceCount)
                            .put("charStart", meta.charStart)
                            .put("charEnd", meta.charEnd)
                            .put("elapsedMs", meta.totalDurationMs)
                            .put("durationMs", meta.totalDurationMs)
                            .put("fraction", 1.0)
                    )
                    emitEvent(
                        "ttsState",
                        JSONObject()
                            .put("utteranceId", meta.utteranceId)
                            .put("state", "completed")
                            .put("backend", "system")
                            .put("error", JSONObject.NULL)
                    )
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handleSystemTtsError(utteranceId, -1)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                handleSystemTtsError(utteranceId, errorCode)
            }
        })
    }

    private fun handleSystemTtsError(utteranceId: String?, errorCode: Int) {
        val meta = utteranceId?.let { systemTtsMap.remove(it) } ?: return
        if (meta.generation != speechGeneration.get()) return
        releasePlaybackAudioFocus()
        emitEvent(
            "ttsState",
            JSONObject()
                .put("utteranceId", meta.utteranceId)
                .put("state", "error")
                .put("backend", "system")
                .put("error", "Android TTS error (code $errorCode)")
        )
    }

    private fun coursesDir(): File = File(filesDir, "courses").apply { mkdirs() }
    private fun audioDir(): File = File(filesDir, "audio").apply { mkdirs() }
    private fun asrDir(): File = File(filesDir, "tinyasr").apply { mkdirs() }

    private fun resolveSafeCourseFile(filename: String): File? {
        if (filename.isBlank() || filename.contains('/') || filename.contains('\\') || filename.contains("..")) {
            return null
        }
        val base = coursesDir().canonicalFile
        val candidate = File(base, filename).canonicalFile
        val prefix = base.path + File.separator
        return if (candidate.path.startsWith(prefix) && candidate.isFile) candidate else null
    }

    private fun seedBundledCoursesAsync() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val prefs = getSharedPreferences("course_seed", MODE_PRIVATE)
                val pkgInfo = packageManager.getPackageInfo(packageName, 0)
                val version = PackageInfoCompat.getLongVersionCode(pkgInfo)
                if (version <= prefs.getLong("seeded_version_long", 0L)) return@launch

                val bundled = assets.list("courses").orEmpty().filter { it.endsWith(".course.json") }
                val targetDir = coursesDir()
                bundled.forEach { name ->
                    val dst = File(targetDir, name)
                    val tmp = File(targetDir, ".$name.${System.nanoTime()}.tmp")
                    assets.open("courses/$name").use { inp ->
                        FileOutputStream(tmp).use { out -> inp.copyTo(out) }
                    }
                    if (!tmp.renameTo(dst)) {
                        tmp.copyTo(dst, overwrite = true)
                        tmp.delete()
                    }
                }
                prefs.edit().putLong("seeded_version_long", version).apply()
            } catch (e: Exception) {
                Log.e(TAG, "Could not seed bundled courses", e)
            } finally {
                seedingComplete.complete(Unit)
            }
        }
    }

    private fun initTinyAsrAsync() {
        lifecycleScope.launch(Dispatchers.IO) {
            val target = asrDir()
            try {
                val bundled = assets.list("tinyasr").orEmpty()
                if (bundled.isNotEmpty() && target.listFiles().isNullOrEmpty()) {
                    copyAssetFolder("tinyasr", target)
                }
            } catch (_: Exception) {}

            val res = RustBridge.asrInit(target.absolutePath, 2)
            if (res.ok && res.data != null) {
                asrReady = res.data.optBoolean("ready", true)
                asrModelName = res.data.optString("model_name", "tinyasr")
                emitAsrState("", "ready", activeAsrMode, 0.0, null)
            } else {
                asrReady = false
                asrModelName = "Not installed"
                emitAsrState("", "unavailable", activeAsrMode, 0.0, res.error)
            }
        }
    }

    private fun copyAssetFolder(assetPath: String, dstDir: File) {
        val list = assets.list(assetPath) ?: return
        if (list.isEmpty()) {
            if (assetPath.endsWith("/.keep")) return
            dstDir.parentFile?.mkdirs()
            assets.open(assetPath).use { inp ->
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

    private fun queryDisplayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) return c.getString(idx) ?: "file"
        }
        return uri.lastPathSegment ?: "file"
    }

    private fun importCourseUri(requestId: String, uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            val displayName = queryDisplayName(uri)
            val ext = when {
                displayName.endsWith(".tutorpack", ignoreCase = true) -> ".tutorpack"
                displayName.endsWith(".zip", ignoreCase = true) -> ".zip"
                else -> ".json"
            }
            val tmpFile = File.createTempFile("course-import-", ext, cacheDir)
            try {
                emitImportProgress(requestId, "copying", 20, "Reading $displayName\u2026")
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tmpFile).use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Could not read selected file")

                emitImportProgress(requestId, "validating", 65, "Validating course pack in Rust\u2026")
                val res = RustBridge.importCourseFile(tmpFile.absolutePath, coursesDir().absolutePath)
                if (!res.ok || res.data == null) {
                    emitEvent(
                        "courseImported",
                        JSONObject()
                            .put("requestId", requestId)
                            .put("ok", false)
                            .put("filename", JSONObject.NULL)
                            .put("summary", JSONObject.NULL)
                            .put("error", res.error ?: "Invalid course pack")
                    )
                    return@launch
                }

                emitImportProgress(requestId, "saving", 100, "Course saved")
                emitEvent(
                    "courseImported",
                    JSONObject()
                        .put("requestId", requestId)
                        .put("ok", true)
                        .put("filename", res.data.optString("filename"))
                        .put("summary", res.data.optJSONObject("summary") ?: JSONObject.NULL)
                        .put("error", JSONObject.NULL)
                )
            } catch (e: Exception) {
                emitEvent(
                    "courseImported",
                    JSONObject()
                        .put("requestId", requestId)
                        .put("ok", false)
                        .put("filename", JSONObject.NULL)
                        .put("summary", JSONObject.NULL)
                        .put("error", e.message ?: "Course import failed")
                )
            } finally {
                tmpFile.delete()
            }
        }
    }

    private fun importPiperVoiceUri(requestId: String, uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            val name = queryDisplayName(uri)
            if (!name.endsWith(".tar.bz2", ignoreCase = true)) {
                emitToast("warn", "Select a sherpa-onnx Piper voice .tar.bz2 archive.")
                return@launch
            }
            val tmp = File(cacheDir, "piper-voice-${System.nanoTime()}.tar.bz2")
            try {
                emitToast("info", "Unpacking Piper voice in Rust\u2026")
                contentResolver.openInputStream(uri)?.use { inp ->
                    FileOutputStream(tmp).use { out -> inp.copyTo(out) }
                } ?: throw IllegalStateException("Could not open selected archive")

                val customDir = File(filesDir, "piper_custom")
                val res = RustBridge.extractPiperTarBz2(tmp.absolutePath, customDir.absolutePath)
                if (!res.ok) {
                    emitToast("error", res.error ?: "Failed to extract Piper archive")
                    return@launch
                }
                piper.reloadFromDirectoryAsync(customDir)
                emitToast("success", "Switched to custom Piper voice: ${res.data?.optString("model_name") ?: name}")
            } catch (e: Exception) {
                emitToast("error", "Voice import error: ${e.message}")
            } finally {
                tmp.delete()
            }
        }
    }

    private fun requestPlaybackAudioFocus(): Boolean {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener(audioFocusListener)
            .setWillPauseWhenDucked(true)
            .build()
        audioFocusRequest = request
        val granted = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        audioFocusHeld = granted
        return granted
    }

    private fun releasePlaybackAudioFocus() {
        if (!audioFocusHeld) return
        audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        audioFocusHeld = false
    }

    private fun pauseActiveSpeechInternal(fromAudioFocus: Boolean) {
        if (activeUtteranceId == null) return
        pausedByAudioFocus = fromAudioFocus
        when (activeBackend) {
            "piper" -> {
                piper.pause()
                if (!fromAudioFocus) releasePlaybackAudioFocus()
            }
            "mp3" -> synchronized(audioLock) {
                try {
                    if (mediaPlayer?.isPlaying == true) {
                        mediaPlayer?.pause()
                        if (!fromAudioFocus) releasePlaybackAudioFocus()
                        activeUtteranceId?.let { uid ->
                            emitEvent(
                                "ttsState",
                                JSONObject()
                                    .put("utteranceId", uid)
                                    .put("state", "paused")
                                    .put("backend", "mp3")
                                    .put("error", JSONObject.NULL)
                            )
                        }
                    }
                } catch (_: Exception) {}
            }
            "system" -> stopAllSpeech(emitStopped = true)
        }
    }

    private fun resumePausedSpeechInternal() {
        val uid = activeUtteranceId ?: return
        if (!audioFocusHeld && !requestPlaybackAudioFocus()) {
            emitEvent("audioFocusChanged", JSONObject().put("state", "lost"))
            return
        }
        pausedByAudioFocus = false
        when (activeBackend) {
            "piper" -> piper.resume()
            "mp3" -> synchronized(audioLock) {
                try {
                    mediaPlayer?.playbackParams = PlaybackParams().setSpeed(activeSpeed)
                    mediaPlayer?.start()
                    emitEvent(
                        "ttsState",
                        JSONObject()
                            .put("utteranceId", uid)
                            .put("state", "playing")
                            .put("backend", "mp3")
                            .put("error", JSONObject.NULL)
                    )
                } catch (_: Exception) {}
            }
        }
    }

    private fun setPlaybackSpeedInternal(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        activeSpeed = clamped
        when (activeBackend) {
            "piper" -> piper.setSpeed(clamped)
            "mp3" -> synchronized(audioLock) {
                try {
                    if (mediaPlayer?.isPlaying == true) {
                        mediaPlayer?.playbackParams = PlaybackParams().setSpeed(clamped)
                    }
                } catch (_: Exception) {}
            }
            "system" -> {
                try {
                    androidTts?.setSpeechRate(clamped)
                } catch (_: Exception) {}
            }
        }
    }

    private fun setPlaybackVolumeInternal(volume: Float) {
        val clamped = volume.coerceIn(0.0f, 1.0f)
        activeVolume = clamped
        piper.setVolume(clamped)
        synchronized(audioLock) {
            try {
                mediaPlayer?.setVolume(clamped, clamped)
            } catch (_: Exception) {}
        }
    }

    private fun stopAllSpeech(emitStopped: Boolean) {
        speechGeneration.incrementAndGet()
        pausedByAudioFocus = false
        val prevUid = activeUtteranceId
        val prevBackend = activeBackend
        activeUtteranceId = null

        speakDispatchJob?.cancel()
        speakDispatchJob = null
        mediaProgressJob?.cancel()
        mediaProgressJob = null
        systemTtsMap.clear()

        piper.stop()

        synchronized(audioLock) {
            try {
                mediaPlayer?.stop()
            } catch (_: Exception) {}
            try {
                mediaPlayer?.release()
            } catch (_: Exception) {}
            mediaPlayer = null
        }

        try {
            androidTts?.stop()
        } catch (_: Exception) {}

        releasePlaybackAudioFocus()

        if (emitStopped && prevUid != null && prevBackend != "piper") {
            emitEvent(
                "ttsState",
                JSONObject()
                    .put("utteranceId", prevUid)
                    .put("state", "stopped")
                    .put("backend", prevBackend)
                    .put("error", JSONObject.NULL)
            )
        }
    }

    private fun speakScene(
        utteranceId: String,
        courseId: String,
        sessionId: String,
        sceneIdx: Int,
        segIdx: Int,
        text: String,
        speed: Float
    ) {
        stopAllSpeech(emitStopped = false)
        if (!requestPlaybackAudioFocus()) {
            emitEvent("audioFocusChanged", JSONObject().put("state", "lost"))
            emitEvent(
                "ttsState",
                JSONObject()
                    .put("utteranceId", utteranceId)
                    .put("state", "error")
                    .put("backend", voiceBackend)
                    .put("error", "Audio focus denied")
            )
            return
        }

        val myGen = speechGeneration.incrementAndGet()
        activeUtteranceId = utteranceId
        val spd = speed.coerceIn(0.5f, 2.0f)
        activeSpeed = spd
        val subject = courseSubject(courseId)

        speakDispatchJob = lifecycleScope.launch(Dispatchers.IO) {
            if (myGen != speechGeneration.get()) return@launch

            val safeSession = sessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val mp3 = File(audioDir(), "${safeSession}_${sceneIdx}_${segIdx}.mp3")
                .takeIf { it.isFile }
                ?: File(audioDir(), "${safeSession}_${sceneIdx}.mp3").takeIf { it.isFile }

            if (mp3 != null && startMp3Playback(utteranceId, mp3, spd, myGen)) {
                return@launch
            }

            if (voiceBackend == "piper" && piper.ready) {
                activeBackend = "piper"
                piper.speak(utteranceId, text, spd, subject)
                return@launch
            }

            val sysTts = androidTts
            if (androidTtsReady && sysTts != null) {
                activeBackend = "system"
                startSystemTtsPlayback(sysTts, utteranceId, text, subject, spd, myGen)
                return@launch
            }

            releasePlaybackAudioFocus()
            if (myGen == speechGeneration.get()) {
                activeUtteranceId = null
                emitEvent(
                    "ttsState",
                    JSONObject()
                        .put("utteranceId", utteranceId)
                        .put("state", "error")
                        .put("backend", voiceBackend)
                        .put("error", "No speech backend is ready yet.")
                )
            }
        }
    }

    private fun startMp3Playback(
        utteranceId: String,
        mp3: File,
        speed: Float,
        generation: Long
    ): Boolean {
        return try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(mp3.absolutePath)
            mp.prepare()
            if (generation != speechGeneration.get()) {
                mp.release()
                return true
            }
            mp.playbackParams = PlaybackParams().setSpeed(speed)
            mp.setVolume(activeVolume, activeVolume)
            val totalDurationMs = mp.duration.toLong().coerceAtLeast(1L)

            mp.setOnCompletionListener {
                mediaProgressJob?.cancel()
                if (generation == speechGeneration.get()) {
                    releasePlaybackAudioFocus()
                    emitEvent(
                        "ttsProgress",
                        JSONObject()
                            .put("utteranceId", utteranceId)
                            .put("sentenceIndex", 0)
                            .put("sentenceCount", 1)
                            .put("charStart", 0)
                            .put("charEnd", 0)
                            .put("elapsedMs", totalDurationMs)
                            .put("durationMs", totalDurationMs)
                            .put("fraction", 1.0)
                    )
                    emitEvent(
                        "ttsState",
                        JSONObject()
                            .put("utteranceId", utteranceId)
                            .put("state", "completed")
                            .put("backend", "mp3")
                            .put("error", JSONObject.NULL)
                    )
                }
            }
            mp.setOnErrorListener { _, what, extra ->
                mediaProgressJob?.cancel()
                if (generation == speechGeneration.get()) {
                    releasePlaybackAudioFocus()
                    emitEvent(
                        "ttsState",
                        JSONObject()
                            .put("utteranceId", utteranceId)
                            .put("state", "error")
                            .put("backend", "mp3")
                            .put("error", "MediaPlayer error ($what/$extra)")
                    )
                }
                true
            }

            synchronized(audioLock) {
                mediaPlayer = mp
            }
            activeBackend = "mp3"
            mp.start()
            emitEvent(
                "ttsState",
                JSONObject()
                    .put("utteranceId", utteranceId)
                    .put("state", "playing")
                    .put("backend", "mp3")
                    .put("error", JSONObject.NULL)
            )
            mediaProgressJob = lifecycleScope.launch(Dispatchers.IO) {
                while (isActive && generation == speechGeneration.get()) {
                    val pos = synchronized(audioLock) {
                        try {
                            if (mediaPlayer === mp && mp.isPlaying) mp.currentPosition.toLong() else -1L
                        } catch (_: Exception) {
                            -1L
                        }
                    }
                    if (pos >= 0L) {
                        emitEvent(
                            "ttsProgress",
                            JSONObject()
                                .put("utteranceId", utteranceId)
                                .put("sentenceIndex", 0)
                                .put("sentenceCount", 1)
                                .put("charStart", 0)
                                .put("charEnd", 0)
                                .put("elapsedMs", pos)
                                .put("durationMs", totalDurationMs)
                                .put("fraction", (pos.toDouble() / totalDurationMs.toDouble()).coerceIn(0.0, 1.0))
                        )
                    }
                    delay(140L)
                }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Offline MP3 playback failed, falling back to TTS", e)
            false
        }
    }

    private fun startSystemTtsPlayback(
        tts: TextToSpeech,
        utteranceId: String,
        rawText: String,
        subject: String,
        speed: Float,
        generation: Long
    ) {
        val plan = RustBridge.prepareSpeechPlan(rawText, subject)
        val sentencesJson = plan.data?.optJSONArray("sentences") ?: JSONArray()
        val items = ArrayList<JSONObject>()
        for (i in 0 until sentencesJson.length()) {
            sentencesJson.optJSONObject(i)?.let { items.add(it) }
        }
        if (items.isEmpty()) {
            val clean = rawText.trim()
            if (clean.isEmpty()) {
                releasePlaybackAudioFocus()
                emitEvent(
                    "ttsState",
                    JSONObject()
                        .put("utteranceId", utteranceId)
                        .put("state", "completed")
                        .put("backend", "system")
                        .put("error", JSONObject.NULL)
                )
                return
            }
            items.add(
                JSONObject()
                    .put("text", clean)
                    .put("char_start", 0)
                    .put("char_end", clean.length)
                    .put("est_ms", 2000L)
            )
        }

        val totalMs = items.sumOf { (it.optLong("est_ms", 1500L) / speed).toLong().coerceAtLeast(300L) }
            .coerceAtLeast(1L)
        tts.setPitch(1.0f)
        tts.setSpeechRate(speed)

        var baseMs = 0L
        items.forEachIndexed { idx, obj ->
            if (generation != speechGeneration.get()) return
            val sText = obj.optString("text")
            val est = (obj.optLong("est_ms", 1500L) / speed).toLong().coerceAtLeast(300L)
            val internalId = "${utteranceId}_${generation}_$idx"
            systemTtsMap[internalId] = SystemTtsMeta(
                utteranceId = utteranceId,
                generation = generation,
                sentenceIndex = idx,
                sentenceCount = items.size,
                charStart = obj.optInt("char_start", 0),
                charEnd = obj.optInt("char_end", sText.length),
                estMs = est,
                baseElapsedMs = baseMs,
                totalDurationMs = totalMs
            )
            baseMs += est
            val queueMode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val ttsParams = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, activeVolume)
            }
            tts.speak(sText, queueMode, ttsParams, internalId)
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun beginAsrCapture(requestId: String, mode: String) {
        if (!asrReady) {
            emitAsrState(
                requestId = requestId,
                state = "unavailable",
                mode = mode,
                rmsLevel = 0.0,
                error = "TinyASR model is not installed in filesDir/tinyasr."
            )
            return
        }
        if (!hasRecordAudioPermission()) {
            pendingAsrPermissionRequest = requestId to mode
            emitAsrState(requestId, "permission_required", mode, 0.0, "Microphone permission required.")
            runOnUiThread {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
            return
        }

        stopAllSpeech(emitStopped = true)
        stopAsrCaptureInternal(emitFinal = false)

        activeAsrRequestId = requestId
        activeAsrMode = mode
        asrListening.set(true)
        asrJob = lifecycleScope.launch(Dispatchers.IO) {
            runAsrCaptureLoop(requestId, mode)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runAsrCaptureLoop(requestId: String, mode: String) {
        RustBridge.asrReset()
        val minBuf = AudioRecord.getMinBufferSize(
            ASR_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(ASR_SAMPLE_RATE / 2)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                ASR_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (e: Exception) {
            asrListening.set(false)
            emitAsrState(requestId, "error", mode, 0.0, "AudioRecord init failed: ${e.message}")
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            asrListening.set(false)
            emitAsrState(requestId, "error", mode, 0.0, "Microphone could not be initialized.")
            return
        }

        val frameBytes = ByteArray(3200)
        try {
            recorder.startRecording()
            emitAsrState(requestId, "listening", mode, 0.0, null)

            while (asrListening.get() && !webViewDestroyed.get()) {
                val read = recorder.read(frameBytes, 0, frameBytes.size)
                if (read <= 0) continue
                val slice = if (read == frameBytes.size) frameBytes else frameBytes.copyOf(read)
                val rms = computePcm16Rms(slice)
                emitAsrState(requestId, "listening", mode, rms, null)

                val res = RustBridge.asrProcessPcm(slice, ASR_SAMPLE_RATE, false)
                if (res.ok && res.data != null) {
                    val partial = res.data.optString("partial", "")
                    val conf = res.data.optDouble("confidence", 0.0)
                    if (partial.isNotEmpty()) {
                        emitAsrTranscript(requestId, partial, "", false, conf, mode)
                    }
                }
            }

            emitAsrState(requestId, "processing", mode, 0.0, null)
            val finalRes = RustBridge.asrProcessPcm(ByteArray(0), ASR_SAMPLE_RATE, true)
            if (finalRes.ok && finalRes.data != null) {
                val finalText = finalRes.data.optString("final_text", "")
                val conf = finalRes.data.optDouble("confidence", 0.0)
                emitAsrTranscript(requestId, "", finalText, true, conf, mode)
            }
            emitAsrState(requestId, "stopped", mode, 0.0, null)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            emitAsrState(requestId, "error", mode, 0.0, "ASR capture error: ${e.message}")
        } finally {
            asrListening.set(false)
            try {
                recorder.stop()
            } catch (_: Exception) {}
            try {
                recorder.release()
            } catch (_: Exception) {}
        }
    }

    private fun stopAsrCaptureInternal(emitFinal: Boolean) {
        val wasListening = asrListening.getAndSet(false)
        if (!emitFinal) {
            asrJob?.cancel()
            asrJob = null
            if (wasListening) {
                emitAsrState(activeAsrRequestId, "stopped", activeAsrMode, 0.0, null)
            }
        }
    }

    private fun computePcm16Rms(bytes: ByteArray): Double {
        val samples = bytes.size / 2
        if (samples <= 0) return 0.0
        var sumSq = 0.0
        var i = 0
        while (i + 1 < bytes.size) {
            val lo = bytes[i].toInt() and 0xFF
            val hi = bytes[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
            sumSq += sample * sample
            i += 2
        }
        return (sqrt(sumSq / samples) * 3.0).coerceIn(0.0, 1.0)
    }

    private fun matchVoiceCommand(text: String): String? {
        val norm = text.trim().lowercase(Locale.ROOT)
        return when {
            norm.contains("pause") || norm.contains("stop") -> "pause"
            norm.contains("play") || norm.contains("resume") -> "play"
            norm.contains("next") -> "next_scene"
            norm.contains("previous") || norm.contains("back") -> "prev_scene"
            norm.contains("repeat") || norm.contains("again") -> "repeat"
            norm.contains("quiz") -> "open_quiz"
            norm.contains("cram") -> "cram_mode"
            else -> null
        }
    }

    private fun courseSubject(courseId: String): String {
        val id = courseId.lowercase(Locale.ROOT)
        return when {
            "phys" in id -> "physics"
            "chem" in id -> "chemistry"
            "math" in id -> "math"
            else -> ""
        }
    }

    private fun piperStatusJson(snap: PiperStatusSnapshot): JSONObject =
        JSONObject()
            .put("ready", snap.ready)
            .put("modelName", snap.modelName)
            .put("backend", voiceBackend)
            .put("statusMessage", snap.statusMessage)
            .put("sampleRate", snap.sampleRate)
            .put("threads", snap.threads)
            .put("pauseMs", snap.pauseMs)
            .put("cacheFiles", snap.cacheFiles)
            .put("cacheMb", snap.cacheMb)
            .put("activeSid", snap.activeSid)
            .put("engineName", snap.engineName)
            .put("numSteps", snap.numSteps)
            .put("speakerCount", snap.speakerCount)
            .put("powerProfile", currentPowerProfile)

    private fun emitPiperStatus(snap: PiperStatusSnapshot) {
        emitEvent("piperStatus", piperStatusJson(snap))
    }

    private fun emitAsrState(
        requestId: String,
        state: String,
        mode: String,
        rmsLevel: Double,
        error: String?
    ) {
        emitEvent(
            "asrState",
            JSONObject()
                .put("requestId", requestId)
                .put("state", state)
                .put("mode", mode)
                .put("modelName", asrModelName)
                .put("rmsLevel", rmsLevel)
                .put("error", error ?: JSONObject.NULL)
        )
    }

    private fun emitAsrTranscript(
        requestId: String,
        partial: String,
        finalText: String,
        isFinal: Boolean,
        confidence: Double,
        mode: String
    ) {
        val cmd = if (mode == "command") matchVoiceCommand(if (isFinal) finalText else partial) else null
        emitEvent(
            "asrTranscript",
            JSONObject()
                .put("requestId", requestId)
                .put("partial", partial)
                .put("finalText", finalText)
                .put("isFinal", isFinal)
                .put("confidence", confidence)
                .put("matchedCommand", cmd ?: JSONObject.NULL)
        )
    }

    private fun emitImportProgress(requestId: String, stage: String, percent: Int, message: String) {
        emitEvent(
            "courseImportProgress",
            JSONObject()
                .put("requestId", requestId)
                .put("stage", stage)
                .put("percent", percent.coerceIn(0, 100))
                .put("message", message)
        )
    }

    private fun emitToast(level: String, message: String) {
        emitEvent(
            "appToast",
            JSONObject()
                .put("level", level)
                .put("message", message)
        )
    }

    private fun emitEvent(eventName: String, payload: JSONObject) {
        if (webViewDestroyed.get() || isDestroyed || isFinishing) return
        if (!uiReady.get()) {
            synchronized(pendingJsEventsLock) {
                while (pendingJsEvents.size >= MAX_PENDING_JS_EVENTS) {
                    pendingJsEvents.removeFirst()
                }
                pendingJsEvents.addLast(eventName to payload)
            }
            return
        }
        dispatchJsNow(eventName, payload)
    }

    private fun dispatchJsNow(eventName: String, payload: JSONObject) {
        val script =
            "window.TutorNative && window.TutorNative.dispatch(${JSONObject.quote(eventName)}, ${JSONObject.quote(payload.toString())});"
        runOnUiThread {
            if (!webViewDestroyed.get() && !isDestroyed && !isFinishing) {
                webView.evaluateJavascript(script, null)
            }
        }
    }

    private fun flushPendingEvents() {
        val queued = ArrayList<Pair<String, JSONObject>>()
        synchronized(pendingJsEventsLock) {
            while (pendingJsEvents.isNotEmpty()) {
                queued.add(pendingJsEvents.removeFirst())
            }
        }
        queued.forEach { (name, payload) -> dispatchJsNow(name, payload) }
    }

    inner class AndroidTutorBridge {

        @JavascriptInterface
        fun onUiReady(): String {
            uiReady.set(true)
            val snap = piper.snapshot()
            val bootstrap = JSONObject()
                .put("ok", true)
                .put("nativeLoaded", RustBridge.isLoaded)
                .put("nativeError", RustBridge.loadError ?: JSONObject.NULL)
                .put("piper", piperStatusJson(snap))
                .put(
                    "asr",
                    JSONObject()
                        .put("ready", asrReady)
                        .put("modelName", asrModelName)
                        .put("permissionGranted", hasRecordAudioPermission())
                )
            runOnUiThread { flushPendingEvents() }
            return bootstrap.toString()
        }

        @JavascriptInterface
        fun listCoursesAsync(requestId: String) {
            lifecycleScope.launch(Dispatchers.IO) {
                seedingComplete.await()
                val res = RustBridge.listCourseCatalog(coursesDir().absolutePath)
                emitEvent(
                    "courseCatalog",
                    JSONObject()
                        .put("requestId", requestId)
                        .put("ok", res.ok)
                        .put("courses", res.data?.optJSONArray("courses") ?: JSONArray())
                        .put("error", res.error ?: JSONObject.NULL)
                )
            }
        }

        @JavascriptInterface
        fun loadCourseManifestAsync(requestId: String, filename: String) {
            lifecycleScope.launch(Dispatchers.IO) {
                val file = resolveSafeCourseFile(filename)
                if (file == null) {
                    emitEvent(
                        "courseManifest",
                        JSONObject()
                            .put("requestId", requestId)
                            .put("ok", false)
                            .put("filename", filename)
                            .put("manifest", JSONObject.NULL)
                            .put("error", "Invalid or missing course file.")
                    )
                    return@launch
                }
                val res = RustBridge.loadCourseManifest(file.absolutePath)
                emitEvent(
                    "courseManifest",
                    JSONObject()
                        .put("requestId", requestId)
                        .put("ok", res.ok)
                        .put("filename", file.name)
                        .put("manifest", res.data ?: JSONObject.NULL)
                        .put("error", res.error ?: JSONObject.NULL)
                )
            }
        }

        @JavascriptInterface
        fun loadSessionAsync(requestId: String, filename: String, sessionIndex: Int) {
            lifecycleScope.launch(Dispatchers.IO) {
                val file = resolveSafeCourseFile(filename)
                if (file == null) {
                    emitEvent(
                        "sessionLoaded",
                        JSONObject()
                            .put("requestId", requestId)
                            .put("ok", false)
                            .put("filename", filename)
                            .put("sessionIndex", sessionIndex)
                            .put("session", JSONObject.NULL)
                            .put("error", "Invalid or missing course file.")
                    )
                    return@launch
                }
                val res = RustBridge.loadSessionPayload(file.absolutePath, sessionIndex)
                emitEvent(
                    "sessionLoaded",
                    JSONObject()
                        .put("requestId", requestId)
                        .put("ok", res.ok)
                        .put("filename", file.name)
                        .put("sessionIndex", res.data?.optInt("session_index", sessionIndex) ?: sessionIndex)
                        .put("session", res.data?.optJSONObject("session") ?: JSONObject.NULL)
                        .put("error", res.error ?: JSONObject.NULL)
                )
            }
        }

        @JavascriptInterface
        fun openCoursePicker(requestId: String) {
            pendingCoursePickRequestId = requestId
            runOnUiThread {
                pickCourseLauncher.launch(
                    arrayOf(
                        "application/json",
                        "application/zip",
                        "application/x-tutorpack",
                        "application/vnd.tutorpack+zip",
                        "application/octet-stream",
                        "*/*"
                    )
                )
            }
        }

        @JavascriptInterface
        fun fetchCourseFromUrl(requestId: String, url: String) {
            lifecycleScope.launch(Dispatchers.IO) {
                emitImportProgress(requestId, "downloading", 25, "Downloading course via Rust\u2026")
                val res = RustBridge.fetchCourseToDisk(url, coursesDir().absolutePath)
                if (!res.ok || res.data == null) {
                    emitEvent(
                        "courseImported",
                        JSONObject()
                            .put("requestId", requestId)
                            .put("ok", false)
                            .put("filename", JSONObject.NULL)
                            .put("summary", JSONObject.NULL)
                            .put("error", res.error ?: "Download failed")
                    )
                    return@launch
                }
                emitImportProgress(requestId, "saving", 100, "Course downloaded")
                emitEvent(
                    "courseImported",
                    JSONObject()
                        .put("requestId", requestId)
                        .put("ok", true)
                        .put("filename", res.data.optString("filename"))
                        .put("summary", res.data.optJSONObject("summary") ?: JSONObject.NULL)
                        .put("error", JSONObject.NULL)
                )
            }
        }

        @JavascriptInterface
        fun speak(
            utteranceId: String,
            courseId: String,
            sessionId: String,
            sceneIdx: Int,
            segIdx: Int,
            text: String,
            speed: Float
        ) {
            speakScene(utteranceId, courseId, sessionId, sceneIdx, segIdx, text, speed)
        }

        @JavascriptInterface
        fun prefetchNext(
            courseId: String,
            sessionId: String,
            sceneIdx: Int,
            segIdx: Int,
            text: String,
            speed: Float
        ) {
            if (voiceBackend == "piper" && piper.ready) {
                piper.prefetch(text, speed, courseSubject(courseId))
            }
        }

        @JavascriptInterface
        fun pauseSpeak() {
            pauseActiveSpeechInternal(fromAudioFocus = false)
        }

        @JavascriptInterface
        fun resumeSpeak() {
            resumePausedSpeechInternal()
        }

        @JavascriptInterface
        fun setPlaybackSpeed(speed: Float) {
            setPlaybackSpeedInternal(speed)
        }

        @JavascriptInterface
        fun setPlaybackVolume(volume: Float) {
            setPlaybackVolumeInternal(volume)
        }

        @JavascriptInterface
        fun stopSpeak() {
            stopAllSpeech(emitStopped = true)
        }

        @JavascriptInterface
        fun setVoiceBackend(mode: String) {
            voiceBackend = if (mode == "system") "system" else "piper"
            emitPiperStatus(piper.snapshot())
        }

        @JavascriptInterface
        fun setPiperTuning(threads: Int, pauseMs: Long) {
            piper.setTuning(threads, pauseMs)
        }

        @JavascriptInterface
        fun setSpeakerSid(sid: Int) {
            piper.setSpeakerSid(sid)
        }

        @JavascriptInterface
        fun setSupertonicSteps(steps: Int) {
            piper.setSupertonicSteps(steps)
        }

        @JavascriptInterface
        fun setPowerProfile(profile: String) {
            val normalized = profile.lowercase(Locale.ROOT)
            currentPowerProfile =
                if (normalized in setOf("saver", "balanced", "studio")) normalized else "balanced"
        }

        @JavascriptInterface
        fun precacheLessonAsync(
            requestId: String,
            courseId: String,
            sessionId: String,
            textsJson: String,
            speed: Float
        ) {
            piper.precacheLessonAsync(
                requestId = requestId,
                segmentsJson = textsJson,
                speed = speed,
                subject = courseSubject(courseId)
            )
        }

        @JavascriptInterface
        fun cancelPrecache() {
            piper.cancelPrecache()
        }

        @JavascriptInterface
        fun clearPiperCacheAsync(requestId: String) {
            if (requestId.isBlank()) Log.d(TAG, "Clearing Piper cache")
            piper.clearCacheAsync {
                emitToast("success", "Piper audio cache cleared.")
            }
        }

        @JavascriptInterface
        fun openPiperVoicePicker(requestId: String) {
            pendingVoicePickRequestId = requestId
            runOnUiThread {
                pickVoiceLauncher.launch(
                    arrayOf("application/x-bzip2", "application/octet-stream", "*/*")
                )
            }
        }

        @JavascriptInterface
        fun startAsrListening(requestId: String, mode: String) {
            val normalizedMode = if (mode == "qa") "qa" else "command"
            beginAsrCapture(requestId, normalizedMode)
        }

        @JavascriptInterface
        fun stopAsrListening(requestId: String) {
            activeAsrRequestId = requestId.ifEmpty { activeAsrRequestId }
            stopAsrCaptureInternal(emitFinal = true)
        }

        @JavascriptInterface
        fun exportProgressAsync(requestId: String, courseId: String, payloadJson: String) {
            val safeId = courseId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifEmpty { "course" }
            pendingProgressExport = requestId to payloadJson
            runOnUiThread {
                exportProgressLauncher.launch("coursera_tutor_progress_${safeId}.json")
            }
        }

        @JavascriptInterface
        fun importProgressAsync(requestId: String) {
            pendingProgressImportRequestId = requestId
            runOnUiThread {
                importProgressLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        }
    }
}
