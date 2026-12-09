# 悦读云 Android 客户端优化方案

> 版本：V0.6（新增第 10 节“实施进展”，v1.5.1 的 F1 + F4 已落地） 日期：2026-12-09 范围：`src/joyread-android`（当前版本 1.5.1 / versionCode 8）

## 1. 背景与目标

Android 端已经实现了书架、阅读器、AI 伴读、SM-2 复习、共读、统计、小组件、TTS 听书和离线同步，功能完整度高。但代码集中在少数几个超大文件里，阅读器白屏问题的根因到 v1.5.0 仍未查明（目前靠原生兜底规避），离线数据在应用升级时也存在被清空的风险。

本方案的目标按优先级排列：

1. **数据不丢**：升级、断网、令牌过期等场景下，本地批注和未同步的进度都不能丢；
2. **阅读器稳定**：查明白屏根因，减少对兜底的依赖；
3. **流畅与省内存**：降低无关重组，大文件导入不再整块读进内存；
4. **可维护**：拆分超大文件，补齐测试，让 CI 真正把关；
5. **发布质量**：开启 R8 混淆和资源压缩，加启动优化；
6. **用户体验**：返回导航符合直觉、状态不丢、听书不打扰、反馈清晰、阅读更沉浸，并照顾无障碍和大屏用户（见第 5 节）。

**说明**：本机原先没有 Android SDK，以下结论来自静态代码审查，没有在真机上测过性能数据。第 8 节给出了建议的度量方法，落地前先测出基线。v1.5.1 实施时已在 `.tooling/` 配置了临时 JDK 17 + SDK 35 工具链，可本地编译与跑单元测试，但**性能与真机行为仍需真机复测**。

## 2. 现状数据

| 指标 | 数值 |
| --- | --- |
| Kotlin 代码 | 约 13,400 行，31 个源文件 |
| 最大文件 | `ReaderScreen.kt` 2,350 行；`JoyReadViewModel.kt` 1,905 行；`BookshelfScreen.kt` 1,179 行；`ReviewScreen.kt` 1,061 行 |
| 全局 ViewModel | 1 个，注入 14 个依赖，48 个公开方法，`JoyReadUiState` 有 44 个字段 |
| 本地数据库 | Room，`version = 3`，`exportSchema = false`，配置了 `fallbackToDestructiveMigration()` |
| 单元测试 | 4 个文件（AT 系列），无 `androidTest` 仪器测试 |
| Release 构建 | `isMinifyEnabled = false`，`isShrinkResources = false`；APK 约 7.79 MB |
| 启动优化 | 无 Baseline Profile，无 SplashScreen API |

## 3. 问题清单

本节分四部分：3.1 是架构和工程层面的问题；3.2、3.3 是两轮逐行审查后确认的具体缺陷（共 43 个 Bug）；3.4 是针对其中一类共性问题的统一解决方案。

### 3.1 架构与工程问题

#### 🔴 高优先级

**H1. 应用升级可能清空所有本地数据**
`DatabaseModule.kt` 里同时配置了 `addMigrations(MIGRATION_1_2)` 和 `fallbackToDestructiveMigration()`，而数据库已经是 `version = 3`。一旦某次升级缺了对应的迁移，Room 会直接删库重建。对离线优先的应用来说，这意味着**未同步的批注、进度和同步队列会被一起删掉**。另外 `exportSchema = false`，`build.gradle.kts` 里配置的 `room.schemaLocation` 实际没起作用，也就没法做迁移测试。

**H2. 后台同步把令牌写进 WorkManager 参数**
`SyncWorker.enqueueConnectedSync()` 把 Bearer 令牌放在 `inputData` 里。这样有两个问题：
- 令牌被明文写进 WorkManager 自己的 SQLite 数据库；
- access token 只有 2 小时有效期，断网时间一长，Worker 退避重试时拿的还是旧令牌，5 次之后直接 `failure()`，队列要等下次用户操作才会再触发同步。

**H3. 阅读器白屏根因未明**
按开发记录，v1.4 → v1.5 排除了打包、渲染器 JS、转义、Compose 渲染条件这几种可能，最后加了"3 秒看门狗 + 原生纯文本兜底"。兜底能保证看到字，但会丢掉排版、高亮和 CFI 定位。目前缺少线上诊断信息，没法确定根因。

**H4. 大文件导入可能 OOM**
`importLocalBookFromUri()` 用 `readBytes()` 把最多 100 MB 的文件一次性读进内存；`LocalBookImportParser` 再从这个 ByteArray 解压 EPUB，每个条目也是 `readBytes()`，解压上限 60 MB。峰值内存可能超过 160 MB，低端机上很容易 OOM。

#### 🟠 中优先级

**M1. 单一 ViewModel 导致全量重组**
`JoyReadViewModel` 在 `init` 里订阅了 11 个 Room Flow，全部合并进同一个 `JoyReadUiState`；`MainActivity` 用 `collectAsState()` 收集整个状态。结果是：任何一张表变化（比如阅读时每次心跳写 `daily_stat`），整棵界面树都要重新比较，阅读器也跟着重组。另外 `collectAsState()` 不感知生命周期，应用退到后台后仍在收集。

**M2. 超大 Composable 文件**
`ReaderScreen.kt` 有 10 个 Composable、29 个 `remember` 状态、12 处 `LaunchedEffect`。状态和副作用纠缠在一起，改一个功能容易影响别处，也没法单独预览和测试。

**M3. 长文本用 `verticalScroll` 渲染**
原生兜底和几个面板用 `Column + verticalScroll` 显示整章文本。章节长时会一次性测量全部内容，滚动卡顿，应改为 `LazyColumn` 按段落渲染。

**M4. 令牌明文存储**
access token / refresh token 存在普通 `SharedPreferences` 里（`JoyReadPreferences.kt`）。`allowBackup = false` 已经挡住了备份导出，但 root 设备或调试版可以直接读到。

**M5. 测试没有把关**
CI 的单元测试步骤设置了 `continue-on-error: true`，测试失败照样出包发布；没有仪器测试，数据库迁移、WebView 渲染这类问题只能靠用户反馈发现。

#### 🟡 低优先级

- **L1** Release 未开启 R8 混淆和资源压缩，包体偏大，反编译成本低；
- **L2** 无 Baseline Profile 和 SplashScreen，冷启动阶段 Compose 首帧较慢，并有白屏闪烁；
- **L3** SM-2 算法在 Android（`Sm2Scheduler.kt`）和服务端各写了一份，没有共享测试向量，容易改了一边忘了另一边；
- **L4** WebView 用 `file:///android_asset/` 加载并开启 `allowFileAccess`，同时注入了 JS Bridge，建议收紧（见 4.2）；
- **L5** 服务地址可由用户在界面上修改（`updateServerBaseUrl`），Release 版应只允许 `https://`；
- **L6** 没有 401 自动刷新机制。第二轮审查已确认 refresh token 存下来后从未使用（见 BUG-25），升级为高优先级。

### 3.2 已确认的代码缺陷（Bug）清单

以下 24 个 Bug 都对照源码逐行核实过，并给出了文件和行号（基于 v1.5.0 的代码）。标注“需真机确认”的，代码逻辑上可以推出问题，但具体表现跟机型有关。很多 Bug 用户感知到的就是“体验差”，所以修复它们本身就是最直接的体验提升。

#### 总览

| 编号 | 严重度 | 模块 | 用户会遇到的现象 |
| --- | --- | --- | --- |
| BUG-01 | 🔴 | 同步 | 服务器连不上一段时间后，改动永远传不上去，界面却显示“0 条待同步” |
| BUG-02 | 🔴 | 同步 | 每次编辑批注，服务端都当成冲突处理，冲突副本越积越多 |
| BUG-03 | 🔴 | 同步 | 在手机上删掉的批注，Web 端和其他设备上还在 |
| BUG-04 | 🔴 | 阅读进度 | 剪藏的文章一打开就显示 100%、“已读完”；两章的书打开就是 50% |
| BUG-05 | 🔴 | 听书 | 章节较长时点“听书”没有声音；读完一章不会自动接着读 |
| BUG-06 | 🔴 | 统计 | 用番茄钟读 25 分钟，被记成约 50 分钟 |
| BUG-07 | 🔴 | 统计 | 阅读时长、复习数偶尔少算 |
| BUG-08 | 🟠 | 书架 | 5 秒内连删两本书，前一本只删了本地，换设备又冒出来 |
| BUG-09 | 🟠 | 书架 | 彻底删除的书，笔记、书签、闪卡还留在知识星图和复习里 |
| BUG-10 | 🟠 | 剪藏 | 应用在后台时分享的网页，要等下次重启应用才出现 |
| BUG-11 | 🟠 | 小组件 | 第二次从小组件打开同一本书没有反应（需真机确认） |
| BUG-12 | 🟠 | 阅读器 | 按音量键直接跳到下一章；阅读时无法用音量键调音量 |
| BUG-13 | 🟠 | 阅读器 | WebView 加载稍慢就被永久降级成纯文本，回不到正常排版 |
| BUG-14 | 🟠 | 听书 | 旋转屏幕后听书停止 |
| BUG-15 | 🟠 | 听书 | 换章后先读了一段上一章的内容 |
| BUG-16 | 🟠 | 复习 | 应用一直开着，到了复习时间“今日待复习”也不更新 |
| BUG-17 | 🟡 | PDF | 部分 PDF 页面被拉伸变形，翻页时会闪一下白屏 |
| BUG-18 | 🟡 | 阅读器 | 跨加粗、注音等格式的划线不显示高亮；重复句子只高亮第一处 |
| BUG-19 | 🟡 | 同步 | 笔记类型和划线范围同步到其他端后丢失 |
| BUG-20 | 🟡 | 提示 | 撤销倒计时期间，勋章解锁等提示看不到 |
| BUG-21 | 🟡 | 复习 | 同一毫秒创建的两张闪卡会互相覆盖 |
| BUG-22 | 🟡 | 性能 | 每翻一页都写一条同步记录、启动一次同步任务，耗电且队列堆积 |
| BUG-23 | 🟡 | 统计 | 锁屏后仍多记最多 3 分钟阅读时长；护眼提醒计入后台时间（需真机确认） |
| BUG-24 | 🟡 | 阅读器 | 纯文本章节里含 `<`、`&` 时显示错乱 |

#### 🔴 高：影响数据或核心功能

**BUG-01 同步失败 5 次后被永久放弃**
- 位置：`JoyReadDaos.kt` L228、L258；`OfflineFirstRepository.kt` L137–180
- 原因：每次推送失败都 `retryCount + 1`，而取待同步数据和统计待同步数时都只看 `retryCount < 5`。服务器维护、令牌过期（见 3.1 的 H2）时，WorkManager 重试几轮就把这些改动全部“放弃”了。它们既不会再上传，也不计入待同步数量，界面上看起来已经同步好了。
- 修复：区分错误类型。网络异常和 401 不计入失败次数；只有服务端明确拒绝（4xx 业务错误）才累计。超过上限的标为 `DEAD`，在“我的”页提示“有 N 条改动未能同步 [重试]”，不能静默丢弃。

**BUG-02 编辑批注时版本号被重置为 1**
- 位置：`JoyReadViewModel.kt` L1145（`version = 1L`）；`OfflineFirstRepository.kt` L160（`baseVersion = local.version`）
- 原因：编辑已有批注时新建了实体，`version` 固定写成 1。推送时 `baseVersion = 1`，服务端 `ConflictResolver` 发现服务器版本大于 1 且内容不同，就判定为并发冲突，把旧内容存进冲突副本。结果每编辑一次就多一份“冲突”。
- 修复：编辑时先读出原实体，在原实体上 `copy`，保留 `version`：

```kotlin
val existing = existingUuid?.let { annotationDao.getByUuid(it) }
val entity = (existing ?: LocalAnnotationEntity(annotationUuid = UUID.randomUUID().toString(), bookId = bookId, version = 0L))
    .copy(startLocator = locator, quoteText = quoteText.trim(), noteContent = noteContent.trim(),
          color = colorHex, tagsJson = tagsJson, deleted = false, updatedAt = now, chapterIndex = chapterIndex)
```

**BUG-03 删除和恢复批注没有进入同步队列**
- 位置：`JoyReadViewModel.kt` L1157–1170
- 原因：删除调用的是 `annotationDao.softDelete()`，撤销调用的是 `restoreSoftDeleted()`，都绕过了 `offlineRepo.saveAnnotationOffline()`，所以不会生成同步记录。
- 修复：删除和恢复都改为通过仓库写入并入队；撤销横幅倒计时结束后才推送删除，避免“删了马上撤销”也产生两次推送。

**BUG-04 阅读进度按“章序号 / 总章数”计算**
- 位置：`epub-renderer/index.html` 的 `notifyRelocated()`；`ReaderScreen.kt` L423；`JoyReadViewModel.kt` L1025
- 原因：进度只按章算，不看章内读到了哪里。剪藏文章和很多 TXT 只有 1 章，打开就是 `1/1 = 100%`，再加上 `>= 99%` 自动标“已读完”，一打开就“读完”了。同理，两章的书打开就是 50%，进入最后一章就算读完。另外每次翻页都会把阅读状态强制改回“在读”，用户手动设置的“已读完”会被覆盖。
- 修复：
  - 进度改为 `(章序号 - 1 + 章内比例) / 总章数`，章内比例由渲染器按滚动或分页位置给出；
  - 只有读到最后一章末尾才标“已读完”；
  - 自动更新状态只允许“想读 → 在读”，不覆盖用户手动设置的状态。

