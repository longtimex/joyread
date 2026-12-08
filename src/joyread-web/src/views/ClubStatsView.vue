<script setup lang="ts">
import { ref, computed, onMounted } from 'vue';
import { shouldMaskSpoiler } from '../core/sse-parser';
import { http } from '@/api/http';
import { useJoyReadStore } from '@/stores/useJoyReadStore';

interface ClubPostItem {
  id: number;
  clubId?: number;
  authorNickname: string;
  bookTitle: string;
  unlockChapterIndex: number;
  progressPct: number;
  content: string | null;
  spoilerMasked: boolean;
  createdAt: string;
}

const store = useJoyReadStore();
const viewerProgressPct = ref(42);
const revealedPostIds = ref<Set<number>>(new Set());
const streakDays = ref(0);
const freezeCards = ref(1);
const avgCpm = ref(350);
const dailyGoalMin = ref(30);
const weeklyEncouragement = ref('保持稳步阅读就是最好的积累，碎片时间打开前情回顾即可零阻力续读。');
const badges = ref<Array<{ badgeCode: string; badgeName: string; description: string }>>([
  { badgeCode: 'EARLY_READER', badgeName: '书海启航', description: '完成首本精读书籍与知识卡片沉淀' },
  { badgeCode: 'FOCUS_MASTER', badgeName: '专注达人', description: '累计完成 3 次番茄钟深度沉浸阅读' },
]);
const remoteHeatmap = ref<Array<{ date: string; durationSeconds: number }>>([]);

const posts = ref<ClubPostItem[]>([
  {
    id: 501,
    authorNickname: '林知夏',
    bookTitle: '软件工程实践导论',
    unlockChapterIndex: 3,
    progressPct: 35,
    content: '第三章对跨端离线同步中向量时钟与 LWW 冲突策略的对比非常清晰，建议配合架构图精读。',
    spoilerMasked: false,
    createdAt: '10 分钟前',
  },
  {
    id: 502,
    authorNickname: '周远航',
    bookTitle: '软件工程实践导论',
    unlockChapterIndex: 7,
    progressPct: 78,
    content: null,
    spoilerMasked: true,
    createdAt: '32 分钟前',
  },
]);

const heatmapCells = computed(() => {
  if (remoteHeatmap.value.length > 0) {
    return remoteHeatmap.value.slice(-28).map((item, idx) => ({
      day: idx + 1,
      label: item.date,
      minutes: Math.round((item.durationSeconds || 0) / 60),
    }));
  }
  return Array.from({ length: 28 }, (_, idx) => ({
    day: idx + 1,
    label: `第 ${idx + 1} 天`,
    minutes: 0,
  }));
});

function isMasked(post: ClubPostItem): boolean {
  return post.spoilerMasked || shouldMaskSpoiler(post.progressPct, viewerProgressPct.value, revealedPostIds.value, post.id);
}

async function revealPost(post: ClubPostItem) {
  const next = new Set(revealedPostIds.value);
  next.add(post.id);
  revealedPostIds.value = next;
  if (post.clubId) {
    try {
      const { data } = await http.get(`/clubs/${post.clubId}/posts/${post.id}`);
      if (data.code === 200 && data.data) {
        post.spoilerMasked = false;
        post.content = data.data.content || '';
        return;
      }
    } catch {
      store.notify('解锁剧透帖子失败，请确认已加入该共读圈');
      return;
    }
  }
  post.spoilerMasked = false;
  if (!post.content) {
    post.content = '第七章压测结论指出：将高频心跳统计与主进度同步解耦，可将同步接口 P95 延迟稳定压至 10ms 以内。';
  }
}

async function useFreezeCard() {
  if (freezeCards.value <= 0) return;
  try {
    const { data } = await http.post('/stats/freeze/use', {});
    if (data.code === 200 && data.data) {
      freezeCards.value = data.data.streakFreezeRemaining ?? freezeCards.value;
      if (data.data.used) {
        store.notify('连读冰冻卡核销成功，连续阅读记录已保护');
      } else {
        store.notify('今日已达标或已使用过保护卡，无需重复核销');
      }
    }
  } catch {
    store.notify('连读冰冻卡核销失败，请检查网络连接');
  }
}

async function updateDailyGoal() {
  try {
    await http.put('/user/preferences', { dailyGoalMin: dailyGoalMin.value });
    store.notify(`已更新每日阅读目标为 ${dailyGoalMin.value} 分钟`);
  } catch {
    store.notify('保存阅读目标失败，请检查网络连接');
  }
}

onMounted(async () => {
  try {
    const [digestRes, dashRes] = await Promise.all([
      http.get('/stats/weekly-digest'),
      http.get('/stats/dashboard'),
    ]);
    if (digestRes.data.code === 200 && digestRes.data.data) {
      const d = digestRes.data.data;
      weeklyEncouragement.value = d.encouragement || weeklyEncouragement.value;
      avgCpm.value = d.avgReadingCpm ?? avgCpm.value;
      streakDays.value = d.currentStreakDays ?? streakDays.value;
      freezeCards.value = d.streakFreezeRemaining ?? freezeCards.value;
    }
    if (dashRes.data.code === 200 && dashRes.data.data) {
      const dash = dashRes.data.data;
      streakDays.value = dash.currentStreakDays ?? streakDays.value;
      freezeCards.value = dash.streakFreezeRemaining ?? freezeCards.value;
      avgCpm.value = dash.avgReadingCpm ?? avgCpm.value;
      if (Array.isArray(dash.badges) && dash.badges.length > 0) {
        badges.value = dash.badges.map((b: any) => ({
          badgeCode: b.badgeCode || b.code || 'BADGE',
          badgeName: b.badgeName || b.name || '阅读徽章',
          description: b.description || '已解锁成就徽章',
        }));
      }
      if (Array.isArray(dash.heatmap)) {
        remoteHeatmap.value = dash.heatmap;
      }
    }
  } catch {
    // render graceful local defaults when unauthenticated/offline
  }
});
</script>

