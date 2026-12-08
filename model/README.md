# 悦读云（JoyRead Cloud）UML 软件需求模型与界面原型目录

本目录存储课程实践作业的完整 UML 需求模型源文件、高清矢量渲染图以及高保真软件界面原型：

## 1. 可编辑模型源文件

- `悦读云_软件需求模型.puml`：全套 PlantUML 文本建模源码。
- `悦读云_软件需求模型.drawio`：多页可编辑 UML 模型源文件（含 5 个标签页：用例图、部署图、用例的顺序图、分析类图、状态图，与课程 `模型模板：软件需求模型.vsdx` 结构一一对应，可使用免费 diagrams.net / VS Code Draw\.io 插件直接打开编辑）。

## 2. UML 模型图 (`diagrams/`)

1. `01_deployment_architecture.png` — 系统组成与物理部署架构图
2. `02_use_case_diagram.png` — 软件需求总体用例图
3. `03_seq_upload_clipper.png` — 顺序图 1：电子书上传秒传/网页剪藏与异步解析入库
4. `04_seq_cross_device_sync.png` — 顺序图 2：跨端沉浸阅读与 Android 离线增量同步冲突合并
5. `05_seq_ai_sm2_review.png` — 顺序图 3：AI 伴读流式问答与 SM-2 闪卡复习
6. `06_seq_antispiler_club.png` — 顺序图 4：防剧透共读想法发布与分级拉取
7. `07_analysis_class_diagram.png` — 领域分析类图
8. `08_state_book_lifecycle.png` — 状态图 1：电子书资源生命周期状态机
9. `09_state_review_card_sync.png` — 状态图 2：SM-2 复习闪卡与 Android 离线同步任务状态机
10. `10_activity_knowledge_loop.png` — UML 泳道活动图：跨端智能阅读与知识沉淀端到端核心业务流程

## 3. 软件界面原型 (`prototypes/`)

- `joyread_prototypes_interactive.html`：浏览器可交互切换预览全部 6 组双端界面的展示页
- `proto_01_web_bookshelf.png` — Web 端云端书架、`Ctrl+K` 全局检索与网页剪藏
- `proto_02_web_reader_ai.png` — Web 端三栏沉浸式阅读器（前情回顾、脚注浮窗、AI 流式伴读）
- `proto_03_web_knowledge_stats.png` — Web 端跨书知识星图与 ECharts 阅读数据看板
- `proto_04_android_bookshelf_reader.png` — Android 端云书架与沉浸式阅读器（TTS/白噪音/护眼提醒）
- `proto_05_android_review_club.png` — Android 端 SM-2 翻卡复习与防剧透共读圈
- `proto_06_quote_card_badges.png` — 特色体验：书摘金句卡片生成器、成就徽章与连胜保护卡

## 4. 软件设计模型源文件与设计图 (`design_diagrams/`)

- `悦读云_软件设计模型.drawio`：多页可编辑软件设计模型源文件（含 8 个标签页：体系结构设计-包图、构件设计、用例设计、类设计、界面原型设计、数据库设计、状态图、部署设计）。
- `悦读云_软件设计模型.puml`：软件设计模型 PlantUML 文本源码。
- `design_diagrams/`（15 张 2× UML 设计图）：
  1. `d01_arch_package.png` — 软件体系结构逻辑包图
  2. `d02_comp_clients.png` — Web 端与 Android 端客户端分层构件设计图
  3. `d03_comp_server.png` — 云端后端服务分层与事件解耦构件设计图
  4. `d04_ui_navigation_seq.png` — 双端核心用户界面跳转关系顺序图
  5. `d05_ui_class_diagram.png` — 用户界面边界类与视图控制类协作设计类图
  6. `d06_uc_seq_auth.png` ~ `d11_uc_seq_club_spoiler.png` — 6 张核心用例实现设计顺序图
  7. `d12_refined_design_class.png` — 核心业务与引擎精化设计类图（含可见性、属性类型与方法签名）
  8. `d13_method_algorithms.png` — 核心类方法详细实现算法活动图（增量合并 / SM-2 / 防剧透）
  9. `d14_physical_db.png` — MySQL 8.0（16 表）与 Android Room 物理数据库设计图
  10. `d15_data_ops_activity.png` — 双端 Offline-First 永久数据读写与同步操作活动图
