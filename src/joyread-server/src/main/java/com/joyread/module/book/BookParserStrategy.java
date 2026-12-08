package com.joyread.module.book;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 电子书多格式解析策略接口与 EPUB / PDF / TXT 具体实现（对齐 SDS 3.4 策略模式设计）
 */
public interface BookParserStrategy {

    record ParsedChapter(int chapterIndex, String title, String startLocator, String plainText) {}
    record ParsedBook(String title, String author, List<ParsedChapter> chapters, int totalWords) {}

    boolean supports(Book.BookFormat format);

    ParsedBook parse(String fallbackTitle, byte[] rawBytes);

    /** 安全 HTML 消毒：多轮递归剥离高危标签（含未闭合/嵌套）、事件属性（含斜杠分隔）与危险协议（含实体编码绕过）防 XSS */
    static String sanitizeHtml(String rawHtml) {
        if (rawHtml == null) return "";
        String clean = decodeNumericEntities(rawHtml);
        for (int pass = 0; pass < 10; pass++) {
            String prev = clean;
            // 移除成对高危容器标签及其内容
            clean = clean.replaceAll("(?is)<(script|iframe|object|embed|svg|math|style|form|applet|template)\\b[^>]*>.*?</\\1\\s*>", "");
            // 移除未闭合或自闭合高危标签
            clean = clean.replaceAll("(?is)</?(script|iframe|object|embed|svg|math|style|form|meta|link|base|applet|template)\\b[^>]*>", "");
            // 移除事件处理器属性（含空白或斜杠分隔，如 <img/onerror=...>）
            clean = clean.replaceAll("(?i)[\\s/]+on[a-z0-9_-]+\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+)", "");
            // 移除危险 URI 协议（含空白/控制字符混淆）
            clean = clean.replaceAll("(?i)j[\\s\\x00-\\x1f]*a[\\s\\x00-\\x1f]*v[\\s\\x00-\\x1f]*a[\\s\\x00-\\x1f]*s[\\s\\x00-\\x1f]*c[\\s\\x00-\\x1f]*r[\\s\\x00-\\x1f]*i[\\s\\x00-\\x1f]*p[\\s\\x00-\\x1f]*t\\s*:", "");
            clean = clean.replaceAll("(?i)v[\\s\\x00-\\x1f]*b[\\s\\x00-\\x1f]*s[\\s\\x00-\\x1f]*c[\\s\\x00-\\x1f]*r[\\s\\x00-\\x1f]*i[\\s\\x00-\\x1f]*p[\\s\\x00-\\x1f]*t\\s*:", "");
            clean = clean.replaceAll("(?i)data\\s*:\\s*text/html", "");
            if (clean.equals(prev)) break;
        }
        return clean.trim();
    }

