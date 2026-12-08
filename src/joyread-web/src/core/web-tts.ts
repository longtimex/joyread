/**
 * Web 桌面端语音听书控制器（基于浏览器 Web Speech API，支持 0.75x~2.0x 变速、分段朗读与无头环境降级）
 */
export interface TtsState {
  speaking: boolean;
  paused: boolean;
  rate: number;
  currentParagraphIndex: number;
  totalParagraphs: number;
}

export class WebTtsController {
  private rate = 1.0;
  private speaking = false;
  private paused = false;
  private paragraphs: string[] = [];
  private cursor = 0;
  private sessionToken = 0;

  getState(): TtsState {
    return {
      speaking: this.speaking,
      paused: this.paused,
      rate: this.rate,
      currentParagraphIndex: this.cursor,
      totalParagraphs: this.paragraphs.length,
    };
  }

  setRate(nextRate: number): number {
    this.rate = Math.round(Math.max(0.75, Math.min(2.0, Number.isFinite(nextRate) ? nextRate : 1.0)) * 100) / 100;
    return this.rate;
  }

  cycleRate(): number {
    const presets = [0.75, 1.0, 1.25, 1.5, 2.0];
    const idx = presets.findIndex((p) => p >= this.rate + 0.01);
    return this.setRate(idx >= 0 ? presets[idx] : presets[0]);
  }

  loadText(rawText: string): number {
    this.paragraphs = String(rawText || '')
      .split(/[\n。！？!?]+/)
      .map((s) => s.trim())
      .filter((s) => s.length > 0);
    this.cursor = 0;
    return this.paragraphs.length;
  }

  start(rawText?: string, onFinish?: () => void): boolean {
    if (rawText !== undefined) this.loadText(rawText);
    if (this.paragraphs.length === 0) return false;
    this.speaking = true;
    this.paused = false;
    this.speakCurrent(onFinish);
    return true;
  }

  pause(): void {
    if (!this.speaking) return;
    this.paused = true;
    (globalThis as any).speechSynthesis?.pause?.();
  }

  resume(): void {
    if (!this.speaking) return;
    this.paused = false;
    (globalThis as any).speechSynthesis?.resume?.();
  }

  stop(): void {
    this.sessionToken += 1;
    this.speaking = false;
    this.paused = false;
    this.cursor = 0;
    (globalThis as any).speechSynthesis?.cancel?.();
  }

  private speakCurrent(onFinish?: () => void): void {
    const synth = (globalThis as any).speechSynthesis;
    const UtteranceCtor = (globalThis as any).SpeechSynthesisUtterance;
    if (!synth || !UtteranceCtor) return;
    if (!this.speaking || this.cursor >= this.paragraphs.length) {
      this.speaking = false;
      onFinish?.();
      return;
    }
    const token = ++this.sessionToken;
    synth.cancel();
    const utt = new UtteranceCtor(this.paragraphs[this.cursor]);
    utt.lang = 'zh-CN';
    utt.rate = this.rate;
    utt.onend = () => {
      if (token !== this.sessionToken || !this.speaking) return;
      this.cursor += 1;
      if (this.cursor < this.paragraphs.length) {
        this.speakCurrent(onFinish);
      } else {
        this.speaking = false;
        onFinish?.();
      }
    };
    utt.onerror = () => {
      if (token !== this.sessionToken) return;
      this.speaking = false;
      this.paused = false;
      onFinish?.();
    };
    synth.speak(utt);
  }
}