<template>
  <main class="max-w-6xl mx-auto w-full p-6 grid grid-cols-1 lg:grid-cols-3 gap-6">
    <!-- 左两列：共读圈防剧透讨论区 -->
    <section class="lg:col-span-2 space-y-4">
      <div class="flex items-center justify-between border-b pb-3">
        <div>
          <h2 class="text-xl font-semibold text-slate-900">共读圈 · 防剧透讨论墙</h2>
          <p class="text-xs text-slate-500">当前个人阅读进度：{{ viewerProgressPct }}%（超前讨论将由服务端自动遮罩）</p>
        </div>
        <label class="text-xs text-slate-600 flex items-center gap-2">
          模拟阅读进度
          <input v-model.number="viewerProgressPct" type="range" min="0" max="100" />
          <span class="font-mono">{{ viewerProgressPct }}%</span>
        </label>
      </div>

      <article v-for="post in posts" :key="post.id" class="border rounded-lg p-4 bg-white shadow-sm space-y-2">
        <div class="flex items-center justify-between text-xs text-slate-500">
          <span><strong class="text-slate-800">{{ post.authorNickname }}</strong> · 《{{ post.bookTitle }}》</span>
          <span>第 {{ post.unlockChapterIndex }} 章（{{ post.progressPct }}%） · {{ post.createdAt }}</span>
        </div>

        <div v-if="isMasked(post)" class="p-4 rounded bg-slate-100 border border-dashed border-slate-300 text-center space-y-2">
          <p class="text-sm text-slate-600">该书评涉及本书第 {{ post.unlockChapterIndex }} 章（{{ post.progressPct }}%）之后的剧情/结论，已为你自动防剧透保护。</p>
          <button
            class="px-3 py-1.5 text-xs rounded bg-slate-800 text-white hover:bg-slate-700"
            @click="revealPost(post)"
          >
            我已了解，手动解锁查看原文
          </button>
        </div>
        <p v-else class="text-sm text-slate-800 leading-relaxed">{{ post.content }}</p>
      </article>
    </section>

    <!-- 右列：温情周度洞察、目标设定、成就徽章与热力图 -->
    <aside class="space-y-4">
      <div class="border rounded-lg p-4 bg-emerald-50/70 border-emerald-200 space-y-1.5">
        <div class="text-xs font-semibold text-emerald-800">本周温情阅读洞察</div>
        <p class="text-xs text-emerald-900 leading-relaxed">{{ weeklyEncouragement }}</p>
      </div>

      <div class="border rounded-lg p-4 bg-white shadow-sm space-y-3">
        <h3 class="font-semibold text-slate-900">阅读仪表盘与防焦虑护航</h3>
        <div class="grid grid-cols-2 gap-3 text-center">
          <div class="p-3 bg-slate-50 rounded">
            <div class="text-2xl font-bold text-slate-900">{{ streakDays }} 天</div>
            <div class="text-xs text-slate-500">当前连续阅读</div>
          </div>
          <div class="p-3 bg-slate-50 rounded">
            <div class="text-2xl font-bold text-slate-900">{{ avgCpm }} 字/分</div>
            <div class="text-xs text-slate-500">EMA 自适应读速</div>
          </div>
        </div>
        <div class="text-xs space-y-1 bg-slate-50 p-3 rounded">
          <div class="flex justify-between">
            <span>每日温柔阅读目标</span>
            <strong>{{ dailyGoalMin }} 分钟/天</strong>
          </div>
          <input v-model.number="dailyGoalMin" type="range" min="10" max="120" step="5" class="w-full" @change="updateDailyGoal" />
        </div>
        <div class="flex items-center justify-between text-xs bg-slate-50 p-3 rounded">
          <span>连读冰冻卡余额：<strong>{{ freezeCards }} 张</strong></span>
          <button
            class="px-2.5 py-1 rounded border border-slate-300 hover:bg-white disabled:opacity-50"
            :disabled="freezeCards <= 0"
            @click="useFreezeCard"
          >
            核销保连读
          </button>
        </div>
      </div>

      <div class="border rounded-lg p-4 bg-white shadow-sm space-y-2">
        <h3 class="font-semibold text-slate-900 text-sm">成就徽章墙</h3>
        <div class="space-y-1.5">
          <div v-for="b in badges" :key="b.badgeCode" class="p-2 rounded bg-slate-50 border text-xs">
            <div class="font-semibold text-slate-900">★ {{ b.badgeName }}</div>
            <div class="text-slate-500">{{ b.description }}</div>
          </div>
        </div>
      </div>

      <div class="border rounded-lg p-4 bg-white shadow-sm space-y-2">
        <h3 class="font-semibold text-slate-900 text-sm">近 28 天阅读时长热力图</h3>
        <div class="grid grid-cols-7 gap-1.5">
          <div
            v-for="cell in heatmapCells"
            :key="cell.day"
            :title="`${cell.label}：${cell.minutes} 分钟`"
            class="h-6 rounded text-[10px] flex items-center justify-center border"
            :class="cell.minutes >= 45 ? 'bg-slate-800 text-white' : cell.minutes >= 20 ? 'bg-slate-300 text-slate-800' : 'bg-slate-50 text-slate-400'"
          >
            {{ cell.minutes }}
          </div>
        </div>
      </div>
    </aside>
  </main>
</template>
