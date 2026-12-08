import { defineStore } from 'pinia';
import { ref, computed } from 'vue';
import { http } from '@/api/http';
import { UndoQueueManager } from '@/core/undo-queue';
import type { BookshelfEntry, ReaderThemeConfig, ReviewCardItem, UserProfile } from '@/types/models';

const PREFS_STORAGE_KEY = 'joyread_reader_prefs_v1';

function loadSavedTheme(): ReaderThemeConfig {
  const fallback: ReaderThemeConfig = {
    theme: 'paper',
    fontSize: 17,
    lineHeight: 1.85,
    fontFamily: 'Noto Serif SC, Songti SC, serif',
    dyslexiaFriendly: false,
    dualColumn: false,
  };
  try {
    const raw = localStorage.getItem(PREFS_STORAGE_KEY);
    if (!raw) return fallback;
    return { ...fallback, ...JSON.parse(raw) };
  } catch {
    return fallback;
  }
}

export const useJoyReadStore = defineStore('joyread', () => {
  const user = ref<UserProfile | null>(null);
  const bookshelf = ref<BookshelfEntry[]>([]);
  const recycleBin = ref<BookshelfEntry[]>([]);
  const dueCards = ref<ReviewCardItem[]>([]);
  const syncCursor = ref<number>(0);
  const undoToast = ref<{ id: string; label: string } | null>(null);
  const statusBanner = ref<string | null>(null);
  const undoManager = new UndoQueueManager(5000);

  const readerTheme = ref<ReaderThemeConfig>(loadSavedTheme());

  const isAdmin = computed(() => user.value?.role === 'ADMIN');
  const dueCardCount = computed(() => dueCards.value.length);
  const recentBook = computed(() =>
    bookshelf.value.find((b) => b.readStatus === 'READING') || bookshelf.value[0] || null
  );

  function notify(message: string) {
    statusBanner.value = message;
    setTimeout(() => {
      if (statusBanner.value === message) statusBanner.value = null;
    }, 3000);
  }

  async function saveReaderTheme(patch: Partial<ReaderThemeConfig>) {
    readerTheme.value = { ...readerTheme.value, ...patch };
    try {
      localStorage.setItem(PREFS_STORAGE_KEY, JSON.stringify(readerTheme.value));
    } catch {
      // ignore storage quota errors
    }
    try {
      await http.put('/user/preferences', readerTheme.value);
    } catch {
      // offline-first: local preference already applied
    }
  }

  async function login(email: string, password: string) {
    const { data } = await http.post('/auth/login', {
      email,
      password,
      platform: 'WEB',
      deviceName: navigator.userAgent.slice(0, 32),
    });
    if (data.code === 200) {
      localStorage.setItem('joyread_access_token', data.data.accessToken);
      localStorage.setItem('joyread_refresh_token', data.data.refreshToken);
      user.value = data.data.user;
      await Promise.all([fetchBookshelf(), fetchTodayReview(), syncRemotePreferences()]);
    }
    return data;
  }

  async function syncRemotePreferences() {
    try {
      const { data } = await http.get('/user/preferences');
      if (data.code === 200 && data.data) {
        readerTheme.value = { ...readerTheme.value, ...data.data };
        localStorage.setItem(PREFS_STORAGE_KEY, JSON.stringify(readerTheme.value));
      }
    } catch {
      // keep local prefs
    }
  }

  async function fetchBookshelf() {
    const [activeRes, binRes] = await Promise.all([
      http.get('/bookshelf'),
      http.get('/bookshelf?deleted=true'),
    ]);
    if (activeRes.data.code === 200) bookshelf.value = activeRes.data.data;
    if (binRes.data.code === 200) recycleBin.value = binRes.data.data;
  }

  async function fetchTodayReview() {
    const { data } = await http.get('/review/today');
    if (data.code === 200) dueCards.value = data.data;
  }

  async function clipWebArticle(url: string, html: string) {
    const { data } = await http.post('/clipper/import', { url, html });
    if (data.code === 200) {
      await fetchBookshelf();
      notify('网页长文已去广告转 EPUB 并入库书架');
    }
    return data;
  }

  /** UX-02: 乐观软删 + 5 秒底部 Toast 撤销安全网，超时后调用 DELETE /api/v1/books/{id} */
  function softDeleteBookWithUndo(bookId: number, title: string) {
    const snapshot = [...bookshelf.value];
    const target = bookshelf.value.find((item) => item.bookId === bookId);
    bookshelf.value = bookshelf.value.filter((item) => item.bookId !== bookId);
    const opId = `del-book-${bookId}`;
    undoToast.value = { id: opId, label: `已将《${title}》移入回收站（30 天内可无损恢复）` };
    undoManager.enqueue(
      opId,
      undoToast.value.label,
      async () => {
        undoToast.value = null;
        if (target) recycleBin.value = [target, ...recycleBin.value];
        await http.delete(`/books/${bookId}`);
      },
      () => {
        bookshelf.value = snapshot;
        undoToast.value = null;
        notify(`已撤销删除《${title}》`);
      }
    );
  }

  async function restoreBookFromBin(bookId: number, title: string) {
    await http.post(`/books/${bookId}/restore`);
    await fetchBookshelf();
    notify(`已从回收站无损恢复《${title}》`);
  }

  function triggerUndo() {
    if (undoToast.value) undoManager.undo(undoToast.value.id);
  }

  return {
    user,
    bookshelf,
    recycleBin,
    dueCards,
    syncCursor,
    readerTheme,
    undoToast,
    statusBanner,
    isAdmin,
    dueCardCount,
    recentBook,
    notify,
    saveReaderTheme,
    login,
    fetchBookshelf,
    fetchTodayReview,
    clipWebArticle,
    softDeleteBookWithUndo,
    restoreBookFromBin,
    triggerUndo,
  };
});
