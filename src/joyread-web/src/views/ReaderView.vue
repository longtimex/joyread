<script setup lang="ts">
import { ref, computed, watch, onMounted, onUnmounted } from 'vue';
import { http, streamAiCompanion } from '@/api/http';
import { createReaderEngine, estimateRemainingMinutes, type IReaderEngine } from '@/core/reader-engine/ReaderEngine';
import { AmbienceAudioController, AMBIENCE_PRESETS, type AmbiencePreset } from '@/core/ambience-audio';
import { WebTtsController } from '@/core/web-tts';
import { PomodoroTimerEngine } from '@/core/pomodoro-timer';
import { renderQuoteCardSvg, type QuoteTemplateKey } from '@/core/quote-card-canvas';
import {
  READER_THEME_PALETTES,
  resolveReaderShortcut,
  nextReaderTheme,
  type ReaderThemeId,
} from '@/core/reader-shortcuts';
import { useJoyReadStore } from '@/stores/useJoyReadStore';

const props = defineProps<{ bookId: number }>();
const emit = defineEmits<{ (e: 'back'): void }>();
const store = useJoyReadStore();

const chapters = ref<any[]>([]);
const bookmarks = ref<any[]>([]);
const currentChapter = ref(1);
const recap = ref<{ showRecap: boolean; recapPoints: string[]; chapterRemainMinutes: number; bookRemainMinutes: number } | null>(null);
const selectedQuote = ref('');
const aiQuestion = ref('');
const aiAnswer = ref('');
const aiLoading = ref(false);
const aiCitations = ref<any[]>([]);

const zenMode = ref(false);
const showStylePanel = ref(false);
const showBookmarks = ref(false);
const showShortcutHelp = ref(false);
const showQuoteModal = ref(false);
const showBookSearch = ref(false);
const bookSearchQuery = ref('');
const bookSearchHits = ref<any[]>([]);
const highlightColor = ref<'YELLOW' | 'GREEN' | 'BLUE' | 'PINK'>('YELLOW');
const annotationNoteInput = ref('');
const quoteTemplate = ref<QuoteTemplateKey>('inkTeal');
const eyeCareVisible = ref(false);

const ambienceCtrl = new AmbienceAudioController();
const ambiencePreset = ref<AmbiencePreset>('off');
const ambienceVolume = ref(0.6);
const ttsCtrl = new WebTtsController();
const ttsSpeaking = ref(false);
const ttsRate = ref(1.0);
const pomodoro = new PomodoroTimerEngine(25);
const pomodoroView = ref(pomodoro.getSnapshot());
let pomodoroInterval: ReturnType<typeof setInterval> | null = null;
let eyeCareTimer: ReturnType<typeof setTimeout> | null = null;
let engine: IReaderEngine | null = null;

const quickPrompts = ['总结本章核心观点', '用通俗例子解释本节概念', '基于本章出 3 道思考题'];

const currentChapterObj = computed(() =>
  chapters.value.find((c) => c.chapterIndex === currentChapter.value) || chapters.value[currentChapter.value - 1] || null
);

const activePalette = computed(() => {
  const key = (store.readerTheme.theme as ReaderThemeId) || 'paper';
  return READER_THEME_PALETTES[key] || READER_THEME_PALETTES.paper;
});

const readingProgressPct = computed(() =>
  Math.min(100, Math.round((currentChapter.value / Math.max(1, chapters.value.length)) * 100))
);

const quoteCardSvg = computed(() =>
  renderQuoteCardSvg({
    quoteText: selectedQuote.value || currentChapterObj.value?.plainTextExcerpt?.slice(0, 80) || '',
    bookTitle: store.bookshelf.find((b) => b.bookId === props.bookId)?.book.title || '悦读云精读书籍',
    author: store.bookshelf.find((b) => b.bookId === props.bookId)?.book.author || '悦读云',
    template: quoteTemplate.value,
  })
);

