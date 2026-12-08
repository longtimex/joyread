/**
 * SSE 增量流帧解析器（对应 FR-05-4 AI 伴读流式问答）
 * 兼容服务端输出的 `event: delta` / `data: {...}` / `event: done` 帧协议。
 */
export interface SseEvent {
  event: string;
  data: string;
}

export function parseSseBuffer(rawChunk: string): SseEvent[] {
  const events: SseEvent[] = [];
  const blocks = rawChunk.replace(/\r\n/g, '\n').split('\n\n');
  for (const block of blocks) {
    const trimmed = block.trim();
    if (!trimmed) continue;
    let eventName = 'message';
    const dataLines: string[] = [];
    for (const line of trimmed.split('\n')) {
      if (line.startsWith('event:')) {
        eventName = line.slice(6).trim();
      } else if (line.startsWith('data:')) {
        dataLines.push(line.slice(5).trim());
      }
    }
    if (dataLines.length > 0) {
      events.push({ event: eventName, data: dataLines.join('\n') });
    }
  }
  return events;
}

/**
 * 防剧透显示决策辅助函数（对应 FR-07-2 / 客户端二次防护）
 */
export function shouldMaskSpoiler(postProgressPct: number, viewerProgressPct: number, revealedIds: Set<number>, postId: number): boolean {
  if (revealedIds.has(postId)) return false;
  return postProgressPct > viewerProgressPct;
}
