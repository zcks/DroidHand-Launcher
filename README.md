<p align="center">
  <img src="docs/icon-1024.png" width="120" alt="DroidHand 图标">
</p>

# DroidHand Launcher

> 面向 Android 掌机的游戏前端启动器（DroidHand）· 当前版本 **0.6.5**

DroidHand Launcher 把掌机上已安装的宿主应用里的游戏列成磁贴桌面，点开磁贴时把游戏文件路径交给对应宿主启动；也支持接入 Moonlight（原版 / 衍生版），把已配对的 PC 主机作为主页串流设备磁贴，一键串流 PC 游戏。
**它不模拟游戏、不内置游戏、不提供 ROM、密钥或系统固件**；游戏由用户自行安装的宿主应用运行，本启动器只负责界面与启动编排。

**基础模式无需 Root**：本地扫描、启动游戏、封面、用户与主题、音量、基础快速设置等开箱即用；亮度修改需先授予「修改系统设置」权限。
部分掌机固件（如 Retroid / AYN）自带系统特权通道，可在 **设置 → 增强与设备 → 增强功能** 开启后直接解锁休眠 / 重启 / 关机、Wi-Fi / 蓝牙直控、性能 / 风扇模式、性能 HUD、Moonlight 主机读取、宿主进程清理与系统级启动遮罩等增强能力，无需 Root；其他设备可在 Root（Magisk / KernelSU / APatch）后授权启用。未授权、没有可用通道或关闭开关时自动降级到基础模式，不会停在门禁页。

## 欢迎加入 DroidHand 社区

欢迎使用 **DroidHand Launcher**！这是一个面向 Android 掌机的开源游戏前端启动器，支持本地宿主游戏与 Moonlight 串流。

使用中遇到问题、想交流宿主适配 / 手柄与背键配置 / 串流玩法，或者单纯来打个招呼，都欢迎加入官方 QQ 群：

**DroidHand 官方 QQ 群：1138547151**

<p>
  <img src="docs/qq-group.png" width="340" alt="DroidHand 官方 QQ 群二维码">
</p>

- 反馈问题时请尽量附上设备型号、系统版本、宿主版本和复现步骤；
- 也可以直接在 GitHub Issues 提交问题或建议，欢迎提交 PR。

## 功能特性

