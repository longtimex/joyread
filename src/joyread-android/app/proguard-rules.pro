# ---------------------------------------------------------------------------
# 悦读云 (JoyRead) Android 应用商店发布混淆保护规则
#
# C1：开启 R8 后必须保证「反射用到的类名/字段名」不被改掉。
# 下面按依赖逐条覆盖：JSBridge、Gson DTO、Retrofit、Room、Hilt、WorkManager。
# ---------------------------------------------------------------------------

# 0. 保留行号与注解，崩溃栈才可读
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-keepattributes JavascriptInterface
-renamesourcefileattribute SourceFile

# 1. 保护 WebView JSBridge @JavascriptInterface 双向调用方法名不被混淆
-keepclassmembers class com.joyread.android.ui.reader.JoyReadBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.joyread.android.ui.reader.JoyReadBridge { *; }

# 2. 保护 Retrofit / Gson 网络传输 DTO 与 Room 持久化实体类字段名
-keep class com.joyread.android.data.remote.** { *; }
-keep class com.joyread.android.data.local.** { *; }
-keep class com.joyread.android.data.repository.ReviewSyncPayload { *; }
-keep class com.joyread.android.domain.parser.LocalBookImportParser$ParsedBookPayload { *; }

# 3. Retrofit 2 与 OkHttp 4 规则
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# 4. Gson 反射序列化
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# 5. Room：数据库类与生成的 _Impl 通过名字反射加载
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# 6. WorkManager：Worker 由系统按类名实例化
#
# 注意：@HiltWorker 的构造函数是「Context + WorkerParameters + 若干注入依赖」的
# 多参数形式，由 HiltWorkerFactory 通过 @AssistedInject 调用。
# 原来只 keep 两参数构造 `(Context, WorkerParameters)`，对 @HiltWorker 不生效，
# R8 会把三参数构造裁掉 —— 结果 Worker 无法实例化，任务直接 FAILED，
# 而 doWork() 从未执行，既没有通知也没有任何错误提示，
# 用户看到的就是「点了导入没反应」。这里整体保留，不做裁剪。
-keep class * extends androidx.work.ListenableWorker { *; }
-keep class androidx.hilt.work.** { *; }
-keep class **_AssistedFactory { *; }
-keep class **_HiltModules { *; }
-keep class com.joyread.android.data.sync.** { *; }

# 7. Hilt / Dagger 生成的组件
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-dontwarn dagger.hilt.**

# 8. Kotlin 协程
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlinx.coroutines.**

# 9. 应用内会被反射或按类名查找的入口
-keep class com.joyread.android.JoyReadApplication { *; }
-keep class com.joyread.android.MainActivity { *; }
-keep class com.joyread.android.ShareReceiverActivity { *; }
-keep class com.joyread.android.ui.widget.JoyReadWidgetProvider { *; }
-keep class com.joyread.android.ui.reader.TtsReaderService { *; }

# 10. 可选依赖的告警
-dontwarn org.jsoup.**
-dontwarn org.slf4j.**
