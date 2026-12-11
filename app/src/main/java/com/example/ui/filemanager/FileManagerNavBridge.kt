package com.example.ui.filemanager

import androidx.compose.runtime.mutableStateOf

/**
 * Minimal bridge for notification-driven navigation into the File Manager.
 * MainActivity sets [pendingOpenFolderPath]; FileManagerWorkspace consumes it.
 */
object FileManagerNavBridge {
    val pendingOpenFolderPath = mutableStateOf<String?>(null)
    val pendingRestoreOperationId = mutableStateOf<String?>(null)
}
