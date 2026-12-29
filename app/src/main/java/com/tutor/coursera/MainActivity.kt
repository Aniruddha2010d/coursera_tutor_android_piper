package com.tutor.coursera

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private lateinit var webView: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var selectedVoiceName: String = ""
    private var mediaPlayer: MediaPlayer? = null

    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val micExecutor = Executors.newSingleThreadExecutor()
    private val isRecording = AtomicBoolean(false)

    private val pickCourseLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) importCourseUri(uri)
    }

    private val pickModelLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) importModelUri(uri)
    }

    private val micPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecordingLoop()
        else emitJs("window.onAsrStatus && window.onAsrStatus('Microphone permission denied.');")
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Seed bundled course packs & models from APK assets into writable internal storage
        seedBundledAssets()

        // Initialize native Android TextToSpeech (Google's clean, normal human voice!)
        tts = TextToSpeech(this, this)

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
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.US
            ttsReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    emitJs("window.onTtsState && window.onTtsState(true);")
                }
                override fun onDone(utteranceId: String?) {
                    emitJs("window.onTtsState && window.onTtsState(false);")
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    emitJs("window.onTtsState && window.onTtsState(false);")
                }
            })
            emitJs("window.onVoicesReady && window.onVoicesReady();")
        }
    }

    private fun coursesDir(): File = File(filesDir, "courses").apply { mkdirs() }
    private fun modelsDir(): File = File(filesDir, "models").apply { mkdirs() }
    private fun audioDir(): File = File(filesDir, "audio").apply { mkdirs() }

    private fun seedBundledAssets() {
        try {
            assets.list("courses")?.forEach { name ->
                val dst = File(coursesDir(), name)
                if (!dst.exists()) {
                    assets.open("courses/$name").use { inp ->
                        FileOutputStream(dst).use { out -> inp.copyTo(out) }
                    }
                }
            }
            assets.list("models")?.forEach { name ->
                val dst = File(modelsDir(), name)
                if (!dst.exists() && name != ".keep") {
                    assets.open("models/$name").use { inp ->
                        FileOutputStream(dst).use { out -> inp.copyTo(out) }
                    }
                }
            }
        } catch (_: Exception) {}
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
                val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Could not read selected file")
                val validated = RustBridge.nativeValidateCourseJson(raw)
                val obj = JSONObject(validated)
                if (!obj.optBoolean("ok", false)) {
                    emitJs("window.onAppToast && window.onAppToast(${JSONObject.quote(obj.optString("error", "Invalid course JSON"))});")
                    return@execute
                }
                val courseObj = obj.getJSONObject("course")
                val cid = courseObj.optString("course_id", "imported").replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val outFile = File(coursesDir(), "$cid.course.json")
                outFile.writeText(courseObj.toString())
                val jsPayload = JSONObject.quote(courseObj.toString())
                emitJs("window.onCourseLoaded && window.onCourseLoaded($jsPayload, ${JSONObject.quote(outFile.name)});")
            } catch (e: Exception) {
                emitJs("window.onAppToast && window.onAppToast(${JSONObject.quote("Import error: ${e.message}")});")
            }
        }
    }

    private fun importModelUri(uri: Uri) {
        bgExecutor.execute {
            try {
                val name = queryDisplayName(uri)
                val tmp = File(modelsDir(), name)
                contentResolver.openInputStream(uri)?.use { inp ->
                    FileOutputStream(tmp).use { out -> inp.copyTo(out) }
                }
                if (name.endsWith(".tzf.gz") || name.endsWith(".onnx.gz")) {
                    val outName = name.removeSuffix(".gz")
                    val dst = File(modelsDir(), outName)
                    emitJs("window.onAsrStatus && window.onAsrStatus('Unpacking $name in Rust...');")
                    val res = JSONObject(RustBridge.nativeDecompressGz(tmp.absolutePath, dst.absolutePath))
                    tmp.delete()
                    if (!res.optBoolean("ok", false)) {
                        emitJs("window.onAsrStatus && window.onAsrStatus(${JSONObject.quote(res.optString("error"))});")
                        return@execute
                    }
                    emitJs("window.onAsrStatus && window.onAsrStatus('Unpacked $outName (${res.optDouble("size_mb")} MiB)!');")
                } else {
                    emitJs("window.onAsrStatus && window.onAsrStatus('Imported model: $name');")
                }
                emitJs("window.refreshAsrUi && window.refreshAsrUi();")
            } catch (e: Exception) {
                emitJs("window.onAsrStatus && window.onAsrStatus(${JSONObject.quote("Model import err: ${e.message}")});")
            }
        }
    }

    private fun stopPlayback() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
            mediaPlayer = null
        } catch (_: Exception) {}
        try {
            tts?.stop()
        } catch (_: Exception) {}
        emitJs("window.onTtsState && window.onTtsState(false);")
    }

    private fun speakNative(sessionId: String, sceneIdx: Int, text: String, speed: Float) {
        stopPlayback()
        val spd = speed.coerceIn(0.75f, 2.0f)

        // Priority 1: Check offline human MP3 in filesDir/audio/{S01}_{0}.mp3
        val mp3 = File(audioDir(), "${sessionId}_${sceneIdx}.mp3")
        if (mp3.exists()) {
            try {
                val mp = MediaPlayer()
                mp.setDataSource(mp3.absolutePath)
                mp.prepare()
                mp.playbackParams = PlaybackParams().setSpeed(spd)
                mp.setOnCompletionListener {
                    emitJs("window.onTtsState && window.onTtsState(false);")
                }
                mp.start()
                mediaPlayer = mp
                emitJs("window.onTtsState && window.onTtsState(true);")
                return
            } catch (_: Exception) {}
        }

        // Priority 2: Native Android TextToSpeech (clean pitch=1.0, normal human voice!)
        if (ttsReady && tts != null) {
            tts?.setPitch(1.0f)
            tts?.setSpeechRate(spd)
            if (selectedVoiceName.isNotEmpty()) {
                val v = tts?.voices?.firstOrNull { it.name == selectedVoiceName }
                if (v != null) tts?.voice = v
            }
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "scene_${sessionId}_${sceneIdx}")
        }
    }

    private fun findTzfFile(): File? {
        val list = modelsDir().listFiles() ?: return null
        // Auto-unpack any bundled .tzf.gz first
        list.firstOrNull { it.name.endsWith(".tzf.gz") }?.let { gz ->
            val dst = File(modelsDir(), gz.name.removeSuffix(".gz"))
            if (!dst.exists()) {
                RustBridge.nativeDecompressGz(gz.absolutePath, dst.absolutePath)
            }
        }
        return modelsDir().listFiles()?.firstOrNull { it.name.endsWith(".tzf") }
    }

    private fun findVadFile(): File? {
        val list = modelsDir().listFiles() ?: return null
        list.firstOrNull { it.name == "silero_vad.onnx.gz" }?.let { gz ->
            val dst = File(modelsDir(), "silero_vad.onnx")
            if (!dst.exists()) {
                RustBridge.nativeDecompressGz(gz.absolutePath, dst.absolutePath)
            }
        }
        return File(modelsDir(), "silero_vad.onnx").takeIf { it.exists() }
    }

    private fun startRecordingLoop() {
        if (isRecording.get()) return
        micExecutor.execute {
            val tzf = findTzfFile()
            val vad = findVadFile()
            if (tzf == null) {
                emitJs("window.onAsrStatus && window.onAsrStatus('Missing en-ru-uk.tzf — tap Import TinyASR (.tzf.gz) first!');")
                emitJs("window.onMicState && window.onMicState(false);")
                return@execute
            }
            if (vad == null) {
                emitJs("window.onAsrStatus && window.onAsrStatus('Missing silero_vad.onnx (~1.8 MB). Import it into models.');")
                emitJs("window.onMicState && window.onMicState(false);")
                return@execute
            }

            emitJs("window.onAsrStatus && window.onAsrStatus('Loading TinyASR ARM64 model...');")
            val initRes = JSONObject(RustBridge.nativeInitAsr(tzf.absolutePath, vad.absolutePath, "en"))
            if (!initRes.optBoolean("ok", false)) {
                emitJs("window.onAsrStatus && window.onAsrStatus(${JSONObject.quote(initRes.optString("error"))});")
                emitJs("window.onMicState && window.onMicState(false);")
                return@execute
            }

            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return@execute
            }

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )

            isRecording.set(true)
            emitJs("window.onMicState && window.onMicState(true);")
            emitJs("window.onAsrStatus && window.onAsrStatus('Listening (TinyASR offline ARM64)...');")

            val shortBuf = ShortArray(1600) // 100ms chunks at 16kHz
            val floatBuf = FloatArray(1600)

            try {
                recorder.startRecording()
                while (isRecording.get()) {
                    val read = recorder.read(shortBuf, 0, shortBuf.size)
                    if (read > 0) {
                        val chunk = if (read == floatBuf.size) floatBuf else FloatArray(read)
                        for (i in 0 until read) {
                            chunk[i] = shortBuf[i] / 32768.0f
                        }
                        val replyJson = RustBridge.nativePushPcm(chunk)
                        val r = JSONObject(replyJson)
                        val commit = r.optString("commit", "")
                        val cmd = r.optString("command", "")
                        if (commit.isNotEmpty() || cmd.isNotEmpty()) {
                            emitJs("window.onAsrResult && window.onAsrResult(${JSONObject.quote(commit)}, ${JSONObject.quote(cmd)});")
                        }
                    }
                }
            } finally {
                try { recorder.stop() } catch (_: Exception) {}
                recorder.release()
                val fin = JSONObject(RustBridge.nativeFinishAsr())
                val commit = fin.optString("commit", "")
                val cmd = fin.optString("command", "")
                if (commit.isNotEmpty() || cmd.isNotEmpty()) {
                    emitJs("window.onAsrResult && window.onAsrResult(${JSONObject.quote(commit)}, ${JSONObject.quote(cmd)});")
                }
                emitJs("window.onMicState && window.onMicState(false);")
                emitJs("window.onAsrStatus && window.onAsrStatus('TinyASR mic paused.');")
            }
        }
    }

    private fun emitJs(script: String) {
        runOnUiThread {
            webView.evaluateJavascript(script, null)
        }
    }

    override fun onDestroy() {
        isRecording.set(false)
        stopPlayback()
        tts?.shutdown()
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
                pickCourseLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
            }
        }

        @JavascriptInterface
        fun openModelPicker() {
            runOnUiThread {
                pickModelLauncher.launch(arrayOf("application/gzip", "application/octet-stream", "*/*"))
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
        fun getAsrStatus(): String {
            val tzf = findTzfFile()
            val vad = findVadFile()
            val obj = JSONObject()
            obj.put("tzfPresent", tzf != null)
            obj.put("tzfName", tzf?.name ?: "None")
            obj.put("tzfSizeMb", if (tzf != null) String.format(Locale.US, "%.1f", tzf.length() / (1024.0 * 1024.0)) else "0.0")
            obj.put("vadPresent", vad != null)
            obj.put("listening", isRecording.get())
            return obj.toString()
        }

        @JavascriptInterface
        fun toggleMic() {
            if (isRecording.get()) {
                isRecording.set(false)
            } else {
                val hasPerm = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                if (hasPerm) startRecordingLoop()
                else runOnUiThread { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) }
            }
        }

        @JavascriptInterface
        fun listAndroidVoices(): String {
            val arr = JSONArray()
            if (ttsReady) {
                val voices: List<Voice> = tts?.voices
                    ?.filter { it.locale.language.equals("en", ignoreCase = true) && !it.isNetworkConnectionRequired }
                    ?.sortedByDescending { it.quality }
                    ?.take(25)
                    ?: emptyList()
                for (v in voices) {
                    val o = JSONObject()
                    o.put("name", v.name)
                    o.put("label", "${v.locale.displayCountry.ifEmpty { v.locale.language }} · ${v.name.takeLast(14)}")
                    arr.put(o)
                }
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun setAndroidVoice(voiceName: String) {
            selectedVoiceName = voiceName
        }

        @JavascriptInterface
        fun speak(sessionId: String, sceneIdx: Int, text: String, speed: Float) {
            speakNative(sessionId, sceneIdx, text, speed)
        }

        @JavascriptInterface
        fun stopSpeak() {
            stopPlayback()
        }
    }
}
