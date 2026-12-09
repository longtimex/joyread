# 悦读云（JoyRead Cloud）—— 跨端智能云阅读与知识沉淀平台

> 软件工程课程实践项目版本库（Web 应用端 + Android 原生应用端 + 统一云端后端）

[![Android Build](https://github.com/longtimex/joyread/actions/workflows/android-build.yml/badge.svg)](https://github.com/longtimex/joyread/actions/workflows/android-build.yml)
[![Release](https://img.shields.io/github/v/release/longtimex/joyread)](https://github.com/longtimex/joyread/releases/latest)

## 项目简介

**悦读云（JoyRead Cloud）** 致力于解决数字阅读领域“多端割裂、定位漂移、划线即遗忘、深度理解门槛高、社交共读易剧透”的痛点，围绕**“多源入库 → 沉浸精读 → AI 语境理解 → SM-2 闪卡记忆 → 防剧透进度共读”**全链路构建跨端智能云书房，全栈预估有效代码规模约 **14,100 行**。

### 核心创新亮点
1. **跨端统一锚点与离线优先同步**：Web 与 Android 采用同源 EPUB CFI / PDF 页码比例 / TXT 字符偏移定位协议，结合 Android Room + WorkManager 离线补传与 LWW 冲突副本保护，实现换屏零漂移、断网零丢字。
2. **章节语境 RAG AI 伴读与 72h“前情回顾”**：阅读器内嵌 SSE 流式伴读助手，检索当前书籍 Top-3 章节切片作答并附原文出处；间隔超 3 天重开书籍自动弹出前两章精炼回顾卡片。
3. **SM-2 遗忘曲线闪卡与跨书知识星图**：支持划线/AI 回答一键转为问答/挖空闪卡并按遗忘曲线每日调度复习；Web 端提供 ECharts 跨书知识星图与客户端 Canvas 书摘分享图生成。
4. **服务端“阅读进度锁”防剧透共读圈**：书友想法自动绑定所在章节序号，服务端对超出访问者阅读进度的讨论自动脱敏折叠，读至对应章自动解锁。
5. **网页长文一键剪藏转 EPUB 与人性化激励**：支持 Web URL 与 Android 系统分享一键剪藏去广告转标准 EPUB；提供个人读速剩余时间估算、白噪音、5 秒撤销安全网、成就徽章与每月“连胜保护卡”。

---

## 版本库目录结构

```text
E:\JoyRead\
├── README.md                                  # 项目总览与导航说明
├── .gitignore                                 # 全栈（Java/Vue/Android/Office）忽略规则
├── doc/                                       # 【软件文档目录】
│   ├── 软件需求构思及描述-悦读云系统.docx        # 作业一：正式提交 Word（套用官方模板，纯黑白合规）
│   ├── 软件需求规格说明书-悦读云系统.docx        # 作业一：正式提交 Word（套用官方模板，16图21表）
│   ├── 软件设计规格说明书-悦读云系统.docx        # 作业二：正式提交 Word（套用官方模板，24图10表）
│   ├── 悦读云_需求分析文档.md                   # 详版 Markdown 需求分析底稿（V2.1）
│   └── 悦读云_结构设计文档.md                   # 全栈技术选型、ADR、DDL 与架构设计底稿（V2.1）
├── model/                                     # 【UML 需求模型、设计模型与界面原型目录】
│   ├── README.md                              # 模型与原型文件索引
│   ├── 悦读云_软件需求模型.drawio / .puml       # 作业一：可编辑 5 页需求模型源文件
│   ├── 悦读云_软件设计模型.drawio / .puml       # 作业二：可编辑 8 页设计模型源文件
│   ├── diagrams/                              # 作业一：10 张 2× 标准黑白 UML 需求图
│   ├── design_diagrams/                       # 作业二：15 张 2× 标准黑白 UML 设计图
│   └── prototypes/                            # 6 组双端高保真界面原型（PNG + 浏览器交互 HTML）
└── src/                                       # 【软件系统源代码目录】
    └── README.md                              # deploy / joyread-server / joyread-web / joyread-android 规划
```

## 快速预览指南
- **在线查看高保真交互原型**：直接用浏览器打开 `model/prototypes/joyread_prototypes_interactive.html` 即可切换浏览全部 6 组 Web + Android 界面。
- **编辑 UML 模型源文件**：使用免费 [diagrams.net](https://app.diagrams.net/) 或 VS Code Draw.io 插件打开 `model/悦读云_软件需求模型.drawio`。
- **查看正式提交 Word 文档**：用 Microsoft Word 或 WPS 打开 `doc/软件需求构思及描述-悦读云系统.docx` 与 `doc/软件需求规格说明书-悦读云系统.docx`。

## Android 应用构建与下载

Android 客户端由 GitHub Actions 自动构建，无需本地安装 Android SDK。

**直接下载安装包**：前往 [Releases](https://github.com/longtimex/joyread/releases/latest) 下载 `YueDuYun-<版本号>.apk`（正式签名包），传输到手机后允许「未知来源安装」即可。安装后桌面显示为「悦读云」。

**触发方式**：

| 事件 | 行为 |
| --- | --- |
| 推送到 `main` / `master` | 执行单元测试，构建 Debug 与 Release APK，产物保留 30 天 |
| 推送 `v*` 标签 | 在上述基础上创建 GitHub Release 并附加 APK |
| 手动触发 | 在 Actions 页面选择 `Android Build` → `Run workflow` |

**构建环境**：JDK 17 (Temurin) / Gradle 8.9 / Android SDK 35 / AGP 8.5.2 / Kotlin 2.0.0

> **本地不再安装构建工具链。** 从 2026-12-09 起，`D:/JoyRead/.tooling`（本地 JDK + Android SDK）
> 和 `dist/` 下的历史 APK 已删除，所有安装包统一由上面的 GitHub Actions 产出。
> 本地只保留源码、文档和签名密钥（`keystore/`，已 gitignore）。

如果确实需要在本地临时验证（不推荐，需要自备 Android SDK）：

```bash
cd src/joyread-android
./gradlew assembleDebug        # 产物：app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # 运行 Kotlin 单元测试
```

> 注意：Release 包已开启 R8 代码压缩与资源压缩，体积约 2.1 MB；
> keep 规则在 `app/proguard-rules.pro`，改完依赖后务必让 CI 完整跑一次。

> **Release 包已配置正式签名**，CI 产物统一命名为 `YueDuYun-<版本号>.apk`，可直接分发安装。签名密钥通过 GitHub Secrets 注入（`KEYSTORE_BASE64` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`），密钥库与口令均不入库。
>
> 文件名用拼音而非中文：GitHub Release 的资产名不支持非 ASCII 字符，中文会被静默丢弃。应用内显示名取自 `res/values/strings.xml` 的 `app_name`（当前为「悦读云」）。

### 签名配置说明

`app/build.gradle.kts` 按以下优先级读取签名信息：

1. **CI 环境**：环境变量 `KEYSTORE_PATH` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`（由 Secrets 注入，workflow 会先把 Base64 密钥库解码到临时目录，构建后清理）
2. **本地开发**：`src/joyread-android/keystore.properties`（参考 `keystore.properties.example` 复制填写）
3. **两者皆无**：不创建签名配置，`assembleRelease` 仍可产出未签名包，保证新克隆的仓库开箱可构建

签名方案为 v1 + v2 + v3。当前证书 SHA-256 指纹：

```
28:CC:6C:41:0A:BA:FA:03:1A:94:2A:19:E3:51:3D:86:F2:DB:6A:98:88:D7:3F:C7:76:54:73:15:9C:0B:BB:CB
```

> 该指纹用于校验 APK 来源，也可在 Android 端做签名校验。**密钥库 `keystore/joyread-release.jks` 一旦丢失，将无法再发布覆盖安装的更新包**，请务必备份到安全位置（密码文件为同目录 `.storepass`）。

## 发布版本

```bash
git tag -a v1.0.0 -m "悦读云 Android v1.0.0"
git push github v1.0.0
```
