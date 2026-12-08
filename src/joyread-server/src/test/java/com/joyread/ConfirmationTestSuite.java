package com.joyread;

import com.joyread.common.JsonUtil;
import com.joyread.common.PasswordHasher;
import com.joyread.server.JoyReadApiDispatcher;
import com.joyread.server.JoyReadContext;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static com.joyread.TestRunner.*;

/**
 * 悦读云系统确认测试（验收测试）套件（CT-01 ~ CT-10）
 * 严格对照《软件需求规格说明书》FR-01 ~ FR-08、UX 体验需求与安全非功能需求逐项执行黑盒验收。
 */
public class ConfirmationTestSuite {

    public static void execute(TestRunner r) {
        System.out.println("\n================ [3] 系统确认测试 / 需求验收 (Confirmation / Acceptance Tests) ================");
        JoyReadApiDispatcher api = new JoyReadApiDispatcher(new JoyReadContext());

        final String[] userToken = new String[1];
        final String[] secondDeviceToken = new String[1];
        final String[] peerToken = new String[1];
        final String[] adminToken = new String[1];
        final long[] uploadedBookId = new long[1];
        final long[] clubId = new long[1];
        final long[] postId = new long[1];

        r.run("CONFIRM-FR01", "CT-01", "[FR-01] 注册冷启动、多端设备远程踢下线与全量 ZIP 归档验收", () -> {
            var reg = post(api, "/api/v1/auth/register", null, Map.of(
                    "email", "ct_reader@joyread.app", "password", "JoyRead2026", "nickname", "验收读者",
                    "deviceId", "web-ct-01", "platform", "WEB", "deviceName", "Chrome-Desktop"));
            assertEquals(200, reg.statusCode(), "注册应成功");
            userToken[0] = (String) dataOf(reg.body()).get("accessToken");

            var login2 = post(api, "/api/v1/auth/login", null, Map.of(
                    "email", "ct_reader@joyread.app", "password", "JoyRead2026",
                    "deviceId", "android-ct-02", "platform", "ANDROID", "deviceName", "Pixel-9"));
            assertEquals(200, login2.statusCode(), "第二台设备登录应成功");
            secondDeviceToken[0] = (String) dataOf(login2.body()).get("accessToken");

            var devs = get(api, "/api/v1/user/devices", userToken[0]);
            List<?> devList = (List<?>) JsonUtil.parseObject(devs.body()).get("data");
            assertEquals(2, devList.size(), "当前在线设备数应为2台");

            long revokeId = ((Number) ((Map<?, ?>) devList.get(1)).get("id")).longValue();
            var rev = delete(api, "/api/v1/user/devices/" + revokeId, userToken[0]);
            assertEquals(200, rev.statusCode(), "远程踢出设备应成功");

            var kickedProbe = get(api, "/api/v1/bookshelf", secondDeviceToken[0]);
            assertEquals(401, kickedProbe.statusCode(), "被踢出设备的 AccessToken 必须立即失效返回401");

            var zip = post(api, "/api/v1/user/export-archive", userToken[0], Map.of());
            assertEquals(200, zip.statusCode(), "全量 ZIP 归档应成功");
            assertTrue(((Number) dataOf(zip.body()).get("archiveSizeBytes")).intValue() > 100, "归档包体非空");
        });

        r.run("CONFIRM-FR02", "CT-02", "[FR-02] 电子书 SHA-256 秒传去重、XSS 净化与网页剪藏直达书架验收", () -> {
            byte[] content = "第1章 需求工程\n<script>alert('xss')</script>软件需求规格说明必须具备可验证性。\n第2章 体系结构\n分层与模块化单体设计。".getBytes(StandardCharsets.UTF_8);
            String sha = PasswordHasher.sha256Hex(content);
            var pre1 = post(api, "/api/v1/books/pre-upload", userToken[0], Map.of(
                    "filename", "软件工程验收教材.txt", "format", "TXT", "fileHash", sha, "fileSize", content.length));
            assertEquals(200, pre1.statusCode(), "首次预上传应成功");
            uploadedBookId[0] = ((Number) dataOf(pre1.body()).get("bookId")).longValue();

            var comp = post(api, "/api/v1/books/" + uploadedBookId[0] + "/complete", userToken[0], Map.of(
                    "contentBase64", Base64.getEncoder().encodeToString(content)));
            assertEquals(200, comp.statusCode(), "解析入库应成功");
            assertEquals("READY", dataOf(comp.body()).get("parseStatus"), "书籍状态应为 READY");

            var chs = get(api, "/api/v1/books/" + uploadedBookId[0] + "/chapters", userToken[0]);
            assertTrue(!chs.body().contains("<script>"), "解析后的章节正文绝不能包含未净化的 script 标签");

            // 同哈希再次预上传应触发秒传
            var pre2 = post(api, "/api/v1/books/pre-upload", userToken[0], Map.of(
                    "filename", "副本.txt", "format", "TXT", "fileHash", sha, "fileSize", content.length));
            assertEquals(true, dataOf(pre2.body()).get("instantHit"), "相同 SHA-256 文件应触发秒传去重");

            var clip = post(api, "/api/v1/clipper/import", userToken[0], Map.of(
                    "url", "https://docs.joyread.app/architecture",
                    "html", "<html><head><title>跨端离线架构指南</title></head><body><article>Room与WorkManager配合实现离线优先阅读体验。</article></body></html>"));
            assertEquals(200, clip.statusCode(), "网页剪藏应成功生成电子书并入库");
        });

        r.run("CONFIRM-FR03", "CT-03", "[FR-03] 跨端统一锚点同步、幂等防重与 LWW 冲突归档验收", () -> {
            String reqId = "ct-sync-idempotent-001";
            Map<String, Object> payload = Map.of(
                    "deviceId", "web-ct-01",
                    "clientRequestId", reqId,
                    "progressUpdates", List.of(Map.of(
                            "bookId", 1002L,
                            "locator", "epubcfi(/6/8[ch04]!/4/2/1:20)",
                            "progressPercent", 62.5,
                            "currentChapterIndex", 4,
                            "devicePlatform", "WEB"
                    ))
            );
            var p1 = post(api, "/api/v1/sync/push", userToken[0], payload);
            var p2 = post(api, "/api/v1/sync/push", userToken[0], payload);
            assertEquals(200, p1.statusCode(), "首次同步 Push 应成功");
            assertEquals(200, p2.statusCode(), "重复 clientRequestId 应幂等返回 200");
            assertEquals(dataOf(p1.body()).get("latestCursor"), dataOf(p2.body()).get("latestCursor"),
                    "二次幂等重放不得推进服务端同步游标 latestCursor");

            var pull = get(api, "/api/v1/sync/pull?cursor=0", userToken[0]);
            assertEquals(200, pull.statusCode(), "跨端增量 Pull 应成功");
            List<?> progresses = (List<?>) dataOf(pull.body()).get("progressUpdates");
            assertTrue(!progresses.isEmpty(), "拉取结果应包含已同步的阅读进度锚点");
        });

        r.run("CONFIRM-FR04", "CT-04", "[FR-04] 划线批注、双链标签知识星图聚合与 Markdown 导出验收", () -> {
            String annoUuid = UUID.randomUUID().toString();
            var push = post(api, "/api/v1/sync/push", userToken[0], Map.of(
                    "deviceId", "web-ct-01",
                    "clientRequestId", "ct-anno-001",
                    "annotationChanges", List.of(Map.of(
                            "uuid", annoUuid,
                            "bookId", 1002L,
                            "chapterIndex", 4,
                            "locatorRange", "epubcfi(/6/8!/4/2,/1:0,/1:18)",
                            "quoteText", "软件架构的本质是管理复杂性",
                            "noteContent", "结合 [[模块化单体]] 与 #架构原则 深入思考",
                            "tags", List.of("软件架构")
                    ))
            ));
            assertEquals(200, push.statusCode(), "批注写入应成功");

            var graph = get(api, "/api/v1/notes/graph", userToken[0]);
            assertTrue(((Number) dataOf(graph.body()).get("nodeCount")).intValue() >= 3, "知识星图应解析书名/双链/标签节点");

            var md = get(api, "/api/v1/annotations/export?bookId=1002", userToken[0]);
            String content = (String) dataOf(md.body()).get("content");
            assertTrue(content.contains("软件架构的本质是管理复杂性"), "导出 Markdown 应完整保留批注引文");
        });

        r.run("CONFIRM-FR05", "CT-05", "[FR-05] AI 伴读防幻觉问答 SSE 流式输出与故障配额回滚验收", () -> {
            var okStream = post(api, "/api/v1/ai/chat/stream", userToken[0], Map.of(
                    "bookId", 1002L, "chapterIndex", 4, "sceneType", "QA", "question", "什么是虚拟内存与抽象？"));
            assertEquals(200, okStream.statusCode(), "AI 伴读 SSE 请求应成功");
            assertTrue(okStream.body().contains("event: delta") && okStream.body().contains("event: done"), "SSE 流应包含 delta 与 done 帧");

            var failStream = post(api, "/api/v1/ai/chat/stream", userToken[0], Map.of(
                    "bookId", 1002L, "chapterIndex", 4, "sceneType", "QA", "question", "触发故障回滚测试", "simulateFailure", true));
            assertEquals(200, failStream.statusCode(), "故障降级仍应按 SSE 协议优雅返回错误帧");
            assertTrue(failStream.body().contains("event: error") && failStream.body().contains("\"quotaRemaining\":29"),
                    "模型超时或中断必须返回 error 帧并自动退还预扣配额(29)");
        });

        r.run("CONFIRM-FR06", "CT-06", "[FR-06] SM-2 闪卡间隔重复算法与每日待复习队列闭环验收", () -> {
            var create = post(api, "/api/v1/review/cards", userToken[0], Map.of(
                    "bookId", 1002L, "cardType", "QA",
                    "frontContent", "什么是 LWW 冲突归档？",
                    "backContent", "按最新时间戳合并并保留旧版本副本防静默覆盖"));
            assertEquals(200, create.statusCode(), "创建闪卡应成功");
            String cardUuid = (String) dataOf(create.body()).get("uuid");

            var today = get(api, "/api/v1/review/today", userToken[0]);
            assertEquals(200, today.statusCode(), "获取今日复习队列应成功");

            var r1 = post(api, "/api/v1/review/cards/" + cardUuid + "/submit", userToken[0], Map.of("rating", 4));
            assertEquals(1, ((Number) dataOf(r1.body()).get("intervalDays")).intValue(), "第1次掌握后间隔为1天");
            var r2 = post(api, "/api/v1/review/cards/" + cardUuid + "/submit", userToken[0], Map.of("rating", 4));
            assertEquals(6, ((Number) dataOf(r2.body()).get("intervalDays")).intValue(), "第2次掌握后间隔为6天");
            var r3 = post(api, "/api/v1/review/cards/" + cardUuid + "/submit", userToken[0], Map.of("rating", 1));
            assertEquals(1, ((Number) dataOf(r3.body()).get("intervalDays")).intValue(), "忘记后间隔必须重置为1天");
        });

        r.run("CONFIRM-FR07", "CT-07", "[FR-07] 共读圈防剧透脱敏、手动解锁与反挂机阅读时长心跳验收", () -> {
            var c = post(api, "/api/v1/clubs", userToken[0], Map.of(
                    "bookId", 1002L, "name", "架构精读小组", "description", "每晚共读30分钟", "spoilerGuardEnabled", true));
            clubId[0] = ((Number) dataOf(c.body()).get("id")).longValue();
            String code = (String) dataOf(c.body()).get("inviteCode");

            var p = post(api, "/api/v1/clubs/" + clubId[0] + "/posts", userToken[0], Map.of(
                    "quoteText", "系统瓶颈分析", "content", "第4章隐藏彩蛋结论", "unlockChapterIndex", 4));
            postId[0] = ((Number) dataOf(p.body()).get("id")).longValue();

            var peerReg = post(api, "/api/v1/auth/register", null, Map.of(
                    "email", "ct_peer@joyread.app", "password", "JoyRead2026", "nickname", "同读伙伴",
                    "deviceId", "android-peer", "platform", "ANDROID"));
            peerToken[0] = (String) dataOf(peerReg.body()).get("accessToken");
            post(api, "/api/v1/clubs/join", peerToken[0], Map.of("inviteCode", code));

            var feed = get(api, "/api/v1/clubs/" + clubId[0] + "/posts", peerToken[0]);
            Map<?, ?> masked = (Map<?, ?>) ((List<?>) JsonUtil.parseObject(feed.body()).get("data")).get(0);
            assertEquals(true, masked.get("spoilerMasked"), "低进度读者看到超前帖子必须折叠");
            assertEquals(null, masked.get("content"), "防抓包：折叠帖子正文必须为 null");

            var reveal = get(api, "/api/v1/clubs/" + clubId[0] + "/posts/" + postId[0], peerToken[0]);
            assertEquals("第4章隐藏彩蛋结论", dataOf(reveal.body()).get("content"), "手动解锁接口应返回完整原文");

            // 模拟挂机上报 999 秒，服务端必须钳制为 <=180 秒
            var hb = post(api, "/api/v1/stats/heartbeat", userToken[0], Map.of("deltaSeconds", 999, "wordsRead", 1000));
            assertEquals(200, hb.statusCode(), "心跳上报应成功");
            assertEquals(180, ((Number) dataOf(hb.body()).get("todayDurationSeconds")).intValue(), "反挂机策略必须将单次心跳钳制为180秒");
        });

        r.run("CONFIRM-FR08", "CT-08", "[FR-08] 管理员 RBAC 权限隔离与违规内容审核留痕验收", () -> {
            assertEquals(403, get(api, "/api/v1/admin/overview", userToken[0]).statusCode(), "普通用户不得访问后台");
            var adm = post(api, "/api/v1/auth/login", null, Map.of(
                    "email", "admin@joyread.app", "password", "Admin2026", "deviceId", "adm-ct", "platform", "WEB"));
            adminToken[0] = (String) dataOf(adm.body()).get("accessToken");

            var audit = post(api, "/api/v1/admin/audit/posts/" + postId[0], adminToken[0], Map.of(
                    "approve", false, "reason", "验收测试：触发剧透与合规折叠审核"));
            assertEquals(200, audit.statusCode(), "管理员审核帖子应成功");
            assertEquals("REJECTED", dataOf(audit.body()).get("auditStatus"), "审核状态应更新为 REJECTED");
        });

        r.run("CONFIRM-UX", "CT-09", "[UX-01~05] 72h 久别重读前情回顾与个人读速自适应 ETA 验收", () -> {
            var recap72 = get(api, "/api/v1/books/1002/recap?idleHours=96", userToken[0]);
            assertEquals(200, recap72.statusCode(), "前情回顾接口应返回200");
            assertEquals(true, dataOf(recap72.body()).get("showRecap"), "超过72小时未读必须触发前情回顾");
            assertTrue(((Number) dataOf(recap72.body()).get("bookRemainMinutes")).intValue() >= 1, "应返回有效的整书剩余阅读分钟估算");
            assertTrue(((Number) dataOf(recap72.body()).get("chapterRemainMinutes")).intValue() >= 1, "应返回有效的本章剩余阅读分钟估算");

            var recapRecent = get(api, "/api/v1/books/1002/recap?idleHours=12", userToken[0]);
            assertEquals(false, dataOf(recapRecent.body()).get("showRecap"), "72小时内连续阅读不应打扰弹窗");
        });

        r.run("CONFIRM-SEC", "CT-10", "[SEC-01] 暴力破解 5 次错误锁定与伪造魔数文件拒绝验收", () -> {
            for (int i = 0; i < 5; i++) {
                post(api, "/api/v1/auth/login", null, Map.of(
                        "email", "ct_peer@joyread.app", "password", "WrongPwd" + i,
                        "deviceId", "brute-" + i, "platform", "WEB"));
            }
            var locked = post(api, "/api/v1/auth/login", null, Map.of(
                    "email", "ct_peer@joyread.app", "password", "JoyRead2026",
                    "deviceId", "brute-ok", "platform", "WEB"));
            assertTrue(locked.statusCode() == 401 || locked.statusCode() == 403, "连续5次错密后必须锁定账号拒绝登录");

            // 伪造 EPUB 魔数测试（非 PK\x03\x04）
            byte[] fakeEpub = "NOT_A_REAL_ZIP_EPUB".getBytes(StandardCharsets.UTF_8);
            var pre = post(api, "/api/v1/books/pre-upload", userToken[0], Map.of(
                    "filename", "malware.epub", "format", "EPUB",
                    "fileHash", PasswordHasher.sha256Hex(fakeEpub), "fileSize", fakeEpub.length));
            long fakeId = ((Number) dataOf(pre.body()).get("bookId")).longValue();
            var badParse = post(api, "/api/v1/books/" + fakeId + "/complete", userToken[0], Map.of(
                    "contentBase64", Base64.getEncoder().encodeToString(fakeEpub)));
            assertEquals(400, badParse.statusCode(), "伪造 EPUB 魔数必须返回 400 拦截");
        });

        r.run("CONFIRM-UX2", "CT-11", "[UX-增强] 跨端阅读偏好云同步、书签增删查与回收站无损恢复验收", () -> {
            var putPref = put(api, "/api/v1/user/preferences", userToken[0], Map.of(
                    "theme", "dark", "fontSize", 99, "lineHeight", 2.0,
                    "dyslexiaFriendly", true, "dualColumn", true, "eyeCareMinutes", 30, "ambienceSound", "rain"));
            assertEquals(200, putPref.statusCode(), "更新跨端偏好应成功");
            assertEquals(32, ((Number) dataOf(putPref.body()).get("fontSize")).intValue(), "超大字号应自动安全钳制为 32px");
            assertEquals("dark", dataOf(putPref.body()).get("theme"), "暗色主题应保存成功");

            var getPref = get(api, "/api/v1/user/preferences", userToken[0]);
            assertEquals(true, dataOf(getPref.body()).get("dyslexiaFriendly"), "跨端拉取偏好应保持无障碍宽字距设置");

            var addBm = post(api, "/api/v1/books/1002/bookmarks", userToken[0], Map.of(
                    "chapterIndex", 4, "locator", "epubcfi(/6/8[ch04]!/4/2/1:20)", "label", "架构核心页"));
            assertEquals(200, addBm.statusCode(), "添加书签应成功");
            long bmId = ((Number) dataOf(addBm.body()).get("id")).longValue();

            var listBm = get(api, "/api/v1/books/1002/bookmarks", userToken[0]);
            assertEquals(1, ((List<?>) JsonUtil.parseObject(listBm.body()).get("data")).size(), "书签列表应包含1条记录");

            var delBm = delete(api, "/api/v1/books/1002/bookmarks/" + bmId, userToken[0]);
            assertEquals(true, dataOf(delBm.body()).get("removed"), "删除书签应返回 removed=true");

            var recycle = delete(api, "/api/v1/books/1002", userToken[0]);
            assertEquals(true, dataOf(recycle.body()).get("recycled"), "软删除书籍进入回收站应成功");
            var bin = get(api, "/api/v1/bookshelf?deleted=true", userToken[0]);
            assertTrue(!((List<?>) JsonUtil.parseObject(bin.body()).get("data")).isEmpty(), "回收站列表应包含已删除书籍");

            var restore = post(api, "/api/v1/books/1002/restore", userToken[0], Map.of());
            assertEquals(true, dataOf(restore.body()).get("restored"), "回收站一键无损恢复应成功");
        });

        r.run("CONFIRM-UX3", "CT-12", "[UX-增强] 温情周度阅读洞察报告与连读冰冻卡手动核销验收", () -> {
            var digest = get(api, "/api/v1/stats/weekly-digest", userToken[0]);
            assertEquals(200, digest.statusCode(), "获取周度阅读洞察应成功");
            String msg = (String) dataOf(digest.body()).get("encouragement");
            assertTrue(msg != null && !msg.isBlank(), "周度洞察应包含温情防焦虑鼓励文案");

            var freeze = post(api, "/api/v1/stats/freeze/use", userToken[0], Map.of());
            assertEquals(200, freeze.statusCode(), "连读冰冻卡核销接口应返回200");
            assertEquals(true, dataOf(freeze.body()).get("used"), "首次核销连读冰冻卡应成功");
        });

        r.run("CONFIRM-UX4", "CT-13", "[UX-增强] 书内全章节全文检索高亮片段、书架置顶排序与分类调整验收", () -> {
            var inSearch = get(api, "/api/v1/books/" + uploadedBookId[0] + "/search?q=%E9%9C%80%E6%B1%82", userToken[0]);
            assertEquals(200, inSearch.statusCode(), "书内检索接口应返回200");
            List<?> hits = (List<?>) JsonUtil.parseObject(inSearch.body()).get("data");
            assertEquals(1, hits.size(), "应在上传书籍中精准命中1个章节");
            String snippet = String.valueOf(((Map<?, ?>) hits.get(0)).get("snippet"));
            assertTrue(snippet.contains("【需求】"), "命中片段必须包含关键词高亮标记");

            var pin = put(api, "/api/v1/books/" + uploadedBookId[0] + "/shelf", userToken[0], Map.of(
                    "categoryName", "架构必读", "pinned", true));
            assertEquals(200, pin.statusCode(), "书架置顶与改分类应成功");
            assertEquals(true, dataOf(pin.body()).get("pinned"), "应返回 pinned=true");

            var shelf = get(api, "/api/v1/bookshelf", userToken[0]);
            List<?> shelfList = (List<?>) JsonUtil.parseObject(shelf.body()).get("data");
            assertEquals(uploadedBookId[0], ((Number) ((Map<?, ?>) shelfList.get(0)).get("bookId")).longValue(),
                    "置顶书籍必须排在书架第一位");
        });

        r.run("CONFIRM-UX5", "CT-14", "[UX-增强] 批注冲突副本查询一键恢复与番茄钟解锁专注达人徽章验收", () -> {
            String conflictUuid = "ct-conflict-" + UUID.randomUUID();
            long t1 = System.currentTimeMillis() - 10_000L;
            long t2 = System.currentTimeMillis() - 5_000L;
            // 先写入较新版本，再推送较旧离线版本触发 LWW 冲突归档
            post(api, "/api/v1/sync/push", userToken[0], Map.of(
                    "deviceId", "web-ct-01", "clientRequestId", "cf-req-1",
                    "annotationChanges", List.of(Map.of(
                            "uuid", conflictUuid, "bookId", 1002L, "chapterIndex", 2,
                            "locatorRange", "epubcfi(/6/4!/4/2,/1:0,/1:10)",
                            "quoteText", "冲突测试原文", "noteContent", "Web端新版批注", "clientUpdatedAt", t2))));
            post(api, "/api/v1/sync/push", userToken[0], Map.of(
                    "deviceId", "android-ct-off", "clientRequestId", "cf-req-2",
                    "annotationChanges", List.of(Map.of(
                            "uuid", conflictUuid, "bookId", 1002L, "chapterIndex", 2,
                            "locatorRange", "epubcfi(/6/4!/4/2,/1:0,/1:10)",
                            "quoteText", "冲突测试原文", "noteContent", "Android离线旧版灵感", "clientUpdatedAt", t1))));

            var conflicts = get(api, "/api/v1/annotations/" + conflictUuid + "/conflicts", userToken[0]);
            assertEquals(200, conflicts.statusCode(), "冲突列表查询应成功");
            List<?> backups = (List<?>) dataOf(conflicts.body()).get("conflictBackups");
            assertEquals(1, backups.size(), "应完整归档1条离线冲突副本");

            var restored = post(api, "/api/v1/annotations/" + conflictUuid + "/conflicts/0/restore", userToken[0], Map.of());
            assertEquals(200, restored.statusCode(), "一键恢复冲突副本应成功");
            assertEquals("Android离线旧版灵感", dataOf(restored.body()).get("noteContent"), "恢复后当前正文应切换为选定历史版本");

            // 完成 3 次番茄专注阅读解锁「专注达人」徽章
            post(api, "/api/v1/stats/pomodoro/complete", userToken[0], Map.of("focusMinutes", 25));
            post(api, "/api/v1/stats/pomodoro/complete", userToken[0], Map.of("focusMinutes", 25));
            var p3 = post(api, "/api/v1/stats/pomodoro/complete", userToken[0], Map.of("focusMinutes", 25));
            assertEquals(200, p3.statusCode(), "第3次番茄钟结算应成功");
            assertEquals(true, dataOf(p3.body()).get("unlockedFocusBadge"), "累计3次番茄专注必须解锁「专注达人」徽章");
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

    private static JoyReadApiDispatcher.HttpResult put(JoyReadApiDispatcher api, String path, String token, Map<String, Object> payload) {
        Map<String, String> h = token == null ? Map.of() : Map.of("Authorization", "Bearer " + token);
        return api.dispatch("PUT", path, h, JsonUtil.stringify(payload));
    }

    private static JoyReadApiDispatcher.HttpResult delete(JoyReadApiDispatcher api, String path, String token) {
        Map<String, String> h = token == null ? Map.of() : Map.of("Authorization", "Bearer " + token);
        return api.dispatch("DELETE", path, h, "");
    }
}
