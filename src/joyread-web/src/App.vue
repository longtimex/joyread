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

function openBook(id: number) {
  activeBookId.value = id;
  activeTab.value = 'reader';
}

function handleOnline() {
  isOnline.value = true;
  store.notify('网络已恢复，正在自动同步离线阅读记录...');
}

function handleOffline() {
  isOnline.value = false;
  store.notify('已切换至离线保护模式：翻页与批注将暂存本地队列，联网自动补传');
}

async function exportPersonalArchive() {
  exportingArchive.value = true;
  try {
    const { data } = await http.post('/user/export-archive', {});
    if (data.code === 200) {
      store.notify(`全量个人数据 ZIP 归档已生成（${data.data.archiveSizeBytes} 字节）`);
    }
  } finally {
    exportingArchive.value = false;
  }
}

onMounted(() => {
  window.addEventListener('online', handleOnline);
  window.addEventListener('offline', handleOffline);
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
        <button :class="activeTab === 'admin' ? 'underline font-semibold' : 'opacity-80 hover:opacity-100'" @click="activeTab = 'admin'">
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
      </div>
    </nav>
    <BookshelfView v-if="activeTab === 'bookshelf'" @open-book="openBook" />
    <ReaderView v-else-if="activeTab === 'reader'" :book-id="activeBookId" @back="activeTab = 'bookshelf'" />
    <ReviewAndGraphView v-else-if="activeTab === 'review'" />
    <ClubStatsView v-else-if="activeTab === 'club'" />
    <AdminView v-else />
  </div>
</template>
