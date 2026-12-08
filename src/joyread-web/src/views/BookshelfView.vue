<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted } from 'vue';
import { useJoyReadStore } from '@/stores/useJoyReadStore';
import { http } from '@/api/http';

const store = useJoyReadStore();
const emit = defineEmits<{ (e: 'open-book', bookId: number): void }>();

const showCommandPalette = ref(false);
const searchQuery = ref('');
const searchHits = ref<{ books: any[]; annotations: any[] }>({ books: [], annotations: [] });
const selectedHitIdx = ref(0);
const clipperUrl = ref('');
const showClipper = ref(false);
const activeStatus = ref<string>('ALL');
const isDragOver = ref(false);
let dragDepth = 0;
let searchSeq = 0;
let searchTimer: ReturnType<typeof setTimeout> | null = null;

const statusLabels: Record<string, string> = {
  ALL: '全部书籍',
  READING: '正在精读',
  WANT: '想读清单',
  FINISHED: '已读完',
  RECYCLE: '回收站 (30天)',
};

const filteredBooks = computed(() => {
  if (activeStatus.value === 'RECYCLE') return store.recycleBin;
  return store.bookshelf.filter((b) => activeStatus.value === 'ALL' || b.readStatus === activeStatus.value);
});

function handleKeydown(e: KeyboardEvent) {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault();
    showCommandPalette.value = !showCommandPalette.value;
    selectedHitIdx.value = 0;
    return;
  }
  if (!showCommandPalette.value) return;
  if (e.key === 'Escape') {
    showCommandPalette.value = false;
  } else if (e.key === 'ArrowDown' && searchHits.value.books.length > 0) {
    e.preventDefault();
    selectedHitIdx.value = (selectedHitIdx.value + 1) % searchHits.value.books.length;
  } else if (e.key === 'ArrowUp' && searchHits.value.books.length > 0) {
    e.preventDefault();
    selectedHitIdx.value = (selectedHitIdx.value - 1 + searchHits.value.books.length) % searchHits.value.books.length;
  } else if (e.key === 'Enter' && searchHits.value.books[selectedHitIdx.value]) {
    const hit = searchHits.value.books[selectedHitIdx.value];
    showCommandPalette.value = false;
    emit('open-book', hit.id);
  }
}

function onSearchInput() {
  if (searchTimer) clearTimeout(searchTimer);
  searchTimer = setTimeout(runGlobalSearch, 180);
}

async function runGlobalSearch() {
  const q = searchQuery.value.trim();
  const currentSeq = ++searchSeq;
  if (!q) {
    searchHits.value = { books: [], annotations: [] };
    return;
  }
  try {
    const { data } = await http.get(`/search/global?q=${encodeURIComponent(q)}`);
    if (currentSeq === searchSeq && data.code === 200) {
      searchHits.value = data.data;
      selectedHitIdx.value = 0;
    }
  } catch {
    if (currentSeq === searchSeq) {
      store.notify('检索失败，请检查登录状态或网络连接');
    }
  }
}

async function submitClipper() {
  if (!clipperUrl.value.trim()) return;
  try {
    await store.clipWebArticle(clipperUrl.value.trim(), `<article>已剪藏自 ${clipperUrl.value.trim()}</article>`);
    clipperUrl.value = '';
    showClipper.value = false;
  } catch (err: any) {
    store.notify(err?.response?.data?.message || '网页剪藏失败，请检查链接格式');
  }
}

function handleDragEnter() {
  dragDepth += 1;
  isDragOver.value = true;
}

function handleDragLeave() {
  dragDepth = Math.max(0, dragDepth - 1);
  if (dragDepth === 0) isDragOver.value = false;
}

function arrayBufferToBase64(buf: ArrayBuffer): string {
  const bytes = new Uint8Array(buf);
  let binary = '';
  const chunkSize = 0x8000;
  for (let i = 0; i < bytes.length; i += chunkSize) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunkSize));
  }
  return btoa(binary);
}

