package com.joyread.android.di

import android.content.Context
import androidx.room.Room
import com.joyread.android.data.local.AnnotationDao
import com.joyread.android.data.local.AnnotationQueryDao
import com.joyread.android.data.local.BookDao
import com.joyread.android.data.local.BookmarkDao
import com.joyread.android.data.local.ChapterDao
import com.joyread.android.data.local.JoyReadDatabase
import com.joyread.android.data.local.ProgressDao
import com.joyread.android.data.local.ProgressQueryDao
import com.joyread.android.data.local.ReviewCardDao
import com.joyread.android.data.local.StatsAndClubDao
import com.joyread.android.data.local.SyncQueueDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 本地持久化依赖提供模块（Room 全表离线存储）
 * 对应设计文档：Room 作为 Single Source of Truth，支撑断网零丢字与全链路本地闭环。
 */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): JoyReadDatabase =
        Room.databaseBuilder(context, JoyReadDatabase::class.java, "joyread.db")
            .addMigrations(*JoyReadDatabase.ALL_MIGRATIONS)
            // 仅在降级安装（用户装了旧版本）时清库，正常升级走完整迁移，绝不丢未同步数据
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()

    @Provides
    fun provideBookDao(db: JoyReadDatabase): BookDao = db.bookDao()

    @Provides
    fun provideChapterDao(db: JoyReadDatabase): ChapterDao = db.chapterDao()

    @Provides
    fun provideProgressDao(db: JoyReadDatabase): ProgressDao = db.progressDao()

    @Provides
    fun provideProgressQueryDao(db: JoyReadDatabase): ProgressQueryDao = db.progressQueryDao()

    @Provides
    fun provideAnnotationDao(db: JoyReadDatabase): AnnotationDao = db.annotationDao()

    @Provides
    fun provideAnnotationQueryDao(db: JoyReadDatabase): AnnotationQueryDao = db.annotationQueryDao()

    @Provides
    fun provideBookmarkDao(db: JoyReadDatabase): BookmarkDao = db.bookmarkDao()

    @Provides
    fun provideReviewCardDao(db: JoyReadDatabase): ReviewCardDao = db.reviewCardDao()

    @Provides
    fun provideStatsAndClubDao(db: JoyReadDatabase): StatsAndClubDao = db.statsAndClubDao()

    @Provides
    fun provideSyncQueueDao(db: JoyReadDatabase): SyncQueueDao = db.syncQueueDao()
}
