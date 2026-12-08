import test from 'node:test';
import assert from 'node:assert/strict';
import {
  createReaderEngine,
  parseUnifiedLocator,
  estimateRemainingMinutes
} from '../src/core/reader-engine/ReaderEngine.ts';
import {
  UndoQueueManager,
  QUOTE_CARD_TEMPLATES,
  previewSm2NextDays
} from '../src/core/undo-queue.ts';
import { parseSseBuffer, shouldMaskSpoiler } from '../src/core/sse-parser.ts';
import { AmbienceAudioController } from '../src/core/ambience-audio.ts';
import { renderQuoteCardSvg, wrapQuoteLines } from '../src/core/quote-card-canvas.ts';
import { resolveReaderShortcut, resolveReviewShortcut, nextReaderTheme } from '../src/core/reader-shortcuts.ts';
import { WebTtsController } from '../src/core/web-tts.ts';
import { PomodoroTimerEngine } from '../src/core/pomodoro-timer.ts';
import { WebOfflineSyncQueue } from '../src/core/offline-sync-queue.ts';

test('WT-01: 统一 Locator 锚点解析支持 EPUB CFI / PDF 页码比例 / TXT 偏移并拒绝非法格式', () => {
  const epub = parseUnifiedLocator('epubcfi(/6/14[ch05]!/4/2/1:32)');
  assert.equal(epub.format, 'EPUB');
  assert.equal(epub.chapterOrPage, 5);

  const pdf = parseUnifiedLocator('pdf:p=118&y=0.42');
  assert.equal(pdf.format, 'PDF');
  assert.equal(pdf.chapterOrPage, 118);
  assert.equal(pdf.offset, 0.42);

  const txt = parseUnifiedLocator('txt:c=12&o=1840');
  assert.equal(txt.format, 'TXT');
  assert.equal(txt.chapterOrPage, 12);
  assert.equal(txt.offset, 1840);

  assert.throws(() => parseUnifiedLocator('bad://position'));
});

test('WT-02: Web 三格式阅读引擎适配器（EPUB/PDF/TXT）翻页与定位接力验证', async () => {
  const epub = createReaderEngine('EPUB');
  await epub.load('/book/1002.epub', 'epubcfi(/6/6[ch02]!/4/2/1:0)');
  assert.equal(epub.getCurrentState().chapterIndex, 2);
  const next = await epub.nextPage();
  assert.equal(next.chapterIndex, 3);
  assert.ok(next.locator.includes('[ch03]'));

  const pdf = createReaderEngine('PDF');
  await pdf.load('/book/1003.pdf', 'pdf:p=10&y=0.25');
  assert.equal((await pdf.nextPage()).chapterIndex, 11);

  const txt = createReaderEngine('TXT');
  await txt.load('/book/1004.txt', 'txt:c=3&o=500');
  assert.equal((await txt.prevPage()).chapterIndex, 2);
});

test('WT-03: 个人读速自适应剩余阅读时间估算（FR-03-6）', () => {
  assert.equal(estimateRemainingMinutes(35000, 50, 350), 50);
  assert.equal(estimateRemainingMinutes(3500, 99.9, 350), 1);
  assert.equal(estimateRemainingMinutes(10000, 0, 50), 100); // 低于下限按 100 cpm 兜底
});

test('WT-04: 5 秒误操作安全网（UndoQueueManager）撤销取消提交与超时落盘验证（UX-02）', async () => {
  let committed = false;
  let rolledBack = false;
  const q = new UndoQueueManager(60);
  q.enqueue('op-1', '删除批注', () => { committed = true; }, () => { rolledBack = true; });
  assert.equal(q.hasPending('op-1'), true);
  assert.equal(q.undo('op-1'), true);
  assert.equal(rolledBack, true);
  await new Promise((r) => setTimeout(r, 90));
  assert.equal(committed, false);

  let committed2 = false;
  q.enqueue('op-2', '移入回收站', () => { committed2 = true; }, () => {});
  await new Promise((r) => setTimeout(r, 90));
  assert.equal(committed2, true);
});

test('WT-05: Web 端 SM-2 下次间隔预览算法与 Java 后端 Sm2Scheduler 100% 一致', () => {
  assert.equal(previewSm2NextDays(2.5, 0, 0, 4), 1);
  assert.equal(previewSm2NextDays(2.6, 1, 1, 4), 6);
  assert.equal(previewSm2NextDays(2.7, 6, 2, 3), 16);
  assert.equal(previewSm2NextDays(2.5, 30, 4, 1), 1); // 忘记重学
});

