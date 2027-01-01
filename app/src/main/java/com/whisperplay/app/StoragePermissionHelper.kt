package com.whisperplay.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.io.File

object StoragePermissionHelper {

    fun hasFullStorageAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val read = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            val write = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            read && write
        }
    }

    fun createManageAllFilesIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        }
    }

    /**
     * Resolves an externally opened file:// or content:// video URI to a local filesystem [File]
     * when full storage access is granted, so sibling .srt and folder swipe work seamlessly.
     */
    @Suppress("DEPRECATION")
    fun resolveLocalFile(context: Context, uri: Uri): File? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            return uri.path?.let { File(it) }?.takeIf { it.exists() && it.isFile }
        }

        val root = Environment.getExternalStorageDirectory()

        // 1. ExternalStorageDocuments (e.g. "primary:Movies/sample.mp4")
        if (uri.authority == "com.android.externalstorage.documents") {
            val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            if (!docId.isNullOrBlank() && docId.startsWith("primary:", ignoreCase = true)) {
                val rel = docId.substringAfter(':')
                val candidate = File(root, rel)
                if (candidate.exists() && candidate.isFile) return candidate
            }
        }

        // 2. Samsung My Files / FileProvider path encoding (often contains /storage/emulated/0/...)
        val decodedPath = Uri.decode(uri.path.orEmpty())
        val emulatedIdx = decodedPath.indexOf("/storage/emulated/0/")
        if (emulatedIdx >= 0) {
            val candidate = File(decodedPath.substring(emulatedIdx))
            if (candidate.exists() && candidate.isFile) return candidate
        }

        // 3. Query MediaStore.Video.Media.DATA column
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        val path = cursor.getString(idx)
                        val candidate = File(path)
                        if (candidate.exists() && candidate.isFile) return candidate
                    }
                }
            }
        }

        return null
    }
}
