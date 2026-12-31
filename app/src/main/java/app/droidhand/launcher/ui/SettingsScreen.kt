package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.Environment
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.Family
import app.droidhand.launcher.data.HomeKeyMonitor
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.QuickSys
import app.droidhand.launcher.data.PrivilegeKind
import app.droidhand.launcher.data.QuickCombo
import app.droidhand.launcher.data.QuickRowConfig
import app.droidhand.launcher.data.RootEnhance
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.sfxPackLabel
import app.droidhand.launcher.data.sfxPackShortLabel
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.FrameGenManager
import app.droidhand.launcher.data.statsFor


private fun blue(c: DroidHandColors) = c.name

private fun danger(c: DroidHandColors) = c.danger

/** 缩放比例显示：1.05f * 100 是 104.99999，直接 toInt 会显示 104%。 */
private fun pct(v: Float) = "${Math.round(v * 100)}%"

// ---------------------------------------------------------------------------
// 设置页布局常量（1920×1080 设计空间，1dp = 1px，闭区间像素坐标）
// 颜色统一从 DroidHandColors token 派生。
// ---------------------------------------------------------------------------
private fun dhRule(c: DroidHandColors) = c.dividerStrong
private fun dhPageBg(c: DroidHandColors) = Color.Transparent
private fun dhToggleOff(c: DroidHandColors) = c.controlOff

/** Header 高 127 + 横线 1；底部提示条 线 1 + 111 = 112。 */
private val HEADER_H = 127.dp
private val PAGE_RULE_H = 1.dp
private val FOOTER_H = 112.dp

/** 左栏宽 639 + 1px 竖线 = 640；右栏从 x640 起。 */
private val NAV_W = 639.dp
private val NAV_ROW_H = 122.dp     // 行距 122
private val NAV_TEXT_X = 201.dp    // 分类文字左缘
private val NAV_BAR_X = 162.dp     // 选中蓝竖条左缘（宽 6，高 88）
private val NAV_BAR_W = 7.dp
private val NAV_BAR_H = 81.dp

/** 右栏行块（1052 宽）：x690..1741，行内文字左缘 729，值/开关右缘 ≈1703。 */
private val ROW_PAD_START = 39.dp  // 690 + 39 = 729
private val ROW_PAD_END = 39.dp    // 1742 - 39 = 1703
private val ROW_H = 100.dp         // 普通行
private val ROW_H_HINT = 154.dp    // 带说明小字的行：76 主行 + 最多两行说明（32sp 行高）+ 上下留白
private val ROW_MAIN_H_HINT = 76.dp
/** 分区块标题（6×35 竖条 + 28sp 标题 + 上下留白）的估算高度，辅助屏外跳转。 */
private val SECTION_H = 54.dp
private val CARD_INSET = 2.dp      // 选中卡片上下各留 2，压在行线上
private val CARD_BORDER = 4.dp
private val CARD_RADIUS = 13.dp
private val TOGGLE_W = 74.dp
private val TOGGLE_H = 41.dp

/**
 * 说明文字 24sp、行宽约 974dp → 一行约 38 个全角字符；英文/数字按约半宽折算。
 * 不设上限：长说明完整换行显示，行高按估算行数同步撑开。
 */
private fun hintLines(hint: String?, fontScale: Float = 1f): Int {
    if (hint.isNullOrEmpty()) return 0
    var units = 0f
    for (ch in hint) units += if (ch.code > 0x2E7F) 1f else 0.55f
    val perLine = (38f / fontScale.coerceAtLeast(0.5f)).coerceAtLeast(8f)
    return kotlin.math.ceil(units / perLine).toInt().coerceAtLeast(1)
}

private fun rowHeight(r: SettingRow, fontScale: Float = 1f): androidx.compose.ui.unit.Dp =
    if (r.hint == null) ROW_H
    else ROW_MAIN_H_HINT + (32f * fontScale * hintLines(r.hint, fontScale)).dp + 14.dp

data class SettingRow(
    val id: String, val label: String, val value: String? = null, val action: String,
    val danger: Boolean = false,
    /** 右栏标签下的说明：长文本完整换行显示（行高按实际行数撑开）。 */
    val hint: String? = null,
    /** 栏目标题，同组里第一次出现时画一条。 */
    val section: String? = null,
    /** 真正的二态开关行（值为「开 / 关」时右栏画开关）；分钟数等普通文本行即使值是「关」也不画开关。 */
    val isSwitch: Boolean = false,
    /** 只读信息行：值用灰色显示，不画右侧箭头。 */
    val info: Boolean = false,
)

