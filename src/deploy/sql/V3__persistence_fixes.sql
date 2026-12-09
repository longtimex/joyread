-- =============================================================================
-- 悦读云（JoyRead Cloud）持久化改造补丁 V3（对齐《持久化改造方案》第 4 节）
-- 目标库：MySQL 8.0，前置脚本：V1__init_schema.sql / V2__seed_public_books.sql
-- 注意：本脚本为「一次性增量补丁」，重复执行会因列/表已存在而报错，请在备份后执行。
-- =============================================================================

USE joyread;

-- -----------------------------------------------------------------------------
-- 4.1 新增表
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS bookmark (
    id            BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id       BIGINT       NOT NULL,
    book_id       BIGINT       NOT NULL,
    chapter_index INT          NOT NULL DEFAULT 1,
    locator       VARCHAR(512) NOT NULL COMMENT '统一 Locator 锚点',
    label         VARCHAR(128) NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_bm_locator (user_id, book_id, locator(191)),
    INDEX idx_bm_user_book (user_id, book_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='跨端书签';

CREATE TABLE IF NOT EXISTS admin_audit_log (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    operator_id BIGINT       NOT NULL,
    action      VARCHAR(64)  NOT NULL,
    target_type VARCHAR(32)  NOT NULL,
    target_id   BIGINT       NULL,
    detail_json JSON         NULL,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_audit_time (created_at),
    INDEX idx_audit_operator (operator_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='后台审核与操作审计日志';

-- -----------------------------------------------------------------------------
-- 4.2 补列（V1 缺失但代码已在使用的字段）
-- -----------------------------------------------------------------------------
ALTER TABLE sys_user
    ADD COLUMN sync_seq BIGINT NOT NULL DEFAULT 0 COMMENT '用户级同步游标序号（行锁递增）';

ALTER TABLE user_device
    ADD COLUMN current_jti VARCHAR(64) NULL COMMENT '当前 AccessToken jti，撤销设备时拉黑';

ALTER TABLE review_card
    ADD COLUMN consecutive_high_ratings INT NOT NULL DEFAULT 0 COMMENT '连续高分次数，用于晋升 MASTERED';

ALTER TABLE reading_stat_daily
    ADD COLUMN words_read     INT NOT NULL DEFAULT 0 COMMENT '当日有效阅读字数',
    ADD COLUMN pomodoro_count INT NOT NULL DEFAULT 0 COMMENT '当日完成番茄钟次数';

ALTER TABLE user_badge
    ADD COLUMN description VARCHAR(128) NULL COMMENT '徽章授予说明';

ALTER TABLE club_post
    ADD COLUMN author_nickname VARCHAR(64) NULL COMMENT '发帖时昵称快照，避免重启后为空';

-- V1 定义为 CHAR(6)，但代码生成 "JR"+6 位共 8 字符（H2 schema 也是 VARCHAR(8)），
-- 真实 MySQL 严格模式下会 Data too long；统一扩到 CHAR(8)
ALTER TABLE reading_club
    MODIFY COLUMN invite_code CHAR(8) NOT NULL COMMENT '共读邀请码：JR 前缀 + 6 位';

-- -----------------------------------------------------------------------------
-- 4.3 类型修正：代码传递的是批注 UUID，而非数字主键
-- -----------------------------------------------------------------------------
ALTER TABLE review_card
    CHANGE COLUMN annotation_id annotation_uuid CHAR(36) NULL COMMENT '来源批注 UUID';

ALTER TABLE club_post
    CHANGE COLUMN annotation_id annotation_uuid CHAR(36) NULL COMMENT '来源批注 UUID';

-- review_log 以闪卡 UUID 记录流水（代码中的 cardUuid），原 card_id 改为可空以免插入失败
ALTER TABLE review_log
    MODIFY COLUMN card_id BIGINT NULL COMMENT '历史数值主键，新代码改用 card_uuid';
ALTER TABLE review_log
    ADD COLUMN card_uuid CHAR(36) NULL COMMENT '闪卡 UUID',
    ADD KEY idx_rlog_card (card_uuid);

-- -----------------------------------------------------------------------------
-- 4.4 唯一索引：V1 已为 book.file_hash / reading_club.invite_code /
--     annotation.uuid / review_card.uuid 建立 UNIQUE 约束，此处仅补 sync_change_log 之外的缺口
-- -----------------------------------------------------------------------------
ALTER TABLE bookmark ADD UNIQUE KEY uk_bm_user_book_loc (user_id, book_id, locator(191));

-- -----------------------------------------------------------------------------
-- 4.5 公版书固定 ID 1001/1002，自增起点后移避免与种子数据冲突
-- -----------------------------------------------------------------------------
ALTER TABLE book AUTO_INCREMENT = 10000;

-- -----------------------------------------------------------------------------
-- 4.6 校验（执行后手工确认）
-- -----------------------------------------------------------------------------
-- SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='joyread' AND column_name='sync_seq';
-- SELECT COUNT(*) FROM information_schema.tables  WHERE table_schema='joyread' AND table_name='bookmark';
