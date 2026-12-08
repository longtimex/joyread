-- 悦读云（JoyRead Cloud）公版冷启动试读书库与管理员种子数据
USE joyread;

INSERT IGNORE INTO sys_user (id, email, password_hash, nickname, role, daily_goal_min, avg_reading_cpm, streak_freeze_count, ai_quota_daily)
VALUES
  (1, 'admin@joyread.app', 'pbkdf2$60000$l9/PequEVmKHFfofJOBBnw==$4Av3j/bBSaEkc4jQhKSf2+EzFfCHJKYfHTtpBNoNP1Y=', '系统管理员', 'ADMIN', 30, 400, 3, 200),
  (2, 'lin@joyread.app',   'pbkdf2$60000$8ATdVPl8lnvIIcAliaRC3Q==$2ReAip+oOCL5pEe54+mbWirmZg0kv0Y0+fXh2Y1iLKg=', '林同学', 'USER', 45, 380, 1, 30);

INSERT IGNORE INTO book (id, title, author, format, file_hash, file_size, object_key, total_words, total_chapters, is_public_sample, parse_status, uploader_id)
VALUES
  (1001, '小王子（公版精排试读版）', '安托万·德·圣-埃克苏佩里', 'EPUB', REPEAT('a', 64), 524288, 'public/little_prince.epub', 4500, 2, 1, 'READY', 1),
  (1002, '软件工程核心导读（课程试读）', '悦读云教研组', 'EPUB', REPEAT('b', 64), 768000, 'public/se_guide.epub', 10000, 2, 1, 'READY', 1);

INSERT IGNORE INTO book_chapter (book_id, chapter_index, title, start_locator, word_count, plain_text_excerpt, summary_cache)
VALUES
  (1001, 1, '第1章 吞下大象的蟒蛇', 'epubcfi(/6/4[ch01]!/4/2/1:0)', 2100, '当我六岁的时候，在一本描写原始森林的书中看到了一幅精彩的插画，画着一条蟒蛇正在吞食一只野兽。大人们总是需要解释。', '通过画作引出儿童想象力与成人功利视角的对比。'),
  (1001, 2, '第2章 沙漠相遇与小绵羊', 'epubcfi(/6/6[ch02]!/4/2/1:0)', 2400, '我在撒哈拉沙漠飞机故障时遇见了小王子，他请我画一只绵羊，最后满意于画着三个洞的箱子。', '飞行员在沙漠遇险并结识小王子，展现纯真想象力。'),
  (1002, 1, '第1章 模块化与信息隐藏', 'epubcfi(/6/4[ch01]!/4/2/1:0)', 5200, '高内聚低耦合是软件体系结构设计的基石。模块化单体通过清晰的包边界与领域事件总线降低系统演进复杂度。', '系统阐释高内聚低耦合、信息隐藏与模块化架构演进原则。'),
  (1002, 2, '第2章 间隔重复与知识沉淀', 'epubcfi(/6/6[ch02]!/4/2/1:0)', 4800, '艾宾浩斯遗忘曲线表明被动阅读遗忘率极高，SM-2 算法通过动态熟练度因子 EF 科学调度复习间隔，实现长效记忆。', '剖析遗忘曲线与 SM-2 间隔重复算法在主动学习中的应用。');

INSERT IGNORE INTO user_bookshelf (user_id, book_id, category_name, read_status)
VALUES
  (2, 1001, '试读推荐', 'READING'),
  (2, 1002, '试读推荐', 'READING');
