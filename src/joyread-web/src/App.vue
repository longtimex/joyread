<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue';
import BookshelfView from './views/BookshelfView.vue';
import ReaderView from './views/ReaderView.vue';
import ReviewAndGraphView from './views/ReviewAndGraphView.vue';
import ClubStatsView from './views/ClubStatsView.vue';
import AdminView from './views/AdminView.vue';
import { useJoyReadStore } from './stores/useJoyReadStore';
import { http } from './api/http';

const store = useJoyReadStore();
const activeTab = ref<'bookshelf' | 'reader' | 'review' | 'club' | 'admin'>('bookshelf');
const activeBookId = ref<number>(1002);
const isOnline = ref<boolean>(typeof navigator !== 'undefined' ? navigator.onLine : true);
const exportingArchive = ref(false);
const showLoginModal = ref(false);
const isRegisterMode = ref(false);
const loginEmail = ref('');
const registerNickname = ref('');
const loginPassword = ref('');
const loginError = ref('');
const loggingIn = ref(false);

function openBook(id: number) {
  activeBookId.value = id;
  activeTab.value = 'reader';
}

async function handleOnline() {
  isOnline.value = true;
  store.notify('网络已恢复，正在自动同步离线阅读记录...');
  await store.flushOfflineQueue();
}

function handleOffline() {
  isOnline.value = false;
  store.notify('已切换至离线保护模式：翻页与批注将暂存本地队列，联网自动补传');
}

async function submitLogin() {
  if (!loginEmail.value.trim() || !loginPassword.value) return;
  loggingIn.value = true;
  loginError.value = '';
  try {
    const res = isRegisterMode.value
      ? await store.register(loginEmail.value.trim(), loginPassword.value, registerNickname.value)
      : await store.login(loginEmail.value.trim(), loginPassword.value);
    if (res.code === 200) {
      showLoginModal.value = false;
      loginPassword.value = '';
      store.notify(
        isRegisterMode.value
          ? `注册成功，欢迎加入悦读云，${store.user?.nickname || loginEmail.value}！`
          : `欢迎回来，${store.user?.nickname || loginEmail.value}`
      );
    } else {
      loginError.value = res.message || (isRegisterMode.value ? '注册失败' : '登录失败');
    }
  } catch (err: any) {
    loginError.value = err?.response?.data?.message || (isRegisterMode.value ? '注册失败，请检查输入信息' : '登录失败，请检查邮箱与密码');
  } finally {
    loggingIn.value = false;
  }
}

async function exportPersonalArchive() {
  exportingArchive.value = true;
  try {
    const { data } = await http.post('/user/export-archive', {});
    if (data.code === 200) {
      if (data.data?.contentBase64) {
        const binary = atob(data.data.contentBase64);
        const bytes = new Uint8Array(binary.length);
        for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
        const blob = new Blob([bytes], { type: 'application/zip' });
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = `joyread-archive-${Date.now()}.zip`;
        a.click();
        URL.revokeObjectURL(url);
      }
      store.notify(`全量个人数据 ZIP 归档已生成（${data.data.archiveSizeBytes} 字节）`);
    }
  } catch (err: any) {
    store.notify(err?.response?.data?.message || '导出归档失败，请先登录或检查网络');
  } finally {
    exportingArchive.value = false;
  }
}

onMounted(() => {
  window.addEventListener('online', handleOnline);
  window.addEventListener('offline', handleOffline);
  if (store.isAuthenticated) {
    store.bootstrapSession();
  } else {
    showLoginModal.value = true;
  }
});

onUnmounted(() => {
  window.removeEventListener('online', handleOnline);
  window.removeEventListener('offline', handleOffline);
});
</script>

