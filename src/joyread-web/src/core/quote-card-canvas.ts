import { QUOTE_CARD_TEMPLATES } from './undo-queue.ts';

export type QuoteTemplateKey = keyof typeof QUOTE_CARD_TEMPLATES;

export interface QuoteCardPayload {
  quoteText: string;
  bookTitle: string;
  author: string;
  noteContent?: string;
  template: QuoteTemplateKey;
}

function escapeXml(raw: string): string {
  return String(raw || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;');
}

/**
 * 中英混排智能折行（按视觉宽度估算：中文计 2，ASCII 计 1）
 */
export function wrapQuoteLines(text: string, maxUnitsPerLine = 34, maxLines = 6): string[] {
  const clean = String(text || '').trim().replace(/\s+/g, ' ');
  if (!clean) return ['（暂无摘录正文）'];
  const lines: string[] = [];
  let cur = '';
  let units = 0;

  for (const ch of clean) {
    const w = ch.charCodeAt(0) > 255 ? 2 : 1;
    if (units + w > maxUnitsPerLine && cur.length > 0) {
      lines.push(cur);
      if (lines.length >= maxLines) {
        const chars = Array.from(lines[lines.length - 1]);
        lines[lines.length - 1] = chars.slice(0, -1).join('') + '…';
        return lines;
      }
      cur = ch;
      units = w;
    } else {
      cur += ch;
      units += w;
    }
  }
  if (cur) lines.push(cur);
  return lines;
}

/**
 * 纯客户端本地生成高清晰度书摘金句分享卡片（SVG 矢量直出，支持浏览器转 Canvas PNG 下载）
 */
export function renderQuoteCardSvg(payload: QuoteCardPayload): string {
  const tpl = Object.prototype.hasOwnProperty.call(QUOTE_CARD_TEMPLATES, payload.template)
    ? QUOTE_CARD_TEMPLATES[payload.template]
    : QUOTE_CARD_TEMPLATES.parchment;
  const lines = wrapQuoteLines(payload.quoteText, 34, 6);
  const noteLines = payload.noteContent ? wrapQuoteLines('批注：' + payload.noteContent, 40, 2) : [];
  const height = 250 + lines.length * 36 + noteLines.length * 24;

  const quoteTspans = lines
    .map((line, i) => `<tspan x="44" y="${116 + i * 36}">${escapeXml(line)}</tspan>`)
    .join('');

  const noteY = 128 + lines.length * 36;
  const noteBlock = noteLines.length
    ? `<text font-family="Noto Sans SC, sans-serif" font-size="14" fill="${tpl.fg}" opacity="0.72">${noteLines
        .map((l, i) => `<tspan x="44" y="${noteY + i * 24}">${escapeXml(l)}</tspan>`)
        .join('')}</text>`
    : '';

  const footerY = height - 42;
  return [
    `<svg xmlns="http://www.w3.org/2000/svg" width="600" height="${height}" viewBox="0 0 600 ${height}">`,
    `<rect width="600" height="${height}" rx="20" fill="${tpl.bg}" />`,
    `<rect x="18" y="18" width="564" height="${height - 36}" rx="14" fill="none" stroke="${tpl.accent}" stroke-opacity="0.28" stroke-width="1.5" />`,
    `<text x="44" y="68" font-family="Georgia, serif" font-size="44" fill="${tpl.accent}" opacity="0.6">“</text>`,
    `<text font-family="Noto Serif SC, Songti SC, serif" font-size="21" fill="${tpl.fg}">${quoteTspans}</text>`,
    noteBlock,
    `<line x1="44" y1="${footerY - 26}" x2="556" y2="${footerY - 26}" stroke="${tpl.accent}" stroke-opacity="0.25" />`,
    `<text x="44" y="${footerY}" font-family="Noto Sans SC, sans-serif" font-size="14" font-weight="600" fill="${tpl.fg}">—— 《${escapeXml(payload.bookTitle)}》 · ${escapeXml(payload.author)}</text>`,
    `<text x="556" y="${footerY}" text-anchor="end" font-family="Noto Sans SC, sans-serif" font-size="12" fill="${tpl.accent}">悦读云 JoyRead</text>`,
    `</svg>`,
  ].join('');
}
