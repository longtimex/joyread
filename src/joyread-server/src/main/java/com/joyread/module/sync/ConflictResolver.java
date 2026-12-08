package com.joyread.module.sync;

import com.joyread.module.reader.Annotation;
import com.joyread.module.reader.ReadingProgress;

import java.util.Objects;

/**
 * 跨端并发同步冲突合并器（对齐 SDS 3.4 ConflictResolver 与 LWW 冲突副本保护规范）
 */
public class ConflictResolver {

    public record ProgressMergeResult(ReadingProgress merged, boolean incomingApplied, boolean hasDivergence, String remoteLocatorHint) {}
    public record AnnotationMergeResult(Annotation merged, boolean conflictArchived) {}

    /**
     * 进度合并：若双端差异超过 0.5%，保留时间戳较新者为主进度并向客户端返回另一端位置提示（BR-12）
     */
    public ProgressMergeResult resolveProgress(ReadingProgress server, ReadingProgress incoming, long newVersion) {
        if (server == null) {
            incoming.setSyncVersion(newVersion);
            return new ProgressMergeResult(incoming, true, false, null);
        }
        double diff = Math.abs(server.getProgressPercent() - incoming.getProgressPercent());
        boolean diverged = diff > 0.5 && !Objects.equals(server.getLocator(), incoming.getLocator());
        String hint;
        boolean incomingApplied;
        if (incoming.getClientUpdatedAt() >= server.getClientUpdatedAt()) {
            hint = diverged ? server.getLocator() : null;
            server.setLocator(incoming.getLocator());
            server.setProgressPercent(incoming.getProgressPercent());
            server.setCurrentChapterIndex(incoming.getCurrentChapterIndex());
            server.setDevicePlatform(incoming.getDevicePlatform());
            server.setClientUpdatedAt(incoming.getClientUpdatedAt());
            server.setSyncVersion(newVersion);
            server.touch();
            incomingApplied = true;
        } else {
            hint = diverged ? server.getLocator() : null;
            incomingApplied = false;
        }
        return new ProgressMergeResult(server, incomingApplied, diverged, hint);
    }

    /**
     * 批注并发合并：当 server.syncVersion > baseVersion 且正文发生分歧时，
     * 按 LWW 保留较新时间戳版本，同时将被覆盖旧文归档至 conflictBackups 保障零丢字。
     */
    public AnnotationMergeResult resolveAnnotation(Annotation server, Annotation incoming, long baseVersion, long newVersion) {
        if (server == null) {
            incoming.setSyncVersion(newVersion);
            return new AnnotationMergeResult(incoming, false);
        }
        boolean versionConflict = server.getSyncVersion() > baseVersion
                && !Objects.equals(server.getNoteContent(), incoming.getNoteContent());

        if (versionConflict) {
            if (incoming.getClientUpdatedAt() >= server.getClientUpdatedAt()) {
                server.addConflictBackup(server.getNoteContent(), server.getClientUpdatedAt());
                server.setType(incoming.getType());
                server.setChapterIndex(incoming.getChapterIndex());
                server.setLocatorRange(incoming.getLocatorRange());
                server.setQuoteText(incoming.getQuoteText());
                server.setNoteContent(incoming.getNoteContent());
                server.setColor(incoming.getColor());
                server.setTags(incoming.getTags());
                server.setDeleted(incoming.isDeleted());
                server.setClientUpdatedAt(incoming.getClientUpdatedAt());
            } else {
                server.addConflictBackup(incoming.getNoteContent(), incoming.getClientUpdatedAt());
            }
            server.setSyncVersion(newVersion);
            return new AnnotationMergeResult(server, true);
        }

        // 无并发冲突，正常更新
        server.setType(incoming.getType());
        server.setChapterIndex(incoming.getChapterIndex());
        server.setLocatorRange(incoming.getLocatorRange());
        server.setNoteContent(incoming.getNoteContent());
        server.setQuoteText(incoming.getQuoteText());
        server.setColor(incoming.getColor());
        server.setTags(incoming.getTags());
        server.setDeleted(incoming.isDeleted());
        server.setClientUpdatedAt(incoming.getClientUpdatedAt());
        server.setSyncVersion(newVersion);
        return new AnnotationMergeResult(server, false);
    }
}
