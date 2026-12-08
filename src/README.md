# 悦读云（JoyRead Cloud）源代码目录规划

本目录用于存放“悦读云”全栈软件系统的源代码（预计有效代码规模约 **14,100 行**），详细技术选型与包结构参见 `../doc/悦读云_结构设计文档.md`。

## 规划子工程结构
- `deploy/`：Docker Compose 编排（MySQL 8.0 / Redis 7 / MinIO / Nginx）与建表初始化 SQL（`V1__init_schema.sql`）
- `joyread-server/`：后端服务工程（Java 17 + Spring Boot 3.2 + MyBatis-Plus + Spring Security/JWT + WebSocket/SSE，约 5,400 行）
- `joyread-web/`：Web 应用端与管理后台（Vue 3.4 + TypeScript + Vite + Pinia + epub.js + pdf.js + ECharts，约 4,350 行）
- `joyread-android/`：Android 原生应用端（Kotlin + Jetpack Compose + Material 3 + Room + Hilt + WorkManager + TTS，约 3,950 行）