- **主页**：本地游戏磁贴 + 每台已配对 Moonlight 主机的「串流设备磁贴」（1920×1080 设计空间，1dp=1 设计像素）、选中环、底部 Dock 7 键（全部游戏 / 商店 / 启动器更新 / 相册 / 手柄 / 设置 / 电源）、最近游玩排序、主页手动排序、发现新游戏提示。选中磁贴按 `+` 打开软件信息（含「管理」栏：设置封面 / 指定宿主 / 加入主页·主页管理）、按 `X` 关闭软件、按 `A` 开始/继续（串流磁贴按 `+` 进入主机管理）；原 `Y` 选项菜单已移除。左上角头像按 `A` 打开个人资料；标题右侧只显示宿主短标（不显示版本号）。首次启动会进入 3 步首启向导（欢迎 / 联网与隐私 / 准备就绪）。
- **游戏商店**：Dock「商店」读取在 设置 → 联网与更新 → 商店源地址 手动填写的商店清单（`store.json`；公网需 `https://`，家里 NAS 可用 `http://NAS的IP:端口/store.json`，不内置地址）。列表展示服务器上的已 build 包，并按本地扫描结果标记「已安装 / 可下载」；未安装的包可下载到启动器创建的共享目录 `DroidHand/<宿主>/`（先写隐藏 `.part`、校验大小与 sha256 后改名并自动重扫）。第一版只做展示清单、下载安装与已安装判定，不含更新覆盖、卸载、搜索与断点续传。
- **游戏启动**：扫描共享目录 `DroidHand`（含子目录）；自动从 NUP/NX/NSP/XCI 元数据（明文包免密钥：NUP/NX 容器、明文 NSP/XCI 读 NACP 标题、版本、发行商、图标与包清单；零售加密包退回文件名/标题 ID）读取中文标题、版本、发行商；可手动指定宿主、指定封面、改名、隐藏/移出资料库。增强功能启用后可在「软件信息 → 数据管理」与游戏详情查看宿主准备状态。
- **宿主支持**：
  - **Peanuts Native**（`dev.nxnative.android.peanuts`）
  - **Banana Native**（`dev.bananative.android`）
  - **DroidDeck**（`com.droiddeck.launcher` 及 PUBG / 安兔兔 / 鲁大师变体，Steam / PC 游戏；在 DroidDeck 里把「前端文件」目录选为 `DroidHand/DroidDeck`，或旧约定 `DroidHandSteam`；读取导出的游戏列表并交给 `FrontEndActivity` 启动；DroidDeck 游戏默认出现在主页，可在资料库选择「从主页移除」）
  - **Eden**（`dev.eden.eden_emulator` / `dev.eden.eden_emulator.nightly` / `dev.legacy.eden_emulator`，Switch 模拟器；通过 `content://` URI 交给 `EmulationActivity` 启动 `.nsp` / `.xci` / `.xcz`，游戏与密钥/固件由用户自行准备；放在 `DroidHand/Eden` 目录里的游戏默认归属 Eden，其他目录下的标准 Switch 容器在已安装 Eden 时也默认交给 Eden，手动指定宿主始终优先）
  - **Moonlight 串流**（原版 / 衍生版：`com.limelight`、`com.limelight.unofficialA`、`com.limelight.qiin`；读取已配对主机与 applist，每台主机在主页显示一块「串流设备磁贴」，支持在线 / 离线白天夜晚双封面与 LOCAL / FRP / IPV6 连接方式提示；需开启增强功能后只读 Moonlight 私有数据；仅兼容已安装客户端，与各版本开发者无隶属或合作关系）
  - 以上为**完整支持列表**，除上述宿主外不再支持其他模拟器、其他宿主或自定义宿主。
