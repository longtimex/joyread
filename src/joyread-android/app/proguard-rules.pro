# ---------------------------------------------------------------------------
# 悦读云 (JoyRead) Android 应用商店发布混淆保护规则
# ---------------------------------------------------------------------------

# 1. 保护 WebView JSBridge @JavascriptInterface 双向调用方法名不被混淆
-keepattributes JavascriptInterface
-keepclassmembers class com.joyread.android.ui.reader.JoyReadBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.joyread.android.ui.reader.JoyReadBridge { *; }

# 2. 保护 Retrofit / Gson 网络传输 DTO 与 Room 持久化实体类字段名
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keep class com.joyread.android.data.remote.** { *; }
-keep class com.joyread.android.data.local.** { *; }

# 3. Retrofit 2 与 OkHttp 4 规则
-dontwarn okhttp3.**
-dontwarn okio.**
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