**BUG-05 听书整章一次性交给系统朗读**
- 位置：`TtsReaderService.kt` L88–99；`ReaderScreen.kt` L297–305
- 原因：Android `TextToSpeech.speak()` 有单次长度上限（`getMaxSpeechInputLength()`，通常约 4000 字符）。中文小说一章常见 3000–10000 字，超过上限时 `speak()` 直接返回错误，用户听不到任何声音，也没有提示。另外服务没有注册 `UtteranceProgressListener`，读完不会自动接下一章，播放按钮也一直显示“播放中”。
- 修复：按句号、问号、换行切成不超过上限的片段，依次 `QUEUE_ADD`；监听最后一个片段的 `onDone`，自动进入下一章；`onError` 时提示用户并重置按钮状态。

```kotlin
val max = TextToSpeech.getMaxSpeechInputLength() - 100
splitBySentence(text, max).forEachIndexed { i, part ->
    tts?.speak(part, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "$utteranceId#$i")
}
```

**BUG-06 番茄钟完成时阅读时长被重复计算**
- 位置：`JoyReadViewModel.kt` L1089–1102；`ReaderScreen.kt` L387–396
- 原因：阅读时心跳每 15 秒已经在累计时长，番茄钟结束时又把整段 `focusMinutes × 60` 秒加了一遍。
- 修复：番茄钟只增加 `pomodoroCount`，不再加时长。

**BUG-07 当日统计并发写入时丢失更新**
- 位置：`JoyReadViewModel.kt` L1056–1067（心跳）、L1093–1102（番茄钟）、L1507–1508（复习）
- 原因：三处都是“先读当天记录 → 加上增量 → 整行写回”，并且都在 `Dispatchers.IO` 上并发执行。两个操作同时发生时，后写入的会覆盖先写入的增量。
- 修复：改成数据库原子累加：

```kotlin
@Query("INSERT OR IGNORE INTO local_daily_stat(date) VALUES(:date)")
suspend fun ensureDay(date: String)

@Query("UPDATE local_daily_stat SET durationSeconds = durationSeconds + :sec, wordsRead = wordsRead + :words WHERE date = :date")
suspend fun addReading(date: String, sec: Int, words: Int)
```

#### 🟠 中：影响体验，或在特定条件下出错

| 编号 | 位置 | 原因 | 修复 |
| --- | --- | --- | --- |
| BUG-08 | `JoyReadViewModel.kt` L842–859 | 新的撤销横幅会 `cancel()` 上一个倒计时，上一项的“到期提交”（通知服务端移入回收站）就不会执行；5 秒内退出应用也一样 | 新横幅出现前，先立即提交上一项；云端删除改成同步队列里的一条记录，不依赖倒计时协程 |
| BUG-09 | `JoyReadViewModel.kt` L832–840 | 彻底删除只删了书、章节和进度，批注、书签、闪卡、同步队列都还在 | 在一个 `@Transaction` 里级联删除；或在 Room 实体上加外键 `onDelete = CASCADE` |
| BUG-10 | `JoyReadViewModel.kt` L217、L366、L758；`ShareReceiverActivity.kt` | 分享的链接只写进 SharedPreferences，只在 ViewModel 初始化和同意协议时读取。应用在后台时分享，要等进程重启才处理 | 分享时直接提交 WorkManager 剪藏任务；`MainActivity` 在 `onResume` 时也检查一次队列 |
| BUG-11 | `MainActivity.kt` L87–93、L130–134 | `onNewIntent` 把同一个书 ID 写进状态，值没变就不会触发 `LaunchedEffect`，第二次点小组件打不开书（需真机确认） | 改用一次性事件（`Channel` / `SharedFlow`），或处理完把状态重置为 -1 |
| BUG-12 | `ReaderScreen.kt` L434–451 | 音量键调用的是 `jumpToChapter()`，而且无论什么情况都返回 `true` 拦截按键 | 改为调用渲染器的翻页；听书或白噪音播放时不拦截音量键；设置里可以关闭音量键翻页 |
| BUG-13 | `ReaderScreen.kt` L308–319、L467、L536–537 | 看门狗 3 秒没就绪就把 `webViewFailed` 置为真。分支切换后 WebView 被移出界面并销毁，`onPageFinished` 永远不会回来，降级变成永久的。首次加载 WebView 内核在低端机上常常超过 3 秒，**这可能是 v1.4–v1.5 “看不到正常排版”问题的成因之一**（需真机确认） | 降级期间把 WebView 隐藏而不是移除，让它继续加载，就绪后自动切回；超时延长到 8 秒左右；应用启动时预热 WebView |
| BUG-14 | `ReaderScreen.kt` L270–294 | `DisposableEffect` 在界面销毁时调用 `stopSpeaking()` 并解绑服务，旋转屏幕重建 Activity 时也会触发 | 听书以前台服务运行，只在用户点“停止”或主动退出阅读器时停止；配合 5.2 的 U2 保存状态 |
| BUG-15 | `ReaderScreen.kt` L297–305 | `LaunchedEffect` 以 `currentChapter` 为键，换章瞬间 `activeFullChapter` 还是上一章，于是先朗读了旧内容，新章加载完又重新开始 | 只在 `activeFullChapter` 变化且 `chapterIndex == currentChapter` 时朗读 |
| BUG-16 | `JoyReadViewModel.kt` L259–262 | 到期卡片只在卡片表变化时按当时时间筛一次，时间流逝不会触发重新计算 | 与每分钟一次的计时 Flow 合并，或在 `onResume` 和跨天时重新计算 |

#### 🟡 低：小问题或潜在隐患

| 编号 | 位置 | 原因 | 修复 |
| --- | --- | --- | --- |
| BUG-17 | `ReaderScreen.kt` L1533–1563 | 位图宽高各自封顶（1600 / 2400），大尺寸页面会变形；每翻一页都重新打开文件，旧位图不回收，并先置空导致闪白 | 等比缩放；`PdfRenderer` 在阅读期间保持打开；预渲染相邻页，新图就绪后再替换 |
| BUG-18 | `epub-renderer/index.html` `applyHighlightsToViewer()` | 只在单个文本节点里查找划线文字，跨标签的划线找不到；找到第一处就 `break` | 保存划线的字符偏移或 DOM Range，按偏移还原高亮 |
| BUG-19 | `OfflineFirstRepository.kt` L153–154、L221–222 | 推送时类型固定为 `HIGHLIGHT`，章节号从定位符推断而不用实体里的 `chapterIndex`；拉取时 `endLocator` 被设成起点 | 推送实体里的真实类型、章节号和完整范围 |
| BUG-20 | `MainActivity.kt` L520；`JoyReadViewModel.kt` L345–352 | 撤销横幅和提示用 `if / else if`，横幅显示时提示被隐藏；同一句提示 3 秒内出现两次，第一个计时器会提前清掉第二次 | 改用 Snackbar 队列（见 5.2 的 U4） |
| BUG-21 | `JoyReadViewModel.kt` L1445 | 闪卡 ID 用 `System.currentTimeMillis()`，配合 `REPLACE` 写入，同一毫秒的两张卡会互相覆盖 | 改为自增主键或 UUID |
| BUG-22 | `JoyReadViewModel.kt` L1005–1044；`OfflineFirstRepository.kt` L60–79 | 每次翻页都：新增一条同步记录、提交一次同步任务、更新书籍（触发整个书架刷新）、刷新小组件、查询勋章。离线翻 300 页就有 300 条进度记录，联网后逐条推送同一份最新进度 | 进度保存去抖（停留 2 秒或每 10 秒最多一次）；同一本书的进度记录合并为一条（固定 `clientRequestId` 前缀或按 `entityKey` 覆盖） |
| BUG-23 | `ReaderScreen.kt` L368–396 | 计时协程在应用退到后台后仍运行：心跳在最后一次操作后 3 分钟内继续计时；护眼提醒也计入后台时间；循环里读取的 `avgReadingCpm` 是启动时的旧值（需真机确认） | 用 `LifecycleResumeEffect` / `repeatOnLifecycle(STARTED)` 包裹计时；用 `rememberUpdatedState` 读取最新参数 |
| BUG-24 | `ReaderScreen.kt` L342–347 | 没有 HTML 的章节在 Kotlin 里直接拼成 `<h2>标题</h2><p>正文</p>`，没有转义 | 拼接前对 `<`、`>`、`&`、引号做 HTML 转义 |

#### 这些 Bug 和体验的关系

| 体验问题 | 相关 Bug |
| --- | --- |
| “我的笔记和进度不可靠” | BUG-01、02、03、09、19、22 |
| “进度和统计数字不准” | BUG-04、06、07、16、23 |
| “听书经常没声音或断掉” | BUG-05、14、15，以及 5.2 的 U3 |
| “阅读器时好时坏” | BUG-12、13、17、18、24 |
| “操作没反应或结果看不到” | BUG-08、10、11、20 |
| “登录了却用不了云端功能” | BUG-25、27、28、40（见 3.3） |
| “换了设备数据不全” | BUG-26、30、39（见 3.3） |
| “导入的书内容不全” | BUG-29、32、42（见 3.3） |

### 3.3 第二轮审查新增 Bug（BUG-25～43）

第一轮重点看了同步、阅读器、听书和统计。第二轮覆盖了登录与令牌、导入解析、AI 伴读、复习、共读、金句卡、小组件，并对照了服务端接口的实际返回。新增 19 个 Bug，其中 4 个高优先级。

#### 总览

| 编号 | 严重度 | 模块 | 用户会遇到的现象 |
| --- | --- | --- | --- |
| BUG-25 | 🔴 | 登录 | 登录约 2 小时后，同步、AI、共读全部失效，只能退出重登 |
| BUG-26 | 🔴 | 同步 | 自己导入的书，进度和笔记在其他设备上永远看不到 |
| BUG-27 | 🔴 | 登录 | 密码输错、账号被锁、邮箱已注册，都提示“无法连接云端服务器” |
| BUG-28 | 🔴 | 账号 | 退出后换另一个账号登录，上一个人的笔记和进度被传到新账号 |
| BUG-29 | 🟠 | 导入 | 长篇小说只剩前 300 章，后面的内容没了，也没有提示 |
| BUG-30 | 🟠 | 复习 | 手机上复习过的卡片，在 Web 端仍显示待复习 |
| BUG-31 | 🟠 | AI | AI 次数用完或登录过期时，显示的“AI 回答”其实是本地模板拼出来的 |
| BUG-32 | 🟠 | 导入 | EPUB 里的插图和封面页显示不出来 |
| BUG-33 | 🟡 | 导入 | 导入失败后文件残留在手机里；错误提示是技术信息；连点两次会导入两本 |
| BUG-34 | 🟡 | 复习 | 一次做了 50 张卡片，第二天 50 张全部到期 |
| BUG-35 | 🟡 | 复习 | 快速连点评分，同一张卡被评两次（需真机确认） |
| BUG-36 | 🟡 | 分享 | 金句较长时，文字压到底部书名上 |
| BUG-37 | 🟡 | 统计 | 应用开着跨过零点，“我的”页的 7 日图和热力图停在昨天 |
| BUG-38 | 🟡 | 小组件 | 删掉的书还显示在小组件上，点了没反应；空书架时提示“内置公版典籍离线即读” |
| BUG-39 | 🟡 | 共读 | 发帖时网络失败，自己能看到帖子，其他书友永远看不到 |
| BUG-40 | 🟡 | 登录 | 注册时 6–7 位密码前端放行，提交后才被拒绝 |
| BUG-41 | 🟡 | AI | AI 回答要等全部生成完才开始“打字”，长回答可能超时中断 |
| BUG-42 | 🟡 | 导入 | 含单个超大文件的 EPUB 可能直接导致应用崩溃 |
| BUG-43 | 🟡 | 共读 | 防剧透按“章节或百分比任一满足”解锁，跨设备时可能提前剧透 |

#### 🔴 高优先级详解

**BUG-25 refresh token 存了但从未使用**
- 位置：`JoyReadViewModel.kt` L459–466 保存了 `refreshToken`，全项目再没有任何地方读取；`NetworkModule.kt` 没有配置 `Authenticator`
- 原因：服务端 access token 有效期 2 小时（`JoyReadContext` 中的 7200 秒）。过期后所有请求返回 401，App 不会用 refresh token 换新令牌。界面仍显示“已登录”，但同步、AI、共读全部失败；后台同步则因为 BUG-01 被逐步放弃。
- 修复：在 OkHttp 上加 `Authenticator`，收到 401 时用 refresh token 调 `/auth/refresh`，成功后重试原请求；刷新也失败时清除登录状态，并提示“登录已过期，请重新登录”（示例见 3.4）。

**BUG-26 本地书 ID 和云端书 ID 没有对应关系**
- 位置：`JoyReadViewModel.kt` L610（`newBookId = System.currentTimeMillis()`）、L670–694（上传时拿到的 `pre.data.bookId` 没有保存）；`OfflineFirstRepository.kt` L118、L152 推送时直接用本地 `bookId`
- 原因：导入的书在本地用时间戳当 ID，上传到服务端后服务端会分配自己的 ID，但这个对应关系没有存下来。之后推送进度和批注都带着本地 ID，服务端也不校验书是否存在（`SyncEngine.applyPushBatch` 只校验定位符格式），于是数据写进了一本“不存在的书”。只有 ID 固定为 1001、1002 的公版试读书能正常跨端同步。
- 修复：书籍实体增加 `remoteBookId` 字段；上传成功或秒传命中后写入；推送时换成云端 ID，还没有云端 ID 的书先不推送（等上传完成）；拉取时按 `remoteBookId` 或文件 SHA-256 找到本地书。服务端 push 时也应校验书籍归属。

