package com.joyread.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM local_book ORDER BY updatedAt DESC")
    fun observeAllBooks(): Flow<List<LocalBookEntity>>

    @Query("SELECT * FROM local_book WHERE bookId = :bookId LIMIT 1")
    suspend fun getBookById(bookId: Long): LocalBookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBooks(books: List<LocalBookEntity>)
}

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
interface ReviewCardDao {
    @Query("SELECT * FROM local_review_card WHERE nextReviewAt <= :nowMillis ORDER BY nextReviewAt ASC")
    fun observeDueCards(nowMillis: Long): Flow<List<LocalReviewCardEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(card: LocalReviewCardEntity)
}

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
