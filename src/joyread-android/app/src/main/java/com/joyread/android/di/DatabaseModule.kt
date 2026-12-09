package com.joyread.android.di

import android.content.Context
import androidx.room.Room
import com.joyread.android.data.local.AnnotationDao
import com.joyread.android.data.local.BookDao
import com.joyread.android.data.local.JoyReadDatabase
import com.joyread.android.data.local.ProgressDao
import com.joyread.android.data.local.ReviewCardDao
import com.joyread.android.data.local.SyncQueueDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 本地持久化依赖提供模块（Room 六表离线存储）
 * 对应设计文档：Room 作为 Single Source of Truth，支撑断网零丢字。
 */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): JoyReadDatabase =
        Room.databaseBuilder(context, JoyReadDatabase::class.java, "joyread.db")
            .addMigrations(JoyReadDatabase.MIGRATION_1_2)
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideBookDao(db: JoyReadDatabase): BookDao = db.bookDao()

    @Provides
    fun provideProgressDao(db: JoyReadDatabase): ProgressDao = db.progressDao()

    @Provides
    fun provideAnnotationDao(db: JoyReadDatabase): AnnotationDao = db.annotationDao()

    @Provides
    fun provideReviewCardDao(db: JoyReadDatabase): ReviewCardDao = db.reviewCardDao()

    @Provides
    fun provideSyncQueueDao(db: JoyReadDatabase): SyncQueueDao = db.syncQueueDao()
}
