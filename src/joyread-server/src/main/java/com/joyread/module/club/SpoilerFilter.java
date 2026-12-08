package com.joyread.module.club;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;

import java.util.List;
import java.util.Set;

/**
 * 服务端防剧透可见性过滤与敏感词风控引擎（严格对齐 SDS 图 3.4.2-C 算法）
 */
public class SpoilerFilter {
    private static final Set<String> SENSITIVE_WORDS = Set.of("赌博", "违禁广告", "盗版外链", "暴力血腥", "诈骗链接");

    public void checkSensitiveWords(String text) {
        if (text == null) return;
        for (String bad : SENSITIVE_WORDS) {
            if (text.contains(bad)) {
                throw new BizException(ErrorCode.SENSITIVE_CONTENT, "内容包含违规敏感词：" + bad);
            }
        }
    }

    /**
     * 按访问者真实阅读进度执行服务端防剧透过滤（本人发帖或未开启防剧透时直接明文展示）
     */
    public List<java.util.Map<String, Object>> filterFeed(List<ClubPost> posts, long viewerUserId,
                                                          int viewerChapterIndex, boolean spoilerGuardEnabled) {
        List<ClubPost> snapshot;
        synchronized (posts) {
            snapshot = new java.util.ArrayList<>(posts);
        }
        return snapshot.stream()
                .filter(p -> p.getAuditStatus() == ClubPost.AuditStatus.APPROVED)
                .map(p -> {
                    boolean masked = spoilerGuardEnabled
                            && p.getUserId() != viewerUserId
                            && p.getUnlockChapterIndex() > viewerChapterIndex;
                    return p.toDto(masked);
                })
                .toList();
    }
}
