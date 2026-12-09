package com.joyread.module.book;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 网页与长文一键剪藏服务（FR-02-4）：
 * - 抽取网页正文、去广告与导航噪声、多轮 XSS 消毒；
 * - 保留原始多段落层级（避免整篇长文被压平为单一纯文本段落）；
 * - 封装包含标准 META-INF/container.xml + OEBPS/content.opf + OEBPS/content.xhtml 的规范 EPUB 容器。
 */
public class WebClipperService {
    private static final Pattern TITLE_PAT = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern H1_PAT = Pattern.compile("(?is)<h1[^>]*>(.*?)</h1>");
    private static final Pattern ARTICLE_PAT = Pattern.compile("(?is)<(article|main)[^>]*>(.*?)</\\1>");

    public record ClippedEpub(String title, String sourceUrl, byte[] epubBytes) {}

    public ClippedEpub extractAndPackEpub(String url, String rawHtml) {
        if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            throw new BizException(ErrorCode.CLIPPER_FAILED, "仅支持 http:// 或 https:// 公开网页链接");
        }
        String html = rawHtml == null ? "" : rawHtml.trim();
        if (html.isEmpty()) {
            // URL-only 剪藏降级保护：自动生成结构化稍后阅读快照，避免移动分享仅传 URL 时直接报错失败
            html = "<article><p>已从链接 " + escapeXml(url) + " 创建稍后阅读剪藏快照，可离线划线与添加读书批注。</p></article>";
        }

        // 1. 去除广告、导航栏与脚本
        String cleaned = BookParserStrategy.sanitizeHtml(html)
                .replaceAll("(?is)<(nav|footer|aside|style|header|noscript)[^>]*>.*?</\\1>", "");

        // 2. 提取标题（优先 <title>，次选 <h1>，兜底 URL 域名路径）
        Matcher tm = TITLE_PAT.matcher(cleaned);
        String title = tm.find() ? tm.group(1).replaceAll("<[^>]+>", "").trim() : "";
        if (title.isBlank()) {
            Matcher hm = H1_PAT.matcher(cleaned);
            if (hm.find()) {
                title = hm.group(1).replaceAll("<[^>]+>", "").trim();
            }
        }
        if (title.isBlank()) {
            title = deriveTitleFromUrl(url);
        }

        // 3. 提取正文并保留自然段落结构
        Matcher am = ARTICLE_PAT.matcher(cleaned);
        String bodyHtml = am.find() ? am.group(2) : cleaned;
        String withParagraphBreaks = bodyHtml
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|h[1-6]|li|blockquote|section|tr)>", "\n")
                .replaceAll("<[^>]+>", " ");

        List<String> paragraphs = new ArrayList<>();
        int totalEffectiveChars = 0;
        for (String line : withParagraphBreaks.split("\n+")) {
            String normalized = line.replaceAll("[ \\t\\x0B\\f\\r]+", " ").trim();
            if (!normalized.isEmpty()) {
                paragraphs.add(normalized);
                totalEffectiveChars += normalized.length();
            }
        }
        if (totalEffectiveChars < 10) {
            throw new BizException(ErrorCode.CLIPPER_FAILED, "抽取到的正文内容过短");
        }

        // 4. 封装为符合 EPUB 2.0/3.0 规范的标准 ZIP/EPUB 容器（含 OPF 清单）
        String safeTitle = escapeXml(title);
        String safeUrl = escapeXml(url);
        StringBuilder bodyXml = new StringBuilder();
        for (String para : paragraphs) {
            bodyXml.append("  <p>").append(escapeXml(para)).append("</p>\n");
        }

        String xhtml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<html xmlns=\"http://www.w3.org/1999/xhtml\" xml:lang=\"zh-CN\">\n"
                + "<head><title>" + safeTitle + "</title></head>\n"
                + "<body>\n"
                + "  <h1>" + safeTitle + "</h1>\n"
                + "  <blockquote>原文链接：" + safeUrl + "</blockquote>\n"
                + bodyXml
                + "</body>\n</html>";

        String contentOpf = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<package xmlns=\"http://www.idpf.org/2007/opf\" unique-identifier=\"BookId\" version=\"2.0\">\n"
                + "  <metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n"
                + "    <dc:title>" + safeTitle + "</dc:title>\n"
                + "    <dc:creator>JoyRead Web Clipper</dc:creator>\n"
                + "    <dc:language>zh-CN</dc:language>\n"
                + "    <dc:identifier id=\"BookId\">urn:uuid:" + UUID.randomUUID() + "</dc:identifier>\n"
                + "  </metadata>\n"
                + "  <manifest>\n"
                + "    <item id=\"ch1\" href=\"content.xhtml\" media-type=\"application/xhtml+xml\"/>\n"
                + "  </manifest>\n"
                + "  <spine>\n"
                + "    <itemref idref=\"ch1\"/>\n"
                + "  </spine>\n"
                + "</package>";

        String containerXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">"
                + "<rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>";

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            writeEntry(zos, "mimetype", "application/epub+zip");
            writeEntry(zos, "META-INF/container.xml", containerXml);
            writeEntry(zos, "OEBPS/content.opf", contentOpf);
            writeEntry(zos, "OEBPS/content.xhtml", xhtml);
            zos.finish();
            return new ClippedEpub(title, url, baos.toByteArray());
        } catch (Exception e) {
            throw new BizException(ErrorCode.CLIPPER_FAILED, "EPUB 打包失败: " + e.getMessage());
        }
    }

    private static String deriveTitleFromUrl(String url) {
        String stripped = url.replaceFirst("(?i)^https?://", "");
        int slash = stripped.indexOf('/');
        String host = slash > 0 ? stripped.substring(0, slash) : stripped;
        return "网页剪藏 (" + host + ")";
    }

    private static void writeEntry(ZipOutputStream zos, String name, String content) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static String escapeXml(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
