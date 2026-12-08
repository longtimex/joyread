package com.joyread.module.review;

import com.joyread.module.book.Book;
import com.joyread.module.book.BookService;
import com.joyread.module.reader.Annotation;
import com.joyread.module.sync.SyncEngine;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 个人跨书知识星图聚合与 Markdown / CSV 知识导出服务（FR-04-4 / FR-04-5）
 */
public class KnowledgeGraphService {
    private static final Pattern TAG_PAT = Pattern.compile("#([\\p{IsHan}A-Za-z0-9_\\-]{1,24})");
    private static final Pattern LINK_PAT = Pattern.compile("\\[\\[([^\\]]{1,40})]]");

    private final BookService bookService;
    private final SyncEngine syncEngine;

    public KnowledgeGraphService(BookService bookService, SyncEngine syncEngine) {
        this.bookService = bookService;
        this.syncEngine = syncEngine;
    }

    /** 聚合用户所有划线批注的书目归属、#标签 与 [[双链]]，输出 ECharts Force Graph 邻接数据 */
    public Map<String, Object> buildGraph(long userId) {
        List<Annotation> annotations = syncEngine.listUserAnnotations(userId, null);
        Map<String, Map<String, Object>> nodes = new LinkedHashMap<>();
        List<Map<String, Object>> edges = new ArrayList<>();

        for (Annotation a : annotations) {
            String bookNodeId = "book-" + a.getBookId();
            if (!nodes.containsKey(bookNodeId)) {
                String bookTitle;
                try {
                    bookTitle = bookService.getBookOrThrow(a.getBookId()).getTitle();
                } catch (Exception e) {
                    bookTitle = "书籍#" + a.getBookId();
                }
                nodes.put(bookNodeId, node(bookNodeId, bookTitle, "BOOK"));
            }

            String noteNodeId = "note-" + a.getUuid();
            String label = a.getNoteContent().isBlank()
                    ? a.getQuoteText().substring(0, Math.min(18, a.getQuoteText().length()))
                    : a.getNoteContent().substring(0, Math.min(18, a.getNoteContent().length()));
            nodes.put(noteNodeId, node(noteNodeId, label, "NOTE"));
            edges.add(edge(bookNodeId, noteNodeId, "CONTAINS"));

            // 提取显式 tags + 正文中的 #标签
            Set<String> allTags = new LinkedHashSet<>(a.getTags());
            Matcher tm = TAG_PAT.matcher(a.getNoteContent());
            while (tm.find()) allTags.add(tm.group(1));
            for (String tag : allTags) {
                String tagNodeId = "tag-" + tag;
                nodes.putIfAbsent(tagNodeId, node(tagNodeId, "#" + tag, "TAG"));
                edges.add(edge(noteNodeId, tagNodeId, "TAGGED"));
            }

            // 提取 [[双链概念]]
            Matcher lm = LINK_PAT.matcher(a.getNoteContent());
            while (lm.find()) {
                String concept = lm.group(1).trim();
                if (concept.isEmpty()) continue;
                String linkNodeId = "concept-" + concept;
                nodes.putIfAbsent(linkNodeId, node(linkNodeId, concept, "CONCEPT"));
                edges.add(edge(noteNodeId, linkNodeId, "LINKS_TO"));
            }
        }

        Map<String, Object> graph = new LinkedHashMap<>();
        graph.put("nodes", new ArrayList<>(nodes.values()));
        graph.put("edges", edges);
        graph.put("nodeCount", nodes.size());
        graph.put("edgeCount", edges.size());
        return graph;
    }

    /** FR-04-4: 导出兼容 Obsidian / Notion 的标准 Markdown 笔记文档 */
    public String exportMarkdown(long userId, Long bookId) {
        StringBuilder sb = new StringBuilder("# 悦读云个人知识笔记导出\n\n");
        if (bookId != null) {
            Book b = bookService.getBookForUser(userId, bookId);
            sb.append("## 《").append(b.getTitle()).append("》 — ").append(b.getAuthor()).append("\n\n");
            appendBookAnnotations(sb, syncEngine.listUserAnnotations(userId, bookId));
            return sb.toString();
        }
        List<Annotation> all = syncEngine.listUserAnnotations(userId, null);
        Map<Long, List<Annotation>> byBook = new LinkedHashMap<>();
        for (Annotation a : all) {
            byBook.computeIfAbsent(a.getBookId(), k -> new ArrayList<>()).add(a);
        }
        for (Map.Entry<Long, List<Annotation>> entry : byBook.entrySet()) {
            try {
                Book b = bookService.getBookForUser(userId, entry.getKey());
                sb.append("## 《").append(b.getTitle()).append("》 — ").append(b.getAuthor()).append("\n\n");
            } catch (Exception e) {
                sb.append("## 书籍 #").append(entry.getKey()).append("\n\n");
            }
            appendBookAnnotations(sb, entry.getValue());
        }
        return sb.toString();
    }

    private void appendBookAnnotations(StringBuilder sb, List<Annotation> list) {
        int lastChap = -1;
        for (Annotation a : list) {
            if (a.getChapterIndex() != lastChap) {
                sb.append("### 第 ").append(a.getChapterIndex()).append(" 章\n\n");
                lastChap = a.getChapterIndex();
            }
            if (!a.getQuoteText().isBlank()) {
                sb.append("> ").append(a.getQuoteText().replace("\n", "\n> ")).append("\n\n");
            }
            if (!a.getNoteContent().isBlank()) {
                sb.append("- 批注：").append(a.getNoteContent()).append("\n");
            }
            if (!a.getTags().isEmpty()) {
                sb.append("- 标签：").append(String.join(" ", a.getTags().stream().map(t -> "#" + t).toList())).append("\n");
            }
            sb.append("\n");
        }
    }

    private Map<String, Object> node(String id, String name, String category) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("category", category);
        return m;
    }

    private Map<String, Object> edge(String source, String target, String relation) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source", source);
        m.put("target", target);
        m.put("relation", relation);
        return m;
    }
}
