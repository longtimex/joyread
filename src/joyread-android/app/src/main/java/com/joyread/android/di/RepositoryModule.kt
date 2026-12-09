package com.joyread.android.di

import com.joyread.android.data.repository.CloudRemoteBookOps
import com.joyread.android.data.repository.CloudRemoteReviewOps
import com.joyread.android.data.repository.RemoteBookOps
import com.joyread.android.data.repository.RemoteReviewOps
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 仓库层的接口绑定（书籍回收站与复习评分的云端操作）。
 * 用 @Binds 而不是 @Provides，编译期就能发现漏绑定。
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindRemoteBookOps(impl: CloudRemoteBookOps): RemoteBookOps

    @Binds
    @Singleton
    abstract fun bindRemoteReviewOps(impl: CloudRemoteReviewOps): RemoteReviewOps
}
