-- =============================================================================
-- 悦读云（JoyRead Cloud）MySQL 8.0 物理数据库初始化建表脚本 (16 张核心表)
-- 严格对齐《软件设计规格说明书-悦读云系统.docx》第 3.5 节数据设计规范
-- =============================================================================

CREATE DATABASE IF NOT EXISTS joyread DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE joyread;

-- 1. 用户账号表
CREATE TABLE IF NOT EXISTS sys_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    email VARCHAR(128) NOT NULL UNIQUE COMMENT '登录邮箱',
    password_hash VARCHAR(128) NOT NULL COMMENT 'BCrypt加盐哈希',
    nickname VARCHAR(64) NOT NULL,
    avatar_url VARCHAR(512) DEFAULT NULL,
    role VARCHAR(16) NOT NULL DEFAULT 'USER' COMMENT 'USER/ADMIN',
    preference_json JSON DEFAULT NULL COMMENT '阅读器默认排版与护眼主题配置',
    daily_goal_min INT NOT NULL DEFAULT 30 COMMENT '每日阅读目标(分钟)',
    avg_reading_cpm INT NOT NULL DEFAULT 350 COMMENT '个人平滑平均读速(字/分钟)',
    streak_freeze_count INT NOT NULL DEFAULT 1 COMMENT '可用连胜保护卡张数(每月补发)',
    storage_quota_bytes BIGINT NOT NULL DEFAULT 2147483648 COMMENT '默认2GB存储配额',
    storage_used_bytes BIGINT NOT NULL DEFAULT 0,
    ai_quota_daily INT NOT NULL DEFAULT 30 COMMENT '每日AI调用配额',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '1正常 0封禁',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户账号表';

