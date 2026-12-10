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
        // 必须紧跟在诊断日志初始化之后安装，尽早覆盖后续初始化中的崩溃
        installCrashRecorder()
        // Release 包关闭 WebView 远程调试，避免线上包暴露调试通道
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        // A2：注册每 6 小时一次的兜底同步。未登录时 Worker 直接返回 success，不产生请求；
        // 用 KEEP 策略，重复启动应用不会把计时重置。
        SyncWorker.schedulePeriodicSync(this)
    }

    /**
     * 全局未捕获异常记录器。
     * ViewModel 的 crashGuard 只管 viewModelScope 里的协程；Compose 的 LaunchedEffect /
     * rememberCoroutineScope、主线程点击回调、Service 生命周期里的崩溃此前不留任何记录。
     * 这里只负责把现场写进本地诊断日志，随后交还给系统默认处理器照常崩溃——不吞异常，
     * 吞掉会让应用停在不一致状态，比闪退更糟。用户「导出诊断日志」即可带出 FATAL_CRASH 与堆栈。
     */
    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                ReaderDiagnostics.recordCrash(thread.name, throwable)
            } catch (_: Throwable) {
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }
}
