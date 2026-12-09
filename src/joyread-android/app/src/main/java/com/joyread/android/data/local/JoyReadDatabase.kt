package com.joyread.android.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LocalBookEntity::class,
        LocalBookChapterEntity::class,
        LocalProgressEntity::class,
        LocalAnnotationEntity::class,
        LocalBookmarkEntity::class,
        LocalReviewCardEntity::class,
        LocalReviewLogEntity::class,
        LocalDailyStatEntity::class,
        LocalBadgeEntity::class,
        LocalClubEntity::class,
        LocalClubPostEntity::class,
        SyncMetaEntity::class,
        SyncPendingQueueEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class JoyReadDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun progressDao(): ProgressDao
    abstract fun progressQueryDao(): ProgressQueryDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun annotationQueryDao(): AnnotationQueryDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun reviewCardDao(): ReviewCardDao
    abstract fun statsAndClubDao(): StatsAndClubDao
    abstract fun syncQueueDao(): SyncQueueDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_book ADD COLUMN cachedOffline INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
