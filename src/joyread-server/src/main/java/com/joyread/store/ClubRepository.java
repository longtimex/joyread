package com.joyread.store;

import com.joyread.module.club.ReadingClub;

import java.util.List;
import java.util.Optional;

/**
 * 共读小组仓储（对应 reading_club + club_member 表）。
 * {@link ReadingClub#getMemberUserIds()} 在内存实现中是活列表，JDBC 实现则由成员表装载。
 */
public interface ClubRepository {
    Optional<ReadingClub> findById(long clubId);

    Optional<ReadingClub> findByInviteCode(String inviteCode);

    void insert(ReadingClub club);

    void update(ReadingClub club);

    List<ReadingClub> findAll();

    boolean isMember(long clubId, long userId);

    /** 事务内校验人数上限后插入成员（uk_member 保证幂等）。 */
    void addMember(long clubId, long userId);

    int countMembers(long clubId);

    int count();

    /**
     * 事务内校验人数上限并加入（JDBC 先锁小组行再计数，替代单进程 synchronized）。
     * @return false 表示小组已满、未加入
     */
    boolean tryAddMember(long clubId, long userId, int maxMembers);
}
