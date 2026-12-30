# NOTICE

## 项目与许可

- 本项目 **DroidHand Launcher** 源自原作者**小满**的早期项目 root 分支（© 2026 小满），由 **zck** 修改与继续开发（© 2026 zck），按 **GNU General Public License v3.0（GPL-3.0）** 发布，全文见根目录 `LICENSE`。
- 本项目是非官方第三方启动器，与各游戏平台厂商及其关联公司没有任何关联；不包含任何游戏本体、ROM、密钥或系统固件资源。

## 第三方项目致谢

### NSW-Home

- 项目：https://github.com/daniel-madrid-07/NSW-Home
- 许可：GNU General Public License v3.0（GPL-3.0）
- 版权：© 2026 daniel-madrid-07 及 NSW-Home 贡献者
- 关系：本项目的部分功能规划与交互设计参考了 NSW-Home 的公开功能与行为；本仓库不包含 NSW-Home 的源码、二进制或美术/音频资源。

### Banana Native / Peanuts Native（GPL-3.0-or-later 系列）

- 关系：`Nup.kt` 按 Banana Native 公开的 `android/NUP.md`（NUP 容器规格 1.0-draft）实现 `.nup` 读取；
  `Model.kt` 的宿主启动接口（`Launch` + `-e game`）参照 Banana Native `android/FRONTENDS.md`。
  仅按公开格式/接口文档实现，未复制其代码；致谢这两款宿主与 nxnative 生态。

### DroidDeck 前端文件协议（互操作）

- `SteamList.kt` 按 DroidDeck 公开的「前端文件 / Frontend files」文档读取其导出的游戏列表（默认读取共享目录 `DroidHand/DroidDeck`，兼容旧 `DroidHandSteam`）
  并调用其 `FrontEndActivity`，仅做互操作，未复制其代码。第三方前端（ES-DE / Daijisho / Cocoon）只作为文档中的示例被提及，没有使用它们的代码。

### Eden（Switch 模拟器，互操作）

- `Model.kt` / `GameLauncher.kt` 按 Eden 公开的 Android 入口（`org.yuzu.yuzu_emu.activities.EmulationActivity`）把游戏文件以 `content://` URI 一次性授权交给用户已安装的 Eden，
  仅做启动互操作，不修改其数据、不复制其代码，也不包含 Eden 的源码、二进制或密钥/固件素材。
  Eden 为独立开源项目（GPL-3.0-or-later），与本项目无隶属或合作关系。

### Moonlight（原版 / 衍生版）/ Sunshine 串流互操作

- 关系：`MoonlightList.kt` 通过 root 只读读取 Moonlight 的 `computers4.db` 与 `applist` 缓存，
  用 HTTP `/serverinfo` 探测主机，并用已配对客户端证书调用 Sunshine / NVIDIA GameStream 的公开 HTTPS 接口（`/applist`、`/cancel`）与 Wake-on-LAN（含经用户自配 HTTPS 服务的远程唤醒）；
  `MoonlightDiscovery.kt` 通过系统 `NsdManager` 做 mDNS（`_nvstream._tcp`）发现，不读取 Moonlight 数据；
  仅做互操作，不修改宿主数据、不复制其代码，也不包含 Moonlight 或 Sunshine 的源码、二进制或素材。
  Moonlight 与 Sunshine 为各自作者的开源项目（GPL-3.0），与本项目无隶属关系；对 Moonlight 的支持仅面向用户已安装的原版 / 衍生客户端做读取与启动互操作，不包含任何衍生版代码或素材，也不代表与任何衍生版开发者存在合作或认可关系。

### MiSans（小米字体）

- 来源：小米官方 MiSans 字体包（静态字体 Medium / Demibold / Bold）
- 许可：《MiSans 字体知识产权许可协议》（中文/英文全文见 `licenses/MiSans-License.txt`，并随 APK 打入 `assets/licenses/MiSans-License.txt`）
- 版权：Copyright © 2020-2025 Beijing Xiaomi Mobile Software Co., Ltd. All Rights Reserved.
- 使用方式：`app/src/main/res/font/misans_{medium,demibold,bold}.ttf` 为**未修改**的小米官方 MiSans 静态字体原件
  （Medium / Demibold / Bold）。作为 DroidHand 默认界面字体：正文用 Medium（对应 Normal/常规字重），
  强调用 Demibold，粗体/标题用 Bold。按协议要求在「关于」弹层内注明了「本软件使用了 MiSans 字体」，
  并保留版权声明与协议全文；未对字体进行改编或再分发为独立字体产品。用户可在设置里自选其它字体覆盖。
  该字体按其自身许可协议随 App 使用，不适用本项目的 GPL-3.0 许可。

### 前端插帧（Peanuts 进程内 Vulkan hook + Hexagon NPU）

