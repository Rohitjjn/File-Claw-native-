package com.example.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class AppRepository(
    private val recentFileDao: RecentFileDao,
    private val settingDao: SettingDao,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    val allRecentFiles: Flow<List<RecentFileEntity>> = recentFileDao.getAllRecentFiles()

    val settings: Flow<SettingEntity> = settingDao.getSettingsFlow().map { it ?: SettingEntity() }

    suspend fun getSettingsDirect(): SettingEntity {
        return settingDao.getSettingsDirect() ?: SettingEntity()
    }

    suspend fun purgeExpiredHistory(
        retentionDays: Long = RECENT_RETENTION_DAYS,
        nowMs: Long = nowProvider()
    ): Int {
        val cutoffMs = nowMs - retentionDays.coerceAtLeast(1L) * MILLIS_PER_DAY
        return recentFileDao.deleteOlderThan(cutoffMs)
    }

    suspend fun insertRecentFile(file: RecentFileEntity): Long {
        purgeExpiredHistory()
        // Enforce existing file matching to prevent duplicates and preserve stable IDs
        val existing = recentFileDao.getRecentFileByPath(file.path)
        val entityToInsert = if (existing != null) {
            file.copy(id = existing.id)
        } else {
            if (file.id > 0) file else file.copy(id = 0)
        }
        return recentFileDao.insertRecentFile(entityToInsert)
    }

    suspend fun getRecentFileByPath(path: String): RecentFileEntity? {
        return recentFileDao.getRecentFileByPath(path)
    }

    suspend fun getAllRecentFilesDirect(): List<RecentFileEntity> {
        return recentFileDao.getAllRecentFilesDirect()
    }

    suspend fun removeRecentFileById(id: Int) {
        recentFileDao.deleteRecentFileById(id)
    }

    suspend fun removeRecentFileByPath(path: String) {
        recentFileDao.deleteRecentFileByPath(path)
    }

    suspend fun clearHistory() {
        recentFileDao.clearAllRecentFiles()
    }

    suspend fun deleteSampleFiles() {
        recentFileDao.deleteSampleFiles()
    }

    suspend fun updateSettings(settings: SettingEntity) {
        settingDao.insertSettings(settings)
    }

    companion object {
        const val RECENT_RETENTION_DAYS = 7L
        const val MILLIS_PER_DAY = 86_400_000L
    }
}