**BUG-27 登录、注册的业务错误被当成网络错误**
- 位置：`JoyReadCloudApi.kt` L147–151 返回类型是 `ApiEnvelope<T>`；`JoyReadViewModel.kt` L417–420、L452–455
- 原因：服务端对密码错误返回 HTTP 401，账号锁定 403，参数不合法 400，邮箱已注册 409。Retrofit 遇到非 2xx 状态码会抛出 `HttpException`，直接进入 `catch` 分支，于是所有情况都提示“无法连接云端服务器”或“网络不可达”。L413–416 里那段读取 `resp.message` 的代码实际上走不到。
- 修复：解析 `HttpException` 的错误体，取出服务端的 `code` 和 `message` 再提示；按错误码给出明确的下一步（统一方案见 3.4）。

**BUG-28 退出登录不清理本人数据，换账号后数据串号**
- 位置：`JoyReadViewModel.kt` L489–500；`JoyReadPreferences.kt` L147–155；`SyncWorker.kt` L55–68
- 原因：
  - 退出时只清除令牌和用户 ID。本地的批注、进度、闪卡、待同步队列都保留，而且这些表没有按用户区分。另一个人用同一台手机登录后，第一次同步就会把上一个人的待同步记录推到新账号下，拉取下来的数据也混在一起；
  - 已经提交给 WorkManager 的同步任务里带着旧令牌，退出后还会继续执行；
  - 退出时也没有通知服务端注销当前设备。
- 修复：
  - 退出时让用户选择“保留本机数据（仅限本人继续离线使用）”或“清除本机数据”；
  - 登录的账号与上次不同时，先提示，并且不推送上次账号留下的队列；
  - 退出时调用 `WorkManager.cancelUniqueWork("joyread_offline_sync")`，并调用服务端撤销当前设备；
  - 中期方案：本地表增加 `ownerUserId` 字段，或者每个账号使用单独的数据库文件。

#### 🟠🟡 其他 Bug

| 编号 | 位置 | 原因 | 修复 |
| --- | --- | --- | --- |
| BUG-29 | `LocalBookImportParser.kt` L179 `rawChapters.take(300)`；L334–336 | TXT 和 EPUB 都在第 300 章截断，网络小说动辄上千章，后面的内容被静默丢掉 | 取消上限（章节本来就是按需单章加载）；确实要限制时导入完成后明确提示 |
| BUG-30 | `JoyReadViewModel.kt` L1473–1512 | 复习评分只写本地，没有调用服务端的 `/review/cards/{uuid}/submit`。创建卡片会同步，复习结果不同步 | 评分结果进入同步队列；本地卡片保存服务端 `uuid` |
| BUG-31 | `JoyReadViewModel.kt` L1222–1266、L1296、L1332 | 云端返回任何非成功状态（次数用完、登录过期、服务故障）都返回 `false`，然后用本地章节拼一段模板答案，同样显示成 AI 回答并带“引用” | 区分原因：次数用完时显示剩余次数和恢复时间；登录过期时引导重新登录；只有离线时才用本地答案，并明确标注“离线摘要，非 AI 生成” |
| BUG-32 | `LocalBookImportParser.kt` L56–60、L292–296 | 净化 HTML 时删除了 `<svg>`（很多 EPUB 的封面页就是 svg 包着图片）；`<img>` 的相对路径没有改写，也没有把图片从压缩包取出，WebView 加载不到 | 导入时把图片解压到 `filesDir/books/{id}/images/`，改写 `src`；通过 `WebViewAssetLoader` 提供访问；封面页单独处理 |
| BUG-33 | `JoyReadViewModel.kt` L598–666 | 文件先写入 `books/` 目录再解析，解析失败时文件不删除；`catch` 直接显示 `e.message`；查重和写库不是原子操作 | 先解析成功再落盘（或失败时删除）；错误提示改为用户能看懂的说明；按 SHA-256 加唯一约束 |
| BUG-34 | `JoyReadViewModel.kt` L259–262、L1453 | 新卡片 `nextReviewAt = 0`，全部立即到期，也没有每日新卡上限（服务端默认每天 20 张） | 新卡每日上限可设置，默认 20；超出部分顺延到后面几天 |
| BUG-35 | `ReviewScreen.kt` L287、L475–479 | 评分后卡片要等数据库回流才从 `dueCards` 里消失，这段时间再点一次会给同一张卡再评一次（需真机确认） | 点击后立即在界面上移除当前卡；ViewModel 按卡片 ID 去重 |
| BUG-36 | `QuoteCardGenerator.kt` L127–148、L179 | 金句最多 260 字，按 40 号字排约 13 行，高度超过底部书名所在位置；没有限制行数，也没有根据剩余空间缩小字号 | 按可用高度自动缩小字号，仍放不下就截断并加省略号；画布高度可随内容增加 |
| BUG-37 | `ProfileStatsScreen.kt` L264 `remember { LocalDate.now() }` | “今天”只在首次进入时计算一次，跨过零点后不更新 | 监听系统日期变化广播（`ACTION_DATE_CHANGED`），或在 `onResume` 时重新计算 |
| BUG-38 | `JoyReadWidget.kt` L23–60；`JoyReadViewModel.kt` L832–840 | 删除书籍时不更新小组件；点击后 `openBookById` 找不到书就直接返回，没有任何提示；空状态文案和实际情况不符 | 删除书籍时重置小组件；找不到书时打开书架并提示；空状态改为“导入第一本书” |
| BUG-39 | `JoyReadViewModel.kt` L1649–1675 | 先写本地再调用服务端，服务端失败时异常被吞掉，帖子只存在本机 | 发帖进入同步队列，失败自动重试；帖子显示“发送中 / 发送失败 [重试]” |
| BUG-40 | `JoyReadViewModel.kt` L393、L427；服务端 `AuthService.java` L322–324 | 前端只要求至少 6 位；服务端要求 8–32 位并同时包含字母和数字 | 前端按服务端规则实时校验，并在输入框下方提示规则 |
| BUG-41 | `JoyReadViewModel.kt` L1295–1330；`NetworkModule.kt` L62 | `resp.body?.string()` 读完整个响应才开始逐段显示，“流式”是假的；读取超时 30 秒，接入真实大模型后长回答会被中断 | 逐行读取 `body.source()`；AI 请求单独使用更长的超时时间 |
| BUG-42 | `LocalBookImportParser.kt` L226–236 | 每个条目先 `readBytes()` 整个读进内存，再检查累计大小，单个超大条目在检查之前就可能内存溢出 | 边读边计数，超过上限立即停止（与 4.3 的流式导入一起改） |
| BUG-43 | `ClubScreen.kt` L117、L276–279；`JoyReadViewModel.kt` L1647 | 解锁条件是“章节够了”或“百分比够了”，满足任意一个即解锁。百分比在不同设备上算法不同（见 BUG-04），可能提前解锁 | 只按章节判断；百分比仅用于显示 |

### 3.4 统一错误处理（一次解决一类体验问题）

BUG-01、25、27、31、39 本质上是同一个问题：**网络和服务端的错误没有被分类处理**。逐个修复容易漏，建议建立统一机制：

**1）令牌自动刷新**

```kotlin
class TokenAuthenticator @Inject constructor(
    private val tokenStore: TokenStore,
    private val refreshApi: Lazy<AuthRefreshApi>      // 单独的 Retrofit 实例，不带本 Authenticator
) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.url.encodedPath.endsWith("/auth/refresh")) return null
        if (responseCount(response) >= 2) return null  // 避免死循环
        synchronized(this) {
            val newToken = tokenStore.refreshBlocking { rt -> refreshApi.get().refresh(rt) }
                ?: run { tokenStore.markExpired(); return null }   // 通知界面“登录已过期”
            return response.request.newBuilder().header("Authorization", "Bearer $newToken").build()
        }
    }
}
```

**2）统一结果类型**：所有接口调用包一层 `safeApiCall`，返回 `ApiResult.Success / BizError(code, message) / AuthExpired / NetworkError`，ViewModel 只针对这四种情况处理。

**3）错误码对应用户提示**

| 情况 | 服务端错误码 | 提示文案 | 操作按钮 |
| --- | --- | --- | --- |
| 网络不可用 | — | 现在没有网络，改动已保存在本机，联网后自动同步 | — |
| 服务器无响应 | 5xx / 超时 | 服务器暂时没有响应，稍后会自动重试 | 重试 |
| 邮箱或密码错误 | 40104 | 邮箱或密码不正确 | 忘记密码 |
| 账号已锁定 | 40103 | 密码错误次数过多，请 15 分钟后再试 | — |
| 邮箱已注册 | 40902 | 这个邮箱已经注册过了 | 去登录 |
| 登录过期 | 40101 / 40102 | 登录已过期，请重新登录（本机数据不受影响） | 重新登录 |
| AI 次数用完 | 40305 | 今天的 AI 提问次数用完了，明天 0 点恢复；“本章精要”仍可使用 | 查看本章精要 |
| AI 服务故障 | 50301 | AI 暂时不可用，本次不扣次数 | 重试 |

**4）错误展示**：统一走 5.2 U4 的 Snackbar 三级反馈，不再使用 Toast。

## 4. 优化方案

### 4.1 数据安全（H1、H2、M4）

**补齐 Room 迁移，去掉破坏性回退**

```kotlin
@Database(entities = [...], version = 3, exportSchema = true)
abstract class JoyReadDatabase : RoomDatabase() { ... }

// DatabaseModule.kt
Room.databaseBuilder(context, JoyReadDatabase::class.java, "joyread.db")
    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
    // 删除 .fallbackToDestructiveMigration()
    .build()
```

- 把 2→3 的变更补成 `MIGRATION_2_3`；以后每次改表都必须带迁移；
- 开启 `exportSchema`，把 `app/schemas/` 提交到仓库，用 `MigrationTestHelper` 写迁移测试；
- 实在要保留兜底，只用 `fallbackToDestructiveMigrationOnDowngrade()`（仅降级时清库）。

**Worker 不再携带令牌**

```kotlin
override suspend fun doWork(): Result {
    val token = prefs.accessToken ?: return Result.retry()   // 每次执行时读最新令牌
    return try {
        repository.flushPendingQueue(token)
        repository.pullRemoteDelta(token, prefs.userId)
        Result.success()
    } catch (e: HttpException) {
        if (e.code() == 401) { authRepository.refreshOrLogout(); Result.retry() }
        else if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
    } catch (e: IOException) {
        Result.retry()                                       // 网络问题不计入失败
    }
}
```

- `inputData` 里只留 `userId` 或干脆不传；
- 额外注册一个周期任务（如每 6 小时、需联网），兜底处理遗留队列。

**令牌加密存储**
用 Android Keystore 生成 AES 密钥，加密后再写入 DataStore；或者使用 `EncryptedSharedPreferences`（注意该库已停止新功能开发，选型时评估）。同时把令牌读写收敛到一个 `TokenStore` 类里。

### 4.2 阅读器稳定性（H3、L4）

**先加诊断，再定根因**
在 WebView 上补齐以下回调，把结果写进本地诊断日志（可在"关于"页导出，不接第三方 SDK）：

| 回调 | 记录内容 |
| --- | --- |
| `WebChromeClient.onConsoleMessage` | 渲染器 JS 报错和日志 |
| `WebViewClient.onReceivedError` / `onReceivedHttpError` | 资源加载失败 |
| `WebViewClient.onRenderProcessGone` | 渲染进程崩溃（返回 `true` 并重建 WebView，避免整个应用崩溃） |
| 看门狗降级时 | WebView 版本（`WebView.getCurrentWebViewPackage()`）、机型、系统版本、章节数、HTML 长度 |

收集几份降级日志，基本就能分清是 WebView 版本问题、注入时机问题，还是章节数据为空。

**收紧 WebView 配置**
- 用 `WebViewAssetLoader` 通过 `https://appassets.androidplatform.net/assets/...` 加载渲染器，然后设置 `allowFileAccess = false`；
- `shouldOverrideUrlLoading` 拦截所有外部跳转，JS Bridge 只在本地页面里生效；
- Release 版关闭 `setWebContentsDebuggingEnabled`。

**兜底体验**
原生兜底改用 `LazyColumn` 分段渲染，支持字号和主题，并补上基于段落序号的进度定位，降级时阅读体验不至于断崖式下降。

### 4.3 内存与导入（H4）

- 导入时先用流把文件复制到 `cacheDir` 临时文件，复制过程中计数，超过 100 MB 立即中止；
- EPUB 用 `java.util.zip.ZipFile` 按需读取条目（随机访问，不必整包解压），解压总量仍限制 60 MB；
- PDF 用 `PdfRenderer` 直接打开临时文件的 `ParcelFileDescriptor`，逐页渲染、及时 `close()`；
- 导入放进 WorkManager 前台任务，带进度通知，避免用户切走后 ViewModel 被回收导致导入中断。

### 4.4 界面性能与架构（M1、M2、M3）

**按功能拆分 ViewModel**

