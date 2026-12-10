package com.joyread.android.data.local

/**
 * 新安装下载后的标准初始规律基线数据（严格对齐 SRS UX-01 冷启动规范与应用商店上架真实数据标准）
 *
 * 设计准则：
 * 1. 所有个人统计、阅读进度、连胜天数、今日时长、热力图与勋章解锁均从真实规律零基线起步：
 *    - 连续阅读天数 = 0 天，今日阅读 = 0 分钟，累计阅读字数 = 0 字，热力图 = 全空白待点亮；
 *    - 全部藏书初始状态均为 WANT（未读 0.0%，lastReadAt = 0L）；
 *    - 全部 6 枚阅读勋章初始均为 unlocked = false（0/6 已点亮）；
 *    - 个人平滑读速初始基线 = 300 字/分（标准成人中文默读基线，随阅读心跳 EMA 动态收敛）；
 *    - 每月赠送连胜保护卡初始额度 = 1 张，每日温柔阅读目标默认 = 30 分钟。
 * 2. 预置 2 本完整多章节公版试读典籍（含学术脚注锚点）、2 张标准初始态（EF=2.5, interval=0, reps=0）示例闪卡
 *    以及 1 个开启进度锁的官方共读小组（因用户初始进度为 0%，讨论帖自动处于防剧透保护态）。
 */
object ColdStartSeedData {
    const val INITIAL_DAILY_GOAL_MIN = 30
    const val INITIAL_AVG_READING_CPM = 300
    /** 新安装不预发连胜保护卡；从下个自然月起每月自动补 1 张（上限 3 张），见 JoyReadPreferences.ensureMonthlyFreezeCardGrant。 */
    const val INITIAL_STREAK_FREEZE_CARDS = 0
    const val INITIAL_STREAK_DAYS = 0
    const val INITIAL_TODAY_DURATION_SEC = 0

    fun buildInitialBooks(): List<LocalBookEntity> {
        val chapters1001 = buildChaptersFor1001()
        val chapters1002 = buildChaptersFor1002()
        return listOf(
            LocalBookEntity(
                bookId = 1001L,
                title = "小王子（公版精排试读版）",
                author = "安托万·德·圣-埃克苏佩里",
                format = "EPUB",
                fileSha256 = "a".repeat(64),
                totalWords = chapters1001.sumOf { it.wordCount },
                localFilePath = null,
                shelfGroup = "公版试读",
                cachedOffline = true,
                updatedAt = 0L,
                totalChapters = chapters1001.size,
                readStatus = "WANT",
                pinned = false,
                rating = 0,
                shortReview = "",
                deleted = false,
                lastReadAt = 0L,
                isPublicSample = true
            ),
            LocalBookEntity(
                bookId = 1002L,
                title = "深入理解软件工程与系统架构",
                author = "悦读云教研组",
                format = "EPUB",
                fileSha256 = "b".repeat(64),
                totalWords = chapters1002.sumOf { it.wordCount },
                localFilePath = null,
                shelfGroup = "公版试读",
                cachedOffline = true,
                updatedAt = 0L,
                totalChapters = chapters1002.size,
                readStatus = "WANT",
                pinned = false,
                rating = 0,
                shortReview = "",
                deleted = false,
                lastReadAt = 0L,
                isPublicSample = true
            )
        )
    }

    fun buildInitialChapters(): List<LocalBookChapterEntity> =
        buildChaptersFor1001() + buildChaptersFor1002()