- **共享目录**：`/storage/emulated/0/DroidHand/`，启动器自动创建 Peanuts / Banana / DroidDeck / Eden 四个共享宿主子目录，不创建其他目录（游戏统一扫描 DroidHand 根目录，可直接放入或自建子目录；Moonlight 串流不创建游戏子目录）。默认宿主归属：手动「指定宿主」优先；其次按所在目录——`Peanuts`（含 `Peanut`）/ `Banana` / `Eden` 目录里的文件归属对应宿主；其他目录/根目录里的标准 Switch 容器（NSP/XCI/NSZ/XCZ）在已安装 Eden 时默认交给 Eden，否则沿用 `04→Banana Native`、`01→Peanuts Native`。在宿主里把游戏目录指向这里即可自动识别。外接存储/TF 卡可在设置里「添加扫描目录」。
- **资料库**：我的游戏 / 安卓软件两栏、搜索与拼音首字母定位、排序、批量选择（按 `−`（SELECT）或长按卡片进入/退出多选：A 勾选、`+` 加入主页、X 隐藏、Y 移出、LT 刷新封面、RT 重扫描、B 完成）；单选按 `+` 打开软件信息（游戏 4 栏：软件信息 / 数据管理 / 保管保存数据 / 管理；安卓软件 3 栏：软件信息 / 数据管理 / 管理），触屏点卡片「…」同样打开软件信息；原 `Y` 选项菜单已移除。游戏的「管理」栏为 设置封面 / 指定宿主 / 加入主页·主页管理；安卓软件的「管理」栏为 更换封面 /（恢复应用图标）/ 加入主页·主页管理。安卓软件的「数据管理」提供「打开系统应用信息」跳转系统设置管理/卸载，启动器内不再提供清除数据/卸载。
- **封面**：按优先级 用户自设封面 → 手填封面源 → 本地容器图标（NUP/NX/明文 NSP·XCI）→ Steam 公开接口（PC 游戏）→ 默认占位。标题封面源地址、自更新清单地址与商店源地址均不内置，需在 设置 → 联网与更新 / 增强与设备 里手动填写（留空则只用本地图标 / 不检查更新 / 不拉商店清单）；Steam 游戏封面使用 Steam 公开图片 CDN。
- **设置**：深色主题、界面玻璃效果、主页动效、锁屏设置（锁屏齿轮 / 亮屏弹出锁屏）、空闲屏保 / 自动熄屏（均可设为「关」）、界面/字体缩放、内置 MiSans 字体（可自选本地字体）。
- **基础模式 / 增强功能**：设置 → 增强与设备 提供「增强功能」开关、增强授权状态（按 A 检测 / 请求授权）与能力自检。特权后端优先使用本机固件自带通道（Retroid / AYN 的 PServer，或探测到的 xsu），否则回退标准 `su`（Magisk / KernelSU / APatch）；关闭后不调用任何特权通道，也不调用 `su`。未授权 / 没有可用通道时自动降级：休眠优先用无障碍锁屏兜底（失败再试系统隐藏 API），Wi-Fi / 蓝牙跳系统设置，亮度改用「修改系统设置」权限，自更新回退系统安装器，启动遮罩回退窗口内遮罩；仅增强功能可用的入口（Moonlight 主机读取、性能 HUD、存档备份/还原等）会提示需要开启并授权。宿主进程清理在增强功能下用 `am force-stop`，基础模式降级为系统后台进程清理。
- **个人资料与音效**：单个个人资料（昵称 + 头像，12 张自绘预置头像或相册选图），个人资料里显示累计游玩与最近游玩摘要；宿主游戏存档由宿主统一管理，不随启动器资料切换；内置「清透（默认）/ 柔和 / 复古 / 极简 / 电子」五套原创合成音效方案（可在设置里循环切换并即时试听，不复刻任何主机原版音频）；移动/确认/返回三个槽位可导入自定义音效或音效包，自定义槽位优先于内置方案。
- **锁屏**：熄屏后亮屏时弹出（可开关）；按同一按键或点击空白处 N 次解锁（N 在 设置 → 显示与主题 → 解锁次数 调整，2–5，默认 3）；锁屏配色跟随主题，深色主题使用深色底。
- **快速设置**：按右背键 M2 呼出右侧悬浮卡片（浅色 / 深色主题跟随）：亮度、音量（触摸滑条 + 按住左右键无级调节）、蓝牙、Wi-Fi、性能选项、性能监控、休眠、系统设置；没有 M1 / M2 背键的掌机可在 设置 → 增强与设备 → 快捷入口 里自定义呼出组合键（「呼出快速设置」与「呼出 Steam 菜单（串流中）」，按 A 录制，默认未设置，弹层内有风险说明；设置自定义后对应的 M2 / M1 恢复原键值透传，清除自定义后重新作为预设）；长按十字键上下可连续快速滚动（带移动音效）；底部按键提示随焦点变化。
  - **蓝牙 / Wi-Fi**：一级行显示实时连接状态（已连接 · SSID / 设备名、已开启 · 未连接、关闭），A 或点整行进二级页，开关内置二级页顶部（即时响应，失败自动回滚）。Wi-Fi 页显示当前连接详情（SSID / IP / 信号 / 频段 / 速率 / 安全，可点按刷新）、已保存网络与「打开系统 Wi-Fi 设置」（连接详情与已保存网络读取需开启增强功能）；蓝牙页显示已配对设备、本机名称与「打开系统蓝牙设置」（需 `BLUETOOTH_CONNECT` 权限，未授权会引导去应用权限设置）。
  - **性能选项**：性能模式（正常 / 性能 / 高性能）、风扇模式（关闭 / 安静 / 智能 / 运动 / 自定义），Root 写入并回读。
  - **性能监控**：HUD 总开关、背景透明度（0%–80%）、8 个显示栏位、栏位布局与预览。