function currentLocator(): string {
  const ch = currentChapter.value;
  return currentChapterObj.value?.startLocator || `epubcfi(/6/${ch * 2 + 2}[ch${String(ch).padStart(2, '0')}]!/4/2/1:0)`;
}

function scheduleEyeCareReminder(minutes = 45) {
  if (eyeCareTimer) clearTimeout(eyeCareTimer);
  eyeCareTimer = setTimeout(() => {
    eyeCareVisible.value = true;
  }, minutes * 60_000);
}

async function initReader() {
  try {
    ttsCtrl.stop();
    ttsSpeaking.value = false;
    engine?.destroy();
    engine = null;
    const [chRes, recapRes, bmRes] = await Promise.all([
      http.get(`/books/${props.bookId}/chapters`),
      http.get(`/books/${props.bookId}/recap?idleHours=72`),
      http.get(`/books/${props.bookId}/bookmarks`),
    ]);
    chapters.value = chRes.data.data || [];
    recap.value = recapRes.data.data || null;
    bookmarks.value = bmRes.data.data || [];
    const serverChapter = recapRes.data?.data?.currentChapterIndex;
    currentChapter.value =
      typeof serverChapter === 'number' && serverChapter >= 1
        ? Math.min(Math.max(1, chapters.value.length), serverChapter)
        : 1;
    const bookEntry = store.bookshelf.find((b) => b.bookId === props.bookId);
    engine = createReaderEngine(bookEntry?.book.format || 'EPUB');
    await engine.load(`/books/${props.bookId}`);
    engine.applyTheme(store.readerTheme);
    scheduleEyeCareReminder(45);
  } catch {
    store.notify('加载书籍章节失败，请检查登录状态或网络连接');
  }
}

async function syncProgress(chapIdx: number) {
  const bounded = Math.max(1, Math.min(Math.max(1, chapters.value.length), chapIdx));
  if (ttsSpeaking.value && bounded !== currentChapter.value) {
    ttsCtrl.stop();
    ttsSpeaking.value = false;
  }
  currentChapter.value = bounded;
  const pct = Math.min(100, Math.round((bounded / Math.max(1, chapters.value.length)) * 100));
  const payload = {
    deviceId: store.deviceId,
    clientRequestId: `web-${props.bookId}-${bounded}-${Date.now()}`,
    progressUpdates: [{
      bookId: props.bookId,
      locator: currentLocator(),
      progressPercent: pct,
      currentChapterIndex: bounded,
      devicePlatform: 'WEB',
    }],
  };
  try {
    await http.post('/sync/push', payload);
  } catch {
    store.offlineQueue.enqueue('PROGRESS', `book-${props.bookId}`, payload);
    store.notify(`当前离线：进度已暂存本地队列（待补传 ${store.offlineQueue.size()} 条）`);
  }
}

async function runInBookSearch() {
  if (!bookSearchQuery.value.trim()) {
    bookSearchHits.value = [];
    return;
  }
  try {
    const { data } = await http.get(`/books/${props.bookId}/search?q=${encodeURIComponent(bookSearchQuery.value.trim())}`);
    if (data.code === 200) bookSearchHits.value = data.data || [];
  } catch {
    store.notify('书内搜索失败，请稍后重试');
  }
}

