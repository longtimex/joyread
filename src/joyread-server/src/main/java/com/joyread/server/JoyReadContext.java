package com.joyread.server;

import com.joyread.common.DomainEventBus;
import com.joyread.module.admin.AdminService;
import com.joyread.module.ai.AiCompanionService;
import com.joyread.module.ai.AiQuotaLuaGuard;
import com.joyread.module.auth.AuthService;
import com.joyread.module.auth.JwtTokenProvider;
import com.joyread.module.book.BookChapter;
import com.joyread.module.book.BookService;
import com.joyread.module.book.WebClipperService;
import com.joyread.module.club.ClubAndStatsService;
import com.joyread.module.review.KnowledgeGraphService;
import com.joyread.module.review.ReviewService;
import com.joyread.module.sync.SyncEngine;
import com.joyread.store.JoyReadConfig;
import com.joyread.store.Repositories;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

/**
 * 悦读云后端模块装配上下文（对应 Spring IoC 容器装配逻辑，支持零外部依赖直接运行与集成测试）
 */
public class JoyReadContext {
    public final Repositories repositories;
    public final DomainEventBus eventBus;
    public final JwtTokenProvider jwtProvider;
    public final AuthService authService;
    public final WebClipperService webClipperService;
    public final BookService bookService;
    public final SyncEngine syncEngine;
    public final ReviewService reviewService;
    public final KnowledgeGraphService knowledgeGraphService;
    public final AiQuotaLuaGuard aiQuotaGuard;
    public final AiCompanionService aiCompanionService;
    public final ClubAndStatsService clubAndStatsService;
    public final AdminService adminService;

    /** 按环境变量装配存储（默认 memory，生产需 JOYREAD_STORAGE=jdbc）。 */
    public JoyReadContext() {
        this(Repositories.create(JoyReadConfig.fromEnv()));
    }

    /** 测试与定制装配入口：可直接注入内存或 JDBC 仓储集合。 */
    public JoyReadContext(Repositories repositories) {
        this.repositories = repositories;
        this.eventBus = new DomainEventBus();
        this.jwtProvider = new JwtTokenProvider(resolveJwtSecret(), 7200, 604800, repositories.tokenBlacklist);
        this.authService = new AuthService(repositories, jwtProvider);
        this.webClipperService = new WebClipperService();
        this.bookService = new BookService(repositories, authService, eventBus, webClipperService);
        this.syncEngine = new SyncEngine(repositories, bookService, eventBus);
        this.reviewService = new ReviewService(repositories, eventBus);
        this.knowledgeGraphService = new KnowledgeGraphService(bookService, syncEngine);
        this.aiQuotaGuard = new AiQuotaLuaGuard(5, repositories.quota);
        this.aiCompanionService = new AiCompanionService(repositories, authService, bookService, aiQuotaGuard);
        this.clubAndStatsService = new ClubAndStatsService(repositories, authService, syncEngine, eventBus);
        this.adminService = new AdminService(repositories, authService, bookService, aiCompanionService, clubAndStatsService);

        // UX-01: 注册冷启动钩子（自动赠入 2 本公版试读书 + 2 张示例闪卡）
        this.authService.setColdStartHook(userId -> {
            bookService.attachPublicSamplesToUser(userId);
            reviewService.seedColdStartCards(userId);
        });

        seedInitialData();
    }

    private void seedInitialData() {
        // 公版试读书属于公开内容，所有环境都预置
        seedPublicSampleBooks();

        // 演示账号仅用于本地开发与自动化测试，生产环境（SPRING_PROFILES_ACTIVE=prod）默认关闭
        if (isDemoAccountsEnabled()) {
            authService.seedUser(1L, "admin@joyread.app", "Admin2026", "系统管理员", "ADMIN");
            authService.seedUser(2L, "lin@joyread.app", "Reader2026", "林同学", "USER");
            bookService.attachPublicSamplesToUser(2L);
            // 持久化后重复启动不能重复灌闪卡：仅当该账号尚无闪卡时预置
            if (reviewService.listAllUserCards(2L).isEmpty()) {
                reviewService.seedColdStartCards(2L);
            }
            System.out.println("[joyread] 已启用演示账号（仅限开发/测试环境）");
        } else {
            bootstrapAdminFromEnv();
        }
    }

