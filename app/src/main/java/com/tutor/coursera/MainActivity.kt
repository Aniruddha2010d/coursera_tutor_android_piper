package com.tutor.coursera

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private lateinit var webView: WebView
    private lateinit var piper: PiperEngine
    private var androidTts: TextToSpeech? = null
    private var androidTtsReady = false
    private var voiceBackend: String = "piper" // "piper" (default) or "system"
    private var mediaPlayer: MediaPlayer? = null
    @Volatile private var activeUtteranceId: String? = null
    private val speechRequestToken = AtomicInteger(0)
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private var audioFocusRequest: AudioFocusRequest? = null
    @Volatile private var audioFocusHeld = false
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            runOnUiThread {
                stopAllSpeech()
                emitJs("window.onAudioFocusLost && window.onAudioFocusLost();")
            }
        }
    }

    private val bgExecutor = Executors.newSingleThreadExecutor()

    private val pickCourseLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) importCourseUri(uri)
    }

    private val pickVoiceLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) importPiperVoiceUri(uri)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        seedBundledCourses()

        // Initialize built-in offline Piper VITS neural voice (en_US-ryan-medium)
        piper = PiperEngine(
            context = this,
            onStatus = { msg ->
                emitJs("window.onPiperStatus && window.onPiperStatus(${JSONObject.quote(msg)}, ${piper.ready}, ${JSONObject.quote(piper.activeModelName)});")
            },
            onSpeakingChanged = { active, token ->
                runOnUiThread {
                    if (piper.isSpeechTokenCurrent(token)) {
                        if (!active) releasePlaybackAudioFocus()
                        webView.evaluateJavascript("window.onTtsState && window.onTtsState($active);", null)
                    }
                }
            }
        )
        piper.initAsync()

        // Secondary fallback: Android native TTS
        androidTts = TextToSpeech(this, this)

        webView = WebView(this)
        setContentView(webView)

        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = true
        s.allowContentAccess = true
        s.mediaPlaybackRequiresUserGesture = false
        s.cacheMode = WebSettings.LOAD_DEFAULT

        webView.webViewClient = WebViewClient()
        webView.webChromeClient = WebChromeClient()
        webView.addJavascriptInterface(AndroidTutorBridge(), "AndroidTutor")
        webView.loadUrl("file:///android_asset/index.html")
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript(
                    "(window.handleAndroidBack && window.handleAndroidBack()) === true"
                ) { consumed ->
                    if (consumed != "true") {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            androidTts?.language = Locale.US
            androidTtsReady = true
            androidTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    emitUtteranceStateIfCurrent(true, utteranceId)
                }
                override fun onDone(utteranceId: String?) {
                    emitUtteranceStateIfCurrent(false, utteranceId)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    emitUtteranceStateIfCurrent(false, utteranceId)
                }
            })
        }
    }

    private fun coursesDir(): File = File(filesDir, "courses").apply { mkdirs() }
    private fun audioDir(): File = File(filesDir, "audio").apply { mkdirs() }

    private fun seedBundledCourses() {
        try {
            val prefs = getSharedPreferences("course_seed", MODE_PRIVATE)
            val version = packageManager.getPackageInfo(packageName, 0).versionCode
            if (version <= prefs.getInt("seeded_version", 0)) return
            val bundled = assets.list("courses").orEmpty().filter { it.endsWith(".course.json") }
            val targetDir = coursesDir()
            bundled.forEach { name ->
                val dst = File(targetDir, name)
                assets.open("courses/$name").use { inp ->
                    FileOutputStream(dst).use { out -> inp.copyTo(out) }
                }
            }
            prefs.edit().putInt("seeded_version", version).putStringSet("seeded_files", bundled.toSet()).apply()
        } catch (e: Exception) {
            Log.e("CourseraTutor", "Could not seed bundled courses", e)
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) return c.getString(idx) ?: "file"
        }
        return uri.lastPathSegment ?: "file"
    }

    private fun importCourseUri(uri: Uri) {
        bgExecutor.execute {
            try {
                val displayName = queryDisplayName(uri)
                val mimeType = contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
                val isZip = displayName.endsWith(".zip", ignoreCase = true) ||
                    mimeType == "application/zip" || mimeType == "application/x-zip-compressed"
                if (isZip) {
                    val zipFile = File.createTempFile("course-import-", ".zip", cacheDir)
                    val extractDir = File(cacheDir, "course-import-${System.nanoTime()}")
                    try {
                        contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(zipFile).use { output -> input.copyTo(output) }
                        } ?: throw IllegalStateException("Could not read selected ZIP file")
                        val extraction = JSONObject(
                            RustBridge.nativeExtractCourseZip(zipFile.absolutePath, extractDir.absolutePath)
                        )
                        if (!extraction.optBoolean("ok", false)) {
                            emitJs("window.onAppToast && window.onAppToast(${JSONObject.quote(extraction.optString("error", "Invalid course ZIP"))});")
                            return@execute
                        }
                        val courseJson = extraction.getString("course_json")
                        val validated = RustBridge.nativeValidateCourseJson(courseJson)
                        importValidatedCourse(validated, extraction.optString("entry_name", displayName))
                    } finally {
                        zipFile.delete()
                        extractDir.deleteRecursively()
                    }
                    return@execute
                }
                val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Could not read selected file")
                val validated = RustBridge.nativeValidateCourseJson(raw)
                importValidatedCourse(validated, displayName)
            } catch (e: Exception) {
                emitJs("window.onAppToast && window.onAppToast(${JSONObject.quote("Import error: ${e.message}")});")
            }
        }
    }

    private fun importValidatedCourse(validated: String, sourceName: String) {
        val result = JSONObject(validated)
        if (!result.optBoolean("ok", false)) {
            emitJs("window.onAppToast && window.onAppToast(${JSONObject.quote(result.optString("error", "Invalid course JSON"))});")
            return
        }
        val courseObj = result.getJSONObject("course")
        val cid = courseObj.optString("course_id", "imported").replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val outFile = File(coursesDir(), "$cid.course.json")
        outFile.writeText(courseObj.toString())
        val jsPayload = JSONObject.quote(courseObj.toString())
        emitJs("window.onCourseLoaded && window.onCourseLoaded($jsPayload, ${JSONObject.quote(sourceName)});")
    }

    private fun requestPlaybackAudioFocus(): Boolean {
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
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
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            )
        }
        audioFocusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return audioFocusHeld
    }

    private fun releasePlaybackAudioFocus() {
        if (!audioFocusHeld) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusListener)
        }
        audioFocusHeld = false
    }

    private fun importPiperVoiceUri(uri: Uri) {
        bgExecutor.execute {
            try {
                val name = queryDisplayName(uri)
                if (!name.endsWith(".tar.bz2")) {
                    emitJs("window.onAppToast && window.onAppToast('Select a sherpa-onnx Piper voice .tar.bz2 archive (e.g. vits-piper-en_US-lessac-medium.tar.bz2).');")
                    return@execute
                }
                val tmp = File(cacheDir, name)
                emitJs("window.onAppToast && window.onAppToast('Unpacking Piper voice in Rust...');")
                contentResolver.openInputStream(uri)?.use { inp ->
                    FileOutputStream(tmp).use { out -> inp.copyTo(out) }
                }
                val customDir = File(filesDir, "piper_custom").apply {
                    if (exists()) deleteRecursively()
                    mkdirs()
                }
                val res = JSONObject(RustBridge.nativeExtractPiperTarBz2(tmp.absolutePath, customDir.absolutePath))
                tmp.delete()
                if (!res.optBoolean("ok", false)) {
                    emitJs("window.onAppToast && window.onAppToast(${JSONObject.quote(res.optString("error"))});")
                    return@execute
                }
                piper.reloadFromDirectoryAsync(customDir)
                emitJs("window.onAppToast && window.onAppToast('Switched to custom Piper voice!');")
            } catch (e: Exception) {
                emitJs("window.onAppToast && window.onAppToast(${JSONObject.quote("Voice import error: ${e.message}")});")
            }
        }
    }

    private fun stopAllSpeech() {
        speechRequestToken.incrementAndGet()
        activeUtteranceId = null
        piper.stop()
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
            mediaPlayer = null
        } catch (_: Exception) {}
        try { androidTts?.stop() } catch (_: Exception) {}
        releasePlaybackAudioFocus()
    }

    private fun speakScene(courseId: String, sessionId: String, sceneIdx: Int, segIdx: Int, text: String, speed: Float) {
        stopAllSpeech()
        if (!requestPlaybackAudioFocus()) {
            emitJs("window.onAudioFocusLost && window.onAudioFocusLost();")
            return
        }
        val requestToken = speechRequestToken.incrementAndGet()
        val spd = speed.coerceIn(0.75f, 2.0f)
        val subject = courseSubject(courseId)

        // Priority 1: Pre-rendered offline MP3 in filesDir/audio/ if present
        val mp3 = File(audioDir(), "${sessionId}_${sceneIdx}.mp3")
        if (mp3.exists()) {
            try {
                val mp = MediaPlayer()
                mp.setDataSource(mp3.absolutePath)
                mp.prepare()
                mp.playbackParams = PlaybackParams().setSpeed(spd)
                mp.setOnCompletionListener {
                    emitSpeechStateIfCurrent(false, requestToken)
                }
                mp.start()
                mediaPlayer = mp
                emitSpeechStateIfCurrent(true, requestToken)
                return
            } catch (_: Exception) {}
        }

        // Priority 2: Built-in Offline Piper VITS Neural Voice (Human Voice!)
        if (voiceBackend == "piper" && piper.ready) {
            piper.speak(text, spd, subject)
            return
        }

        // Priority 3: Fallback to Android Native TTS (clean pitch=1.0)
        if (androidTtsReady && androidTts != null) {
            val cleanArr = JSONArray(RustBridge.nativePreparePiperSentencesForSubject(text, subject))
            val joined = buildString {
                for (i in 0 until cleanArr.length()) {
                    if (i > 0) append(' ')
                    append(cleanArr.optString(i))
                }
            }
            androidTts?.setPitch(1.0f)
            androidTts?.setSpeechRate(spd)
            val utteranceId = "sc_${courseId}_${sessionId}_${sceneIdx}_${segIdx}_$requestToken"
            activeUtteranceId = utteranceId
            androidTts?.speak(joined.ifEmpty { text }, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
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

    private fun emitJs(script: String) {
        runOnUiThread {
            webView.evaluateJavascript(script, null)
        }
    }

    private fun emitSpeechStateIfCurrent(active: Boolean, requestToken: Int) {
        runOnUiThread {
            if (requestToken == speechRequestToken.get()) {
                if (!active) releasePlaybackAudioFocus()
                webView.evaluateJavascript("window.onTtsState && window.onTtsState($active);", null)
            }
        }
    }

    private fun emitUtteranceStateIfCurrent(active: Boolean, utteranceId: String?) {
        runOnUiThread {
            if (utteranceId == activeUtteranceId) {
                if (!active) releasePlaybackAudioFocus()
                webView.evaluateJavascript("window.onTtsState && window.onTtsState($active);", null)
            }
        }
    }

    override fun onDestroy() {
        stopAllSpeech()
        piper.release()
        piper.clearCache()
        androidTts?.shutdown()
        bgExecutor.shutdownNow()
        super.onDestroy()
    }

    inner class AndroidTutorBridge {
        @JavascriptInterface
        fun listCourses(): String {
            val arr = JSONArray()
            coursesDir().listFiles()?.filter { it.name.endsWith(".json") }?.sortedBy { it.name }?.forEach {
                arr.put(it.name)
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun readCourse(filename: String): String {
            val f = File(coursesDir(), filename)
            return if (f.exists()) f.readText() else "{}"
        }

        @JavascriptInterface
        fun openCoursePicker() {
            runOnUiThread {
                pickCourseLauncher.launch(arrayOf("application/json", "application/zip", "application/octet-stream", "*/*"))
            }
        }

        @JavascriptInterface
        fun openPiperVoicePicker() {
            runOnUiThread {
                pickVoiceLauncher.launch(arrayOf("application/x-bzip2", "application/octet-stream", "*/*"))
            }
        }

        @JavascriptInterface
        fun fetchCourseFromUrl(url: String) {
            bgExecutor.execute {
                val res = JSONObject(RustBridge.nativeFetchCourseUrl(url))
                if (!res.optBoolean("ok", false)) {
                    emitJs("window.onAppToast && window.onAppToast(${JSONObject.quote(res.optString("error", "Fetch failed"))});")
                    return@execute
                }
                val courseObj = res.getJSONObject("course")
                val cid = courseObj.optString("course_id", "fetched").replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val outFile = File(coursesDir(), "$cid.course.json")
                outFile.writeText(courseObj.toString())
                val jsPayload = JSONObject.quote(courseObj.toString())
                emitJs("window.onCourseLoaded && window.onCourseLoaded($jsPayload, ${JSONObject.quote(outFile.name)});")
            }
        }

        @JavascriptInterface
        fun getPiperInfo(): String {
            val obj = JSONObject()
            obj.put("ready", piper.ready)
            obj.put("model", piper.activeModelName)
            obj.put("backend", voiceBackend)
            return obj.toString()
        }

        @JavascriptInterface
        fun setVoiceBackend(mode: String) {
            voiceBackend = if (mode == "system") "system" else "piper"
        }

        @JavascriptInterface
        fun speak(courseId: String, sessionId: String, sceneIdx: Int, segIdx: Int, text: String, speed: Float) {
            speakScene(courseId, sessionId, sceneIdx, segIdx, text, speed)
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
            piper.prefetch(text, speed, courseSubject(courseId))
        }

        @JavascriptInterface
        fun getPiperCacheStats(): String = piper.cacheStatsJson()

        @JavascriptInterface
        fun setPiperTuning(threads: Int, pauseMs: Long) {
            piper.setTuning(threads, pauseMs)
        }

        @JavascriptInterface
        fun stopSpeak() {
            stopAllSpeech()
        }
    }
}
