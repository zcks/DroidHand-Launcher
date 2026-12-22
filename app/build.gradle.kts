// 版本号只改这一行：尾数 +1。versionCode 自动推导，保证能覆盖安装。
val appVersion = "0.4.3"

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

// 本地固定签名：仅当工作区里存在 ../signing/droidhand-debug.keystore 时启用（保证本地设备可覆盖升级）；
// 别人 clone 后没有这个文件，debug 构建自动回退 Gradle 默认 debug 签名，一样能编能装。
val localDebugKeystore = rootProject.file("../signing/droidhand-debug.keystore")

android {
    namespace = "app.droidhand.launcher"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    // 本地固定签名，避免 Gradle 自动 debug keystore 随构建环境变化。
    // 仓库外没有 ../signing/droidhand-debug.keystore 时不建这个配置，debug 回退默认 debug 签名。
    signingConfigs {
        if (localDebugKeystore.isFile) {
            create("localDebug") {
                storeFile = localDebugKeystore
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
    }

    buildTypes {
        debug {
            if (localDebugKeystore.isFile) signingConfig = signingConfigs.getByName("localDebug")
        }
        release {
            // 本地有固定 keystore 时给 release 也签上，方便本地覆盖升级；没有则产出未签名包（自行配置 release keystore）。
            if (localDebugKeystore.isFile) signingConfig = signingConfigs.getByName("localDebug")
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
        jniLibs { useLegacyPackaging = false }
    }

    // lint 不阻断出包
    lint {
        abortOnError = false
        checkReleaseBuilds = false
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

}