    private void seedPublicSampleBooks() {
        bookService.seedPublicSampleBook(1001L, "小王子（公版精排试读版）", "安托万·德·圣-埃克苏佩里",
                "a".repeat(64), List.of(
                        new BookChapter(0L, 1001L, 1, "第1章 吞下大象的蟒蛇", "epubcfi(/6/4[ch01]!/4/2/1:0)",
                                "当我六岁的时候，在一本描写原始森林的书中看到了一幅精彩的插画，画着一条蟒蛇正在吞食一只野兽。大人们总是需要解释。",
                                "通过蟒蛇画作引出儿童想象力与成人功利视角的鲜明对比。"),
                        new BookChapter(0L, 1001L, 2, "第2章 沙漠相遇与小绵羊", "epubcfi(/6/6[ch02]!/4/2/1:0)",
                                "我在撒哈拉沙漠飞机故障时遇见了小王子，他请我画一只绵羊，最后满意于画着三个洞的箱子。",
                                "飞行员在沙漠遇险并结识小王子，展现纯真直觉与想象力。"),
                        new BookChapter(0L, 1001L, 3, "第3章 B612 小行星与玫瑰", "epubcfi(/6/8[ch03]!/4/2/1:0)",
                                "小王子来自 B612 小行星，那里有一朵骄傲又脆弱的玫瑰花，驯养意味着建立独一无二的联系。",
                                "揭示 B612 小行星背景与玫瑰花所象征的责任与驯养主题。")
                ));

        bookService.seedPublicSampleBook(1002L, "深入理解软件工程与系统架构", "悦读云教研组",
                "b".repeat(64), List.of(
                        new BookChapter(0L, 1002L, 1, "第1章 模块化与信息隐藏", "epubcfi(/6/4[ch01]!/4/2/1:0)",
                                "高内聚低耦合是软件体系结构设计的基石。模块化单体通过清晰的包边界与领域事件总线降低系统演进复杂度。",
                                "阐释高内聚低耦合、信息隐藏与模块化单体架构演进原则。"),
                        new BookChapter(0L, 1002L, 2, "第2章 间隔重复与知识沉淀", "epubcfi(/6/6[ch02]!/4/2/1:0)",
                                "艾宾浩斯遗忘曲线表明被动阅读遗忘率极高，SM-2 算法通过动态熟练度因子 EF 科学调度复习间隔，实现长效记忆。",
                                "剖析遗忘曲线与 SM-2 间隔重复算法在主动学习中的核心机制。"),
                        new BookChapter(0L, 1002L, 3, "第3章 程序的机器级抽象", "epubcfi(/6/8[ch03]!/4/2/1:0)",
                                "对于机器级编程来说，指令集体系结构（ISA）与虚拟地址空间是两种最为重要的抽象，屏蔽了底层硬件微架构复杂性。",
                                "剖析 ISA 指令集抽象与虚拟内存空间抽象对系统编程的价值。")
                ));
    }

    /** 是否为生产环境 */
    static boolean isProdProfile() {
        return "prod".equalsIgnoreCase(System.getenv("SPRING_PROFILES_ACTIVE"));
    }

    /**
     * 演示账号开关：JOYREAD_DEMO_ACCOUNTS=true/false 显式控制；未设置时非生产环境开启、生产环境关闭。
     * 生产环境显式开启视为配置错误，直接拒绝启动。
     */
    static boolean isDemoAccountsEnabled() {
        String flag = System.getenv("JOYREAD_DEMO_ACCOUNTS");
        boolean prod = isProdProfile();
        if (flag == null || flag.isBlank()) {
            return !prod;
        }
        boolean enabled = Boolean.parseBoolean(flag.trim());
        if (enabled && prod) {
            throw new IllegalStateException("Production startup forbids JOYREAD_DEMO_ACCOUNTS=true");
        }
        return enabled;
    }

    /**
     * 关闭演示账号时，可通过 JOYREAD_ADMIN_EMAIL / JOYREAD_ADMIN_PASSWORD 初始化管理员；
     * 两者都不设置则不创建任何管理员账号。
     */
    private void bootstrapAdminFromEnv() {
        String email = System.getenv("JOYREAD_ADMIN_EMAIL");
        String adminPwd = System.getenv("JOYREAD_ADMIN_PASSWORD");
        boolean noEmail = email == null || email.isBlank();
        boolean noPwd = adminPwd == null || adminPwd.isBlank();
        if (noEmail && noPwd) {
            return;
        }
        if (noEmail || noPwd) {
            throw new IllegalStateException("JOYREAD_ADMIN_EMAIL and JOYREAD_ADMIN_PASSWORD must be set together");
        }
        if (!email.contains("@")) {
            throw new IllegalStateException("JOYREAD_ADMIN_EMAIL is not a valid email address");
        }
        if (adminPwd.length() < 12) {
            throw new IllegalStateException("JOYREAD_ADMIN_PASSWORD must be at least 12 characters");
        }
        authService.seedUser(1L, email.trim(), adminPwd, "系统管理员", "ADMIN");
        System.out.println("[joyread] 已从环境变量初始化管理员账号: " + email.trim());
    }

    private static String resolveJwtSecret() {
        String envSecret = System.getenv("JOYREAD_JWT_SECRET");
        if (envSecret != null && envSecret.length() >= 32) {
            return envSecret;
        }
        // 便于同进程内的多阶段冒烟（phase1/phase2 需共享签名密钥）与本地自检
        String propSecret = System.getProperty("joyread.jwt.secret");
        if (propSecret != null && propSecret.length() >= 32) {
            return propSecret;
        }
        String profile = System.getenv("SPRING_PROFILES_ACTIVE");
        if ("prod".equalsIgnoreCase(profile)) {
            throw new IllegalStateException("Production startup requires JOYREAD_JWT_SECRET (>= 32 chars)");
        }
        byte[] randomBytes = new byte[48];
        new SecureRandom().nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }
}
