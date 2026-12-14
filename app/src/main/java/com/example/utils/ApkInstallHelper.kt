package com.example.utils

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Shared APK installer launcher using FileProvider + ACTION_VIEW confirmation flow.
 */
object ApkInstallHelper {

    fun promptInstallApk(context: Context, file: File) {
        if (!file.exists() || !file.isFile) {
            Toast.makeText(context, "APK file not found", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { err ->
            Toast.makeText(
                context,
                "Unable to install APK: ${err.message ?: "Unknown error"}",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
