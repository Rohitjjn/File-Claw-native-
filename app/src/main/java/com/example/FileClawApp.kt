package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import android.util.Log
import com.example.core.audio.PlayerController
import com.example.data.filemanager.TrashAutoPurgeWorker
import com.example.data.filemanager.TrashVaultPolicy
import com.example.utils.CacheManager
import com.example.utils.SmartCacheWorker
import java.util.concurrent.atomic.AtomicBoolean

class FileClawApp : Application(), ComponentCallbacks2 {

    /** Process-wide audio player singleton (Part 1: no foreground service). */
    val playerController: PlayerController by lazy { PlayerController(this) }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG && crashHandlerInstalled.compareAndSet(false, true)) {
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                Log.e("CleanCrash", "Uncaught exception on thread ${thread.name}", throwable)
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        TrashVaultPolicy.configureAppContext(this)
        CacheManager.getInstance(this).setupCoil()
        SmartCacheWorker.schedule(this) // Auto-start background cleanup
        TrashAutoPurgeWorker.scheduleDaily(this) // Purge Trash items older than 30 days
    }
    
    override fun onLowMemory() {
        super.onLowMemory()
        CacheManager.getInstance(this).onLowMemory()
        playerController.onTrimMemory()
    }
    
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        CacheManager.getInstance(this).onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            playerController.onTrimMemory()
        }
    }

    private companion object {
        val crashHandlerInstalled = AtomicBoolean(false)
    }
}
