// 版本号只改这一行：未发版期间保持「已发布版本 +1」，发版后才升到再下一个。versionCode 自动推导。
val appVersion = "0.7.1"

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 避免旧公式 0.4.10 与 0.5.0 碰撞：每段独立占两位（0.4.2 -> 402）。
val appVersionCode: Int = run {
    val p = appVersion.split(".").map { it.toInt() }
    p[0] * 10000 + p[1] * 100 + p[2]
}

// 正式 release 签名：沿用 0.4.0 起线上版本使用的同一张证书
// （SHA-256 537e408373de72685b3a22e819d79701001ad14393b069c9c5bef0fc2bb782d7，CN=Android Debug）。
// 该证书是已发布版本的升级身份：除全量迁移外不得更换，否则已安装用户无法覆盖升级。
// 优先读取 signing/droidhand-release.keystore（仓库根=工作区根），旧目录仅保留 droidhand-debug.keystore 时仍兼容；
// 两者都不存在（如别人 clone 仓库）时 release 产出未签名包，debug 回退 Gradle 默认 debug 签名。
val legacyDebugKeystore = rootProject.file("signing/droidhand-debug.keystore")
val releaseKeystore = rootProject.file("signing/droidhand-release.keystore")
val localSigningKeystore = when {
    releaseKeystore.isFile -> releaseKeystore
    legacyDebugKeystore.isFile -> legacyDebugKeystore
    else -> null
}

android {
    namespace = "app.droidhand.launcher"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    // 本地固定签名，避免 Gradle 自动 debug keystore 随构建环境变化。
    signingConfigs {
        if (localSigningKeystore != null) {
            create("droidhandRelease") {
                storeFile = localSigningKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    defaultConfig {
        applicationId = "app.droidhand.launcher"
        // 掌机实测机型都是 Android 12+（Odin3 Portal = Android 15）
        minSdk = 31
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion

        // 只出 arm64 一份
        ndk { abiFilters += "arm64-v8a" }
        resourceConfigurations += listOf("zh", "zh-rCN", "en")

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++20")
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
    }

    ndkVersion = "27.0.12077973"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        debug {
            if (localSigningKeystore != null) signingConfig = signingConfigs.getByName("droidhandRelease")
        }
        release {
            // 本地有正式签名 keystore 时签上（与 0.4.0 同一证书，保证老用户覆盖升级）；没有则产出未签名包。
            if (localSigningKeystore != null) signingConfig = signingConfigs.getByName("droidhandRelease")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-Xjvm-default=all")
    }

    buildFeatures {
        compose = true
        buildConfig = false
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/*.kotlin_module",
            )
        }
        // 封面/图片缓存由 Coil 管理
        jniLibs { useLegacyPackaging = true }
    }

    // lint 接入发布门禁：已知兼容写法/误报记录在 lint-baseline.xml；新增 error 会阻断构建。
    lint {
        abortOnError = true
        checkReleaseBuilds = true
        baseline = file("lint-baseline.xml")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    // Compose 1.7.5 / Material3 1.3.1（= BOM 2024.11.00）
    val composeBom = platform("androidx.compose:compose-bom:2024.11.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-text")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation-core")
    implementation("androidx.compose.material3:material3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // 图片加载
    implementation("io.coil-kt:coil-compose:2.7.0")

    // 纯逻辑 JVM 单元测试（Args / TitleIds / HudConfig / 格式与宿主判定等）
    testImplementation("junit:junit:4.13.2")
}