test('WT-06: 客户端书摘金句卡片 4 套本地 Canvas 模板完整性检查（FR-04-6）', () => {
  const keys = Object.keys(QUOTE_CARD_TEMPLATES);
  assert.equal(keys.length, 4);
  for (const k of keys) {
    const t = QUOTE_CARD_TEMPLATES[k];
    assert.ok(t.name && t.bg.startsWith('#') && t.fg.startsWith('#'));
  }
});

test('WT-07: AI 伴读 SSE 增量流帧解析器支持多事件分块与完成事件识别（FR-05-4）', () => {
  const payload =
    'event: delta\ndata: {"token":"根据本书第3章"}\n\n' +
    'event: delta\ndata: {"token":"，跨端同步采用LWW策略。"}\n\n' +
    'event: done\ndata: {"citations":[3]}\n\n';
  const events = parseSseBuffer(payload);
  assert.equal(events.length, 3);
  assert.equal(events[0].event, 'delta');
  assert.ok(events[1].data.includes('LWW'));
  assert.equal(events[2].event, 'done');
});

test('WT-08: 共读圈防剧透前端二次保护与手动解锁状态机验证（FR-07-2）', () => {
  const revealed = new Set();
  assert.equal(shouldMaskSpoiler(78, 42, revealed, 502), true);
  assert.equal(shouldMaskSpoiler(35, 42, revealed, 501), false);
  revealed.add(502);
  assert.equal(shouldMaskSpoiler(78, 42, revealed, 502), false);
});

test('WT-09: 白噪音程序化音景控制器循环切换、音量钳制与释放验证（UX 增强）', () => {
  const ctrl = new AmbienceAudioController();
  assert.equal(ctrl.getState().active, false);
  assert.equal(ctrl.cyclePreset(), 'rain');
  assert.equal(ctrl.cyclePreset(), 'cafe');
  assert.equal(ctrl.setVolume(1.8), 1);
  assert.equal(ctrl.setVolume(-0.5), 0);
  ctrl.dispose();
  assert.equal(ctrl.getState().preset, 'off');
});

test('WT-10: 客户端书摘金句卡片 SVG 渲染器智能折行与 XSS 字符转义验证（UX 增强）', () => {
  const lines = wrapQuoteLines('这是一段用于测试中英混排自动折行能力的较长书摘引文，确保生成分享卡片排版优雅美观。', 20, 4);
  assert.ok(lines.length >= 2 && lines.length <= 4);
  const svg = renderQuoteCardSvg({
    quoteText: '软件设计的艺术 <script>alert(1)</script>',
    bookTitle: '软件工程导论',
    author: '悦读云',
    template: 'midnightDark',
  });
  assert.ok(svg.startsWith('<svg') && svg.endsWith('</svg>'));
  assert.ok(!svg.includes('<script>'), 'SVG 渲染输出绝不能包含未转义脚本标签');
  assert.ok(svg.includes('&lt;script&gt;'));
});

test('WT-11: 阅读器与 SM-2 复习全键盘快捷键引擎（含输入框防误触发）验证（UX 增强）', () => {
  assert.equal(resolveReaderShortcut({ key: 'ArrowRight' }), 'NEXT_CHAPTER');
  assert.equal(resolveReaderShortcut({ key: 'f' }), 'TOGGLE_ZEN');
  assert.equal(resolveReaderShortcut({ key: 'b' }), 'ADD_BOOKMARK');
  assert.equal(resolveReaderShortcut({ key: 'f', targetTagName: 'INPUT' }), null);
  assert.equal(resolveReaderShortcut({ key: 'Escape', targetTagName: 'INPUT' }), 'EXIT_OVERLAY');
  assert.equal(nextReaderTheme('dark'), 'paper');
  assert.equal(resolveReviewShortcut({ key: ' ' }, false), 'FLIP');
  assert.equal(resolveReviewShortcut({ key: '4' }, true), 'RATE_4');
  assert.equal(resolveReviewShortcut({ key: '4' }, false), null);
});

