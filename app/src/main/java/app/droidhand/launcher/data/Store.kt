package app.droidhand.launcher.data

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * 「正在游玩」的一条记录（P4-1）：哪个游戏交出去了、宿主可能在哪些包里、什么时候交的。
 *
 * 和 [Settings.playtime] 的游戏时长统计是两件事：那条记录回到前端就结算并消费掉，
 * 这条只由存活检测（[Liveness]）或手动「清除后台」清掉——主页徽标靠它。
 */
data class Running(val key: String, val pkgs: List<String>, val at: Long, val label: String = "")

/** 无操作自动熄屏档位（秒，0 = 关闭）：15 秒 / 30 秒 / 1 分钟 / 2 分钟 / 5 分钟 / 10 分钟。 */
val SLEEP_TIMER_STEPS = intArrayOf(15, 30, 60, 120, 300, 600)

/** 主题模式：浅色 / 深色 / 跟随系统（跟随系统按设备夜间模式实时解析）。 */
object ThemeMode {
    const val LIGHT = 0
    const val DARK = 1
    const val SYSTEM = 2

    fun label(mode: Int): String = when (mode) {
        DARK -> "深色"
        SYSTEM -> "跟随系统"
        else -> "浅色"
    }

    fun next(mode: Int): Int = when (mode) {
        LIGHT -> DARK
        DARK -> SYSTEM
        else -> LIGHT
    }
}

