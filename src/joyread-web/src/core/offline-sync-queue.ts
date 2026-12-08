/**
 * Web 浏览器端离线补传队列（保障高铁/飞行/弱网模式下翻页、书签与批注零丢失）
 * - 支持按 (type, dedupeKey) 合并高频进度变更，避免冗余请求；
 * - 携带唯一 clientRequestId 对接服务端 5 分钟幂等窗口；
 * - 支持失败重试上限与持久化存储适配器。
 */
export interface OfflineMutation {
  clientRequestId: string;
  type: 'PROGRESS' | 'ANNOTATION' | 'BOOKMARK';
  dedupeKey: string;
  payload: Record<string, unknown>;
  retries: number;
  createdAt: number;
}

export interface KeyValueStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
}

export class WebOfflineSyncQueue {
  private readonly storageKey: string;
  private readonly storage: KeyValueStorage | null;
  private readonly maxRetries: number;
  private queue: OfflineMutation[] = [];
  private flushing = false;

  constructor(storageKey = 'joyread_web_offline_queue_v1', storage?: KeyValueStorage | null, maxRetries = 5) {
    this.storageKey = storageKey;
    this.maxRetries = maxRetries;
    this.storage = storage !== undefined ? storage : (typeof localStorage !== 'undefined' ? localStorage : null);
    this.load();
  }

  size(): number {
    return this.queue.length;
  }

  list(): OfflineMutation[] {
    return [...this.queue];
  }

  enqueue(type: OfflineMutation['type'], dedupeKey: string, payload: Record<string, unknown>): OfflineMutation {
    const existingIdx = this.queue.findIndex((item) => item.type === type && item.dedupeKey === dedupeKey);
    const mutation: OfflineMutation = {
      clientRequestId: `web-off-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      type,
      dedupeKey,
      payload,
      retries: 0,
      createdAt: Date.now(),
    };
    if (existingIdx >= 0 && type === 'PROGRESS') {
      // 同一本书多次离线翻页自动合并为最新进度，减少恢复联网后的请求风暴
      this.queue[existingIdx] = mutation;
    } else {
      this.queue.push(mutation);
    }
    this.persist();
    return mutation;
  }

  async flush(sender: (item: OfflineMutation) => Promise<boolean>): Promise<{ flushed: number; failed: number; remaining: number }> {
    if (this.flushing) {
      return { flushed: 0, failed: 0, remaining: this.queue.length };
    }
    this.flushing = true;
    let flushed = 0;
    let failed = 0;
    const retryQueue: OfflineMutation[] = [];
    const batch = this.queue;
    this.queue = [];
    this.persist();

    try {
      for (const item of batch) {
        try {
          const ok = await sender(item);
          if (ok) {
            flushed += 1;
          } else {
            item.retries += 1;
            failed += 1;
            if (item.retries < this.maxRetries) retryQueue.push(item);
          }
        } catch {
          item.retries += 1;
          failed += 1;
          if (item.retries < this.maxRetries) retryQueue.push(item);
        }
      }
      // 将重试项与 flush 期间新入队的记录安全合并（不覆盖更新的 PROGRESS 记录）
      const newlyQueued = this.queue;
      const merged: OfflineMutation[] = [];
      for (const retryItem of retryQueue) {
        const supersededByNewerProgress =
          retryItem.type === 'PROGRESS' &&
          newlyQueued.some((n) => n.type === 'PROGRESS' && n.dedupeKey === retryItem.dedupeKey);
        if (!supersededByNewerProgress) merged.push(retryItem);
      }
      merged.push(...newlyQueued);
      this.queue = merged;
      this.persist();
      return { flushed, failed, remaining: this.queue.length };
    } finally {
      this.flushing = false;
    }
  }

  private load(): void {
    if (!this.storage) return;
    try {
      const raw = this.storage.getItem(this.storageKey);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (Array.isArray(parsed)) this.queue = parsed;
      }
    } catch {
      this.queue = [];
    }
  }

  private persist(): void {
    if (!this.storage) return;
    try {
      this.storage.setItem(this.storageKey, JSON.stringify(this.queue));
    } catch {
      // ignore quota error
    }
  }
}