- **Moonlight 串流**：
  - **主页串流设备磁贴**：一台已配对主机 = 一块磁贴，与本地游戏同尺寸并排在本地游戏之后；在线显示树屋白天封面，离线自动切夜晚封面，主机名下方显示当前连接方式（`LOCAL` / `FRP` / `IPV6`）。在线按 A 直接进入 Desktop 串流；离线按 A 唤醒并显示倒计时与进度，上线后自动进入串流（B 取消）。
  - **主机管理 / 串流设置**：Dock 手柄图标（宿主快速入口）→ 宿主总览 → Moonlight 主机管理；显示在线状态 / RTT / 当前运行应用 / Desktop AppId 识别状态，操作含打开 Moonlight 应用列表、刷新串流信息、打开 Moonlight（配对 / 管理主机）、在主页隐藏 / 显示主机、远程唤醒地址 / 密钥、测试远程唤醒；同时通过 mDNS 发现局域网里未配对的 Sunshine 主机。串流相关设置统一收进手柄入口，不再放在全局设置分组里。
  - **远程唤醒**：支持把 Wake-on-LAN 交给局域网内自建 HTTPS 服务（如 NAS）转发：掌机带 token 请求用户配置的 HTTPS 接口，由该服务发魔术包唤醒主机；未配置或失败时回退本机广播 WoL。
  - **应用列表**：只用 `/applist` 解析该主机的 Desktop AppId（root 读取 Moonlight 缓存，或已配对证书 mTLS 直连 Sunshine 同步）；不下载 boxart、不生成封面、不维护每游戏隐藏/置顶/软件信息。
  - **启动遮罩与 HUD**：点设备磁贴走系统级启动遮罩，等 Moonlight 串流页到前台（或停在 ShortcutTrampoline 1.2 秒兜底）后撤掉；加载遮罩与「关闭软件」确认框使用当前树屋封面。串流中 HUD 自动切换为 6 项（FPS / 码率 / 延迟 / 功耗 / 电池 / 时间），延迟在串流期间每 5 秒刷新。
  - **串流内控制**：串流中按左背键 M1（或自定义组合键）发送 Steam 菜单键；按右背键 M2（或自定义组合键）呼出快速设置面板（多一行「退出串流」，同时保留亮度 / 音量 / 性能选项 / HUD 等）；单按 BACK 约 0.3 秒后补发返回（保持原返回行为），双击 BACK 截图且两下都不触发返回（避免先弹出游戏/模拟器自己的返回菜单）。退出串流会先调 Sunshine HTTPS `/cancel`（mTLS），随后立刻结束 Moonlight 并回到主页（防止自动重连）。
