/**
 * 5 秒误操作安全网（UX-02）：删除划线、移出书架采用乐观更新 + 延迟提交队列，5秒内点击撤销零网络回滚。
 */
export interface PendingUndoOp {
  id: string;
  label: string;
  commit: () => Promise<void> | void;
  rollback: () => void;
  timer: ReturnType<typeof setTimeout>;
}

export class UndoQueueManager {
  private readonly pending = new Map<string, PendingUndoOp>();
  private readonly delayMs: number;

  constructor(delayMs = 5000) {
    this.delayMs = delayMs;
  }

  enqueue(id: string, label: string, commit: () => Promise<void> | void, rollback: () => void): void {
    this.cancel(id);
    const timer = setTimeout(async () => {
      this.pending.delete(id);
      try {
        await commit();
      } catch {
        rollback();
      }
    }, this.delayMs);
    this.pending.set(id, { id, label, commit, rollback, timer });
  }

  undo(id: string): boolean {
    const op = this.pending.get(id);
    if (!op) return false;
    clearTimeout(op.timer);
    this.pending.delete(id);
    op.rollback();
    return true;
  }

  cancel(id: string): void {
    const op = this.pending.get(id);
    if (op) {
      clearTimeout(op.timer);
      this.pending.delete(id);
    }
  }

  hasPending(id: string): boolean {
    return this.pending.has(id);
  }
}

/** 书摘金句卡片 4 套模板配置（FR-04-6 客户端 Canvas 零算力本地渲染） */
export const QUOTE_CARD_TEMPLATES = {
  minimalWhite: { name: '极简白', bg: '#ffffff', fg: '#1e293b', accent: '#2563eb' },
  parchment:    { name: '羊皮纸', bg: '#faf4e6', fg: '#3f3422', accent: '#b45309' },
  midnightDark: { name: '暗夜黑', bg: '#0f172a', fg: '#f8fafc', accent: '#38bdf8' },
  inkTeal:      { name: '水墨青', bg: '#0f766e', fg: '#f0fdfa', accent: '#99f6e4' }
} as const;

/** Web 端 SM-2 按钮预览下次复习天数（与后端 Sm2Scheduler 公式 100% 一致） */
export function previewSm2NextDays(easeFactor: number, intervalDays: number, repetitions: number, rating: 1 | 2 | 3 | 4): number {
  const qMap = { 1: 1, 2: 3, 3: 4, 4: 5 } as const;
  const q = qMap[rating];
  if (q < 3) return 1;
  const nextReps = repetitions + 1;
  if (nextReps === 1) return 1;
  if (nextReps === 2) return 6;
  return Math.max(1, Math.round(intervalDays * easeFactor));
}
