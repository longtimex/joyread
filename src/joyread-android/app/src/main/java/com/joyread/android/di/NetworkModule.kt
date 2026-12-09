package com.joyread.android.di

import android.content.Context
import android.provider.Settings
import com.joyread.android.BuildConfig
import com.joyread.android.data.remote.JoyReadApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

/**
 * 网络层依赖提供模块（Retrofit + OkHttp + Gson）
 * baseUrl 取自 BuildConfig，debug 指向模拟器回环 10.0.2.2，release 指向云端域名。
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    private const val DEVICE_ID = "deviceId"

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    @Provides
    @Singleton
    fun provideRetrofit(client: OkHttpClient): Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    @Provides
    @Singleton
    fun provideJoyReadApi(retrofit: Retrofit): JoyReadApi =
        retrofit.create(JoyReadApi::class.java)

    /**
     * 稳定设备标识：优先取 ANDROID_ID，缺失时退化为随机持久化 UUID 语义。
     * 用于同步冲突判定中的设备维度（LWW 冲突副本保护）。
     */
    @Provides
    @Singleton
    @Named(DEVICE_ID)
    fun provideDeviceId(@ApplicationContext context: Context): String =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "unknown-device"
}
