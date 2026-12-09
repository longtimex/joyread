import { defineStore } from 'pinia';
import { ref, computed } from 'vue';
import { http } from '@/api/http';
import { UndoQueueManager } from '@/core/undo-queue';
import { WebOfflineSyncQueue } from '@/core/offline-sync-queue';
import type { BookshelfEntry, ReaderThemeConfig, ReviewCardItem, UserProfile } from '@/types/models';

const PREFS_STORAGE_KEY = 'joyread_reader_prefs_v1';
const DEVICE_ID_STORAGE_KEY = 'joyread_device_id';

function getOrCreateDeviceId(): string {
  try {
    const existing = localStorage.getItem(DEVICE_ID_STORAGE_KEY);
    if (existing) return existing;
    const created = `web-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
    localStorage.setItem(DEVICE_ID_STORAGE_KEY, created);
    return created;
  } catch {
    return 'web-browser';
  }
}

function pickThemeConfig(raw: Record<string, unknown>, base: ReaderThemeConfig): ReaderThemeConfig {
  const validThemes = new Set(['paper', 'day', 'sepia', 'dark']);
  return {
    theme: typeof raw.theme === 'string' && validThemes.has(raw.theme) ? (raw.theme as ReaderThemeConfig['theme']) : base.theme,
    fontSize: typeof raw.fontSize === 'number' && Number.isFinite(raw.fontSize) ? raw.fontSize : base.fontSize,
    lineHeight: typeof raw.lineHeight === 'number' && Number.isFinite(raw.lineHeight) ? raw.lineHeight : base.lineHeight,
    fontFamily: typeof raw.fontFamily === 'string' && raw.fontFamily.trim() ? raw.fontFamily : base.fontFamily,
    dyslexiaFriendly: typeof raw.dyslexiaFriendly === 'boolean' ? raw.dyslexiaFriendly : base.dyslexiaFriendly,
    dualColumn: typeof raw.dualColumn === 'boolean' ? raw.dualColumn : base.dualColumn,
  };
}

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
    return pickThemeConfig(JSON.parse(raw), fallback);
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
  const offlineQueue = new WebOfflineSyncQueue();
  const deviceId = ref<string>(getOrCreateDeviceId());
  let bannerTimer: ReturnType<typeof setTimeout> | null = null;

  const readerTheme = ref<ReaderThemeConfig>(loadSavedTheme());

  const isAdmin = computed(() => user.value?.role === 'ADMIN');
  const isAuthenticated = computed(() => !!user.value || !!localStorage.getItem('joyread_access_token'));
  const dueCardCount = computed(() => dueCards.value.length);
  const recentBook = computed(() =>
    bookshelf.value.find((b) => b.readStatus === 'READING') || bookshelf.value[0] || null
  );

  function notify(message: string) {
    statusBanner.value = message;
    if (bannerTimer) clearTimeout(bannerTimer);
    bannerTimer = setTimeout(() => {
      statusBanner.value = null;
      bannerTimer = null;
    }, 3000);
  }

  async function saveReaderTheme(patch: Partial<ReaderThemeConfig>) {
    readerTheme.value = pickThemeConfig({ ...readerTheme.value, ...patch }, readerTheme.value);
    try {
      localStorage.setItem(PREFS_STORAGE_KEY, JSON.stringify(readerTheme.value));
    } catch {
      // ignore storage quota errors
    }
    try {
      await http.put('/user/preferences', patch);
    } catch {
      // offline-first: local preference already applied
    }
  }

  async function login(email: string, password: string) {
    const { data } = await http.post('/auth/login', {
      email,
      password,
      deviceId: deviceId.value,
      platform: 'WEB',
      deviceName: typeof navigator !== 'undefined' ? navigator.userAgent.slice(0, 32) : 'Web-Browser',
    });
    if (data.code === 200) {
      localStorage.setItem('joyread_access_token', data.data.accessToken);
      localStorage.setItem('joyread_refresh_token', data.data.refreshToken);
      if (data.data.deviceId) {
        deviceId.value = data.data.deviceId;
        localStorage.setItem(DEVICE_ID_STORAGE_KEY, data.data.deviceId);
      }
      user.value = data.data.user;
      await Promise.all([fetchBookshelf(), fetchTodayReview(), syncRemotePreferences()]);
      await flushOfflineQueue();
    }
    return data;
  }

  async function register(email: string, password: string, nickname: string) {
    const { data } = await http.post('/auth/register', {
      email,
      password,
      nickname: nickname.trim() || email.split('@')[0] || '悦读书友',
      deviceId: deviceId.value,
      platform: 'WEB',
      deviceName: typeof navigator !== 'undefined' ? navigator.userAgent.slice(0, 32) : 'Web-Browser',
    });
    if (data.code === 200) {
      localStorage.setItem('joyread_access_token', data.data.accessToken);
      localStorage.setItem('joyread_refresh_token', data.data.refreshToken);
      if (data.data.deviceId) {
        deviceId.value = data.data.deviceId;
        localStorage.setItem(DEVICE_ID_STORAGE_KEY, data.data.deviceId);
      }
      user.value = data.data.user;
      await Promise.all([fetchBookshelf(), fetchTodayReview(), syncRemotePreferences()]);
      await flushOfflineQueue();
    }
    return data;
  }

  function logout() {
    localStorage.removeItem('joyread_access_token');
    localStorage.removeItem('joyread_refresh_token');
    user.value = null;
    bookshelf.value = [];
    recycleBin.value = [];
    dueCards.value = [];
  }

  async function bootstrapSession() {
    if (!localStorage.getItem('joyread_access_token')) return;
    try {
      await Promise.all([fetchBookshelf(), fetchTodayReview(), syncRemotePreferences()]);
      await flushOfflineQueue();
    } catch {
      // token may be expired or offline
    }
  }

  async function flushOfflineQueue() {
    if (offlineQueue.size() === 0) return { flushed: 0, failed: 0, remaining: 0 };
    const res = await offlineQueue.flush(async (item) => {
      try {
        const { data } = await http.post('/sync/push', {
          ...item.payload,
          clientRequestId: item.clientRequestId,
          deviceId: deviceId.value,
        });
        return data.code === 200;
      } catch {
        return false;
      }
    });
    if (res.flushed > 0) {
      notify(`已自动补传 ${res.flushed} 条离线阅读记录`);
    }
    return res;
  }

  async function syncRemotePreferences() {
    try {
      const { data } = await http.get('/user/preferences');
      if (data.code === 200 && data.data) {
        readerTheme.value = pickThemeConfig(data.data, readerTheme.value);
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
    const origIdx = bookshelf.value.findIndex((item) => item.bookId === bookId);
    const target = origIdx >= 0 ? bookshelf.value[origIdx] : null;
    if (!target) return;
    bookshelf.value = bookshelf.value.filter((item) => item.bookId !== bookId);
    const opId = `del-book-${bookId}`;
    undoToast.value = { id: opId, label: `已将《${title}》移入回收站（30 天内可无损恢复）` };

    const restoreLocally = () => {
      if (!bookshelf.value.some((b) => b.bookId === bookId)) {
        const next = [...bookshelf.value];
        next.splice(Math.min(origIdx, next.length), 0, target);
        bookshelf.value = next;
      }
    };

    undoManager.enqueue(
      opId,
      undoToast.value.label,
      async () => {
        if (undoToast.value?.id === opId) undoToast.value = null;
        try {
          await http.delete(`/books/${bookId}`);
          recycleBin.value = [{ ...target, deleted: true }, ...recycleBin.value.filter((b) => b.bookId !== bookId)];
        } catch {
          restoreLocally();
          notify(`移入回收站失败，已恢复《${title}》`);
        }
      },
      () => {
        restoreLocally();
        if (undoToast.value?.id === opId) undoToast.value = null;
        notify(`已撤销删除《${title}》`);
      }
    );
  }

  async function restoreBookFromBin(bookId: number, title: string) {
    try {
      await http.post(`/books/${bookId}/restore`);
      await fetchBookshelf();
      notify(`已从回收站无损恢复《${title}》`);
    } catch {
      notify(`恢复《${title}》失败，请检查网络连接`);
    }
  }

  function triggerUndo() {
    if (undoToast.value) undoManager.undo(undoToast.value.id);
  }

  return {
    user,
    deviceId,
    bookshelf,
    recycleBin,
    dueCards,
    syncCursor,
    readerTheme,
    undoToast,
    statusBanner,
    offlineQueue,
    isAdmin,
    isAuthenticated,
    dueCardCount,
    recentBook,
    notify,
    saveReaderTheme,
    login,
    register,
    logout,
    bootstrapSession,
    flushOfflineQueue,
    syncRemotePreferences,
    fetchBookshelf,
    fetchTodayReview,
    clipWebArticle,
    softDeleteBookWithUndo,
    restoreBookFromBin,
    triggerUndo,
  };
});