    private fun buildChaptersFor1001(): List<LocalBookChapterEntity> = listOf(
        makeChapter(
            bookId = 1001L,
            idx = 1,
            title = "第 1 章 · 吞下大象的蟒蛇",
            summary = "通过童年的一号与二号蟒蛇画作，揭示成人世界拘泥于表象数字、忽略想象力与内在本质的对比。",
            html = """
                <span class="jr-ch-kicker">PUBLIC DOMAIN CLASSIC · CHAPTER 01</span>
                <h2>第 1 章 · 吞下大象的蟒蛇</h2>
                <p>当我还只有六岁的时候，在一本描写原始森林的名叫《真实的故事》的书中，看到了一幅精美的插画，画的是一条蟒蛇正在吞食一只猛兽<sup class="jr-fn" data-note="《小王子》（Le Petit Prince）初版于 1943 年，现已进入公版领域。开篇蟒蛇吞象图是全书关于“看见本质”的核心隐喻。">[注1]</sup>。</p>
                <p>书上这样写道：“蟒蛇把猎物整个儿吞下，连嚼都不嚼。随后它便再也动弹不得，要在漫长的六个月睡眠中慢慢消化。”</p>
                <p>那时我对丛林中的奇遇想得很多，于是用彩色铅笔画出了我的第一幅作品。我把这幅得意之作拿给大人们看，问他们我的画是不是叫他们害怕。他们却回答：“一顶帽子有什么可怕的？”</p>
                <blockquote>我画的并不是帽子，而是一条正在消化大象的巨蟒。于是我又把蟒蛇肚皮里的情况画了出来，好让大人们能够看懂——大人们总是需要解释。</blockquote>
                <p>大人们劝我把这些开着肚皮或闭着肚皮的蟒蛇画放到一边，还是把心思放在地理、历史、算术和语法上。就这样，在六岁那年，我放弃了画家这一美好的职业，学会了驾驶飞机，飞遍了世界各地。每当遇到一个看起来头脑还算清醒的大人，我就拿出一直珍藏的一号画作测试他；如果他说“这是一顶帽子”，我就不再和他谈论蟒蛇、原始森林或者星星，而是迁就他去谈桥牌、高尔夫球和领带。</p>
            """.trimIndent()
        ),
        makeChapter(
            bookId = 1001L,
            idx = 2,
            title = "第 2 章 · 沙漠奇遇与箱中的绵羊",
            summary = "飞行员迫降撒哈拉沙漠并在黎明遇见小王子，通过“装在透气木箱里的小绵羊”重新唤醒纯真直觉。",
            html = """
                <span class="jr-ch-kicker">PUBLIC DOMAIN CLASSIC · CHAPTER 02</span>
                <h2>第 2 章 · 沙漠奇遇与箱中的绵羊</h2>
                <p>我就这样孤独地生活着，没有一个真正能谈得来的人，直到六年前在撒哈拉沙漠上遭遇了一次发动机故障。我随身只带了勉强够喝八天的水，第一晚便睡在远离人烟上千英里的沙地上，比汪洋大海中趴在木筏上的遇难者还要孤单。</p>
                <p>可想而知，当黎明时分一个奇特的小声音把我唤醒时，我是多么吃惊。那个声音认真地说道：“请你……给我画一只绵羊吧！”</p>
                <p>我揉了揉眼睛仔细端详，面前站着一个神情庄重的小人儿。我告诉他我不会画画，只会画闭着肚皮和开着肚皮的蟒蛇。没料到他立刻脱口而出：“不！不！我不要蟒蛇肚子里的大象！蟒蛇太危险，大象又太占地方。我住的地方非常小，我需要一只绵羊。”</p>
                <p>我接连画了三只羊：第一只被他嫌病得太重，第二只长着大角被他指出是公羊，第三只又太老。我急着拆卸发动机，便随手画了一只带三个透气圆孔的长方木箱<sup class="jr-fn" data-note="木箱留白体现了文学与交互设计中的“想象协同”——最重要的事物往往存在于画框之外。">[注2]</sup>，对他说：“你要的羊就在箱子里面。”</p>
                <blockquote>那位小评判家的脸上顿时绽放出光芒：“这正是我想要的！你看，它已经睡着了……”我就这样认识了小王子。</blockquote>
            """.trimIndent()
        ),
        makeChapter(
            bookId = 1001L,
            idx = 3,
            title = "第 3 章 · B612 小行星与猴面包树",
            summary = "揭晓小王子故乡 B612 小行星的由来，并以每日清理猴面包树幼苗阐明自律习惯的意义。",
            html = """
                <span class="jr-ch-kicker">PUBLIC DOMAIN CLASSIC · CHAPTER 03</span>
                <h2>第 3 章 · B612 小行星与猴面包树</h2>
                <p>我花了很长时间才弄明白小王子是从哪儿来的。他向我提了许多问题，却似乎从不理会我的追问；我是凭着他无意间吐露的零星话语才拼凑出全部来历。我有充分的理由相信，他来自一颗仅比一幢房子大一点儿的小行星——B612 号小行星。</p>
                <p>这颗小行星曾在 1909 年被一位土耳其天文学家用望远镜观测到一次。当时他身穿民族服装在国际天文学大会上论证，却没有一个人相信他；直到 1920 年他改穿笔挺的西装再次报告，大家才一致赞同——大人们就是这样，只喜欢冷冰冰的数字，从不关心一个朋友声音的质感或他是否收集蝴蝶。</p>
                <p>在小王子的星球上，就像其他所有星球一样，既有好草的种子，也有坏草的种子。猴面包树的幼苗初长时与玫瑰幼苗极为相似，倘若认出后不及时拔除，巨大的根系就会把整颗小行星撑裂。</p>
                <blockquote>“这是一桩守纪律的事，”小王子后来告诉我，“每天早晨洗漱完毕后，就必须细心地把自己的星球也打理干净。”</blockquote>
            """.trimIndent()
        ),
        makeChapter(
            bookId = 1001L,
            idx = 4,
            title = "第 4 章 · 独一无二的玫瑰与驯养",
            summary = "讲述小王子对玫瑰花的牵挂与狐狸关于“驯养”的哲思：正因为倾注了时间，才让彼此成为唯一。",
            html = """
                <span class="jr-ch-kicker">PUBLIC DOMAIN CLASSIC · CHAPTER 04</span>
                <h2>第 4 章 · 独一无二的玫瑰与驯养</h2>
                <p>在 B612 星球上，有一天不知从哪儿飘来一颗种子，长出了一朵娇艳却带点儿虚荣心的玫瑰花。她用四根微不足道的小刺掩饰自己的脆弱，嚷着怕穿堂风，要小王子用屏风和玻璃罩呵护她。那时小王子还太年轻，不懂得透过她笨拙的言辞去看清背后的温柔。</p>
                <p>直到来到地球，小王子在玫瑰园里看见五千朵一模一样的玫瑰，曾一度伤心地以为自己拥有的只是一朵普通的花；直到狐狸教会了他“驯养”<sup class="jr-fn" data-note="法语原文 apprivoiser，意为通过耐心与仪式建立不可替代的情感纽带与彼此责任。">[注3]</sup>的真正含义。</p>
                <blockquote>“秘密其实很简单：只有用心才能看得清，本质的东西用眼睛是看不见的。正因为你在你的玫瑰花身上倾注了时间，才使你的玫瑰变得如此重要。”</blockquote>
                <p>人类早已忘记了这个道理，但你千万不要忘记——你要永远对你所驯养的对象负责。抬头仰望夜空吧，因为某颗星星上住着一朵花，整片星空都会像五亿个清脆的小铃铛一样在笑。</p>
            """.trimIndent()
        )
    )