/** One column of the settings page: a list on the left and a panel on the right. */
data class SettingsGroup(
    val id: String, val title: String, val rows: List<SettingRow>,
    /** 左栏分类名下方的一行小字，说明这个分类里有什么。 */
    val subtitle: String = "",
)

fun settingsGroups(
    s: Settings,
    hosts: List<Host> = emptyList(),
    versionLabel: String = "",
    games: List<GameEntry> = emptyList(),
    rootStatus: RootEnhance.Status = RootEnhance.status.value,
    apps: List<AppInfo> = emptyList(),
    extraHosts: List<String> = emptyList(),
): List<SettingsGroup> = buildList {
    // 1. 显示与主题
    add(
        SettingsGroup(
            "look", "显示与主题",
            buildList {
                add(SettingRow(
                    "theme_center", "主题中心",
                    "${app.droidhand.launcher.data.ThemeMode.label(s.themeMode)} · ${app.droidhand.launcher.data.Wallpaper.label(s.wallpaperKind, s.wallpaperId)}",
                    "theme_center",
                    hint = "壁纸、蒙版、颜色、Dock、音量、锁屏、材质、图标与主题方案（实时预览）",
                    section = "界面",
                ))
                add(SettingRow("ui_scale", "界面缩放", pct(s.uiScale), "ui_scale"))
                add(SettingRow("font_scale", "字体缩放", pct(s.fontScale), "font_scale"))
                add(SettingRow("font", "界面字体", s.fontPath?.let { java.io.File(it).name } ?: "内置 MiSans", "font", hint = "默认内置 MiSans（未修改的官方静态字重），也可自选 .ttf/.otf/.ttc"))
                if (s.fontPath != null) {
                    add(SettingRow("font_clear", "恢复内置字体", null, "font_clear", danger = true))
                }
                add(SettingRow(
                    "lock_gear", "锁屏齿轮", if (s.lockGear) "显示" else "隐藏", "lock_gear",
                    hint = "锁屏中央的太阳图标是否显示",
                    section = "锁屏与熄屏",
                ))
                add(SettingRow(
                    "lock_on_wake", "熄屏后亮屏时锁屏", if (s.lockOnWake) "开" else "关", "lock_on_wake",
                    hint = "只在熄屏再亮屏时弹出锁屏；回到主页不会锁",
                    isSwitch = true,
                ))
                add(SettingRow("unlock_taps", "解锁次数", "${s.unlockTaps} 次", "unlock_taps", hint = "按同一按键或点击空白处几次解锁"))
                add(SettingRow(
                    "sleep_timer", "无操作自动熄屏",
                    sleepTimerLabel(s.sleepTimerSec), "sleep_timer",
                    hint = "启动器、快速设置面板或锁屏界面无操作达到该时间后直接熄屏，用电源键或双击屏幕唤醒",
                ))
            },
            "主题、玻璃、字体、缩放、锁屏与熄屏",
        )
    )

    // 2. 用户与音效
    add(
        SettingsGroup(
            "user", "用户与音效",
            buildList {
                add(SettingRow(
                    "user_rename", "昵称", s.nickname,
                    "user_rename", hint = "昵称和头像会跟着配置备份一起导出 / 导入",
                    section = "个人资料",
                ))
                add(SettingRow(
                    "user_avatar", "头像",
                    s.userAvatar?.let { avatarSummary(it) } ?: "未设置",
                    "user_avatar", hint = "可用预置头像，或从相册选择图片",
                ))
                add(SettingRow("sfx_on", "音效总开关", if (s.sfxOn) "开" else "关", "sfx_on", section = "音效", isSwitch = true))
                add(SettingRow(
                    "sfx_pack", "音效方案", sfxPackLabel(s.sfxPack), "sfx_pack",
                    hint = "内置五套原创合成音效：清透（默认）/ 柔和 / 复古 / 极简 / 电子；切换后立即试听，自定义单槽位优先",
                ))
                val builtinLabel = "内置 · " + sfxPackShortLabel(s.sfxPack)
                add(SettingRow("sfx_move", "移动音效", if (s.sfxMove != null) "自定义" else builtinLabel, "sfx_move", hint = "光标移到另一项时的轻响"))
                add(SettingRow("sfx_confirm", "确认音效", if (s.sfxConfirm != null) "自定义" else builtinLabel, "sfx_confirm", hint = "按 A 确认 / 打开时的音效"))
                add(SettingRow("sfx_back", "返回音效", if (s.sfxBack != null) "自定义" else builtinLabel, "sfx_back", hint = "按 B / 返回时的音效"))
                add(SettingRow(
                    "soundpack", "从文件夹导入音效包", "move / confirm / back", "soundpack",
                    hint = "选一个文件夹，按文件名自动认三个槽位；会覆盖对应自定义槽位",
                ))
                add(SettingRow(
                    "sfx_reset", "恢复内置音效", "清空自定义", "sfx_reset",
                    hint = "清空自定义音效，继续使用当前音效方案",
                ))
            },
            "个人资料、昵称头像、音效方案与自定义音效",
        )
    )

    // 3. 游戏与宿主
    add(
        SettingsGroup(
            "hosts", "游戏与宿主",
            buildList {
                add(SettingRow(
                    "emus", "已装宿主",
                    (hosts.map { it.label } + extraHosts).distinct()
                        .takeIf { it.isNotEmpty() }?.joinToString("、") ?: "未检测到",
                    "emus", hint = "按 A 重新检测：Peanuts / Banana / DroidDeck / Eden / Moonlight 串流",
                    section = "宿主",
                ))
                add(SettingRow(
                    "shared_dir", "共享游戏目录", "DroidHand", "shared_dir",
                    hint = "自动建 Peanuts / Banana / DroidDeck / Eden 子目录并按目录归属宿主",
                ))
                add(SettingRow(
                    "autokill", "回到前端时结束宿主", if (s.autoKillHost) "开" else "关", "autokill",
                    hint = "回到主页时结束后台宿主进程；关闭时保留「正在游玩」状态",
                    isSwitch = true,
                ))
                add(SettingRow("kill_now", "立即结束残留进程", "清理一次", "kill_now", hint = "马上结束残留的宿主进程"))
                add(SettingRow("add_root", "添加扫描目录", "添加", "add_root", section = "扫描与权限"))
                s.roots.forEach { r ->
                    add(SettingRow("root:$r", r.substringAfterLast('/').ifEmpty { r }, "按 A 删除", "root", danger = true))
                }
                add(SettingRow("rescan", "重新扫描", "立即扫描", "rescan", hint = "游戏文件有增减时手动来一次"))
                add(SettingRow(
                    "allfiles", "所有文件访问权限",
                    if (Environment.isExternalStorageManager()) "已授权" else "未授权",
                    "allfiles",
                ))
                // 1.0.292：按游戏（标题 ID 合并旧路径）统计；应用/串流游戏记在 app: 开头的 key 上，
                // 与游玩统计弹层同口径（App.kt 暂未传 apps 时直接按现有记录汇总）。
                val statsPerGame = games.map { s.statsFor(it) }
                val appKeys = (if (apps.isNotEmpty()) {
                    apps.map { it.key }
                } else {
                    (s.playtime.keys + s.lastPlayed.keys).filter { it.startsWith("app:") }
                }).distinct().filter { k ->
                    (s.playtime[k] ?: 0L) > 0L || s.lastPlayed.containsKey(k)
                }
                val statsCount = statsPerGame.count { it.first > 0L || it.second != null } + appKeys.size
                val statsTotal = statsPerGame.sumOf { it.first } + appKeys.sumOf { s.playtime[it] ?: 0L }
                add(SettingRow(
                    "play_stats", "游玩统计",
                    if (statsCount > 0) "$statsCount 款 · 累计 ${playTime(statsTotal)}" else "查看",
                    "play_stats",
                    hint = "按累计时长排行，看到每款的上次游玩时间",
                    section = "数据",
                ))
                add(SettingRow(
                    "storage", "存储与数据", "查看 / 清理", "storage",
                    hint = "看缓存、日志与游戏文件占了多少，清理可重建的缓存",
                ))
            },
            "宿主、扫描目录、权限与数据",
        )
    )

    // 4. 联网与更新
    add(
        SettingsGroup(
            "net", "联网与更新",
            buildList {
                add(SettingRow(
                    "net_cover", "联网获取封面", if (s.netCover) "开" else "关", "net_cover",
                    hint = "扫描/刷新后自动下载封面；关掉后不联网下载（可手动设本地封面）",
                    section = "联网内容",
                    isSwitch = true,
                ))
                add(SettingRow(
                    "net_intro", "联网获取简介", if (s.netIntro) "开" else "关", "net_intro",
                    hint = "打开游戏信息时自动查简介；关掉后不自动联网，仍可手动搜刮",
                    isSwitch = true,
                ))
                add(SettingRow(
                    "cover_base", "封面源地址", s.coverBase.ifBlank { "未配置" }, "cover_base",
                    hint = "按 <基址><标题ID>.jpg 下载封面（自动补 /）；留空只用本地容器图标",
                    section = "地址与源",
                ))
                add(SettingRow(
                    "store_url", "商店源地址", s.storeUrl.ifBlank { "未配置" }, "store_url",
                    hint = "Dock「商店」的 store.json 地址；公网需 https，家里 NAS 可用 http://IP:端口/store.json；留空 = 未配置",
                ))
                add(SettingRow(
                    "update_url", "更新源地址", s.updateUrl.ifBlank { "未配置" }, "update_url",
                    hint = "Dock「启动器更新」用的 update.json 地址；留空 = 未配置",
                ))
            },
            "联网内容、封面源、商店源与更新源",
        )
    )

    // 5. 增强与设备
    add(
        SettingsGroup(
            "enhance", "增强与设备",
            buildList {
                add(SettingRow(
                    "root_enhance", "增强功能", if (s.rootEnhance) "开" else "关", "root_enhance",
                    hint = "开启后启用 HUD、性能/风扇、Wi-Fi 直控等；有系统通道时无需 Root，否则需 Root 授权；关闭后不调用任何特权",
                    section = "增强功能",
                    isSwitch = true,
                ))
                add(SettingRow(
                    "root_permission", "授权方式",
                    when {
                        !s.rootEnhance -> "未开启 · 基础模式"
                        rootStatus == RootEnhance.Status.GRANTED -> {
                            val k = RootEnhance.backendNow()
                            if (k == PrivilegeKind.PSERVER || k == PrivilegeKind.XSU) "已启用 · 系统通道"
                            else "已授权 · Root 增强"
                        }
                        rootStatus == RootEnhance.Status.DENIED -> "未授权 · 基础模式"
                        else -> "检测中 · 按 A 请求"
                    },
                    "root_permission",
                    hint = "按 A 检测本机可用授权方式；有系统通道自动启用，否则向 Root 管理器请求授权",
                ))
                add(SettingRow("root_check", "增强能力自检", "检测", "root_check", hint = "查看当前增强功能状态、所用通道与基础模式说明"))
                add(SettingRow(
                    "frame_gen", "前端插帧（NPU）",
                    when (s.frameGenMode) { 1 -> "补帧到 60"; 2 -> "2x"; else -> "关闭" },
                    "frame_gen",
                    hint = "关闭 / 补帧到 60 / 2x（按 A 切换）；补帧到 60 按源帧率自动补齐（如 45→60），2x 为固定倍率（按面板刷新率封顶）；在 Peanuts 进程内 hook Vulkan，Hexagon NPU 生成中间帧；需增强功能 + 自备 Lossless.dll；仅 Peanuts Native 0.2.3+；游戏内快速设置切换立即生效（全局开启时关闭态也会预加载 hook 透传）；返回桌面/熄屏自动停",
                    section = "前端插帧（NPU）",
                ))
                add(SettingRow(
                    "frame_gen_preset", "插帧适配画面",
                    FrameGenManager.presetLabel(s.frameGenPreset),
                    "frame_gen_preset",
                    hint = "${FrameGenManager.presetDesc(s.frameGenPreset)}；只影响插帧运动估算精度，不切换游戏运行模式或画面分辨率；下次启动游戏生效",
                ))
                add(SettingRow(
                    "frame_gen_engine", "插帧引擎",
                    FrameGenManager.engineLabel(s.frameGenEngine),
                    "frame_gen_engine",
                    hint = "${FrameGenManager.engineDesc(s.frameGenEngine)}；按 A 切换（LSFG 3.1 / 4.0）；需增强功能 + 自备 Lossless.dll；游戏内立即切换（有短暂重建），也可在快速设置里切换；游戏外修改下次启动生效",
                ))
                add(SettingRow(
                    "frame_gen_dll", "插帧文件 Lossless.dll",
                    FrameGenManager.losslessStatusLabel(),
                    "frame_gen_dll",
                    hint = "不内置、需自备（版权文件）：按 A 从设备选择 .dll，自动复制到 DroidHand/Lossless.dll（也识别 Download/Lossless.dll）；LSFG 3.1 必需，LSFG 4.0 需支持 LSFG4 的版本；替换后下次启动游戏生效",
                ))
                val quickVisibleBase = QuickRowConfig.normalizeOrder(s.quickRowOrder)
                    .count { it !in s.quickRowHidden && it !in QuickRowConfig.STREAM_ONLY_IDS }
                val quickVisibleStream = QuickRowConfig.normalizeOrder(s.quickRowOrder)
                    .count { it !in s.quickRowHidden }
                add(SettingRow(
                    "quick_layout", "快速设置项目",
                    "显示 $quickVisibleBase 项" + (if (quickVisibleStream > quickVisibleBase) " · 串流 $quickVisibleStream 项" else "") + " · 可拖动排序",
                    "quick_layout",
                    hint = "选择快速设置里显示哪些行（返回 / 截屏 / 前端插帧 / 飞行模式 / 性能模式 / 风扇模式 / HUD 开关 / 串流操作），并调整顺序",
                    section = "快捷入口",
                ))
                add(SettingRow(
                    "perf_hud", "性能监控 HUD", "打开快速设置面板", "perf_hud",
                    hint = "开关、透明度、栏位与布局；也可随时按右背键 M2",
                ))
                val backSlots = app.droidhand.launcher.data.ShortcutSlots.backSlots
                val boundBack = backSlots.count {
                    s.shortcutAction(it) != app.droidhand.launcher.data.ShortcutActions.NONE
                }
                add(SettingRow(
                    "shortcut_keymap", "背键映射",
                    if (boundBack == 0) "未设置（透传）" else "已设置 $boundBack / ${backSlots.size}",
                    "shortcut_keymap",
                    hint = "按 A 打开背键映射：左侧选映射键/手势（M1 短按/双击/长按、M2 双击/长按），右侧选映射目标动作；未设置时按键透传给游戏/宿主；M2 单击固定打开快速设置",
                    section = "快捷按键",
                ))
                add(SettingRow(
                    "combo1_keys", "组合键 1 按键",
                    if (s.comboKeys1.isEmpty()) "未录制" else QuickCombo.format(s.comboKeys1),
                    "combo1_keys",
                    hint = "按 A 录制 2~3 个键作为自定义组合键（默认未设置）",
                    section = "自定义组合键",
                ))
                val a1 = s.shortcutAction(app.droidhand.launcher.data.ShortcutSlots.COMBO1)
                add(SettingRow(
                    "shortcut_combo1", "组合键 1 动作",
                    if (a1 == app.droidhand.launcher.data.ShortcutActions.NONE) "未设置"
                    else app.droidhand.launcher.data.ShortcutActions.label(a1),
                    "shortcut_combo1",
                    hint = "按 A 选择组合键 1 触发的动作",
                ))
                add(SettingRow(
                    "combo2_keys", "组合键 2 按键",
                    if (s.comboKeys2.isEmpty()) "未录制" else QuickCombo.format(s.comboKeys2),
                    "combo2_keys",
                    hint = "按 A 录制 2~3 个键作为自定义组合键（默认未设置）",
                ))
                val a2 = s.shortcutAction(app.droidhand.launcher.data.ShortcutSlots.COMBO2)
                add(SettingRow(
                    "shortcut_combo2", "组合键 2 动作",
                    if (a2 == app.droidhand.launcher.data.ShortcutActions.NONE) "未设置"
                    else app.droidhand.launcher.data.ShortcutActions.label(a2),
                    "shortcut_combo2",
                    hint = "按 A 选择组合键 2 触发的动作",
                ))
                add(SettingRow(
                    "back_shot", "双击 BACK 截图", if (s.backShot) "开" else "关", "back_shot",
                    isSwitch = true,
                    hint = "开启后全局双击 BACK 截图（单按返回会延迟约 0.3 秒）；关闭后 BACK 直接透传给游戏/宿主（适合 DroidDeck 等自带双击 BACK 的场景）；需开启无障碍服务",
                ))
                add(SettingRow(
                    "remote_wake", "远程唤醒", "前往 Moonlight 主机管理", "remote_wake",
                    hint = "远程唤醒地址与密钥在 Moonlight 主机管理里设置",
                ))
                add(SettingRow("pad_test", "通用手柄测试", "打开测试页", "pad_test", section = "设备"))
                add(SettingRow("default_home", "设为默认桌面（主屏幕应用）", null, "default_home"))
                add(SettingRow("home", "回到桌面", null, "home"))
            },
            "增强功能、快捷入口、手柄与桌面",
        )
    )

    // 6. 关于与帮助
    add(
        SettingsGroup(
            "manual", "关于与帮助",
            buildList {
                add(SettingRow("manual_open", "使用说明书", "查看", "manual_open", section = "帮助与关于"))
                add(SettingRow("version", "当前版本", versionLabel, "version", hint = "当前安装的版本号", info = true))
                add(SettingRow("about", "关于与接口信息", null, "about"))
                add(SettingRow(
                    "diag", "设备诊断", "查看 / 上传", "diag",
                    hint = "采集掌机 + DroidHand 数据（硬件、输入设备、配置、自检、行为日志），一键上传云端并回传 NAS 诊断目录",
                    section = "适配诊断",
                ))
                add(SettingRow(
                    "diag_log", "诊断日志", if (s.diagEnabled) "开" else "关", "diag_log",
                    isSwitch = true,
                    hint = "本地滚动记录按键/手势元数据（不含文字/画面）；关闭后不再记录新的行为日志",
                ))
                add(SettingRow("export_cfg", "导出配置", "全部设置与文件", "export_cfg", hint = "换机时拷走这个 zip", section = "备份与恢复"))
                add(SettingRow("import_cfg", "导入配置", "从备份文件恢复", "import_cfg", hint = "导入后重启生效"))
            },
            "使用说明、版本、接口与配置备份",
        )
    )
}

