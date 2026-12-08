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

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

/**
 * 悦读云后端模块装配上下文（对应 Spring IoC 容器装配逻辑，支持零外部依赖直接运行与集成测试）
 */
public class JoyReadContext {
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

    public JoyReadContext() {
        this.eventBus = new DomainEventBus();
        this.jwtProvider = new JwtTokenProvider(resolveJwtSecret(), 7200, 604800);
        this.authService = new AuthService(jwtProvider);
        this.webClipperService = new WebClipperService();
        this.bookService = new BookService(authService, eventBus, webClipperService);
        this.syncEngine = new SyncEngine(bookService, eventBus);
        this.reviewService = new ReviewService(eventBus);
        this.knowledgeGraphService = new KnowledgeGraphService(bookService, syncEngine);
        this.aiQuotaGuard = new AiQuotaLuaGuard(5);
        this.aiCompanionService = new AiCompanionService(authService, bookService, aiQuotaGuard);
        this.clubAndStatsService = new ClubAndStatsService(authService, syncEngine, eventBus);
        this.adminService = new AdminService(authService, bookService, aiCompanionService, clubAndStatsService);

        // UX-01: 注册冷启动钩子（自动赠入 2 本公版试读书 + 2 张示例闪卡）
        this.authService.setColdStartHook(userId -> {
            bookService.attachPublicSamplesToUser(userId);
            reviewService.seedColdStartCards(userId);
        });

        seedInitialData();
    }

    private void seedInitialData() {
        authService.seedUser(1L, "admin@joyread.app", "Admin2026", "系统管理员", "ADMIN");
        authService.seedUser(2L, "lin@joyread.app", "Reader2026", "林同学", "USER");

        bookService.seedPublicSampleBook(1001L, "小王子（公版精排试读版）", "安托万·德·圣-埃克苏佩里",
                "a".repeat(64), List.of(
                        new BookChapter(1L, 1001L, 1, "第1章 吞下大象的蟒蛇", "epubcfi(/6/4[ch01]!/4/2/1:0)",
                                "当我六岁的时候，在一本描写原始森林的书中看到了一幅精彩的插画，画着一条蟒蛇正在吞食一只野兽。大人们总是需要解释。",
                                "通过蟒蛇画作引出儿童想象力与成人功利视角的鲜明对比。"),
                        new BookChapter(2L, 1001L, 2, "第2章 沙漠相遇与小绵羊", "epubcfi(/6/6[ch02]!/4/2/1:0)",
                                "我在撒哈拉沙漠飞机故障时遇见了小王子，他请我画一只绵羊，最后满意于画着三个洞的箱子。",
                                "飞行员在沙漠遇险并结识小王子，展现纯真直觉与想象力。"),
                        new BookChapter(3L, 1001L, 3, "第3章 B612 小行星与玫瑰", "epubcfi(/6/8[ch03]!/4/2/1:0)",
                                "小王子来自 B612 小行星，那里有一朵骄傲又脆弱的玫瑰花，驯养意味着建立独一无二的联系。",
                                "揭示 B612 小行星背景与玫瑰花所象征的责任与驯养主题。")
                ));

        bookService.seedPublicSampleBook(1002L, "深入理解软件工程与系统架构", "悦读云教研组",
                "b".repeat(64), List.of(
                        new BookChapter(4L, 1002L, 1, "第1章 模块化与信息隐藏", "epubcfi(/6/4[ch01]!/4/2/1:0)",
                                "高内聚低耦合是软件体系结构设计的基石。模块化单体通过清晰的包边界与领域事件总线降低系统演进复杂度。",
                                "阐释高内聚低耦合、信息隐藏与模块化单体架构演进原则。"),
                        new BookChapter(5L, 1002L, 2, "第2章 间隔重复与知识沉淀", "epubcfi(/6/6[ch02]!/4/2/1:0)",
                                "艾宾浩斯遗忘曲线表明被动阅读遗忘率极高，SM-2 算法通过动态熟练度因子 EF 科学调度复习间隔，实现长效记忆。",
                                "剖析遗忘曲线与 SM-2 间隔重复算法在主动学习中的核心机制。"),
                        new BookChapter(6L, 1002L, 3, "第3章 程序的机器级抽象", "epubcfi(/6/8[ch03]!/4/2/1:0)",
                                "对于机器级编程来说，指令集体系结构（ISA）与虚拟地址空间是两种最为重要的抽象，屏蔽了底层硬件微架构复杂性。",
                                "剖析 ISA 指令集抽象与虚拟内存空间抽象对系统编程的价值。")
                ));

        bookService.attachPublicSamplesToUser(2L);
        reviewService.seedColdStartCards(2L);
    }

    private static String resolveJwtSecret() {
        String envSecret = System.getenv("JOYREAD_JWT_SECRET");
        if (envSecret != null && envSecret.length() >= 32) {
            return envSecret;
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