    private fun buildChaptersFor1002(): List<LocalBookChapterEntity> = listOf(
        makeChapter(
            bookId = 1002L,
            idx = 1,
            title = "第 1 章 · 模块化架构与信息隐藏",
            summary = "阐述高内聚低耦合、Parnas 信息隐藏准则以及模块化单体通过领域事件总线演进的工程实践。",
            html = """
                <span class="jr-ch-kicker">SOFTWARE ENGINEERING · CHAPTER 01</span>
                <h2>第 1 章 · 模块化架构与信息隐藏</h2>
                <p>软件工程的核心使命是在有限资源与持续演进的需求约束下系统化控制软件复杂度。高内聚（High Cohesion）与低耦合（Low Coupling）是衡量体系结构健康度的黄金标尺：一个优良的业务模块应当围绕单一内聚的职责领域构建，并对外隐藏内部实现细节。</p>
                <p>早在 1972 年，David Parnas 便在经典论文中提出了<strong>信息隐藏（Information Hiding）</strong>原则<sup class="jr-fn" data-note="Parnas D. L. (1972), On the Criteria To Be Used in Decomposing Systems into Modules, CACM.">[注1]</sup>：模块边界的划分不应按照流程图执行步骤切分，而应当将“最可能发生变化的设计决策”（如存储结构、同步冲突合并算法或第三方大模型协议）封装在独立模块内部，仅暴露稳定的契约接口。</p>
                <blockquote>在中小规模高并发系统中，“模块化单体（Modular Monolith）”往往比过早拆分的微服务更具工程性价比：在单一进程内严禁跨业务包直接访问对方数据表，所有跨模块通知统一经由领域事件总线（Domain Event Bus）异步解耦。</blockquote>
                <p>当未来某一计算密集型模块（例如电子书异步解析或 AI 向量检索）真正成为吞吐瓶颈时，清晰的包边界使得团队能够以极低成本将其平滑抽离为独立工作进程，避免系统退化为难以维护的“大泥球（Big Ball of Mud）”。</p>
            """.trimIndent()
        ),
        makeChapter(
            bookId = 1002L,
            idx = 2,
            title = "第 2 章 · 离线优先与跨端增量同步",
            summary = "剖析 Offline-First 单一可信源架构、统一逻辑锚点（EPUB CFI）以及 LWW 冲突副本零丢字合并协议。",
            html = """
                <span class="jr-ch-kicker">SOFTWARE ENGINEERING · CHAPTER 02</span>
                <h2>第 2 章 · 离线优先与跨端增量同步</h2>
                <p>移动互联网场景下，地铁隧道、校园弱网与跨时区飞行是高频常态。传统的“在线请求-响应”客户端一旦遇到网络抖动便会阻塞翻页甚至丢失批注；而<strong>离线优先（Offline-First）</strong>架构将本地持久化数据库（如 Android Room）确立为 UI 渲染的单一可信源（Single Source of Truth）。</p>
                <p>为了消除不同屏幕尺寸与字号重排导致的跨端定位漂移，跨平台阅读引擎必须摒弃物理页码，转而采用基于文档结构树的统一逻辑锚点——例如 EPUB CFI（Canonical Fragment Identifier）<sup class="jr-fn" data-note="EPUB CFI 规范通过脊柱章节索引与 DOM 树路径字符偏移定位，换屏重排后仍可精确指向同一字词。">[注2]</sup>、PDF 页码加纵向比例偏移以及 TXT 章节字符偏移。</p>
                <blockquote>每一次本地翻页与划线都优先在毫秒级写入本地库，并同步生成携带全局唯一幂等键（clientRequestId）的待同步队列项；待网络恢复后由 WorkManager 按指数退避策略重放至云端，配合单调递增游标（Cursor）拉取远端增量。</blockquote>
                <p>当多台设备在离线期间并发修改同一条批注时，服务端冲突解决器采用 LWW（Last-Write-Wins）加冲突副本归档策略：保留最新时间戳为主版本，同时将较早版本无损压入历史备份数组，彻底杜绝高价值读书笔记被静默覆盖。</p>
            """.trimIndent()
        ),
        makeChapter(
            bookId = 1002L,
            idx = 3,
            title = "第 3 章 · 间隔重复与知识图谱内化",
            summary = "详解艾宾浩斯遗忘曲线、SM-2 动态熟练度因子调度机制以及基于标签与双链的个人知识星图构建。",
            html = """
                <span class="jr-ch-kicker">SOFTWARE ENGINEERING · CHAPTER 03</span>
                <h2>第 3 章 · 间隔重复与知识图谱内化</h2>
                <p>认知心理学研究表明，单纯的被动重读与静态高亮极易产生“流畅性错觉”，阅读结束 7 天后未经提取练习的信息遗忘率高达 75% 以上。要突破“划线即遗忘”的困境，必须引入<strong>主动回忆（Active Recall）</strong>与<strong>间隔重复（Spaced Repetition）</strong>闭环。</p>
                <p>经典 SM-2 算法为每张知识闪卡维护三个核心状态量：熟练度因子 EF（初始标准值 2.50，保底下限 1.30）、连续正确复习次数 repetitions 以及当前间隔天数 intervalDays<sup class="jr-fn" data-note="Wozniak P. A. (1990), SuperMemo-2 算法：当用户评分为遗忘时重置间隔为 1 天但保留原 EF，防止卡片陷入永久高频泥潭。">[注3]</sup>。读者每次根据回忆难易度给出四档自评，算法便在即将遗忘的临界点精准安排下一次复习。</p>
                <blockquote>如果说闪卡解决了单个知识点的纵向记忆留存，那么基于 #主题标签 与 [[双链概念]] 构建的跨书知识星图则打通了不同著作之间的横向思维连接，让零散书摘生长为有机的个人知识网络。</blockquote>
            """.trimIndent()
        ),
        makeChapter(
            bookId = 1002L,
            idx = 4,
            title = "第 4 章 · 上下文 RAG 与防幻觉伴读",
            summary = "探讨大语言模型在严肃阅读中的幻觉治理：章节切片召回、结构化引用约束与流式配额原子回滚。",
            html = """
                <span class="jr-ch-kicker">SOFTWARE ENGINEERING · CHAPTER 04</span>
                <h2>第 4 章 · 上下文 RAG 与防幻觉伴读</h2>
                <p>在研读专业文献与经典著作时，通用大语言模型往往因缺乏当前版本原文语境而编造论据。<strong>检索增强生成（RAG, Retrieval-Augmented Generation）</strong>通过在电子书解析阶段对章节正文建立分块索引，在读者提问时实时召回与问题及当前阅读章节最相关的 Top-3 原文切片注入系统提示词。</p>
                <p>为保障学术严谨性，防幻觉提示词要求模型必须优先依据召回切片作答，并在核心结论末尾显式标注 <code>[出处: 第X章]</code>；若当前已检索原文未直接提及，则诚实告知边界，绝不凭空臆造书本观点。</p>
                <blockquote>在工程可靠性层面，AI 流式网关采用 SSE（Server-Sent Events）逐帧推送打字机响应，并通过原子配额租约机制守护成本：一旦上游模型超时或熔断，立即按租约精确退还当次预扣配额，同时自动降级至本地章节摘要提取。</blockquote>
            """.trimIndent()
        )
    )

