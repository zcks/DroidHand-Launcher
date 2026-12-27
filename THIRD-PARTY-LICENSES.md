# 第三方开源库许可证清单（DroidHand Launcher）

本应用以 GPL-3.0 发布（见根目录 `LICENSE`），同时包含以下第三方库（运行时/构建期库均为 Apache License 2.0，原文见 `licenses/Apache-2.0.txt`）；字体与素材另见后文各自协议。各库版权归各自作者/贡献者所有（Google / The Android Open Source Project、JetBrains、Square / OkHttp 贡献者、Coil 贡献者等）。

## 运行时依赖

| 库 | 版本 | 许可证 |
|---|---|---|
| androidx.core:core-ktx | 1.13.1 | Apache-2.0 |
| androidx.activity:activity-compose | 1.9.3 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-ktx | 2.8.7 | Apache-2.0 |
| androidx.compose:compose-bom（ui / ui-graphics / ui-text / foundation / animation-core / material3） | 2024.11.00（Compose 1.7.5 / Material3 1.3.1） | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-android | 1.9.0 | Apache-2.0 |
| io.coil-kt:coil-compose | 2.7.0 | Apache-2.0 |
| com.squareup.okhttp3:okhttp（Coil 传递依赖） | 4.12.0 | Apache-2.0 |
| Kotlin 标准库（随 Kotlin Gradle 插件带入） | 2.0.21 | Apache-2.0 |

## 构建期依赖

| 工具 / 插件 | 版本 | 许可证 |
|---|---|---|
| Android Gradle Plugin (com.android.application) | 8.7.3 | Apache-2.0 |
| Kotlin Gradle Plugin (org.jetbrains.kotlin.android / compose) | 2.0.21 | Apache-2.0 |
| Gradle Wrapper | 8.9 | Apache-2.0 |
| JUnit 4（`junit:junit`，仅单元测试） | 4.13.2 | EPL-1.0 |

## 字体与音效素材

| 资源 | 许可证 | 说明 |
|---|---|---|
| MiSans（`res/font/misans_{medium,demibold,bold}.ttf`） | MiSans 字体知识产权许可协议（原文见 `licenses/MiSans-License.txt`） | 默认界面字体；小米官方静态字体原件（Medium/Demibold/Bold），未修改；已在「关于」页注明使用了 MiSans 字体；该字体不适用本项目的 GPL-3.0 许可 |
| 内置音效（`res/raw/sfx_*.wav`） | GPL-3.0（本项目原创） | 由 `tools/make_sfx_own.py` 纯正弦/包络合成 |
| 底栏图标、锁屏图标、预置头像、手柄字标、应用图标、串流设备树屋封面 | GPL-3.0（本项目自绘 / 原创） | 代码内矢量绘制（`Components.kt`/`LockScreen.kt`/`Avatars.kt`/`ic_app.xml`）及自绘 PNG（`res/drawable-nodpi/dh_avatar_*.png`、`stream_cover_treehouse_{day,night}.png`） |

## 数据文件

| 文件 | 说明 |
|---|---|
| `app/src/main/assets/title-names.json` | 公开游戏名 → 标题 ID 索引数据（通用数据；游戏名称仅用于识别与检索） |
| `app/src/main/assets/pinyin_initials.txt` | 汉字拼音首字母表（通用数据） |

## 说明

- 更完整的依赖树可在工程目录运行 `./gradlew :app:dependencies` 查看；
- 本项目未修改上述库的源码，仅以二进制形式链接使用；
- 本项目主许可证为 GPL-3.0；上述 Apache-2.0 组件与本项目许可证兼容。