| 新 ViewModel | 负责内容 | 对应界面 |
| --- | --- | --- |
| `BookshelfViewModel` | 书架、回收站、导入、剪藏 | `BookshelfScreen` |
| `ReaderViewModel` | 章节、进度、批注、书签、AI 伴读、TTS | `ReaderScreen` |
| `ReviewViewModel` | 闪卡、复习队列、知识图谱 | `ReviewScreen` |
| `ClubViewModel` | 共读小组、帖子 | `ClubScreen` |
| `ProfileViewModel` | 统计、徽章、目标、设备、导出 | `ProfileStatsScreen` |
| `SessionViewModel` | 登录、隐私授权、同步状态（全局轻量） | `MainActivity` |

同时把 ViewModel 里直接操作 DAO 的逻辑下沉到 Repository（`BookRepository`、`AnnotationRepository` 等），ViewModel 只负责组装界面状态。

**减少无效重组**
- 统一改用 `collectAsStateWithLifecycle()`；
- 各界面只订阅自己需要的 Flow，配合 `distinctUntilChanged()`；
- 列表字段改用 `kotlinx.collections.immutable` 的 `ImmutableList`，或给 UI 模型加 `@Immutable`，让 Compose 能跳过未变化的子树；
- 打开 Compose Compiler Metrics，检查不稳定参数。

**拆分 `ReaderScreen.kt`**
建议按"容器 + 子组件"拆成：`ReaderContainer`（状态持有）、`ReaderWebView`、`NativeChapterFallback`、`ReaderToolbar`、`AnnotationSheet`、`AiCompanionSheet`、`InBookSearchSheet`、`ReaderSettingsSheet`。每个子组件只接收数据和回调，可以单独写 `@Preview` 和测试。

### 4.5 包体与启动（L1、L2）

**开启 R8**

```kotlin
release {
    isMinifyEnabled = true
    isShrinkResources = true
    proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
}
```

现有 `proguard-rules.pro` 已经保护了 JS Bridge、Retrofit 接口和 `data.remote` / `data.local` 包。开启后还要检查：
- Gson 用到 `TypeToken` 泛型的地方，补 `-keep class com.google.gson.reflect.TypeToken { *; }` 和对应子类规则；
- `ui` 包里被 Gson 序列化的类（如导出用的数据类），要么移到 `data` 包，要么加 keep；
- 跑一遍完整冒烟测试（登录、导入、阅读、同步、导出）后再发布。

**启动优化**
- 接入 `androidx.core:core-splashscreen`，主题改为 `Theme.SplashScreen`，消除白屏闪烁；
- 新建 `baselineprofile` 模块，用 Macrobenchmark 录制"冷启动 → 打开书架 → 进入阅读器"路径，生成 Baseline Profile 并随包发布；
- 冷启动阶段避免同步 I/O（如 `ColdStartSeedData` 的首装数据写入要确认在后台线程）。

### 4.6 测试与 CI（M5、L3）

- CI 去掉单元测试步骤的 `continue-on-error: true`；
- 新增测试：
  - Room 迁移测试（`MigrationTestHelper`，覆盖 1→2→3）；
  - `OfflineFirstRepository` 的断网入队、恢复补传、401 重试；
  - ViewModel 状态测试（`kotlinx-coroutines-test` + Turbine）；
  - 阅读器 WebView 仪器测试：注入章节后检查 `rendererReady` 回调和正文非空；
- SM-2 抽出一组共享测试向量（输入：EF、间隔、次数、评分；输出：新 EF、新间隔），Android 和服务端用同一份 JSON 跑测试，保证算法一致；
- 可选：CI 增加 `lint` 和 `detekt` 检查。

## 5. 用户体验增强

技术优化解决的是“不出错、不卡”，这一节解决的是“好不好用”。以下问题同样来自静态代码审查，标注“需真机确认”的条目要先在设备上复现。

### 5.1 现状扫描

| 检查项 | 代码中的情况 | 说明 |
| --- | --- | --- |
| 系统返回键处理（`BackHandler`） | 0 处 | 阅读器、弹层都靠状态切换显示，没有接管返回键 |
| 可跨旋转保存的状态（`rememberSaveable`） | 0 处；普通 `remember { mutableStateOf }` 59 处 | 旋转屏幕或进程被回收后，输入内容会丢 |
| 提示方式 | `showToast` / `Toast` 61 处，`Snackbar` 0 处 | 错误提示无法带“重试”等操作 |
| 音频焦点 | TTS 和白噪音均未申请 | 来电或播放音乐时可能叠在一起响 |
| 媒体会话（`MediaSession`） | 无 | 锁屏、耳机、蓝牙按键无法控制听书 |
| 无障碍语义（`semantics`） | 0 处；`contentDescription` 30 处 | 进度、评分、闪卡翻转等对读屏不友好 |
| 小尺寸可点击元素 | `.size(10–39.dp)` 29 处 | 部分可能小于 48dp 触控标准，需逐个核查 |
| 硬编码颜色 | `Color(0x...)` 132 处 | 深色模式下对比度难统一 |
| 界面文案 | 中文字面量约 630 处，`stringResource` 0 处 | 文案修改和多语言都不方便 |
| 沉浸阅读 | 无隐藏系统栏、无屏幕常亮、无应用内亮度 | 音量键有响应，但跳的是整章（见 BUG-12） |
| 触感反馈 | 0 处 | 划线、评分等关键操作没有手感 |
| 大屏适配（`WindowSizeClass`） | 无 | 平板、折叠屏、横屏只是拉伸 |
| 已有的好设计 | 5 秒撤销、回收站、柔光滤镜、听书定时停止、桌面小组件 | 保留并延续这套交互 |

### 5.2 问题与方案

#### 🔴 U1. 返回键很可能直接退出应用（需真机确认）

`MainActivity` 通过 `state.activeBook != null` 决定显示阅读器，各种面板也是状态开关，代码里没有任何返回键处理。在阅读器或面板里按系统返回键，大概率会直接关闭 Activity，而不是回到书架或关掉面板。

**方案**：按“最上层先关”的顺序逐层接管返回键：

```kotlin
// ReaderScreen 内：先关面板，再退出阅读器
BackHandler(enabled = showAnnotationSheet || showAiSheet || showSearch || showSettings) {
    closeTopSheet()
}
BackHandler(enabled = !anySheetOpen) {
    onCloseReader()          // 回到书架，并触发一次进度保存
}
```

- 书架在搜索或筛选状态时，返回先清空搜索；
- 在 `AndroidManifest.xml` 的 `<application>` 上开启 `android:enableOnBackInvokedCallback="true"`，支持 Android 14+ 的预测性返回动画；
- 后续 B1 拆分 ViewModel 时，可以顺势引入 Navigation Compose，把“书架 / 阅读器 / 复习 / 共读 / 我的”变成真正的路由，返回栈自然正确。

#### 🔴 U2. 旋转屏幕或切到后台后，输入内容丢失

清单里没有声明 `configChanges`，旋转屏幕会重建 Activity。ViewModel 能存活，但 59 处 `remember` 状态会被重置：写到一半的批注（`noteInput`）、书内搜索词（`keyword`）、AI 提问、选中的高亮颜色都会消失。进程被系统回收后，连当前打开的书都会丢。

**方案**：
- 用户输入类状态改用 `rememberSaveable`；
- 当前打开的书、当前标签页存进 ViewModel 的 `SavedStateHandle`，进程恢复后自动回到原来的位置；
- 批注编辑框加草稿：输入停顿 1 秒自动存到本地，下次打开同一处划线时恢复。

```kotlin
var noteInput by rememberSaveable { mutableStateOf("") }
var keyword by rememberSaveable { mutableStateOf("") }
```

#### 🔴 U3. 听书和白噪音不让路，也没法在锁屏或耳机上控制

`TtsReaderService` 和 `AmbienceAudioEngine` 都没有申请音频焦点，来电、导航语音或其他播放器响起时不会暂停；也没有 `MediaSession`，锁屏、通知栏、耳机线控和蓝牙按键都控制不了听书。

**方案**：
- 播放前申请 `AUDIOFOCUS_GAIN`：短暂失去焦点（如导航播报）时降低音量，失去焦点时暂停，焦点恢复后继续；
- 监听 `ACTION_AUDIO_BECOMING_NOISY`，拔耳机或蓝牙断开时立即暂停；
- 接入 Media3 的 `MediaSessionService`，在通知栏和锁屏显示书名、章节，提供播放 / 暂停 / 上一段 / 下一段；
- 定时停止已有（`setSleepTimerMinutes`），补充“播完本章停止”选项，并在通知栏显示剩余时间；
- 先修复 BUG-05、14、15，否则以上改进都建立在“经常没声音”的基础上。

#### 🟠 U4. 提示方式单一，出错时用户不知道怎么办

全部提示都是 Toast，显示几秒就消失，不能带操作，也分不清是成功提示还是错误。

**方案**：建立三级反馈：

| 场景 | 方式 | 示例 |
| --- | --- | --- |
| 轻量成功 | Snackbar（可选触感反馈） | “已添加书签” |
| 可恢复的错误 | Snackbar + 操作按钮 | “同步失败，网络不可用　[重试]” |
| 需要用户决定 | 对话框或底部面板 | “该书有 3 条批注在两台设备上冲突　[查看]” |

- 错误文案要说清楚原因和下一步，例如把“请求失败”改成“服务器暂时连不上，你的进度已存在本机，联网后会自动同步”；
- 现有的 5 秒撤销横幅统一并入 Snackbar 的“撤销”操作。

#### 🟠 U5. 阅读不够沉浸

阅读时系统栏一直显示，屏幕会按系统设置自动熄灭，亮度只能去系统里调。

**方案**：
- **沉浸模式**：进入阅读器后用 `WindowInsetsControllerCompat` 隐藏状态栏和导航栏，轻点屏幕中央时显示工具栏和系统栏；
- **屏幕常亮**：阅读时设置 `keepScreenOn`，但超过 10 分钟没有翻页就恢复系统休眠，避免忘了关屏耗电；
- **应用内亮度**：阅读设置里加亮度滑杆，只调本窗口的 `screenBrightness`，不改系统设置，可以和现有的柔光滤镜放在一起；
- **点击翻页区域**：左 1/3 上一页、右 1/3 下一页、中间呼出菜单，支持左手模式（左右对调）；
- **横屏和翻页样式**：提供“上下滚动 / 左右翻页”两种模式；横屏时正文限制最大行宽，避免一行太长。

#### 🟠 U6. 加载与空状态

导入大文件、AI 回答、首次同步时只有转圈，用户不知道还要等多久。

**方案**：
- **导入**：配合 A4 改成后台任务以后，通知栏和书架卡片上显示百分比进度，完成后提示“《书名》已加入书架　[开始阅读]”；
- **AI 伴读**：答案按字逐步显示（打字机效果），先显示“正在查找第 X 章原文…”，引用的章节做成可点击的链接，点了直接跳到原文；
- **书架和复习列表**：首屏用骨架屏代替转圈；
- **空状态都给出下一步**：书架为空时显示“导入本地书 / 剪藏网页 / 添加公版试读书”三个入口；今日复习完成时显示“明天还有 N 张”，并给出打卡反馈。

#### 🟠 U7. 无障碍

目前没有使用 `semantics`，部分图标按钮尺寸偏小，颜色大量硬编码。

**方案**：
- 所有可点击元素保证至少 48dp 触控区域（可以用 `Modifier.minimumInteractiveComponentSize()`），先核查那 29 处小尺寸；
- 进度条、星级评分、闪卡正反面、番茄钟补充语义，例如“阅读进度 42%”“评分：4 星”“答案已显示”；
- 系统字号调到最大（200%）时，书架卡片、按钮文字不被截断；
- 颜色统一走 `MaterialTheme.colorScheme` 和现有 `JoyReadPalette` 令牌，浅色和深色下正文对比度都不低于 4.5:1；
- 用 TalkBack 走一遍核心流程，再用 Accessibility Scanner 扫描每个界面。

#### 🟠 U8. 深色模式与大屏

应用主题目前只跟随系统，阅读器主题和应用主题是两套；平板和折叠屏没有专门布局。

**方案**：
- “我的”页面增加外观设置：跟随系统 / 浅色 / 深色；进入阅读器时，如果用户没有单独设置，阅读主题自动跟随应用深浅色；
- 引入 `WindowSizeClass`：宽屏时底部导航改为侧边 `NavigationRail`，书架改为网格；阅读器在横屏大屏上可选双栏，复习页左边卡片、右边原文批注。

#### 🟡 U9. 细节打磨

- **触感反馈**：划线完成、闪卡评分、撤销、番茄钟结束时加轻微震动（`LocalHapticFeedback`），设置里可以关闭；
- **复习体验**：闪卡翻转动画；左右滑动快速评分（左滑“忘记”、右滑“记得”）；每天固定时间提醒“今天有 N 张卡片待复习”（WorkManager 定时 + 通知，时间可设置）；从卡片一键跳回原书划线位置；
- **桌面入口**：阅读进度变化后主动刷新小组件，并显示今日阅读目标；增加应用快捷方式（长按图标）：继续阅读、今日复习、导入书籍；
- **同步可见**：顶部或“我的”页面显示“N 条待同步”和最近一次同步时间；书架支持下拉刷新触发同步；服务端已支持查看和恢复批注冲突副本，客户端补上入口；
- **通知权限时机**：`POST_NOTIFICATIONS` 改为在用户第一次开启听书或复习提醒时再申请，并先说明用途；
- **文案资源化**：把界面文字逐步移到 `strings.xml`，便于统一修改、复数处理，以后也能做多语言。可以随 B 组的界面拆分一起做，不单独排期。

### 5.3 按用户旅程的体验优化