    private fun makeChapter(
        bookId: Long,
        idx: Int,
        title: String,
        summary: String,
        html: String
    ): LocalBookChapterEntity {
        val padded = idx.toString().padStart(2, '0')
        val locator = "epubcfi(/6/${idx * 2 + 2}[ch$padded]!/4/2/1:0)"
        val plain = stripHtmlTags(html)
        return LocalBookChapterEntity(
            bookId = bookId,
            chapterIndex = idx,
            title = title,
            startLocator = locator,
            htmlContent = html,
            plainText = plain,
            summaryText = summary,
            wordCount = countEffectiveWords(plain)
        )
    }

    /**
     * 标准初始规律态示例闪卡（EF=2.5, intervalDays=0, repetitions=0, status="NEW"）
     */
    fun buildInitialCards(): List<LocalReviewCardEntity> = listOf(
        LocalReviewCardEntity(
            cardId = 301L,
            annotationUuid = "seed-qa-01",
            bookTitle = "深入理解软件工程与系统架构",
            frontPrompt = "模块化单体架构如何避免演变为难以维护的“大泥球”？",
            backAnswer = "通过清晰业务包边界隔离，严禁跨模块直接访问对方数据表，并统一经由领域事件总线（Domain Event Bus）解耦跨模块异步联动。",
            easinessFactor = 2.5,
            intervalDays = 0,
            repetitions = 0,
            nextReviewAt = 0L,
            bookId = 1002L,
            cardType = "QA",
            status = "NEW"
        ),
        LocalReviewCardEntity(
            cardId = 302L,
            annotationUuid = "seed-cloze-02",
            bookTitle = "深入理解软件工程与系统架构",
            frontPrompt = "SM-2 间隔重复算法通过动态更新 {{熟练度因子 EF}}（保底下限 {{1.30}}）来科学拉长或缩短下次复习间隔。",
            backAnswer = "熟练度因子 EF（保底下限 1.30）；遗忘时仅将间隔重置为 1 天并保留原 EF 以避免陷入高频重复泥潭。",
            easinessFactor = 2.5,
            intervalDays = 0,
            repetitions = 0,
            nextReviewAt = 0L,
            bookId = 1002L,
            cardType = "CLOZE",
            status = "NEW"
        )
    )