/** 设备当前是否处于深色模式（系统 uiMode）。 */
fun isSystemDark(ctx: Context): Boolean =
    (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

/** 按主题模式解析实际深浅色（非 Compose 自绘/悬浮层用；读当前系统配置）。 */
fun Settings.effectiveDark(ctx: Context): Boolean = when (themeMode) {
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> isSystemDark(ctx)
    else -> false
}

/** 按主题模式解析实际深浅色（Compose 用；systemDark 来自 isSystemInDarkTheme()，随系统切换重组）。 */
fun Settings.effectiveDark(systemDark: Boolean): Boolean = when (themeMode) {
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> systemDark
    else -> false
}

data class Settings(
    /** 个人资料：昵称与头像（单资料，不再有多用户切换）。 */
    val userName: String = "玩家",
    val userAvatar: String? = null,
    val roots: List<String> = emptyList(),
    /**
     * End the host's processes when the user comes back to HOME from a game.
     * 默认关：回前端只是去开别的应用，不等于不玩了；要不要回收内存由用户自己决定
     * （设置 →「回到前端时结束宿主」）。开着它时「正在游玩」徽标只闪一下就消失。
     */
    val autoKillHost: Boolean = false,
    /**
     * Root 增强开关：开启且获得 su 授权时启用休眠/电源、Wi-Fi 直控、性能风扇、HUD、Moonlight 主机读取等；
     * 关闭后完全不调用 su，自动使用基础功能。
     */
    val rootEnhance: Boolean = true,
    val covers: Map<String, String> = emptyMap(),
    val hostOverride: Map<String, String> = emptyMap(),
    /** 每宿主的启动参数串（--es/--ez/--ei/--el/--eb 写法），keyed by 宿主 id。 */
    val hostArgs: Map<String, String> = emptyMap(),
    /** 每游戏的启动参数串，keyed by ROM path；非空时压过该游戏的宿主级参数。 */
    val gameArgs: Map<String, String> = emptyMap(),
    /** Manual 我的游戏 / 安卓软件 bucket, keyed by ROM path or "app:<package>". */
    val kindOverride: Map<String, String> = emptyMap(),
    /** A name the user typed in 软件信息, keyed by ROM path. Blank means "use the scanned name". */
    val gameNames: Map<String, String> = emptyMap(),
    /** Introductions scraped from the web, keyed by ROM path so they survive a restart. */
    val descriptions: Map<String, String> = emptyMap(),
    /** Android apps the user added to the home row (加入主页), in the order they were added. */
    val homePins: List<String> = emptyList(),
    /** Games the user removed from the home row; every scanned game shows unless it is here. */
    val homeHidden: List<String> = emptyList(),
    /** 被批量「移出资料库」的项目 key（不删原文件，可在资料库恢复）。 */
    val libHidden: List<String> = emptyList(),
    /** 主页手动顺序：列在里面的 key 按列表顺序排在前面，其余仍按最近游玩排。 */
    val homeOrder: List<String> = emptyList(),
    /** 资料库排序：0 名称 / 1 最近游玩 / 2 游玩时长 / 3 宿主（全局偏好，不随用户切换）。 */
    val libSort: Int = 0,
    val lastPlayed: Map<String, Long> = emptyMap(),
    /** Milliseconds actually spent in each game, added up across sessions. */
    val playtime: Map<String, Long> = emptyMap(),
    /** 实际深浅色兼容字段（旧逻辑读取）；主题解析以 themeMode 为准。 */
    val dark: Boolean = false,
    /** 主题模式：0 浅色 / 1 深色 / 2 跟随系统（见 [ThemeMode]）。 */
    val themeMode: Int = ThemeMode.LIGHT,
    /** AMOLED 纯黑：深色主题下把页面背景设为 #000000，卡片/药丸保留极暗层次。 */
    val pureBlack: Boolean = false,
    /** 整体界面缩放（0.85..1.15），影响所有 dp 尺寸。 */
    val uiScale: Float = 1f,
    /** 字体缩放（0.85..1.15），只影响文字大小。 */
    val fontScale: Float = 1f,
    /** Dock 玻璃效果（主页底部 Dock 药丸）：开 = 液态玻璃，关 = 原来的实色。 */
    val glassOn: Boolean = true,
    /** 首次启动向导是否已经看过（只在第一次启动时弹一遍）。 */
    val firstRunSeen: Boolean = false,
    /** 锁屏中间那颗齿轮：显示 / 隐藏。 */
    val lockGear: Boolean = true,
    /** 亮屏（熄屏后再点亮）时是否弹出锁屏；关掉后不再自动锁屏。 */
    val lockOnWake: Boolean = true,
    /** 双击 BACK 全局截图（无障碍服务/启动器前台）：关闭后 BACK 直接透传给游戏/宿主。 */
    val backShot: Boolean = true,
    /** 快捷按键绑定：槽位名（ShortcutSlots.*）→ 动作 id（ShortcutActions）；默认全部未绑定。 */
    val shortcutBindings: Map<String, String> = emptyMap(),
    /** 自定义组合键 1 / 2 录制的键码（空 = 未设置）。 */
    val comboKeys1: List<Int> = emptyList(),
    val comboKeys2: List<Int> = emptyList(),
    /** 旧版预设组合键（保留字段兼容，不再用于默认行为）。 */
    val quickComboKeys: List<Int> = emptyList(),
    /** 旧版预设组合键（保留字段兼容，不再用于默认行为）。 */
    val steamComboKeys: List<Int> = emptyList(),
    /** 主题壁纸（仅主页，浅色/深色共用）：0 无 / 1 内置原创 / 2 相册自选。 */
    val wallpaperKind: Int = 0,
    val wallpaperId: String? = null,
    val wallpaperPath: String? = null,
    /**
     * 浅色 / 深色主题单独壁纸：-1 沿用上面的主题壁纸，0 无 / 1 内置 / 2 相册自选。
     * 对应 Id / Path 仅在 Kind 为 1 / 2 时有意义。
     */
    val wallpaperLightKind: Int = -1,
    val wallpaperLightId: String? = null,
    val wallpaperLightPath: String? = null,
    val wallpaperDarkKind: Int = -1,
    val wallpaperDarkId: String? = null,
    val wallpaperDarkPath: String? = null,
    /** 壁纸蒙版透明度（0–100，按百分比）：浅色用白色柔化，深色用暗色渐变遮罩。 */
    val wallpaperMaskLight: Int = 50,
    val wallpaperMaskDark: Int = 38,

    // ===== 主题中心（0.7.2 主题自定义）=====
    /** 壁纸填充：0 铺满裁切 / 1 适应；模糊 0–30；亮度 40–120%；裁切位置 0–100。 */
    val wallpaperFit: Int = 0,
    val wallpaperBlur: Int = 0,
    val wallpaperBright: Int = 100,
    val wallpaperCropX: Int = 50,
    val wallpaperCropY: Int = 50,
    /** 壁纸显示范围：0 仅主页 / 1 全局；纯黑时是否仍显示壁纸。 */
    val wallpaperScope: Int = 0,
    val pureBlackWallpaper: Boolean = false,
    /** 壁纸轮播与视差。 */
    val wallpaperCarousel: Boolean = false,
    val wallpaperCarouselInterval: Int = 0,
    val wallpaperCarouselSource: Int = 0,
    val wallpaperParallax: Boolean = false,
    val wallpaperParallaxStrength: Int = 3,
    /** 蒙版颜色 / 深色均匀模式 / 渐变强度。 */
    val wallpaperMaskLightColor: Int = -1,
    val wallpaperMaskDarkColor: Int = 0,
    val wallpaperMaskDarkUniform: Boolean = false,
    val wallpaperMaskGradient: Int = 70,
    /** 主题色（ARGB，0 = 默认蓝）与渐变终点（0 = 自动派生）。 */
    val accentColor: Int = 0,
    val accentColorEnd: Int = 0,
    /** 高级颜色：浅色 / 深色 / 纯黑三套的背景 / 卡片 / 文字（0 = 默认）。 */
    val lightBgColor: Int = 0,
    val lightSurfaceColor: Int = 0,
    val lightTextColor: Int = 0,
    val darkBgColor: Int = 0,
    val darkSurfaceColor: Int = 0,
    val darkTextColor: Int = 0,
    val pureBgColor: Int = 0,
    val pureSurfaceColor: Int = 0,
    val pureTextColor: Int = 0,
    /** Dock：背景模式 0 液态玻璃 / 1 实色 / 2 透明；背景色 0 跟随表面；透明度/玻璃浓度/缩放。 */
    val dockStyle: Int = 0,
    val dockBgColor: Int = 0,
    val dockAlpha: Int = 92,
    val dockBlur: Int = 14,
    val dockScale: Int = 100,
    /** Dock 图标配色：0 跟随主题 / 1 经典彩色 / 2 逐键自定义（7 色，0 = 默认）。 */
    val dockIconScheme: Int = 0,
    val dockIconColors: List<Int> = emptyList(),
    val dockLabels: Boolean = false,
    /** 音量 HUD：是否接管；位置 0 顶 / 1 中 / 2 底；缩放/背景色/透明度/强调色/显示项/隐藏秒数/形状/刻度/动效。 */
    val volHudEnabled: Boolean = true,
    val volHudPos: Int = 0,
    val volHudScale: Int = 100,
    val volHudBgColor: Int = 0,
    val volHudAlpha: Int = 95,
    val volHudAccentColor: Int = 0,
    val volHudPct: Boolean = true,
    val volHudIcon: Boolean = true,
    val volHudHideSec: Int = 2,
    val volHudShape: Int = 0,
    val volHudTicks: Boolean = false,
    val volHudAnim: Int = 0,
    /** 锁屏：背景 0 跟随壁纸 / 1 纯色 / 2 主题底色 / 3 自定义图；图标 0 太阳 / 1 月亮 / 2 手柄 / 3 无；圆点色 0 主题色。 */
    val lockBgMode: Int = 0,
    val lockBgPath: String? = null,
    val lockIcon: Int = 0,
    val lockDotColor: Int = 0,
    val lockFadeMs: Int = 500,
    val lockClock: Boolean = false,
    val lockDate: Boolean = false,
    /** 启动遮罩：背景 0 封面模糊 / 1 深色玻璃 / 2 跟随主题 / 3 纯色；圆角 / 显示项 / 模糊强度。 */
    val launchBgMode: Int = 0,
    val launchRadius: Int = 24,
    val launchName: Boolean = true,
    val launchHost: Boolean = true,
    val launchCancel: Boolean = true,
    val launchRing: Boolean = true,
    val launchBlur: Int = 10,
    /** 全局材质与动效：玻璃浓度 / 卡片不透明度 / 圆角尺度 / 动效模式 / 焦点扫光 / 扫光速度 / 页面过渡。 */
    val glassStrength: Int = 62,
    val cardOpacity: Int = 90,
    val uiRadius: Int = 22,
    val motionMode: Int = 0,
    val focusStyle: Int = 0,
    val focusSpeed: Int = 18,
    val pageTransition: Int = 0,
    /** 胶囊提示与全局面板：位置 / 时长 / 图标 / 透明度；面板玻璃 / 宽度 / 侧 / 图标。 */
    val capsulePos: Int = 1,
    val capsuleDurationMs: Int = 2500,
    val capsuleIcon: Boolean = true,
    val capsuleAlpha: Int = 92,
    val quickGlass: Int = 75,
    val quickWidth: Int = 0,
    val quickSide: Int = 0,
    val quickIcons: Boolean = true,
    /** 磁贴与图标：焦点环样式 / 粗细 / 圆角 / 徽标样式 / 图标线宽与圆角 / 符号字体。 */
    val tileRingStyle: Int = 0,
    val tileRingWidth: Int = 6,
    val tileRadius: Int = 18,
    val runningBadgeStyle: Int = 0,
    val glyphWidth: Int = 32,
    val glyphRound: Int = 0,
    val symbolFontPath: String? = null,
    /** 状态栏与提示栏：时间格式 / 显示项 / HintBar 显示与透明度 / 性能 HUD 是否跟随主题。 */
    val statusTimeFormat: Int = 0,
    val statusClock: Boolean = true,
    val statusBt: Boolean = true,
    val statusWifi: Boolean = true,
    val statusBattery: Boolean = true,
    val statusPct: Boolean = true,
    val hintShow: Boolean = true,
    val hintCtrl: Boolean = true,
    val hintIconOnly: Boolean = false,
    val hintAlpha: Int = 100,
    val perfHudFollowTheme: Boolean = false,
    /** 主题方案：保存的自定义方案 JSON、当前方案 id、自动切换规则（0 关 / 1 跟随系统 / 2 日出日落）。 */
    val themePresetsJson: String = "",
    val activePresetId: String = "",
    val presetAutoMode: Int = 0,

    /** 锁屏解锁需要按同一按键 / 点击空白处的次数（2–5）。 */
    val unlockTaps: Int = 3,
    /** 无操作多少秒后直接熄屏（默认 5 分钟；档位见 SLEEP_TIMER_STEPS：15 秒 ~ 10 分钟）。 */
    val sleepTimerSec: Int = 300,
    /** 相册每行显示列数（3-6，默认 5）。 */
    val albumCols: Int = 5,
    /** 相册左侧选项栏是否收起（默认收起，网格保持居中）。 */
    val albumRailCollapsed: Boolean = true,
    /** 快速设置行顺序（QuickRowConfig id 列表；默认见 QuickRowConfig.DEFAULT_ORDER）。 */
    val quickRowOrder: List<Int> = QuickRowConfig.DEFAULT_ORDER,
    /** 快速设置隐藏行 id 列表。 */
    val quickRowHidden: List<Int> = QuickRowConfig.DEFAULT_HIDDEN,
    /** 相册里被隐藏的文件夹 key 列表（VOLUME_NAME|RELATIVE_PATH）。 */
    val albumHiddenFolders: List<String> = emptyList(),
    /** 内置文件选择器上次停留的目录（记忆最近目录）。 */
    val recentDir: String? = null,
    /** 主界面动效：true = 滑动/放大/环淡入/按下回弹，false = 改动前的瞬跳无放大。 */
    val homeFx: Boolean = true,
    /** A .ttf/.otf the user picked: the whole UI is drawn with it instead of the system font. */
    val fontPath: String? = null,
    /** 音效：move/confirm/back 可换成用户自己的音频，其余两个槽位固定内置。 */
    val sfxMove: String? = null,
    val sfxConfirm: String? = null,
    val sfxBack: String? = null,
    val sfxOn: Boolean = true,
    /** 内置音效方案：clear = 清透（默认），default = 柔和，retro = 复古，minimal = 极简，electronic = 电子（原创合成音，非任何主机原版音频）。 */
    val sfxPack: String = SFX_PACK_INITIAL,
    /** 远程唤醒接口地址（HTTPS，可走 frp 到 NAS）；留空只走本机 WoL。 */
    val remoteWakeUrl: String = "",
    /** 远程唤醒请求携带的 token（X-DroidHand-Wake-Token）。 */
    val remoteWakeToken: String = "",
    /** 联网获取封面：扫描/刷新后自动补封面缓存；关掉后不自动联网下载（仍可手动选本地封面图片）。 */
    val netCover: Boolean = true,
    /** 联网获取游戏简介：打开游戏信息时自动查简介；关掉后不自动联网（手动获取仍可用）。 */
    val netIntro: Boolean = true,
    /** 自更新清单地址（update.json 的完整 https 地址）；留空 = 未配置，不检查更新。 */
    val updateUrl: String = "",
    /** 封面源基址（以 / 结尾的 https 地址；按 <基址><titleId>.jpg 取封面）；留空 = 不联网下标题封面。 */
    val coverBase: String = "",
    /** 商店清单地址（store.json 的完整地址；https，局域网 NAS 可用 http://IP:端口）；留空 = 未配置。 */
    val storeUrl: String = "",
    /** 性能监控悬浮 HUD：快速设置里的开关。 */
    val perfHud: Boolean = false,
    /** HUD 左上角坐标（px）；-1 表示还没手动拖过（默认顶部居中）。 */
    val perfHudX: Int = -1,
    val perfHudY: Int = -1,
    /** HUD 吸附状态：0 横条，1 贴左边竖条，2 贴右边竖条。 */
    val perfHudSide: Int = 0,
    /** HUD 背景透明度百分比（0–80，默认 55）。 */
    val perfHudAlpha: Int = HudConfig.ALPHA_DEFAULT,
    /** HUD 显示栏位位掩码（bit0 FPS … bit6 功耗，默认全选）。 */
    val perfHudItems: Int = HudConfig.ITEMS_ALL,
    /** HUD 布局：0 自动吸附，1 固定横条，2 固定竖条。 */
    val perfHudLayout: Int = HudConfig.LAYOUT_AUTO,
    /** 前端插帧（Peanuts 进程内 Vulkan hook + Hexagon NPU）：0 关 / 1 补帧到 60 / 2 2x。 */
    val frameGenMode: Int = 0,
    /** 按游戏覆盖的前端插帧模式（"0"/"1"/"2"），keyed by ROM path；缺省跟随全局。 */
    val frameGenModeByGame: Map<String, String> = emptyMap(),
    /** 插帧适配画面全局预设：0 预设（默认）/ 1 720p 游戏 / 2 900p 游戏 / 3 1080p 游戏。 */
    val frameGenPreset: Int = 0,
    /** 按游戏覆盖的插帧适配画面预设，keyed by ROM path；缺省跟随全局。 */
    val frameGenPresetByGame: Map<String, String> = emptyMap(),
    /** 插帧引擎：0 = LSFG 3.1（NPU + GPU）/ 1 = LSFG 4.0（GPU）。 */
    val frameGenEngine: Int = 0,
    /** 按游戏覆盖的插帧引擎（"0"/"1"），keyed by ROM path；缺省跟随全局。 */
    val frameGenEngineByGame: Map<String, String> = emptyMap(),
    /** 诊断日志：本地滚动记录按键/手势元数据（不含文字/画面）；关闭后不再记录。 */
    val diagEnabled: Boolean = true,
    /** 最近一次诊断包上传成功返回的编号（云端 /diag/upload 生成）。 */
    val diagLastId: String = "",
) {
    val nickname: String get() = userName.ifBlank { "玩家" }

    val avatar: String? get() = userAvatar

    fun hostOf(entry: GameEntry): Host =
        hostOverride[entry.key]?.let { Host.ofOrNull(it) } ?: entry.host

    /** The user's renamed title wins over whatever the file name (or the dump) said. */
    fun displayName(entry: GameEntry): String = gameNames[entry.key]?.takeIf { it.isNotBlank() } ?: entry.name

    fun shortcutAction(slot: String): Int =
        shortcutBindings[slot]?.trim()?.toIntOrNull() ?: ShortcutActions.NONE
}

/**
 * 1.0.292：按游戏（标题 ID）合并游玩记录。
 * 游玩记录历史上按文件路径存；游戏移动过目录或换过文件名后旧路径的记录还在，直接计数会重复。
 * 规则：key 完全相同，或 key 含该游戏的标题 ID（如旧路径、tid:<TID>）都算同一款，时长相加、上次取最新。
 */
fun Settings.statsFor(g: GameEntry): Pair<Long, Long?> {
    val tid = g.titleId?.uppercase()
    val bn = normBase(g.path)
    fun match(k: String): Boolean {
        if (k == g.key) return true
        if (tid != null && (k.equals("tid:$tid", true) || k.uppercase().contains(tid))) return true
        if (tid != null) {
            val otherTid = Regex("[0-9a-fA-F]{16}").find(k)?.value?.uppercase()
            if (otherTid != null && otherTid != tid) return false
        }
        return bn.isNotEmpty() && normBase(k) == bn
    }
    var total = 0L
    var last: Long? = null
    for ((k, v) in playtime) {
        if (match(k)) total += v
    }
    for ((k, v) in lastPlayed) {
        if (match(k)) {
            if (last == null || v > last) last = v
        }
    }
    return total to last
}

/** 路径/文件名归一：去扩展名、去 [标题ID][版本] 这类方括号标签、去 (1) 副本后缀、只留字母数字小写。 */
private fun normBase(pathOrKey: String): String {
    var n = pathOrKey.substringAfterLast('/').substringBeforeLast('.')
    n = n.replace(Regex("\\[[^\\]]*]"), " ")
    n = n.replace(Regex("\\s*\\(\\d+\\)\\s*$"), " ")
    return n.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
}

/**
 * 1.0.293：游戏文件换了路径后，把按旧路径保存的记录迁到当前路径 key。
 * 识别规则同 statsFor：旧 key 等于 `tid:<TID>` 或包含当前游戏标题 ID → 算同一款。
 * 处理：covers / gameNames / descriptions / hostOverride / gameArgs / kindOverride 迁移（当前 key 已有值则保留当前值）；
 * playtime 相加、lastPlayed 取较新；homeHidden / libHidden / homeOrder 换成新 key 并去重。
 */
fun Settings.rekeyByTitleIds(games: List<GameEntry>): Settings {
    if (games.isEmpty()) return this
    val keyByTid = LinkedHashMap<String, String>()
    for (g in games) {
        val tid = g.titleId?.uppercase() ?: continue
        keyByTid.putIfAbsent(tid, g.key)
    }
    if (keyByTid.isEmpty()) return this
    val currentKeys = games.map { it.key }.toSet()
    val keyByBase = HashMap<String, String?>()
    for (g in games) {
        val bn = normBase(g.path)
        if (bn.isEmpty()) continue
        if (!keyByBase.containsKey(bn)) {
            keyByBase[bn] = g.key
        } else if (keyByBase[bn] != g.key) {
            keyByBase[bn] = null  // 同名歧义不自动迁移（后续同名也保持 null）
        }
    }
    val cache = HashMap<String, String?>()
    fun target(old: String): String? {
        if (old in cache) return cache[old]
        val r = if (old in currentKeys) null else {
            val up = old.uppercase()
            val tid = keyByTid.keys.firstOrNull { up.contains(it) }
            if (tid != null) {
                keyByTid[tid]?.takeIf { it != old }
            } else {
                keyByBase[normBase(old)]?.takeIf { it != old }
            }
        }
        cache[old] = r
        return r
    }
    fun <V> Map<String, V>.remap(merge: (V, V) -> V): Map<String, V> {
        val out = LinkedHashMap<String, V>()
        var changed = false
        // 先放入“当前 key”的值，再迁移旧 key 合并进来，避免迭代顺序导致旧值覆盖当前值。
        for ((k, v) in this) {
            if (target(k) == null) out[k] = v
        }
        for ((k, v) in this) {
            val t = target(k) ?: continue
            changed = true
            val cur = out[t]
            out[t] = if (cur == null) v else merge(cur, v)
        }
        return if (changed) out else this
    }
    fun List<String>.remapKeys(): List<String> {
        var changed = false
        val out = ArrayList<String>(size)
        val seen = HashSet<String>()
        for (k in this) {
            val t = target(k) ?: k
            if (t != k) changed = true
            if (seen.add(t)) out.add(t)
        }
        return if (changed) out else this
    }
    val newCovers = covers.remap { a, _ -> a }
    val newNames = gameNames.remap { a, _ -> a }
    val newDescs = descriptions.remap { a, _ -> a }
    val newHostOverride = hostOverride.remap { a, _ -> a }
    val newGameArgs = gameArgs.remap { a, _ -> a }
    val newKind = kindOverride.remap { a, _ -> a }
    val newFrameGenPreset = frameGenPresetByGame.remap { a, _ -> a }
    val newFrameGenMode = frameGenModeByGame.remap { a, _ -> a }
    val newFrameGenEngine = frameGenEngineByGame.remap { a, _ -> a }
    val newPlaytime = playtime.remap { a, b -> a + b }
    val newLast = lastPlayed.remap { a, b -> maxOf(a, b) }
    val newHomeHidden = homeHidden.remapKeys()
    val newLibHidden = libHidden.remapKeys()
    val newOrder = homeOrder.remapKeys()
    if (newCovers === covers && newNames === gameNames && newDescs === descriptions &&
        newHostOverride === hostOverride && newGameArgs === gameArgs && newKind === kindOverride &&
        newFrameGenPreset === frameGenPresetByGame && newFrameGenMode === frameGenModeByGame &&
        newFrameGenEngine === frameGenEngineByGame &&
        newPlaytime === playtime && newLast === lastPlayed && newHomeHidden === homeHidden &&
        newLibHidden === libHidden && newOrder === homeOrder
    ) return this
    return copy(
        covers = newCovers,
        gameNames = newNames,
        descriptions = newDescs,
        hostOverride = newHostOverride,
        gameArgs = newGameArgs,
        kindOverride = newKind,
        frameGenPresetByGame = newFrameGenPreset,
        frameGenModeByGame = newFrameGenMode,
        frameGenEngineByGame = newFrameGenEngine,
        playtime = newPlaytime,
        lastPlayed = newLast,
        homeHidden = newHomeHidden,
        libHidden = newLibHidden,
        homeOrder = newOrder,
    )
}

/**
 * Everything the launcher remembers, in one SharedPreferences file. Small enough that a
 * plain synchronous store beats a DataStore: the UI reads a StateFlow and never waits.
 */
object Store {
    private const val NAME = "droidhand"
    private lateinit var sp: android.content.SharedPreferences
    private lateinit var base: File

    val state = MutableStateFlow(Settings())

    /**
     * 「正在游玩」的记录，给主页徽标用（P4-1）。它不参与结算，所以和 [state] 分开：
     * 回到前端时 [state] 里的会话记录已经被消费掉了，这条还留着。
     */
    val running = MutableStateFlow<Running?>(null)

    /** 运行记录超过这个时长就不可信了（时钟跳变 / 设备放了一天），直接丢掉。 */
    private const val RUN_MAX_AGE = 6L * 3600 * 1000

    /** 全局快速设置面板等可能在 MainActivity 之前起来的入口用：没初始化过才初始化。 */
    fun ensureInit(ctx: Context) {
        if (!::sp.isInitialized) init(ctx)
    }

    fun init(ctx: Context) {
        base = File(ctx.filesDir, "").also { it.mkdirs() }
        // 1.0.286：前端自己维护的共享游戏目录（不再猜宿主默认 ROM 目录）。
        SharedGames.ensure()
        sp = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        // 单个人资料迁移：新键存在就读新键；否则从旧多用户数据里取「当前用户」的昵称/头像。
        val hasNewUser = sp.contains("userName")
        val legacyUser = if (hasNewUser) null else legacyCurrentUser()
        var s = Settings(
            userName = if (hasNewUser) sp.getString("userName", "玩家") ?: "玩家" else legacyUser!!.first,
            userAvatar = if (hasNewUser) migrateOldAvatar(sp.getString("userAvatar", null)) else legacyUser!!.second,
            roots = readList("roots"),
            autoKillHost = sp.getBoolean("autoKillHost", false),
            rootEnhance = sp.getBoolean("rootEnhance", true),
            covers = readMap("covers"),
            hostOverride = readMap("hostOverride"),
            kindOverride = readMap("kindOverride"),
            gameNames = readMap("gameNames"),
            hostArgs = readMap("hostArgs"),
            gameArgs = readMap("gameArgs"),
            descriptions = readMap("intros"),
            homePins = readList("homePins"),
            homeHidden = readList("homeHidden"),
            libHidden = readList("libHidden"),
            homeOrder = readList("homeOrder"),
            libSort = sp.getInt("libSort", 0),
            lastPlayed = readMap("lastPlayed").mapValues { it.value.toLongOrNull() ?: 0L },
            playtime = readMap("playtime").mapValues { it.value.toLongOrNull() ?: 0L },
            dark = sp.getBoolean("dark", false),
            themeMode = (if (sp.contains("themeMode")) {
                sp.getInt("themeMode", ThemeMode.LIGHT)
            } else {
                // 迁移旧设置：没有 themeMode 时按原来的 dark 开关落到浅色 / 深色。
                if (sp.getBoolean("dark", false)) ThemeMode.DARK else ThemeMode.LIGHT
            }).coerceIn(ThemeMode.LIGHT, ThemeMode.SYSTEM),
            pureBlack = sp.getBoolean("pureBlack", false),
            uiScale = sp.getFloat("uiScale", 1f),
            fontScale = sp.getFloat("fontScale", 1f),
            glassOn = sp.getBoolean("glassOn", true),
            shortcutBindings = readMap("shortcutBindings"),
            comboKeys1 = readList("comboKeys1").mapNotNull { it.toIntOrNull() },
            comboKeys2 = readList("comboKeys2").mapNotNull { it.toIntOrNull() },
            quickComboKeys = readList("quickComboKeys").mapNotNull { it.toIntOrNull() },
            steamComboKeys = readList("steamComboKeys").mapNotNull { it.toIntOrNull() },
            firstRunSeen = sp.getBoolean("firstRunSeen", false),
            lockGear = sp.getBoolean("lockGear", true),
            lockOnWake = sp.getBoolean("lockOnWake", true),
            backShot = sp.getBoolean("backShot", true),
            unlockTaps = sp.getInt("unlockTaps", 3).coerceIn(2, 5),
            sleepTimerSec = run {
                val v = if (sp.contains("sleepTimerSec")) {
                    sp.getInt("sleepTimerSec", 300)
                } else {
                    // 迁移旧设置：原来的空闲屏保时间转为自动熄屏时间；老版本「自动熄屏」优先。
                    val oldSleep = sp.getInt("sleepTimerMin", 0)
                    val oldSaver = sp.getInt("idleSaverMin", 5)
                    when {
                        oldSleep > 0 -> oldSleep * 60
                        oldSaver > 0 -> oldSaver * 60
                        else -> 300
                    }
                }
                if (v <= 0) 300 else SLEEP_TIMER_STEPS.minBy { kotlin.math.abs(it - v) }
            },
            albumCols = sp.getInt("albumCols", 5).coerceIn(3, 6),
            albumRailCollapsed = sp.getBoolean("albumRailCollapsed", true),
            albumHiddenFolders = readList("albumHiddenFolders"),
            quickRowOrder = if (sp.contains("quickRowOrder")) {
                QuickRowConfig.normalizeOrder(readList("quickRowOrder").mapNotNull { it.toIntOrNull() })
            } else {
                QuickRowConfig.DEFAULT_ORDER
            },
            quickRowHidden = if (sp.contains("quickRowHidden")) {
                QuickRowConfig.normalizeHidden(readList("quickRowHidden").mapNotNull { it.toIntOrNull() })
            } else {
                QuickRowConfig.DEFAULT_HIDDEN
            },
            recentDir = sp.getString("recentDir", null),
            homeFx = sp.getBoolean("homeFx", true),
            wallpaperKind = sp.getInt("wallpaperKind", 0).coerceIn(0, 2),
            wallpaperId = sp.getString("wallpaperId", null),
            wallpaperPath = sp.getString("wallpaperPath", null),
            wallpaperLightKind = sp.getInt("wallpaperLightKind", -1).coerceIn(-1, 2),
            wallpaperLightId = sp.getString("wallpaperLightId", null),
            wallpaperLightPath = sp.getString("wallpaperLightPath", null),
            wallpaperDarkKind = sp.getInt("wallpaperDarkKind", -1).coerceIn(-1, 2),
            wallpaperDarkId = sp.getString("wallpaperDarkId", null),
            wallpaperDarkPath = sp.getString("wallpaperDarkPath", null),
            wallpaperMaskLight = sp.getInt("wallpaperMaskLight", 50).coerceIn(0, 100),
            wallpaperMaskDark = sp.getInt("wallpaperMaskDark", 38).coerceIn(0, 100),
            wallpaperFit = sp.getInt("wallpaperFit", 0).coerceIn(0, 1),
            wallpaperBlur = sp.getInt("wallpaperBlur", 0).coerceIn(0, 30),
            wallpaperBright = sp.getInt("wallpaperBright", 100).coerceIn(40, 120),
            wallpaperCropX = sp.getInt("wallpaperCropX", 50).coerceIn(0, 100),
            wallpaperCropY = sp.getInt("wallpaperCropY", 50).coerceIn(0, 100),
            wallpaperScope = sp.getInt("wallpaperScope", 0).coerceIn(0, 1),
            pureBlackWallpaper = sp.getBoolean("pureBlackWallpaper", false),
            wallpaperCarousel = sp.getBoolean("wallpaperCarousel", false),
            wallpaperCarouselInterval = sp.getInt("wallpaperCarouselInterval", 0).coerceIn(0, 2),
            wallpaperCarouselSource = sp.getInt("wallpaperCarouselSource", 0).coerceIn(0, 1),
            wallpaperParallax = sp.getBoolean("wallpaperParallax", false),
            wallpaperParallaxStrength = sp.getInt("wallpaperParallaxStrength", 3).coerceIn(0, 10),
            wallpaperMaskLightColor = sp.getInt("wallpaperMaskLightColor", -1),
            wallpaperMaskDarkColor = sp.getInt("wallpaperMaskDarkColor", 0),
            wallpaperMaskDarkUniform = sp.getBoolean("wallpaperMaskDarkUniform", false),
            wallpaperMaskGradient = sp.getInt("wallpaperMaskGradient", 70).coerceIn(0, 100),
            accentColor = sp.getInt("accentColor", 0),
            accentColorEnd = sp.getInt("accentColorEnd", 0),
            lightBgColor = sp.getInt("lightBgColor", 0),
            lightSurfaceColor = sp.getInt("lightSurfaceColor", 0),
            lightTextColor = sp.getInt("lightTextColor", 0),
            darkBgColor = sp.getInt("darkBgColor", 0),
            darkSurfaceColor = sp.getInt("darkSurfaceColor", 0),
            darkTextColor = sp.getInt("darkTextColor", 0),
            pureBgColor = sp.getInt("pureBgColor", 0),
            pureSurfaceColor = sp.getInt("pureSurfaceColor", 0),
            pureTextColor = sp.getInt("pureTextColor", 0),
            dockStyle = sp.getInt("dockStyle", if (sp.getBoolean("glassOn", true)) 0 else 1).coerceIn(0, 2),
            dockBgColor = sp.getInt("dockBgColor", 0),
            dockAlpha = sp.getInt("dockAlpha", 92).coerceIn(0, 100),
            dockBlur = sp.getInt("dockBlur", 14).coerceIn(0, 30),
            dockScale = sp.getInt("dockScale", 100).coerceIn(80, 120),
            dockIconScheme = sp.getInt("dockIconScheme", 0).coerceIn(0, 2),
            dockIconColors = readList("dockIconColors").mapNotNull { it.toIntOrNull() },
            dockLabels = sp.getBoolean("dockLabels", false),
            volHudEnabled = sp.getBoolean("volHudEnabled", true),
            volHudPos = sp.getInt("volHudPos", 0).coerceIn(0, 2),
            volHudScale = sp.getInt("volHudScale", 100).coerceIn(80, 120),
            volHudBgColor = sp.getInt("volHudBgColor", 0),
            volHudAlpha = sp.getInt("volHudAlpha", 95).coerceIn(30, 100),
            volHudAccentColor = sp.getInt("volHudAccentColor", 0),
            volHudPct = sp.getBoolean("volHudPct", true),
            volHudIcon = sp.getBoolean("volHudIcon", true),
            volHudHideSec = sp.getInt("volHudHideSec", 2).coerceIn(1, 5),
            volHudShape = sp.getInt("volHudShape", 0).coerceIn(0, 2),
            volHudTicks = sp.getBoolean("volHudTicks", false),
            volHudAnim = sp.getInt("volHudAnim", 0).coerceIn(0, 2),
            lockBgMode = sp.getInt("lockBgMode", 0).coerceIn(0, 3),
            lockBgPath = sp.getString("lockBgPath", null),
            lockIcon = sp.getInt("lockIcon", 0).coerceIn(0, 3),
            lockDotColor = sp.getInt("lockDotColor", 0),
            lockFadeMs = sp.getInt("lockFadeMs", 500).coerceIn(150, 1200),
            lockClock = sp.getBoolean("lockClock", false),
            lockDate = sp.getBoolean("lockDate", false),
            launchBgMode = sp.getInt("launchBgMode", 0).coerceIn(0, 3),
            launchRadius = sp.getInt("launchRadius", 24).coerceIn(0, 40),
            launchName = sp.getBoolean("launchName", true),
            launchHost = sp.getBoolean("launchHost", true),
            launchCancel = sp.getBoolean("launchCancel", true),
            launchRing = sp.getBoolean("launchRing", true),
            launchBlur = sp.getInt("launchBlur", 10).coerceIn(0, 30),
            glassStrength = sp.getInt("glassStrength", 62).coerceIn(0, 100),
            cardOpacity = sp.getInt("cardOpacity", 90).coerceIn(55, 100),
            uiRadius = sp.getInt("uiRadius", 22).coerceIn(8, 32),
            motionMode = sp.getInt("motionMode", 0).coerceIn(0, 2),
            focusStyle = sp.getInt("focusStyle", 0).coerceIn(0, 3),
            focusSpeed = sp.getInt("focusSpeed", 18).coerceIn(8, 30),
            pageTransition = sp.getInt("pageTransition", 0).coerceIn(0, 2),
            capsulePos = sp.getInt("capsulePos", 1).coerceIn(0, 1),
            capsuleDurationMs = sp.getInt("capsuleDurationMs", 2500).coerceIn(1500, 4000),
            capsuleIcon = sp.getBoolean("capsuleIcon", true),
            capsuleAlpha = sp.getInt("capsuleAlpha", 92).coerceIn(40, 100),
            quickGlass = sp.getInt("quickGlass", 75).coerceIn(30, 100),
            quickWidth = sp.getInt("quickWidth", 0).coerceIn(0, 2),
            quickSide = sp.getInt("quickSide", 0).coerceIn(0, 1),
            quickIcons = sp.getBoolean("quickIcons", true),
            tileRingStyle = sp.getInt("tileRingStyle", 0).coerceIn(0, 3),
            tileRingWidth = sp.getInt("tileRingWidth", 6).coerceIn(2, 12),
            tileRadius = sp.getInt("tileRadius", 18).coerceIn(8, 32),
            runningBadgeStyle = sp.getInt("runningBadgeStyle", 0).coerceIn(0, 2),
            glyphWidth = sp.getInt("glyphWidth", 32).coerceIn(22, 46),
            glyphRound = sp.getInt("glyphRound", 0).coerceIn(0, 2),
            symbolFontPath = sp.getString("symbolFontPath", null),
            statusTimeFormat = sp.getInt("statusTimeFormat", 0).coerceIn(0, 2),
            statusClock = sp.getBoolean("statusClock", true),
            statusBt = sp.getBoolean("statusBt", true),
            statusWifi = sp.getBoolean("statusWifi", true),
            statusBattery = sp.getBoolean("statusBattery", true),
            statusPct = sp.getBoolean("statusPct", true),
            hintShow = sp.getBoolean("hintShow", true),
            hintCtrl = sp.getBoolean("hintCtrl", true),
            hintIconOnly = sp.getBoolean("hintIconOnly", false),
            hintAlpha = sp.getInt("hintAlpha", 100).coerceIn(0, 100),
            perfHudFollowTheme = sp.getBoolean("perfHudFollowTheme", false),
            themePresetsJson = sp.getString("themePresetsJson", "") ?: "",
            activePresetId = sp.getString("activePresetId", "") ?: "",
            presetAutoMode = sp.getInt("presetAutoMode", 0).coerceIn(0, 2),
            fontPath = sp.getString("fontPath", null),
            sfxMove = sp.getString("sfxMove", null),
            sfxConfirm = sp.getString("sfxConfirm", null),
            sfxBack = sp.getString("sfxBack", null),
            sfxOn = sp.getBoolean("sfxOn", true),
            sfxPack = sp.getString("sfxPack", SFX_PACK_INITIAL) ?: SFX_PACK_INITIAL,
            remoteWakeUrl = sp.getString("remoteWakeUrl", "") ?: "",
            remoteWakeToken = sp.getString("remoteWakeToken", "") ?: "",
            netCover = sp.getBoolean("netCover", true),
            netIntro = sp.getBoolean("netIntro", true),
            updateUrl = sp.getString("updateUrl", "") ?: "",
            coverBase = sp.getString("coverBase", "") ?: "",
            storeUrl = sp.getString("storeUrl", "") ?: "",
            perfHud = sp.getBoolean("perfHud", false),
            perfHudX = sp.getInt("perfHudX", -1),
            perfHudY = sp.getInt("perfHudY", -1),
            perfHudSide = sp.getInt("perfHudSide", 0),
            perfHudAlpha = HudConfig.clampAlpha(sp.getInt("perfHudAlpha", HudConfig.ALPHA_DEFAULT)),
            perfHudItems = when {
                sp.getBoolean("perfHudItemsV3", false) ->
                    HudConfig.effectiveMask(sp.getInt("perfHudItems", HudConfig.ITEMS_ALL))
                sp.getBoolean("perfHudItemsV2", false) ->
                    HudConfig.migrateV2Mask(sp.getInt("perfHudItems", HudConfig.ITEMS_ALL))
                sp.contains("perfHudItems") ->
                    HudConfig.migrateV1Mask(sp.getInt("perfHudItems", 0x7F))
                else -> HudConfig.ITEMS_ALL
            },
            perfHudLayout = HudConfig.clampLayout(sp.getInt("perfHudLayout", HudConfig.LAYOUT_AUTO)),
            frameGenMode = if (sp.contains("frameGenMode")) {
                sp.getInt("frameGenMode", 0).coerceIn(0, 2)
            } else if (sp.getBoolean("frameGen", false)) {
                2
            } else 0,
            frameGenModeByGame = readMap("frameGenModes"),
            frameGenPreset = sp.getInt("frameGenPreset", 0).coerceIn(0, 3),
            frameGenPresetByGame = readMap("frameGenPresets"),
            frameGenEngine = sp.getInt("frameGenEngine", 0).coerceIn(0, 1),
            frameGenEngineByGame = readMap("frameGenEngines"),
            diagEnabled = sp.getBoolean("diagEnabled", true),
            diagLastId = sp.getString("diagLastId", "") ?: "",
        )
        // 迁移完成后写入新键，避免之后每次启动又读旧 users 覆盖；旧 users/currentUser/profiles 键保留不删作回退。
        if (!hasNewUser) {
            val ed = sp.edit().putString("userName", s.userName)
            if (s.userAvatar != null) ed.putString("userAvatar", s.userAvatar) else ed.remove("userAvatar")
            ed.apply()
        }
        // 1.0.291：共享游戏目录 DroidHand 是固定根目录，不放在可删除的「扫描目录」列表里；
        // 旧版本把它写进 roots 的（含尾斜杠/别名路径）这里按规范路径清理掉。
        val sharedKey = runCatching { File(SharedGames.DIR).canonicalPath }.getOrElse { SharedGames.DIR }
        val extraRoots = s.roots.filter { path ->
            val key = runCatching { File(path).canonicalPath }.getOrElse { path }
            key != sharedKey
        }
        if (extraRoots.size != s.roots.size) {
            s = s.copy(roots = extraRoots)
            writeList("roots", extraRoots)
        }
        // lifang.asia 已弃用：把旧域名保存的更新/封面/远程唤醒地址自动迁到 lifang.bond。
        fun migrateOldDomain(url: String): String =
            if (url.contains("droidhand.lifang.asia")) url.replace("droidhand.lifang.asia", "droidhand.lifang.bond") else url
        val migratedUpdate = migrateOldDomain(s.updateUrl)
        val migratedCover = migrateOldDomain(s.coverBase)
        val migratedWake = migrateOldDomain(s.remoteWakeUrl)
        if (migratedUpdate != s.updateUrl || migratedCover != s.coverBase || migratedWake != s.remoteWakeUrl) {
            s = s.copy(updateUrl = migratedUpdate, coverBase = migratedCover, remoteWakeUrl = migratedWake)
            sp.edit()
                .putString("updateUrl", migratedUpdate)
                .putString("coverBase", migratedCover)
                .putString("remoteWakeUrl", migratedWake)
                .apply()
        }
        RootEnhance.setEnabled(s.rootEnhance)
        state.value = s
        running.value = runningOrNull()
    }

    private val updateLock = Any()

    fun update(block: (Settings) -> Settings) {
        synchronized(updateLock) {
            val next = block(state.value)
            RootEnhance.setEnabled(next.rootEnhance)
            state.value = next
            val ed = sp.edit()
            ed
                .putBoolean("autoKillHost", next.autoKillHost)
                .putBoolean("rootEnhance", next.rootEnhance)
                .putBoolean("dark", next.dark)
                .putInt("themeMode", next.themeMode.coerceIn(ThemeMode.LIGHT, ThemeMode.SYSTEM))
                .putBoolean("pureBlack", next.pureBlack)
                .putFloat("uiScale", next.uiScale)
                .putFloat("fontScale", next.fontScale)
                .putBoolean("glassOn", next.glassOn)
                .putBoolean("firstRunSeen", next.firstRunSeen)
                .putBoolean("lockGear", next.lockGear)
                .putBoolean("lockOnWake", next.lockOnWake)
                .putBoolean("backShot", next.backShot)
                .putInt("unlockTaps", next.unlockTaps)
                .putInt("sleepTimerSec", next.sleepTimerSec)
                .putInt("albumCols", next.albumCols)
                .putBoolean("albumRailCollapsed", next.albumRailCollapsed)
                .putString("recentDir", next.recentDir)
                .putBoolean("homeFx", next.homeFx)
                .putInt("wallpaperKind", next.wallpaperKind.coerceIn(0, 2))
                .putString("wallpaperId", next.wallpaperId)
                .putString("wallpaperPath", next.wallpaperPath)
                .putInt("wallpaperLightKind", next.wallpaperLightKind.coerceIn(-1, 2))
                .putString("wallpaperLightId", next.wallpaperLightId)
                .putString("wallpaperLightPath", next.wallpaperLightPath)
                .putInt("wallpaperDarkKind", next.wallpaperDarkKind.coerceIn(-1, 2))
                .putString("wallpaperDarkId", next.wallpaperDarkId)
                .putString("wallpaperDarkPath", next.wallpaperDarkPath)
                .putInt("wallpaperMaskLight", next.wallpaperMaskLight.coerceIn(0, 100))
                .putInt("wallpaperMaskDark", next.wallpaperMaskDark.coerceIn(0, 100))
                .putInt("wallpaperFit", next.wallpaperFit.coerceIn(0, 1))
                .putInt("wallpaperBlur", next.wallpaperBlur.coerceIn(0, 30))
                .putInt("wallpaperBright", next.wallpaperBright.coerceIn(40, 120))
                .putInt("wallpaperCropX", next.wallpaperCropX.coerceIn(0, 100))
                .putInt("wallpaperCropY", next.wallpaperCropY.coerceIn(0, 100))
                .putInt("wallpaperScope", next.wallpaperScope.coerceIn(0, 1))
                .putBoolean("pureBlackWallpaper", next.pureBlackWallpaper)
                .putBoolean("wallpaperCarousel", next.wallpaperCarousel)
                .putInt("wallpaperCarouselInterval", next.wallpaperCarouselInterval.coerceIn(0, 2))
                .putInt("wallpaperCarouselSource", next.wallpaperCarouselSource.coerceIn(0, 1))
                .putBoolean("wallpaperParallax", next.wallpaperParallax)
                .putInt("wallpaperParallaxStrength", next.wallpaperParallaxStrength.coerceIn(0, 10))
                .putInt("wallpaperMaskLightColor", next.wallpaperMaskLightColor)
                .putInt("wallpaperMaskDarkColor", next.wallpaperMaskDarkColor)
                .putBoolean("wallpaperMaskDarkUniform", next.wallpaperMaskDarkUniform)
                .putInt("wallpaperMaskGradient", next.wallpaperMaskGradient.coerceIn(0, 100))
                .putInt("accentColor", next.accentColor)
                .putInt("accentColorEnd", next.accentColorEnd)
                .putInt("lightBgColor", next.lightBgColor)
                .putInt("lightSurfaceColor", next.lightSurfaceColor)
                .putInt("lightTextColor", next.lightTextColor)
                .putInt("darkBgColor", next.darkBgColor)
                .putInt("darkSurfaceColor", next.darkSurfaceColor)
                .putInt("darkTextColor", next.darkTextColor)
                .putInt("pureBgColor", next.pureBgColor)
                .putInt("pureSurfaceColor", next.pureSurfaceColor)
                .putInt("pureTextColor", next.pureTextColor)
                .putInt("dockStyle", next.dockStyle.coerceIn(0, 2))
                .putInt("dockBgColor", next.dockBgColor)
                .putInt("dockAlpha", next.dockAlpha.coerceIn(0, 100))
                .putInt("dockBlur", next.dockBlur.coerceIn(0, 30))
                .putInt("dockScale", next.dockScale.coerceIn(80, 120))
                .putInt("dockIconScheme", next.dockIconScheme.coerceIn(0, 2))
                .putBoolean("dockLabels", next.dockLabels)
                .putBoolean("volHudEnabled", next.volHudEnabled)
                .putInt("volHudPos", next.volHudPos.coerceIn(0, 2))
                .putInt("volHudScale", next.volHudScale.coerceIn(80, 120))
                .putInt("volHudBgColor", next.volHudBgColor)
                .putInt("volHudAlpha", next.volHudAlpha.coerceIn(30, 100))
                .putInt("volHudAccentColor", next.volHudAccentColor)
                .putBoolean("volHudPct", next.volHudPct)
                .putBoolean("volHudIcon", next.volHudIcon)
                .putInt("volHudHideSec", next.volHudHideSec.coerceIn(1, 5))
                .putInt("volHudShape", next.volHudShape.coerceIn(0, 2))
                .putBoolean("volHudTicks", next.volHudTicks)
                .putInt("volHudAnim", next.volHudAnim.coerceIn(0, 2))
                .putInt("lockBgMode", next.lockBgMode.coerceIn(0, 3))
                .putString("lockBgPath", next.lockBgPath)
                .putInt("lockIcon", next.lockIcon.coerceIn(0, 3))
                .putInt("lockDotColor", next.lockDotColor)
                .putInt("lockFadeMs", next.lockFadeMs.coerceIn(150, 1200))
                .putBoolean("lockClock", next.lockClock)
                .putBoolean("lockDate", next.lockDate)
                .putInt("launchBgMode", next.launchBgMode.coerceIn(0, 3))
                .putInt("launchRadius", next.launchRadius.coerceIn(0, 40))
                .putBoolean("launchName", next.launchName)
                .putBoolean("launchHost", next.launchHost)
                .putBoolean("launchCancel", next.launchCancel)
                .putBoolean("launchRing", next.launchRing)
                .putInt("launchBlur", next.launchBlur.coerceIn(0, 30))
                .putInt("glassStrength", next.glassStrength.coerceIn(0, 100))
                .putInt("cardOpacity", next.cardOpacity.coerceIn(55, 100))
                .putInt("uiRadius", next.uiRadius.coerceIn(8, 32))
                .putInt("motionMode", next.motionMode.coerceIn(0, 2))
                .putInt("focusStyle", next.focusStyle.coerceIn(0, 3))
                .putInt("focusSpeed", next.focusSpeed.coerceIn(8, 30))
                .putInt("pageTransition", next.pageTransition.coerceIn(0, 2))
                .putInt("capsulePos", next.capsulePos.coerceIn(0, 1))
                .putInt("capsuleDurationMs", next.capsuleDurationMs.coerceIn(1500, 4000))
                .putBoolean("capsuleIcon", next.capsuleIcon)
                .putInt("capsuleAlpha", next.capsuleAlpha.coerceIn(40, 100))
                .putInt("quickGlass", next.quickGlass.coerceIn(30, 100))
                .putInt("quickWidth", next.quickWidth.coerceIn(0, 2))
                .putInt("quickSide", next.quickSide.coerceIn(0, 1))
                .putBoolean("quickIcons", next.quickIcons)
                .putInt("tileRingStyle", next.tileRingStyle.coerceIn(0, 3))
                .putInt("tileRingWidth", next.tileRingWidth.coerceIn(2, 12))
                .putInt("tileRadius", next.tileRadius.coerceIn(8, 32))
                .putInt("runningBadgeStyle", next.runningBadgeStyle.coerceIn(0, 2))
                .putInt("glyphWidth", next.glyphWidth.coerceIn(22, 46))
                .putInt("glyphRound", next.glyphRound.coerceIn(0, 2))
                .putString("symbolFontPath", next.symbolFontPath)
                .putInt("statusTimeFormat", next.statusTimeFormat.coerceIn(0, 2))
                .putBoolean("statusClock", next.statusClock)
                .putBoolean("statusBt", next.statusBt)
                .putBoolean("statusWifi", next.statusWifi)
                .putBoolean("statusBattery", next.statusBattery)
                .putBoolean("statusPct", next.statusPct)
                .putBoolean("hintShow", next.hintShow)
                .putBoolean("hintCtrl", next.hintCtrl)
                .putBoolean("hintIconOnly", next.hintIconOnly)
                .putInt("hintAlpha", next.hintAlpha.coerceIn(0, 100))
                .putBoolean("perfHudFollowTheme", next.perfHudFollowTheme)
                .putString("themePresetsJson", next.themePresetsJson)
                .putString("activePresetId", next.activePresetId)
                .putInt("presetAutoMode", next.presetAutoMode.coerceIn(0, 2))
                .putString("fontPath", next.fontPath)
                .putString("sfxMove", next.sfxMove)
                .putString("sfxConfirm", next.sfxConfirm)
                .putString("sfxBack", next.sfxBack)
                .putBoolean("sfxOn", next.sfxOn)
                .putString("sfxPack", next.sfxPack)
                .putString("remoteWakeUrl", next.remoteWakeUrl)
                .putString("remoteWakeToken", next.remoteWakeToken)
                .putBoolean("diagEnabled", next.diagEnabled)
                .putString("diagLastId", next.diagLastId)
                .putBoolean("netCover", next.netCover)
                .putBoolean("netIntro", next.netIntro)
                .putString("updateUrl", next.updateUrl)
                .putString("coverBase", next.coverBase)
                .putString("storeUrl", next.storeUrl)
                .putBoolean("perfHud", next.perfHud)
                .putInt("perfHudX", next.perfHudX)
                .putInt("perfHudY", next.perfHudY)
                .putInt("perfHudSide", next.perfHudSide)
                .putInt("perfHudAlpha", next.perfHudAlpha)
                .putInt("perfHudItems", next.perfHudItems)
                .putBoolean("perfHudItemsV2", true)
                .putBoolean("perfHudItemsV3", true)
                .putInt("perfHudLayout", next.perfHudLayout)
                .putInt("frameGenMode", next.frameGenMode.coerceIn(0, 2))
                .putInt("frameGenPreset", next.frameGenPreset.coerceIn(0, 3))
                .putInt("frameGenEngine", next.frameGenEngine.coerceIn(0, 1))
                .putInt("libSort", next.libSort)
                .putString("userName", next.userName)
                .putString("userAvatar", next.userAvatar)
            putMap(ed, "shortcutBindings", next.shortcutBindings)
            putList(ed, "comboKeys1", next.comboKeys1.map { it.toString() })
            putList(ed, "comboKeys2", next.comboKeys2.map { it.toString() })
            putList(ed, "quickComboKeys", next.quickComboKeys.map { it.toString() })
            putList(ed, "steamComboKeys", next.steamComboKeys.map { it.toString() })
            putList(ed, "roots", next.roots)
            putMap(ed, "covers", next.covers)
            putMap(ed, "hostOverride", next.hostOverride)
            putMap(ed, "kindOverride", next.kindOverride)
            putMap(ed, "gameNames", next.gameNames)
            putMap(ed, "hostArgs", next.hostArgs)
            putMap(ed, "gameArgs", next.gameArgs)
            putMap(ed, "frameGenPresets", next.frameGenPresetByGame)
            putMap(ed, "frameGenModes", next.frameGenModeByGame)
            putMap(ed, "frameGenEngines", next.frameGenEngineByGame)
            putMap(ed, "intros", next.descriptions)
            putList(ed, "homePins", next.homePins)
            putList(ed, "homeHidden", next.homeHidden)
            putList(ed, "libHidden", next.libHidden)
            putList(ed, "homeOrder", next.homeOrder)
            putList(ed, "albumHiddenFolders", next.albumHiddenFolders)
            putList(ed, "quickRowOrder", next.quickRowOrder.map { it.toString() })
            putList(ed, "quickRowHidden", next.quickRowHidden.map { it.toString() })
            putList(ed, "dockIconColors", next.dockIconColors.map { it.toString() })
            putMapLong(ed, "lastPlayed", next.lastPlayed)
            putMapLong(ed, "playtime", next.playtime)
            ed.apply()
        }
    }

    fun markPlayed(entry: GameEntry) = markPlayedKey(entry.key)

    /** 通用「最近游玩」记录：本地游戏与 Moonlight 串流游戏共用同一张 lastPlayed 表。 */
    fun markPlayedKey(key: String) = update {
        it.copy(lastPlayed = it.lastPlayed + (key to System.currentTimeMillis()))
    }

    /**
     * A game was handed over: remember which one and when, in the preferences rather than in memory,
     * so the session is still counted when the launcher is killed while the emulator runs.
     */
    fun noteLaunch(key: String) {
        settleLaunch()
        sp.edit().putString("launchKey", key).putLong("launchStamp", System.currentTimeMillis()).apply()
    }

    /**
     * Back to the front (or starting up): whatever time passed since that hand-over was time in that
     * game, however the emulator was left. Anything over six hours is a clock that jumped or a
     * launcher that never came back — not a play session.
     */
    fun settleLaunch() {
        val key = sp.getString("launchKey", null) ?: return
        val at = sp.getLong("launchStamp", 0L)
        sp.edit().remove("launchKey").remove("launchStamp").apply()
        if (key.isEmpty() || at <= 0L) return
        val span = System.currentTimeMillis() - at
        if (span < 5000L || span > 6L * 3600 * 1000) return
        update { it.copy(playtime = it.playtime + (key to (it.playtime[key] ?: 0L) + span)) }
    }

    /**
     * P4-1：启动成功后另存一份**不消费**的运行记录。回到前端时 [settleLaunch] /
     * [SessionGuard.settle] 会把各自的记录清掉，这一份留着，由存活检测决定何时清。
     */
    fun markRunning(key: String, pkgs: List<String>, label: String = "") {
        val list = pkgs.distinct().filter { it.isNotBlank() }
        if (key.isBlank() || list.isEmpty()) return
        val at = System.currentTimeMillis()
        sp.edit()
            .putString("runKey", key)
            .putString("runPkgs", list.joinToString(","))
            .putLong("runAt", at)
            .putString("runLabel", label)
            .commit()
        running.value = Running(key, list, at, label)
    }

    /** 读回运行记录；没有、坏了或超过 6 小时都算没有（顺手清掉）。 */
    fun runningOrNull(): Running? {
        if (!::sp.isInitialized) return null
        val key = sp.getString("runKey", null)?.takeIf { it.isNotBlank() } ?: return null
        val pkgs = sp.getString("runPkgs", null)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        val at = sp.getLong("runAt", 0L)
        if (pkgs.isEmpty() || at <= 0L || System.currentTimeMillis() - at > RUN_MAX_AGE) {
            clearRunning()
            return null
        }
        val label = sp.getString("runLabel", "") ?: ""
        return Running(key, pkgs, at, label)
    }

    /** 宿主确认已死、或用户手动清了后台：徽标立刻消失。 */
    fun clearRunning() {
        if (::sp.isInitialized) sp.edit().remove("runKey").remove("runPkgs").remove("runAt").remove("runLabel").commit()
        running.value = null
    }


    /** 从旧版多用户 prefs 里取当前用户的昵称 + 头像（仅迁移用；旧键保留不删）。 */
    private fun legacyCurrentUser(): Pair<String, String?> {
        var name: String? = null
        var avatar: String? = null
        val raw = sp.getString("users", null)
        val cur = sp.getInt("currentUser", 0)
        if (raw != null) {
            try {
                val arr = JSONArray(raw)
                if (cur in 0 until arr.length()) {
                    val o = arr.getJSONObject(cur)
                    name = o.optString("name").takeIf { it.isNotBlank() }
                    avatar = o.optString("avatar").takeIf { it.isNotBlank() }
                }
            } catch (_: Exception) {
            }
        }
        if (name == null) name = sp.getString("nickname", null)
        if (avatar == null) avatar = sp.getString("avatar", null)
        return (name?.trim()?.takeIf { it.isNotEmpty() } ?: "玩家") to migrateOldAvatar(avatar)
    }

    private fun readList(key: String): List<String> = try {
        val raw = sp.getString(key, null) ?: return emptyList()
        val a = JSONArray(raw)
        (0 until a.length()).map { a.getString(it) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun readMap(key: String): Map<String, String> = try {
        val raw = sp.getString(key, null) ?: return emptyMap()
        val o = JSONObject(raw)
        o.keys().asSequence().associateWith { o.optString(it) }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun writeList(key: String, v: List<String>) {
        val ed = sp.edit()
        putList(ed, key, v)
        ed.apply()
    }

    private fun putList(ed: android.content.SharedPreferences.Editor, key: String, v: List<String>) {
        ed.putString(key, JSONArray(v).toString())
    }

    private fun writeMap(key: String, v: Map<String, String>) {
        val ed = sp.edit()
        putMap(ed, key, v)
        ed.apply()
    }

    private fun putMap(ed: android.content.SharedPreferences.Editor, key: String, v: Map<String, String>) {
        val o = JSONObject()
        v.forEach { (k, value) -> o.put(k, value) }
        ed.putString(key, o.toString())
    }

    private fun writeMapLong(key: String, v: Map<String, Long>) {
        val ed = sp.edit()
        putMapLong(ed, key, v)
        ed.apply()
    }

    private fun putMapLong(ed: android.content.SharedPreferences.Editor, key: String, v: Map<String, Long>) {
        val o = JSONObject()
        v.forEach { (k, value) -> o.put(k, value.toString()) }
        ed.putString(key, o.toString())
    }

    // ---- media import -------------------------------------------------------

    private fun dir(name: String): File = File(base, name).also { it.mkdirs() }

    /** Copies a picked image into app storage, downscaled to 512 px on its long edge. */
    fun importImage(ctx: Context, uri: Uri, folder: String, key: String): String? = try {
        val resolver = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val long = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (long / (sample * 2) >= 512) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null
        val scaled = if (maxOf(bmp.width, bmp.height) > 512) {
            val f = 512f / maxOf(bmp.width, bmp.height)
            Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
        } else bmp
        val out = File(dir(folder), key + ".jpg")
        out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        out.absolutePath
    } catch (e: Exception) {
        null
    }

    /** Copies a picked wallpaper image into app storage, downscaled to 1920 px on its long edge. */
    fun importWallpaper(ctx: Context, uri: Uri): String? = try {
        val resolver = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val long = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (long / (sample * 2) >= 1920) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null
        val scaled = if (maxOf(bmp.width, bmp.height) > 1920) {
            val f = 1920f / maxOf(bmp.width, bmp.height)
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * f).toInt().coerceAtLeast(1),
                (bmp.height * f).toInt().coerceAtLeast(1),
                true,
            )
        } else bmp
        val dir = dir("wallpapers")
        val out = File(dir, "wall_${System.currentTimeMillis()}.jpg")
        out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        out.absolutePath
    } catch (e: Exception) {
        null
    }

    /** 删除未被任何壁纸槽位（共用 / 浅色 / 深色）引用的旧壁纸文件。 */
    fun pruneWallpapers() {
        val s = state.value
        val keep = setOfNotNull(s.wallpaperPath, s.wallpaperLightPath, s.wallpaperDarkPath, s.lockBgPath)
        dir("wallpapers").listFiles()
            ?.filter { it.isFile && it.name.startsWith("wall_") && it.absolutePath !in keep }
            ?.forEach { it.delete() }
    }

    /** 导入自定义符号字体到 files/fonts/symbols.ttf，返回路径。 */
    fun importSymbolFont(ctx: Context, uri: Uri): String? {
        return try {
            val fontDir = dir("fonts")
            val out = File(fontDir, "symbols.ttf")
            val tmp = File(fontDir, "symbols.ttf.tmp")
            val input = ctx.contentResolver.openInputStream(uri) ?: return null
            input.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (tmp.length() < 1024L) { tmp.delete(); return null }
            if (!tmp.renameTo(out)) { tmp.delete(); return null }
            out.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    /** Copies a font the user picked into app storage; the picker's URI may not outlive a reboot. */
    fun importFont(ctx: Context, uri: Uri): String? {
        return try {
            val fontDir = dir("fonts")
            val out = File(fontDir, "ui_${System.currentTimeMillis()}.ttf")
            val tmp = File(fontDir, out.name + ".tmp")
            try {
                val input = ctx.contentResolver.openInputStream(uri) ?: return null
                input.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                if (tmp.length() < 4096L) {
                    tmp.delete()
                    return null
                }
                if (!tmp.renameTo(out)) {
                    tmp.delete()
                    return null
                }
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
            // 新文件已就位后再清旧字体，失败不会把原字体删掉。
            fontDir.listFiles()
                ?.filter { it.isFile && it.name != out.name && (it.name == "ui.ttf" || it.name.startsWith("ui_")) }
                ?.forEach { it.delete() }
            out.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    /** Moves a cover found online into app storage under the same name a picked one gets. */
    fun adoptCover(src: String, key: String): String? = try {
        val file = File(src)
        if (!file.isFile) {
            null
        } else {
            // 文件名带时间戳：路径每次变化，图片缓存的 key 才会变——否则覆盖写同一路径，
            // 图片加载器继续显示缓存旧图，用户以为“应用没生效（要重启才生效）”。
            val prefix = "cv" + kotlin.math.abs(key.hashCode()).toString(16) + "_"
            val out = File(dir("covers"), prefix + System.currentTimeMillis() + ".jpg")
            out.outputStream().use { o -> file.inputStream().use { i -> i.copyTo(o) } }
            // 清掉这个游戏的旧封面文件（covers 已指向新路径，旧文件不再被引用）
            dir("covers").listFiles()
                ?.filter { it.name.startsWith(prefix) && it.name != out.name }
                ?.forEach { it.delete() }
            out.absolutePath
        }
    } catch (e: Exception) {
        null
    }




    // ---- 音效 ---------------------------------------------------------------

    /**
     * 从选中的文件夹里按文件名猜三个槽位（move/confirm/back 的别名），
     * 拷进应用目录；没匹配到的槽位保持原样。返回导入成功的数量。
     */
    fun importSoundPack(ctx: Context, folder: File): Int {
        val exts = setOf("wav", "ogg", "mp3", "m4a", "flac")
        val slots = mapOf(
            "move" to listOf("move", "cursor", "focus", "secursormove", "segamove", "segamoveselect"),
            "confirm" to listOf("confirm", "decide", "ok", "enter", "sebtndecide"),
            "back" to listOf("back", "cancel", "return", "esc", "sebtncancel"),
        )
        var n = 0
        val imported = HashMap<String, String>()
        for ((slot, names) in slots) {
            val hit = folder.listFiles()?.firstOrNull { f ->
                f.isFile && f.extension.lowercase() in exts &&
                    f.nameWithoutExtension.lowercase() in names
            } ?: continue
            try {
                val soundDir = dir("sounds")
                val out = File(soundDir, "${slot}_${System.currentTimeMillis()}." + hit.extension.lowercase())
                val tmp = File(soundDir, out.name + ".tmp")
                hit.inputStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                if (tmp.length() < 256L || !tmp.renameTo(out)) {
                    tmp.delete()
                    continue
                }
                soundDir.listFiles()
                    ?.filter { it.isFile && it.name != out.name &&
                        (it.name.substringBefore('.') == slot || it.name.startsWith("${slot}_")) }
                    ?.forEach { it.delete() }
                imported[slot] = out.absolutePath
                n++
            } catch (e: Exception) {
            }
        }
        if (n > 0) update { s ->
            var c = s
            imported["move"]?.let { c = c.copy(sfxMove = it) }
            imported["confirm"]?.let { c = c.copy(sfxConfirm = it) }
            imported["back"]?.let { c = c.copy(sfxBack = it) }
            c
        }
        return n
    }

    fun importSound(ctx: Context, uri: Uri, slot: String): String? {
        return try {
            // 保留原扩展名：SoundPool / MediaPlayer 认后缀来决定解码器，统一写 .m4a 会让 wav/ogg 解不出来。
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: ""
            val ext = name.substringAfterLast('.', "").lowercase()
                .takeIf { it in setOf("wav", "ogg", "mp3", "m4a", "flac") } ?: "ogg"
            val soundDir = dir("sounds")
            val out = File(soundDir, "${slot}_${System.currentTimeMillis()}.$ext")
            val tmp = File(soundDir, out.name + ".tmp")
            val input = ctx.contentResolver.openInputStream(uri) ?: return null
            input.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (tmp.length() < 256L) {
                tmp.delete()
                return null
            }
            if (!tmp.renameTo(out)) {
                tmp.delete()
                return null
            }
            // 新文件已成功落盘后再清掉旧槽位文件
            soundDir.listFiles()
                ?.filter { it.isFile && it.name != out.name &&
                    (it.name.substringBefore('.') == slot || it.name.startsWith("${slot}_")) }
                ?.forEach { it.delete() }
            out.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun clearSounds() = update { it.copy(sfxMove = null, sfxConfirm = null, sfxBack = null) }
}

/** 旧配置里的 official:NNN 字符串映射到 12 张预置头像之一（抽成纯函数便于单测）。 */
internal fun migrateOldAvatar(avatar: String?): String? {
    if (avatar == null || !avatar.startsWith("official:")) return avatar
    val n = avatar.removePrefix("official:").toIntOrNull() ?: 1
    return "preset:" + (((n - 1).mod(12)) + 1).toString().padStart(2, '0')
}
