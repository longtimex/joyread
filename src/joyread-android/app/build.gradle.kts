import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

// ---------------------------------------------------------------------------
// Release 签名配置
// 优先级：CI 环境变量（GitHub Secrets） > 本地 keystore.properties
// 两者都缺失时不创建签名配置，release 仍可产出未签名 APK，保证本地开箱可构建。
// 签名文件与密码严禁入库，参见 .gitignore。
// ---------------------------------------------------------------------------
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

fun signingValue(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }

val storePath = signingValue("KEYSTORE_PATH", "storeFile")
val storePasswordValue = signingValue("KEYSTORE_PASSWORD", "storePassword")
val keyAliasValue = signingValue("KEY_ALIAS", "keyAlias")
val keyPasswordValue = signingValue("KEY_PASSWORD", "keyPassword")

val canSignRelease = storePath != null &&
    File(storePath).exists() &&
    storePasswordValue != null &&
    keyAliasValue != null &&
    keyPasswordValue != null

android {
    namespace = "com.joyread.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.joyread.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 17
        versionName = "1.7.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_BASE_URL", "\"http://10.0.2.2:8080/api/v1/\"")
    }

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = file(storePath!!)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            if (canSignRelease) {
                signingConfig = signingConfigs.getByName("release")
            }
            // C1：开启 R8 代码压缩与资源压缩。
            // keep 规则见 app/proguard-rules.pro（JSBridge / Gson / Retrofit / Room / Hilt / WorkManager）。
            // 注意：发版前必须用 Release 包完整冒烟一次（登录、同步、导入、听书、剪藏）。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            buildConfigField("String", "API_BASE_URL", "\"https://cloud.joyread.app/api/v1/\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // 单元测试 JVM 用小堆 + SerialGC：默认会按物理内存的 1/4 预留，
    // 在内存紧张的环境里测试进程会直接崩掉（表现为「XML 里少几个用例」）。
    testOptions {
        unitTests.all { test ->
            test.maxHeapSize = "512m"
            test.jvmArgs("-XX:+UseSerialGC")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")

    // Room 离线优先持久化（Single Source of Truth）
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Hilt 依赖注入 + WorkManager 离线补偿同步
    implementation("com.google.dagger:hilt-android:2.51.1")
    ksp("com.google.dagger:hilt-android-compiler:2.51.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.hilt:hilt-work:1.2.0")
    ksp("androidx.hilt:hilt-compiler:1.2.0")

    // Retrofit + OkHttp + Coroutines
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // A3：WebViewAssetLoader —— 用 https://appassets.androidplatform.net 加载本地渲染器，
    // 从而可以关掉 allowFileAccess，缩小攻击面
    implementation("androidx.webkit:webkit:1.11.0")

    // C2：冷启动闪屏（Android 官方 SplashScreen API）+ Baseline Profile 安装器
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.profileinstaller:profileinstaller:1.4.0")

    // D2：锁屏 / 蓝牙耳机上的媒体控制（MediaSessionCompat + MediaStyle 通知）
    implementation("androidx.media:media:1.7.0")

    // 单元测试
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    // A1：在 JVM 上用真实 SQLite 跑 Room 迁移，不需要真机/模拟器
    testImplementation("org.xerial:sqlite-jdbc:3.45.3.0")
}