- 实现：`data/FrameGenManager.kt` 在启动 Peanuts 游戏前通过增强功能把 `libdh_fghook.so`、`libthorflow_skel.so`、着色器缓存与 `Lossless.dll` 放到 `/data/local/tmp/dhfg`，设置 `wrap.<pkg>` / `wrap.<pkg>:game` 的 `LD_PRELOAD` 属性并 force-stop 宿主，使 hook 在宿主自己的 `:game` 进程内运行；返回桌面/熄屏/关闭开关时清理属性。不改宿主 APK/代码，不使用抓屏或悬浮层。
- hook 库：`app/src/main/cpp/dh_fghook.cpp` 接管宿主 Vulkan 交换链，调用 LSFG 引擎（`app/src/main/cpp/lsfg/`，移植自 DroidDeck / Eden Emulator Project / lsfg-vk，GPL-3.0-or-later）生成中间帧；运动估计由 **lsfg-hexagon**（daniel-h-0，GPL-3.0-or-later，host 源码在 `app/src/main/cpp/npu/`，DSP 库 `assets/framegen/libthorflow_skel.so` 由同一 commit（0191905）的 `dsp/` 源码用 clang-19 / lld-19 编译生成）在 Hexagon CDSP 上完成。
- HUD hold 质量增强使用 **BacterIA**（run4 微 CNN，© 2026 hy300leosquizz-ctrl / ZeroFG，MIT）在 DSP 上生成四分之一分辨率 w4 保持掩码，GPU 侧按公开规则做 pack 与双线性混合（`lsfg_bacteria_vk.cpp`、`lsfg/shaders/bacteria_*.comp`），权重随 lsfg-hexagon DSP 库提供；许可证见 `licenses/BacterIA-MIT.txt`。
- 实验性可选 GPU 后端使用 **ZeroFG**（`app/src/main/cpp/thirdparty/zerofg/`，ZeroFGLabs/ZeroFG v1.3.0，commit `ae5de97`，Copyright 2026 hy300leosquizz and the ZeroFG contributors）：本仓库内置其引擎源码（`src/`、`include/zerofg/`、`shaders/prebuilt/rc3/` 预编译 SPIR-V）与许可证原文 `LICENSE` / `LICENSE-GPL-2.0` / `ATTRIBUTION.md`，未修改其算法/着色器；按 **Apache-2.0** 使用（许可证副本 `licenses/ZeroFG-Apache-2.0.txt`），由 `app/src/main/cpp/zerofg_backend.cpp` 以可选后端（默认关闭，开发调试用 `backend=zerofg` 切换）接入同一 Vulkan hook。上游：<https://github.com/ZeroFGLabs/ZeroFG>。
- 由于 LD_PRELOAD 库位于 Android 默认 linker namespace，加载 `/vendor/lib64/libcdsprpc.so` 使用 **liblinkernsbypass**（© 2021 Billy Laws，BSD-2-Clause，`app/src/main/cpp/linkerns/`）。
- DXBC 着色器/参数转换使用 DXVK DXBC 转换器（zlib，`app/src/main/cpp/thirdparty/dxbc/`）。
- **Lossless.dll**：用户自备正版 Lossless Scaling（THS）文件，项目不打包、不下载、不内置；仅在设备端提取/转换到私有目录，EULA 与反逆向条款由用户自行确认，本项目与 THS 无关联。
- NPU 依赖设备解锁 Hexagon CDSP（RP6 解锁与 `cdsprpcd` 自启记录见工作区 `device/rp6/npu-unlock/`）。

### 其他第三方库

- AndroidX / Jetpack Compose / Material3、Kotlin / kotlinx-coroutines、Coil、OkHttp 等：Apache-2.0。
- 完整清单与 Apache-2.0 许可证原文见根目录 `THIRD-PARTY-LICENSES.md` 与 `licenses/Apache-2.0.txt`。

## 自绘 / 原创素材

- 内置音效 `app/src/main/res/raw/sfx_*.wav`（柔和）、`sfx_clear_*.wav`（清透）、`sfx_retro_*.wav`（复古）、`sfx_minimal_*.wav`（极简）、`sfx_electronic_*.wav`（电子）五套方案均由 `tools/make_sfx_own.py` 纯波形/包络合成，为本项目原创（GPL-3.0）；不采样、不复刻任何主机或系统原版音频。
- 底栏 7 个图标（全部游戏 / 商店 / 启动器更新 / 相册 / 手柄 / 设置 / 电源）、锁屏图标、12 张预置头像
  （`res/drawable-nodpi/dh_avatar_*.png`）、主题壁纸 4 张原创抽象壁纸（`res/drawable-nodpi/dh_wallpaper_*.webp`，Python 程序化生成）、串流设备磁贴树屋白天/夜晚封面（`res/drawable-nodpi/stream_cover_treehouse_*.png`）
  与手柄页 `DROIDHAND` 字标均为本项目自绘（GPL-3.0）。
- 界面字体默认使用内置 MiSans；无开机动画；用户可在设置里给移动 / 确认 / 返回三个槽位导入本地音频或音效包。

## 数据文件

- `app/src/main/assets/title-names.json`：公开游戏名 → 标题 ID 索引数据；其中的游戏名称仅用于识别与检索，商标归各自权利人所有。
- `app/src/main/assets/pinyin_initials.txt`：汉字拼音首字母表。

## 外部服务

- 自更新（`Updater.kt`）与标题封面源（`AutoCovers.kt`）**不内置任何服务器地址**，均由用户在设置里手动填写；留空则不发起对应的更新检查 / 标题封面请求。
- 游戏介绍抓取使用第三方公开接口（Steam 商店 API、必应/百度搜索）；Steam 游戏封面使用 Steam 公开图片 CDN。使用需遵守对应站点条款。
