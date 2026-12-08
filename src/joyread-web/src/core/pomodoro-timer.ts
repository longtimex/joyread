/**
 * 沉浸式阅读番茄钟计时引擎（支持 5~90 分钟专注配置、暂停/恢复、进度百分比与完成回调）
 */
export type PomodoroPhase = 'IDLE' | 'FOCUS' | 'PAUSED' | 'COMPLETED';

export interface PomodoroSnapshot {
  phase: PomodoroPhase;
  focusMinutes: number;
  remainingSeconds: number;
  progressPct: number;
  formattedTime: string;
}

export class PomodoroTimerEngine {
  private focusMinutes: number;
  private remainingSeconds: number;
  private phase: PomodoroPhase = 'IDLE';

  constructor(focusMinutes = 25) {
    const safeMin = Number.isFinite(focusMinutes) ? focusMinutes : 25;
    this.focusMinutes = Math.max(5, Math.min(90, Math.round(safeMin)));
    this.remainingSeconds = this.focusMinutes * 60;
  }

  getSnapshot(): PomodoroSnapshot {
    const total = this.focusMinutes * 60;
    const done = Math.max(0, total - this.remainingSeconds);
    const pct = total > 0 ? Math.min(100, Math.round((done / total) * 100)) : 0;
    const mins = String(Math.floor(this.remainingSeconds / 60)).padStart(2, '0');
    const secs = String(this.remainingSeconds % 60).padStart(2, '0');
    return {
      phase: this.phase,
      focusMinutes: this.focusMinutes,
      remainingSeconds: this.remainingSeconds,
      progressPct: pct,
      formattedTime: `${mins}:${secs}`,
    };
  }

  start(): PomodoroSnapshot {
    if (this.phase === 'COMPLETED' || this.remainingSeconds <= 0) {
      this.remainingSeconds = this.focusMinutes * 60;
    }
    this.phase = 'FOCUS';
    return this.getSnapshot();
  }

  pause(): PomodoroSnapshot {
    if (this.phase === 'FOCUS') this.phase = 'PAUSED';
    return this.getSnapshot();
  }

  reset(newFocusMinutes?: number): PomodoroSnapshot {
    if (newFocusMinutes !== undefined) {
      const safeMin = Number.isFinite(newFocusMinutes) ? newFocusMinutes : 25;
      this.focusMinutes = Math.max(5, Math.min(90, Math.round(safeMin)));
    }
    this.remainingSeconds = this.focusMinutes * 60;
    this.phase = 'IDLE';
    return this.getSnapshot();
  }

  tick(deltaSeconds = 1): { completedNow: boolean; snapshot: PomodoroSnapshot } {
    if (this.phase !== 'FOCUS') {
      return { completedNow: false, snapshot: this.getSnapshot() };
    }
    this.remainingSeconds = Math.max(0, this.remainingSeconds - Math.max(1, deltaSeconds));
    if (this.remainingSeconds === 0) {
      this.phase = 'COMPLETED';
      return { completedNow: true, snapshot: this.getSnapshot() };
    }
    return { completedNow: false, snapshot: this.getSnapshot() };
  }
}
