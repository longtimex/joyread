<script setup lang="ts">
import { ref, computed, onMounted } from 'vue';
import { shouldMaskSpoiler } from '../core/sse-parser';
import { http } from '@/api/http';

interface ClubPostItem {
  id: number;
  authorName: string;
  bookTitle: string;
  progressPct: number;
  content: string;
  spoilerMasked: boolean;
  createdAt: string;
}

const viewerProgressPct = ref(42);
const revealedPostIds = ref<Set<number>>(new Set());
const streakDays = ref(14);
const freezeCards = ref(2);
const avgCpm = ref(365);
const dailyGoalMin = ref(30);
const weeklyEncouragement = ref('保持稳步阅读就是最好的积累，碎片时间打开前情回顾即可零阻力续读。');
const badges = ref<Array<{ code: string; name: string; description: string }>>([
  { code: 'EARLY_READER', name: '书海启航', description: '完成首本精读书籍与知识卡片沉淀' },
  { code: 'FOCUS_MASTER', name: '专注达人', description: '累计完成 3 次番茄钟深度沉浸阅读' },
]);

const posts = ref<ClubPostItem[]>([
  {
    id: 501,
    authorName: '林知夏',
    bookTitle: '软件工程实践导论',
    progressPct: 35,
    content: '第三章对跨端离线同步中向量时钟与 LWW 冲突策略的对比非常清晰，建议配合架构图精读。',
    spoilerMasked: false,
    createdAt: '10 分钟前',
  },
  {
    id: 502,
    authorName: '周远航',
    bookTitle: '软件工程实践导论',
    progressPct: 78,
    content: '（服务端已对超前进度内容执行自动遮罩，仅在确认解锁后请求原文）',
    spoilerMasked: true,
    createdAt: '32 分钟前',
  },
]);

const heatmapCells = computed(() =>
  Array.from({ length: 28 }, (_, idx) => ({
    day: idx + 1,
    minutes: [0, 15, 32, 48, 65, 25, 40][idx % 7],
  }))
);

function isMasked(post: ClubPostItem): boolean {
  return post.spoilerMasked || shouldMaskSpoiler(post.progressPct, viewerProgressPct.value, revealedPostIds.value, post.id);
}

function revealPost(post: ClubPostItem) {
  const next = new Set(revealedPostIds.value);
  next.add(post.id);
  revealedPostIds.value = next;
  post.spoilerMasked = false;
  post.content = '第七章压测结论指出：将高频心跳统计与主进度同步解耦，可将同步接口 P95 延迟稳定压至 10ms 以内。';
}

async function useFreezeCard() {
  if (freezeCards.value <= 0) return;
  freezeCards.value -= 1;
  try {
    await http.post('/stats/freeze/use', {});
  } catch {
    // offline fallback already reflected
  }
}

async function updateDailyGoal() {
  try {
    await http.put('/user/preferences', { dailyGoalMin: dailyGoalMin.value });
  } catch {
    // keep local setting
  }
}

onMounted(async () => {
  try {
    const { data } = await http.get('/stats/weekly-digest');
    if (data.code === 200 && data.data) {
      weeklyEncouragement.value = data.data.encouragement || weeklyEncouragement.value;
      avgCpm.value = data.data.avgReadingCpm || avgCpm.value;
      freezeCards.value = data.data.streakFreezeRemaining ?? freezeCards.value;
    }
  } catch {
    // render graceful local defaults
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
          <span><strong class="text-slate-800">{{ post.authorName }}</strong> · 《{{ post.bookTitle }}》</span>
          <span>进度锚点 {{ post.progressPct }}% · {{ post.createdAt }}</span>
        </div>

        <div v-if="isMasked(post)" class="p-4 rounded bg-slate-100 border border-dashed border-slate-300 text-center space-y-2">
          <p class="text-sm text-slate-600">该书评涉及本书 {{ post.progressPct }}% 之后的剧情/结论，已为你自动防剧透保护。</p>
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
          <div v-for="b in badges" :key="b.code" class="p-2 rounded bg-slate-50 border text-xs">
            <div class="font-semibold text-slate-900">★ {{ b.name }}</div>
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
            :title="`第 ${cell.day} 天：${cell.minutes} 分钟`"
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
