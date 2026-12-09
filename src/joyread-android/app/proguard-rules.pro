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
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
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