async function computeSha256Hex(buf: ArrayBuffer): Promise<string> {
  const hashBuf = await crypto.subtle.digest('SHA-256', buf);
  return Array.from(new Uint8Array(hashBuf))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

async function handleFileDrop(e: DragEvent) {
  dragDepth = 0;
  isDragOver.value = false;
  const file = e.dataTransfer?.files?.[0];
  if (!file) return;
  const ext = file.name.split('.').pop()?.toUpperCase() || '';
  if (!['EPUB', 'PDF', 'TXT'].includes(ext)) {
    store.notify(`暂不支持 ${ext} 格式，请拖入 EPUB / PDF / TXT 电子书`);
    return;
  }
  store.notify(`正在计算《${file.name}》SHA-256 并上传解析...`);
  try {
    const buf = await file.arrayBuffer();
    const fileHash = await computeSha256Hex(buf);
    const { data: pre } = await http.post('/books/pre-upload', {
      filename: file.name,
      format: ext,
      fileHash,
      fileSize: file.size,
    });
    if (pre.code !== 200) {
      store.notify(pre.message || '预上传失败');
      return;
    }
    if (!pre.data.instantHit) {
      await http.post(`/books/${pre.data.bookId}/complete`, {
        contentBase64: arrayBufferToBase64(buf),
      });
    }
    await store.fetchBookshelf();
    store.notify(pre.data.instantHit ? `《${file.name}》命中秒传，已加入书架` : `《${file.name}》上传解析完成`);
  } catch (err: any) {
    store.notify(err?.response?.data?.message || `导入《${file.name}》失败`);
  }
}

onMounted(() => window.addEventListener('keydown', handleKeydown));
onUnmounted(() => {
  window.removeEventListener('keydown', handleKeydown);
  if (searchTimer) clearTimeout(searchTimer);
});
</script>

<template>
  <section
    class="p-6 bg-slate-50 min-h-screen transition-colors"
    :class="isDragOver ? 'ring-4 ring-inset ring-emerald-500 bg-emerald-50/40' : ''"
    @dragenter.prevent="handleDragEnter"
    @dragover.prevent
    @dragleave="handleDragLeave"
    @drop.prevent="handleFileDrop"
  >
    <!-- 顶部全局搜索与网页剪藏栏 -->
    <header class="flex items-center gap-3 mb-5">
      <button class="flex-1 text-left px-4 py-2.5 bg-white border rounded-lg text-slate-500 hover:border-slate-400" @click="showCommandPalette = true">
        搜索书名、章节、历史划线或闪卡... <kbd class="float-right text-xs bg-slate-100 px-2 py-0.5 rounded">Ctrl + K</kbd>
      </button>
      <button class="px-4 py-2.5 bg-emerald-600 text-white rounded-lg font-medium hover:bg-emerald-700" @click="showClipper = !showClipper">
        网页长文剪藏
      </button>
    </header>

    <!-- 拖拽导入提示横幅 -->
    <div v-if="isDragOver" class="mb-4 p-4 border-2 border-dashed border-emerald-500 rounded-xl text-center text-sm text-emerald-700 bg-white">
      松开鼠标即可导入本地 EPUB / PDF / TXT 电子书（支持 SHA-256 秒传去重）
    </div>

    <!-- 最近在读一键续读 Hero 卡片 -->
    <div
      v-if="store.recentBook && activeStatus !== 'RECYCLE'"
      class="mb-5 p-5 rounded-xl bg-slate-900 text-white flex flex-wrap items-center justify-between gap-4 shadow-sm"
    >
      <div>
        <div class="text-xs text-emerald-400 font-medium mb-1">最近在读 · 跨端实时续读</div>
        <h2 class="text-lg font-bold">{{ store.recentBook.book.title }}</h2>
        <p class="text-xs text-slate-300 mt-1">{{ store.recentBook.book.author }} · {{ store.recentBook.book.format }} · 今日待复习闪卡 {{ store.dueCardCount }} 张</p>
      </div>
      <button
        class="px-5 py-2.5 bg-emerald-500 hover:bg-emerald-400 text-slate-950 font-semibold rounded-lg text-sm"
        @click="emit('open-book', store.recentBook.bookId)"
      >
        立即续读 →
      </button>
    </div>

    <div v-if="showClipper" class="mb-4 p-4 bg-white border rounded-xl flex gap-2">
      <input v-model="clipperUrl" placeholder="粘贴公众号 / 技术博客 URL（自动去广告转 EPUB）" class="flex-1 border rounded px-3 py-1.5 text-sm" @keyup.enter="submitClipper" />
      <button class="px-4 py-1.5 bg-emerald-600 text-white rounded text-sm" @click="submitClipper">剪藏入库</button>
    </div>

    <!-- 书架分组与回收站标签 -->
    <div class="flex flex-wrap gap-2 mb-4">
      <button
        v-for="st in ['ALL', 'READING', 'WANT', 'FINISHED', 'RECYCLE']"
        :key="st"
        class="px-3.5 py-1.5 rounded-full text-xs border transition-colors"
        :class="activeStatus === st ? 'bg-slate-900 text-white border-slate-900' : 'bg-white text-slate-700 hover:bg-slate-100'"
        @click="activeStatus = st"
      >
        {{ statusLabels[st] }}
        <span v-if="st === 'RECYCLE' && store.recycleBin.length > 0" class="ml-1">({{ store.recycleBin.length }})</span>
      </button>
    </div>

    <!-- 书架网格 -->
    <div v-if="filteredBooks.length === 0" class="p-12 text-center bg-white border rounded-xl text-sm text-slate-500">
      {{ activeStatus === 'RECYCLE' ? '回收站为空，无已删除书籍。' : '当前分类暂无书籍，可直接拖入本地 EPUB/PDF/TXT 文件或使用网页剪藏导入。' }}
    </div>
    <div v-else class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
      <article
        v-for="item in filteredBooks"
        :key="item.bookId"
        class="bg-white border rounded-xl p-4 flex flex-col justify-between hover:shadow-md transition-shadow"
      >
        <div>
          <span class="text-xs px-2 py-0.5 bg-slate-100 rounded">{{ item.book.format }} · {{ item.readStatus }}</span>
          <h3 class="mt-2 font-bold text-slate-900 cursor-pointer hover:text-blue-600" @click="emit('open-book', item.bookId)">
            {{ item.book.title }}
          </h3>
          <p class="text-xs text-slate-500 mt-1">{{ item.book.author }} · {{ item.categoryName }}</p>
        </div>
        <div class="mt-4 flex justify-between items-center text-xs">
          <template v-if="activeStatus === 'RECYCLE'">
            <button class="text-emerald-600 font-semibold hover:underline" @click="store.restoreBookFromBin(item.bookId, item.book.title)">
              一键无损恢复
            </button>
            <span class="text-slate-400">保留 30 天</span>
          </template>
          <template v-else>
            <button class="text-blue-600 font-semibold hover:underline" @click="emit('open-book', item.bookId)">继续阅读</button>
            <button class="text-slate-400 hover:text-red-500" @click="store.softDeleteBookWithUndo(item.bookId, item.book.title)">移入回收站</button>
          </template>
        </div>
      </article>
    </div>

    <!-- Ctrl+K 命令面板（支持方向键选择与回车直达） -->
    <div v-if="showCommandPalette" class="fixed inset-0 bg-black/40 flex items-start justify-center pt-24 z-50" @click.self="showCommandPalette = false">
      <div class="bg-white w-[560px] rounded-xl p-4 shadow-2xl">
        <input
          v-model="searchQuery"
          autofocus
          placeholder="Ctrl+K 全局检索书籍与历史批注（↑/↓ 切换，Enter 直达，Esc 关闭）..."
          class="w-full border rounded px-3 py-2 mb-3 text-sm"
          @input="onSearchInput"
        />
        <div class="text-xs text-slate-500 mb-2">匹配书籍 ({{ searchHits.books.length }}) · 匹配批注 ({{ searchHits.annotations.length }})</div>
        <ul class="space-y-1 max-h-60 overflow-auto text-sm">
          <li
            v-for="(b, idx) in searchHits.books"
            :key="b.id"
            class="p-2 rounded cursor-pointer flex justify-between"
            :class="idx === selectedHitIdx ? 'bg-slate-900 text-white' : 'hover:bg-slate-100'"
            @click="showCommandPalette = false; emit('open-book', b.id)"
          >
            <span>{{ b.title }}</span>
            <span class="text-xs opacity-75">{{ b.author }}</span>
          </li>
        </ul>
      </div>
    </div>
  </section>
</template>
