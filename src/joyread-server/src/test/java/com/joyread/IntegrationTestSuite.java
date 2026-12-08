package com.joyread;

import com.joyread.common.JsonUtil;
import com.joyread.common.PasswordHasher;
import com.joyread.server.JoyReadApiDispatcher;
import com.joyread.server.JoyReadContext;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

import static com.joyread.TestRunner.*;

/**
 * 悦读云全链路 API/SSE 集成测试与 200 并发压测套件（通过 JoyReadApiDispatcher 覆盖完整 HTTP 协议栈）
 */
public class IntegrationTestSuite {

    public static void execute(TestRunner r) {
        System.out.println("\n================ [2] API/SSE 集成测试与 200 并发压测 (Integration & Load) ================");
        JoyReadApiDispatcher api = new JoyReadApiDispatcher(new JoyReadContext());

        final String[] readerToken = new String[1];
        final String[] secondUserToken = new String[1];
        final String[] adminToken = new String[1];
        final long[] clubIdHolder = new long[1];
        final String[] inviteCodeHolder = new String[1];

        r.run("INT-API", "IT-01", "健康检查 GET /health 与未鉴权拦截 401", () -> {
            var h = get(api, "/health", null);
            assertEquals(200, h.statusCode(), "健康检查应返回200");
            var unauth = get(api, "/api/v1/bookshelf", null);
            assertEquals(401, unauth.statusCode(), "未带Bearer Token应返回401");
        });

        r.run("INT-API", "IT-02", "新用户注册登录、RefreshToken 续期与冷启动书架验证", () -> {
            var reg = post(api, "/api/v1/auth/register", null, Map.of(
                    "email", "itest1@joyread.app", "password", "JoyRead2026", "nickname", "集成测试读者",
                    "deviceId", "web-it-1", "platform", "WEB"));
            assertEquals(200, reg.statusCode(), "注册应返回200");
            Map<String, Object> data = dataOf(reg.body());
            readerToken[0] = (String) data.get("accessToken");
            String rt = (String) data.get("refreshToken");

            var ref = post(api, "/api/v1/auth/refresh", null, Map.of("refreshToken", rt));
            assertEquals(200, ref.statusCode(), "RefreshToken 无感续期应成功");
            readerToken[0] = (String) dataOf(ref.body()).get("accessToken");

            var shelf = get(api, "/api/v1/bookshelf", readerToken[0]);
            List<?> books = (List<?>) JsonUtil.parseObject(shelf.body()).get("data");
            assertEquals(2, books.size(), "新用户冷启动书架应包含2本试读书");
        });

        r.run("INT-API", "IT-03", "电子书预上传、直传完成异步解析与 TXT 章节查询", () -> {
            byte[] txtBytes = "第1章 架构演进\n模块化单体与领域事件总线实践。\n第2章 并发同步\nLWW冲突副本保护策略。".getBytes(StandardCharsets.UTF_8);
            String sha = PasswordHasher.sha256Hex(txtBytes);
            var pre = post(api, "/api/v1/books/pre-upload", readerToken[0], Map.of(
                    "filename", "架构笔记.txt", "format", "TXT", "fileHash", sha, "fileSize", txtBytes.length));
            assertEquals(200, pre.statusCode(), "预上传应成功");
            long bid = ((Number) dataOf(pre.body()).get("bookId")).longValue();

            var comp = post(api, "/api/v1/books/" + bid + "/complete", readerToken[0], Map.of(
                    "contentBase64", Base64.getEncoder().encodeToString(txtBytes)));
            assertEquals(200, comp.statusCode(), "完成解析应成功");
            assertEquals("READY", dataOf(comp.body()).get("parseStatus"), "解析状态应为READY");

            var chs = get(api, "/api/v1/books/" + bid + "/chapters", readerToken[0]);
            List<?> list = (List<?>) JsonUtil.parseObject(chs.body()).get("data");
            assertEquals(2, list.size(), "应解析出2个章节目录");
        });

        r.run("INT-API", "IT-04", "网页长文剪藏 POST /api/v1/clipper/import 与全局 Ctrl+K 检索", () -> {
            var clip = post(api, "/api/v1/clipper/import", readerToken[0], Map.of(
                    "url", "https://tech.example.com/jvm-tuning",
                    "html", "<html><head><title>JVM垃圾回收调优实战</title></head><body><article>G1与ZGC在大内存低延迟场景下的停顿时间对比分析。</article></body></html>"));
            assertEquals(200, clip.statusCode(), "网页剪藏应成功");
            var search = get(api, "/api/v1/search/global?q=JVM", readerToken[0]);
            List<?> hitBooks = (List<?>) dataOf(search.body()).get("books");
            assertEquals(1, hitBooks.size(), "全局搜索应命中刚剪藏的书籍");
        });

        r.run("INT-API", "IT-05", "Web与Android跨端同步 Push/Pull 与 72h 前情回顾接口", () -> {
            String annoId = UUID.randomUUID().toString();
            var push = post(api, "/api/v1/sync/push", readerToken[0], Map.of(
                    "deviceId", "android-it-1", "clientRequestId", "it-sync-1",
                    "progressUpdates", List.of(Map.of("bookId", 1002L, "locator", "epubcfi(/6/8[ch03]!/4/2/1:15)",
                            "progressPercent", 75.5, "currentChapterIndex", 3, "devicePlatform", "ANDROID")),
                    "annotationChanges", List.of(Map.of("uuid", annoId, "bookId", 1002L, "chapterIndex", 3,
                            "locatorRange", "epubcfi(/6/8!/4/2,/1:0,/1:25)", "quoteText", "指令集体系结构与虚拟内存",
                            "noteContent", "结合 [[操作系统]] 理解 #底层原理", "tags", List.of("计算机系统")))));
            assertEquals(200, push.statusCode(), "同步 Push 应成功");
            var pull = get(api, "/api/v1/sync/pull?cursor=0", readerToken[0]);
            List<?> progs = (List<?>) dataOf(pull.body()).get("progressUpdates");
            assertTrue(!progs.isEmpty(), "增量 Pull 应返回最新进度");

            var recap = get(api, "/api/v1/books/1002/recap?idleHours=80", readerToken[0]);
            assertEquals(true, dataOf(recap.body()).get("showRecap"), "超72h应返回前情回顾要点");
        });

        r.run("INT-API", "IT-06", "AI 伴读 SSE 流式接口与 Markdown/知识星图/SM-2 复习闭环", () -> {
            var sse = post(api, "/api/v1/ai/chat/stream", readerToken[0], Map.of(
                    "bookId", 1002L, "chapterIndex", 3, "sceneType", "QA", "question", "什么是ISA抽象？"));
            assertEquals(200, sse.statusCode(), "SSE 接口应返回200");
            assertTrue(sse.contentType().startsWith("text/event-stream"), "Content-Type 应为 text/event-stream");
            assertTrue(sse.body().contains("event: meta") && sse.body().contains("event: delta") && sse.body().contains("event: done"),
                    "应输出完整 SSE 事件流");

            var cardRes = post(api, "/api/v1/review/cards", readerToken[0], Map.of(
                    "bookId", 1002L, "cardType", "QA", "frontContent", "ISA是什么？", "backContent", "指令集体系结构抽象"));
            String cardUuid = (String) dataOf(cardRes.body()).get("uuid");
            var submit = post(api, "/api/v1/review/cards/" + cardUuid + "/submit", readerToken[0], Map.of("rating", 4));
            assertEquals(1, ((Number) dataOf(submit.body()).get("intervalDays")).intValue(), "首次熟练提交间隔为1天");

            var graph = get(api, "/api/v1/notes/graph", readerToken[0]);
            assertTrue(((Number) dataOf(graph.body()).get("nodeCount")).intValue() >= 4, "知识星图节点应正常聚合");
            var md = get(api, "/api/v1/annotations/export?bookId=1002", readerToken[0]);
            assertTrue(((String) dataOf(md.body()).get("content")).contains("指令集体系结构"), "Markdown导出应包含批注");
        });

        r.run("INT-API", "IT-07", "双账号防剧透共读圈全链路集成测试（服务端防抓包脱敏）", () -> {
            var cRes = post(api, "/api/v1/clubs", readerToken[0], Map.of(
                    "bookId", 1002L, "name", "CSAPP共读圈", "description", "30天共读", "spoilerGuardEnabled", true));
            clubIdHolder[0] = ((Number) dataOf(cRes.body()).get("id")).longValue();
            inviteCodeHolder[0] = (String) dataOf(cRes.body()).get("inviteCode");
            post(api, "/api/v1/clubs/" + clubIdHolder[0] + "/posts", readerToken[0], Map.of(
                    "quoteText", "虚拟地址", "content", "第3章剧透想法", "unlockChapterIndex", 3));

            var r2 = post(api, "/api/v1/auth/register", null, Map.of(
                    "email", "itest2@joyread.app", "password", "JoyRead2026", "nickname", "新成员", "deviceId", "a-2", "platform", "ANDROID"));
            secondUserToken[0] = (String) dataOf(r2.body()).get("accessToken");
            post(api, "/api/v1/clubs/join", secondUserToken[0], Map.of("inviteCode", inviteCodeHolder[0]));

            var feed = get(api, "/api/v1/clubs/" + clubIdHolder[0] + "/posts", secondUserToken[0]);
            List<?> posts = (List<?>) JsonUtil.parseObject(feed.body()).get("data");
            Map<?, ?> first = (Map<?, ?>) posts.get(0);
            assertEquals(true, first.get("spoilerMasked"), "API响应必须标记防剧透折叠态");
            assertEquals(null, first.get("content"), "API响应体中绝不得包含超前章节剧透明文");
        });

        r.run("INT-API", "IT-08", "管理员 RBAC 403 拦截、后台监控大盘与全量数据 ZIP 归档", () -> {
            var deny = get(api, "/api/v1/admin/overview", readerToken[0]);
            assertEquals(403, deny.statusCode(), "普通用户访问管理大盘必须返回403");

            var admLogin = post(api, "/api/v1/auth/login", null, Map.of(
                    "email", "admin@joyread.app", "password", "Admin2026", "deviceId", "adm-1", "platform", "WEB"));
            adminToken[0] = (String) dataOf(admLogin.body()).get("accessToken");
            var ov = get(api, "/api/v1/admin/overview", adminToken[0]);
            assertEquals(200, ov.statusCode(), "管理员访问监控大盘应返回200");
            assertTrue(((Number) dataOf(ov.body()).get("totalBooks")).intValue() >= 4, "大盘应准确统计书籍总数");

            var arch = post(api, "/api/v1/user/export-archive", readerToken[0], Map.of());
            assertEquals(200, arch.statusCode(), "全量归档接口应返回200");
            assertTrue(((Number) dataOf(arch.body()).get("archiveSizeBytes")).intValue() > 100, "ZIP归档体积应大于100字节");
        });

        r.run("PERF-200", "PT-01", "200 并发线程压测（书架、看板与同步接口 P95 <= 300ms 验收）", () -> {
            int total = 200;
            ExecutorService pool = Executors.newFixedThreadPool(32);
            List<Future<Long>> futs = new ArrayList<>();
            for (int i = 0; i < total; i++) {
                final int idx = i;
                futs.add(pool.submit(() -> {
                    long t0 = System.nanoTime();
                    JoyReadApiDispatcher.HttpResult resp = switch (idx % 3) {
                        case 0 -> get(api, "/api/v1/bookshelf", readerToken[0]);
                        case 1 -> get(api, "/api/v1/stats/dashboard", readerToken[0]);
                        default -> get(api, "/api/v1/sync/pull?cursor=0", readerToken[0]);
                    };
                    long elapsedUs = (System.nanoTime() - t0) / 1_000L;
                    if (resp.statusCode() != 200) throw new AssertionError("HTTP status " + resp.statusCode());
                    return elapsedUs;
                }));
            }
            List<Long> latenciesUs = new ArrayList<>(total);
            try {
                for (Future<Long> f : futs) latenciesUs.add(f.get(10, TimeUnit.SECONDS));
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                pool.shutdown();
            }
            Collections.sort(latenciesUs);
            double p50 = latenciesUs.get((int) (total * 0.50)) / 1000.0;
            double p95 = latenciesUs.get((int) (total * 0.95)) / 1000.0;
            double p99 = latenciesUs.get((int) (total * 0.99)) / 1000.0;
            System.out.printf("      -> 200并发实测耗时: P50=%.2f ms, P95=%.2f ms, P99=%.2f ms (验收标准 P95<=300ms)%n", p50, p95, p99);
            assertTrue(p95 <= 300.0, "P95 响应耗时超标: " + p95 + "ms");
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> dataOf(String body) {
        return (Map<String, Object>) JsonUtil.parseObject(body).get("data");
    }

    private static JoyReadApiDispatcher.HttpResult get(JoyReadApiDispatcher api, String path, String token) {
        Map<String, String> h = token == null ? Map.of() : Map.of("Authorization", "Bearer " + token);
        return api.dispatch("GET", path, h, "");
    }

    private static JoyReadApiDispatcher.HttpResult post(JoyReadApiDispatcher api, String path, String token, Map<String, Object> payload) {
        Map<String, String> h = token == null ? Map.of() : Map.of("Authorization", "Bearer " + token);
        return api.dispatch("POST", path, h, JsonUtil.stringify(payload));
    }

    public static void main(String[] args) {
        TestRunner runner = new TestRunner();
        UnitTestSuite.execute(runner);
        IntegrationTestSuite.execute(runner);
        ConfirmationTestSuite.execute(runner);
        System.exit(runner.summaryAndExitCode());
    }
}
