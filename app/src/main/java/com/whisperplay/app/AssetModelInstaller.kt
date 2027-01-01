package com.whisperplay.app

import android.content.Context
import java.io.File

/**
 * Extracts tiny bundled Silero VAD models (< 1.5MB total) from APK assets to filesDir/vad/ once,
 * so native C++ (whisper.cpp) and ONNX Runtime (sherpa-onnx) can read them directly by file path.
 */
object AssetModelInstaller {
    const val WHISPER_SILERO_VAD_ASSET = "ggml-silero-v6.2.0.bin"
    const val ONNX_SILERO_VAD_ASSET = "silero_vad.onnx"

    fun ensureAssetFile(context: Context, assetName: String): File? {
        val vadDir = File(context.filesDir, "vad").apply { mkdirs() }
        val target = File(vadDir, assetName)
        if (target.exists() && target.length() > 10_000L) {
            return target
        }
        return runCatching {
            val tmp = File(vadDir, "$assetName.tmp")
            context.assets.open(assetName).use { input ->
                tmp.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target
        }.getOrNull()
    }
}