test('WT-12: Web 语音听书控制器分段解析、0.75x~2.0x 变速循环与启停状态机验证（UX 增强）', () => {
  const tts = new WebTtsController();
  const count = tts.loadText('第一句测试。第二句测试！第三句测试？');
  assert.equal(count, 3);
  assert.equal(tts.setRate(3.5), 2.0);
  assert.equal(tts.setRate(0.2), 0.75);
  assert.equal(tts.cycleRate(), 1.0);
  assert.equal(tts.start(), true);
  assert.equal(tts.getState().speaking, true);
  tts.pause();
  assert.equal(tts.getState().paused, true);
  tts.stop();
  assert.equal(tts.getState().speaking, false);
});

test('WT-13: 阅读番茄钟计时引擎范围钳制、暂停恢复与倒计时完成回调验证（UX 增强）', () => {
  const timer = new PomodoroTimerEngine(2); // 低于 5 分钟钳制为 5 分钟
  assert.equal(timer.getSnapshot().focusMinutes, 5);
  assert.equal(timer.getSnapshot().formattedTime, '05:00');
  timer.start();
  const mid = timer.tick(150);
  assert.equal(mid.completedNow, false);
  assert.equal(mid.snapshot.progressPct, 50);
  timer.pause();
  assert.equal(timer.tick(30).snapshot.remainingSeconds, 150);
  timer.start();
  const end = timer.tick(150);
  assert.equal(end.completedNow, true);
  assert.equal(end.snapshot.phase, 'COMPLETED');
});

test('WT-14: Web 离线补传队列进度合并、持久化恢复与失败重试上限验证（UX 增强）', async () => {
  const mem = new Map();
  const storage = { getItem: (k) => mem.get(k) ?? null, setItem: (k, v) => mem.set(k, v) };
  const q = new WebOfflineSyncQueue('test_q', storage, 2);
  q.enqueue('PROGRESS', 'book-1002', { pct: 20 });
  q.enqueue('PROGRESS', 'book-1002', { pct: 45 }); // 同书进度应自动合并为 1 条最新记录
  q.enqueue('ANNOTATION', 'anno-1', { text: 'note' });
  assert.equal(q.size(), 2);

  // 重新实例化应从持久化存储恢复队列
  const qReloaded = new WebOfflineSyncQueue('test_q', storage, 2);
  assert.equal(qReloaded.size(), 2);

  const res = await qReloaded.flush(async (item) => item.type === 'PROGRESS');
  assert.equal(res.flushed, 1);
  assert.equal(res.failed, 1);
  assert.equal(res.remaining, 1);

  // 第二次依然失败达到 maxRetries=2 后优雅清理防死循环
  const res2 = await qReloaded.flush(async () => false);
  assert.equal(res2.remaining, 0);
});

test('WT-15: Web 离线补传队列在 flush 并发期间新入队的进度不会丢失', async () => {
  const mem = new Map();
  const storage = { getItem: (k) => mem.get(k) ?? null, setItem: (k, v) => mem.set(k, v) };
  const q = new WebOfflineSyncQueue('test_q_race', storage, 3);
  q.enqueue('PROGRESS', 'book-1002', { pct: 20 });

  const res = await q.flush(async () => {
    // 模拟 flush 进行中用户又翻了一页产生新进度
    q.enqueue('PROGRESS', 'book-1002', { pct: 65 });
    return true;
  });
  assert.equal(res.flushed, 1);
  assert.equal(res.remaining, 1);
  assert.equal(q.list()[0].payload.pct, 65);
});

test('WT-16: 番茄钟 NaN 边界防护与金句卡片 Emoji 代理对截断安全验证', () => {
  const timer = new PomodoroTimerEngine(Number.NaN);
  assert.equal(timer.getSnapshot().focusMinutes, 25);
  assert.equal(timer.getSnapshot().formattedTime, '25:00');
  assert.equal(timer.reset(Number.NaN).formattedTime, '25:00');

  const emojiText = '📚'.repeat(60);
  const lines = wrapQuoteLines(emojiText, 10, 2);
  assert.equal(lines.length, 2);
  assert.ok(lines[1].endsWith('…'));
  // 确保最后一个字符前没有出现损坏的孤立 UTF-16 代理项
  const beforeEllipsis = lines[1].slice(0, -1);
  assert.equal(beforeEllipsis.isWellFormed ? beforeEllipsis.isWellFormed() : true, true);
});
