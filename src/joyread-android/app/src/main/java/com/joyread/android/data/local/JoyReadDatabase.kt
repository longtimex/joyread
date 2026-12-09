package com.joyread.android.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 本地离线数据库。
 *
 * 版本历史：
 * - v1：初始 6 张表（book / progress / annotation / review_card / sync_meta / sync_pending_queue）；
 * - v2：local_book 增加 cachedOffline；
 * - v3：新增章节、书签、复习日志、每日统计、勋章、共读小组与共读想法表，
 *       并为既有表补齐阅读状态、评分、回收站、闪卡类型等字段；
 * - v4：local_book 增加 remoteBookId（BUG-26 本地书与云端书 ID 映射）。
 * - v5：local_club_post 增加 deliveryStatus（BUG-39 发帖失败要能看见并重试）。
 *
 * 重要：这里**不再**使用 fallbackToDestructiveMigration()。
 * 旧配置会在缺少迁移时直接删库重建，对离线优先的应用意味着未同步的批注、进度和
 * 同步队列被一起清空。今后每次改表都必须同时提交迁移与 schemas/ 下的 schema JSON。
 *
 * 每步迁移的 SQL 单独抽成 List，Room 的 Migration 对象只是逐条执行。
 * 这样单元测试可以拿同一份 SQL 在真实 SQLite 上跑一遍（见 MigrationSqlTest），
 * 不需要真机就能发现「迁移 SQL 与实体定义对不上」这类会导致启动崩溃的问题。
 */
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
    version = 5,
    exportSchema = true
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
        val MIGRATION_1_2_SQL: List<String> = listOf(
            "ALTER TABLE local_book ADD COLUMN cachedOffline INTEGER NOT NULL DEFAULT 0"
        )

        /**
         * v2 → v3：新增 7 张表并为 4 张既有表补字段。
         * 列名、类型、非空约束必须与 [LocalBookEntity] 等实体在当前版本生成的结构一致，
         * 否则 Room 打开数据库时会抛 "Migration didn't properly handle"。
         */
        val MIGRATION_2_3_SQL: List<String> = listOf(
            // ---- 既有表补字段 ----
            "ALTER TABLE local_book ADD COLUMN totalChapters INTEGER NOT NULL DEFAULT 1",
            "ALTER TABLE local_book ADD COLUMN readStatus TEXT NOT NULL DEFAULT 'WANT'",
            "ALTER TABLE local_book ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE local_book ADD COLUMN rating INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE local_book ADD COLUMN shortReview TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE local_book ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE local_book ADD COLUMN deletedAt INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE local_book ADD COLUMN lastReadAt INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE local_book ADD COLUMN isPublicSample INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE local_book ADD COLUMN sourceUrl TEXT",

            "ALTER TABLE local_progress ADD COLUMN currentChapterIndex INTEGER NOT NULL DEFAULT 1",
            "ALTER TABLE local_progress ADD COLUMN remoteDevicePlatform TEXT NOT NULL DEFAULT 'ANDROID'",

            "ALTER TABLE local_annotation ADD COLUMN chapterIndex INTEGER NOT NULL DEFAULT 1",
            "ALTER TABLE local_annotation ADD COLUMN conflictBackupJson TEXT",

            "ALTER TABLE local_review_card ADD COLUMN bookId INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE local_review_card ADD COLUMN cardType TEXT NOT NULL DEFAULT 'QA'",
            "ALTER TABLE local_review_card ADD COLUMN status TEXT NOT NULL DEFAULT 'NEW'",
            "ALTER TABLE local_review_card ADD COLUMN remoteUuid TEXT",
            "ALTER TABLE local_review_card ADD COLUMN lastReviewedDate TEXT NOT NULL DEFAULT ''",

            // ---- 新增表 ----
            "CREATE TABLE IF NOT EXISTS `local_book_chapter` (" +
                "`bookId` INTEGER NOT NULL, `chapterIndex` INTEGER NOT NULL, " +
                "`title` TEXT NOT NULL, `startLocator` TEXT NOT NULL, `htmlContent` TEXT NOT NULL, " +
                "`plainText` TEXT NOT NULL, `summaryText` TEXT NOT NULL, `wordCount` INTEGER NOT NULL, " +
                "PRIMARY KEY(`bookId`, `chapterIndex`))",
            "CREATE INDEX IF NOT EXISTS `index_local_book_chapter_bookId` ON `local_book_chapter` (`bookId`)",

            "CREATE TABLE IF NOT EXISTS `local_bookmark` (" +
                "`bookmarkId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `bookId` INTEGER NOT NULL, " +
                "`chapterIndex` INTEGER NOT NULL, `locator` TEXT NOT NULL, `label` TEXT NOT NULL, " +
                "`snippet` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_local_bookmark_bookId` ON `local_bookmark` (`bookId`)",

            "CREATE TABLE IF NOT EXISTS `local_review_log` (" +
                "`logId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `cardId` INTEGER NOT NULL, " +
                "`rating` INTEGER NOT NULL, `wasNewCard` INTEGER NOT NULL, " +
                "`prevIntervalDays` INTEGER NOT NULL, `newIntervalDays` INTEGER NOT NULL, " +
                "`reviewDate` TEXT NOT NULL, `reviewedAt` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_local_review_log_reviewDate` ON `local_review_log` (`reviewDate`)",

            "CREATE TABLE IF NOT EXISTS `local_daily_stat` (" +
                "`date` TEXT NOT NULL, `durationSeconds` INTEGER NOT NULL, `wordsRead` INTEGER NOT NULL, " +
                "`cardsReviewed` INTEGER NOT NULL, `pomodoroCount` INTEGER NOT NULL, " +
                "`goalAchieved` INTEGER NOT NULL, `usedStreakFreeze` INTEGER NOT NULL, PRIMARY KEY(`date`))",

            "CREATE TABLE IF NOT EXISTS `local_badge` (" +
                "`badgeCode` TEXT NOT NULL, `badgeName` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                "`unlocked` INTEGER NOT NULL, `unlockedAt` INTEGER NOT NULL, PRIMARY KEY(`badgeCode`))",

            "CREATE TABLE IF NOT EXISTS `local_club` (" +
                "`clubId` INTEGER NOT NULL, `bookId` INTEGER NOT NULL, `bookTitle` TEXT NOT NULL, " +
                "`name` TEXT NOT NULL, `description` TEXT NOT NULL, `inviteCode` TEXT NOT NULL, " +
                "`spoilerGuardEnabled` INTEGER NOT NULL, `memberCount` INTEGER NOT NULL, " +
                "`joined` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`clubId`))",

            "CREATE TABLE IF NOT EXISTS `local_club_post` (" +
                "`postId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `clubId` INTEGER NOT NULL, " +
                "`bookId` INTEGER NOT NULL, `bookTitle` TEXT NOT NULL, `authorName` TEXT NOT NULL, " +
                "`unlockChapterIndex` INTEGER NOT NULL, `unlockProgressPct` REAL NOT NULL, " +
                "`quoteText` TEXT NOT NULL, `content` TEXT NOT NULL, `isSelfPost` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_local_club_post_clubId` ON `local_club_post` (`clubId`)"
        )

        /** v3 → v4：local_book 增加云端书 ID（BUG-26）。 */
        val MIGRATION_3_4_SQL: List<String> = listOf(
            "ALTER TABLE local_book ADD COLUMN remoteBookId INTEGER NOT NULL DEFAULT 0"
        )

        /** v4 → v5：共读想法增加投递状态（BUG-39）。历史数据按「已同步」处理。 */
        val MIGRATION_4_5_SQL: List<String> = listOf(
            "ALTER TABLE local_club_post ADD COLUMN deliveryStatus TEXT NOT NULL DEFAULT 'SENT'"
        )

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_1_2_SQL.forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_2_3_SQL.forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_3_4_SQL.forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_4_5_SQL.forEach { db.execSQL(it) }
            }
        }

        val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
    }
}
