-- 悦读云演示账号种子数据（仅限本地开发/课堂演示，切勿在生产环境执行）
-- 账号：admin@joyread.app / lin@joyread.app，密码与后端 JoyReadContext 演示账号一致
-- docker-compose.yml 默认不挂载本文件；需要时手动执行：
--   docker exec -i joyread-mysql mysql -uroot -p joyread < sql/dev/D1__seed_demo_users.sql
USE joyread;

INSERT IGNORE INTO sys_user (id, email, password_hash, nickname, role, daily_goal_min, avg_reading_cpm, streak_freeze_count, ai_quota_daily)
VALUES
  (1, 'admin@joyread.app', 'pbkdf2$60000$l9/PequEVmKHFfofJOBBnw==$4Av3j/bBSaEkc4jQhKSf2+EzFfCHJKYfHTtpBNoNP1Y=', '系统管理员', 'ADMIN', 30, 400, 3, 200),
  (2, 'lin@joyread.app',   'pbkdf2$60000$8ATdVPl8lnvIIcAliaRC3Q==$2ReAip+oOCL5pEe54+mbWirmZg0kv0Y0+fXh2Y1iLKg=', '林同学', 'USER', 45, 380, 1, 30);

INSERT IGNORE INTO user_bookshelf (user_id, book_id, category_name, read_status)
VALUES
  (2, 1001, '试读推荐', 'READING'),
  (2, 1002, '试读推荐', 'READING');
