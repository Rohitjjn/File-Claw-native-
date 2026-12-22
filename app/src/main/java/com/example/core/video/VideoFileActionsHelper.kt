package com.example.core.video

import android.content.Context
import com.example.core.filemanager.FileManagerRepository
import java.io.File

/** Thin IO helper routing video Trash actions through [FileManagerRepository] without touching TrashVaultPolicy internals. */
internal object VideoFileActionsHelper {
    suspend fun moveToTrash(context: Context, path: String): Boolean {
        val file = File(path)
        if (!file.exists()) return false
        val repo = FileManagerRepository(context.applicationContext)
        val outcome = runCatching { repo.moveToTrashWithPlan(listOf(file)) }.getOrNull()
        return outcome != null && (outcome.immediateResult.successfulCount > 0 || !file.exists())
    }
}
