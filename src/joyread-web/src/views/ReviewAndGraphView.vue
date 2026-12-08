<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted } from 'vue';
import { http } from '@/api/http';
import { previewSm2NextDays, QUOTE_CARD_TEMPLATES } from '@/core/undo-queue';
import { renderQuoteCardSvg, type QuoteTemplateKey } from '@/core/quote-card-canvas';
import { resolveReviewShortcut } from '@/core/reader-shortcuts';
import { useJoyReadStore } from '@/stores/useJoyReadStore';
import type { ReviewCardItem } from '@/types/models';

const store = useJoyReadStore();
const graph = ref<{ nodes: any[]; edges: any[] }>({ nodes: [], edges: [] });
const dueCards = ref<ReviewCardItem[]>([]);
const totalInitialCards = ref(0);
const completedCount = ref(0);
const flipped = ref(false);
const isSubmitting = ref(false);
const activeCategory = ref<string>('ALL');
const selectedTemplate = ref<QuoteTemplateKey>('inkTeal');

const filteredNodes = computed(() =>
  graph.value.nodes.filter((n) => activeCategory.value === 'ALL' || n.category === activeCategory.value)
);

const progressPct = computed(() =>
  totalInitialCards.value === 0 ? 100 : Math.round((completedCount.value / totalInitialCards.value) * 100)
);

const previewSvg = computed(() => {
  const card = dueCards.value[0];
  return renderQuoteCardSvg({
    quoteText: card?.frontContent || '阅读不是单向输入，而是通过提问、连接与遗忘曲线复习将知识内化为长期思维模型。',
    bookTitle: '悦读云知识卡片',
    author: 'SM-2 精选摘录',
    noteContent: card?.backContent,
    template: selectedTemplate.value,
  });
});

async function loadAll() {
  try {
    const [g, rv] = await Promise.all([http.get('/notes/graph'), http.get('/review/today')]);
    graph.value = g.data.data || { nodes: [], edges: [] };
    dueCards.value = rv.data.data || [];
    store.dueCards = [...dueCards.value];
    totalInitialCards.value = dueCards.value.length;
    completedCount.value = 0;
  } catch {
    store.notify('加载知识星图与待复习闪卡失败，请稍后重试');
  }
}

async function rateCurrentCard(rating: 1 | 2 | 3 | 4) {
  const card = dueCards.value[0];
  if (!card || isSubmitting.value) return;
  isSubmitting.value = true;
  try {
    await http.post(`/review/cards/${card.uuid}/submit`, { rating, durationMs: 5000 });
    flipped.value = false;
    dueCards.value.shift();
    store.dueCards = [...dueCards.value];
    completedCount.value += 1;
  } catch {
    store.notify('提交复习评分失败，请检查网络连接');
  } finally {
    isSubmitting.value = false;
  }
}

function handleReviewKeydown(e: KeyboardEvent) {
  if (dueCards.value.length === 0) return;
  const target = e.target as HTMLElement | null;
  const action = resolveReviewShortcut(
    {
      key: e.key,
      ctrlKey: e.ctrlKey,
      metaKey: e.metaKey,
      altKey: e.altKey,
      targetTagName: target?.tagName,
      isContentEditable: target?.isContentEditable,
    },
    flipped.value
  );
  if (!action) return;
  e.preventDefault();
  if (action === 'FLIP') flipped.value = true;
  else if (action === 'RATE_1') rateCurrentCard(1);
  else if (action === 'RATE_2') rateCurrentCard(2);
  else if (action === 'RATE_3') rateCurrentCard(3);
  else if (action === 'RATE_4') rateCurrentCard(4);
}

onMounted(() => {
  loadAll();
  window.addEventListener('keydown', handleReviewKeydown);
});
onUnmounted(() => window.removeEventListener('keydown', handleReviewKeydown));
</script>

