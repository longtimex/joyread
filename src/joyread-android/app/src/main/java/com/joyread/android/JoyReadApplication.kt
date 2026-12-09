package com.joyread.android

import android.app.Application
import android.webkit.WebView
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.joyread.android.data.sync.SyncWorker
import com.joyread.android.ui.reader.ReaderDiagnostics
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * 悦读云 Android 应用入口：初始化 Hilt 依赖注入与 WorkManager HiltWorkerFactory
 */
@HiltAndroidApp
class JoyReadApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // A3：阅读器诊断日志落盘需要 Context
        ReaderDiagnostics.init(this)
        // Release 包关闭 WebView 远程调试，避免线上包暴露调试通道
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        // A2：注册每 6 小时一次的兜底同步。未登录时 Worker 直接返回 success，不产生请求；
        // 用 KEEP 策略，重复启动应用不会把计时重置。
        SyncWorker.schedulePeriodicSync(this)
    }
}
