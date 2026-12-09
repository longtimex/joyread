package com.joyread.android.ui.reader

import android.content.Context
import androidx.webkit.WebViewAssetLoader

/**
 * A3：渲染器的本地资源宿主。
 *
 * 原来用 `file:///android_asset/epub-renderer/index.html` 加载，必须打开
 * `settings.allowFileAccess = true` —— 这等于把整个应用私有目录的文件读取能力
 * 交给了 WebView 里的页面。
 *
 * 改用 `WebViewAssetLoader` 之后，渲染器通过 https 域名提供，
 * `allowFileAccess` 可以关掉，页面也只能访问白名单里的 assets 路径。
 */
object ReaderAssetHost {

    private const val BASE_URL = "https://appassets.androidplatform.net"

    /** 渲染器入口地址（必须在 addPathHandler 的 /assets/ 前缀之下）。 */
    const val ENTRY_URL = "$BASE_URL/assets/epub-renderer/index.html"

    /** BUG-32：EPUB 内嵌图片的访问前缀，导入时会把图片解到 filesDir/books 下。 */
    const val BOOK_ASSET_PREFIX = "$BASE_URL/books/"

    fun create(context: Context): WebViewAssetLoader =
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .addPathHandler(
                "/books/",
                WebViewAssetLoader.InternalStoragePathHandler(context, java.io.File(context.filesDir, "books"))
            )
            .build()
}