<template>
  <section class="p-6 grid grid-cols-1 lg:grid-cols-2 gap-6 bg-slate-50 min-h-screen">
    <!-- 左栏：知识星图与客户端金句卡片实时预览 -->
    <div class="space-y-5">
      <div class="bg-white border rounded-xl p-5">
        <div class="flex items-center justify-between mb-2">
          <h3 class="font-bold text-base">个人跨书知识星图（{{ graph.nodes.length }} 节点 / {{ graph.edges.length }} 关联）</h3>
          <div class="flex gap-1 text-xs">
            <button
              v-for="cat in ['ALL', 'BOOK', 'NOTE', 'TAG', 'CONCEPT']"
              :key="cat"
              class="px-2 py-0.5 border rounded"
              :class="activeCategory === cat ? 'bg-slate-900 text-white' : ''"
              @click="activeCategory = cat"
            >
              {{ cat }}
            </button>
          </div>
        </div>
        <p class="text-xs text-slate-500 mb-3">基于 #标签 与 [[双链]] 自动聚合，支持按节点类型快速聚焦筛选。</p>
        <div class="flex flex-wrap gap-2">
          <span v-for="n in filteredNodes" :key="n.id" class="px-2.5 py-1 text-xs rounded-full border bg-slate-50">
            [{{ n.category }}] {{ n.name }}
          </span>
        </div>
      </div>

      <div class="bg-white border rounded-xl p-5 space-y-3">
        <div class="flex items-center justify-between">
          <h4 class="font-bold text-sm">客户端金句卡片实时渲染（{{ QUOTE_CARD_TEMPLATES[selectedTemplate].name }}）</h4>
          <div class="flex gap-1.5 text-xs">
            <button
              v-for="(meta, key) in QUOTE_CARD_TEMPLATES"
              :key="key"
              class="px-2 py-0.5 border rounded"
              :class="selectedTemplate === key ? 'bg-slate-900 text-white' : ''"
              @click="selectedTemplate = key as QuoteTemplateKey"
            >
              {{ meta.name }}
            </button>
          </div>
        </div>
        <div class="border rounded-lg p-2 bg-slate-100 overflow-auto flex justify-center" v-html="previewSvg" />
      </div>
    </div>

    <!-- 右栏：SM-2 遗忘曲线闪卡工作台（全键盘支持 Space 翻转 + 1/2/3/4 评分） -->
    <div class="bg-white border rounded-xl p-5 flex flex-col">
      <div class="flex items-center justify-between mb-2">
        <h3 class="font-bold text-base">SM-2 遗忘曲线每日闪卡复习（剩余 {{ dueCards.length }} 张）</h3>
        <span class="text-xs text-slate-500">快捷键：Space 翻转 · 1~4 评分</span>
      </div>

      <div class="h-2 w-full bg-slate-100 rounded-full overflow-hidden mb-4">
        <div class="h-full bg-emerald-600 transition-all duration-300" :style="{ width: progressPct + '%' }" />
      </div>

      <div v-if="dueCards.length > 0" class="border rounded-xl p-5 bg-slate-50 flex-1 flex flex-col justify-between">
        <div>
          <div class="text-xs text-slate-400 mb-2">EF={{ dueCards[0].easeFactor }} · 已连续复习 {{ dueCards[0].repetitions }} 次</div>
          <p class="font-semibold text-base mb-4 leading-relaxed">{{ dueCards[0].frontContent }}</p>
          <div v-if="flipped" class="p-4 bg-white border rounded-lg mb-4 text-sm leading-relaxed text-slate-700">
            {{ dueCards[0].backContent }}
          </div>
        </div>

        <button v-if="!flipped" class="w-full py-2.5 bg-slate-900 text-white rounded-lg text-sm font-medium hover:bg-slate-800" @click="flipped = true">
          点击或按 Space 翻转查看答案
        </button>
        <div v-else class="grid grid-cols-4 gap-2 text-xs">
          <button
            v-for="r in ([1, 2, 3, 4] as const)"
            :key="r"
            class="py-2.5 border rounded-lg bg-white hover:bg-slate-900 hover:text-white transition-colors disabled:opacity-50"
            :disabled="isSubmitting"
            @click="rateCurrentCard(r)"
          >
            <div class="font-bold">[{{ r }}] {{ ['忘记', '模糊', '记得', '熟练'][r - 1] }}</div>
            <div class="opacity-70 mt-0.5">{{ previewSm2NextDays(dueCards[0].easeFactor, dueCards[0].intervalDays, dueCards[0].repetitions, r) }} 天后</div>
          </button>
        </div>
      </div>

      <div v-else class="flex-1 flex flex-col items-center justify-center text-center p-8 bg-emerald-50/50 border border-emerald-200 rounded-xl">
        <p class="text-base font-bold text-emerald-800">今日 SM-2 闪卡复习已全部完成！</p>
        <p class="text-xs text-emerald-700 mt-1">本次共巩固 {{ completedCount }} 张核心知识卡片，记忆曲线已自动同步至云端。</p>
      </div>
    </div>
  </section>
</template>
