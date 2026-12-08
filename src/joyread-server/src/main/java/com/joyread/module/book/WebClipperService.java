package com.joyread.module.book;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 网页与长文一键剪藏服务（FR-02-4）：抽取网页正文、去广告、XSS 消毒并封装为标准 ZIP/EPUB 字节流
 */
public class WebClipperService {
    private static final Pattern TITLE_PAT = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern ARTICLE_PAT = Pattern.compile("(?is)<article[^>]*>(.*?)</article>");

    public record ClippedEpub(String title, String sourceUrl, byte[] epubBytes) {}

    public ClippedEpub extractAndPackEpub(String url, String rawHtml) {
        if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            throw new BizException(ErrorCode.CLIPPER_FAILED, "仅支持 http:// 或 https:// 公开网页链接");
        }
        String html = rawHtml == null ? "" : rawHtml;
        if (html.isBlank()) {
            throw new BizException(ErrorCode.CLIPPER_FAILED, "未能抓取到有效网页正文");
        }

        // 1. 去除广告、导航栏与脚本
        String cleaned = BookParserStrategy.sanitizeHtml(html)
                .replaceAll("(?is)<(nav|footer|aside|style)[^>]*>.*?</\\1>", "");

        // 2. 提取标题与文章主体
        Matcher tm = TITLE_PAT.matcher(cleaned);
        String title = tm.find() ? tm.group(1).replaceAll("<[^>]+>", "").trim() : "网页剪藏文章";
        if (title.isBlank()) title = "网页剪藏文章";

        Matcher am = ARTICLE_PAT.matcher(cleaned);
        String bodyHtml = am.find() ? am.group(1) : cleaned;
        String plain = bodyHtml.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        if (plain.length() < 10) {
            throw new BizException(ErrorCode.CLIPPER_FAILED, "抽取到的正文内容过短");
        }

        // 3. 封装为标准 ZIP/EPUB 容器字节包，无缝复用全套 EPUB 解析与同步链路
        String safeTitle = escapeXml(title);
        String safeUrl = escapeXml(url);
        String safePlain = escapeXml(plain);
        String xhtml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>" + safeTitle + "</title></head>"
                + "<body><h1>" + safeTitle + "</h1><p>来源：" + safeUrl + "</p><p>" + safePlain + "</p></body></html>";
        String containerXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">"
                + "<rootfiles><rootfile full-path=\"OEBPS/content.xhtml\" media-type=\"application/xhtml+xml\"/></rootfiles></container>";

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            writeEntry(zos, "mimetype", "application/epub+zip");
            writeEntry(zos, "META-INF/container.xml", containerXml);
            writeEntry(zos, "OEBPS/content.xhtml", xhtml);
            zos.finish();
            return new ClippedEpub(title, url, baos.toByteArray());
        } catch (Exception e) {
            throw new BizException(ErrorCode.CLIPPER_FAILED, "EPUB 打包失败: " + e.getMessage());
        }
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