- **截图**：双击 BACK 截图（先吞下第一下，300ms 内再按一次判定双击并调用系统截图，保存到 `Pictures/Screenshots` 相册可见，两下都不触发返回，避免先弹出游戏/模拟器自己的返回菜单；单按则在约 300ms 后补发一次返回；需开启无障碍服务）。
- **全局快捷面板 / 背键**：RP6 右背键 M2 开关半透明全局面板（`QuickPanelActivity`），左背键 M1 仅在 Moonlight 串流中发送 Steam 菜单键；没有背键的掌机可在设置里自定义呼出组合键；单按 BACK 约 0.3 秒后补发一次返回，双击 BACK 截图（两下都不触发返回，不会先弹出游戏 / 模拟器自己的返回菜单，保存到系统截图相册；需无障碍服务在线；测试页 / 组合键录制中不触发；无障碍按键过滤服务处理背键、自定义组合键与串流状态识别）。
- **性能监控 HUD**：8 项悬浮胶囊（FPS / CPU / GPU / 风速 / 内存 / 功耗 / 电池 / 时间）；Moonlight 串流中自动切为 6 项串流监控（FPS / 码率 / 延迟 / 功耗 / 电池 / 时间）；CPU、GPU 合并显示「占用% 温度°C」；时间栏位离电显示「剩余 XhMMm」、充电显示「需充 XhMMm」、停充 / 满电显示「--」；功耗带正负号；旧配置 v1 / v2 / v3 自动迁移；竖屏 App 上方自动缩放适配、避开状态栏。
- **统一胶囊提示**：有悬浮窗权限时，Toast / 轻提示统一为白色自适应胶囊（单行 / 两行，自动避让底部按键提示）；无悬浮窗权限时回退系统 Toast。
- **相册**：读取系统相册图片/视频，全屏查看、分享、删除。
- **电源菜单**：休眠 / 重启 / 关机（增强功能启用时通过特权通道执行；基础模式下休眠优先用无障碍锁屏兜底，重启 / 关机提示需要开启增强功能）。
- **存档与数据**：软件信息（主页/资料库按 `+`；游戏 4 栏：软件信息 / 数据管理 / 保管保存数据 / 管理，安卓软件 3 栏：软件信息 / 数据管理 / 管理）里查看版本、发行商、追加内容、累计游玩 / 上次游玩，并在「保管保存数据」查看存档大小、备份到 `DroidHandSaves`、从最近备份还原，支持 Peanuts / Banana / Eden（Eden 读取 `nand/user/save/*/<标题ID>` 与 `nand/system/save/<标题ID>`；DroidDeck / Moonlight 存档由 PC / 云管理）；存储清理；配置导出/导入 zip。
- **手柄按键测试**：按 RP6 实拍比例绘制的手柄示意图（跟随深/浅主题），按下按键变蓝高亮；L2/R2 扳机支持模拟量识别，胶囊内显示百分比与行程进度条；顶部 L/R 之间的 M1/M2 也可点亮；底部「按键说明」展示 M1/M2/HOME/BACK 的作用与映射；测试页内 M1/M2/HOME 不触发全局功能、BACK 不退出测试页（退出用 SELECT+START 或触摸「退出测试」）。
- **启动遮罩**：启动 Peanuts / Banana / Eden 游戏与 Moonlight 串流时在宿主之上显示系统级悬浮遮罩（增强功能启用时自动授予权限；基础模式回退窗口内遮罩），直到游戏首帧或宿主回到需要操作的页面才撤掉；Eden 使用 SurfaceFlinger 图层帧检测，Peanuts/Banana 使用宿主日志首帧标记；串流使用当前主机封面；DroidDeck 游戏与普通安卓应用直接启动，不走启动遮罩。
- **单局保护**：同一时间只允许运行一局游戏。应用内启动另一个游戏、模拟器/宿主 App、DroidDeck 游戏或 Moonlight 串流时，会先弹确认框并结束当前游戏；从系统/通知等外部入口打开另一个模拟器或游戏时，无障碍服务会立刻弹悬浮提示，可选择「返回原游戏」或「结束并继续」，避免两个宿主同时运行及「正在游玩」徽标被冲掉（无障碍服务未开启时仅能保证应用内拦截）。
- **自更新**：Dock「启动器更新」读取你在设置里手填的 `update.json` 地址，下载后校验 sha256；未填写时会提示未配置，可自行下载新版；未授予「安装未知应用」权限时会引导到系统设置授权。
- **游戏简介**：联网从 Steam 商店与百度/必应搜索抓取简介（可关闭）。

## 系统要求

- Android 12 及以上（minSdk 31 / targetSdk 35）
- arm64-v8a
- Root（可选，Magisk / KernelSU / APatch；仅增强功能在无本机系统通道的设备上需要，基础模式无需 Root）
- 已安装任一支持的宿主 App
- 可选：已安装 Moonlight（原版 / 衍生版）并配对了一台 Sunshine / NVIDIA GameStream 主机（Moonlight 主机读取需要开启增强功能；远程唤醒可配 NAS 接口）
- 当前主要在 Retroid Pocket 6 上验证
- 可选权限：所有文件访问权限（扫描共享目录 / 外接存储）、通知（HUD 前台服务常驻通知）、悬浮窗（HUD / 启动遮罩 / 胶囊提示）、无障碍（背键 M1/M2、自定义呼出组合键、串流状态识别与基础模式锁屏休眠兜底）、蓝牙（蓝牙二级页详情）、局域网（mDNS 发现 Sunshine 主机）

## 从源码构建

**环境**：JDK 17、Android SDK 35（build-tools 35.0.0）、Gradle 8.9（仓库自带 wrapper）。

```bash
echo "sdk.dir=/path/to/Android/SDK" > local.properties   # 必填；每台机器不同，已被 .gitignore 忽略
./gradlew assembleRelease                                 # → app/build/outputs/apk/release/app-release.apk（无本地测试签名时为 app-release-unsigned.apk）
```

