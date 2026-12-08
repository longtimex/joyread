<script setup lang="ts">
import { ref } from 'vue';

interface AuditItem {
  id: number;
  targetType: 'CLUB_POST' | 'PUBLIC_BOOK';
  author: string;
  excerpt: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  reason: string;
}

const systemHealth = ref({
  activeUsers: 1284,
  totalBooks: 3642,
  aiQuotaUsedToday: 842,
  p95SyncLatencyMs: 10.34,
});

const queue = ref<AuditItem[]>([
  {
    id: 9001,
    targetType: 'CLUB_POST',
    author: 'reader_demo',
    excerpt: '含待复核外链与疑似剧透内容，触发敏感词预警规则。',
    status: 'PENDING',
    reason: '',
  },
  {
    id: 9002,
    targetType: 'PUBLIC_BOOK',
    author: 'public_curator',
    excerpt: '《计算机系统导论（公版教材）》EPUB 结构校验通过，申请加入公共书库。',
    status: 'PENDING',
    reason: '',
  },
]);

function decide(item: AuditItem, decision: 'APPROVED' | 'REJECTED') {
  item.status = decision;
  item.reason = decision === 'APPROVED' ? '人工复核无违规，准予发布' : '命中社区规范，执行折叠并记录审计日志';
}
</script>

<template>
  <main class="max-w-6xl mx-auto w-full p-6 space-y-6">
    <header class="border-b pb-3">
      <h2 class="text-xl font-semibold text-slate-900">后台运营与内容合规治理台（RBAC: ADMIN）</h2>
      <p class="text-xs text-slate-500">对应 FR-08：系统运行态势监控、公共书库治理与敏感内容审核审计</p>
    </header>

    <section class="grid grid-cols-2 md:grid-cols-4 gap-4">
      <div class="border rounded-lg p-4 bg-white">
        <div class="text-xs text-slate-500">活跃阅读用户</div>
        <div class="text-2xl font-bold text-slate-900">{{ systemHealth.activeUsers }}</div>
      </div>
      <div class="border rounded-lg p-4 bg-white">
        <div class="text-xs text-slate-500">云端图书总量</div>
        <div class="text-2xl font-bold text-slate-900">{{ systemHealth.totalBooks }}</div>
      </div>
      <div class="border rounded-lg p-4 bg-white">
        <div class="text-xs text-slate-500">今日 AI 配额消耗</div>
        <div class="text-2xl font-bold text-slate-900">{{ systemHealth.aiQuotaUsedToday }} 次</div>
      </div>
      <div class="border rounded-lg p-4 bg-white">
        <div class="text-xs text-slate-500">同步接口 P95 延迟</div>
        <div class="text-2xl font-bold text-slate-900">{{ systemHealth.p95SyncLatencyMs }} ms</div>
      </div>
    </section>

    <section class="border rounded-lg bg-white overflow-hidden">
      <div class="px-4 py-3 border-b font-semibold text-sm text-slate-900">待审与已审计队列</div>
      <table class="w-full text-sm text-left">
        <thead class="bg-slate-50 border-b text-xs text-slate-600">
          <tr>
            <th class="p-3">工单号</th>
            <th class="p-3">类型</th>
            <th class="p-3">提交者</th>
            <th class="p-3">摘要内容</th>
            <th class="p-3">状态 / 审计理由</th>
            <th class="p-3">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="item in queue" :key="item.id" class="border-b last:border-b-0">
            <td class="p-3 font-mono">#{{ item.id }}</td>
            <td class="p-3">{{ item.targetType }}</td>
            <td class="p-3">{{ item.author }}</td>
            <td class="p-3 text-slate-700">{{ item.excerpt }}</td>
            <td class="p-3">
              <span class="font-medium">{{ item.status }}</span>
              <div v-if="item.reason" class="text-xs text-slate-500">{{ item.reason }}</div>
            </td>
            <td class="p-3 space-x-2 whitespace-nowrap">
              <button
                class="px-2.5 py-1 text-xs rounded border border-slate-300 hover:bg-slate-100"
                @click="decide(item, 'APPROVED')"
              >
                通过
              </button>
              <button
                class="px-2.5 py-1 text-xs rounded bg-slate-800 text-white hover:bg-slate-700"
                @click="decide(item, 'REJECTED')"
              >
                折叠拦截
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </section>
  </main>
</template>