5.2 是逐项排查出来的“毛病”，这一节换个角度：沿着一个读者从装上应用到养成习惯的路径，看每一步卡在哪里。

```
首次打开 → 进入书架 → 导入/剪藏 → 阅读 → 划线/问 AI → 做卡片/复习 → 共读交流 → 看统计、坚持打卡
```

#### J1. 首次打开：先让人读起来

**现状**：打开应用先弹隐私协议，按钮是“不同意并退出 / 同意并开启阅读”；同意后出现登录注册页，可以选离线游客模式；全新安装时书架为空，公版试读书需要用户自己点按钮添加。

**问题**：
- 新用户还没看到任何内容，就要连过两道门（协议 → 账号），流失风险高；
- 书架空着，用户不知道这个应用能做什么，“3 分钟上手”的设计意图没体现出来。

**方案**：
- **账号后置**：同意协议后直接进书架，用横幅提示“登录后可多端同步”，在第一次需要云端能力时（同步、共读、AI 伴读）再引导登录。游客数据在登录后自动合并到账号；
- **首屏就有书**：书架为空时把两本公版试读书显示成“推荐卡片”，点一下即加入并打开，不用先找入口；
- **一次性操作引导**：首次进入阅读器，用 3 步气泡提示“轻点中间呼出菜单 / 长按文字划线或问 AI / 左右轻点翻页”，可跳过，看过不再出现；
- **协议文案**：“不同意并退出”改为“不同意”，并说明不同意时可以继续使用的范围（如仅浏览说明页），避免一句话把用户挡在门外（具体口径需与隐私合规要求核对）。

#### J2. 导入与剪藏：知道结果，能找回来

**现状**：系统分享网页链接时，`ShareReceiverActivity` 弹一个 Toast“已提交悦读云网页剪藏”后立即关闭，链接先存进本地待处理队列。

**问题**：用户不知道剪藏有没有成功、什么时候能读；剪藏失败也收不到通知。

**方案**：
- 分享后弹出一个轻量底部面板：显示网页标题，提供“稍后读 / 立即打开”两个选项，并可选择放到哪个书架分组；
- 剪藏完成或失败都发一条通知，失败时说明原因（如“网页需要登录”“正文提取失败”）并提供“重试”；
- 书架顶部增加“待读”分组，集中显示剪藏的文章，读完自动归档；
- 导入支持一次多选文件，导入队列在通知栏显示“3/5 已完成”。

#### J3. 阅读：排版自由、位置随手可控

**现状**：支持多套阅读主题（含“古典羊皮”、OLED 纯黑）、字号、行距、柔光滤镜，有目录 / 书签 / 本书笔记三合一抽屉和书内搜索。代码中未发现字体切换和可拖动的全书进度条。

**方案**：
- **字体**：提供系统默认、宋体（衬线）、黑体三种，可选思源宋体等开源字体按需下载，不打进安装包；
- **排版细节**：段间距、页边距、首行缩进、两端对齐可调；提供“紧凑 / 标准 / 宽松”三档预设，进阶选项收在“更多”里，避免设置面板过长；
- **进度跳转**：工具栏加全书进度滑杆，拖动时实时显示“第 X 章 · 42%”，松手跳转；跳转后提供“返回刚才位置”的入口，防止误拖迷路；
- **剩余时间**：底部状态栏显示“本章还剩约 8 分钟 · 全书约 3 小时 20 分”（复用已有的个人读速估算），这一项对坚持读完很有帮助；
- **章节衔接**：读到章末时显示下一章标题和预计时长，而不是直接跳转。

#### J4. 划线与 AI：选中文字后的动作要快

**现状**：长按正文可以划线、记笔记或向 AI 提问；AI 抽屉支持“本章精要”等场景。阅读器里没有看到 AI 剩余次数的显示。

**方案**：
- **选中菜单**：选中文字后弹出一排快捷按钮：高亮（4 种颜色）、笔记、问 AI、做闪卡、复制、分享金句卡。常用的 2–3 个放前面，按使用频率自动排序；
- **AI 预设问题**：除了自由提问，提供“解释这段”“这个词是什么意思”“和前文有什么联系”等一键问题，降低提问门槛；
- **剩余次数可见**：AI 抽屉顶部显示“今日还可提问 N 次”，快用完时提前提示；配额用完时告诉用户明天几点恢复，同时提供“本章精要”这类有缓存、不消耗次数的功能；
- **答案可沉淀**：每条 AI 回答都有“存为笔记 / 做成闪卡”按钮，引用的章节可点击跳回原文。

#### J5. 复习：短、轻、有成就感

**现状**：复习页分“今日闪卡 / 笔记沉淀 / 知识星图”三个子页，闪卡需要点按钮翻转。

**方案**：
- **评分按钮说人话**：SM-2 的评分档位配上通俗文字和下次复习时间，如“忘了（1 分钟后）/ 模糊（1 天后）/ 记得（4 天后）/ 很熟（10 天后）”，用户才知道按哪个；
- **控制每天的量**：开始复习前显示“今天 12 张，约 3 分钟”；新卡太多时可以分批，避免一打开就是几十张劝退；
- **完成小结**：复习结束显示本次记住几张、连续复习天数，以及明天待复习数量；
- **知识星图**：节点点击后显示相关划线，支持按书、按标签筛选，节点多时自动聚合，避免一屏全是线。

#### J6. 共读：安心不被剧透，愿意说话

**现状**：共读圈按用户真实进度折叠超前章节的想法，并标注“读至第 X 章自动解锁”，这是很好的设计。代码中未看到点赞、回复和新动态提醒。

**方案**：
- **邀请更顺手**：邀请码旁边加“复制”和“分享给好友”按钮，分享出去的是一段带书名和邀请码的文字；
- **剧透提示更友好**：被折叠的想法显示“还差 2 章解锁”，并提供“我不怕剧透，现在看”的二次确认；
- **互动**：支持点赞和回复（回复同样遵守剧透规则）；有人回复我、或我读到某章解锁了新想法时，发一条可关闭的通知；
- **从书里进入**：阅读到某章时，工具栏显示“本章有 5 条书友想法”，点击直接看该章讨论，不用切到共读页。

#### J7. 统计与激励：鼓励而不是施压

**现状**：“我的”页有今日目标进度、连续达标天数、7 日柱状图、28 天热力图、6 枚成就徽章和连胜保护卡。

**方案**：
- **断签不惩罚**：漏掉一天时，先提示“你还有 N 张保护卡，已自动帮你保住连续天数”，而不是直接清零；保护卡的规则在页面上写清楚；
- **目标可调**：首次使用时让用户选每天 10 / 20 / 30 分钟，系统根据实际情况在一周后建议调整，避免目标太高导致放弃；
- **徽章有预期**：未解锁的徽章显示获得条件和当前进度（如“连续阅读 7 天：已完成 4/7”）；
- **阶段回顾**：每周日生成一张周报卡片（读了多少、划了多少、复习了多少），每年生成年度阅读报告，都可以一键分享；
- **提醒克制**：所有提醒默认只开一个（每日阅读或复习，二选一），并且可以设置免打扰时段。

### 5.4 设计规范（让以上改动风格一致）

体验改动分散在各个界面，如果没有统一规范，改完会更乱。建议先沉淀一套轻量的组件和规则，再逐个界面替换：

| 类别 | 规范 |
| --- | --- |
| 颜色 | 所有颜色从 `JoyReadPalette` → `MaterialTheme.colorScheme` 取用，界面代码里不再直接写 `Color(0x...)`；浅色、深色各一套 |
| 字号 | 统一使用 `MaterialTheme.typography` 的层级，不直接写 `xx.sp`（正文阅读区除外，由阅读设置控制） |
| 间距 | 采用 4dp 栅格：4 / 8 / 12 / 16 / 24 / 32 |
| 触控 | 可点击区域至少 48dp；相邻按钮间距至少 8dp |
| 圆角与阴影 | 卡片 16dp、按钮 12dp、底部面板 24dp；阴影只用 2 个层级 |
| 动效 | 进出场 200–300ms；遵守系统“移除动画”设置 |
| 反馈组件 | `JrSnackbar`（成功 / 错误 / 撤销）、`JrEmptyState`（图标 + 一句话 + 主操作）、`JrSkeleton`（骨架屏）、`JrConfirmSheet`（危险操作二次确认） |
| 文案 | 口语、简短、先说结果再说原因；错误文案必须包含“下一步可以做什么”；全部放进 `strings.xml` |

建议把这些组件放在 `ui/components/` 下，并为每个组件写 `@Preview`（浅色、深色、大字号三种）。

### 5.5 体验度量与反馈闭环

体验改得好不好，要靠数据和用户反馈判断。在不接入第三方统计 SDK 的前提下：

- **本地埋点**：只记录匿名的关键事件（打开书、划线、问 AI、完成复习、触发白屏降级），存在本机；用户在设置中同意后，才随同步批量上报到自己的服务端；
- **关键指标**：

| 指标 | 定义 | 说明 |
| --- | --- | --- |
| 首次阅读转化率 | 装后 24 小时内打开过至少一本书的用户占比 | 衡量 J1 首次体验 |
| 首读耗时 | 从首次启动到第一次进入阅读器的时间 | 目标 1 分钟以内 |
| 次日 / 7 日留存 | 第 2 天、第 7 天仍打开应用的用户占比 | 衡量整体体验 |
| 复习完成率 | 当日开始复习且全部完成的比例 | 衡量 J5 |
| AI 回答沉淀率 | AI 回答被存为笔记或闪卡的比例 | 衡量 AI 是否真有用 |

- **应用内反馈**：“我的”页增加“意见反馈”，可附带截图和最近的诊断日志（用户确认后才附带）；在完成一本书、连续阅读 7 天等积极时刻，再弹出一次应用评分邀请，同一用户 90 天内最多一次；
- **可用性测试**：每个大版本前找 3–5 位同学，按“首次打开 → 读一章 → 划线并做卡片 → 复习”的任务走一遍，记录卡住的地方。课程项目的验收和答辩也可以直接用这份记录。

### 5.6 体验验收清单

每次发版前在真机上走一遍：

- [ ] 阅读器内按返回：先关面板，再回书架，不会直接退出应用
- [ ] 写批注时旋转屏幕，内容还在；切到后台 30 分钟再回来，仍停在原书原位置
- [ ] 听书时来电自动暂停，挂断后继续；拔耳机立即暂停；锁屏可以暂停和切段
- [ ] 断网时操作有明确提示和“重试”，恢复联网后自动同步
- [ ] 阅读时系统栏隐藏，屏幕不熄灭；10 分钟不翻页后恢复正常休眠
- [ ] 开启 TalkBack 能完成“打开书 → 划线 → 做卡片 → 复习”
- [ ] 系统字号最大时，主要界面文字不被截断
- [ ] 深色模式下所有界面文字清晰可读
- [ ] 新安装后不登录，1 分钟内能打开一本书开始阅读
- [ ] 系统分享一个网页链接，能看到剪藏结果；失败时收到原因和“重试”
- [ ] 阅读器能拖动进度跳转，并能一键返回原位置；底部显示剩余阅读时间
- [ ] AI 抽屉显示今日剩余次数；配额用完时有明确说明
- [ ] 复习评分按钮显示下次复习时间；复习结束有小结
- [ ] 共读圈被折叠的想法显示还差几章解锁
- [ ] 漏签一天时，保护卡生效并有清楚说明

**Bug 回归（每次发版必测）**
- [ ] 关掉服务器 30 分钟期间编辑批注、翻页，恢复后全部同步成功，没有被静默丢弃（BUG-01）
- [ ] 同一条批注连续编辑 3 次，服务端没有新增冲突副本（BUG-02）
- [ ] 手机上删除批注，Web 端刷新后也消失（BUG-03）
- [ ] 打开一篇剪藏文章，进度不是 100%，也没有被标为“已读完”（BUG-04）
- [ ] 一章超过 5000 字的书，听书能正常播放，并自动续读下一章（BUG-05）
- [ ] 用番茄钟读 25 分钟，今日阅读时长增加约 25 分钟而不是 50 分钟（BUG-06）
- [ ] 阅读中同时完成复习，当日时长和复习数都没有少算（BUG-07）
- [ ] 5 秒内连续删除两本书，两本在服务端都进入回收站（BUG-08）
- [ ] 应用在后台时分享网页，回到应用能立即看到剪藏（BUG-10）
- [ ] 按音量键翻的是一页；听书时音量键能调音量（BUG-12）
- [ ] 低端机冷启动后打开 EPUB，最终显示正常排版而不是一直停在纯文本（BUG-13）
- [ ] 听书时旋转屏幕，朗读不中断（BUG-14）
- [ ] 登录后等待超过 2 小时（或把服务端令牌有效期调短测试），同步和 AI 仍正常（BUG-25）
- [ ] 手机导入一本书并阅读，Web 端能看到这本书的进度和划线（BUG-26）
- [ ] 输错密码时提示“邮箱或密码不正确”，而不是“无法连接服务器”（BUG-27）
- [ ] A 账号退出后 B 账号登录，B 的云端数据里没有 A 的笔记（BUG-28）
- [ ] 导入一本 500 章的 TXT，最后一章可以打开（BUG-29）
- [ ] AI 次数用完时显示剩余次数说明，不再出现冒充的 AI 回答（BUG-31）
- [ ] 带插图的 EPUB 能看到插图（BUG-32）

## 6. 实施计划

