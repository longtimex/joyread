package com.joyread.android.di

import com.joyread.android.BuildConfig
import com.joyread.android.data.auth.TokenAuthenticator
import com.joyread.android.data.prefs.JoyReadPreferences
import com.joyread.android.data.remote.JoyReadApi
import com.joyread.android.data.remote.JoyReadCloudApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

/**
 * 网络层依赖提供模块（Retrofit + 动态云端网关路由 + 应用商店隐私合规匿名设备标识）
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    private const val DEVICE_ID = "deviceId"

    @Provides
    @Singleton
    fun provideDynamicHostInterceptor(prefs: JoyReadPreferences): Interceptor = Interceptor { chain ->
        val original = chain.request()
        val configuredBase = prefs.serverBaseUrl.toHttpUrlOrNull()
        val defaultBase = BuildConfig.API_BASE_URL.toHttpUrlOrNull()
        if (configuredBase != null && defaultBase != null &&
            original.url.host == defaultBase.host &&
            original.url.port == defaultBase.port
        ) {
            val defaultSegments = defaultBase.encodedPathSegments.filter { it.isNotEmpty() }
            val reqSegments = original.url.encodedPathSegments.filter { it.isNotEmpty() }
            val relativeSegments = if (reqSegments.take(defaultSegments.size) == defaultSegments) {
                reqSegments.drop(defaultSegments.size)
            } else {
                reqSegments
            }
            val newUrlBuilder = configuredBase.newBuilder()
            for (seg in relativeSegments) {
                newUrlBuilder.addEncodedPathSegment(seg)
            }
            newUrlBuilder.encodedQuery(original.url.encodedQuery)
            chain.proceed(original.newBuilder().url(newUrlBuilder.build()).build())
        } else {
            chain.proceed(original)
        }
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(
        dynamicHostInterceptor: Interceptor,
        tokenAuthenticator: TokenAuthenticator
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(dynamicHostInterceptor)
        // BUG-25：401 时用 refresh token 换新令牌并自动重放原请求
        .authenticator(tokenAuthenticator)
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

    @Provides
    @Singleton
    fun provideJoyReadCloudApi(retrofit: Retrofit): JoyReadCloudApi =
        retrofit.create(JoyReadCloudApi::class.java)

    /**
     * 隐私合规设备标识：仅使用应用本地沙盒生成的随机 UUID，绝不读取 ANDROID_ID / IMEI / MAC，
     * 彻底杜绝应用商店隐私合规检测“同意前读取设备指纹”风险。
     */
    @Provides
    @Singleton
    @Named(DEVICE_ID)
    fun provideDeviceId(prefs: JoyReadPreferences): String =
        prefs.getOrCreatePrivacySafeDeviceId()
}