async function saveHighlightAnnotation() {
  if (!selectedQuote.value.trim()) return;
  const payload = {
    deviceId: store.deviceId,
    clientRequestId: `web-anno-${Date.now()}`,
    annotationChanges: [{
      uuid: `anno-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      bookId: props.bookId,
      chapterIndex: currentChapter.value,
      locatorRange: currentLocator(),
      quoteText: selectedQuote.value.trim(),
      noteContent: annotationNoteInput.value.trim(),
      color: highlightColor.value,
    }],
  };
  try {
    await http.post('/sync/push', payload);
    store.notify('已保存彩色划线与批注并同步云端');
  } catch {
    store.offlineQueue.enqueue('ANNOTATION', `anno-${Date.now()}`, payload);
    store.notify('当前离线：划线批注已暂存本地队列');
  }
  selectedQuote.value = '';
  annotationNoteInput.value = '';
}

function toggleWebTts() {
  if (ttsSpeaking.value) {
    ttsCtrl.stop();
    ttsSpeaking.value = false;
    return;
  }
  const text = currentChapterObj.value?.plainTextExcerpt || '';
  ttsSpeaking.value = ttsCtrl.start(text, () => {
    ttsSpeaking.value = false;
  });
  if (!ttsSpeaking.value) {
    store.notify('当前章节暂无可朗读文本');
  }
}

function cycleTtsRate() {
  ttsRate.value = ttsCtrl.cycleRate();
}

function togglePomodoro() {
  if (pomodoroView.value.phase === 'FOCUS') {
    pomodoroView.value = pomodoro.pause();
    if (pomodoroInterval) clearInterval(pomodoroInterval);
    pomodoroInterval = null;
    return;
  }
  if (pomodoroInterval) clearInterval(pomodoroInterval);
  pomodoroView.value = pomodoro.start();
  pomodoroInterval = setInterval(async () => {
    const res = pomodoro.tick(1);
    pomodoroView.value = res.snapshot;
    if (res.completedNow) {
      if (pomodoroInterval) clearInterval(pomodoroInterval);
      pomodoroInterval = null;
      try {
        const { data } = await http.post('/stats/pomodoro/complete', { focusMinutes: res.snapshot.focusMinutes });
        if (data.code === 200 && data.data?.unlockedFocusBadge) {
          store.notify('恭喜完成深度专注番茄钟，解锁「专注达人」成就徽章！');
        } else {
          store.notify(`已完成 ${res.snapshot.focusMinutes} 分钟深度专注阅读，时长已计入今日统计`);
        }
      } catch {
        store.notify(`已完成 ${res.snapshot.focusMinutes} 分钟专注阅读（离线状态下暂未上报云端）`);
      }
    }
  }, 1000);
}

async function toggleBookmark() {
  const title = currentChapterObj.value?.title || `第 ${currentChapter.value} 章`;
  try {
    const { data } = await http.post(`/books/${props.bookId}/bookmarks`, {
      chapterIndex: currentChapter.value,
      locator: currentLocator(),
      label: `${title} · 进度 ${readingProgressPct.value}%`,
    });
    if (data.code === 200) {
      const idx = bookmarks.value.findIndex((b) => b.id === data.data.id);
      if (idx >= 0) bookmarks.value[idx] = data.data;
      else bookmarks.value.unshift(data.data);
      store.notify(`已收藏书签：${title}`);
    }
  } catch {
    store.notify('添加书签失败，请检查网络连接');
  }
}

async function removeBookmark(bmId: number) {
  try {
    await http.delete(`/books/${props.bookId}/bookmarks/${bmId}`);
    bookmarks.value = bookmarks.value.filter((b) => b.id !== bmId);
  } catch {
    store.notify('删除书签失败，请稍后重试');
  }
}

function captureSelection() {
  const sel = window.getSelection()?.toString().trim() || '';
  if (sel.length > 0) {
    selectedQuote.value = sel;
  }
}

async function askAiCompanion(presetPrompt?: string) {
  const q = (presetPrompt || aiQuestion.value).trim();
  if (!q || aiLoading.value) return;
  aiQuestion.value = q;
  aiAnswer.value = '';
  aiCitations.value = [];
  aiLoading.value = true;
  try {
    await streamAiCompanion(
      {
        bookId: props.bookId,
        chapterIndex: currentChapter.value,
        sceneType: 'QA',
        quoteText: selectedQuote.value,
        question: q,
      },
      (event, data) => {
        if (event === 'meta') aiCitations.value = (data.citations as any[]) || [];
        if (event === 'delta') aiAnswer.value += String(data.content || '');
        if (event === 'error') aiAnswer.value = String(data.message || 'AI 服务暂不可用，配额已退还');
      }
    );
  } catch {
    aiAnswer.value = 'AI 伴读连接异常，请稍后重试。';
  } finally {
    aiLoading.value = false;
  }
}

async function convertAnswerToFlashcard() {
  if (!aiAnswer.value) return;
  try {
    await http.post('/review/cards', {
      bookId: props.bookId,
      cardType: 'QA',
      frontContent: (aiQuestion.value || selectedQuote.value || '阅读问答').slice(0, 1000),
      backContent: aiAnswer.value.slice(0, 1000),
    });
    await store.fetchTodayReview();
    store.notify('已加入 SM-2 记忆闪卡复习队列');
  } catch {
    store.notify('创建复习闪卡失败，请稍后重试');
  }
}

function cycleAmbience() {
  ambiencePreset.value = ambienceCtrl.cyclePreset();
  store.notify(`白噪音已切换：${AMBIENCE_PRESETS[ambiencePreset.value].label}`);
}

function updateAmbienceVolume(vol: number) {
  ambienceVolume.value = ambienceCtrl.setVolume(vol);
}

function setTheme(theme: ReaderThemeId) {
  store.saveReaderTheme({ theme });
}

function adjustFontSize(delta: number) {
  const next = Math.max(12, Math.min(30, store.readerTheme.fontSize + delta));
  store.saveReaderTheme({ fontSize: next });
}

function handleKeydown(e: KeyboardEvent) {
  const target = e.target as HTMLElement | null;
  const action = resolveReaderShortcut({
    key: e.key,
    ctrlKey: e.ctrlKey,
    metaKey: e.metaKey,
    altKey: e.altKey,
    targetTagName: target?.tagName,
    isContentEditable: target?.isContentEditable,
  });
  if (!action) return;
  e.preventDefault();
  switch (action) {
    case 'PREV_CHAPTER':
      syncProgress(currentChapter.value - 1);
      break;
    case 'NEXT_CHAPTER':
      syncProgress(currentChapter.value + 1);
      break;
    case 'TOGGLE_ZEN':
      zenMode.value = !zenMode.value;
      break;
    case 'CYCLE_THEME':
      setTheme(nextReaderTheme((store.readerTheme.theme as ReaderThemeId) || 'paper'));
      break;
    case 'FONT_INC':
      adjustFontSize(1);
      break;
    case 'FONT_DEC':
      adjustFontSize(-1);
      break;
    case 'ADD_BOOKMARK':
      toggleBookmark();
      break;
    case 'EXIT_OVERLAY':
      zenMode.value = false;
      showStylePanel.value = false;
      showShortcutHelp.value = false;
      showQuoteModal.value = false;
      showBookSearch.value = false;
      eyeCareVisible.value = false;
      break;
  }
}

watch(
  () => props.bookId,
  () => {
    initReader();
  }
);

onMounted(() => {
  initReader();
  window.addEventListener('keydown', handleKeydown);
});

onUnmounted(() => {
  window.removeEventListener('keydown', handleKeydown);
  ambienceCtrl.dispose();
  ttsCtrl.stop();
  engine?.destroy();
  engine = null;
  if (pomodoroInterval) clearInterval(pomodoroInterval);
  if (eyeCareTimer) clearTimeout(eyeCareTimer);
});
</script>

<template>
  <div
    class="h-screen flex flex-col transition-colors duration-200"
    :style="{ backgroundColor: activePalette.pageBg, color: activePalette.textColor }"
  >
    <!-- 顶部极细阅读进度条 -->
    <div class="h-1 w-full bg-black/10">
      <div class="h-full bg-emerald-600 transition-all duration-300" :style="{ width: readingProgressPct + '%' }" />
    </div>

    <!-- 顶部工具栏（专注模式下精简） -->
    <header
      class="h-12 px-4 border-b flex items-center justify-between text-xs"
      :style="{ backgroundColor: activePalette.chromeBg, borderColor: activePalette.borderColor }"
    >
      <div class="flex items-center gap-3">
        <button class="font-semibold hover:underline" @click="emit('back')">← 返回书架</button>
        <span class="opacity-70">进度 {{ readingProgressPct }}%</span>
      </div>

      <div class="flex items-center gap-2">
        <button class="px-2.5 py-1 border rounded" @click="showBookSearch = !showBookSearch">书内搜索</button>
        <button class="px-2.5 py-1 border rounded" @click="togglePomodoro">
          🍅 {{ pomodoroView.phase === 'FOCUS' ? pomodoroView.formattedTime : '番茄专注' }}
        </button>
        <button class="px-2.5 py-1 border rounded" @click="toggleWebTts">
          {{ ttsSpeaking ? '■ 停止听书' : '▶ 听书' }}
        </button>
        <button v-if="ttsSpeaking" class="px-2 py-1 border rounded" @click="cycleTtsRate">{{ ttsRate }}x</button>
        <button class="px-2.5 py-1 border rounded" @click="toggleBookmark">★ 书签({{ bookmarks.length }})</button>
        <button class="px-2.5 py-1 border rounded" @click="showBookmarks = !showBookmarks">书签夹</button>
        <button class="px-2.5 py-1 border rounded" @click="cycleAmbience">
          音景：{{ AMBIENCE_PRESETS[ambiencePreset].label }}
        </button>
        <input
          v-if="ambiencePreset !== 'off'"
          type="range"
          min="0"
          max="1"
          step="0.05"
          :value="ambienceVolume"
          class="w-16"
          aria-label="白噪音音量"
          @input="updateAmbienceVolume(Number(($event.target as HTMLInputElement).value))"
        />
        <button class="px-2.5 py-1 border rounded" @click="showStylePanel = !showStylePanel">排版与主题</button>
        <button class="px-2.5 py-1 border rounded" @click="zenMode = !zenMode">
          {{ zenMode ? '退出专注(F)' : '专注模式(F)' }}
        </button>
        <button class="px-2 py-1 border rounded" title="查看快捷键" @click="showShortcutHelp = !showShortcutHelp">?</button>
      </div>
    </header>

    <!-- 排版与护眼主题浮层 -->
    <div
      v-if="showStylePanel"
      class="px-5 py-3 border-b flex flex-wrap items-center gap-5 text-xs"
      :style="{ backgroundColor: activePalette.chromeBg, borderColor: activePalette.borderColor }"
    >
      <div class="flex items-center gap-1.5">
        <span>主题(T)：</span>
        <button
          v-for="(pal, key) in READER_THEME_PALETTES"
          :key="key"
          class="px-2.5 py-1 rounded border"
          :class="store.readerTheme.theme === key ? 'ring-2 ring-emerald-500 font-bold' : ''"
          :style="{ backgroundColor: pal.pageBg, color: pal.textColor }"
          @click="setTheme(key as ReaderThemeId)"
        >
          {{ pal.name }}
        </button>
      </div>
      <div class="flex items-center gap-2">
        <span>字号(+/-)：{{ store.readerTheme.fontSize }}px</span>
        <button class="px-2 py-0.5 border rounded" @click="adjustFontSize(-1)">A-</button>
        <button class="px-2 py-0.5 border rounded" @click="adjustFontSize(1)">A+</button>
      </div>
      <label class="flex items-center gap-1.5">
        <input
          type="checkbox"
          :checked="store.readerTheme.dualColumn"
          @change="store.saveReaderTheme({ dualColumn: !store.readerTheme.dualColumn })"
        />
        双栏书籍排版
      </label>
      <label class="flex items-center gap-1.5">
        <input
          type="checkbox"
          :checked="store.readerTheme.dyslexiaFriendly"
          @change="store.saveReaderTheme({ dyslexiaFriendly: !store.readerTheme.dyslexiaFriendly })"
        />
        阅读障碍友好（宽字距）
      </label>
    </div>

    <div class="flex-1 grid grid-cols-12 overflow-hidden">
      <!-- 左侧目录与书签夹 -->
      <aside
        v-if="!zenMode"
        class="col-span-2 border-r p-3 overflow-auto"
        :style="{ backgroundColor: activePalette.chromeBg, borderColor: activePalette.borderColor }"
      >
        <h4 class="font-bold text-sm mb-2">{{ showBookmarks ? '跨端书签夹' : '目录结构' }}</h4>
        <ul v-if="!showBookmarks" class="space-y-1 text-xs">
          <li
            v-for="ch in chapters"
            :key="ch.chapterIndex"
            class="p-1.5 rounded cursor-pointer transition-colors"
            :class="ch.chapterIndex === currentChapter ? 'bg-emerald-600/15 font-bold' : 'hover:bg-black/5'"
            @click="syncProgress(ch.chapterIndex)"
          >
            {{ ch.title }}
          </li>
        </ul>
        <ul v-else class="space-y-2 text-xs">
          <li v-if="bookmarks.length === 0" class="opacity-60">暂无书签，按 B 键可快速收藏当前页。</li>
          <li v-for="bm in bookmarks" :key="bm.id" class="p-2 rounded border flex justify-between items-center gap-1">
            <button class="text-left hover:underline" @click="syncProgress(bm.chapterIndex)">{{ bm.label }}</button>
            <button class="opacity-60 hover:text-red-500" @click="removeBookmark(bm.id)">×</button>
          </li>
        </ul>
      </aside>

      <!-- 中央沉浸正文 -->
      <main
        class="p-8 overflow-auto transition-all"
        :class="zenMode ? 'col-span-12 max-w-3xl mx-auto w-full' : 'col-span-7'"
        :style="{
          fontSize: store.readerTheme.fontSize + 'px',
          lineHeight: store.readerTheme.lineHeight,
          letterSpacing: store.readerTheme.dyslexiaFriendly ? '0.1em' : 'normal',
          columnCount: store.readerTheme.dualColumn && !zenMode ? 2 : 1,
          columnGap: '2.5rem',
        }"
      >
        <div v-if="recap?.showRecap" class="mb-4 p-3 bg-amber-500/15 border border-amber-500/40 rounded-lg text-xs">
          <strong>72h 久别重读 · 前情回顾：</strong>
          <span v-for="(pt, idx) in recap.recapPoints" :key="idx">{{ pt }}；</span>
          <button class="ml-2 underline" @click="recap.showRecap = false">我知道了</button>
        </div>

        <!-- 书内全章节检索浮条 -->
        <div v-if="showBookSearch" class="mb-4 p-3 border rounded-lg bg-white/90 text-slate-900 text-xs space-y-2">
          <div class="flex gap-2">
            <input
              v-model="bookSearchQuery"
              placeholder="输入关键词检索本书全章节并高亮片段跳转..."
              class="flex-1 border rounded px-2.5 py-1"
              @keyup.enter="runInBookSearch"
            />
            <button class="px-3 py-1 bg-slate-900 text-white rounded" @click="runInBookSearch">检索</button>
            <button class="px-2 py-1 border rounded" @click="showBookSearch = false">关闭</button>
          </div>
          <ul v-if="bookSearchHits.length > 0" class="max-h-36 overflow-auto space-y-1">
            <li
              v-for="hit in bookSearchHits"
              :key="hit.chapterIndex"
              class="p-1.5 rounded hover:bg-slate-100 cursor-pointer"
              @click="syncProgress(hit.chapterIndex); showBookSearch = false"
            >
              <strong>{{ hit.chapterTitle }}</strong>（命中 {{ hit.matchCount }} 处）：{{ hit.snippet }}
            </li>
          </ul>
        </div>

        <!-- 划词快捷浮条（含多色划线批注输入、AI 解释与金句卡片） -->
        <div
          v-if="selectedQuote"
          class="mb-4 p-3 rounded-lg bg-slate-900 text-white text-xs space-y-2"
        >
          <div class="flex flex-wrap items-center justify-between gap-2">
            <span class="truncate max-w-md">已选摘录：“{{ selectedQuote }}”</span>
            <div class="flex items-center gap-1.5">
              <button
                v-for="c in (['YELLOW', 'GREEN', 'BLUE', 'PINK'] as const)"
                :key="c"
                class="w-4 h-4 rounded-full border"
                :class="highlightColor === c ? 'ring-2 ring-white' : ''"
                :style="{ backgroundColor: c === 'YELLOW' ? '#FDE047' : c === 'GREEN' ? '#86EFAC' : c === 'BLUE' ? '#93C5FD' : '#F9A8D4' }"
                @click="highlightColor = c"
              />
              <button class="px-2 py-1 bg-emerald-600 rounded" @click="askAiCompanion('请结合上下文深入解释这段话')">AI 解释</button>
              <button class="px-2 py-1 bg-indigo-600 rounded" @click="showQuoteModal = true">生成金句卡</button>
              <button class="px-2 py-1 bg-slate-700 rounded" @click="selectedQuote = ''">清除</button>
            </div>
          </div>
          <div class="flex gap-2">
            <input
              v-model="annotationNoteInput"
              placeholder="写下你的想法（支持 #标签 与 [[双链概念]] 自动入星图）..."
              class="flex-1 rounded px-2 py-1 text-slate-900"
              @keyup.enter="saveHighlightAnnotation"
            />
            <button class="px-3 py-1 bg-amber-400 text-slate-950 font-semibold rounded" @click="saveHighlightAnnotation">保存批注</button>
          </div>
        </div>

        <div @mouseup="captureSelection">
          <h2 class="text-2xl font-bold mb-5">{{ currentChapterObj?.title || '加载中...' }}</h2>
          <p class="whitespace-pre-line">{{ currentChapterObj?.plainTextExcerpt || '正在加载章节内容...' }}</p>
        </div>

        <footer
          class="mt-10 pt-4 border-t text-xs flex items-center justify-between"
          :style="{ borderColor: activePalette.borderColor, color: activePalette.mutedColor }"
        >
          <div class="flex gap-2">
            <button class="px-2.5 py-1 border rounded disabled:opacity-40" :disabled="currentChapter <= 1" @click="syncProgress(currentChapter - 1)">← 上一章(K)</button>
            <button class="px-2.5 py-1 border rounded disabled:opacity-40" :disabled="currentChapter >= chapters.length" @click="syncProgress(currentChapter + 1)">下一章(J) →</button>
          </div>
          <span>第 {{ currentChapter }} / {{ chapters.length }} 章 · 本章约 {{ recap?.chapterRemainMinutes ?? estimateRemainingMinutes(3000, 30, 350) }} 分钟</span>
        </footer>
      </main>

      <!-- 右侧 AI 伴读抽屉 -->
      <aside
        v-if="!zenMode"
        class="col-span-3 border-l p-4 flex flex-col"
        :style="{ backgroundColor: activePalette.chromeBg, borderColor: activePalette.borderColor }"
      >
        <div class="flex items-center justify-between mb-2">
          <h4 class="font-bold text-sm">AI 智能伴读（防幻觉 RAG）</h4>
          <span v-if="aiLoading" class="text-[11px] text-emerald-600 animate-pulse">流式生成中...</span>
        </div>

        <div class="flex flex-wrap gap-1.5 mb-2">
          <button
            v-for="prompt in quickPrompts"
            :key="prompt"
            class="px-2 py-1 text-[11px] border rounded-full hover:bg-black/5"
            @click="askAiCompanion(prompt)"
          >
            {{ prompt }}
          </button>
        </div>

        <div class="flex-1 overflow-auto text-sm bg-black/5 rounded p-3 whitespace-pre-wrap">
          {{ aiAnswer || '选中正文段落或点击上方快捷提问，系统将基于本书原文切片流式作答并附章节出处。' }}
        </div>

        <div v-if="aiCitations.length > 0" class="mt-2 text-[11px] opacity-75">
          引用来源：{{ aiCitations.map((c) => `第${c.chapterIndex}章`).join('、') }}
        </div>

        <div v-if="aiAnswer" class="mt-2 flex gap-2">
          <button class="px-3 py-1 bg-indigo-600 text-white text-xs rounded" @click="convertAnswerToFlashcard">一键转为 SM-2 闪卡</button>
          <button class="px-3 py-1 border text-xs rounded" @click="showQuoteModal = true">生成分享金句卡</button>
        </div>

        <div class="mt-3 flex gap-2">
          <input
            v-model="aiQuestion"
            placeholder="就本书内容向 AI 提问..."
            class="flex-1 border rounded px-2 py-1.5 text-xs bg-white text-slate-900"
            @keyup.enter="askAiCompanion()"
          />
          <button class="px-3 py-1.5 bg-blue-600 text-white text-xs rounded disabled:opacity-50" :disabled="aiLoading" @click="askAiCompanion()">
            发送
          </button>
        </div>
      </aside>
    </div>

    <!-- 45 分钟护眼轻提醒 -->
    <div v-if="eyeCareVisible" class="fixed inset-0 bg-black/50 flex items-center justify-center z-50">
      <div class="bg-white text-slate-900 rounded-xl p-6 max-w-sm shadow-2xl space-y-3">
        <h3 class="font-bold text-base">护眼轻提醒</h3>
        <p class="text-sm text-slate-600">您已连续专注阅读 45 分钟，建议远眺窗外放松双眼 2 分钟。</p>
        <div class="flex justify-end gap-2 text-xs">
          <button class="px-3 py-1.5 border rounded" @click="eyeCareVisible = false; scheduleEyeCareReminder(15)">15 分钟后再提醒</button>
          <button class="px-3 py-1.5 bg-emerald-600 text-white rounded" @click="eyeCareVisible = false; scheduleEyeCareReminder(45)">已休息，继续阅读</button>
        </div>
      </div>
    </div>

    <!-- 客户端书摘金句卡片预览弹窗 -->
    <div v-if="showQuoteModal" class="fixed inset-0 bg-black/50 flex items-center justify-center z-50" @click.self="showQuoteModal = false">
      <div class="bg-white text-slate-900 rounded-xl p-5 max-w-2xl w-full shadow-2xl space-y-3">
        <div class="flex items-center justify-between">
          <h3 class="font-bold text-sm">客户端书摘金句卡片（本地零上传渲染）</h3>
          <button class="text-xs underline" @click="showQuoteModal = false">关闭</button>
        </div>
        <div class="flex gap-2 text-xs">
          <button
            v-for="tpl in (['minimalWhite', 'parchment', 'midnightDark', 'inkTeal'] as QuoteTemplateKey[])"
            :key="tpl"
            class="px-2.5 py-1 border rounded"
            :class="quoteTemplate === tpl ? 'bg-slate-900 text-white' : ''"
            @click="quoteTemplate = tpl"
          >
            {{ tpl }}
          </button>
        </div>
        <div class="overflow-auto border rounded-lg p-2 flex justify-center bg-slate-100" v-html="quoteCardSvg" />
      </div>
    </div>

    <!-- 快捷键帮助面板 -->
    <div v-if="showShortcutHelp" class="fixed bottom-4 left-4 bg-slate-900 text-white text-xs p-4 rounded-xl shadow-xl space-y-1 z-40">
      <div class="font-bold mb-1">阅读器快捷键指南</div>
      <div>← / K：上一章　|　→ / J：下一章</div>
      <div>F：切换沉浸专注模式　|　T：循环切换护眼主题</div>
      <div>+ / -：调整正文字号　|　B：一键添加书签　|　Esc：关闭浮层</div>
    </div>
  </div>
</template>