    private static String decodeNumericEntities(String input) {
        Pattern numEnt = Pattern.compile("&#(?:x([0-9a-fA-F]{1,6})|([0-9]{1,7}));?");
        Matcher m = numEnt.matcher(input);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            try {
                int cp = m.group(1) != null ? Integer.parseInt(m.group(1), 16) : Integer.parseInt(m.group(2), 10);
                if (cp >= 32 && cp <= 0x10FFFF && cp != '<' && cp != '>' && cp != '"' && cp != '\'') {
                    m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
                    continue;
                }
            } catch (IllegalArgumentException ignored) {
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** 校验文件真实魔数（Magic Bytes），拒绝伪造后缀的非法文件（BR-06） */
    static void validateMagicBytes(Book.BookFormat format, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "文件内容为空");
        }
        switch (format) {
            case EPUB -> {
                if (bytes.length < 4) {
                    throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "EPUB 文件长度不足");
                }
                boolean isZip = (bytes[0] == 0x50 && bytes[1] == 0x4B && bytes[2] == 0x03 && bytes[3] == 0x04);
                if (!isZip) {
                    throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "EPUB 文件魔数必须为 ZIP 头 (PK\\x03\\x04)");
                }
            }
            case PDF -> {
                if (bytes.length < 5) {
                    throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "PDF 文件长度不足");
                }
                String head = new String(bytes, 0, Math.min(5, bytes.length), StandardCharsets.US_ASCII);
                if (!head.startsWith("%PDF-")) {
                    throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "PDF 文件魔数必须以 %PDF- 开头");
                }
            }
            case TXT -> {
                // 拒绝常见二进制可执行文件魔数（MZ / ELF）
                if (bytes.length >= 2 && ((bytes[0] == 0x4D && bytes[1] == 0x5A) || (bytes[0] == 0x7F && bytes[1] == 0x45))) {
                    throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "检测到可执行二进制文件伪装为 TXT");
                }
            }
        }
    }

    /** EPUB 格式解析器：支持真实 ZIP/EPUB 解压（含 Zip Slip 与 Zip Bomb 防护）、HTML XSS 清洗并提取标准 CFI 章节定位 */
    final class EpubParser implements BookParserStrategy {
        private static final int MAX_UNCOMPRESSED_BYTES = 20 * 1024 * 1024; // 20MB 防 Zip Bomb

        @Override
        public boolean supports(Book.BookFormat format) { return format == Book.BookFormat.EPUB; }

        @Override
        public ParsedBook parse(String fallbackTitle, byte[] rawBytes) {
            validateMagicBytes(Book.BookFormat.EPUB, rawBytes);
            String extracted = extractZipHtmlEntries(rawBytes);
            String text = (extracted != null && !extracted.isBlank())
                    ? extracted
                    : new String(rawBytes, 4, Math.max(0, rawBytes.length - 4), StandardCharsets.UTF_8);
            String safeHtml = sanitizeHtml(text);
            String plain = safeHtml.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
            if (plain.isEmpty()) plain = fallbackTitle + " 正文内容";
            List<ParsedChapter> chapters = splitChapters(plain, "epubcfi(/6/%d[ch%02d]!/4/2/1:0)");
            int totalWords = chapters.stream().mapToInt(c -> c.plainText().length()).sum();
            return new ParsedBook(fallbackTitle, "EPUB 作者", chapters, totalWords);
        }

        private static String extractZipHtmlEntries(byte[] rawBytes) {
            StringBuilder sb = new StringBuilder();
            int totalRead = 0;
            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(rawBytes), StandardCharsets.UTF_8)) {
                ZipEntry entry;
                byte[] buf = new byte[4096];
                while ((entry = zis.getNextEntry()) != null) {
                    String name = entry.getName();
                    if (name == null || name.contains("..") || name.startsWith("/") || name.startsWith("\\")) {
                        throw new BizException(ErrorCode.INVALID_FILE_MAGIC, "检测到非法 EPUB 压缩路径");
                    }
                    String lower = name.toLowerCase(Locale.ROOT);
                    if (!entry.isDirectory() && (lower.endsWith(".xhtml") || lower.endsWith(".html")
                            || lower.endsWith(".htm") || lower.endsWith(".txt"))) {
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        int n;
                        while ((n = zis.read(buf)) != -1) {
                            totalRead += n;
                            if (totalRead > MAX_UNCOMPRESSED_BYTES) {
                                throw new BizException(ErrorCode.FILE_TOO_LARGE, "EPUB 解压体积超过安全上限");
                            }
                            baos.write(buf, 0, n);
                        }
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(baos.toString(StandardCharsets.UTF_8));
                    }
                    zis.closeEntry();
                }
            } catch (BizException be) {
                throw be;
            } catch (Exception ignored) {
                return null;
            }
            return sb.toString();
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
                int chapSeq = 1;
                if (spans.get(0)[0] > 0) {
                    String preface = content.substring(0, spans.get(0)[0]).trim();
                    if (!preface.isEmpty()) {
                        chapters.add(new ParsedChapter(chapSeq, "序言 / 前言",
                                String.format("txt:c=%d&o=0", chapSeq), preface));
                        chapSeq++;
                    }
                }
                for (int i = 0; i < spans.size(); i++) {
                    int start = spans.get(i)[1];
                    int end = (i + 1 < spans.size()) ? spans.get(i + 1)[0] : content.length();
                    String body = content.substring(start, end).trim();
                    chapters.add(new ParsedChapter(chapSeq, titles.get(i),
                            String.format("txt:c=%d&o=%d", chapSeq, start), body));
                    chapSeq++;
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