<template>
  <div class="min-h-screen flex flex-col bg-slate-50">
    <nav v-if="activeTab !== 'reader'" class="h-12 px-6 bg-slate-900 text-white flex items-center justify-between text-sm">
      <div class="flex items-center gap-6">
        <strong class="text-base">悦读云 JoyRead Cloud</strong>
        <button :class="activeTab === 'bookshelf' ? 'underline font-semibold' : 'opacity-80 hover:opacity-100'" @click="activeTab = 'bookshelf'">
          我的云书架
        </button>
        <button :class="activeTab === 'review' ? 'underline font-semibold' : 'opacity-80 hover:opacity-100'" @click="activeTab = 'review'">
          知识星图与复习
          <span v-if="store.dueCardCount > 0" class="ml-1 px-1.5 py-0.5 text-[10px] rounded-full bg-emerald-500 text-slate-950 font-bold">
            {{ store.dueCardCount }}
          </span>
        </button>
        <button :class="activeTab === 'club' ? 'underline font-semibold' : 'opacity-80 hover:opacity-100'" @click="activeTab = 'club'">
          共读圈与统计
        </button>
        <button
          v-if="store.isAdmin"
          :class="activeTab === 'admin' ? 'underline font-semibold' : 'opacity-80 hover:opacity-100'"
          @click="activeTab = 'admin'"
        >
          运营治理台
        </button>
      </div>

      <div class="flex items-center gap-3 text-xs">
        <span
          class="px-2 py-0.5 rounded-full"
          :class="isOnline ? 'bg-emerald-500/20 text-emerald-300' : 'bg-amber-500/20 text-amber-300'"
        >
          {{ isOnline ? '● 云端在线同步' : '○ 离线本地队列' }}
        </span>
        <button
          class="px-2.5 py-1 rounded border border-slate-600 hover:bg-slate-800 disabled:opacity-50"
          :disabled="exportingArchive"
          @click="exportPersonalArchive"
        >
          {{ exportingArchive ? '打包中...' : '导出全量 ZIP' }}
        </button>
        <button
          v-if="!store.isAuthenticated"
          class="px-2.5 py-1 rounded bg-emerald-600 hover:bg-emerald-500 text-white"
          @click="showLoginModal = true"
        >
          登录
        </button>
        <button
          v-else
          class="px-2.5 py-1 rounded border border-slate-600 hover:bg-slate-800"
          @click="store.logout(); activeTab = 'bookshelf'; showLoginModal = true"
        >
          退出{{ store.user?.nickname ? ` (${store.user.nickname})` : '' }}
        </button>
      </div>
    </nav>

    <BookshelfView v-if="activeTab === 'bookshelf'" @open-book="openBook" />
    <ReaderView v-else-if="activeTab === 'reader'" :book-id="activeBookId" @back="activeTab = 'bookshelf'" />
    <ReviewAndGraphView v-else-if="activeTab === 'review'" />
    <ClubStatsView v-else-if="activeTab === 'club'" />
    <AdminView v-else-if="activeTab === 'admin' && store.isAdmin" />

    <!-- 全局轻量反馈提示条（所有视图可见） -->
    <div v-if="store.statusBanner" class="fixed top-16 right-6 bg-emerald-700 text-white text-xs px-4 py-2.5 rounded-lg shadow-lg z-50">
      {{ store.statusBanner }}
    </div>

    <!-- 全局 5 秒防误删安全网 Toast -->
    <div v-if="store.undoToast" class="fixed bottom-6 right-6 bg-slate-900 text-white px-4 py-3 rounded-lg flex items-center gap-4 shadow-lg z-50">
      <span class="text-sm">{{ store.undoToast.label }}</span>
      <button class="text-sky-400 font-bold text-sm hover:underline" @click="store.triggerUndo">撤销</button>
    </div>

    <!-- 登录与注册弹窗 -->
    <div v-if="showLoginModal" class="fixed inset-0 bg-black/50 flex items-center justify-center z-50" @click.self="showLoginModal = false">
      <form class="bg-white rounded-xl p-6 w-full max-w-sm shadow-2xl space-y-4" @submit.prevent="submitLogin">
        <div class="flex items-center justify-between">
          <h3 class="font-bold text-base text-slate-900">{{ isRegisterMode ? '注册悦读云新账号' : '登录悦读云 JoyRead' }}</h3>
          <button type="button" class="text-xs text-slate-400 hover:text-slate-600" @click="showLoginModal = false">暂不登录</button>
        </div>
        <div class="space-y-2 text-xs">
          <input
            v-model="loginEmail"
            type="email"
            required
            placeholder="请输入邮箱"
            class="w-full border rounded-lg px-3 py-2 text-sm"
          />
          <input
            v-if="isRegisterMode"
            v-model="registerNickname"
            type="text"
            placeholder="书斋昵称（选填）"
            class="w-full border rounded-lg px-3 py-2 text-sm"
          />
          <input
            v-model="loginPassword"
            type="password"
            required
            minlength="6"
            placeholder="密码（至少 6 位）"
            class="w-full border rounded-lg px-3 py-2 text-sm"
          />
        </div>
        <p v-if="loginError" class="text-xs text-red-600">{{ loginError }}</p>
        <button
          type="submit"
          class="w-full py-2 bg-slate-900 text-white rounded-lg text-sm font-semibold hover:bg-slate-800 disabled:opacity-50"
          :disabled="loggingIn"
        >
          {{ loggingIn ? '正在提交...' : (isRegisterMode ? '注册并开启云书架' : '登录并同步云书架') }}
        </button>
        <div class="text-center text-xs text-slate-500">
          <button type="button" class="text-emerald-700 font-semibold hover:underline" @click="isRegisterMode = !isRegisterMode; loginError = ''">
            {{ isRegisterMode ? '已有账号？返回登录' : '还没有账号？免费注册（赠公版试读书）' }}
          </button>
        </div>
      </form>
    </div>
  </div>
</template>
