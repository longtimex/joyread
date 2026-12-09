# 悦读云（JoyRead Cloud）源代码目录说明

本目录严格遵循《软件需求规格说明书》与《软件设计规格说明书》完成全栈实现（97 个源码与配置文件，累计 10,800 行源代码）：

```text
src/
├── deploy/                  # 容器编排、Nginx（零缓冲 SSE）与 MySQL 8.0 16 表初始化脚本
│   ├── docker-compose.yml
│   ├── nginx/joyread.conf
│   └── sql/
│       ├── V1__init_schema.sql
│       ├── V2__seed_public_books.sql
│       └── V3__persistence_fixes.sql   # 持久化改造补丁（bookmark / 审计日志 / 缺列补齐）
├── joyread-server/          # Java 17+ 模块化单体后端（JDK HttpServer + REST/SSE + 8 大业务域 + 53 项自动化测试 + 13 项内存契约 + 19 项 JDBC 契约 + 6 项 Redis 契约（另含 MinIO 冒烟套件））
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/joyread/
│       │   ├── common/      # 统一错误码、响应体、密码哈希、JSON 工具、领域事件总线
│       │   ├── module/      # auth / book / reader / sync / review / ai / club / admin
│       │   ├── store/       # Repository 抽象 + InMemory/JDBC/Redis 实现（JOYREAD_STORAGE 装配）/ 配置
│       │   └── server/      # JoyReadContext / JoyReadApiDispatcher / JoyReadEmbeddedServer
│       └── test/java/com/joyread/
│           ├── TestRunner.java
│           ├── UnitTestSuite.java          # UT-01 ~ UT-24（24 项后端单元测试）
│           ├── IntegrationTestSuite.java   # IT-01 ~ IT-08（8 项集成测试）+ PT-01（200 并发压测）
│           ├── ConfirmationTestSuite.java  # CT-01 ~ CT-14（14 项需求确认验收测试）
│           ├── RepositoryContractSuite.java# RC-01 ~ RC-12（内存实现契约测试）
│           ├── JdbcContractSuite.java      # 同批契约 + RC-13 重启保留 + RC-14 服务端到端 + RC-15 同步事务 + RC-16 主键 + RC-17 上限 + RC-18 重复启动 + RC-19 对象存储（H2）
│           ├── RedisContractSuite.java     # RR-01 ~ RR-06（黑名单/登录锁定/幂等/Lua 配额/每日新卡，jedis-mock）
│           ├── MinioObjectStorageSuite.java # 真实 MinIO 冒烟（建桶/put/get/预签名，需 JOYREAD_TEST_MINIO_ENDPOINT）
│           ├── PersistenceSmokeSuite.java  # 真实环境冒烟 phase1/phase2（MySQL+Redis+MinIO，两独立进程验跨重启）
│           └── SmokeLogicSuite.java        # 冒烟套件本地自检（H2 + jedis-mock + 内存对象存储，无 Docker）
├── .github/workflows/
│   └── server-persistence-smoke.yml         # CI：MySQL 8 + Redis 7 + MinIO 端到端冒烟（手动/推送/PR 触发）
├── joyread-web/             # Vue 3 + TypeScript + Vite 桌面端 Web 应用（含 14 项核心单元测试）
│   ├── src/
│   │   ├── api/             # REST / SSE 统一请求封装
│   │   ├── core/            # 三格式阅读引擎、TTS 听书、番茄钟、白噪音、SVG 金句卡、快捷键、离线队列与防剧透守卫
│   │   ├── stores/          # Pinia 全局状态管理（含离线偏好持久化与回收站无损恢复）
│   │   └── views/           # 书架、沉浸式阅读器、知识星图与 SM-2 复习、共读统计、运营治理台
│   └── tests/web-core.test.mjs             # WT-01 ~ WT-14（14 项前端单元测试）
└── joyread-android/         # Kotlin + Jetpack Compose + Material 3 + Room + WorkManager 移动端
    └── app/src/
        ├── main/assets/epub-renderer/      # 离线混合阅读器 WebView + JSBridge 内核
        ├── main/java/com/joyread/android/  # Room 6 表离线存储、柔光滤镜、番茄钟、书内检索、TTS、剪藏分享、4x2 小组件
        └── test/java/com/joyread/android/  # AT-01 ~ AT-06（6 项 Kotlin JUnit4 单元测试）
```