    /**
     * 全部 6 枚阅读成就勋章（初始全部未解锁 unlocked = false，随真实阅读与复习动态点亮）
     */
    fun buildInitialBadges(): List<LocalBadgeEntity> = listOf(
        LocalBadgeEntity("FIRST_READ", "初遇书香", "开启第一本书的沉浸阅读并记录阅读进度", unlocked = false, unlockedAt = 0L),
        LocalBadgeEntity("FIRST_NOTE", "不动笔墨", "在阅读中保存第一条高亮书摘或思考批注", unlocked = false, unlockedAt = 0L),
        LocalBadgeEntity("FIRST_REVIEW", "初识间隔记忆", "完成首次 SM-2 遗忘曲线闪卡回忆自评", unlocked = false, unlockedAt = 0L),
        LocalBadgeEntity("FOCUS_MASTER", "专注达人", "累计完成 3 次番茄钟深度心流阅读", unlocked = false, unlockedAt = 0L),
        LocalBadgeEntity("STREAK_3", "习惯火种", "连续 3 天达成每日温柔阅读时长目标", unlocked = false, unlockedAt = 0L),
        LocalBadgeEntity("CLUB_HOST", "共读领航员", "在防剧透共读圈发表章节点评或创建共读小组", unlocked = false, unlockedAt = 0L)
    )