| 阶段 | 内容 | 对应问题 | 预估 | 完成标准 |
| --- | --- | --- | --- | --- |
| F1 | 修复高优先级 Bug：同步放弃、批注版本、删除同步、进度计算、听书分段、时长重复与并发丢失 | BUG-01～07 | 2–2.5 天 | 每个 Bug 有对应单元测试；5.6 清单“Bug 回归”前 7 项通过 |
| F2 | 修复中优先级 Bug：撤销提交、级联删除、剪藏、小组件、音量键、看门狗、听书中断与串章、复习刷新 | BUG-08～16 | 2.5–3 天 | 5.6 清单“Bug 回归”对应项通过 |
| F3 | 修复低优先级 Bug：PDF 渲染、高亮匹配、同步字段、提示队列、闪卡 ID、进度去抖、后台计时、转义 | BUG-17～24 | 1.5–2 天 | 离线翻 300 页后同步队列中该书进度只有 1 条 |
| F4 | 第二轮高优先级：令牌自动刷新、本地与云端书 ID 对应、登录错误解析、退出与换账号的数据隔离；统一错误处理（3.4） | BUG-25～28 | 2.5–3 天 | 登录 2 小时后云端功能仍正常；导入的书能在 Web 端看到进度 |
| F5 | 第二轮其余 Bug：长篇截断、复习同步、AI 降级标注、EPUB 图片、导入清理、新卡上限、金句卡排版等 | BUG-29～43 | 3–3.5 天 | 5.6 清单“Bug 回归”对应项通过 |
| A1 | Room 迁移补齐、去掉破坏性回退、开启 schema 导出 + 迁移测试 | H1 | 1 天 | 1→3 迁移测试通过；旧版本覆盖安装数据保留 |
| A2 | SyncWorker 改读最新令牌、401 刷新、周期兜底任务；令牌加密存储 | H2、M4 | 1 天 | 断网超过 2 小时后恢复联网，队列自动补传成功 |
| A3 | WebView 诊断日志、`onRenderProcessGone`、`WebViewAssetLoader` | H3、L4 | 1 天 | 降级时能导出含 WebView 版本和错误信息的日志 |
| A4 | 流式导入、`ZipFile` 按需解压、导入改 WorkManager | H4 | 1 天 | 100 MB 文件在 3 GB 内存机型上导入不 OOM |
| B1 | 拆分 ViewModel + Repository 下沉 + `collectAsStateWithLifecycle` | M1 | 2–3 天 | 阅读时心跳写库不再触发书架等界面重组 |
| B2 | 拆分 `ReaderScreen`，兜底改 `LazyColumn` | M2、M3 | 1.5 天 | 单文件不超过 600 行；长章节滚动不掉帧 |
| C1 | 开启 R8 + 资源压缩，补 keep 规则，冒烟测试 | L1 | 0.5–1 天 | Release 包体下降，核心流程全部可用 |
| C2 | SplashScreen + Baseline Profile | L2 | 1 天 | 冷启动时间较基线下降 |
| C3 | CI 把关 + 新增测试 + SM-2 共享测试向量 | M5、L3 | 1.5 天 | 测试失败时 CI 阻止出包 |
| D1 | 返回键逐层处理、`rememberSaveable` + `SavedStateHandle`、批注草稿 | U1、U2 | 1 天 | 5.3 清单前两项通过 |
| D2 | 音频焦点、拔耳机暂停、Media3 媒体会话、定时停止 | U3 | 1.5 天 | 5.3 清单第三项通过 |
| D3 | Snackbar 三级反馈、错误文案、导入进度、AI 逐字显示、骨架屏与空状态 | U4、U6 | 1.5–2 天 | Toast 只保留在少数轻提示场景 |
| D4 | 沉浸模式、屏幕常亮、应用内亮度、点击翻页区域、翻页模式 | U5 | 1.5 天 | 5.3 清单第五项通过 |
| D5 | 无障碍（触控区域、语义、对比度）、外观设置、大屏布局 | U7、U8 | 2 天 | TalkBack 核心流程走通；Accessibility Scanner 无高危项 |
| D6 | 触感反馈、复习手势与提醒、小组件刷新、快捷方式、同步状态展示 | U9 | 1.5 天 | 各项功能可用，并可在设置中关闭提醒和震动 |
| D7 | 设计规范与通用组件（5.4）；首次体验与剪藏反馈（J1、J2） | 5.4、J1、J2 | 2 天 | 通用组件有浅色、深色、大字号三种预览；新用户 1 分钟内开始阅读 |
| D8 | 阅读排版与进度跳转、选中菜单与 AI 体验（J3、J4） | J3、J4 | 2–2.5 天 | 5.6 清单对应项通过 |
| D9 | 复习、共读、统计激励优化（J5–J7） | J5–J7 | 2–2.5 天 | 5.6 清单对应项通过 |
| D10 | 本地埋点、关键指标、应用内反馈与评分邀请（5.5） | 5.5 | 1 天 | 能在服务端看到匿名指标汇总；反馈可附诊断日志 |

Bug 修复（F 组）约 **11.5–14 个工作日**，技术优化（A–C 组）约 **10–12 个工作日**，体验增强（D 组）约 **16–18 个工作日**，总计约 **38–44 个工作日**。F4 里的令牌刷新和统一错误处理是其他云端修复的基础，建议和 F1 同时开始。BUG-42 可与 A4 一起做，BUG-26 的服务端校验可与持久化改造一起做。F1 应最先做并尽快发热修复版本：其中几项会让用户的数据“看起来同步了其实没有”。F3 的 BUG-20 可与 D3（Snackbar）一起做，BUG-22 可与 B1 一起做。D7 的设计规范和通用组件建议在 D3 之前做，后面的界面改动都基于它。A 组（数据安全和稳定性）建议最先做，并且在 B 组大重构之前完成。D1、D2 改动小、收益大，可以和 A 组一起发布；D3–D5 涉及较多界面，建议放在 B 组拆分之后做，避免在超大文件上反复改动。

## 7. 版本节奏建议

| 版本 | 内容 |
| --- | --- |
| v1.5.1 | F1 + F4：全部 11 个高优先级 Bug 热修复（BUG-01～07、25～28），以逻辑修复为主，尽快发布 |
| v1.6.0 | F2 + F5 中的 🟠 项 + A1–A4 + D1–D2：中优先级 Bug；数据安全、阅读器诊断、导入优化；返回键、状态保存、听书音频焦点（必须先发，修复潜在丢数据风险和最明显的体验问题） |
| v1.7.0 | F3 + F5 中的 🟡 项 + B1–B2 + D7 + D3：低优先级 Bug；架构拆分与界面性能；设计规范、首次体验、剪藏反馈；反馈方式、加载与空状态 |
| v1.8.0 | D4 + D8 + D5：沉浸阅读、排版与进度跳转、选中菜单与 AI；无障碍、深色模式与大屏 |
| v1.9.0 | D9 + D6 + D10：复习、共读、激励优化；细节打磨；体验度量与反馈 |
| v2.0.0 | C1–C3：R8、启动优化、测试与 CI，作为稳定版发布 |

每个版本发布前在至少 2 台不同厂商、不同系统版本的真机上覆盖安装测试。

## 8. 风险

| 风险 | 影响 | 应对 |
| --- | --- | --- |
| 补写的 `MIGRATION_2_3` 与线上实际 v3 结构不一致 | 迁移失败导致启动崩溃 | 从 v1.5.0 的 APK 导出真实库结构核对；迁移测试覆盖真实旧库 |
| 开启 R8 后 Gson / 反射类被裁剪 | 运行时解析失败 | 补 keep 规则；Release 包完整冒烟后再发 |
| ViewModel 拆分范围大 | 引入回归 | 先拆依赖最少的 `ProfileViewModel`，逐个界面迁移，每步可发布 |
| 白屏根因可能是特定 WebView 版本 | 无法彻底修复 | 保留原生兜底，并对问题版本主动降级 |
| 本机无 SDK，无法本地构建 | 验证周期长 | 已在 `.tooling/` 配置临时工具链（JDK 17 + SDK 35），可本地编译与单测；性能与真机行为仍依赖 CI 出包和真机验证 |
| 屏幕常亮、沉浸模式增加耗电或让用户找不到返回 | 体验反而变差 | 常亮加 10 分钟无操作超时；首次进入沉浸模式时提示“轻点中间呼出菜单” |
| 接入 Media3 改动 TTS 前台服务 | 听书功能回归 | 保留原服务作为过渡，逐项迁移并真机测试锁屏、蓝牙场景 |
| 体验改动多、风格不统一 | 界面前后不一致 | 先按 5.4 定统一组件，再逐个界面替换 |
| 账号后置后，游客数据与账号合并出错 | 登录后笔记重复或丢失 | 合并前备份本地数据；按批注 uuid 去重；先在测试账号上验证 |
| 埋点涉及隐私合规 | 审核或用户信任问题 | 默认关闭上报，只记录匿名事件；在隐私政策中写明，用户可随时关闭 |
| 体验需求持续膨胀 | 工期失控 | 每个版本只做表中列出的内容，新想法进入下一版本待办 |
| 修改进度算法（BUG-04）后，已有用户的进度百分比突然变化 | 用户以为进度丢了 | 升级时按新算法重算一次并保留原章节位置；在更新说明里写明 |
| 修复 BUG-01 后，历史上被“放弃”的同步记录一次性重新上传 | 服务端出现批量旧数据 | 重新上传前按时间戳合并同一实体的记录，只推送最新一份 |
| 修复 BUG-26 时，已用错误书 ID 写进服务端的历史进度和批注 | 服务端残留“孤儿”数据 | 提供一次性迁移：按用户和本地 ID 找到记录，改写为正确的云端书 ID，找不到的清理 |
| 修复 BUG-28 时，用户已经混在一起的数据 | 无法自动区分归属 | 无法精确还原；发布说明中提示共用设备的用户检查笔记，并提供按书删除的入口 |

## 9. 度量方法

落地前先测出基线，每个阶段结束后再测一次：

| 指标 | 工具 | 说明 |
| --- | --- | --- |
| 冷启动时间 | Macrobenchmark `StartupTimingMetric` | 中端机，冷启动 10 次取中位数 |
| 阅读器翻页 / 滚动帧率 | Macrobenchmark `FrameTimingMetric` | 长章节滚动 |
| 导入峰值内存 | Android Studio Profiler | 导入 100 MB EPUB / PDF |
| 重组次数 | Layout Inspector 重组计数 | 阅读 1 分钟内书架等非可见界面的重组次数 |
| 包体大小 | `apkanalyzer` | Release APK 与 dex 大小 |
| 白屏降级率 | 本地诊断日志 | 看门狗触发次数 / 打开书籍次数 |
| 无障碍问题数 | Accessibility Scanner | 每个主界面扫描一次，高危项清零 |
| 体验验收通过率 | 5.3 体验验收清单 | 每次发版前真机逐项勾选 |
| 任务完成步数 | 人工走查 | “导入一本书并开始阅读”“划线做卡片”所需点击次数 |

## 10. 实施进展

### 10.1 v1.5.1（已完成，2026-12-09）

按第 7 节的版本节奏，v1.5.1 的范围是 **F1 + F4**：11 个高优先级 Bug 全部落地。

| 编号 | 修复内容 | 主要改动位置 |
| --- | --- | --- |
| BUG-01 | 同步失败按类型区分：网络异常 / 401 不消耗重试次数，只有 4xx 业务错误才累计；超限标 `DEAD`，在“我的”页显示“有 N 条改动未能同步 [重试]”，不再静默丢弃 | `OfflineFirstRepository`、`SyncQueueDao`、`ProfileStatsScreen` |
| BUG-02 | 编辑批注时读出原实体再 `copy`，保留 `version`，不再每次编辑都生成冲突副本 | `JoyReadViewModel.saveAnnotation` |
| BUG-03 | 删除 / 恢复批注改为走仓库写入并入队；为避免“删完立刻杀进程”丢删除，选择立即入队、撤销时再补一条 `deleted=false` | `OfflineFirstRepository.softDeleteAnnotationOffline / restoreAnnotationOffline` |
| BUG-04 | 进度改为 `(章序号 - 1 + 章内比例) / 总章数`；渲染器按滚动位置回报章内比例，1% 变化阈值 + 600ms 节流；只有读到最后一章末尾才标“已读完”；自动状态只允许“想读 → 在读” | `epub-renderer/index.html`、`ReaderScreen.jumpToChapter`、`persistReadingProgress` |
| BUG-05 | 整章按句切分到 TTS 单次上限内（`SpeechChunker`），依次 `QUEUE_ADD`；注册 `UtteranceProgressListener`，读完自动续章、出错复位按钮；朗读改用完整正文而非 600 字目录投影 | `TtsReaderService`、`SpeechChunker`、`ReaderScreen` |
| BUG-06 | 番茄钟只增加专注次数，不再重复累加时长 | `recordPomodoroCompleted` |
| BUG-07 | 当日统计改为数据库原子累加（`ensureDay` + `addReading` + `incrementCardsReviewed`），并发不再丢失更新 | `StatsAndClubDao`、`JoyReadViewModel` |
| BUG-25 | OkHttp 挂 `TokenAuthenticator`：401 时用 refresh token 换新令牌并重放请求，令牌轮换后同步保存；刷新失败才清会话并提示重新登录 | `TokenAuthenticator`、`TokenStore`、`NetworkModule` |
| BUG-26 | `local_book` 增加 `remoteBookId`：上传/秒传/剪藏成功后写入，推送改用云端 ID，没有云端 ID 的书先留在队列；拉取时按 `remoteBookId` 或本地 ID 找回本地书 | `LocalBookEntity`、`OfflineFirstRepository`、`JoyReadViewModel` |
| BUG-27 | 统一 `safeApiCall`：解析 `HttpException` 错误体，区分 `Success / BizError / AuthExpired / NetworkError`；按服务端错误码给出“邮箱或密码不正确”“账号锁定”“邮箱已注册”等提示 | `ApiResult.kt`、`login/register` |
| BUG-28 | 退出登录时取消后台同步、尽力撤销服务端设备授权；换账号登录时清空上一个账号的待同步队列与本地笔记/进度，避免数据串号 | `logout`、`applyAuthSession`、`SyncWorker.cancelConnectedSync` |