## 快速编译与测试运行指南

### 1. Java 后端编译与全量测试（47+ 项用例：单元 + 集成 + 200 并发压测 + 确认验收）
```powershell
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$outDir = '.\src\joyread-server\target\test-classes'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$files = Get-ChildItem -Path '.\src\joyread-server\src' -Filter '*.java' -Recurse | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -d $outDir $files
java '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' -cp $outDir com.joyread.IntegrationTestSuite
```

### 2. 启动本地后端 HTTP/SSE 服务器（默认端口 8080）
```powershell
java '-Dfile.encoding=UTF-8' -cp '.\src\joyread-server\target\test-classes' com.joyread.server.JoyReadEmbeddedServer
```

### 3. Web 前端核心单元测试（14+ 项用例，Node.js 22+ 原生运行）
```powershell
node --test .\src\joyread-web\tests\web-core.test.mjs
```

### 4. Android 客户端单元测试（在已安装 Android SDK 与 Gradle 8.7+ 环境下运行）
```bash
cd src/joyread-android
gradle testDebugUnitTest
```

### 5. 真实环境冒烟测试（MySQL + Redis + MinIO）

本地无 Docker 时先跑冒烟逻辑自检（H2 + jedis-mock，无需外部服务）：
```bash
cd src/joyread-server
mvn -B -q -DskipTests package
mvn -B -q dependency:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile=target/cp.txt
CP="target/classes;target/test-classes;$(cat target/cp.txt)"   # Windows/Git Bash
java -Dfile.encoding=UTF-8 -cp "$CP" com.joyread.SmokeLogicSuite   # 期望 3/3 PASS
```

真实环境由 GitHub Actions 的 `Server Persistence Smoke` workflow 执行（Actions → Run workflow）：
两个独立 `java` 进程分别跑 `PersistenceSmokeSuite phase1` 与 `phase2`，验证跨进程重启后
Redis 黑名单/配额、MySQL 业务数据、MinIO 原文件全部仍在。也可在本地连好服务后按
`.github/workflows/server-persistence-smoke.yml` 中的环境变量手工执行同样两条命令。

## 安全配置（部署前必读）

| 环境变量 | 作用 | 默认行为 |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE=prod` | 启用生产模式 | 未设置时按开发环境处理 |
| `JOYREAD_JWT_SECRET` | JWT 签名密钥（≥32 字符） | 生产环境未设置则拒绝启动 |
| `JOYREAD_DEMO_ACCOUNTS` | 是否创建演示账号 `admin@joyread.app` / `lin@joyread.app` | 开发环境开启；生产环境关闭，且显式设为 `true` 会拒绝启动 |
| `JOYREAD_ADMIN_EMAIL` / `JOYREAD_ADMIN_PASSWORD` | 关闭演示账号时初始化管理员（密码 ≥12 位） | 都不设置则不创建管理员 |
| `JOYREAD_CORS_ORIGINS` | 跨域白名单，逗号分隔的完整来源，禁止 `*` | 开发环境放行 `localhost/127.0.0.1` 的 5173、4173 端口；生产环境不放行跨域 |

容器部署：复制 `deploy/.env.example` 为 `deploy/.env` 并填写全部口令后再执行 `docker compose up -d`。MySQL、Redis、MinIO API 不再映射到宿主机，后端 8080 与 MinIO 控制台 9001 仅绑定 `127.0.0.1`。演示账号 SQL 已移到 `deploy/sql/dev/`，默认不会导入。