@Composable
fun SettingsScreen(
    groups: List<SettingsGroup>,
    groupIndex: Int,
    rowIndex: Int,
    level: Int,
    onPick: (SettingRow) -> Unit,
    onCategory: (Int) -> Unit,
    onBackToGroups: () -> Unit,
    onBack: () -> Unit = {},
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScroll: (Int, Int) -> Unit = { _, _ -> },
) {
    val group = groups.getOrNull(groupIndex)
    val rows = group?.rows.orEmpty()
    val selected = rowIndex
    val c = LocalDroidHand.current
    val state = rememberLazyListState(
        initialFirstVisibleItemIndex = initialScrollIndex.coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = initialScrollOffset.coerceAtLeast(0),
    )
    LaunchedEffect(state) {
        androidx.compose.runtime.snapshotFlow {
            state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
        }.collect { (i, o) -> onScroll(i, o) }
    }
    val rule = dhRule(c)
    val pageBg = dhPageBg(c)
    // 选中卡片描边：统一使用全局焦点扫光渐变（蓝 → 紫），与其它弹层/列表焦点一致。
    val cardEdge = remember { Brush.linearGradient(colors = activeFocusSweep, start = Offset(0f, 100f * 1.26f), end = Offset(1052f, 20f)) }
    // 底部提示条固定 112 高（线 1 + 内容 111），字号 32sp 在 1080 屏上约合墨迹 30。
    val hints = if (level == 0) {
        listOf(
            HintAction("▲▼", "选分类"),
            HintAction("B", "返回", onClick = onBack),
            HintAction(
                "A", "进入",
                onClick = { if (group != null) onCategory(groupIndex) },
                enabled = group != null,
            ),
        )
    } else {
        listOf(
            HintAction("▲▼", "选项"),
            HintAction("◀", "返回分类", onClick = onBackToGroups),
            HintAction("B", "返回上一级", onClick = onBackToGroups),
            HintAction(
                "A", "修改",
                onClick = { rows.getOrNull(selected)?.let(onPick) },
                enabled = rows.isNotEmpty(),
            ),
        )
    }

    val density = LocalDensity.current
    // 右侧行高不统一（普通 / 带说明 / 带分区标题），用每行估算高度辅助屏外跳转。
    // 带说明行的两行小字是 32sp 行高，字体缩放拉大时行高要同步长高，否则说明会被裁掉。
    val rowHeightsPx = remember(rows, density) {
        rows.map { r ->
            val h = rowHeight(r, density.fontScale) + if (r.section != null) SECTION_H else 0.dp
            with(density) { h.roundToPx() }
        }
    }
    var shownGroup by remember { mutableStateOf(groupIndex) }
    // 选中项逻辑：高亮先在当前屏幕内上下移动，只有行（部分）超出可视区才滚动列表补差值；
    // 切换分类时回到顶部。
    LaunchedEffect(groupIndex, selected, rows.size) {
        if (rows.isEmpty()) return@LaunchedEffect
        val target = selected.coerceIn(0, rows.lastIndex)
        if (shownGroup != groupIndex) {
            shownGroup = groupIndex
            state.scrollToItem(0)
        } else {
            revealSelectedRow(state, target) { rowHeightsPx.getOrElse(it) { 0 } }
        }
    }

    Column(Modifier.fillMaxSize().background(pageBg)) {
        // 页眉：高 127，图标 x123..170 / y51..98，标题左缘 x187、墨迹高 37 ≈ 40sp 粗体。
        Box(Modifier.fillMaxWidth().height(HEADER_H)) {
            Row(
                // 40sp 粗体在 100% 刚好占 47dp；放大字体时让行高自然长高，不裁标题。
                Modifier.padding(start = 123.dp, top = 51.dp).heightIn(min = 47.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Glyph(Glyph.GEAR, c.text, 47.dp)
                Spacer(Modifier.width(17.dp))
                Text("系统设置", color = c.text, fontSize = DType.display, fontWeight = FontWeight.Bold)
            }
            if (level == 1) {
                // 触摸入口：手柄按 B 回分类，这里给触摸用户一个等价按钮。
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 72.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surface)
                        .border(2.dp, c.ring, RoundedCornerShape(10.dp))
                        .clickable { onBackToGroups() }
                        .padding(horizontal = 24.dp, vertical = 8.dp)
                ) {
                    Text("‹ 返回分类", color = c.text, fontSize = DType.body)
                }
            }
        }
        // 页眉横线 y=127，x 72..1847
        Box(Modifier.fillMaxWidth().padding(horizontal = 72.dp).height(PAGE_RULE_H).background(rule))

        Row(Modifier.weight(1f)) {
            // 左栏：宽 639，分类文字左缘 x201、行距 122；选中 = 蓝竖条 6×88 + 蓝字（无白底板）。
            LazyColumn(
                modifier = Modifier.width(NAV_W).fillMaxSize(),
                contentPadding = PaddingValues(top = 46.dp, bottom = 8.dp),
            ) {
                items(groups.size) { i ->
                    val g = groups[i]
                    val on = i == groupIndex
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(NAV_ROW_H)
                            .drawBehind {
                                // 分组分隔线 x168..639（我们的分类没有分组概念，逐行画等价于每组一行）
                                val y = size.height - 0.5f
                                drawLine(rule, Offset(168.dp.toPx(), y), Offset(size.width, y), 1.dp.toPx())
                            }
                            .clickable { onCategory(i) },
                    ) {
                        Row(
                            Modifier.fillMaxWidth().height(NAV_ROW_H).padding(start = NAV_BAR_X),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (on) {
                                Box(
                                    Modifier.width(NAV_BAR_W).height(NAV_BAR_H)
                                        .clip(RoundedCornerShape(3.dp)).background(c.name)
                                )
                                Spacer(Modifier.width(NAV_TEXT_X - NAV_BAR_X - NAV_BAR_W))
                            } else {
                                Spacer(Modifier.width(NAV_TEXT_X - NAV_BAR_X))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    g.title,
                                    color = if (on) c.name else c.text,
                                    fontSize = 31.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (g.subtitle.isNotBlank()) {
                                    Text(
                                        g.subtitle,
                                        color = if (on) c.name.copy(alpha = 0.78f) else c.sub,
                                        fontSize = 19.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 左右分栏的竖线 x=639
            Box(Modifier.width(1.dp).fillMaxSize().background(rule))

            // 右栏：行块宽 1052（x690..1741），文字左缘 729、值/开关右缘 ≈1703，行间线 x704..1727。
            LazyColumn(
                state = state,
                modifier = Modifier.weight(1f).fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 50.dp,   // 右栏起点 x640 + 50 = 行块左缘 x690
                    end = 178.dp,    // 行块右缘 x1742，到屏右 1920 留白
                    top = 65.dp,     // 首行文字格顶部 ≈y193（内容区起点 y128 + 65）
                    bottom = 40.dp,
                )
            ) {
                items(rows.size) { i ->
                    val raw = rows[i]
                    // Lossless.dll 状态实时读取，导入后立即刷新（不依赖设置分组缓存）。
                    val r = if (raw.action == "frame_gen_dll") {
                        raw.copy(value = FrameGenManager.losslessStatusLabel())
                    } else raw
                    val isSel = i == rowIndex && level == 1
                    val rowH = rowHeight(r, density.fontScale)
                    Column(Modifier.fillMaxWidth()) {
                        if (r.section != null) {
                            // 分区标题：左侧 6×30 黑竖条 + 28sp 标题
                            Row(
                                Modifier.fillMaxWidth().padding(start = 14.dp, top = 8.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.width(6.dp).height(30.dp).background(c.text))
                                Spacer(Modifier.width(14.dp))
                                Text(r.section, color = c.text, fontSize = DType.titleSm, fontWeight = FontWeight.Medium)
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .then(if (r.hint == null) Modifier.height(rowH) else Modifier.heightIn(min = rowH))
                                .drawBehind {
                                    // 先画行线（选中行会被卡片盖住），再画选中卡片：
                                    // 卡片包住整行（含说明），上下各留 3 压住相邻行线；
                                    // 渐变描边 5dp + 内白底，圆角 13。
                                    val y = size.height - 0.5f
                                    drawLine(
                                        rule,
                                        Offset(14.dp.toPx(), y),
                                        Offset(14.dp.toPx() + 1024.dp.toPx(), y),
                                        1.dp.toPx()
                                    )
                                    if (isSel) {
                                        val w = size.width
                                        val inset = CARD_INSET.toPx()
                                        val h = size.height - inset * 2
                                        drawRoundRect(
                                            brush = cardEdge,
                                            topLeft = Offset(0f, inset),
                                            size = Size(w, h),
                                            cornerRadius = CornerRadius(CARD_RADIUS.toPx())
                                        )
                                        val b = CARD_BORDER.toPx()
                                        drawRoundRect(
                                            color = c.surface,
                                            topLeft = Offset(b, inset + b),
                                            size = Size(w - 2 * b, h - 2 * b),
                                            cornerRadius = CornerRadius((CARD_RADIUS - CARD_BORDER).value.coerceAtLeast(0f).dp.toPx())
                                        )
                                    }
                                }
                                .clickable { onPick(r) }
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(if (r.hint != null) ROW_MAIN_H_HINT else ROW_H)
                                        .padding(start = ROW_PAD_START, end = ROW_PAD_END),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        r.label,
                                        color = if (r.danger) danger(c) else c.text,
                                        fontSize = DType.title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(18.dp))
                                    if (r.isSwitch && (r.value == "开" || r.value == "关")) {
                                        // 统一开关 DhSwitch（74×41，33dp 圆钮）。
                                        DhSwitch(on = r.value == "开", width = TOGGLE_W, height = TOGGLE_H)
                                    } else if (r.value != null || !r.info) {
                                        if (r.value != null) {
                                            Text(
                                                r.value,
                                                color = when {
                                                    r.danger -> danger(c)
                                                    r.info -> c.sub
                                                    else -> blue(c)
                                                },
                                                fontSize = if (r.info) 28.sp else 30.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 520.dp),
                                                textAlign = TextAlign.End
                                            )
                                        }
                                        if (!r.info) {
                                            // 可修改 / 可跳转行统一在右侧加一个箭头；只读信息行不画。
                                            Text(
                                                "›",
                                                color = if (r.danger) danger(c) else blue(c),
                                                fontSize = 34.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(start = 8.dp)
                                            )
                                        }
                                    }
                                }
                                if (r.hint != null) {
                                    Text(
                                        r.hint,
                                        color = c.sub,
                                        fontSize = DType.body,
                                        lineHeight = 32.sp,
                                        modifier = Modifier
                                            .padding(start = ROW_PAD_START, end = ROW_PAD_END)
                                            .padding(top = 2.dp, bottom = 12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 底部提示条：顶线 y=968、x72..1847；手柄图标 x80..183（103×43）；右侧提示右缘 x1821。
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 72.dp).height(PAGE_RULE_H).background(rule))
            Box(Modifier.fillMaxWidth().height(FOOTER_H - PAGE_RULE_H)) {
                Box(Modifier.align(Alignment.TopStart).padding(start = 80.dp, top = 29.dp)) {
                    PadChip(c.sub, compact = false)   // 104×44
                }
                Row(
                    Modifier.align(Alignment.TopEnd).padding(end = 99.dp, top = 33.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    hints.forEach { h ->
                        KeyHint(
                            h.button, h.text, compact = false,
                            gap = if (h.button == "A") 0.dp else 48.dp,
                            onClick = h.onClick, enabled = h.enabled,
                            anchorTop = true,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 让选中行刚好进入可视区：已完全可见则不动；只露出一部分/刚好在屏外就滚动最小距离。
 * 这样列表的焦点会先在当前屏幕内走，到边缘后内容才跟随滚动（而不是把选中行钉在顶部）。
 */
private suspend fun revealSelectedRow(
    state: LazyListState,
    target: Int,
    heightPx: (Int) -> Int,
) {
    repeat(3) {
        val info = state.layoutInfo
        val top = info.viewportStartOffset
        val bottom = info.viewportEndOffset
        val vis = info.visibleItemsInfo.firstOrNull { it.index == target }
        if (vis != null) {
            val delta = when {
                vis.offset < top -> vis.offset - top
                vis.offset + vis.size > bottom -> vis.offset + vis.size - bottom
                else -> return
            }
            state.animateScrollBy(delta.toFloat())
            return
        }
        val first = info.visibleItemsInfo.firstOrNull()
        val last = info.visibleItemsInfo.lastOrNull()
        if (first == null || last == null) {
            state.scrollToItem(target)
            return
        }
        val h = heightPx(target).coerceAtLeast(1)
        val delta = when {
            target > last.index -> (last.offset + last.size - bottom).coerceAtLeast(0) + h
            target < first.index -> first.offset - top - h
            else -> return
        }
        state.animateScrollBy(delta.toFloat())
    }
    // 从测试页等页面返回时选中行可能离原位置很远，3 次小步估算不足以追上，直接滚到该行。
    state.animateScrollToItem(target)
}
