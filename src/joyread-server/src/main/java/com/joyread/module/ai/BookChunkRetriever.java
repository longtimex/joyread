package com.joyread.module.ai;

import com.joyread.module.book.BookChapter;

import java.util.*;

/**
 * 书籍章节切片检索器（对应 SDS ADR-04 BookChunkRetriever 策略：中文 ngram 双字切分 + 当前章节 1.5x 加权）
 */
public class BookChunkRetriever {

    public List<BookChapter> retrieveTop3Chunks(List<BookChapter> chapters, int currentChapterIndex, String query) {
        if (chapters == null || chapters.isEmpty()) return List.of();
        Set<String> queryTokens = tokenizeBigrams(query == null ? "" : query);

        record ScoredChapter(BookChapter chapter, double score) {}
        List<ScoredChapter> scored = new ArrayList<>();
        for (BookChapter ch : chapters) {
            String hay = (ch.getTitle() + " " + ch.getPlainTextExcerpt()).toLowerCase(Locale.ROOT);
            double score = 0.0;
            for (String tok : queryTokens) {
                if (hay.contains(tok)) score += 1.0;
            }
            if (ch.getChapterIndex() == currentChapterIndex) {
                score = (score + 0.5) * 1.5;
            }
            scored.add(new ScoredChapter(ch, score));
        }
        scored.sort((a, b) -> Double.compare(b.score(), a.score()));
        return scored.stream().limit(3).map(ScoredChapter::chapter).toList();
    }

    private Set<String> tokenizeBigrams(String text) {
        Set<String> tokens = new HashSet<>();
        String clean = text.toLowerCase(Locale.ROOT).replaceAll("[\\p{P}\\s]+", " ").trim();
        for (String word : clean.split("\\s+")) {
            if (word.isEmpty()) continue;
            if (word.length() == 1) {
                tokens.add(word);
            } else {
                tokens.add(word);
                for (int i = 0; i + 2 <= word.length(); i++) {
                    tokens.add(word.substring(i, i + 2));
                }
            }
        }
        return tokens;
    }
}
