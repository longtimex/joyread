package com.joyread.store;

import com.joyread.module.club.ClubPost;

import java.util.List;
import java.util.Optional;

/**
 * 共读防剧透想法帖仓储（对应 club_post 表）。
 */
public interface ClubPostRepository {
    void insert(ClubPost post);

    Optional<ClubPost> findById(long postId);

    List<ClubPost> listByClub(long clubId);

    void update(ClubPost post);

    int count();
}