顺带完成的小项：

- **H1 / A1（部分）**：数据库升到 v4，补 `MIGRATION_2_3`、新增 `MIGRATION_3_4`，开启 `exportSchema`（`app/schemas/` 已生成 `4.json`），移除 `fallbackToDestructiveMigration()`，只在降级安装时清库；
- **H2**：`SyncWorker` 不再把令牌写进 `inputData`，每次执行读取最新令牌；
- **BUG-22**：同一本书的进度只保留最新一条待推送记录（`supersedePendingProgress`）；
- **BUG-19（部分）**：推送真实章节号与完整划线范围；
- **BUG-21**：闪卡主键改为单调递增种子，同毫秒不再互相覆盖；
- **BUG-33（部分）**：导入失败删除半成品文件，提示改为用户能看懂的说法；
- **BUG-40**：注册密码前端按服务端规则（8–32 位、含字母和数字）校验；
- **AT-11 回归**：OPF 元数据增加正则兜底，非标准 EPUB 与非 JVM 环境下书名/作者不再退化。

**验证情况**

- 本机已配置临时构建工具链（`.tooling/`：JDK 17 + Android SDK 35 + Build-Tools 35，已加入 `.gitignore`），
  可执行 `./gradlew :app:assembleDebug`；
- `:app:testDebugUnitTest` 共 **20 个用例全部通过**，其中新增 11 个（离线队列错误分类、云端书 ID 等待、
  批注删除入队、听书切分等）；
- Debug APK 构建成功，版本号 1.5.1 / versionCode 8。

**尚未完成**

- 未在真机验证：白屏降级、听书续章、旋转屏幕保持朗读等仍需真机确认（标注“需真机确认”的条目）；
- `MIGRATION_2_3` 的列与表结构依据 v3 实体源码还原，并与生成的 `4.json` 逐字段核对过，
  但仍建议用 v1.5.0 的 APK 导出真实库结构做一次覆盖安装验证；
- F2 / F3 / F5 其余 32 个 Bug，以及 A2–A4、B、C、D 组优化，按第 6 节顺序继续。

### 10.2 F2（已完成，2026-12-09）

F2 覆盖 BUG-08～16。其中 **BUG-14、BUG-15 在 v1.5.1 修 BUG-05 时已一并解决**（听书不再随界面销毁而停止、
只在章内容真正加载到当前章时才朗读），本阶段实际处理的是剩下 7 个。

| 编号 | 修复内容 | 主要改动位置 |
| --- | --- | --- |
| BUG-08 | 撤销横幅不再“吃掉”上一项的提交：新横幅出现前先立即执行上一项的提交；书籍移入回收站改为同步队列记录（`BOOK_DELETE` / `BOOK_RESTORE`），不再依赖倒计时协程，5 秒内退出应用也不会丢 | `OfflineFirstRepository`、`RemoteBookOps`、`JoyReadViewModel` |
| BUG-09 | 彻底删除改为 `BookDao.purgeBookCascade()` 单事务级联清理：同步队列、批注、书签、闪卡、进度、章节、书本身；不再留孤儿数据被下次同步推回服务端 | `JoyReadDaos`、`permanentlyDeleteBook` |
| BUG-10 | 剪藏逻辑抽成 `WebClipper` 用例，系统分享时直接提交 `WebClipWorker`（联网约束 + 退避重试），回到应用时书架里已经有了；`MainActivity.onResume` 再兜底消费一次残留队列 | `WebClipper`、`WebClipWorker`、`ShareReceiverActivity`、`MainActivity` |
| BUG-11 | 小组件书 ID 改为一次性事件：处理完立即复位成 `-1`，第二次点小组件不再因为“值没变”而打不开书 | `MainActivity` |
| BUG-12 | 音量键翻页增加三重条件：开关打开、未在听书、未在放白噪音；按键重复事件不再连翻多章；「排版护眼」里新增「音量键翻页」开关 | `ReaderScreen`、`JoyReadPreferences` |
| BUG-13 | 看门狗超时 3 秒 → 8 秒；降级时把原生渲染**盖在 WebView 上面**而不是把 WebView 移出组合（移出会销毁 WebView，`onPageFinished` 永不回调，降级变成永久）；加载好后自动切回正常排版 | `ReaderScreen` |
| BUG-16 | 待复习队列改为「卡片表变化 + 每分钟计时 + 回到前台」三处重算，卡片躺着不动也会在到期后自动进入队列 | `JoyReadViewModel.refreshDueCards`、`MainActivity` |

**验证情况**

- `:app:testDebugUnitTest` → **22 个用例全部通过**（新增 2 个：书籍删除/恢复入队并按云端 ID 推送、
  未上传成功的书删除不占用队列）；
- Debug / Release 均构建成功，版本号 1.5.2 / versionCode 9（F2 的中间版本；
  方案里的 v1.6.0 还包含 A1–A4 与 D1–D2，等那几项完成后再一起发）；
- 数据库结构未变，仍是 v4，不需要新增迁移。

**F2 遗留**

- BUG-13 里的「应用启动时预热 WebView」未做：在 `Application` 里创建 WebView 有主题/ANR 风险，
  建议和 A3（`WebViewAssetLoader` + `onRenderProcessGone`）一起改；
- BUG-12 的「改为调用渲染器的翻页」保留了 `jumpToChapter`：本阅读器是**按章分页**的，
  渲染器的 `nextPage()` 只是把章号 +1 且要求该章 HTML 已缓存，直接调 `jumpToChapter` 更可靠；
- BUG-10 的剪藏成功后暂未发通知，避免在没有通知权限时静默失败，用户回到应用即可在「稍后阅读」看到。

### 10.3 F3（已完成，2026-12-09）

F3 覆盖 BUG-17～24。其中 **BUG-19、BUG-21 在 v1.5.1 已修**（推送真实章节号与完整划线范围、
闪卡主键改自增），**BUG-22 的队列合并也已在 v1.5.1 完成**（同书进度只留一条），本阶段补齐其余部分。

| 编号 | 修复内容 | 主要改动位置 |
| --- | --- | --- |
| BUG-17 | PDF 位图按页面原始宽高比缩放到屏幕像素框内（不再宽高各自封顶导致变形）；`PdfSession` 在阅读期间保持 `PdfRenderer` 打开；位图缓存 4 页并预渲染相邻页；翻页时先保留旧图、新图就绪再替换（不再闪白） | `ReaderScreen`（`PdfSession`） |
| BUG-18 | 划线还原改为「整章文本偏移 → DOM Range」，跨 `<em>/<strong>/<a>` 的划线也能还原；用 `extractContents + insertNode` 代替 `surroundContents`（后者遇到部分选中的节点会抛异常）；去掉“找到一处就 break”，同一句出现多次都能标注（上限 200 处） | `epub-renderer/index.html` |
| BUG-20 | 撤销横幅与提示从 `if / else if` 改为**同时显示**（横幅在上、提示在下）；提示加自增序号，重复出现同一句时不会再被上一个计时器提前清掉 | `MainActivity`、`JoyReadViewModel` |
| BUG-22 | 进度落盘再加一层时间窗：同一章 1.5 秒内最多写一次，换章一定写（渲染器侧已有 1% 阈值） | `persistReadingProgress` |
| BUG-23 | 心跳与护眼计时改用 `repeatOnLifecycle(RESUMED)`，退到后台立即停止累计；循环里通过 `rememberUpdatedState` 读取最新读速与回调，不再用启动时的旧值 | `ReaderScreen` |
| BUG-24 | 纯文本章节拼 HTML 前统一转义（`HtmlEscape.text`），正文里的 `<`、`>`、`&`、引号不再被当作标签解析或注入脚本 | `domain/parser/HtmlEscape.kt` |

**验证情况**

- `:app:testDebugUnitTest` → **26 个用例全部通过**（新增 4 个 HTML 转义回归用例）；
- Debug / Release 均构建成功，版本号 1.5.3 / versionCode 10；
- 数据库结构未变，仍是 v4。

**F3 遗留**

- BUG-19 的“推送真实类型”只能按「有无笔记内容」推断 `NOTE` / `HIGHLIGHT`：
  `LocalAnnotationEntity` 本身没有 `type` 字段，要真正区分需要再加一列并做 v5 迁移，
  收益低于成本，暂按推断处理；
- BUG-18 的高亮仍以「原文文本」为锚，若正文本身在两次渲染间发生变化（重新导入同一本书），
  偏移会失效；彻底解决需要把字符偏移写进批注实体（与 BUG-19 的 `type` 字段可以合并成一次迁移）。

### 10.4 A 组（已完成，2026-12-09）

| 阶段 | 内容 | 完成情况 |
| --- | --- | --- |
| A1 | Room 迁移补齐、去破坏性回退、schema 导出 + 迁移测试 | ✅ 迁移与 schema 在 v1.5.1 已就位；本次把每步迁移的 SQL 抽成 `MIGRATION_x_y_SQL` 列表，新增 `MigrationSqlTest`：用 **sqlite-jdbc 在 JVM 上**建 v2 库 → 跑 2→3→4 → 与 `schemas/4.json` 逐列、逐索引比对。不需要真机/模拟器 |
| A2 | Worker 读最新令牌、401 刷新、周期兜底、令牌加密 | ✅ 读最新令牌与 401 刷新在 v1.5.1 已完成；本次补 **每 6 小时周期兜底同步**（`SyncWorker.schedulePeriodicSync`，未登录时直接返回 success）和 **令牌加密存储**（`SecureTokenCipher`：Keystore AES-256-GCM，密文前缀 `v1:`，旧明文可读并自动升级，加解密失败回退明文） |
| A3 | 诊断日志、`onRenderProcessGone`、`WebViewAssetLoader` | ✅ `ReaderDiagnostics` 记录看门狗超时（含 WebView 版本/机型/章节数/HTML 长度）、主文档加载失败、HTTP 错误、JS 警告与错误、渲染进程崩溃，滚动上限 256KB；「我的」页可导出为 txt。`onRenderProcessGone` 返回 true 并换一代 WebView 重建，避免整个应用被系统杀掉。渲染器改由 `WebViewAssetLoader` 以 `https://appassets.androidplatform.net` 提供，`allowFileAccess` 随之关闭；Release 包关闭 WebContents 调试 |
| A4 | 流式导入、`ZipFile` 按需解压、导入改 WorkManager | 部分完成，见下 |

**A4 完成部分**

- 导入改为**流式复制**到 `cacheDir` 临时文件（边写边计数，超 100MB 立即中止），SHA-256 改为**流式计算**，
  不再 `readBytes()` 整包进内存；
- EPUB 改为 `parseEpubFile()`：用 `java.util.zip.ZipFile` 随机访问，只读 container.xml、OPF 和用到的章节，
  单条目上限 16MB、累计解压上限 60MB；
- PDF 只读页数，不加载文件内容；TXT 给出 32MB 明确上限（TXT 必须整篇解码才能切章）；
- 解析成功后才把临时文件搬到 `books/`，失败时清理半成品；
- 顺带解决 **BUG-29**（原 F5）：`parseEpubFile` 不再在第 300 章截断，改为「累计 1200 万字」的安全阀，
  测试用 320 章的 EPUB 验证。

**A4 未完成**：导入还没有搬进 WorkManager 前台任务（带进度通知）。当前仍在 `viewModelScope` 里执行，
用户切到后台且进程被系统回收时导入会中断。内存问题（H4 的核心）已经解决，剩下的是「中断恢复」，
需要新增 `ImportWorker` + 进度通知 + 书架进度条，建议和 F5 的 BUG-33（连点两次导入两本）一起做。

**验证情况**

- `:app:testDebugUnitTest` → **30 个用例全部通过**，其中 A 组新增 5 个
  （迁移 SQL 与 schema 一致性、EPUB 文件解析、320 章不截断、文件缺失报错等）；
- Release 构建成功，版本号 **1.5.4 / versionCode 11**；
  本机内存不足，最终打包用 `-Xmx1024m -XX:MaxMetaspaceSize=384m --no-daemon -Dorg.gradle.workers.max=1`，
  并跳过 `lintVitalRelease`（CI 会跑，本地跑 lint 会把 daemon 撑崩）。

### 10.5 C3（已完成，2026-12-09）

**1. CI 不再放行失败的测试**

`.github/workflows/android-build.yml` 的「执行单元测试」一步原本带 `continue-on-error: true` ——
测试红了 CI 依然构建并上传 APK，等于没有 CI。F1～F4 修的 11 个高优先级 Bug 全靠人工审查发现，根因就在这里。

改动：