-- 2. 在线登录设备表
CREATE TABLE IF NOT EXISTS user_device (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    device_id VARCHAR(64) NOT NULL,
    platform VARCHAR(16) NOT NULL COMMENT 'WEB/ANDROID',
    device_name VARCHAR(64) NOT NULL,
    refresh_token_hash VARCHAR(128) NOT NULL,
    last_active_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    revoked TINYINT(1) NOT NULL DEFAULT 0,
    UNIQUE KEY uk_user_dev (user_id, device_id),
    INDEX idx_dev_user (user_id, revoked, last_active_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='在线登录设备表';

-- 3. 电子书元数据表
CREATE TABLE IF NOT EXISTS book (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    title VARCHAR(255) NOT NULL,
    author VARCHAR(128) DEFAULT '未知作者',
    format VARCHAR(16) NOT NULL COMMENT 'EPUB/PDF/TXT',
    file_hash CHAR(64) NOT NULL UNIQUE COMMENT '文件SHA-256用于秒传去重',
    file_size BIGINT NOT NULL,
    object_key VARCHAR(512) NOT NULL COMMENT 'MinIO私有对象Key',
    cover_url VARCHAR(512) DEFAULT NULL,
    total_words INT DEFAULT 0,
    total_chapters INT DEFAULT 0,
    is_public_sample TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否公版试读书',
    parse_status VARCHAR(16) NOT NULL DEFAULT 'UPLOADING' COMMENT 'UPLOADING/PARSING/READY/FAILED/BLOCKED',
    parse_error VARCHAR(512) DEFAULT NULL,
    uploader_id BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_book_title (title(64)),
    INDEX idx_book_status (parse_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电子书主表';

-- 4. 书籍章节与切片表
CREATE TABLE IF NOT EXISTS book_chapter (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    book_id BIGINT NOT NULL,
    chapter_index INT NOT NULL COMMENT '从1开始的章节序号',
    title VARCHAR(255) NOT NULL,
    start_locator VARCHAR(255) NOT NULL COMMENT '统一Locator锚点',
    word_count INT DEFAULT 0,
    plain_text_excerpt MEDIUMTEXT COMMENT '清洗后纯文本供RAG与搜索',
    summary_cache TEXT DEFAULT NULL COMMENT 'AI章节摘要缓存',
    UNIQUE KEY uk_book_chapter (book_id, chapter_index),
    FULLTEXT KEY ft_chapter_text (plain_text_excerpt) WITH PARSER ngram
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='书籍章节目录与文本切片表';

-- 5. 用户个人书架表
CREATE TABLE IF NOT EXISTS user_bookshelf (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    category_name VARCHAR(64) DEFAULT '默认书架',
    tags_json JSON DEFAULT NULL,
    read_status VARCHAR(16) NOT NULL DEFAULT 'WANT' COMMENT 'WANT/READING/FINISHED/ARCHIVED',
    rating TINYINT DEFAULT NULL COMMENT '1~5星评分',
    short_review VARCHAR(255) DEFAULT NULL,
    is_pinned TINYINT(1) NOT NULL DEFAULT 0,
    is_deleted TINYINT(1) NOT NULL DEFAULT 0,
    deleted_at DATETIME(3) DEFAULT NULL,
    last_read_at DATETIME(3) DEFAULT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_shelf (user_id, book_id),
    INDEX idx_shelf_read (user_id, is_deleted, read_status, last_read_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户个人书架表';

-- 6. 跨端阅读进度表
CREATE TABLE IF NOT EXISTS reading_progress (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    locator VARCHAR(512) NOT NULL COMMENT 'EPUB CFI / PDF页码比例 / TXT偏移',
    progress_percent DECIMAL(5,2) NOT NULL DEFAULT 0.00,
    current_chapter_index INT NOT NULL DEFAULT 1,
    device_platform VARCHAR(16) NOT NULL COMMENT 'WEB/ANDROID',
    sync_version BIGINT NOT NULL DEFAULT 1,
    client_updated_at BIGINT NOT NULL COMMENT '客户端毫秒时间戳',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_prog_user_book (user_id, book_id),
    INDEX idx_prog_sync (user_id, sync_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='跨端阅读进度表';

-- 7. 划线、书签与批注表
CREATE TABLE IF NOT EXISTS annotation (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    uuid CHAR(36) NOT NULL UNIQUE COMMENT '客户端生成的幂等UUID',
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    type VARCHAR(16) NOT NULL COMMENT 'HIGHLIGHT/BOOKMARK/NOTE',
    chapter_index INT NOT NULL DEFAULT 1,
    locator_range VARCHAR(512) NOT NULL,
    quote_text TEXT COMMENT '原文摘录',
    note_content TEXT COMMENT '用户批注(Markdown)',
    color VARCHAR(16) DEFAULT 'YELLOW',
    tags_json JSON DEFAULT NULL,
    conflict_backup_json JSON DEFAULT NULL COMMENT '并发冲突历史副本防丢失',
    is_deleted TINYINT(1) NOT NULL DEFAULT 0,
    sync_version BIGINT NOT NULL DEFAULT 1,
    client_updated_at BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    INDEX idx_anno_sync (user_id, sync_version),
    INDEX idx_anno_user_book (user_id, book_id, is_deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='划线书签与批注表';

-- 8. SM-2 间隔重复复习闪卡表
CREATE TABLE IF NOT EXISTS review_card (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    uuid CHAR(36) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    annotation_id BIGINT DEFAULT NULL,
    card_type VARCHAR(16) NOT NULL DEFAULT 'QA' COMMENT 'QA/CLOZE',
    front_content TEXT NOT NULL,
    back_content TEXT NOT NULL,
    ease_factor DECIMAL(4,2) NOT NULL DEFAULT 2.50,
    interval_days INT NOT NULL DEFAULT 0,
    repetitions INT NOT NULL DEFAULT 0,
    next_review_date DATE NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'NEW' COMMENT 'NEW/LEARNING/REVIEWING/RELEARNING/MASTERED/ARCHIVED',
    is_deleted TINYINT(1) NOT NULL DEFAULT 0,
    sync_version BIGINT NOT NULL DEFAULT 1,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    INDEX idx_card_due (user_id, is_deleted, status, next_review_date),
    INDEX idx_card_sync (user_id, sync_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SM-2复习闪卡表';

-- 9. 闪卡复习流水表
CREATE TABLE IF NOT EXISTS review_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    card_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating TINYINT NOT NULL COMMENT '1忘记 2模糊 3记得 4熟练',
    prev_interval INT NOT NULL DEFAULT 0,
    new_interval INT NOT NULL DEFAULT 0,
    duration_ms INT NOT NULL DEFAULT 0,
    reviewed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_rlog_user_time (user_id, reviewed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='闪卡复习流水表';

-- 10. AI 伴读会话记录表
CREATE TABLE IF NOT EXISTS ai_session (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    chapter_index INT NOT NULL DEFAULT 1,
    scene_type VARCHAR(16) NOT NULL COMMENT 'EXPLAIN/SUMMARY/QA/RECAP',
    quote_text TEXT,
    question TEXT,
    answer MEDIUMTEXT,
    prompt_tokens INT NOT NULL DEFAULT 0,
    completion_tokens INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_ai_user_book (user_id, book_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI伴读会话表';

-- 11. 共读小组表
CREATE TABLE IF NOT EXISTS reading_club (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(512) DEFAULT NULL,
    host_user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    invite_code CHAR(6) NOT NULL UNIQUE,
    is_public TINYINT(1) NOT NULL DEFAULT 1,
    spoiler_guard_enabled TINYINT(1) NOT NULL DEFAULT 1,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_club_book (book_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='共读小组表';

-- 12. 共读成员表
CREATE TABLE IF NOT EXISTS club_member (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    club_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(16) NOT NULL DEFAULT 'MEMBER' COMMENT 'HOST/MEMBER',
    joined_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_member (club_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='共读成员表';

-- 13. 防剧透章节想法表
CREATE TABLE IF NOT EXISTS club_post (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    club_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    annotation_id BIGINT DEFAULT NULL,
    unlock_chapter_index INT NOT NULL COMMENT '防剧透解锁章节门槛',
    unlock_progress DECIMAL(5,2) NOT NULL DEFAULT 0.00,
    quote_text TEXT,
    content TEXT NOT NULL,
    like_count INT NOT NULL DEFAULT 0,
    is_pinned TINYINT(1) NOT NULL DEFAULT 0,
    audit_status VARCHAR(16) NOT NULL DEFAULT 'APPROVED' COMMENT 'APPROVED/PENDING/REJECTED',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_club_feed (club_id, audit_status, is_pinned, created_at),
    INDEX idx_club_spoiler (club_id, unlock_chapter_index)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='共读防剧透想法表';

-- 14. 每日阅读统计表
CREATE TABLE IF NOT EXISTS reading_stat_daily (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    stat_date DATE NOT NULL,
    duration_seconds INT NOT NULL DEFAULT 0,
    pages_read INT NOT NULL DEFAULT 0,
    notes_created INT NOT NULL DEFAULT 0,
    cards_reviewed INT NOT NULL DEFAULT 0,
    goal_achieved TINYINT(1) NOT NULL DEFAULT 0,
    used_streak_freeze TINYINT(1) NOT NULL DEFAULT 0,
    UNIQUE KEY uk_stat_day (user_id, stat_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='每日阅读统计表';

-- 15. 用户成就徽章表
CREATE TABLE IF NOT EXISTS user_badge (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    badge_code VARCHAR(32) NOT NULL,
    badge_name VARCHAR(64) NOT NULL,
    unlocked_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_user_badge (user_id, badge_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户成就徽章表';

-- 16. 增量同步变更游标日志表
CREATE TABLE IF NOT EXISTS sync_change_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    sync_version BIGINT NOT NULL,
    entity_type VARCHAR(24) NOT NULL COMMENT 'PROGRESS/ANNOTATION/REVIEW_CARD/BOOKSHELF',
    entity_key VARCHAR(64) NOT NULL COMMENT '记录ID或UUID',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_user_ver (user_id, sync_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='增量同步游标日志表';
