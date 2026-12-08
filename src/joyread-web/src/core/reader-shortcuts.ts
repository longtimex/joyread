/**
 * 阅读器与复习工作台全键盘快捷键调度 + 4 套护眼视觉主题预设（UX-01 / UX-03）
 */
export type ReaderThemeId = 'paper' | 'day' | 'sepia' | 'dark';

export interface ThemePalette {
  id: ReaderThemeId;
  name: string;
  pageBg: string;
  chromeBg: string;
  textColor: string;
  mutedColor: string;
  borderColor: string;
}

export const READER_THEME_PALETTES: Record<ReaderThemeId, ThemePalette> = {
  paper: {
    id: 'paper',
    name: '米白护眼',
    pageBg: '#FAF7F0',
    chromeBg: '#F3EDE0',
    textColor: '#2C241E',
    mutedColor: '#6B6257',
    borderColor: '#E5DCCB',
  },
  day: {
    id: 'day',
    name: '纯净日间',
    pageBg: '#FFFFFF',
    chromeBg: '#F8FAFC',
    textColor: '#0F172A',
    mutedColor: '#64748B',
    borderColor: '#E2E8F0',
  },
  sepia: {
    id: 'sepia',
    name: '羊皮暖纸',
    pageBg: '#F4EBD0',
    chromeBg: '#EBDFBE',
    textColor: '#3B2F23',
    mutedColor: '#73604B',
    borderColor: '#D8C7A0',
  },
  dark: {
    id: 'dark',
    name: '深夜护眼',
    pageBg: '#12151C',
    chromeBg: '#1A1F29',
    textColor: '#E2E8F0',
    mutedColor: '#94A3B8',
    borderColor: '#2D3545',
  },
};

export type ReaderShortcutAction =
  | 'PREV_CHAPTER'
  | 'NEXT_CHAPTER'
  | 'TOGGLE_ZEN'
  | 'CYCLE_THEME'
  | 'FONT_INC'
  | 'FONT_DEC'
  | 'ADD_BOOKMARK'
  | 'EXIT_OVERLAY'
  | null;

export type ReviewShortcutAction = 'FLIP' | 'RATE_1' | 'RATE_2' | 'RATE_3' | 'RATE_4' | null;

export interface MinimalKeyEvent {
  key: string;
  ctrlKey?: boolean;
  metaKey?: boolean;
  altKey?: boolean;
  targetTagName?: string;
  isContentEditable?: boolean;
}

export function isEditableTarget(ev: MinimalKeyEvent): boolean {
  if (ev.isContentEditable) return true;
  const tag = (ev.targetTagName || '').toUpperCase();
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT';
}

export function resolveReaderShortcut(ev: MinimalKeyEvent): ReaderShortcutAction {
  if (ev.ctrlKey || ev.metaKey || ev.altKey) return null;
  if (ev.key === 'Escape') return 'EXIT_OVERLAY';
  if (isEditableTarget(ev)) return null;
  switch (ev.key) {
    case 'ArrowLeft':
    case 'k':
    case 'K':
      return 'PREV_CHAPTER';
    case 'ArrowRight':
    case 'j':
    case 'J':
      return 'NEXT_CHAPTER';
    case 'f':
    case 'F':
      return 'TOGGLE_ZEN';
    case 't':
    case 'T':
      return 'CYCLE_THEME';
    case '+':
    case '=':
      return 'FONT_INC';
    case '-':
    case '_':
      return 'FONT_DEC';
    case 'b':
    case 'B':
      return 'ADD_BOOKMARK';
    default:
      return null;
  }
}

export function resolveReviewShortcut(ev: MinimalKeyEvent, flipped: boolean): ReviewShortcutAction {
  if (ev.ctrlKey || ev.metaKey || ev.altKey || isEditableTarget(ev)) return null;
  if (!flipped && (ev.key === ' ' || ev.key === 'Enter')) return 'FLIP';
  if (flipped) {
    if (ev.key === '1') return 'RATE_1';
    if (ev.key === '2') return 'RATE_2';
    if (ev.key === '3') return 'RATE_3';
    if (ev.key === '4') return 'RATE_4';
  }
  return null;
}

export function nextReaderTheme(current: ReaderThemeId): ReaderThemeId {
  const order: ReaderThemeId[] = ['paper', 'day', 'sepia', 'dark'];
  return order[(order.indexOf(current) + 1) % order.length];
}