- 包名 `app.droidhand.launcher`，显示名 `DroidHand`。
- 正式版用 `assembleRelease`；`assembleDebug`（输出在 `app/build/outputs/apk/debug/`）只用于开发调试。
- **签名**：release 构建使用 `../signing/droidhand-release.keystore`（与 0.4.0 起线上版本同一张证书，SHA-256 `537e408373de72685b3a22e819d79701001ad14393b069c9c5bef0fc2bb782d7`），保证老用户可直接覆盖升级；该文件不存在时兼容读取旧的 `../signing/droidhand-debug.keystore`。别人 clone 后没有这两个文件，需自行配置 release keystore（否则产出未签名的 release 包），debug 构建则自动回退 Gradle 默认 debug 签名可直接安装。不要把 keystore 提交到仓库；**切勿更换正式签名证书**，否则已安装用户必须卸载重装并丢失数据。
- 工程路径含中文时 Linux 下需 `export LC_ALL=C.UTF-8`，否则 JVM 可能加载原生库失败。
- 本地开发检查：`./tools/dev_check.sh`（文档/弹层清单 + JVM 单测 + Debug 编译）；发版前用 `./tools/dev_check.sh --release`；RP6 真机冒烟用 `./tools/rp6_smoke.sh --game`（需自备 `tools/rp6.sh`）。

## 目录结构

```
.
├── app/src/main/java/app/droidhand/launcher/
│   ├── MainActivity.kt          入口 Activity（按键注入、HOME 监听、启动参数）
│   ├── QuickPanelActivity.kt    全局快速设置面板（游戏 / 其他 App 上方半透明窗口）
│   ├── PerfHudService.kt        性能监控悬浮 HUD 前台服务
│   ├── ScreenshotAccessibilityService.kt  全局背键（M1/M2）与前台串流状态识别（无障碍按键过滤）
│   ├── UpdateHelperService.kt   自更新静默安装后的拉起助手（独立进程 :upd）
│   ├── data/                    扫描/宿主/存储/启动/更新/音效/存档/HUD 配置与监控/Moonlight 串流等数据层
│   └── ui/                      Compose 界面（App.kt 入口/编排；AppUiState 状态容器；AppEffects/AppKeyHandler/AppPages 副作用、按键分发与渲染；*Controller 业务控制器；QuickSettings.kt 快速设置；MoonlightScreens.kt 主机管理；CapsuleNotify.kt 统一提示）
├── app/src/main/res/            资源（字体、音效、图标）
├── app/src/main/assets/         title-names.json、pinyin_initials.txt、licenses/
├── tools/                       开发辅助（make_sfx_own.py 音效合成；dev_check.sh / check_docs.py / check_overlays.py；rp6_smoke.sh / rp6_visual.py 需本地 RP6 工具 rp6.sh）
├── LICENSE                      GNU GPL-3.0 全文
├── NOTICE.md                    项目来源、第三方致谢、素材说明
└── THIRD-PARTY-LICENSES.md      第三方库与素材许可清单
```

## 许可与署名

- 本项目按 **GNU General Public License v3.0（GPL-3.0）** 发布，全文见 `LICENSE`。
- 本项目源自原作者**小满**的早期项目（© 2026 小满，root 分支），由 **zck** 修改与继续开发（© 2026 zck）。
- 第三方字体/开源项目致谢见 `NOTICE.md` 与 `THIRD-PARTY-LICENSES.md`。
- 源码地址：<https://github.com/zcks/DroidHand-Launcher>

## 免责声明

- 本项目是**非官方第三方启动器**，与各游戏平台厂商及其关联公司没有任何关联。
- 本仓库与安装包**不包含**任何游戏本体、ROM、密钥、系统固件或官方美术素材；请自行准备合法获得的游戏文件与宿主应用。
- `app/src/main/assets/title-names.json`（公开游戏名 → 标题 ID 索引数据）与 `pinyin_initials.txt` 为通用数据，说明见 `NOTICE.md`；其中的游戏名称仅用于识别与检索，商标归各自权利人所有。
