# 悦读云（JoyRead Cloud）源代码目录说明

本目录严格遵循《软件需求规格说明书》与《软件设计规格说明书》完成全栈实现（97 个源码与配置文件，累计 10,800 行源代码）：

```text
src/
├── deploy/                  # 容器编排、Nginx（零缓冲 SSE）与 MySQL 8.0 16 表初始化脚本
│   ├── docker-compose.yml
│   ├── nginx/joyread.conf
│   └── sql/
│       ├── V1__init_schema.sql
│       └── V2__seed_public_books.sql
├── joyread-server/          # Java 17+ 模块化单体后端（REST + SSE + 6 大业务域 + 47 项自动化测试）
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/joyread/
│       │   ├── common/      # 统一错误码、响应体、密码哈希、JSON 工具、领域事件总线
│       │   ├── module/      # auth / book / reader / sync / review / ai / club / admin
│       │   └── server/      # JoyReadContext / JoyReadApiDispatcher / JoyReadEmbeddedServer
│       └── test/java/com/joyread/
│           ├── TestRunner.java
│           ├── UnitTestSuite.java          # UT-01 ~ UT-24（24 项后端单元测试）
│           ├── IntegrationTestSuite.java   # IT-01 ~ IT-08（8 项集成测试）+ PT-01（200 并发压测）
│           └── ConfirmationTestSuite.java  # CT-01 ~ CT-14（14 项需求确认验收测试）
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

### 1. Java 后端编译与全量测试（43 项用例：单元 + 集成 + 200 并发压测 + 确认验收）
```powershell
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$outDir = 'E:\JoyRead\src\joyread-server\target\test-classes'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$files = Get-ChildItem -Path 'E:\JoyRead\src\joyread-server\src' -Filter '*.java' -Recurse | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -d $outDir $files
java '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' -cp $outDir com.joyread.IntegrationTestSuite
```

### 2. 启动本地后端 HTTP/SSE 服务器（默认端口 8080）
```powershell
java '-Dfile.encoding=UTF-8' -cp 'E:\JoyRead\src\joyread-server\target\test-classes' com.joyread.server.JoyReadEmbeddedServer
```

### 3. Web 前端核心单元测试（8 项用例，Node.js 22+ 原生运行）
```powershell
node --test E:\JoyRead\src\joyread-web\tests\web-core.test.mjs
```

### 4. Android 客户端单元测试（在已安装 Android SDK 环境下运行）
```bash
cd src/joyread-android
./gradlew testDebugUnitTest
```
