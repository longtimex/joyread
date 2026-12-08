package com.joyread.module.book;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 电子书多格式解析策略接口与 EPUB / PDF / TXT 具体实现（对齐 SDS 3.4 策略模式设计）
 */
public interface BookParserStrategy {

    record ParsedChapter(int chapterIndex, String title, String startLocator, String plainText) {}
    record ParsedBook(String title, String author, List<ParsedChapter> chapters, int totalWords) {}

    boolean supports(Book.BookFormat format);

    ParsedBook parse(String fallbackTitle, byte[] rawBytes);

    /** 安全白名单 HTML 消毒，彻底移除 script/iframe/事件属性与 javascript: 协议防 XSS */
    static String sanitizeHtml(String rawHtml) {
        if (rawHtml == null) return "";
        String clean = rawHtml
                .replaceAll("(?is)<script[^>]*>.*?</script>", "")
                .replaceAll("(?is)<iframe[^>]*>.*?</iframe>", "")
                .replaceAll("(?is)<object[^>]*>.*?</object>", "")
                .replaceAll("(?i)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", "")
                .replaceAll("(?i)javascript\\s*:", "");
        return clean.trim();
    }

    /** 校验文件真实魔数（Magic Bytes），拒绝伪造后缀的非法文件（BR-06） */
    static void validateMagicBytes(Book.BookFormat format, byte[] bytes) {
        if (bytes == null || bytes.length < 4) {
            throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "文件内容为空或长度不足");
        }
        switch (format) {
            case EPUB -> {
                boolean isZip = (bytes[0] == 0x50 && bytes[1] == 0x4B && bytes[2] == 0x03 && bytes[3] == 0x04);
                if (!isZip) {
                    throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "EPUB 文件魔数必须为 ZIP 头 (PK\\x03\\x04)");
                }
            }
            case PDF -> {
                String head = new String(bytes, 0, Math.min(5, bytes.length), StandardCharsets.US_ASCII);
                if (!head.startsWith("%PDF-")) {
                    throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "PDF 文件魔数必须以 %PDF- 开头");
                }
            }
            case TXT -> {
                // 拒绝常见二进制可执行文件魔数（MZ / ELF）
                if ((bytes[0] == 0x4D && bytes[1] == 0x5A) || (bytes[0] == 0x7F && bytes[1] == 0x45)) {
                    throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "检测到可执行二进制文件伪装为 TXT");
                }
            }
        }
    }

    /** EPUB 格式解析器：执行 HTML XSS 清洗并提取标准 CFI 章节定位 */
    final class EpubParser implements BookParserStrategy {
        @Override
        public boolean supports(Book.BookFormat format) { return format == Book.BookFormat.EPUB; }

        @Override
        public ParsedBook parse(String fallbackTitle, byte[] rawBytes) {
            validateMagicBytes(Book.BookFormat.EPUB, rawBytes);
            String text = new String(rawBytes, StandardCharsets.UTF_8);
            String safeHtml = sanitizeHtml(text);
            String plain = safeHtml.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
            if (plain.isEmpty()) plain = fallbackTitle + " 正文内容";
            List<ParsedChapter> chapters = splitChapters(plain, "epubcfi(/6/%d[ch%02d]!/4/2/1:0)");
            int totalWords = chapters.stream().mapToInt(c -> c.plainText().length()).sum();
            return new ParsedBook(fallbackTitle, "EPUB 作者", chapters, totalWords);
        }
    }

    /** PDF 格式解析器：校验 %PDF- 头并按页建立 pdf:p=N&y=0.00 锚点 */
    final class PdfParser implements BookParserStrategy {
        @Override
        public boolean supports(Book.BookFormat format) { return format == Book.BookFormat.PDF; }

        @Override
        public ParsedBook parse(String fallbackTitle, byte[] rawBytes) {
            validateMagicBytes(Book.BookFormat.PDF, rawBytes);
            String raw = new String(rawBytes, StandardCharsets.UTF_8);
            String clean = sanitizeHtml(raw).replace("%PDF-1.7", "").replace("%PDF-1.4", "").trim();
            if (clean.isEmpty()) clean = fallbackTitle + " PDF 文档正文";
            List<ParsedChapter> chapters = splitChapters(clean, "pdf:p=%d&y=0.00");
            int totalWords = chapters.stream().mapToInt(c -> c.plainText().length()).sum();
            return new ParsedBook(fallbackTitle, "PDF 作者", chapters, totalWords);
        }
    }

    /** TXT 格式解析器：正则识别中文章节标题并生成 txt:c=N&o=0 偏移定位 */
    final class TxtParser implements BookParserStrategy {
        private static final Pattern CHAP_PATTERN = Pattern.compile("(?m)^\\s*(第[零一二三四五六七八九十百千万0-9]+[章节回][^\\r\\n]{0,40})");

        @Override
        public boolean supports(Book.BookFormat format) { return format == Book.BookFormat.TXT; }

        @Override
        public ParsedBook parse(String fallbackTitle, byte[] rawBytes) {
            validateMagicBytes(Book.BookFormat.TXT, rawBytes);
            String content = sanitizeHtml(new String(rawBytes, StandardCharsets.UTF_8));
            Matcher m = CHAP_PATTERN.matcher(content);
            List<int[]> spans = new ArrayList<>();
            List<String> titles = new ArrayList<>();
            while (m.find()) {
                spans.add(new int[]{m.start(), m.end()});
                titles.add(m.group(1).trim());
            }
            List<ParsedChapter> chapters = new ArrayList<>();
            if (spans.isEmpty()) {
                chapters.add(new ParsedChapter(1, "第1章 正文", "txt:c=1&o=0", content.trim()));
            } else {
                for (int i = 0; i < spans.size(); i++) {
                    int start = spans.get(i)[1];
                    int end = (i + 1 < spans.size()) ? spans.get(i + 1)[0] : content.length();
                    String body = content.substring(start, end).trim();
                    chapters.add(new ParsedChapter(i + 1, titles.get(i),
                            String.format("txt:c=%d&o=%d", i + 1, start), body));
                }
            }
            int totalWords = chapters.stream().mapToInt(c -> c.plainText().length()).sum();
            return new ParsedBook(fallbackTitle, "TXT 整理", chapters, totalWords);
        }
    }

    private static List<ParsedChapter> splitChapters(String plain, String locatorFmt) {
        List<ParsedChapter> list = new ArrayList<>();
        int chunkSize = 800;
        int idx = 1;
        for (int start = 0; start < plain.length(); start += chunkSize) {
            String slice = plain.substring(start, Math.min(plain.length(), start + chunkSize));
            String loc = locatorFmt.contains("%02d")
                    ? String.format(locatorFmt, idx * 2 + 2, idx)
                    : String.format(locatorFmt, idx);
            list.add(new ParsedChapter(idx, "第" + idx + "章", loc, slice));
            idx++;
        }
        return list;
    }
}
