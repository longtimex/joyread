package com.joyread.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM local_book WHERE deleted = 0 ORDER BY pinned DESC, CASE WHEN lastReadAt > 0 THEN 1 ELSE 0 END DESC, lastReadAt DESC, bookId ASC")
    fun observeAllBooks(): Flow<List<LocalBookEntity>>

    @Query("SELECT * FROM local_book WHERE deleted = 1 ORDER BY deletedAt DESC")
    fun observeDeletedBooks(): Flow<List<LocalBookEntity>>

    @Query("SELECT COUNT(*) FROM local_book")
    suspend fun countAllBooksIncludingDeleted(): Int

    @Query("SELECT * FROM local_book WHERE bookId = :bookId LIMIT 1")
    suspend fun getBookById(bookId: Long): LocalBookEntity?

    @Query("SELECT * FROM local_book WHERE fileSha256 = :sha256 LIMIT 1")
    suspend fun getBookBySha256(sha256: String): LocalBookEntity?

    /** BUG-26：按服务端分配的书 ID 找回本地书，用于拉取跨端进度与批注。 */
    @Query("SELECT * FROM local_book WHERE remoteBookId = :remoteBookId LIMIT 1")
    suspend fun getBookByRemoteId(remoteBookId: Long): LocalBookEntity?

    @Query("SELECT * FROM local_book WHERE remoteBookId > 0")
    suspend fun getBooksWithRemoteId(): List<LocalBookEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBooks(books: List<LocalBookEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBook(book: LocalBookEntity)

    @Query("DELETE FROM local_book WHERE bookId = :bookId")
    suspend fun deletePermanently(bookId: Long)

    @Query("DELETE FROM local_book")
    suspend fun clearAll()

    // ---- BUG-09：彻底删除书籍时的级联清理（必须在同一个事务里完成） ----

    @Query("DELETE FROM local_book_chapter WHERE bookId = :bookId")
    suspend fun deleteChaptersOf(bookId: Long)

    @Query("DELETE FROM local_progress WHERE bookId = :bookId")
    suspend fun deleteProgressOf(bookId: Long)

    @Query("DELETE FROM local_bookmark WHERE bookId = :bookId")
    suspend fun deleteBookmarksOf(bookId: Long)

    @Query("DELETE FROM local_review_card WHERE bookId = :bookId")
    suspend fun deleteCardsOf(bookId: Long)

    @Query("DELETE FROM local_annotation WHERE bookId = :bookId")
    suspend fun deleteAnnotationsOf(bookId: Long)

    /**
     * 同步队列里这本书的残留记录：进度按 bookId 直接匹配，
     * 批注按 uuid 关联。必须先删队列再删批注，否则子查询已经查不到 uuid 了。
     */
    @Query(
        "DELETE FROM sync_pending_queue WHERE (entityType = 'PROGRESS' AND entityKey = :bookKey) " +
            "OR (entityType = 'ANNOTATION' AND entityKey IN " +
            "(SELECT annotationUuid FROM local_annotation WHERE bookId = :bookId)) " +
            "OR (entityType IN ('BOOK_DELETE', 'BOOK_RESTORE') AND entityKey = :bookKey)"
    )
    suspend fun deleteQueueOf(bookId: Long, bookKey: String)

    /**
     * 彻底删除一本书及其全部衍生数据。
     * 以前只删了书、章节和进度，批注、书签、闪卡、同步队列都留成了孤儿数据，
     * 下次同步还会把它们推到服务端。
     */
    @Transaction
    suspend fun purgeBookCascade(bookId: Long) {
        val bookKey = bookId.toString()
        deleteQueueOf(bookId, bookKey)
        deleteAnnotationsOf(bookId)
        deleteBookmarksOf(bookId)
        deleteCardsOf(bookId)
        deleteProgressOf(bookId)
        deleteChaptersOf(bookId)
        deletePermanently(bookId)
    }
}

