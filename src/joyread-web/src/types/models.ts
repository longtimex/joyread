export type BookFormat = 'EPUB' | 'PDF' | 'TXT';
export type ReadStatus = 'WANT' | 'READING' | 'FINISHED' | 'ARCHIVED';
export type ReaderTheme = 'paper' | 'day' | 'sepia' | 'dark';

export interface UserProfile {
  id: number;
  email: string;
  nickname: string;
  role: 'USER' | 'ADMIN';
  preferenceJson: string;
  dailyGoalMin: number;
  avgReadingCpm: number;
  streakFreezeCount: number;
  storageQuotaBytes: number;
  storageUsedBytes: number;
  aiQuotaDaily: number;
}

export interface BookItem {
  id: number;
  title: string;
  author: string;
  format: BookFormat;
  fileHash: string;
  fileSize: number;
  totalWords: number;
  totalChapters: number;
  parseStatus: 'UPLOADING' | 'PARSING' | 'READY' | 'FAILED' | 'BLOCKED';
  isPublicSample: boolean;
}

export interface BookshelfEntry {
  shelfId: number;
  bookId: number;
  categoryName: string;
  readStatus: ReadStatus;
  rating?: number;
  shortReview?: string;
  pinned: boolean;
  deleted: boolean;
  lastReadAt?: number;
  book: BookItem;
}

export interface AnnotationItem {
  uuid: string;
  bookId: number;
  type: 'HIGHLIGHT' | 'BOOKMARK' | 'NOTE';
  chapterIndex: number;
  locatorRange: string;
  quoteText: string;
  noteContent: string;
  color: 'YELLOW' | 'GREEN' | 'BLUE' | 'PINK' | 'RED';
  tags: string[];
  syncVersion: number;
  clientUpdatedAt: number;
}

export interface ReviewCardItem {
  uuid: string;
  bookId: number;
  cardType: 'QA' | 'CLOZE';
  frontContent: string;
  backContent: string;
  easeFactor: number;
  intervalDays: number;
  repetitions: number;
  nextReviewDate: string;
  status: string;
}

export interface ClubPostItem {
  id: number;
  clubId: number;
  authorNickname: string;
  unlockChapterIndex: number;
  spoilerMasked: boolean;
  quoteText: string | null;
  content: string | null;
  unlockHint: string | null;
  likeCount: number;
  pinned: boolean;
}

export interface ReaderThemeConfig {
  theme: ReaderTheme;
  fontSize: number;
  lineHeight: number;
  fontFamily: string;
  dyslexiaFriendly: boolean;
  dualColumn: boolean;
}
