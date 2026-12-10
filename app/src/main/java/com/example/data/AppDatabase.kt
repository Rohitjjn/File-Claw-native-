package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

import com.example.data.filemanager.CleanDao
import com.example.data.filemanager.CleanIgnorePathEntity
import com.example.data.filemanager.CleanMetaEntity
import com.example.data.filemanager.CleanScanStageCacheEntity
import com.example.data.filemanager.DuplicateHashCacheEntity

@Database(
    entities = [
        RecentFileEntity::class,
        SettingEntity::class,
        CleanScanStageCacheEntity::class,
        CleanIgnorePathEntity::class,
        DuplicateHashCacheEntity::class,
        CleanMetaEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun recentFileDao(): RecentFileDao
    abstract fun settingDao(): SettingDao
    abstract fun cleanDao(): CleanDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `recent_files` ADD COLUMN `sourceUri` TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `clean_scan_stage_cache` (`categoryName` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `itemCount` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, `mediaStoreGeneration` INTEGER NOT NULL, PRIMARY KEY(`categoryName`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `clean_ignore_paths` (`path` TEXT NOT NULL, `categoryName` TEXT NOT NULL, `ignoredAtMs` INTEGER NOT NULL, PRIMARY KEY(`path`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `duplicate_hash_cache` (`path` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `lastModifiedMs` INTEGER NOT NULL, `quickHash` TEXT NOT NULL, `sha256` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`path`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `clean_meta` (`metaKey` TEXT NOT NULL, `valueText` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`metaKey`))"
                )
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "files_claw_database"
                )
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5)
                // Only the never-released schemas 1 and 2 may be recreated. Any future version bump must ship a
                // Migration, otherwise Room fails fast instead of silently wiping settings and history.
                .fallbackToDestructiveMigrationFrom(1, 2)
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