@Dao
interface ChapterDao {
    /**
     * 轻量级目录与摘要投影查询：不一次性拉取整书全部 htmlContent 大字段，
     * 彻底规避导入百万字长篇小说时触发 Android SQLite CursorWindow 2MB 溢出 (SQLiteBlobTooBigException)。
     */
    @Query("SELECT bookId, chapterIndex, title, startLocator, '' AS htmlContent, substr(plainText, 1, 600) AS plainText, summaryText, wordCount FROM local_book_chapter WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    fun observeChapterOutlines(bookId: Long): Flow<List<LocalBookChapterEntity>>

    @Query("SELECT * FROM local_book_chapter WHERE bookId = :bookId AND chapterIndex = :chapterIndex LIMIT 1")
    suspend fun getChapter(bookId: Long, chapterIndex: Int): LocalBookChapterEntity?

    @Query("SELECT * FROM local_book_chapter WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    fun observeChapters(bookId: Long): Flow<List<LocalBookChapterEntity>>

    @Query("SELECT * FROM local_book_chapter WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    suspend fun getChapters(bookId: Long): List<LocalBookChapterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChapters(chapters: List<LocalBookChapterEntity>)

    @Query("DELETE FROM local_book_chapter WHERE bookId = :bookId")
    suspend fun deleteChaptersForBook(bookId: Long)

    @Query("DELETE FROM local_book_chapter")
    suspend fun clearAll()
}

/**
 * 保持与 OfflineSyncRepositoryTest.FakeProgressDao 100% 签名兼容
 */
@Dao
interface ProgressDao {
    @Query("SELECT * FROM local_progress WHERE bookId = :bookId LIMIT 1")
    fun observeProgress(bookId: Long): Flow<LocalProgressEntity?>

    @Query("SELECT * FROM local_progress WHERE bookId = :bookId LIMIT 1")
    suspend fun getProgress(bookId: Long): LocalProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(progress: LocalProgressEntity)
}

@Dao
interface ProgressQueryDao {
    @Query("SELECT * FROM local_progress")
    fun observeAllProgress(): Flow<List<LocalProgressEntity>>

    @Query("SELECT * FROM local_progress")
    suspend fun getAllProgress(): List<LocalProgressEntity>

    @Query("DELETE FROM local_progress WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: Long)

    @Query("DELETE FROM local_progress")
    suspend fun clearAll()
}

/**
 * 保持与 OfflineSyncRepositoryTest.FakeAnnotationDao 100% 签名兼容
 */
@Dao
interface AnnotationDao {
    @Query("SELECT * FROM local_annotation WHERE bookId = :bookId AND deleted = 0 ORDER BY updatedAt DESC")
    fun observeAnnotations(bookId: Long): Flow<List<LocalAnnotationEntity>>

    @Query("SELECT * FROM local_annotation WHERE annotationUuid = :uuid LIMIT 1")
    suspend fun getByUuid(uuid: String): LocalAnnotationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(annotation: LocalAnnotationEntity)

    @Query("UPDATE local_annotation SET deleted = 1, updatedAt = :ts WHERE annotationUuid = :uuid")
    suspend fun softDelete(uuid: String, ts: Long)
}

@Dao
interface AnnotationQueryDao {
    @Query("SELECT * FROM local_annotation WHERE deleted = 0 ORDER BY updatedAt DESC")
    fun observeAllActiveAnnotations(): Flow<List<LocalAnnotationEntity>>

    @Query("SELECT * FROM local_annotation WHERE deleted = 0 ORDER BY updatedAt DESC")
    suspend fun getAllActiveAnnotations(): List<LocalAnnotationEntity>

    @Query("UPDATE local_annotation SET deleted = 0, updatedAt = :ts WHERE annotationUuid = :uuid")
    suspend fun restoreSoftDeleted(uuid: String, ts: Long)

    @Query("DELETE FROM local_annotation")
    suspend fun clearAll()
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM local_bookmark WHERE bookId = :bookId ORDER BY chapterIndex ASC, createdAt DESC")
    fun observeBookmarks(bookId: Long): Flow<List<LocalBookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: LocalBookmarkEntity): Long

    @Query("DELETE FROM local_bookmark WHERE bookmarkId = :bookmarkId")
    suspend fun deleteById(bookmarkId: Long)

    @Query("DELETE FROM local_bookmark")
    suspend fun clearAll()
}

@Dao
interface ReviewCardDao {
    @Query("SELECT * FROM local_review_card WHERE nextReviewAt <= :nowMillis ORDER BY nextReviewAt ASC")
    fun observeDueCards(nowMillis: Long): Flow<List<LocalReviewCardEntity>>

    @Query("SELECT * FROM local_review_card ORDER BY cardId DESC")
    fun observeAllCards(): Flow<List<LocalReviewCardEntity>>

    @Query("SELECT * FROM local_review_card ORDER BY cardId DESC")
    suspend fun getAllCards(): List<LocalReviewCardEntity>

    /** BUG-34：统计当前已到期的新卡数量，用来执行每日新卡上限。 */
    @Query("SELECT COUNT(*) FROM local_review_card WHERE status = 'NEW' AND nextReviewAt <= :nowMillis")
    suspend fun countDueNewCards(nowMillis: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(card: LocalReviewCardEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(cards: List<LocalReviewCardEntity>)

    @Query("DELETE FROM local_review_card WHERE cardId = :cardId")
    suspend fun deleteById(cardId: Long)

    @Query("DELETE FROM local_review_card")
    suspend fun clearAll()
}

@Dao
interface StatsAndClubDao {
    @Query("SELECT * FROM local_daily_stat ORDER BY date ASC")
    fun observeDailyStats(): Flow<List<LocalDailyStatEntity>>

    @Query("SELECT * FROM local_daily_stat ORDER BY date ASC")
    suspend fun getAllDailyStats(): List<LocalDailyStatEntity>

    @Query("SELECT * FROM local_daily_stat WHERE date = :date LIMIT 1")
    suspend fun getDailyStat(date: String): LocalDailyStatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyStat(stat: LocalDailyStatEntity)

    /**
     * BUG-07：当日统计改为数据库原子累加。
     * 心跳、番茄钟、复习评分分别在 IO 线程并发执行，原先的「读整行 → 加增量 → 写回」
     * 会互相覆盖（少算时长、少算复习数）。这里用一条 UPDATE 在 SQLite 内完成累加。
     *
     * 注意：Room 生成的 DDL 里这些列没有 DEFAULT 值，所以 INSERT 必须显式给出全部非空列，
     * 否则 `INSERT OR IGNORE` 会因 NOT NULL 约束直接跳过插入，后面的 UPDATE 就更新不到任何行。
     */
    @Query(
        "INSERT OR IGNORE INTO local_daily_stat" +
            "(date, durationSeconds, wordsRead, cardsReviewed, pomodoroCount, goalAchieved, usedStreakFreeze) " +
            "VALUES(:date, 0, 0, 0, 0, 0, 0)"
    )
    suspend fun ensureDay(date: String)

    @Query(
        "UPDATE local_daily_stat SET durationSeconds = durationSeconds + :sec, " +
            "wordsRead = wordsRead + :words, " +
            "goalAchieved = CASE WHEN durationSeconds + :sec >= :goalSeconds THEN 1 ELSE goalAchieved END " +
            "WHERE date = :date"
    )
    suspend fun addReading(date: String, sec: Int, words: Int, goalSeconds: Int)

    @Query("UPDATE local_daily_stat SET cardsReviewed = cardsReviewed + 1 WHERE date = :date")
    suspend fun incrementCardsReviewed(date: String)

    @Query("UPDATE local_daily_stat SET pomodoroCount = pomodoroCount + 1 WHERE date = :date")
    suspend fun incrementPomodoro(date: String)

    /** 番茄钟打卡同样可能让当日达标，单独刷新一次达标标记。 */
    @Query("UPDATE local_daily_stat SET goalAchieved = 1 WHERE date = :date AND durationSeconds >= :goalSeconds")
    suspend fun refreshGoalAchieved(date: String, goalSeconds: Int)

    @Query("SELECT * FROM local_review_log ORDER BY reviewedAt DESC")
    fun observeReviewLogs(): Flow<List<LocalReviewLogEntity>>

    @Query("SELECT COUNT(*) FROM local_review_log WHERE reviewDate = :date AND wasNewCard = 1")
    suspend fun countNewCardsReviewedOn(date: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReviewLog(log: LocalReviewLogEntity)

    @Query("SELECT * FROM local_badge ORDER BY badgeCode ASC")
    fun observeBadges(): Flow<List<LocalBadgeEntity>>

    @Query("SELECT * FROM local_badge WHERE badgeCode = :code LIMIT 1")
    suspend fun getBadge(code: String): LocalBadgeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBadges(badges: List<LocalBadgeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBadge(badge: LocalBadgeEntity)

    @Query("SELECT * FROM local_club ORDER BY createdAt ASC")
    fun observeClubs(): Flow<List<LocalClubEntity>>

    @Query("SELECT * FROM local_club WHERE inviteCode = :code LIMIT 1")
    suspend fun getClubByCode(code: String): LocalClubEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertClubs(clubs: List<LocalClubEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertClub(club: LocalClubEntity)

    @Query("SELECT * FROM local_club_post WHERE clubId = :clubId ORDER BY unlockChapterIndex ASC, createdAt ASC")
    fun observeClubPosts(clubId: Long): Flow<List<LocalClubPostEntity>>

    @Query("SELECT * FROM local_club_post ORDER BY unlockChapterIndex ASC, createdAt ASC")
    fun observeAllClubPosts(): Flow<List<LocalClubPostEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClubPosts(posts: List<LocalClubPostEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClubPost(post: LocalClubPostEntity): Long

    /** BUG-39：更新共读想法的投递状态（PENDING / SENT / FAILED）。 */
    @Query("UPDATE local_club_post SET deliveryStatus = :status WHERE postId = :postId")
    suspend fun updatePostDelivery(postId: Long, status: String)

    @Query("SELECT COUNT(*) FROM sync_pending_queue WHERE status IN ('PENDING', 'FAILED') AND retryCount < 5")
    fun observePendingSyncCount(): Flow<Int>

    /**
     * BUG-01：被服务端明确拒绝、重试超限的改动单独计数。
     * 它们既不会再上传，也不该悄悄从「待同步」里消失，需要在「我的」页提示并提供重试入口。
     */
    @Query("SELECT COUNT(*) FROM sync_pending_queue WHERE status = 'DEAD'")
    fun observeDeadSyncCount(): Flow<Int>

    @Query("DELETE FROM local_daily_stat")
    suspend fun clearDailyStats()

    @Query("DELETE FROM local_review_log")
    suspend fun clearReviewLogs()

    @Query("DELETE FROM local_badge")
    suspend fun clearBadges()

    @Query("DELETE FROM local_club")
    suspend fun clearClubs()

    /** 清理历史版本预置的示例共读帖；用户自己发的帖子（isSelfPost = 1）保留。 */
    @Query("DELETE FROM local_club_post WHERE clubId IN (:clubIds) AND isSelfPost = 0")
    suspend fun deleteSeedClubPosts(clubIds: List<Long>)

    @Query("SELECT COUNT(*) FROM local_club_post WHERE clubId = :clubId AND isSelfPost = 1")
    suspend fun countSelfPosts(clubId: Long): Int

    @Query("DELETE FROM local_club WHERE clubId = :clubId")
    suspend fun deleteClubById(clubId: Long)

    @Query("DELETE FROM local_club_post")
    suspend fun clearClubPosts()

    @Query("DELETE FROM sync_pending_queue")
    suspend fun clearSyncQueue()

    @Query("DELETE FROM sync_meta")
    suspend fun clearSyncMeta()
}

/**
 * 保持与 OfflineSyncRepositoryTest.FakeSyncQueueDao 100% 签名兼容
 */
@Dao
interface SyncQueueDao {
    @Query("SELECT * FROM sync_pending_queue WHERE status IN ('PENDING', 'FAILED') AND retryCount < :maxRetries ORDER BY createdAt ASC LIMIT :limit")
    suspend fun fetchPendingBatch(limit: Int = 50, maxRetries: Int = 5): List<SyncPendingQueueEntity>

    @Query("SELECT COUNT(*) FROM sync_pending_queue WHERE status IN ('PENDING', 'FAILED') AND retryCount < :maxRetries")
    suspend fun countPending(maxRetries: Int = 5): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(item: SyncPendingQueueEntity)

    @Query("UPDATE sync_pending_queue SET status = 'DONE' WHERE clientRequestId IN (:ids)")
    suspend fun markDone(ids: List<String>)

    @Query("UPDATE sync_pending_queue SET status = 'FAILED', retryCount = retryCount + 1 WHERE clientRequestId = :id")
    suspend fun incrementRetry(id: String)

    /**
     * BUG-01：只有服务端明确拒绝（4xx 业务错误）才累计重试次数，
     * 超过上限后标记为 DEAD —— 不再自动重试，但会在界面上单独提示，不会静默丢弃。
     */
    @Query("UPDATE sync_pending_queue SET status = 'DEAD' WHERE clientRequestId = :id")
    suspend fun markDead(id: String)

    @Query("SELECT * FROM sync_pending_queue WHERE status = 'DEAD' ORDER BY createdAt ASC LIMIT :limit")
    suspend fun fetchDeadBatch(limit: Int): List<SyncPendingQueueEntity>

    /** 用户在「我的」页点击重试时，把被放弃的记录重新放回队列。 */
    @Query("UPDATE sync_pending_queue SET status = 'PENDING', retryCount = 0 WHERE status = 'DEAD'")
    suspend fun requeueDead(): Int

    /** 换账号登录时清空上一个账号遗留的待同步队列，避免把别人的改动推到新账号下（BUG-28）。 */
    @Query("DELETE FROM sync_pending_queue")
    suspend fun clearQueue()

    /**
     * BUG-22：同一本书的进度只需要推最新一份。
     * 新进度入队前把旧的待推送进度记录标记完成，离线翻 300 页也只会留下 1 条记录。
     */
    @Query(
        "UPDATE sync_pending_queue SET status = 'DONE' " +
            "WHERE entityType = 'PROGRESS' AND entityKey = :entityKey AND status IN ('PENDING', 'FAILED')"
    )
    suspend fun supersedePendingProgress(entityKey: String)

    @Query("SELECT * FROM sync_meta WHERE userId = :userId LIMIT 1")
    suspend fun getSyncMeta(userId: Long): SyncMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSyncMeta(meta: SyncMetaEntity)
}
