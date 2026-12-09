-- =============================================================================
-- H2（MODE=MySQL）契约测试用最小 Schema
-- 与 deploy/sql/V1 + V3 的列定义保持一致，仅用于在无 Docker/MySQL 的机器上验证
-- Jdbc*Repository 的 SQL 与行映射；真实 MySQL 仍需在部署环境跑集成测试。
-- =============================================================================

CREATE TABLE IF NOT EXISTS sys_user (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    email VARCHAR(128) NOT NULL UNIQUE,
    password_hash VARCHAR(128) NOT NULL,
    nickname VARCHAR(64) NOT NULL,
    role VARCHAR(16) NOT NULL DEFAULT 'USER',
    preference_json VARCHAR(4000),
    daily_goal_min INT NOT NULL DEFAULT 30,
    avg_reading_cpm INT NOT NULL DEFAULT 350,
    streak_freeze_count INT NOT NULL DEFAULT 1,
    storage_quota_bytes BIGINT NOT NULL DEFAULT 2147483648,
    storage_used_bytes BIGINT NOT NULL DEFAULT 0,
    ai_quota_daily INT NOT NULL DEFAULT 30,
    status INT NOT NULL DEFAULT 1,
    sync_seq BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS user_device (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    device_id VARCHAR(64) NOT NULL,
    platform VARCHAR(16) NOT NULL,
    device_name VARCHAR(64) NOT NULL,
    refresh_token_hash VARCHAR(128) NOT NULL,
    current_jti VARCHAR(64),
    last_active_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    revoked INT NOT NULL DEFAULT 0,
    UNIQUE (user_id, device_id)
);

CREATE TABLE IF NOT EXISTS book (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(255) NOT NULL,
    author VARCHAR(128),
    format VARCHAR(16) NOT NULL,
    file_hash VARCHAR(64) NOT NULL UNIQUE,
    file_size BIGINT NOT NULL,
    object_key VARCHAR(512) NOT NULL,
    cover_url VARCHAR(512),
    total_words INT DEFAULT 0,
    total_chapters INT DEFAULT 0,
    is_public_sample INT NOT NULL DEFAULT 0,
    parse_status VARCHAR(16) NOT NULL DEFAULT 'UPLOADING',
    parse_error VARCHAR(512),
    uploader_id BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS book_chapter (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    book_id BIGINT NOT NULL,
    chapter_index INT NOT NULL,
    title VARCHAR(255) NOT NULL,
    start_locator VARCHAR(255) NOT NULL,
    word_count INT DEFAULT 0,
    plain_text_excerpt CLOB,
    summary_cache CLOB,
    UNIQUE (book_id, chapter_index)
);

CREATE TABLE IF NOT EXISTS user_bookshelf (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    category_name VARCHAR(64),
    tags_json VARCHAR(2000),
    read_status VARCHAR(16) NOT NULL DEFAULT 'WANT',
    rating INT,
    short_review VARCHAR(255),
    is_pinned INT NOT NULL DEFAULT 0,
    is_deleted INT NOT NULL DEFAULT 0,
    deleted_at TIMESTAMP,
    last_read_at TIMESTAMP,
    UNIQUE (user_id, book_id)
);

CREATE TABLE IF NOT EXISTS reading_progress (
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    locator VARCHAR(512) NOT NULL,
    progress_percent DECIMAL(5, 2) NOT NULL DEFAULT 0.00,
    current_chapter_index INT NOT NULL DEFAULT 1,
    device_platform VARCHAR(16) NOT NULL,
    sync_version BIGINT NOT NULL DEFAULT 1,
    client_updated_at BIGINT NOT NULL,
    UNIQUE (user_id, book_id)
);

CREATE TABLE IF NOT EXISTS annotation (
    uuid VARCHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    type VARCHAR(16) NOT NULL,
    chapter_index INT NOT NULL DEFAULT 1,
    locator_range VARCHAR(512) NOT NULL,
    quote_text CLOB,
    note_content CLOB,
    color VARCHAR(16),
    tags_json VARCHAR(2000),
    conflict_backup_json CLOB,
    is_deleted INT NOT NULL DEFAULT 0,
    sync_version BIGINT NOT NULL DEFAULT 1,
    client_updated_at BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS bookmark (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    chapter_index INT NOT NULL DEFAULT 1,
    locator VARCHAR(512) NOT NULL,
    label VARCHAR(128),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (user_id, book_id, locator)
);

CREATE TABLE IF NOT EXISTS review_card (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    uuid VARCHAR(36) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    annotation_uuid VARCHAR(36),
    card_type VARCHAR(16) NOT NULL DEFAULT 'QA',
    front_content CLOB NOT NULL,
    back_content CLOB NOT NULL,
    ease_factor DECIMAL(4, 2) NOT NULL DEFAULT 2.50,
    interval_days INT NOT NULL DEFAULT 0,
    repetitions INT NOT NULL DEFAULT 0,
    next_review_date DATE NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'NEW',
    is_deleted INT NOT NULL DEFAULT 0,
    consecutive_high_ratings INT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS review_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    card_id BIGINT,
    card_uuid VARCHAR(36),
    user_id BIGINT NOT NULL,
    rating INT NOT NULL,
    prev_interval INT NOT NULL DEFAULT 0,
    new_interval INT NOT NULL DEFAULT 0,
    duration_ms INT NOT NULL DEFAULT 0,
    reviewed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS reading_club (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    host_user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    invite_code VARCHAR(8) NOT NULL UNIQUE,
    is_public INT NOT NULL DEFAULT 1,
    spoiler_guard_enabled INT NOT NULL DEFAULT 1,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS club_member (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    club_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(16) NOT NULL DEFAULT 'MEMBER',
    joined_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (club_id, user_id)
);

CREATE TABLE IF NOT EXISTS club_post (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    club_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    annotation_uuid VARCHAR(36),
    author_nickname VARCHAR(64),
    unlock_chapter_index INT NOT NULL,
    unlock_progress DECIMAL(5, 2) NOT NULL DEFAULT 0.00,
    quote_text CLOB,
    content CLOB NOT NULL,
    like_count INT NOT NULL DEFAULT 0,
    is_pinned INT NOT NULL DEFAULT 0,
    audit_status VARCHAR(16) NOT NULL DEFAULT 'APPROVED',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS reading_stat_daily (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    stat_date DATE NOT NULL,
    duration_seconds INT NOT NULL DEFAULT 0,
    pages_read INT NOT NULL DEFAULT 0,
    notes_created INT NOT NULL DEFAULT 0,
    cards_reviewed INT NOT NULL DEFAULT 0,
    goal_achieved INT NOT NULL DEFAULT 0,
    used_streak_freeze INT NOT NULL DEFAULT 0,
    words_read INT NOT NULL DEFAULT 0,
    pomodoro_count INT NOT NULL DEFAULT 0,
    UNIQUE (user_id, stat_date)
);

CREATE TABLE IF NOT EXISTS user_badge (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    badge_code VARCHAR(32) NOT NULL,
    badge_name VARCHAR(64) NOT NULL,
    description VARCHAR(128),
    unlocked_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (user_id, badge_code)
);

CREATE TABLE IF NOT EXISTS ai_session (
    id BIGINT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    chapter_index INT NOT NULL DEFAULT 1,
    scene_type VARCHAR(16) NOT NULL,
    quote_text CLOB,
    question CLOB,
    answer CLOB,
    prompt_tokens INT NOT NULL DEFAULT 0,
    completion_tokens INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS admin_audit_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    operator_id BIGINT NOT NULL,
    action VARCHAR(64) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id BIGINT,
    detail_json CLOB,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sync_change_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    sync_version BIGINT NOT NULL,
    entity_type VARCHAR(24) NOT NULL,
    entity_key VARCHAR(64) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (user_id, sync_version)
);