    /**
     * 官方公版共读小组（初始用户阅读进度为 0%，各章导读帖默认自动折叠防剧透，读至对应章节后自动解锁）
     */
    fun buildInitialClubs(): List<LocalClubEntity> = listOf(
        LocalClubEntity(
            clubId = 501L,
            bookId = 1002L,
            bookTitle = "深入理解软件工程与系统架构",
            name = "软件工程深度共读营",
            description = "按章节进度分级交流，未读到的后续章节讨论自动折叠防剧透。邀请码：JR2026XY",
            inviteCode = "JR2026XY",
            spoilerGuardEnabled = true,
            memberCount = 18,
            joined = true,
            createdAt = 0L
        ),
        LocalClubEntity(
            clubId = 502L,
            bookId = 1001L,
            bookTitle = "小王子（公版精排试读版）",
            name = "B612 星球夜读会",
            description = "重温《小王子》关于想象力、玫瑰与驯养的哲思。邀请码：JRB612LP",
            inviteCode = "JRB612LP",
            spoilerGuardEnabled = true,
            memberCount = 26,
            joined = true,
            createdAt = 0L
        )
    )

    fun buildInitialClubPosts(): List<LocalClubPostEntity> = listOf(
        LocalClubPostEntity(
            postId = 1L,
            clubId = 501L,
            bookId = 1002L,
            bookTitle = "深入理解软件工程与系统架构",
            authorName = "林知夏",
            unlockChapterIndex = 1,
            unlockProgressPct = 25.0,
            quoteText = "模块边界的划分应当将最可能发生变化的设计决策封装在独立模块内部。",
            content = "读完第 1 章对 Parnas 信息隐藏有了全新体感：模块化单体不是妥协，而是先把领域边界画清楚，未来拆分才不会伤筋动骨。",
            createdAt = 0L
        ),
        LocalClubPostEntity(
            postId = 2L,
            clubId = 501L,
            bookId = 1002L,
            bookTitle = "深入理解软件工程与系统架构",
            authorName = "顾言蹊",
            unlockChapterIndex = 2,
            unlockProgressPct = 50.0,
            quoteText = "保留最新时间戳为主版本，同时将较早版本无损压入历史备份数组。",
            content = "第 2 章的 Offline-First + LWW 冲突副本设计太实用了！以前用其他阅读器双端改同一条笔记经常被静默覆盖，保留冲突备份真让人安心。",
            createdAt = 0L
        ),
        LocalClubPostEntity(
            postId = 3L,
            clubId = 501L,
            bookId = 1002L,
            bookTitle = "深入理解软件工程与系统架构",
            authorName = "周远航",
            unlockChapterIndex = 4,
            unlockProgressPct = 100.0,
            quoteText = "一旦上游模型超时或熔断，立即按租约精确退还当次预扣配额。",
            content = "终章把 AI 伴读防幻觉 RAG 溯源和配额租约原子回滚讲透了，建议大家读完第 4 章直接用阅读器底部的 AI 伴读实测一下！",
            createdAt = 0L
        ),
        LocalClubPostEntity(
            postId = 4L,
            clubId = 502L,
            bookId = 1001L,
            bookTitle = "小王子（公版精排试读版）",
            authorName = "沈清欢",
            unlockChapterIndex = 1,
            unlockProgressPct = 25.0,
            quoteText = "我画的并不是帽子，而是一条正在消化大象的巨蟒。",
            content = "开篇的蟒蛇吞象图每次重读都觉得温柔又犀利，愿我们在忙碌的数字时代依然保留一眼看见大象的想象力。",
            createdAt = 0L
        ),
        LocalClubPostEntity(
            postId = 5L,
            clubId = 502L,
            bookId = 1001L,
            bookTitle = "小王子（公版精排试读版）",
            authorName = "苏晚晴",
            unlockChapterIndex = 4,
            unlockProgressPct = 100.0,
            quoteText = "只有用心才能看得清，本质的东西用眼睛是看不见的。",
            content = "读到第 4 章狐狸告别那段依然眼眶发热——正因为倾注了时间，那朵玫瑰和每一本认真读过的书才变得独一无二。",
            createdAt = 0L
        )
    )

    fun stripHtmlTags(html: String): String =
        html.replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun countEffectiveWords(text: String): Int {
        var cjkCount = 0
        for (ch in text) {
            if (ch.code in 0x4E00..0x9FFF) cjkCount++
        }
        val latinWords = Regex("[A-Za-z0-9_]+").findAll(text).count()
        return (cjkCount + latinWords).coerceAtLeast(1)
    }
}
