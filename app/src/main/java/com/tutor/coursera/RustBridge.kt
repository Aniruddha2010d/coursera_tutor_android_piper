package com.tutor.coursera

import android.util.Log
import org.json.JSONObject

data class NativeResult(
    val ok: Boolean,
    val code: String,
    val data: JSONObject?,
    val error: String?,
    val rawJson: String
)

object RustBridge {
    private const val TAG = "RustBridge"
    const val DEFAULT_COURSE_MAX_BYTES: Long = 105L * 1024L * 1024L
    const val DEFAULT_VOICE_MAX_BYTES: Long = 350L * 1024L * 1024L
    const val DEFAULT_HTTP_TIMEOUT_MS: Long = 20_000L

    @Volatile
    var isLoaded: Boolean = false
        private set

    @Volatile
    var loadError: String? = null
        private set

    init {
        try {
            System.loadLibrary("coursera_core")
            isLoaded = true
            loadError = null
        } catch (t: Throwable) {
            isLoaded = false
            loadError = "Failed to load native library libcoursera_core.so: ${t.message ?: t::class.java.simpleName}"
            Log.e(TAG, loadError, t)
        }
    }

    external fun nativePrepareSpeechPlan(rawText: String, subject: String): String
    external fun nativeImportCourseFile(sourcePath: String, coursesDir: String, maxBytes: Long): String
    external fun nativeFetchCourseToDisk(url: String, coursesDir: String, timeoutMs: Long, maxBytes: Long): String
    external fun nativeListCourseCatalog(coursesDir: String): String
    external fun nativeLoadCourseManifest(coursePath: String): String
    external fun nativeLoadSessionPayload(coursePath: String, sessionIndex: Int): String
    external fun nativeReadPackAsset(coursePath: String, assetRelPath: String): ByteArray?
    external fun nativeExtractPiperTarBz2(tarBz2Path: String, destDir: String, maxBytes: Long): String
    external fun nativeAsrInit(modelDir: String, numThreads: Int): String
    external fun nativeAsrProcessPcm(pcm16Le: ByteArray, sampleRate: Int, isFinal: Boolean): String
    external fun nativeAsrReset(): String
    external fun nativeAsrRelease(): String

    fun prepareSpeechPlan(rawText: String, subject: String): NativeResult =
        invokeSafe { nativePrepareSpeechPlan(rawText, subject) }

    fun importCourseFile(
        sourcePath: String,
        coursesDir: String,
        maxBytes: Long = DEFAULT_COURSE_MAX_BYTES
    ): NativeResult = invokeSafe { nativeImportCourseFile(sourcePath, coursesDir, maxBytes) }

    fun fetchCourseToDisk(
        url: String,
        coursesDir: String,
        timeoutMs: Long = DEFAULT_HTTP_TIMEOUT_MS,
        maxBytes: Long = DEFAULT_COURSE_MAX_BYTES
    ): NativeResult = invokeSafe { nativeFetchCourseToDisk(url, coursesDir, timeoutMs, maxBytes) }

    fun listCourseCatalog(coursesDir: String): NativeResult =
        invokeSafe { nativeListCourseCatalog(coursesDir) }

    fun loadCourseManifest(coursePath: String): NativeResult =
        invokeSafe { nativeLoadCourseManifest(coursePath) }

    fun loadSessionPayload(coursePath: String, sessionIndex: Int): NativeResult =
        invokeSafe { nativeLoadSessionPayload(coursePath, sessionIndex) }

    fun readPackAsset(coursePath: String, assetRelPath: String): ByteArray? {
        if (!isLoaded) {
            Log.e(TAG, loadError ?: "Native core library is not loaded.")
            return null
        }
        return try {
            nativeReadPackAsset(coursePath, assetRelPath)
        } catch (t: Throwable) {
            Log.e(TAG, "Native asset read failed", t)
            null
        }
    }

    fun extractPiperTarBz2(
        tarBz2Path: String,
        destDir: String,
        maxBytes: Long = DEFAULT_VOICE_MAX_BYTES
    ): NativeResult = invokeSafe { nativeExtractPiperTarBz2(tarBz2Path, destDir, maxBytes) }

    fun asrInit(modelDir: String, numThreads: Int = 2): NativeResult =
        invokeSafe { nativeAsrInit(modelDir, numThreads.coerceIn(1, 4)) }

    fun asrProcessPcm(pcm16Le: ByteArray, sampleRate: Int, isFinal: Boolean): NativeResult =
        invokeSafe { nativeAsrProcessPcm(pcm16Le, sampleRate, isFinal) }

    fun asrReset(): NativeResult =
        invokeSafe { nativeAsrReset() }

    fun asrRelease(): NativeResult =
        invokeSafe { nativeAsrRelease() }

    private fun invokeSafe(block: () -> String): NativeResult {
        if (!isLoaded) {
            return failureResult("INTERNAL_PANIC", loadError ?: "Native core library is not loaded.")
        }
        return try {
            parseEnvelope(block())
        } catch (t: Throwable) {
            Log.e(TAG, "Native bridge call failed", t)
            failureResult("INTERNAL_PANIC", "Native call error: ${t.message ?: t::class.java.simpleName}")
        }
    }

    private fun parseEnvelope(raw: String): NativeResult {
        return try {
            val obj = JSONObject(raw)
            val ok = obj.optBoolean("ok", false)
            val code = obj.optString("code", if (ok) "OK" else "INTERNAL_PANIC")
            val data = if (obj.isNull("data")) null else obj.optJSONObject("data")
            val error = if (obj.isNull("error")) null else obj.optString("error", null)
            NativeResult(
                ok = ok,
                code = code,
                data = data,
                error = error,
                rawJson = raw
            )
        } catch (e: Exception) {
            failureResult("INVALID_JSON", "Malformed native JSON envelope: ${e.message}")
        }
    }

    private fun failureResult(code: String, message: String): NativeResult {
        val raw = JSONObject()
            .put("ok", false)
            .put("code", code)
            .put("data", JSONObject.NULL)
            .put("error", message)
            .toString()
        return NativeResult(
            ok = false,
            code = code,
            data = null,
            error = message,
            rawJson = raw
        )
    }
}
