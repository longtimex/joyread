/**
 * 沉浸式阅读白噪音程序化合成器（基于 Web Audio API，零外部音频依赖）
 * 支持：off（关闭）、rain（细雨白噪音）、cafe（咖啡馆暖棕噪音）、library（图书馆轻柔环境音）
 */
export type AmbiencePreset = 'off' | 'rain' | 'cafe' | 'library';

export interface AmbiencePresetMeta {
  id: AmbiencePreset;
  label: string;
  filterFreqHz: number;
  baseGain: number;
}

export const AMBIENCE_PRESETS: Record<AmbiencePreset, AmbiencePresetMeta> = {
  off: { id: 'off', label: '静音关闭', filterFreqHz: 0, baseGain: 0 },
  rain: { id: 'rain', label: '窗外细雨', filterFreqHz: 950, baseGain: 0.14 },
  cafe: { id: 'cafe', label: '暖意书咖', filterFreqHz: 420, baseGain: 0.18 },
  library: { id: 'library', label: '静谧图书馆', filterFreqHz: 1400, baseGain: 0.08 },
};

export class AmbienceAudioController {
  private preset: AmbiencePreset = 'off';
  private volume = 0.6;
  private ctx: AudioContext | null = null;
  private gainNode: GainNode | null = null;
  private sourceNode: AudioBufferSourceNode | null = null;

  getState(): { preset: AmbiencePreset; volume: number; active: boolean } {
    return { preset: this.preset, volume: this.volume, active: this.preset !== 'off' };
  }

  setVolume(vol: number): number {
    this.volume = Math.max(0, Math.min(1, Number.isFinite(vol) ? vol : 0.6));
    if (this.gainNode && this.ctx && this.preset !== 'off') {
      const target = AMBIENCE_PRESETS[this.preset].baseGain * this.volume;
      this.gainNode.gain.setTargetAtTime(target, this.ctx.currentTime, 0.12);
    }
    return this.volume;
  }

  cyclePreset(): AmbiencePreset {
    const order: AmbiencePreset[] = ['off', 'rain', 'cafe', 'library'];
    const next = order[(order.indexOf(this.preset) + 1) % order.length];
    this.setPreset(next);
    return next;
  }

  setPreset(next: AmbiencePreset): AmbiencePreset {
    this.preset = AMBIENCE_PRESETS[next] ? next : 'off';
    this.stopAudioNodes();
    if (this.preset === 'off') return this.preset;

    // 浏览器环境实时合成低通滤波噪声，非浏览器测试环境静默降级维护状态
    const AudioCtxCtor = (globalThis as any).AudioContext || (globalThis as any).webkitAudioContext;
    if (!AudioCtxCtor) return this.preset;

    try {
      if (!this.ctx) this.ctx = new AudioCtxCtor();
      const ctx = this.ctx!;
      if (ctx.state === 'suspended') {
        ctx.resume?.().catch?.(() => {});
      }
      const sampleRate = ctx.sampleRate || 44100;
      const length = sampleRate * 2;
      const buffer = ctx.createBuffer(1, length, sampleRate);
      const data = buffer.getChannelData(0);
      let lastOut = 0;
      for (let i = 0; i < length; i++) {
        const white = Math.random() * 2 - 1;
        // 暖棕/粉红滤波使声音更柔和不刺耳
        lastOut = (lastOut + 0.04 * white) / 1.04;
        data[i] = this.preset === 'cafe' ? lastOut * 2.5 : (white * 0.35 + lastOut * 1.4);
      }

      const src = ctx.createBufferSource();
      src.buffer = buffer;
      src.loop = true;

      const filter = ctx.createBiquadFilter();
      filter.type = 'lowpass';
      filter.frequency.value = AMBIENCE_PRESETS[this.preset].filterFreqHz;

      const gain = ctx.createGain();
      gain.gain.value = 0.0001;
      gain.gain.setTargetAtTime(AMBIENCE_PRESETS[this.preset].baseGain * this.volume, ctx.currentTime, 0.25);

      src.connect(filter);
      filter.connect(gain);
      gain.connect(ctx.destination);
      src.start();

      this.sourceNode = src;
      this.gainNode = gain;
    } catch {
      // 忽略自动播放策略限制，待下次用户手势激活
    }
    return this.preset;
  }

  dispose(): void {
    this.stopAudioNodes();
    this.preset = 'off';
    if (this.ctx) {
      this.ctx.close?.().catch?.(() => {});
      this.ctx = null;
    }
  }

  private stopAudioNodes(): void {
    if (this.sourceNode) {
      try {
        this.sourceNode.stop();
        this.sourceNode.disconnect();
      } catch {
        // already stopped
      }
      this.sourceNode = null;
    }
    if (this.gainNode) {
      try {
        this.gainNode.disconnect();
      } catch {
        // ignore
      }
      this.gainNode = null;
    }
  }
}
