package com.joyread.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBooks(books: List<LocalBookEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBook(book: LocalBookEntity)

    @Query("DELETE FROM local_book WHERE bookId = :bookId")
    suspend fun deletePermanently(bookId: Long)

    @Query("DELETE FROM local_book")
    suspend fun clearAll()
}

@Dao
interface ChapterDao {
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

    @Query("SELECT COUNT(*) FROM sync_pending_queue WHERE status IN ('PENDING', 'FAILED') AND retryCount < 5")
    fun observePendingSyncCount(): Flow<Int>

    @Query("DELETE FROM local_daily_stat")
    suspend fun clearDailyStats()

    @Query("DELETE FROM local_review_log")
    suspend fun clearReviewLogs()

    @Query("DELETE FROM local_badge")
    suspend fun clearBadges()

    @Query("DELETE FROM local_club")
    suspend fun clearClubs()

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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(item: SyncPendingQueueEntity)

    @Query("UPDATE sync_pending_queue SET status = 'DONE' WHERE clientRequestId IN (:ids)")
    suspend fun markDone(ids: List<String>)

    @Query("UPDATE sync_pending_queue SET status = 'FAILED', retryCount = retryCount + 1 WHERE clientRequestId = :id")
    suspend fun incrementRetry(id: String)

    @Query("SELECT * FROM sync_meta WHERE userId = :userId LIMIT 1")
    suspend fun getSyncMeta(userId: Long): SyncMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSyncMeta(meta: SyncMetaEntity)
}
