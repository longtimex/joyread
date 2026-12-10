package com.joyread.android.ui.compliance

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.joyread.android.R
import com.joyread.android.domain.share.QuoteCardGenerator
import com.joyread.android.domain.share.QuoteCardTemplate
import com.joyread.android.ui.QuoteSharePayload
import com.joyread.android.ui.theme.JoyReadPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.widthIn
import com.joyread.android.ui.theme.JoyReadAdaptive
import com.joyread.android.ui.theme.JoyReadDimens
import androidx.compose.ui.text.style.TextOverflow
import com.joyread.android.ui.theme.joyReadInputTextStyle

object JoyReadLegalTexts {
    const val PRIVACY_POLICY = """
《悦读云（JoyRead）隐私政策》
更新与生效日期：2026 年 12 月 09 日

欢迎您使用悦读云！我们深知个人信息对您的重要性，严格遵循《个人信息保护法》及各大安卓应用商店隐私安全规范，采取“最小必要、本地优先、透明可控”原则保护您的数据：

1. 我们如何收集与使用信息
• 免登录离线模式：您无需注册账号即可导入本地 EPUB/PDF/TXT 书籍、记录笔记与使用 SM-2 闪卡，所有数据仅保存在您手机本地沙盒 Room 数据库中，不会上传至任何服务器。
• 云端同步账号（可选）：仅在您主动注册或登录云端同步服务时，我们会收集您填写的电子邮箱、昵称与加密后的密码摘要，用于多设备同步进度与批注。
• 零敏感设备指纹采集：本应用绝不读取您的 IMEI、IMSI、MAC 地址、ANDROID_ID、通讯录、通话记录、短信或精确地理位置。多端同步仅使用应用安装时在沙盒内随机生成的匿名 UUID。

2. 系统权限调用说明
• 网络访问权限（INTERNET）：仅在您主动登录云端账号、执行手动/自动增量同步、在线 AI 伴读问答或抓取您指定的网页剪藏链接时使用。
• 前台媒体播放服务权限（FOREGROUND_SERVICE_MEDIA_PLAYBACK / POST_NOTIFICATIONS）：仅在您主动开启“语音听书（TTS）”后台朗读时用于维持状态栏播放控制通知。
• 本地文件导入与归档导出：采用 Android 官方系统文件选择器（Storage Access Framework）及 MediaStore 分区存储，无需申请全局存储读写权限，仅访问您单次明确点选的文件。

3. 数据主权、导出与账号注销
• 您可随时在「我的 → 云端同步与数据主权」中一键导出包含全部笔记（Markdown）、书架与闪卡记录的 .zip 归档包。
• 您可随时在「我的 → 账号与隐私合规」中执行“注销并清空全部数据”，系统将立即彻底擦除本地全部阅读记录、缓存书籍与登录凭证。
    """

    const val USER_AGREEMENT = """
《悦读云（JoyRead）用户服务协议》
生效日期：2026 年 12 月 09 日

1. 服务范围
悦读云为您提供跨端电子书阅读管理、统一逻辑锚点进度同步、划线批注知识星图、SM-2 遗忘曲线闪卡复习、AI 语境伴读及防剧透共读圈服务。

2. 知识产权与合理使用承诺
• 应用内置的试读读物均为已进入公版领域的经典作品或悦读云原创导读材料。
• 您通过本地文件选择器导入的电子书或通过网页剪藏保存的文章仅供您个人学习与研究使用，请尊重原作者版权，请勿用于非法传播。

3. 共读社区行为规范
在参与共读圈讨论时，请遵守法律法规与友善交流准则，善用章节防剧透锁功能保护其他读者的阅读体验，禁止发布违法违规或侵权内容。

4. AI 伴读免责声明
阅读器内置的 AI 伴读优先检索当前书籍原文切片生成参考解析并标注章节出处，但生成内容仅作辅助研读参考，不构成专业法律、医疗或投资建议。
    """
}

/**
 * 安卓应用商店上架必备：首次启动《用户服务协议》与《隐私政策》明示同意弹窗
 */