- 移除 `continue-on-error`，测试失败立即中止 job，后面的 Debug/Release 构建与制品上传都不会执行；
- 新增「上传单元测试报告」步骤（`if: always()`），失败时也能拿到 HTML 报告和 XML 结果；
- `.gitea/workflows/android-build.yml` 本来就是 gating 的（`set -euo pipefail`、无 `continue-on-error`），未改动。

**2. SM-2 共享测试向量（L3）**

新增 `doc/testdata/sm2-vectors.txt`：10 条向量 + 格式与映射说明（rating 1–4 → q 1/3/4/5）。
两端测试读**同一份文件**：

| 端 | 测试 | 说明 |
| --- | --- | --- |
| Android | `Sm2VectorsTest` | 读文件 → 断言 `Sm2Scheduler.calculateNext` 的 EF / 间隔 / 连续次数 |
| 服务端 | `Sm2VectorSuite` | 读同一文件 → 构造 `ReviewCard` 调 `applyRating` 断言同样三个值 |

`server-persistence-smoke.yml` 增加了一步执行 `Sm2VectorSuite`，并把 `doc/testdata/**` 加入触发路径 ——
以后谁改了向量或任一端的公式，两边都会立刻红。

**验证情况**

- Android：**32 个用例全部通过**（新增 SM-2 向量 2 个）；
- 服务端：`Sm2VectorSuite` **11 项全 PASS**（10 条向量 + 越界评分拒绝），与 Android 端结果完全一致；
- Release 构建成功，版本号 **1.5.5 / versionCode 12**。

**C3 遗留**

- CI 改动只能在推送到 GitHub/Gitea 后真正确认效果，本地无法完整复现 runner 环境；
- 目前只有 Android 与 SM-2 两处有自动化把关，服务端其余业务套件（`IntegrationTestSuite` 等）
  仍只在 `src/joyread-server/**` 变更时触发，建议后续把「纯逻辑套件」抽成一个轻量 workflow，
  每次 PR 都跑，不依赖 MySQL/Redis/MinIO。

### 10.6 F5 剩余 + A4 收尾 + C1/C2（2026-12-09）

**F5：剩余 10 个 Bug + 2 个半成品**

| 编号 | 修复内容 |
| --- | --- |
| BUG-30 | 新增 `POST review/cards/{uuid}/submit` 客户端调用；`createReviewCard` 的返回 uuid 存进本地卡片；评分改为写入同步队列（`REVIEW` 类型 + `RemoteReviewOps`），离线也会补传 |
| BUG-31 | AI 流式返回 `AiStreamOutcome`（成功/登录过期/次数用完/网络/服务端），降级到本地摘要时在气泡上方显示「以下为本地摘要（非 AI 生成）」并说明原因 |
| BUG-32 | 导入时把 `<svg><image href>` 转成 `<img>`（原来整段被消毒器删掉，封面丢失）；`<img src>` 的相对路径从压缩包取出、落盘到 `filesDir/books/{id}/images`，改写成 `WebViewAssetLoader` 的 `/books/` URL；CSP 增加 `img-src` 放行 |
| BUG-33 | 导入加互斥标志，连点两次只会导入一本 |
| BUG-34 | 新卡按每日 20 张上限顺延：超出的卡 `nextReviewAt` 推到后面几天，并提示「已顺延」 |
| BUG-35 | 同一张卡 1.5 秒内的重复评分只算一次（`ratingGuard`） |
| BUG-36 | 金句卡按可用高度自动缩小字号（48→26），仍放不下就截断加省略号 |
| BUG-37 | 「我的」页的「今天」改为每分钟检查日期变化，跨零点后 7 日图与热力图自动翻页 |
| BUG-38 | 小组件空状态文案改为「导入第一本书开始阅读 / 当前书架为空」 |
| BUG-39 | `local_club_post` 增加 `deliveryStatus`（v5 迁移）；发帖先按「发送中」入库，成功后置「已同步」，失败置「发送失败」并在卡片上给「重试」 |
| BUG-41 | AI 改为真正的 SSE 流式：`resp.body.source().readUtf8Line()` 逐行读，收到一段刷一段 |
| BUG-43 | 防剧透只按章节判断，百分比仅用于展示 |

**A4 收尾**：新增 `domain/imports/BookImporter`（导入用例）+ `data/sync/ImportBookWorker`（前台任务 + 进度通知）。
ViewModel 的 `importLocalBookFromUri` 改为「持久化 SAF 权限 → 提交 Worker」，用户切走后进程被回收也能继续导入。

**C1**：开启 `isMinifyEnabled` + `isShrinkResources`，补全 keep 规则
（JSBridge / Gson / Retrofit / Room / Hilt / WorkManager / 入口类）。
**Release 包从 8.0 MB 降到 2.1 MB（-74%）**，构建通过。

**C2**：接入 `core-splashscreen`，新增 `Theme.JoyRead.Splash`（宣纸米白底 + 图标），
`MainActivity` 在数据未就绪前保持闪屏；加入 `profileinstaller` 依赖（Baseline Profile 需真机生成，见遗留）。

**验证状态**

- F5 + A4 + C1 + C2 + D1 全部通过 `:app:compileDebugKotlin` 与 `:app:assembleRelease`；
- 单测 **34 个全部通过**（新增 AT-11/AT-12 复习同步队列用例；迁移测试已切到 `5.json`）；
- 正式包 **1.6.0 / versionCode 13**，R8 压缩后 **2.1 MB**（原 8.0 MB，-74%），签名指纹不变。

**D1 已完成部分**：`BackHandler` 逐层返回（先关抽屉 → 取消选中 → 退出阅读器）、
`rememberSaveable` 保存 `currentChapter / currentLocator / currentPct / showChrome`（旋转不再丢位置）。

**仍未开始**：B1（ViewModel 拆分）、B2（ReaderScreen 拆分）、D2–D10。

> 施工说明：本机 Windows 提交内存长期在 33 GB / 35 GB 徘徊，
> Gradle 与 Kotlin 编译守护进程会随机起不来（`os::commit_memory failed, errno=1455`）。
> 本次可用的构建参数是
> `-Pkotlin.compiler.execution.strategy=in-process -Dorg.gradle.jvmargs="-Xmx1400m -XX:MaxMetaspaceSize=320m -XX:+UseSerialGC" --no-daemon -Dorg.gradle.workers.max=1`，
> 并在 `app/build.gradle.kts` 里把单测 JVM 限制为 512m + SerialGC（否则测试进程会静默崩掉、XML 里少几个用例）。

### 10.7 构建方式改为云端 CI（2026-12-09）

本地构建环境（`D:/JoyRead/.tooling` 下的 JDK 17 与 Android SDK，约 1.2 GB）以及 `dist/` 下
6 个历史 APK（42 MB）、`app/build` 与 `.gradle` 缓存（约 270 MB）已全部删除，
后续所有安装包统一由 `.github/workflows/android-build.yml` 在 GitHub 的 `ubuntu-latest` 上产出。

- 工作流自备 JDK 17 与 Android SDK，不再依赖任何本地路径；
- 签名密钥通过 4 个 Secrets 注入（`KEYSTORE_BASE64` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`），
  `keystore/joyread-release.jks` 仍保留在本地并已被 `.gitignore` 排除；
- 单元测试失败会中止流水线，不产出 APK（C3）；
- 产物：Actions → Artifacts 保留 30 天；打 `v*` 标签自动发布到 Releases。

**待确认**：云端首次运行需要验证两件本地跳过的检查 —— `lintVitalRelease`（本地因内存不足跳过）
与 R8 keep 规则（本地能打包，但没有真机冒烟）。建议首次跑通后，用产物做一次完整冒烟：
登录 → 同步 → 导入 EPUB → 阅读 → 划线圈注 → 复习 → 听书 → 剪藏。

### 10.8 D 组（进行中，2026-12-09）

本地工具链删除后，D 组改为「写代码 → 推分支 → 由 CI 编译验证」的节奏。

| 项 | 内容 | 状态 |
| --- | --- | --- |
| D1 | `BackHandler` 逐层返回（关抽屉 → 取消选中 → 退出）、`rememberSaveable` 保存 `currentChapter / currentLocator / currentPct / showChrome` | ✅ 本地编译验证 |
| D2 | 音频焦点（失去焦点暂停、不自动恢复）、拔耳机/断蓝牙自动暂停、`MediaSessionCompat` + MediaStyle 通知（锁屏与蓝牙可控） | ✅ CI 验证（测试步骤通过） |
| D3 | 提示分级 `ToastLevel`（INFO/SUCCESS/WARNING/ERROR），错误红、警告琥珀、成功绿；关键错误提示已标注级别 | ✅ 已提交，待 CI |
| D4 | 阅读时 `keepScreenOn`、工具栏收起时隐藏状态栏与导航栏，退出阅读器恢复 | ✅ CI 验证 |
| D5 | WebView 正文跟随系统字体缩放（`settings.textZoom`，85%–200%）；图标按钮已有 `contentDescription`；`IconButton` 默认 48dp 触控区 | ✅ 已提交，待 CI |
| D6 | 复习评分触感反馈；小组件随进度刷新（原有）；同步队列计数已在「我的」页展示 | ✅ 已提交，待 CI |
| D7 | 新增 `JoyReadDimens` 设计尺度令牌（间距 2/4/8/12/16/24/32、圆角 10/16/22、48dp 触控、阅读区留白、底栏高度） | ✅ 已提交，待 CI |
| D8 | 底部新增**全书进度滑杆**（拖动定位到章节）；目录抽屉跳章、选中菜单「AI 精解」为原有能力 | ✅ 已提交，待 CI |
| D9 | 统计页新增「今日复习 / 近 7 日复习 / 番茄钟」概览，全部来自真实每日统计 | ✅ 已提交，待 CI |
| D10 | `LocalAnalytics` 本地埋点（环形缓冲 300 条、**不上报**、随诊断日志导出）+ 「意见反馈」入口（自动附带版本/机型/系统） | ✅ 已提交，待 CI |

**D 组说明**

- D5 的「大屏两栏」未做：平板布局需要独立的 `WindowSizeClass` 分支，属于界面结构改动，
  在没有真机/预览环境时容易做出「看起来对但实际错位」的布局，留待有设备时再做；
- D6 的「快捷方式（长按图标）」未做：需要 `shortcuts.xml` 配合 MainActivity 的深链参数，
  目前没有统一的路由入口，硬加会做出点了没反应的快捷方式，不如不做；
- D7 的令牌目前只用于新代码，老界面仍散落魔法数字，属于「逐步替换」的长期工作。

**云端验证踩坑记录**

本地工具链删除后，D 组全部靠 GitHub Actions 验证。第一次推送（run #33）在「执行单元测试」
步骤 36 秒就失败、且没有产出测试报告，说明是**编译失败**而不是用例失败。原因是
`JoyReadAppShell` 里直接调用了 `startActivity(intent)` —— Compose 函数里没有隐式 `Context`，
必须写成 `LocalContext.current.startActivity(...)`。修复后重新推送。

教训：在没有编译器的情况下，**任何涉及 Context / Activity / Intent 的调用都要显式取 Context**，
这是这类改动最容易漏的一类错误。



**CI 门禁调整**：工作流的 `push.branches` 从 `[main, master]` 改为 `['**']` ——
功能分支推送也会跑完整编译 + 单测，但只有主分支/标签/手动触发才上传 APK 制品，避免制品刷屏。










### 10.9 B 组（2026-12-09）

**B2 已完成**

| 文件 | 行数 | 内容 |
| --- | --- | --- |
| `ReaderScreen.kt` | 2773 → **1648** | 阅读器主界面、WebView 宿主、心跳与进度、划选交互 |
| `ReaderDialogs.kt` | 800 | 批注面板、目录/书签/笔记、书内检索、番茄钟、AI 伴读 |
| `ReaderNativeRenderer.kt` | 468 | 原生兜底渲染、PDF 页渲染（`PdfSession` + LRU 位图缓存） |
| `ReaderChips.kt` | 193 | 底部主控坞条目、切换胶囊 |
| `ReaderTheme.kt` | 186 | `AndroidReaderTheme` 主题枚举 |

- 拆分方式为**纯机械搬运**：整块剪切 + 全量拷贝 import，逻辑零改动；
  搬出的顶层函数由 `private` 改为 `internal`（同包可见）；
- 原生兜底渲染由 `Column + verticalScroll` 改为 **`LazyColumn`**，
  标题/分隔线/正文段落/翻章栏各自成为 item，长章节不再一次性组合上万字的全部段落。

**B1 已完成「重组抑制」部分，完整状态拆分待做**

已完成（本轮）：

- 阅读心跳每 15 秒落一次库，原实现每次都把 `dailyStats / todayDurationSeconds /
  totalDurationSeconds / totalWordsRead / streakDays` 全量写回 `JoyReadUiState`，
  导致根布局（书架 / 共读 / 我的）跟着重组；
- 现在阅读器打开期间只在「时长跨过 60 秒」「时长回退」「结构性变化（条数/连胜/字数）」时发布，
  退出阅读器后立即同步一次，「我的」页数字仍然准确。

未完成（需专门排期）：

- `JoyReadUiState`（约 60 个字段）拆成 `ShellState` + `ReadingState` 两条 StateFlow，
  阅读器只订阅后者。这会牵动约 21 处外部引用 + MainActivity 的参数透传，
  属于「改错一处整屏白」的改动，需要在有设备可冒烟的环境里做；
- 同时把 `JoyReadViewModel`（2184 行）按「阅读 / 复习 / 共读 / 账号 / 导入」拆成多个文件，
  每个文件配一个 `internal` 扩展函数集合，共享一个状态容器。
