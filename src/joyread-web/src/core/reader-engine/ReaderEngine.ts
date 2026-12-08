import type { AnnotationItem, BookFormat, ReaderThemeConfig } from '@/types/models';

export interface LocatorState {
  locator: string;
  chapterIndex: number;
  progressPercent: number;
}

/**
 * 统一跨端阅读引擎接口（对齐 SDS 3.1.1 & 4.1 IReaderEngine 适配器模式）
 */
export interface IReaderEngine {
  readonly format: BookFormat;
  load(sourceUrl: string, initialLocator?: string): Promise<void>;
  goTo(locator: string): Promise<LocatorState>;
  nextPage(): Promise<LocatorState>;
  prevPage(): Promise<LocatorState>;
  applyTheme(config: ReaderThemeConfig): void;
  renderAnnotations(list: AnnotationItem[]): void;
  getCurrentState(): LocatorState;
  destroy(): void;
}

/** 校验并解析三格式统一 Locator */
export function parseUnifiedLocator(locator: string): { format: BookFormat; chapterOrPage: number; offset: number } {
  if (locator.startsWith('epubcfi(')) {
    const m = locator.match(/\[ch(\d+)]/i);
    return { format: 'EPUB', chapterOrPage: m ? Number(m[1]) : 1, offset: 0 };
  }
  if (locator.startsWith('pdf:p=')) {
    const pm = locator.match(/p=(\d+)/);
    const ym = locator.match(/y=([0-9.]+)/);
    return { format: 'PDF', chapterOrPage: pm ? Number(pm[1]) : 1, offset: ym ? Number(ym[1]) : 0 };
  }
  if (locator.startsWith('txt:c=')) {
    const cm = locator.match(/c=(\d+)/);
    const om = locator.match(/o=(\d+)/);
    return { format: 'TXT', chapterOrPage: cm ? Number(cm[1]) : 1, offset: om ? Number(om[1]) : 0 };
  }
  throw new Error(`Unsupported locator format: ${locator}`);
}

/** 根据个人平滑读速估算剩余阅读分钟数（FR-03-6） */
export function estimateRemainingMinutes(totalWords: number, progressPercent: number, avgCpm: number): number {
  const safeCpm = Math.max(100, avgCpm);
  const remainWords = Math.max(0, totalWords * (100 - Math.min(100, Math.max(0, progressPercent))) / 100);
  return Math.max(1, Math.ceil(remainWords / safeCpm));
}

export class EpubEngineAdapter implements IReaderEngine {
  readonly format: BookFormat = 'EPUB';
  private state: LocatorState = { locator: 'epubcfi(/6/4[ch01]!/4/2/1:0)', chapterIndex: 1, progressPercent: 0 };
  private annotations: AnnotationItem[] = [];
  private theme?: ReaderThemeConfig;

  async load(_sourceUrl: string, initialLocator?: string): Promise<void> {
    if (initialLocator) await this.goTo(initialLocator);
  }

  async goTo(locator: string): Promise<LocatorState> {
    const parsed = parseUnifiedLocator(locator);
    this.state = { locator, chapterIndex: parsed.chapterOrPage, progressPercent: Math.min(100, parsed.chapterOrPage * 8) };
    return this.state;
  }

  async nextPage(): Promise<LocatorState> {
    const nextChap = this.state.chapterIndex + 1;
    const loc = `epubcfi(/6/${nextChap * 2 + 2}[ch${String(nextChap).padStart(2, '0')}]!/4/2/1:0)`;
    return this.goTo(loc);
  }

  async prevPage(): Promise<LocatorState> {
    const prevChap = Math.max(1, this.state.chapterIndex - 1);
    const loc = `epubcfi(/6/${prevChap * 2 + 2}[ch${String(prevChap).padStart(2, '0')}]!/4/2/1:0)`;
    return this.goTo(loc);
  }

  applyTheme(config: ReaderThemeConfig): void { this.theme = config; }
  renderAnnotations(list: AnnotationItem[]): void { this.annotations = [...list]; }
  getCurrentState(): LocatorState { return { ...this.state }; }
  getRenderedAnnotationCount(): number { return this.annotations.length; }
  getAppliedTheme(): ReaderThemeConfig | undefined { return this.theme; }
  destroy(): void { this.annotations = []; }
}

export class PdfEngineAdapter implements IReaderEngine {
  readonly format: BookFormat = 'PDF';
  private state: LocatorState = { locator: 'pdf:p=1&y=0.00', chapterIndex: 1, progressPercent: 0 };
  private totalPages = 100;

  async load(_sourceUrl: string, initialLocator?: string): Promise<void> {
    if (initialLocator) await this.goTo(initialLocator);
  }

  async goTo(locator: string): Promise<LocatorState> {
    const p = parseUnifiedLocator(locator);
    this.state = { locator, chapterIndex: p.chapterOrPage, progressPercent: Math.min(100, (p.chapterOrPage / this.totalPages) * 100) };
    return this.state;
  }

  async nextPage(): Promise<LocatorState> { return this.goTo(`pdf:p=${Math.min(this.totalPages, this.state.chapterIndex + 1)}&y=0.00`); }
  async prevPage(): Promise<LocatorState> { return this.goTo(`pdf:p=${Math.max(1, this.state.chapterIndex - 1)}&y=0.00`); }
  applyTheme(_config: ReaderThemeConfig): void {}
  renderAnnotations(_list: AnnotationItem[]): void {}
  getCurrentState(): LocatorState { return { ...this.state }; }
  destroy(): void {}
}

export class TxtEngineAdapter implements IReaderEngine {
  readonly format: BookFormat = 'TXT';
  private state: LocatorState = { locator: 'txt:c=1&o=0', chapterIndex: 1, progressPercent: 0 };

  async load(_sourceUrl: string, initialLocator?: string): Promise<void> {
    if (initialLocator) await this.goTo(initialLocator);
  }

  async goTo(locator: string): Promise<LocatorState> {
    const p = parseUnifiedLocator(locator);
    this.state = { locator, chapterIndex: p.chapterOrPage, progressPercent: Math.min(100, p.chapterOrPage * 10) };
    return this.state;
  }

  async nextPage(): Promise<LocatorState> { return this.goTo(`txt:c=${this.state.chapterIndex + 1}&o=0`); }
  async prevPage(): Promise<LocatorState> { return this.goTo(`txt:c=${Math.max(1, this.state.chapterIndex - 1)}&o=0`); }
  applyTheme(_config: ReaderThemeConfig): void {}
  renderAnnotations(_list: AnnotationItem[]): void {}
  getCurrentState(): LocatorState { return { ...this.state }; }
  destroy(): void {}
}

export function createReaderEngine(format: BookFormat): IReaderEngine {
  switch (format) {
    case 'EPUB': return new EpubEngineAdapter();
    case 'PDF': return new PdfEngineAdapter();
    case 'TXT': return new TxtEngineAdapter();
  }
}