@Composable
fun PrivacyConsentGateDialog(
    onAccept: () -> Unit,
    onDeclineExit: () -> Unit
) {
    var viewingDoc by remember { mutableIntStateOf(0) } // 0: 摘要, 1: 隐私政策全文, 2: 用户协议全文

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Card(
            modifier = Modifier
                .widthIn(max = JoyReadAdaptive.dialogMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = 22.dp),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
        ) {
            Column(
                modifier = Modifier.padding(JoyReadDimens.dialogPadding),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(JoyReadPalette.PineDeep, JoyReadPalette.PinePrimary)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_shield_lock),
                            contentDescription = "隐私保护",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "个人信息保护与隐私指引",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "悦读云 JoyRead · 本地优先与零越权承诺",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "核心摘要", 1 to "《隐私政策》", 2 to "《用户协议》").forEach { (idx, label) ->
                        FilterChip(
                            selected = viewingDoc == idx,
                            onClick = { viewingDoc = idx },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 310.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (viewingDoc) {
                            1 -> Text(
                                text = JoyReadLegalTexts.PRIVACY_POLICY.trim(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            2 -> Text(
                                text = JoyReadLegalTexts.USER_AGREEMENT.trim(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            else -> {
                                Text(
                                    text = "欢迎使用悦读云！在您开始阅读前，请阅读并了解我们的《隐私政策》与《用户服务协议》：",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "1. 零敏感设备信息收集：我们绝不采集 IMEI、ANDROID_ID、MAC 地址、通讯录或位置信息。\n" +
                                        "2. 免权限安全文件导入：采用系统文件选择器访问您主动挑选的 EPUB/PDF/TXT 书籍，不申请全局存储权限。\n" +
                                        "3. 离线自由与数据主权：您可免登录离线使用全部核心阅读、划线、闪卡与统计功能，并支持随时导出 ZIP 归档或一键清空全部数据。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        text = "查看完整《隐私政策》",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { viewingDoc = 1 }
                                    )
                                    Text(
                                        text = "查看完整《用户协议》",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { viewingDoc = 2 }
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDeclineExit,
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("不同意退出", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = onAccept,
                        modifier = Modifier
                            .weight(1.25f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("同意并继续", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/**
 * 随时查阅《隐私政策》与《用户服务协议》弹窗
 */
@Composable
fun LegalDocumentDialog(
    initialTab: Int = 0,
    onDismiss: () -> Unit
) {
    var tab by remember { mutableIntStateOf(initialTab) }
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(JoyReadDimens.dialogPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("协议与隐私合规声明", style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "关闭",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        label = { Text("隐私政策") }
                    )
                    FilterChip(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        label = { Text("用户服务协议") }
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = if (tab == 0) JoyReadLegalTexts.PRIVACY_POLICY.trim() else JoyReadLegalTexts.USER_AGREEMENT.trim(),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(JoyReadDimens.buttonHeight),
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = JoyReadDimens.buttonContentPadding
                ) {
                    Text("我已了解", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * 登录 / 注册 / 自建云端服务器网关配置 / 3分钟免登录离线冷启动界面（对应 SDS 表 3-1 LoginScreen）
 */
@Composable
fun AuthAccountScreenModal(
    serverUrl: String,
    busy: Boolean,
    onLogin: (email: String, password: String) -> Unit,
    onRegister: (email: String, nickname: String, password: String) -> Unit,
    onSaveServerUrl: (String) -> Unit,
    onContinueOfflineGuest: () -> Unit
) {
    var isRegisterMode by remember { mutableStateOf(false) }
    var showServerConfig by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var customServer by remember(serverUrl) { mutableStateOf(serverUrl) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(JoyReadPalette.PineDeep, JoyReadPalette.PinePrimary)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_joyread_notif),
                            contentDescription = "悦读云",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column {
                        Text(
                            text = if (isRegisterMode) "注册悦读云跨端账号" else "登录悦读云书斋",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = "跨设备无缝续读 · 划线批注 LWW 零丢字同步",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 登录 / 注册 双态胶囊切换器
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(false to "账号登录", true to "新用户注册").forEach { (reg, label) ->
                            val active = isRegisterMode == reg
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { isRegisterMode = reg },
                                shape = RoundedCornerShape(999.dp),
                                color = if (active) MaterialTheme.colorScheme.surface else Color.Transparent,
                                shadowElevation = if (active) 1.dp else 0.dp
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    label = { Text("电子邮箱") },
                    placeholder = { Text("例如 reader@joyread.app") },
                    textStyle = joyReadInputTextStyle()
                )

                if (isRegisterMode) {
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { nickname = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("书斋昵称") },
                        placeholder = { Text("在共读圈显示的昵称") },
                        textStyle = joyReadInputTextStyle()
                    )
                }

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("密码（至少 6 位）") },
                    textStyle = joyReadInputTextStyle()
                )

                Button(
                    onClick = {
                        if (isRegisterMode) onRegister(email, nickname, password)
                        else onLogin(email, password)
                    },
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(JoyReadDimens.buttonHeight),
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = JoyReadDimens.buttonContentPadding
                ) {
                    Text(
                        text = when {
                            busy -> "正在连接云端服务..."
                            isRegisterMode -> "注册并开启云同步"
                            else -> "登录并同步云书架"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { isRegisterMode = !isRegisterMode }) {
                        Text(if (isRegisterMode) "已有账号？返回登录" else "没有账号？立即注册", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { showServerConfig = !showServerConfig }) {
                        Text("配置私有云地址", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (showServerConfig) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "自定义云端 API 地址（支持自建 Docker 服务端）",
                                style = MaterialTheme.typography.labelMedium
                            )
                            OutlinedTextField(
                                value = customServer,
                                onValueChange = { customServer = it },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                textStyle = joyReadInputTextStyle()
                            )
                            OutlinedButton(
                                onClick = { onSaveServerUrl(customServer) },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.height(JoyReadDimens.buttonHeightCompact),
                                contentPadding = JoyReadDimens.buttonContentPaddingCompact
                            ) {
                                Text("保存网关地址", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                // UX-01: 3 分钟新用户免登录离线公版试读入口（应用商店审核员与免注册用户直达）
                OutlinedButton(
                    onClick = onContinueOfflineGuest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(JoyReadDimens.buttonHeight),
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = JoyReadDimens.buttonContentPadding
                ) {
                    Text(
                        text = "免登录离线使用（即开即读）",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * 书摘金句卡片工坊弹窗（4 套模板本地高清 Canvas 渲染、保存相册与系统分享，对应 SDS 图 3.2.8）
 */
@Composable
fun QuoteCardWorkshopDialog(
    payload: QuoteSharePayload,
    onDismiss: () -> Unit,
    onSavedFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    // 保存到相册要做 1080×1360 的 PNG 压缩 + MediaStore 写入，放在主线程会卡顿甚至 ANR
    val saveScope = rememberCoroutineScope()
    var selectedTemplate by remember { mutableStateOf(QuoteCardTemplate.PAPER) }
    var editableQuote by remember(payload) { mutableStateOf(payload.quoteText) }
    var editableNote by remember(payload) { mutableStateOf(payload.noteText) }

    var previewBitmap by remember(payload) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(editableQuote, editableNote, selectedTemplate, payload.bookTitle, payload.author) {
        // 防抖 260ms。原来是 remember(editableQuote, ...) 直接同步绘制：
        // 每敲一个字就重绘一张 1080×1360 的 ARGB_8888 位图（约 5.9MB），
        // 旧位图不会立即释放，输入一句长话就能堆出上百 MB，低端机直接 OOM。
        // 顺带把绘制挪到 Default 线程，避免输入卡顿。
        delay(260)
        previewBitmap = withContext(Dispatchers.Default) {
            runCatching {
                QuoteCardGenerator.renderBitmap(
                    quoteText = editableQuote,
                    noteText = editableNote,
                    bookTitle = payload.bookTitle,
                    author = payload.author,
                    template = selectedTemplate
                )
            }.getOrNull()
        }
    }

    // 真正执行保存/分享：放 IO 线程，并就地兜住所有异常。
    // rememberCoroutineScope 没有异常处理器，协程里一旦抛出就是直接闪退。
    fun performSave(share: Boolean) {
        saveScope.launch {
            val bmp = previewBitmap
            if (bmp == null) {
                onSavedFeedback("预览图还在生成，请稍候再试")
                return@launch
            }
            val uri = try {
                withContext(Dispatchers.IO) {
                    QuoteCardGenerator.saveToGallery(context, bmp, ShareImmediately = share)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.e("QuoteCardWorkshop", "保存书摘卡失败", e)
                null
            }
            when {
                uri == null -> onSavedFeedback("保存图片失败，请重试")
                share -> onSavedFeedback("已生成高清书摘卡并唤起系统分享")
                else -> onSavedFeedback("已保存高清书摘金句图至系统相册 Pictures/JoyRead")
            }
        }
    }

    // Android 8/9（API 26–28）写公共相册需要运行时存储权限，先申请再保存
    var pendingShareAfterGrant by remember { mutableStateOf<Boolean?>(null) }
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val share = pendingShareAfterGrant
        pendingShareAfterGrant = null
        if (!granted) {
            onSavedFeedback("需要存储权限才能把书摘卡保存到相册")
        } else if (share != null) {
            performSave(share)
        }
    }

    fun requestSave(share: Boolean) {
        val needsLegacyPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        if (needsLegacyPermission) {
            pendingShareAfterGrant = share
            runCatching { storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
                .onFailure {
                    pendingShareAfterGrant = null
                    onSavedFeedback("无法申请存储权限，请在系统设置中为悦读云开启存储权限")
                }
        } else {
            performSave(share)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .widthIn(max = JoyReadAdaptive.dialogMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(JoyReadDimens.dialogPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("书摘金句卡片工坊", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "本地 Canvas 高清渲染 · 4 套典藏装帧模板",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "关闭",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // 实时高清卡片预览（带柔和悬浮投影画框）
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(8.dp, RoundedCornerShape(18.dp), ambientColor = Color.Black.copy(alpha = 0.2f))
                        .clip(RoundedCornerShape(18.dp))
                ) {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "书摘金句卡片预览",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1080f / 1360f)
                        )
                    } else {
                        // 防抖期间与首次进入时先占位，避免布局跳动
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1080f / 1360f),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "正在生成预览…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 4 套模板切换（横向自适应，避免小屏裁切）
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(QuoteCardTemplate.entries) { tpl ->
                        FilterChip(
                            selected = selectedTemplate == tpl,
                            onClick = { selectedTemplate = tpl },
                            shape = RoundedCornerShape(999.dp),
                            label = { Text(tpl.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = editableQuote,
                    onValueChange = { editableQuote = it },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("金句正文") },
                    textStyle = joyReadInputTextStyle()
                )

                OutlinedTextField(
                    value = editableNote,
                    onValueChange = { editableNote = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("读后感悟批注（可选）") },
                    textStyle = joyReadInputTextStyle()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { requestSave(share = false) },
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("保存至相册", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { requestSave(share = true) },
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("分享金句卡", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
