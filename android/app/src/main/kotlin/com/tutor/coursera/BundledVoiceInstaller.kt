package com.tutor.coursera

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * ============================================================================
 * Coursera Tutor v6 — Bundled Shredded Kokoro Asset Installer
 * File: app/src/main/java/com/tutor/coursera/BundledVoiceInstaller.kt
 * ============================================================================
 *
 * Extracts the APK-bundled shredded Kokoro engine from
 * `assets/tts/kokoro_shredded/` to `filesDir/models/kokoro_bundled/` on first
 * launch (or when `bundle_hash` changes after an app upgrade).
 *
 * Uses a manifest-driven file list inside `tutor_voice.json` with a 64 KB
 * streaming copy buffer and an atomic `.installed_meta.json` marker so
 * interrupted first launches recover cleanly with zero corrupt ONNX files.
 */
object BundledVoiceInstaller {
    private const val TAG = "BundledVoiceInstaller"
    private const val ASSET_ROOT = "tts/kokoro_shredded"
    private const val META_FILE = "tutor_voice.json"
    private const val INSTALL_MARKER = ".installed_meta.json"
    private const val COPY_BUF_BYTES = 64 * 1024

    data class InstallResult(
        val available: Boolean,
        val modelDir: File?,
        val freshlyExtracted: Boolean,
        val displayName: String = "",
        val bundleHash: String = ""
    )

    fun getBundledTargetDir(context: Context): File {
        return File(File(context.filesDir, "models"), "kokoro_bundled")
    }

    /**
     * Synchronous worker (call on background I/O thread).
     */
    fun ensureInstalled(
        context: Context,
        onProgress: ((percent: Int, message: String) -> Unit)? = null
    ): InstallResult {
        val assetMeta = readAssetMetaJson(context) ?: run {
            // APK built without embedded ONNX weights (lightweight debug build)
            val existingDir = getBundledTargetDir(context)
            val marker = File(existingDir, INSTALL_MARKER)
            return if (marker.exists() && File(existingDir, "tokens.txt").exists()) {
                val m = try { JSONObject(marker.readText()) } catch (_: Exception) { JSONObject() }
                InstallResult(true, existingDir, false, m.optString("display_name", "Kokoro Tutor"), m.optString("bundle_hash", ""))
            } else {
                InstallResult(false, null, false)
            }
        }

        val bundleHash = assetMeta.optString("bundle_hash", assetMeta.optString("schema", "6"))
        val displayName = assetMeta.optString("display_name", "Kokoro Tutor · Shredded")
        val targetDir = getBundledTargetDir(context)
        val markerFile = File(targetDir, INSTALL_MARKER)

        // Fast path: already extracted & hash matches
        if (markerFile.exists()) {
            try {
                val installed = JSONObject(markerFile.readText(Charsets.UTF_8))
                val installedHash = installed.optString("bundle_hash", "")
                val modelName = assetMeta.optString("model_file", "model.tutor.int8.onnx")
                val voicesName = assetMeta.optString("voices_file", "voices.tutor.bin")
                if (installedHash == bundleHash &&
                    File(targetDir, modelName).length() > 1024L &&
                    File(targetDir, voicesName).length() > 1024L &&
                    File(targetDir, "tokens.txt").length() > 0L
                ) {
                    return InstallResult(true, targetDir, false, displayName, bundleHash)
                }
            } catch (_: Exception) {}
        }

        // Extract cleanly into staging dir, then swap into targetDir
        val stagingDir = File(File(context.filesDir, "models"), "kokoro_bundled_staging")
        try {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()

            val fileList = ArrayList<String>()
            val arr = assetMeta.optJSONArray("files")
            if (arr != null && arr.length() > 0) {
                for (i in 0 until arr.length()) {
                    val rel = arr.optString(i, "").trim().trimStart('/')
                    if (rel.isNotEmpty() && !rel.contains("..")) fileList.add(rel)
                }
            } else {
                collectAssetFilesRecursive(context, ASSET_ROOT, "", fileList)
            }

            if (fileList.isEmpty()) {
                return InstallResult(false, null, false)
            }

            onProgress?.invoke(5, "Setting up built-in $displayName…")
            val buf = ByteArray(COPY_BUF_BYTES)
            val totalFiles = fileList.size

            for ((idx, relPath) in fileList.withIndex()) {
                val assetPath = "$ASSET_ROOT/$relPath"
                val outFile = File(stagingDir, relPath)
                outFile.parentFile?.mkdirs()

                context.assets.open(assetPath).use { rawIn ->
                    BufferedInputStream(rawIn, COPY_BUF_BYTES).use { inp ->
                        BufferedOutputStream(FileOutputStream(outFile), COPY_BUF_BYTES).use { out ->
                            while (true) {
                                val n = inp.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                            out.flush()
                        }
                    }
                }

                val pct = 10 + (((idx + 1) * 85) / totalFiles).coerceIn(0, 85)
                if (relPath.endsWith(".onnx", true) || relPath.endsWith(".bin", true) || idx % 6 == 0 || idx == totalFiles - 1) {
                    onProgress?.invoke(pct, "Installing voice asset (${idx + 1}/$totalFiles)…")
                }
            }

            // Write completion marker into staging before swapping
            val markerObj = JSONObject().apply {
                put("bundle_hash", bundleHash)
                put("display_name", displayName)
                put("installed_at_ms", System.currentTimeMillis())
                put("file_count", totalFiles)
            }
            File(stagingDir, INSTALL_MARKER).writeText(markerObj.toString(), Charsets.UTF_8)

            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!stagingDir.renameTo(targetDir)) {
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()
            }

            onProgress?.invoke(100, "$displayName ready offline")
            Log.i(TAG, "Installed bundled shredded Kokoro ($totalFiles files, hash=$bundleHash)")
            return InstallResult(true, targetDir, true, displayName, bundleHash)
        } catch (e: Exception) {
            Log.e(TAG, "Failed extracting bundled voice: ${e.message}", e)
            try { stagingDir.deleteRecursively() } catch (_: Exception) {}
            return InstallResult(false, null, false)
        }
    }

    private fun readAssetMetaJson(context: Context): JSONObject? {
        return try {
            context.assets.open("$ASSET_ROOT/$META_FILE").bufferedReader(Charsets.UTF_8).use {
                JSONObject(it.readText())
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun collectAssetFilesRecursive(
        context: Context,
        assetBase: String,
        relPrefix: String,
        out: MutableList<String>
    ) {
        val path = if (relPrefix.isEmpty()) assetBase else "$assetBase/$relPrefix"
        val children = try { context.assets.list(path) } catch (_: Exception) { null } ?: return
        if (children.isEmpty()) {
            if (relPrefix.isNotEmpty()) out.add(relPrefix)
            return
        }
        for (child in children) {
            val nextRel = if (relPrefix.isEmpty()) child else "$relPrefix/$child"
            collectAssetFilesRecursive(context, assetBase, nextRel, out)
        }
    }
}
