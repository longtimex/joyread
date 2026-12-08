package com.joyread.android.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LocalBookEntity::class,
        LocalProgressEntity::class,
        LocalAnnotationEntity::class,
        LocalReviewCardEntity::class,
        SyncMetaEntity::class,
        SyncPendingQueueEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class JoyReadDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun progressDao(): ProgressDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun reviewCardDao(): ReviewCardDao
    abstract fun syncQueueDao(): SyncQueueDao

    companion object {
        /**
         * 版本迁移策略：为本地书架补充离线缓存标记字段，保障零数据丢失
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_book ADD COLUMN cachedOffline INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
