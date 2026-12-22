package app.droidhand.launcher.ui

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings as SysSettings
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.R
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.AppList
import app.droidhand.launcher.data.AutoCovers
import app.droidhand.launcher.data.ConfigBackup
import app.droidhand.launcher.data.SharedGames
import app.droidhand.launcher.data.Gallery
import app.droidhand.launcher.data.GameIntro
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.KeyRouter
import app.droidhand.launcher.data.PadAxes
import app.droidhand.launcher.data.Nup
import app.droidhand.launcher.data.PowerCtl
import app.droidhand.launcher.data.RootCapability
import app.droidhand.launcher.data.RootEnhance
import app.droidhand.launcher.data.HomeKeyMonitor
import app.droidhand.launcher.data.QuickSys
import app.droidhand.launcher.data.WifiDetail
import app.droidhand.launcher.data.BleDetail
import app.droidhand.launcher.data.ScanLog
import app.droidhand.launcher.data.ScanStats
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameLauncher
import app.droidhand.launcher.data.HudConfig
import app.droidhand.launcher.data.SaveBackup
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.Caps
import app.droidhand.launcher.data.Args
import app.droidhand.launcher.data.DetailPart
import app.droidhand.launcher.data.DumpFormat
import app.droidhand.launcher.data.Nx
import app.droidhand.launcher.data.Nsp
import app.droidhand.launcher.data.Sniff
import app.droidhand.launcher.data.User
import app.droidhand.launcher.data.UserSave
import app.droidhand.launcher.data.libSortLabel
import app.droidhand.launcher.data.nextLibSort
import app.droidhand.launcher.data.LIB_LETTERS
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.LibKind
import app.droidhand.launcher.data.Liveness
import app.droidhand.launcher.data.Resume
import app.droidhand.launcher.data.LibTab
import app.droidhand.launcher.data.Library
import app.droidhand.launcher.data.SessionGuard
import app.droidhand.launcher.data.byLetter
import app.droidhand.launcher.data.kindOf
import app.droidhand.launcher.data.libraryColumns
import app.droidhand.launcher.data.libraryOrder
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.statsFor
import app.droidhand.launcher.data.rekeyByTitleIds
import app.droidhand.launcher.data.SteamList
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.StorageReport
import app.droidhand.launcher.data.StorageUsage
import app.droidhand.launcher.data.Pinyin
import app.droidhand.launcher.data.matchesSearch
import app.droidhand.launcher.data.UiIdle
import app.droidhand.launcher.PerfHudService
import app.droidhand.launcher.data.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 普通可变引用持有者：用于按键回调这类「组合期间刷新、回调里读取」的值，避免被 Compose 快照冻结。 */
private class Ref<T>(var value: T? = null)

enum class Page { HOME, LIBRARY, PIN, SETTINGS, ALBUM, DETAIL, PAD, HOSTS, MOONLIGHT }

/** 缩放档位循环：85% → 90% → … → 115% → 回到 85%。 */
private val SCALE_STEPS = floatArrayOf(0.85f, 0.9f, 0.95f, 1.0f, 1.05f, 1.1f, 1.15f)
/** 空闲屏保档位（分钟，0 = 关闭）。 */
private val IDLE_SAVER_STEPS = intArrayOf(0, 5, 10, 15, 30)
/** 无操作自动熄屏档位（分钟，0 = 关闭）。 */
private val SLEEP_TIMER_STEPS = intArrayOf(0, 15, 30, 60, 120)
/** 锁屏解锁所需次数档位（按同一按键 / 点击空白处）。 */
private val UNLOCK_TAPS_STEPS = intArrayOf(2, 3, 4, 5)

private fun nextStep(v: Int, steps: IntArray): Int {
    val i = steps.indexOf(v)
    return steps[(i + 1).mod(steps.size)]
}
private fun nextScale(v: Float): Float {
    val i = SCALE_STEPS.indexOfFirst { kotlin.math.abs(it - v) < 0.001f }
    return SCALE_STEPS[(i + 1).mod(SCALE_STEPS.size)]
}

private fun nowClock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

/** 屏幕点亮信号：MainActivity 的 SCREEN_ON 接收器自增，锁屏监听它重新弹出。 */
val screenWakeTick = mutableStateOf(0)

@Composable
fun DroidHandApp(activity: Activity, skipInitialLock: Boolean = false) {
    val settings by Store.state.collectAsState()
    val ctx = LocalContext.current
    // 页面状态放在外层：主页保持原比例、其余页面收档的密度要跟着它变
    val pageState = remember { mutableStateOf(Page.HOME) }
    val sfx = remember { Sfx(ctx) }
    DisposableEffect(sfx) { onDispose { sfx.release() } }
    LaunchedEffect(settings.sfxOn, settings.sfxMove, settings.sfxConfirm, settings.sfxBack) {
        sfx.reload(settings)
    }
    val cfg = LocalConfiguration.current
    val realDensity = LocalDensity.current.density
    // 用真实窗口像素尺寸算缩放。原来用 Configuration.screenWidthDp/HeightDp 反推，
    // 在 RP6（1080p，系统栏/insets 让 Configuration 高度只剩 421dp≈971px）会被误判成
    // 偏高宽比，把整套界面缩到 0.9 倍。WindowMetrics 拿到的是实际窗口 bounds（1920×1025），
    // 16:9 满屏时正确取按宽度的 1.0。
    val windowSize = remember(cfg) {
        try {
            val b = activity.windowManager.currentWindowMetrics.bounds
            if (b.width() > 100 && b.height() > 100) b.width().toFloat() to b.height().toFloat() else null
        } catch (_: Throwable) {
            null
        }
    }
    val widthPx = windowSize?.first
        ?: (cfg.screenWidthDp * realDensity).takeIf { it > 100f } ?: 1920f
    val heightPx = windowSize?.second
        ?: (cfg.screenHeightDp * realDensity).takeIf { it > 100f } ?: 1080f
    // 设计稿 1920×1080。优先按宽度铺满；如果设备更宽（高度放不下设计稿的 92%），
    // 改按高度缩放，避免底部 dock 被裁掉——16:9 / 16:10 / 超宽屏都能自适应。
    val byWidth = widthPx / 1920f
    val byHeight = heightPx / 1080f
    val scale = if (byHeight >= byWidth * 0.92f) byWidth else byHeight

    // 设计参照：1280×720 → 我们的 1920×1080 设计空间。
    // 主页与其余页面 / 弹层使用同一套 1:1 参照（不再按页面分档），
    // 只受设置里的「界面缩放 / 字体缩放」二次调节。
    CompositionLocalProvider(
        LocalDensity provides DroidHandDensity(
            scale * settings.uiScale,
            settings.fontScale
        )
    ) {
        val symbols = remember(settings.fontPath, ctx) {
            val f = File(ctx.filesDir, "fonts/symbols.ttf")
            if (f.isFile) f.absolutePath else null
        }
        DroidHandTheme(settings.dark, settings.fontPath, symbols) {
            // 页面可用的设计宽（dp）：屏宽 px ÷ 实际 density。16:9 下是 1920，
            // 超宽屏（2400×1080）下是 2400——页面据此把左右边距按比例放大，内容铺满。
            val pageW = (widthPx / (scale * settings.uiScale)).dp
            // 不再使用 Root 硬门禁：没有 Root / 关闭增强时直接进入基础模式。
            Box(Modifier.fillMaxSize().background(LocalDroidHand.current.bg)) {
                CompositionLocalProvider(
                    LocalPageWidth provides pageW,
                    app.droidhand.launcher.ui.LocalGlassOn provides settings.glassOn,
                ) {
                    AppRoot(activity, settings, pageState, sfx, skipInitialLock)
                }
            }
        }
    }
}

@Composable
private fun AppRoot(
    activity: Activity,
    settings: Settings,
    pageState: androidx.compose.runtime.MutableState<Page>,
    sfx: Sfx,
    skipInitialLock: Boolean = false,
) {
    val ctx = LocalContext.current
    Pinyin.ensure(ctx)
    var page by pageState
    val scope = rememberCoroutineScope()
    // P4-1：「正在游玩」徽标的数据源——哪张卡在跑（Store 里不消费的那份记录）和它是否还活着。
    val running by Store.running.collectAsState()
    val runAlive by Liveness.observed.collectAsState()
    val mlHosts by MoonlightList.hosts.collectAsState()
    val rootStatus by RootEnhance.status.collectAsState()

    // Root 增强：启动时若开关开着，在后台探测一次 su（不阻塞界面）；关闭时完全不调用 su。
    // 运行中切换开关由设置页 handler 负责请求授权/清理状态，这里不再重复探测。
    LaunchedEffect(Unit) {
        if (settings.rootEnhance) {
            withContext(Dispatchers.IO) { RootEnhance.available() }
        }
    }
    // HOME 旁路监听依赖 root getevent：只在已授权时启动，关闭增强/未授权时停掉。
    LaunchedEffect(rootStatus) {
        if (rootStatus == RootEnhance.Status.GRANTED) {
            HomeKeyMonitor.start { KeyRouter.homeShortPress?.invoke() }
        } else {
            HomeKeyMonitor.stop()
        }
    }

    // 有 Root 增强且已授权时自动打开启动遮罩的悬浮窗权限；没有则走窗口内遮罩兜底。
    LaunchedEffect(Unit) {
        LaunchCover.ensurePermission(ctx)
    }

    var games by remember { mutableStateOf<List<GameEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    /** 扫描代次：后发起的扫描完成时丢弃更早扫描的结果，避免旧列表/旧封面覆盖新结果。 */
    val scanSeq = remember { java.util.concurrent.atomic.AtomicInteger(0) }
    var allFiles by remember { mutableStateOf(Environment.isExternalStorageManager()) }

    var zone by remember { mutableStateOf(Zone.TILES) }
    var tileIndex by remember { mutableStateOf(0) }
    var barIndex by remember { mutableStateOf(0) }
    var libIndex by remember { mutableStateOf(0) }
    // Library page: which column is on screen, and the A-Z strip's current letter.
    var libTab by remember { mutableStateOf(LibTab.GAMES) }
    var libLetter by remember { mutableStateOf<String?>(null) }
    /** 资料库搜索词：非空时在当前标签页内按名称/包名/key 过滤。 */
    var libSearch by remember { mutableStateOf("") }
    /** 资料库多选模式：选中的项目 key 集合；长按卡片或 MENU 进入。 */
    var libSelect by remember { mutableStateOf(false) }
    var libSel by remember { mutableStateOf(emptySet<String>()) }
    /** 批量卸载确认框：打开时用所选 App 的 key 列表。 */
    var batchUninstallAsk by remember { mutableStateOf(false) }
    var batchUninstallSel by remember { mutableStateOf(0) }
    var rescanRef: (() -> Unit)? = null
    var batchUninstallKeys by remember { mutableStateOf(emptyList<String>()) }
    var setIndex by remember { mutableStateOf(0) }
    var setGroup by remember { mutableStateOf(0) }
    // Settings focus level: 0 = the group list on the left, 1 = the rows of that group on the right.
    var setLevel by remember { mutableStateOf(0) }
    // Moonlight 主机管理页：0 = 左侧主机列表，1 = 右侧操作列表。
    var moonHostIndex by remember { mutableStateOf(0) }
    var moonFocus by remember { mutableStateOf(0) }
    var moonActionIndex by remember { mutableStateOf(0) }
    var hostHubIndex by remember { mutableStateOf(0) }
    var moonBackPage by remember { mutableStateOf(Page.HOSTS) }

    /** 手柄按键测试页：当前按住的键码 → true；lastPadKey 是最近按下的那个（显示用）。 */
    val padPressed = remember { mutableStateMapOf<Int, Boolean>() }
    var lastPadKey by remember { mutableStateOf<Int?>(null) }

    var detailGame by remember { mutableStateOf<GameEntry?>(null) }
    var detailParts by remember { mutableStateOf<List<DetailPart>>(emptyList()) }
    var detailScanning by remember { mutableStateOf(false) }
    var detailIndex by remember { mutableStateOf(0) }
    /** When the detail page was opened from 软件信息, B comes back to the sheet, not the library. */
    var detailBackToInfo by remember { mutableStateOf<GameEntry?>(null) }

    // 首次启动直接进 3 步首启向导（SetupWizardOverlay），走完/跳过才记下已看过。
    /** 首启向导：step 0 欢迎 / 1 联网与隐私 / 2 准备就绪；sel 为当步焦点。 */
    var setupOpen by remember { mutableStateOf(!settings.firstRunSeen) }
    var setupStep by remember { mutableStateOf(0) }
    var setupSel by remember { mutableStateOf(0) }

    var albumShots by remember { mutableStateOf<List<Gallery.Shot>>(emptyList()) }
    /** 原始列表：排序/筛选只重排 albumShots，删除时两边一起摘。 */
    var albumRaw by remember { mutableStateOf<List<Gallery.Shot>>(emptyList()) }
    var albumSortNewest by remember { mutableStateOf(true) }
    /** 0 全部 / 1 图片 / 2 视频。 */
    var albumFilter by remember { mutableStateOf(0) }
    /** 0 全部存储 / 1 内部存储 / 2 外接存储（SD 卡 / U 盘）。 */
    var albumStorage by remember { mutableStateOf(0) }
    var albumSelOpen by remember { mutableStateOf(false) }
    var albumSelIndex by remember { mutableStateOf(0) }
    var albumIndex by remember { mutableStateOf(0) }
    var albumViewing by remember { mutableStateOf(-1) }
    var albumLoading by remember { mutableStateOf(false) }
    /** 相册选项弹层（+ 键打开）：光标位置 + 是否打开。 */
    var albumMenu by remember { mutableStateOf(false) }
    var albumMenuIndex by remember { mutableStateOf(0) }
    /** 相册页当前是「选择头像」模式：A/点图直接把该图设为当前用户头像，B 返回主页。 */
    var albumPickAvatar by remember { mutableStateOf(false) }

    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }

    var menuGame by remember { mutableStateOf<GameEntry?>(null) }
    var menuApp by remember { mutableStateOf<AppInfo?>(null) }
    var menuIndex by remember { mutableStateOf(0) }

    // 资料库 → +：主页管理页。第 0 行添加 / 移除主页软件
    // on the home row; the other rows are placeholders for now.
    var pinItem by remember { mutableStateOf<LibItem?>(null) }
    var pinIndex by remember { mutableStateOf(0) }

    // 电源菜单：level 0 是简短菜单，level 1 是展开项。
    var powerOpen by remember { mutableStateOf(false) }
    var powerLevel by remember { mutableStateOf(0) }
    var powerIndex by remember { mutableStateOf(0) }

    // 旧版应用内快速设置面板状态（当前入口已由 GlobalQuickPanel 承担，保留字段兼容旧分支）。
    // 每次改动后读回），改不动的项会 toast 提示；见 data/QuickSys.kt。
    var quickOpen by remember { mutableStateOf(false) }
    var quickIndex by remember { mutableStateOf(0) }
    var quickBright by remember { mutableStateOf(70) }
    // 亮度持久化失败（非 root 兜底路径）时只提示一次，别每次拖都弹。
    var quickBrightHinted by remember { mutableStateOf(false) }
    var quickVolume by remember { mutableStateOf(50) }
    var quickFlight by remember { mutableStateOf(false) }
    var quickBluetooth by remember { mutableStateOf(false) }
    var quickWifi by remember { mutableStateOf(true) }
    // 「性能监控」二级页（原监控面板设置）：开关 + 页内焦点行（0 性能监控开关，1 透明度，2..9 栏位，10 布局）。
    var quickHudSub by remember { mutableStateOf(false) }
    var quickHudIndex by remember { mutableStateOf(0) }
    // 「性能选项」二级页：性能模式 / 风扇模式（系统 settings，root 写入）。
    var quickPerfSub by remember { mutableStateOf(false) }
    var quickPerfIndex by remember { mutableStateOf(0) }
    var quickPerfMode by remember { mutableStateOf(0) }
    var quickFanMode by remember { mutableStateOf(1) }
    // 亮度/音量左右键无级调节：当前按住方向（0 松手 / -1 左 / 1 右）。
    var quickSlideDir by remember { mutableStateOf(0) }
    // 已按下（乐观显示中）的开关行：切换落定前，后台轮询/同步不覆盖它的显示。
    val quickPending = remember { mutableSetOf<Int>() }
    // 亮度持久化防抖任务（拖动/按住时每帧只改窗口亮度，停手 180ms 再落系统）。
    val quickBrightSave = remember { Ref<Job?>() }
    // Wi-Fi / 蓝牙二级页（与性能监控/性能选项同构：开关在二级页顶部，一级只显示连接状态 + ›）。
    var quickWifiSub by remember { mutableStateOf(false) }
    var quickWifiIndex by remember { mutableStateOf(0) }
    var quickBleSub by remember { mutableStateOf(false) }
    var quickBleIndex by remember { mutableStateOf(0) }
    var quickWifiDetail by remember { mutableStateOf(WifiDetail()) }
    var quickBleDetail by remember { mutableStateOf(BleDetail()) }


    var pendingCover by remember { mutableStateOf<String?>(null) }
    // chooseAvatar 定义在 openPick 之前，用一个前向引用转一手。
    val openPickRef = remember { mutableStateOf<((String) -> Unit)?>(null) }

    // 内置文件/目录选择器（替代系统 DocumentsUI，见 FilePickerOverlay.kt）
    var pickOpen by remember { mutableStateOf(false) }
    var pickMode by remember { mutableStateOf("") }
    var pickDir by remember { mutableStateOf(Environment.getExternalStorageDirectory()) }
    var pickEntries by remember { mutableStateOf<List<File>>(emptyList()) }
    var pickIndex by remember { mutableStateOf(0) }
    var pickError by remember { mutableStateOf<String?>(null) }

    // 使用说明书弹层：设置 → 使用说明 → A 查看；manualScroll 是窗口顶行。
    var manualOpen by remember { mutableStateOf(false) }
    var manualScroll by remember { mutableStateOf(0) }
    // 键处理走 Activity 全局路由：不依赖 Compose 焦点，侧边栏/弹层打开时也稳定
    // 注意：这些“可变引用”不能用 Compose 的 mutableStateOf——在组合期间写入的值对
    // Activity 按键回调里读到的快照不可见，会让按键路由永远停在第一帧的闭包上
    // （表现为设置/用户等捕获的普通值全部陈旧）。用普通对象持有，读写立即可见。
    val handleKeyRef = remember { Ref<(androidx.compose.ui.input.key.KeyEvent) -> Boolean>() }
    // 短按 HOME：退出快速设置。
    val homeShortPressRef = remember { Ref<() -> Unit>() }
    DisposableEffect(Unit) {
        // 只清自己装的 handler：组合重建时旧组合的 onDispose 可能晚到，不能把新装的抹掉。
        val mine: (android.view.KeyEvent) -> Boolean = { native ->
            // 可打印字符（软键盘/普通键盘输入框）不拦截，交给输入框自己。
            if (native.isPrintingKey && native.unicodeChar != 0) {
                false
            } else {
                handleKeyRef.value?.invoke(androidx.compose.ui.input.key.KeyEvent(native)) ?: false
            }
        }
        KeyRouter.handler = mine
        KeyRouter.homeShortPress = { homeShortPressRef.value?.invoke() }
        KeyRouter.armed = true
        KeyLog.write("ui install h=${System.identityHashCode(mine)}")
        onDispose {
            val stillMine = KeyRouter.handler === mine
            KeyLog.write("ui dispose stillMine=$stillMine")
            if (stillMine) {
                KeyRouter.handler = null
                KeyRouter.homeShortPress = null
                KeyRouter.openSettings = null
                KeyRouter.armed = false
            }
        }
    }
    var showAbout by remember { mutableStateOf(false) }
    // 换游戏确认：正在玩的游戏名 → 要启动的那一个；非空就说明弹窗在等用户
    var switchAsk by remember { mutableStateOf<Pair<String, GameEntry>?>(null) }
    var switchAskSel by remember { mutableStateOf(0) }
    /** 诊断结果弹层（Root 能力自检；null = 没弹）。 */
    var diagText by remember { mutableStateOf<String?>(null) }
    var diagTitle by remember { mutableStateOf("") }
    /** 1.0.289：启动失败弹窗（标题 + 原因）；非空就显示。 */
    var launchFailInfo by remember { mutableStateOf<Pair<String, String>?>(null) }
    /** 1.0.289：存档还原确认（游戏 + 宿主）。 */
    var saveRestoreAsk by remember { mutableStateOf<Pair<GameEntry, Host>?>(null) }
    /** 1.0.289：新游戏提示（扫描后发现比上次多出的游戏名）。 */
    var newGamesToast by remember { mutableStateOf<List<String>>(emptyList()) }
    /** 1.0.289：记住上次扫描到的游戏 key，用于发现新游戏（冷启动第一次不提示）。 */
    var knownGameKeys by remember { mutableStateOf<Set<String>?>(null) }
    /** 1.0.289：当前选中的主页卡片 key（重排时光标跟同一款游戏走）。 */
    var selectedHomeKey by remember { mutableStateOf<String?>(null) }
    /** 1.0.289：软件信息页的存档大小缓存 + 是否有备份（打开时异步测）。 */
    var saveSizeText by remember { mutableStateOf<String?>(null) }
    var saveHasBackup by remember { mutableStateOf(false) }
    /** 游玩统计弹层（true = 打开）；statsScroll 是窗口顶行。 */
    var statsOpen by remember { mutableStateOf(false) }
    var statsScroll by remember { mutableStateOf(0) }
    /** 存储与数据面板：打开时测一次占用，清理后重测。 */
    var storageOpen by remember { mutableStateOf(false) }
    var storageSel by remember { mutableStateOf(0) }
    var storageReport by remember { mutableStateOf<StorageReport?>(null) }

    /** 启动遮罩：从按 A 到宿主把画面接过去之前那段黑窗，由前端自己画「正在启动」。 */
    var launchOverlay by remember { mutableStateOf<LaunchOverlayState?>(null) }
    /** 还没把 intent 发出去的启动（遮罩最少显示那几百毫秒里）；null 表示已经在路上或没有。 */
    var launchJob by remember { mutableStateOf<Job?>(null) }
    /** 离线主机唤醒后等上线自动串流的轮询任务（HOME 回主页时取消）。 */
    var wakeWaitJob by remember { mutableStateOf<Job?>(null) }
    /** 取消尚未发出的启动（遮罩键盘/触摸取消、生命周期暂停统一入口）。 */
    fun cancelPendingLaunch() {
        launchJob?.cancel()
        launchJob = null
        launchOverlay = null
        LaunchCover.dismiss()
    }
    // 遮罩先于 startActivity 画出来，宿主窗口一出现就自然盖住它：所以 ON_PAUSE 不清遮罩
    // （宿主可能还没画完），等 ON_STOP 再清；若延迟中按 HOME 离开则取消还没发出的启动。
    // 15 秒都没被盖过去就当启动被吞了，也撤，别把主页一直盖着。B/BACK 取消遮罩（未发出则连带取消启动）。
    val launchLifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(launchLifecycle) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_PAUSE) {
                if (launchJob != null) cancelPendingLaunch()
            } else if (ev == Lifecycle.Event.ON_STOP) {
                launchJob?.cancel()
                launchJob = null
                launchOverlay = null
            }
        }
        launchLifecycle.addObserver(obs)
        onDispose { launchLifecycle.removeObserver(obs) }
    }
    LaunchedEffect(launchOverlay) {
        val shown = launchOverlay ?: return@LaunchedEffect
        delay(15_000)
        if (launchOverlay === shown) launchOverlay = null
    }


    // 解锁屏：只在「熄屏后再亮屏」时弹出（参照掌机/NS 主机的睡眠锁），冷启动、从游戏回到主页都不锁。
    // 按同一按键连续 N 次（N 可在 设置 → 显示与主题 → 解锁次数 调，默认 3）或点击空白处 N 次淡出解锁；
    // 熄屏走锁屏右下角「休眠」或电源菜单，B 不是熄屏键。
    var lockOpen by remember { mutableStateOf(false) }
    /** 这次锁屏是不是「熄屏后亮屏」唤出来的（未触发锁屏/解锁后会复位）。 */
    var lockByWake by remember { mutableStateOf(false) }
    /** 解锁后先"消音"：第一个按下的键连它的松开一起吃掉，之后立刻恢复正常。
     *  用"等松手"而不是固定时长：手指按着 A 时的余波一定是"按下+松开"，
     *  整段吃掉最稳；同时给个 1.5s 上限，避免松开事件丢了以后一直没反应。 */
    var unlockSilence by remember { mutableStateOf(false) }
    var unlockSilenceUntil by remember { mutableStateOf(0L) }
    /** 本次解锁是否需要消音：只有按键解锁（手指还按着）需要，触摸解锁不该吞下一个按键。 */
    var unlockSilenceOnFade by remember { mutableStateOf(true) }
    var lockCount by remember { mutableStateOf(0) }
    var lockKey by remember { mutableStateOf(-1) }
    var lockFade by remember { mutableStateOf(false) }
    /** 空闲时钟屏保是否显示中；任意键/触摸唤醒。 */
    var idleSaverOpen by remember { mutableStateOf(false) }
    val imeController = LocalSoftwareKeyboardController.current
    fun hideIme() {
        // Compose 的 SoftwareKeyboardController.hide() 对部分系统输入法收不动；
        // 传统 IMM + decorView 的 window token 是最兼容的隐藏方式，双保险都试。
        try {
            val imm = ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            val view = (ctx as? android.app.Activity)?.window?.decorView
            if (imm != null && view != null) {
                imm.hideSoftInputFromWindow(view.windowToken, 0)
            }
        } catch (e: Exception) {
        }
        try {
            imeController?.hide()
        } catch (e: Exception) {
        }
    }
    // 屏幕点亮时弹出解锁屏（冷启动不锁，只在熄屏再亮屏时触发）。
    LaunchedEffect(screenWakeTick.value) {
        if (screenWakeTick.value > 0) {
            // 消费掉这一次事件，避免 Activity/组合重建时把旧亮屏再补弹一次。
            screenWakeTick.value = 0
            if (settings.lockOnWake && !setupOpen) {
                lockOpen = true
                lockByWake = true
                lockCount = 0
                lockKey = -1
                lockFade = false
                quickOpen = false
                quickHudSub = false
                quickPerfSub = false
                quickWifiSub = false
                quickBleSub = false
            }
        }
    }
    // 第 3 次按键后的淡出计时，结束后真正解锁。
    LaunchedEffect(lockFade) {
        if (lockFade) {
            kotlinx.coroutines.delay(500)
            lockOpen = false
            lockCount = 0
            lockKey = -1
            lockFade = false
            lockByWake = false
            // 手指还按着 A 时会继续产生 repeat：解锁完的余波落到主页上，就会"点到背后的软件"
            // （把当前选中的游戏又启动一次）。只有按键解锁才需要静默；触摸解锁不吃下一个键。
            unlockSilence = unlockSilenceOnFade
            unlockSilenceUntil = if (unlockSilenceOnFade) {
                android.os.SystemClock.uptimeMillis() + 1500
            } else 0L
        }
    }
    /** 锁屏的一次按键（手柄键值或触摸 -100）：同键连续 N 次解锁（N = settings.unlockTaps）。 */
    fun lockPress(code: Int) {
        sfx.play(Slot.MOVE)
        if (lockFade) return
        if (code == lockKey) lockCount += 1 else {
            lockKey = code
            lockCount = 1
        }
        if (lockCount >= settings.unlockTaps.coerceIn(2, 5)) {
            unlockSilenceOnFade = code != -100
            lockFade = true
        }
    }

    // 主页 → +：软件信息弹层。Level 0 聚焦左侧分类，level 1
    // the rows on the right, exactly like 系统设置.
    var infoGame by remember { mutableStateOf<GameEntry?>(null) }
    /** An Android app added to home gets its own 软件信息 sheet; the two are mutually exclusive. */
    var infoApp by remember { mutableStateOf<AppInfo?>(null) }
    /** Real on-disk size of the sheet's app, read through root; null while counting. */
    var appSize by remember { mutableStateOf<String?>(null) }
    var infoLevel by remember { mutableStateOf(0) }
    var infoMenu by remember { mutableStateOf(0) }
    var infoRow by remember { mutableStateOf(0) }
    var infoBusy by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf("") }
    /** 启动参数编辑的目标游戏 key（storeEditField == "args" 时弹的就是参数编辑器）。 */
    var argsTargetKey by remember { mutableStateOf<String?>(null) }
    // 主页 → X：关闭正在运行软件的确认框。
    var closeOpen by remember { mutableStateOf(false) }
    var closeIndex by remember { mutableStateOf(1) }

    // 数据管理 → 清除数据 : destructive, so 取消 starts focused and the user must confirm.
    var clearDataOpen by remember { mutableStateOf(false) }
    var clearDataIndex by remember { mutableStateOf(0) }

    // 数据管理 → 卸载软件 : same pattern, root `pm uninstall` behind our own dialog — this
    // ROM's system uninstaller loses the package URI launched by shell, so we don't rely on it.
    var uninstallOpen by remember { mutableStateOf(false) }
    var uninstallIndex by remember { mutableStateOf(0) }

    // dock → 商店只走自更新：清单 → 比 versionCode → 下载 → 校验 → 系统安装器。
    var updOpen by remember { mutableStateOf(false) }
    var updKind by remember { mutableStateOf("check") } // check/avail/dl/latest/fail/perm
    var updManifest by remember { mutableStateOf<Updater.Manifest?>(null) }
    var updPct by remember { mutableStateOf(0) }
    var updErr by remember { mutableStateOf("") }
    var updSel by remember { mutableStateOf(0) }
    var updJob by remember { mutableStateOf<Job?>(null) }
    /** 失败发生在「检查清单」还是「下载/安装」阶段，用来区分错误标题与引导文案。 */
    var updFailStage by remember { mutableStateOf("check") }
    /** 更新说明正文的滚动位置：版本说明可能很长，用 ▲▼ 滚动查看。 */
    val updScrollState = rememberScrollState()
    /** 关于弹层正文滚动：长说明可上下滚动查看。 */
    val aboutScrollState = rememberScrollState()
    /** 当前用户弹层：点头像/设置里「当前用户」打开（改名、换头像、删除）。 */
    var userProfileOpen by remember { mutableStateOf(false) }
    var userProfileSel by remember { mutableStateOf(0) }
    /** 用户选择弹层（v1.0.267 恢复多用户）：主页头像（多用户时）/ 设置「切换用户」/ 冷启动。 */
    var userPickOpen by remember { mutableStateOf(false) }
    var userPickSel by remember { mutableStateOf(0) }
    /** 冷启动自动选人只弹一次。 */
    var bootUserAsked by remember { mutableStateOf(false) }
    /** 删除用户确认框：-1 = 未打开，否则用户下标；userDelIndex 0 取消 / 1 删除。 */
    var userDelAsk by remember { mutableStateOf(-1) }
    var userDelIndex by remember { mutableStateOf(0) }
    /** 预置头像选择弹层（v1.0.221）：0..11 = 预置网格，12 = 从相册选择，13 = 取消。 */
    var avatarPickOpen by remember { mutableStateOf(false) }
    var avatarPickSel by remember { mutableStateOf(0) }
    /** 配合 renameOpen：正在编辑的是 args / user_rename / app_rename。 */
    var storeEditField by remember { mutableStateOf("") }

    var clock by remember { mutableStateOf(nowClock()) }
    var battery by remember { mutableStateOf(100) }
    var charging by remember { mutableStateOf(false) }
    /** 设备是否带电池；false（无电池的盒子/电视）时主页右上角整组电池信息隐藏。 */
    var batteryPresent by remember { mutableStateOf(true) }

    /** Where a scan parks the icons it reads out of the dumps (`Nup.Info.icon`). */
    val iconDir = remember { File(ctx.filesDir, "icons") }

    var hosts by remember { mutableStateOf(Host.installed(ctx)) }
    // 使用说明分组第二行显示的版本串：版本名 + 版本类型（正式版 / 非 .test 包统一显示正式版）。
    val versionLabel = remember {
        val v = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "未知"
        } catch (e: Exception) {
            "未知"
        }
        val edition = if (ctx.packageName.endsWith(".test")) "测试版" else "正式版"
        "$v · $edition"
    }
    // Steam 封面后台下载受「联网获取封面」控制。
    SteamList.netEnabled = settings.netCover
    val extraHosts = remember(hosts) {
        buildList {
            if (SteamList.host(ctx) != null) add("DroidDeck")
            if (MoonlightList.isInstalled(ctx)) add("Moonlight 串流")
        }
    }
    val groups = remember(settings, hosts, versionLabel, games, apps, allFiles, rootStatus, extraHosts) {
        settingsGroups(settings, hosts, versionLabel, games, rootStatus, apps, extraHosts)
    }
    val rows = groups.getOrNull(setGroup)?.rows.orEmpty()
    LaunchedEffect(setGroup, rows.size) {
        if (setIndex > rows.lastIndex) setIndex = rows.lastIndex.coerceAtLeast(0)
    }

    // Both library columns live off one list, so moving an item between them is one preference.
    val libColumns = remember(
        games, apps, settings.kindOverride, settings.libHidden,
        settings.libSort, settings.lastPlayed, settings.playtime, settings.hostOverride,
    ) {
        libraryColumns(games, apps, settings)
    }
    val libItems = if (libTab == LibTab.GAMES) libColumns.first else libColumns.second
    val shownLib = remember(libItems, libTab, libLetter, libSearch) {
        val q = libSearch.trim()
        val filtered = if (q.isEmpty()) libItems.byLetter(libLetter)
        else libItems.filter { it.matchesSearch(q) }
        filtered.libraryOrder(libTab)
    }
    LaunchedEffect(libSearch) {
        libIndex = 0
    }
    // 1.0.293：搜索/筛选/重扫后列表变短时把光标收回到有效范围。
    LaunchedEffect(shownLib.size) {
        if (libIndex > shownLib.lastIndex) libIndex = shownLib.lastIndex.coerceAtLeast(0)
    }

    // The home row: every scanned game the user hasn't removed, then the Android apps they
    // added with 加入主页, in the order they were added. Games are on home by default — removing
    // one only hides it, so the row never collapses when the first pin arrives.
    // 1.0.286：按「最近游玩」排序（玩过的按 lastPlayed 新→旧在前，没玩过的保持扫描顺序在后）。
    val homeTiles = remember(games, apps, mlHosts, settings.homePins, settings.homeHidden, settings.libHidden, settings.homeOrder, settings.lastPlayed, settings.playtime, settings.gameNames) {
        computeHomeTiles(games, apps, settings, mlHosts)
    }
    // 游玩统计：有累计时长或上次游玩记录的游戏/串流游戏，按累计时长倒序（同长按上次游玩新到旧）。
    val statsList = remember(games, apps, settings.playtime, settings.lastPlayed, settings.gameNames) {
        computePlayStats(games, apps, settings)
    }

    // ---- 资料库批量管理：多选后加入主页 / 从主页隐藏 / 移出资料库（不删原文件） ----
    fun enterLibSelect(item: LibItem?) {
        libSelect = true
        libSel = if (item != null) setOf(item.key) else emptySet()
        sfx.play(Slot.MOVE)
    }

    fun toggleLibSel(item: LibItem) {
        libSel = if (item.key in libSel) libSel - item.key else libSel + item.key
        sfx.play(Slot.MOVE)
    }

    fun exitLibSelect() {
        libSelect = false
        libSel = emptySet()
        sfx.play(Slot.BACK)
    }

    fun batchPinLib() {
        if (libSel.isEmpty()) return
        val keys = libSel
        val all = (libColumns.first + libColumns.second).associateBy { it.key }
        val pinnedAppKeys = keys.filter { all[it] is LibItem.App }.toSet()
        Store.update { st ->
            val pins = st.homePins.toMutableList()
            for (k in pinnedAppKeys) if (k !in pins) pins.add(k)
            st.copy(
                homePins = pins,
                // 选中的本地游戏/应用都取消「从主页隐藏」，否则提示加入主页却仍被过滤掉
                homeHidden = st.homeHidden.filter { it !in keys },
                libHidden = st.libHidden.filter { it !in keys },
            )
        }
        toast(ctx, "已把 ${keys.size} 项加入主页")
        sfx.play(Slot.CONFIRM)
        exitLibSelect()
    }

    fun batchHideLib() {
        if (libSel.isEmpty()) return
        val keys = libSel
        val all = (libColumns.first + libColumns.second).associateBy { it.key }
        val hiddenKeys = keys.filter { k ->
            val it = all[k]
            it is LibItem.Game || (it is LibItem.App && it.a.isMoonlight)
        }.toSet()
        Store.update { st ->
            st.copy(
                homeHidden = (st.homeHidden + hiddenKeys).distinct(),
                homePins = st.homePins.filter { it !in keys },
            )
        }
        toast(ctx, "已从主页隐藏 ${keys.size} 项")
        sfx.play(Slot.CONFIRM)
        exitLibSelect()
    }

    fun batchRemoveLib() {
        if (libSel.isEmpty()) return
        val keys = libSel
        Store.update { st ->
            st.copy(
                libHidden = (st.libHidden + keys).distinct(),
                homePins = st.homePins.filter { it !in keys },
                homeHidden = st.homeHidden.filter { it !in keys },
            )
        }
        toast(ctx, "已移出资料库 ${keys.size} 项（原文件保留，可点「已隐藏 · 恢复」找回）")
        sfx.play(Slot.CONFIRM)
        exitLibSelect()
    }

    fun restoreLibHidden() {
        val n = Store.state.value.libHidden.size
        if (n == 0) return
        Store.update { it.copy(libHidden = emptyList()) }
        toast(ctx, "已恢复 $n 项到资料库")
        sfx.play(Slot.CONFIRM)
    }

    fun batchRefreshCovers() {
        if (libSel.isEmpty()) return
        val all = (libColumns.first + libColumns.second).associateBy { it.key }
        val ids = libSel.mapNotNull { (all[it] as? LibItem.Game)?.e?.titleId }
        if (ids.isEmpty()) {
            toast(ctx, "选中项里没有带标题 ID 的游戏封面")
            return
        }
        if (!settings.netCover) {
            toast(ctx, "「联网获取封面」已关闭：请先在 设置 → 联网与隐私 开启")
            return
        }
        if (settings.coverBase.isBlank()) {
            toast(ctx, "还没配置封面源地址（设置 → 联网与隐私）")
            return
        }
        AutoCovers.invalidate(ctx, ids)
        rescanRef?.invoke()
        toast(ctx, "正在刷新 ${ids.size} 个封面")
    }

    fun batchRescan() {
        rescanRef?.invoke()
        toast(ctx, "正在重新扫描资料库")
    }

    fun requestBatchUninstall() {
        if (libSel.isEmpty()) return
        val all = (libColumns.first + libColumns.second).associateBy { it.key }
        val keys = libSel.filter { key ->
            val a = (all[key] as? LibItem.App)?.a
            a != null && !a.isSteam && !a.isMoonlight
        }
        if (keys.isEmpty()) {
            toast(ctx, "选中项里没有可卸载的应用")
            return
        }
        batchUninstallKeys = keys
        batchUninstallSel = 0
        batchUninstallAsk = true
    }

    fun confirmBatchUninstall() {
        val keys = batchUninstallKeys
        batchUninstallAsk = false
        if (keys.isEmpty()) return
        val all = (libColumns.first + libColumns.second).associateBy { it.key }
        val targets = keys.mapNotNull { (all[it] as? LibItem.App)?.a }
        if (targets.isEmpty()) return
        if (!RootEnhance.uiReady()) {
            toast(ctx, "卸载软件：${RootCapability.requirement()}")
            exitLibSelect()
            return
        }
        sfx.play(Slot.CONFIRM)
        scope.launch {
            var ok = 0
            var failed = 0
            val doneKeys = mutableSetOf<String>()
            for (a in targets) {
                val done = withContext(Dispatchers.IO) {
                    SessionGuard.su("pm uninstall --user 0 ${a.pkg}")
                }
                if (done) {
                    ok++
                    doneKeys.add(a.key)
                } else {
                    failed++
                }
            }
            if (doneKeys.isNotEmpty()) {
                val keysDone = doneKeys
                Store.update { st ->
                    st.copy(
                        homePins = st.homePins.filter { it !in keysDone },
                        libHidden = st.libHidden.filter { it !in keysDone },
                    )
                }
                withContext(Dispatchers.IO) { apps = AppList.installed(ctx) }
            }
            toast(
                ctx,
                when {
                    failed == 0 -> "已卸载 $ok 个应用"
                    ok == 0 -> "卸载失败：${RootCapability.requirement()}"
                    else -> "已卸载 $ok 个，$failed 个失败"
                }
            )
            exitLibSelect()
        }
    }

    // The app drawer used to be the only place that filled `apps`; the 安卓软件 tab needs it too.
    LaunchedEffect(Unit) {
        // Steam 封面在后台下；下一批到货就重扫一次，卡片自动从图标换成海报。
        SteamList.onArtReady = {
            scope.launch {
                val fresh = withContext(Dispatchers.IO) { AppList.installed(ctx) }
                apps = fresh
            }
        }
        // Moonlight 主机（配对数据 + Desktop AppId）需要 root 只读私有缓存，放 IO 线程。
        withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) }
        apps = withContext(Dispatchers.IO) { AppList.installed(ctx) }
    }

    // 列表变短时把光标收回到有效范围。
    LaunchedEffect(mlHosts.size) {
        if (moonHostIndex > mlHosts.lastIndex) moonHostIndex = mlHosts.lastIndex.coerceAtLeast(0)
    }
    LaunchedEffect(hosts.size) {
        if (hostHubIndex > hosts.size) hostHubIndex = hosts.size.coerceAtLeast(0)
    }

    // 前台每 15 秒轻量探一次主机，处理 PC 开/关机但网络没变的情况；后台不探。
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            if (!UiIdle.foreground) continue
            if (MoonlightList.hosts.value.isEmpty()) continue
            withContext(Dispatchers.IO) { MoonlightList.probeHosts(ctx) }
        }
    }

    // DroidDeck 每 30 秒刷一次「前端文件」目录（装游戏会加文件，删游戏会删文件）。
    // 这里 2 秒看一次目录指纹，变了就重扫：卡片自动出现/消失，不用重启 launcher。
    LaunchedEffect(Unit) {
        var last = withContext(Dispatchers.IO) { SteamList.signature() }
        while (true) {
            delay(5000)
            if (!UiIdle.foreground) continue
            val sig = withContext(Dispatchers.IO) { SteamList.signature() }
            if (sig != last) {
                last = sig
                val fresh = withContext(Dispatchers.IO) { AppList.installed(ctx) }
                apps = fresh
            }
        }
    }

    // 时钟只精确到分钟：对齐到分钟边界再刷新，避免每秒唤醒一次。
    LaunchedEffect(Unit) {
        while (true) {
            clock = nowClock()
            val now = System.currentTimeMillis()
            delay(60_000L - (now % 60_000L) + 20L)
        }
    }

    // 电量/充电状态走系统广播实时刷新（粘性广播，插拔电源、电量变化都会推），8 秒轮询留作兜底
    DisposableEffect(ctx) {
        val recv = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val i = intent ?: return
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scaleB = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scaleB > 0) battery = level * 100 / scaleB
                batteryPresent = i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                // 本机实测：真在充电时广播里的 status 也常被写成 4(NOT_CHARGING)，
                // EXTRA_STATUS 不可靠；以「插着充电器」(plugged) 为准，状态栏闪电同口径。
                charging = plugged != 0 ||
                    st == BatteryManager.BATTERY_STATUS_CHARGING ||
                    st == BatteryManager.BATTERY_STATUS_FULL
            }
        }
        // 必须 RECEIVER_EXPORTED：ACTION_BATTERY_CHANGED 是系统保护广播，
        // 本机 NOT_EXPORTED 会被直接过滤收不到（同 MainActivity 的 ACTION_SCREEN_ON 接收器）。
        androidx.core.content.ContextCompat.registerReceiver(
            ctx, recv, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED
        )
        onDispose { runCatching { ctx.unregisterReceiver(recv) } }
    }

    LaunchedEffect(Unit) {
        while (true) {
            val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (i != null) {
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scaleB = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scaleB > 0) battery = level * 100 / scaleB
                batteryPresent = i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                // 本机实测：真在充电时广播里的 status 也常被写成 4(NOT_CHARGING)，
                // EXTRA_STATUS 不可靠；以「插着充电器」(plugged) 为准，状态栏闪电同口径。
                charging = plugged != 0 ||
                    st == BatteryManager.BATTERY_STATUS_CHARGING ||
                    st == BatteryManager.BATTERY_STATUS_FULL
            }
            allFiles = Environment.isExternalStorageManager()
            // Apps come and go behind the launcher's back; re-ask every so often.
            hosts = Host.installed(ctx, fresh = true)
            delay(8000)
        }
    }

    /** 1.0.286：始终扫前端自己创建的共享目录 + 用户手动添加的扫描目录（不再猜宿主默认 ROM 目录）。 */
    fun effectiveRoots(): List<String> {
        SharedGames.ensure()
        val roots = mutableListOf(SharedGames.DIR)
        for (r in Store.state.value.roots) if (r !in roots) roots.add(r)
        return roots
    }

    /** A title renamed in 软件信息 replaces the scanned name everywhere, even after a re-scan. */
    fun withNames(list: List<GameEntry>): List<GameEntry> = list.map { e ->
        settings.gameNames[e.key]?.takeIf { it.isNotBlank() }?.let { e.copy(name = it) } ?: e
    }

    /**
     * 封面优先级：用户自设封面（settings.covers，UI 层优先取）> 手填封面源缓存（AutoCovers）>
     * 本地容器图标（e.iconPath，扫描时从 NUP/NX/明文 NSP·XCI 读出的图标）> 默认占位。Steam 公开接口只用于 DroidDeck 游戏（SteamList）。
     */
    fun withCovers(list: List<GameEntry>): List<GameEntry> = withNames(list).map { e ->
        AutoCovers.cached(ctx, e.titleId)?.let { e.copy(iconPath = it.absolutePath) } ?: e
    }

    /** 一次扫描的摘要（根目录、候选数、命中数、跳过原因、耗时），写进启动与扫描日志。 */
    fun scanSummary(st: ScanStats): String =
        "roots=${st.roots.joinToString("; ")} | files=${st.filesSeen} | matched=${st.matched} | " +
            "skipped=${st.skipped.entries.joinToString(", ") { "${it.key}=${it.value}" }} | ${st.durationMs}ms"

    /** 把最近一次扫描摘要追加到 scan.log；没有扫描记录时什么也不做。 */
    fun logScan() {
        Library.lastScan?.let { ScanLog.write(ctx, "scan", scanSummary(it)) }
    }

    /** 1.0.290：统一落扫描结果；发现比上次多出的游戏时给个提示（冷启动首次不提示）。
     *  扫描根目录可读时，空结果也要照常应用（游戏被移走后主页/资料库同步消失）；
     *  只有存储暂时不可用（根目录都读不到）才保留旧列表。 */
    fun applyScanned(scanned: List<GameEntry>) {
        // 1.0.293：按标题 ID 把旧路径留下的记录迁到当前路径 key（同一款游戏换目录不丢封面/改名/参数/隐藏/排序）。
        val before = Store.state.value
        val rekeyed = before.rekeyByTitleIds(scanned)
        if (rekeyed != before) Store.update { it.rekeyByTitleIds(scanned) }
        val identity: (GameEntry) -> String = { g -> g.titleId?.let { "tid:${it.uppercase()}" } ?: g.key }
        val prev = knownGameKeys
        // 所有扫描根目录都必须存在且可列出；目录存在但权限被撤销（listFiles 返回 null）时
        // 不把空扫描结果当成“游戏都删了”，避免把现有主页/资料库清空。
        val rootsOk = effectiveRoots().all { r ->
            val d = File(r)
            d.isDirectory && runCatching { d.listFiles() }.getOrNull() != null
        }
        val applied = scanned.isNotEmpty() || games.isEmpty() || rootsOk
        if (applied) {
            knownGameKeys = scanned.map(identity).toSet()
            games = scanned
            val added = scanned.filter { prev != null && identity(it) !in prev!! }
            if (prev != null && added.isNotEmpty()) {
                val names = added.map { it.name }
                newGamesToast = names
            }
        }
        if (libIndex > games.lastIndex) libIndex = games.lastIndex.coerceAtLeast(0)
    }

    LaunchedEffect(settings.roots, settings.hostOverride, hosts) {
        val seq = scanSeq.incrementAndGet()
        loading = true
        val scanned = withCovers(Library.scan(effectiveRoots(), settings.hostOverride, iconDir, ctx.assets, hosts))
        if (seq != scanSeq.get()) {
            loading = false
            return@LaunchedEffect
        }
        logScan()
        applyScanned(scanned)
        loading = false
        if (settings.netCover && AutoCovers.fetchMissing(ctx, scanned.mapNotNull { it.titleId }, settings.coverBase)) {
            if (seq == scanSeq.get()) games = withCovers(scanned)
        }
    }

    // 1.0.285：每次回到前台（含从 Peanuts 等宿主按 HOME 回来）静默重扫一次，不闪 loading、不播提示音；
    // 宿主里刚 build 完 / 刚拷进来的游戏立刻出现在主页，不用手动点「重新扫描」。
    val foregroundTickState = remember { mutableStateOf(0) }
    KeyRouter.onForeground = { foregroundTickState.value += 1 }
    LaunchedEffect(foregroundTickState.value) {
        if (foregroundTickState.value == 0) return@LaunchedEffect
        kotlinx.coroutines.delay(250)
        val seq = scanSeq.incrementAndGet()
        val cur = Store.state.value
        val scanned = withCovers(Library.scan(effectiveRoots(), cur.hostOverride, iconDir, ctx.assets, hosts))
        if (seq != scanSeq.get()) return@LaunchedEffect
        logScan()
        // 存储暂不可用（如 USB 挂载切换）时扫描可能为空，不拿空列表把现有主页清掉。
        applyScanned(scanned)
        if (cur.netCover && AutoCovers.fetchMissing(ctx, scanned.mapNotNull { it.titleId }, cur.coverBase)) {
            if (seq == scanSeq.get()) games = withCovers(scanned)
        }
        // 从 Moonlight 回来 / 刚配对完 / 刚改过地址：自动刷新串流主机。
        withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) }
    }

    // 1.0.289：网络恢复时自动补一次缺的封面（之前断网没拉到的封面，联网后不用等下次重扫）。
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                // 网络恢复：重新探测 Moonlight 主机（离线磁贴自动回来）。
                scope.launch {
                    delay(200)
                    withContext(Dispatchers.IO) { MoonlightList.probeHosts(ctx) }
                }
                // 回调只注册一次，不能捕获首次组合时的 settings；每次读最新的 Store 状态。
                val cur = Store.state.value
                if (!cur.netCover) return
                scope.launch {
                    val ids = games.mapNotNull { it.titleId }
                    if (ids.isEmpty()) return@launch
                    val changed = withContext(Dispatchers.IO) { AutoCovers.fetchMissing(ctx, ids, cur.coverBase) }
                    if (changed) {
                        val seq = scanSeq.incrementAndGet()
                        val scanned = withContext(Dispatchers.IO) {
                            val s = Store.state.value
                            Library.scan(effectiveRoots(), s.hostOverride, iconDir, ctx.assets,
                                hosts = Host.installed(ctx))
                        }
                        if (seq == scanSeq.get()) games = withCovers(scanned)
                    }
                }
            }

            override fun onLost(network: android.net.Network) {
                scope.launch {
                    delay(200)
                    withContext(Dispatchers.IO) { MoonlightList.probeHosts(ctx) }
                }
            }
        }
        try {
            cm?.registerDefaultNetworkCallback(cb)
        } catch (_: Exception) {
        }
        onDispose {
            try {
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
            }
        }
    }

    // 1.0.286：前端一直停在前台时也盯着扫描目录的变化（宿主/电脑拷进来的新游戏），
    // 每 5 秒比一次目录签名（目录/文件 mtime + 文件大小），变了就静默重扫。
    LaunchedEffect(settings.roots, hosts) {
        // 1.0.289：只比对目录本身的修改时间，不再逐个文件统计；目录数超过 200 时降到 20 秒一次。
        suspend fun signature(): Pair<String, Int> = withContext(Dispatchers.IO) {
            val sb = StringBuilder()
            var dirs = 0
            fun walk(f: File, depth: Int) {
                if (++dirs > 300) return
                sb.append(f.name).append(':').append(f.lastModified()).append(';')
                if (depth >= 2) return
                val kids = try { f.listFiles() } catch (_: Exception) { null } ?: return
                for (k in kids.sortedBy { it.name }) {
                    if (k.isDirectory) walk(k, depth + 1)
                }
            }
            for (r in effectiveRoots()) {
                val d = File(r)
                if (d.isDirectory) walk(d, 0)
            }
            sb.toString().hashCode().toString() to dirs
        }
        var lastSig = signature()
        while (true) {
            val period = if (lastSig.second > 200) 20_000L else 5000L
            delay(period)
            if (!UiIdle.foreground) continue
            val nowSig = signature()
            if (nowSig.first == lastSig.first) continue
            lastSig = nowSig
            val seq = scanSeq.incrementAndGet()
            val cur = Store.state.value
            val scanned = withCovers(Library.scan(effectiveRoots(), cur.hostOverride, iconDir, ctx.assets, hosts))
            if (seq != scanSeq.get()) continue
            logScan()
            applyScanned(scanned)
            if (cur.netCover && AutoCovers.fetchMissing(ctx, scanned.mapNotNull { it.titleId }, cur.coverBase)) {
                if (seq == scanSeq.get()) games = withCovers(scanned)
            }
        }
    }

    // Removing games on the 主页管理 page can shrink the home row under the cursor.
    // 1.0.289：重排（最近游玩变化 / 手动排序）后光标跟同一款游戏走，不跳到别的卡上。
    LaunchedEffect(homeTiles) {
        val want = selectedHomeKey
        if (want != null) {
            val ni = homeTiles.indexOfFirst { it.key == want }
            if (ni >= 0) tileIndex = ni
        }
        if (tileIndex > homeTiles.lastIndex) tileIndex = homeTiles.lastIndex.coerceAtLeast(0)
    }

    // 按键处理跑在组合之外（由 Activity 转发），局部函数引用会被 Compose 缓存，
    // 直接捕获 homeTiles 会永远停在首次组合的空列表——用稳定 State 中转，保证读到最新值。
    val homeTilesLive = remember { mutableStateOf<List<HomeTile>>(emptyList()) }
    val settingsLive = remember { mutableStateOf(settings) }
    val groupsLive = remember { mutableStateOf<List<SettingsGroup>>(emptyList()) }
    val rowsLive = remember { mutableStateOf<List<SettingRow>>(emptyList()) }
    val shownLibLive = remember { mutableStateOf<List<LibItem>>(emptyList()) }
    LaunchedEffect(homeTiles) { homeTilesLive.value = homeTiles }
    // 光标移动（手柄/触摸）与重排后都同步选中卡 key，供重排时跟随。
    LaunchedEffect(tileIndex, homeTiles) {
        homeTiles.getOrNull(tileIndex)?.let { selectedHomeKey = it.key }
    }
    LaunchedEffect(settings, hosts, setGroup, shownLib, apps, games, allFiles, rootStatus, extraHosts) {
        settingsLive.value = settings
        val g = settingsGroups(settings, hosts, versionLabel, games, rootStatus, apps, extraHosts)
        groupsLive.value = g
        rowsLive.value = g.getOrNull(setGroup)?.rows.orEmpty()
        shownLibLive.value = shownLib
    }

    fun openDetail(e: GameEntry) {
        sfx.play(Slot.CONFIRM)
        val key = e.key
        pinItem = null
        detailGame = e
        detailParts = emptyList()
        detailIndex = 0
        detailScanning = true
        page = Page.DETAIL
        scope.launch {
            if (e.exportOnly) {
                if (detailGame?.key == key) detailScanning = false
                return@launch
            }
            val parts: List<DetailPart> = withContext(Dispatchers.IO) {
                try {
                    val f = File(e.path)
                    // 容器里的包表：NUP 与 NX 各自读，归一成 DetailPart。
                    val packed: List<DetailPart> = when (e.format) {
                        DumpFormat.NUP -> Nup.read(f)?.parts?.map {
                            DetailPart(
                                it.kind,
                                "%016X".format(it.titleId),
                                it.versionText,
                                it.size,
                            )
                        }.orEmpty()
                        DumpFormat.NX -> Nx.read(f)?.parts?.map {
                            DetailPart(
                                it.kind,
                                it.contentId?.let { c -> "%016X".format(c) }
                                    ?: (if (it.kind == Nup.ADDON) null else e.titleId),
                                it.versionLabel,
                                0L,
                                standalone = it.standalone,
                            )
                        }.orEmpty()
                        DumpFormat.NSP, DumpFormat.XCI -> Nsp.read(f)?.parts?.map {
                            DetailPart(it.kind, it.titleId, it.versionText, it.size)
                        }.orEmpty()
                        else -> emptyList()
                    }
                    // 零散更新/DLC：扫游戏所在文件夹（含一级子文件夹），按标题 ID 规则认领。
                    val loose: List<DetailPart> = e.titleId?.let { tid ->
                        f.parentFile?.let { dir ->
                            Sniff.looseFor(tid, dir, e.path).map {
                                DetailPart(it.kind, it.titleId, null, it.size, it.path)
                            }
                        }
                    }.orEmpty()
                    packed + loose
                } catch (err: Exception) {
                    emptyList()
                }
            }
            if (detailGame?.key == key) {
                detailParts = parts
                detailScanning = false
            }
        }
    }

    /** 系统删除确认的目标 URI：确认期间媒体列表变化也按 URI 移除，不按可能已错位的索引。 */
    var albumPendingDeleteUri by remember { mutableStateOf<Uri?>(null) }
    /** 系统删除确认的结果回到这里：成功就把这张从列表里拿掉。 */
    val albumDelete = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        val targetUri = albumPendingDeleteUri
        albumPendingDeleteUri = null
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            val victim = if (targetUri != null) albumShots.firstOrNull { it.uri == targetUri }
            else albumShots.getOrNull(albumIndex)
            val uri = victim?.uri ?: targetUri
            if (uri != null) {
                albumShots = albumShots.filterNot { it.uri == uri }
                albumRaw = albumRaw.filterNot { it.uri == uri }
                if (albumIndex > albumShots.lastIndex) albumIndex = albumShots.lastIndex.coerceAtLeast(0)
                if (albumViewing > albumShots.lastIndex) albumViewing = albumShots.lastIndex.coerceAtLeast(-1)
                toast(ctx, "已删除")
            }
        }
    }

    /** 相册：按名字说的那三个动作。 */
    fun albumAction(action: String) {
        val shot = albumShots.getOrNull(if (albumViewing >= 0) albumViewing else albumIndex) ?: return
        sfx.play(Slot.BACK)
        when (action) {
            "share" -> {
                albumMenu = false
                try {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = if (shot.isVideo) "video/*" else "image/*"
                        putExtra(Intent.EXTRA_STREAM, shot.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(Intent.createChooser(send, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    toast(ctx, "这台机器没有可用的分享应用")
                }
            }
            "delete" -> {
                albumMenu = false
                scope.launch {
                    // 已经拿到「所有文件访问」时直接删；删不动再退回系统的删除确认弹窗。
                    val deleted = withContext(Dispatchers.IO) {
                        try {
                            ctx.contentResolver.delete(shot.uri, null, null) > 0
                        } catch (e: Exception) {
                            false
                        }
                    }
                    if (deleted) {
                        albumShots = albumShots.filterNot { it.uri == shot.uri }
                        albumRaw = albumRaw.filterNot { it.uri == shot.uri }
                        if (albumIndex > albumShots.lastIndex) albumIndex = albumShots.lastIndex.coerceAtLeast(0)
                        if (albumViewing > albumShots.lastIndex) albumViewing = albumShots.lastIndex.coerceAtLeast(-1)
                        toast(ctx, "已删除")
                    } else {
                        val sender = Gallery.deleteRequest(ctx, shot)
                        if (sender == null) {
                            toast(ctx, "这张删不了（系统相册没给权限）")
                        } else {
                            albumPendingDeleteUri = shot.uri
                            albumDelete.launch(
                                androidx.activity.result.IntentSenderRequest.Builder(sender).build()
                            )
                        }
                    }
                }
            }
            "cancel" -> {
                albumMenu = false
            }
        }
    }

    /** 视频：交给系统播放器（内置 WebView 播不了文件）。 */
    fun albumPlay(shot: Gallery.Shot) {
        sfx.play(Slot.CONFIRM)
        try {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(shot.uri, "video/*")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            toast(ctx, "这台机器没有能播视频的应用")
        }
    }

    /** 排序 / 筛选（相册页眉「新到舊 ▾｜全部（14）」）：重排可见列表并把光标收回第一格。 */
    fun applyAlbumView() {
        val list = albumRaw.filter {
            (albumPickAvatar || albumFilter == 0 || (albumFilter == 1 && !it.isVideo) || (albumFilter == 2 && it.isVideo)) &&
                (albumStorage == 0 || (albumStorage == 1 && !it.external) || (albumStorage == 2 && it.external)) &&
                (!albumPickAvatar || !it.isVideo)
        }
        albumShots = if (albumSortNewest) list.sortedByDescending { it.taken } else list.sortedBy { it.taken }
        albumIndex = 0
        if (albumViewing > albumShots.lastIndex) albumViewing = -1
    }

    /** 选择面板的 8 行：0/1 排序，2/3/4 类型，5/6/7 存储；A 或点行应用后关闭。 */
    fun pickAlbumSel(i: Int) {
        sfx.play(Slot.CONFIRM)
        when (i) {
            0 -> albumSortNewest = true
            1 -> albumSortNewest = false
            2 -> albumFilter = 0
            3 -> albumFilter = 1
            4 -> albumFilter = 2
            5 -> albumStorage = 0
            6 -> albumStorage = 1
            7 -> albumStorage = 2
        }
        albumSelOpen = false
        applyAlbumView()
    }

    fun openAlbum(pickAvatar: Boolean = false) {
        albumPickAvatar = pickAvatar
        page = Page.ALBUM
        albumViewing = -1
        albumSelOpen = false
        albumMenu = false
        albumLoading = true
        albumIndex = 0
        scope.launch {
            albumRaw = Gallery.load(ctx)
            applyAlbumView()
            albumLoading = false
        }
    }

    fun openApps() {
        sfx.play(Slot.CONFIRM)
        // 资料库「安卓软件」页与设置的「查找软件（安卓软件）」统一进入同一份安卓软件列表（Dock 没有独立入口）。
        page = Page.LIBRARY
        libTab = LibTab.APPS
        libLetter = null
        libSearch = ""
        libSelect = false
        libSel = emptySet()
        libIndex = 0
        scope.launch {
            apps = withContext(Dispatchers.IO) { AppList.installed(ctx) }
        }
    }

    // 相册页存续期间监听 MediaStore 变化：拍新图、删图、下载后自动刷新，无需退出重进。
    DisposableEffect(page) {
        if (page != Page.ALBUM) return@DisposableEffect onDispose {}
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scope.launch {
                    val fresh = withContext(Dispatchers.IO) { Gallery.load(ctx) }
                    albumRaw = fresh
                    applyAlbumView()
                }
            }
        }
        try {
            ctx.contentResolver.registerContentObserver(
                MediaStore.Files.getContentUri("external"), true, observer
            )
        } catch (e: Exception) {
        }
        onDispose {
            try {
                ctx.contentResolver.unregisterContentObserver(observer)
            } catch (e: Exception) {
            }
        }
    }

    fun rescan() {
        sfx.play(Slot.CONFIRM)
        scope.launch {
            loading = true
            val seq = scanSeq.incrementAndGet()
            val cur = Store.state.value
            val scanned = withCovers(Library.scan(effectiveRoots(), cur.hostOverride, iconDir, ctx.assets, hosts))
            if (seq != scanSeq.get()) {
                loading = false
                return@launch
            }
            logScan()
            applyScanned(scanned)
            loading = false
            if (cur.netCover && AutoCovers.fetchMissing(ctx, scanned.mapNotNull { it.titleId }, cur.coverBase)) {
                if (seq == scanSeq.get()) games = withCovers(scanned)
            }
            withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) }
            apps = withContext(Dispatchers.IO) { AppList.installed(ctx) }
            if (storageOpen) {
                val report = withContext(Dispatchers.IO) { StorageUsage.measure(ctx, games, effectiveRoots()) }
                storageReport = report
            }
        }
    }
    rescanRef = { rescan() }

    /** 1.0.289：启动失败弹窗（明确原因 + 后续入口）。 */
    fun showLaunchFail(title: String, reason: String) {
        launchOverlay = null
        launchFailInfo = title to reason
    }

    /** 真正启动一次：先亮启动遮罩，停留一小段让用户看清，再把游戏交给宿主。 */
    fun startGame(e: GameEntry, host: Host) {
        sfx.play(Slot.LAUNCH)
        val tid = e.titleId
        // 宿主库条目但没有标题 ID 契约：不用遮罩，直接退回宿主主页。
        if (e.exportOnly && (tid == null || host.titleIdExtra == null)) {
            toast(ctx, "这件只在 ${host.label} 的库里；已打开 ${host.label}，请在里面准备或启动")
            GameLauncher.openHome(ctx, host)
            return
        }
        val state = LaunchOverlayState(
            e.name, settings.covers[e.key] ?: e.iconPath, host.label, "按 B 关闭遮罩",
        )
        // Peanuts / Banana 会在自己的 GameActivity 里再铺一层启动封面（StartCover）。
        // 通过系统级悬浮遮罩把整个宿主启动期盖住，直到第一帧或宿主回到需要用户操作的页面。
        if ((host.id == "peanuts" || host.id == "banana") && LaunchCover.show(
                ctx,
                LaunchCoverSpec(
                    name = state.name,
                    cover = state.cover,
                    hostLabel = host.label,
                    cancelHint = state.cancelHint,
                    dark = settings.dark,
                    uiScale = settings.uiScale,
                    fontScale = settings.fontScale,
                ),
                onCancel = { cancelPendingLaunch() },
            )
        ) {
            launchJob?.cancel()
            launchJob = null
            launchOverlay = null
            if (e.exportOnly) {
                val args = Args.resolve(settings.gameArgs[e.key], settings.hostArgs[host.id])
                if (GameLauncher.launchTitleId(ctx, host, tid!!, args)) {
                    Store.markPlayed(e)
                    Store.noteLaunch(e.key)
                    Store.markRunning(e.key, host.packages)
                    Liveness.launched()
                    LaunchCover.watch(ctx, host.packages, tid)
                } else {
                    LaunchCover.dismiss()
                    toast(ctx, "这件只在 ${host.label} 的库里；已打开 ${host.label}，请在里面准备或启动")
                    GameLauncher.openHome(ctx, host)
                }
                return
            }
            val userArgs = Args.resolve(settings.gameArgs[e.key], settings.hostArgs[host.id])
            if (GameLauncher.launch(ctx, e, host, userArgs)) {
                Store.markPlayed(e)
                Store.noteLaunch(e.key)
                Store.markRunning(e.key, host.packages)
                Liveness.launched()
                LaunchCover.watch(ctx, host.packages, e.titleId)
            } else {
                LaunchCover.dismiss()
                val why = GameLauncher.lastError
                showLaunchFail(
                    "启动失败",
                    "「${e.name}」交给 ${host.label} 启动失败：${why?.take(160) ?: "宿主没有接住启动请求"}"
                )
            }
            return
        }
        launchJob?.cancel()
        launchOverlay = state
        launchJob = scope.launch {
            // 先让遮罩真正画到屏幕上并停留约 0.3s（宿主起得快时否则一帧都看不到）；
            // 之后把 intent 发出去，遮罩留着替启动器窗口挡到宿主接管（ON_STOP）。
            delay(300)
            launchJob = null
            // 宿主库条目：本机没有游戏文件，只能把标题 ID 交给宿主，由宿主自己去找游戏；
            // 宿主还没接住就退回它的主页，让用户在里面准备（和以前「去宿主准备」一个意思）。
            if (e.exportOnly) {
                val args = Args.resolve(settings.gameArgs[e.key], settings.hostArgs[host.id])
                if (GameLauncher.launchTitleId(ctx, host, tid!!, args)) {
                    Store.markPlayed(e)
                    Store.noteLaunch(e.key)
                    Store.markRunning(e.key, host.packages)
                    Liveness.launched()
                } else {
                    launchOverlay = null
                    toast(ctx, "这件只在 ${host.label} 的库里；已打开 ${host.label}，请在里面准备或启动")
                    GameLauncher.openHome(ctx, host)
                }
                return@launch
            }
            // 按下 A 的那一声：qlaunch 的长音，不是短促的按钮确认音。
            // 启动参数：每游戏的覆盖优先，其次宿主级默认；合成引擎负责去重与安全规则。
            val userArgs = Args.resolve(settings.gameArgs[e.key], settings.hostArgs[host.id])
            if (GameLauncher.launch(ctx, e, host, userArgs)) {
                Store.markPlayed(e)
                Store.noteLaunch(e.key)
                // P4-1：另存一份不消费的运行记录，主页据此画「正在游玩」；结算逻辑不受影响。
                Store.markRunning(e.key, host.packages)
                Liveness.launched()
            } else {
                val why = GameLauncher.lastError
                showLaunchFail(
                    "启动失败",
                    "「${e.name}」交给 ${host.label} 启动失败：${why?.take(160) ?: "宿主没有接住启动请求"}"
                )
            }
        }
    }

    /** 解析这台机器上该用哪个宿主；被拦下的情况这里已经弹过提示，返回 null。 */
    fun hostFor(e: GameEntry): Host? {
        val wanted = settings.hostOf(e)
        // The app a game wants may not be on this device any more; anything installed of the same
        // family will do, and only when nothing at all is installed is there a real problem.
        val base = Host.fallbackFor(ctx, wanted)
        if (base == null) {
            showLaunchFail("没有可用的宿主", "这台机器上没有安装 ${wanted.label}，无法运行 ${e.format.label} 游戏。请先安装 ${wanted.label} 后再回来启动。")
            ScanLog.write(ctx, "launch", "launch SKIP ${e.name.replace('\n', ' ')} | reason=没有安装任何宿主（${e.format.label}）")
            return null
        }
        // 能力表把关：只有能打开这个文件形态的宿主才负责启动。
        // 自动选的宿主若是确定不支持，就换成装了的、能开的；用户手动指定的宿主尊重选择，
        // 但确定不兼容时先说一声再试。谁也读不了就直接拦下，不浪费一次必然失败的启动。
        val manual = settings.hostOverride[e.key] != null
        val host = when {
            Caps.canLaunch(e, base) -> base
            manual -> base
            else -> Host.installed(ctx).firstOrNull { Caps.prefers(e, it) }
                ?: Host.installed(ctx).firstOrNull { Caps.canLaunch(e, it) }
        }
        when {
            host == null -> {
                showLaunchFail("没有可用的宿主", "已安装的宿主都不支持打开发 ${e.format.label} 文件。请在「设置 → 宿主与数据」检查已装宿主，或在游戏菜单里指定其他宿主。")
                ScanLog.write(
                    ctx, "launch",
                    "launch SKIP ${e.name.replace('\n', ' ')} | reason=没有已安装宿主能打开 ${e.format.label}"
                )
                return null
            }
            host.id != base.id -> toast(ctx, "${base.label} 读不了 ${e.format.label}，改用 ${host.label}")
            !Caps.canLaunch(e, host) -> toast(ctx, "${host.label} 可能读不了 ${e.format.label}，仍尝试启动")
        }
        return host
    }

    fun launch(e: GameEntry) {
        // 1.0.289：文件不在了直接说清楚（移动/删除了），别等到宿主启动失败。
        if (!e.exportOnly && e.path.isNotBlank() && !File(e.path).exists()) {
            showLaunchFail("找不到游戏文件", "「${e.name}」的文件已经不在原来的位置（可能被移动或删除了）：${e.path}\n请回到主页重新扫描，或检查扫描目录。")
            return
        }
        val host = hostFor(e) ?: return
        val running = Store.runningOrNull()
        // P4-2：这一局就是本机正在跑的那一个 → 把它的任务栈提上来，不重启。
        // 只有真找到它的任务才算数；进程已被杀 / 任务已被清时 Resume 返回 false，照旧启动。
        if (running?.key == e.key) {
            sfx.play(Slot.LAUNCH)
            scope.launch {
                val back = withContext(Dispatchers.IO) { Resume.bringToFront(ctx, host) }
                if (back) {
                    SessionGuard.mark(ctx, host.packages, "emu")
                } else {
                    startGame(e, host)
                }
            }
            return
        }
        // 换游戏：这一局还没退出就要被顶掉，先问一句。
        // 判死交给存活检测，这里只要「有记录」就提示——宁可多问一次，也别默默把没存档的进度删了。
        if (running != null) {
            switchAsk = (games.firstOrNull { it.key == running.key }?.name ?: "另一个游戏") to e
            switchAskSel = 0
            return
        }
        startGame(e, host)
    }

    /** 换游戏确认框的「关闭并开始」：结束上一局后启动目标。弹窗按钮和手柄 A 键共用。 */
    fun confirmSwitch() {
        val target = switchAsk?.second ?: return
        sfx.play(Slot.CONFIRM)
        switchAsk = null
        scope.launch {
            val host = hostFor(target) ?: return@launch
            // 宿主同一时刻通常只跑一个游戏：先把上一局的进程结束、并等它真的
            // 从 /proc 里消失，否则 am start 只会把旧的那一局顶回前台，新游戏起不来。
            val prev = Store.runningOrNull()
            if (prev != null && prev.key != target.key) {
                val done = SessionGuard.stopAndWait(ctx, prev.pkgs)
                if (!done) toast(ctx, "没能结束上一个游戏，启动可能失败")
            }
            startGame(target, host)
        }
    }

    // ---- pickers ------------------------------------------------------------

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val path = withContext(Dispatchers.IO) { Store.importFont(ctx, uri) }
                if (path == null) {
                    toast(ctx, "这个字体读不出来")
                } else {
                    Store.update { it.copy(fontPath = path) }
                    toast(ctx, "字体已启用")
                }
            }
        }
    }

    // 换机用的配置备份：导出 zip / 导入 zip（导入后重启生效）
    val exportCfgPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val r = withContext(Dispatchers.IO) { ConfigBackup.export(ctx, uri) }
                toast(ctx, r.message)
            }
        }
    }
    val importCfgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val r = withContext(Dispatchers.IO) { ConfigBackup.import(ctx, uri) }
                toast(ctx, r.message)
            }
        }
    }

    fun saveCoverFromUri(key: String, uri: Uri) {
        val prefix = "cv" + Math.abs(key.hashCode()).toString(16) + "_"
        val name = prefix + System.currentTimeMillis()
        scope.launch {
            val path = withContext(Dispatchers.IO) {
                val p = Store.importImage(ctx, uri, "covers", name)
                if (p != null) {
                    // 清掉同一游戏的旧封面文件（新路径带时间戳，图片缓存才会刷新）
                    File(ctx.filesDir, "covers").listFiles()
                        ?.filter { it.isFile && it.name.startsWith(prefix) && it.name != File(p).name }
                        ?.forEach { it.delete() }
                }
                p
            }
            if (path != null) Store.update { it.copy(covers = it.covers + (key to path)) }
            else toast(ctx, "这张图读不出来，换一张试试")
        }
    }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val key = pendingCover
        pendingCover = null
        if (uri != null && key != null) saveCoverFromUri(key, uri)
    }

    /** 把相册里的某张图片设为当前用户头像（压到 512 的 jpg 存 files/avatars/u_<id>_<时间戳>.jpg）。
     *  每次换图用新文件名：路径变了 Compose 才会重绘，Coil 也不会命中旧的内存缓存。 */
    fun setAvatarFromUri(uri: Uri) {
        val user = settings.users.getOrNull(settings.current)
        if (user == null) {
            toast(ctx, "当前用户不存在")
            return
        }
        val targetId = user.id
        val oldPath = user.avatar
        scope.launch {
            val newKey = "u_" + targetId + "_" + System.currentTimeMillis()
            val path = withContext(Dispatchers.IO) {
                Store.importImage(ctx, uri, "avatars", newKey)
            }
            if (path != null) {
                Store.update { s ->
                    val idx = s.users.indexOfFirst { it.id == targetId }
                    if (idx >= 0) s.copy(users = s.users.toMutableList().also {
                        it[idx] = it[idx].copy(avatar = path)
                    }) else s
                }
                // 只有没有任何用户再引用旧头像时才删除文件。
                val stillUsed = Store.state.value.users.any { it.avatar == oldPath }
                if (!oldPath.isNullOrEmpty() && oldPath != path && !stillUsed) {
                    withContext(Dispatchers.IO) { runCatching { File(oldPath).delete() } }
                }
                toast(ctx, "头像已更新")
            } else {
                toast(ctx, "这张图读不出来，换一张试试")
            }
        }
    }

    /** 打开相册并进入「选择头像」模式：只列图片；点图/A 先预览，预览里再按 A 设为头像。 */
    fun openAlbumForAvatar() {
        openAlbum(pickAvatar = true)
    }

    /** 相册选头像模式的确认：把当前预览的图片设为头像并回到主页。 */
    fun confirmAvatarShot(shot: Gallery.Shot?) {
        if (shot == null || shot.isVideo) return
        sfx.play(Slot.CONFIRM)
        setAvatarFromUri(shot.uri)
        albumPickAvatar = false
        albumViewing = -1
        page = Page.HOME
    }

    // 用户头像：压到 512 的 jpg 存在 files/avatars/u_<id>.jpg，主页左上角与用户页都读它。
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) setAvatarFromUri(uri)
    }

    // 头像选择弹层里的确定动作：0..11 预置头像，12 转到系统相册，13 取消。
    // 写进 Store 的是 "preset:NN" 字符串，跟着 nickname 一起被配置备份带走。
    val chooseAvatar: (Int) -> Unit = { i ->
        val pickedKey = if (i in 0 until presetAvatarCount) presetAvatarKey(i) else null
        when {
            pickedKey != null -> {
                Store.update { s ->
                    if (s.current in s.users.indices) {
                        s.withUser(s.current, s.users[s.current].copy(avatar = pickedKey))
                    } else s
                }
                avatarPickOpen = false
                toast(ctx, "头像已更新")
            }
            i == avatarPickAlbumIndex -> {
                avatarPickOpen = false
                // 进相册选头像时连用户卡片一起关掉，否则卡片会盖在相册上，还得先取消。
                userProfileOpen = false
                openAlbumForAvatar()
            }
            else -> {
                avatarPickOpen = false
            }
        }
    }

    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val path = uri?.let { treeUriToPath(it) }
        if (path == null) {
            toast(ctx, "这个目录读不出路径，换个文件夹试试")
        } else {
            Store.update { s -> if (s.roots.contains(path)) s else s.copy(roots = s.roots + path) }
        }
    }

    // ---- 内置文件选择器 -----------------------------------------------------

    fun pickAllowed(f: File, mode: String): Boolean = when (mode) {
        "font" -> f.isFile && (f.name.lowercase().endsWith(".ttf") ||
            f.name.lowercase().endsWith(".otf") || f.name.lowercase().endsWith(".ttc"))
        "cover", "avatar" -> f.isFile && f.name.substringAfterLast('.', "").lowercase() in
            setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")
        "import_cfg" -> f.isFile && f.name.lowercase().endsWith(".zip")
        "export_cfg", "tree", "soundpack" -> f.isDirectory
        "sfx_move", "sfx_confirm", "sfx_back" ->
            f.isFile && f.name.substringAfterLast('.', "").lowercase() in setOf("wav", "ogg", "mp3", "m4a", "flac")
        else -> true
    }

    fun pickTitle(mode: String): String = when (mode) {
        "font" -> "选择字体文件"
        "cover" -> "选择封面图片"
        "avatar" -> "选择头像图片"
        "tree" -> "选择扫描目录"
        "export_cfg" -> "导出配置到目录"
        "import_cfg" -> "选择配置备份"
        "soundpack" -> "选择音效包文件夹"
        "sfx_move" -> "选择移动音效"
        "sfx_confirm" -> "选择确认音效"
        "sfx_back" -> "选择返回音效"
        else -> "选择文件"
    }

    fun pickDirLabel(mode: String): String = when (mode) {
        "tree" -> "选此目录"
        "export_cfg" -> "导出到这里"
        "soundpack" -> "导入此文件夹"
        else -> "打开 / 确定"
    }

    fun pickLoad(dir: File) {
        pickDir = dir
        pickIndex = 0
        pickError = null
        val list = try {
            dir.listFiles()
                ?.filter { if (it.isDirectory) !it.name.startsWith(".") else pickAllowed(it, pickMode) }
                ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        pickEntries = list
        if (list.isEmpty() && (pickMode == "tree" || pickMode == "export_cfg" || pickMode == "soundpack")) pickIndex = -1
        if (list.isEmpty()) {
            pickError = if (Environment.isExternalStorageManager()) {
                // 选目录的模式只列子文件夹，所以「空」其实是「没有子文件夹」；别让用户以为目录里真没东西。
                if (pickMode == "tree" || pickMode == "export_cfg" || pickMode == "soundpack") "这里没有子文件夹，可以直接点「${pickDirLabel(pickMode)}」" else "这个目录没有可用文件"
            } else {
                "无法读取目录：请先在「设置 → 所有文件访问权限」里授权"
            }
        }
        Store.update { it.copy(recentDir = dir.absolutePath) }
    }

    fun openPick(mode: String) {
        sfx.play(Slot.CONFIRM)
        pickMode = mode
        pickOpen = true
        val recent = settings.recentDir?.let { File(it) }?.let { d ->
            // 之前的版本可能把 .thumbnails 之类隐藏目录记成最近目录，往上找到可见目录。
            var cur = d
            while (cur.name.startsWith(".") && cur.parentFile != null) cur = cur.parentFile!!
            cur.takeIf { it.isDirectory && it.canRead() }
        }
        pickLoad(recent ?: Environment.getExternalStorageDirectory())
    }
    openPickRef.value = { m -> openPick(m) }

    fun pickGoUp() {
        val parent = pickDir.parentFile
        if (parent != null && parent.exists()) pickLoad(parent)
    }

    fun pickFile(mode: String, f: File) {
        val uri = Uri.fromFile(f)
        when (mode) {
            "font" -> scope.launch {
                val path = withContext(Dispatchers.IO) { Store.importFont(ctx, uri) }
                if (path == null) toast(ctx, "这个字体读不出来") else {
                    Store.update { it.copy(fontPath = path) }
                    toast(ctx, "字体已启用")
                }
            }
            "cover" -> {
                val key = pendingCover
                pendingCover = null
                if (key != null) saveCoverFromUri(key, uri)
            }
            "avatar" -> setAvatarFromUri(uri)
            "import_cfg" -> scope.launch {
                val r = withContext(Dispatchers.IO) { ConfigBackup.import(ctx, uri) }
                toast(ctx, r.message)
            }
            "sfx_move", "sfx_confirm", "sfx_back" -> {
                val slot = mode.removePrefix("sfx_")
                scope.launch {
                    val path = withContext(Dispatchers.IO) { Store.importSound(ctx, uri, slot) }
                    if (path == null) {
                        toast(ctx, "这个音频读不出来")
                    } else {
                        Store.update { s ->
                            when (slot) {
                                "move" -> s.copy(sfxMove = path)
                                "confirm" -> s.copy(sfxConfirm = path)
                                else -> s.copy(sfxBack = path)
                            }
                        }
                        toast(ctx, "音效已替换")
                    }
                }
            }
        }
    }

    fun pickConfirm(f: File) {
        if (f.isDirectory) {
            pickLoad(f)
        } else if (pickAllowed(f, pickMode)) {
            pickOpen = false
            pickFile(pickMode, f)
        }
    }

    fun pickChooseDir() {
        when (pickMode) {
            "tree" -> {
                pickOpen = false
                val path = pickDir.absolutePath
                Store.update { s -> if (s.roots.contains(path)) s else s.copy(roots = s.roots + path) }
                toast(ctx, "已添加扫描目录：$path")
            }
            "export_cfg" -> {
                pickOpen = false
                val file = File(pickDir, "droidhand-config-${System.currentTimeMillis() / 1000}.zip")
                scope.launch {
                    val r = withContext(Dispatchers.IO) { ConfigBackup.export(ctx, Uri.fromFile(file)) }
                    toast(ctx, if (r.ok) "配置已导出：${file.absolutePath}" else r.message)
                }
            }
            "soundpack" -> {
                pickOpen = false
                scope.launch {
                    val taken = withContext(Dispatchers.IO) { Store.importSoundPack(ctx, pickDir) }
                    toast(ctx, if (taken > 0) "已导入 $taken 个音效" else "没有找到 move / confirm / back 音效文件")
                }
            }
        }
    }

    fun openGallery() {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            toast(ctx, "没有可用的相册应用")
        }
    }

    fun setHost(e: GameEntry, host: Host?) {
        Store.update { s ->
            val m = s.hostOverride.toMutableMap()
            if (host == null) m.remove(e.key) else m[e.key] = host.id
            s.copy(hostOverride = m)
        }
    }

    // ---- Moonlight 主机管理 ---------------------------------------------------
    fun openHostsHub() {
        hostHubIndex = hostHubIndex.coerceIn(0, hosts.size.coerceAtLeast(0))
        page = Page.HOSTS
        scope.launch { withContext(Dispatchers.IO) { MoonlightList.probeHosts(ctx) } }
    }

    fun openMoonlightHosts(
        fromHosts: Boolean = true,
        selectUuid: String? = null,
        backTo: Page = if (fromHosts) Page.HOSTS else Page.SETTINGS,
    ) {
        sfx.play(Slot.CONFIRM)
        moonBackPage = backTo
        if (selectUuid != null) {
            val idx = mlHosts.indexOfFirst { it.uuid == selectUuid }
            if (idx >= 0) moonHostIndex = idx
        }
        moonHostIndex = moonHostIndex.coerceIn(0, (mlHosts.size - 1).coerceAtLeast(0))
        moonFocus = 0
        moonActionIndex = 0
        page = Page.MOONLIGHT
        scope.launch { withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) } }
    }

    fun moonActionsFor(host: MoonlightList.Host?): List<MoonlightAction> =
        buildMoonlightActions(
            host = host,
            installed = MoonlightList.isInstalled(ctx),
            homeHidden = host != null && host.key in settings.homeHidden,
            remoteUrl = settings.remoteWakeUrl,
            remoteToken = settings.remoteWakeToken,
        )

    fun runMoonlightAction(id: String) {
        val host = mlHosts.getOrNull(moonHostIndex.coerceIn(0, (mlHosts.size - 1).coerceAtLeast(0)))
        when (id) {
            "open_lib" -> {
                if (host == null) return
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { MoonlightList.openLibrary(ctx, host.uuid) }
                    if (!ok) toast(ctx, "打不开 Moonlight 应用库（未安装、未配对或需要 Root 增强）")
                }
            }
            "refresh" -> {
                val h = host
                scope.launch {
                    toast(ctx, withContext(Dispatchers.IO) { MoonlightList.syncOrRefresh(ctx, h) })
                }
            }
            "open_app" -> {
                if (!MoonlightList.openApp(ctx)) toast(ctx, "打不开 Moonlight")
            }
            "wake" -> {
                val h = host ?: return
                val url = settings.remoteWakeUrl
                val token = settings.remoteWakeToken
                scope.launch {
                    val err = withContext(Dispatchers.IO) { MoonlightList.wakeHost(ctx, h.uuid, url, token) }
                    toast(ctx, err ?: "正在唤醒 ${h.label}")
                }
            }
            "rewake" -> {
                val h = host ?: return
                val url = settings.remoteWakeUrl
                val token = settings.remoteWakeToken
                scope.launch {
                    val err = withContext(Dispatchers.IO) { MoonlightList.resendWake(ctx, h.uuid, url, token) }
                    toast(ctx, err ?: "已重发唤醒包")
                }
            }
            "cancel_wake" -> {
                val h = host ?: return
                MoonlightList.cancelWake(h.uuid)
                toast(ctx, "已取消唤醒")
            }
            "toggle_home_host" -> {
                val h = host ?: return
                val hide = h.key !in settings.homeHidden
                Store.update { st ->
                    st.copy(homeHidden = if (hide) (st.homeHidden + h.key).distinct() else st.homeHidden - h.key)
                }
                toast(ctx, if (hide) "已从主页隐藏「${h.label}」" else "已在主页显示「${h.label}」")
            }
            "wake_url" -> {
                renameDraft = settings.remoteWakeUrl
                storeEditField = "ml_wake_url"
                argsTargetKey = null
                renameOpen = true
            }
            "wake_token" -> {
                renameDraft = settings.remoteWakeToken
                storeEditField = "ml_wake_token"
                argsTargetKey = null
                renameOpen = true
            }
            "test_wake" -> {
                val h = host
                scope.launch {
                    val err = withContext(Dispatchers.IO) {
                        MoonlightList.testRemoteWake(ctx, settings.remoteWakeUrl, settings.remoteWakeToken, h?.mac)
                    }
                    toast(ctx, err ?: "远程唤醒请求已发送")
                }
            }
        }
    }

    // 顶层弹层是否打开。与 handleKey 同一处判定，避免各处各写一遍漏掉新弹层。
    val modalUpNow = lockOpen || closeOpen || clearDataOpen || uninstallOpen || batchUninstallAsk || updOpen ||
        storageOpen || manualOpen || statsOpen || userPickOpen || userDelAsk >= 0 || userProfileOpen || avatarPickOpen || powerOpen || quickOpen || renameOpen || pickOpen ||
        showAbout || setupOpen || launchOverlay != null || idleSaverOpen || albumSelOpen || albumMenu ||
        albumViewing >= 0 || albumPickAvatar || libSelect ||
        infoGame != null || infoApp != null || menuGame != null || menuApp != null ||
        pinItem != null || switchAsk != null || launchFailInfo != null || saveRestoreAsk != null ||
        diagText != null

    /** 关掉自更新弹框并取消还在跑的检查/下载。 */
    fun closeUpdate() {
        updJob?.cancel()
        updJob = null
        updOpen = false
    }

    // 短按 HOME / 系统 HOME 键：面板开着先收起；其余任何页面/弹层一律回到前端主页。
    // （锁屏和首启向导不在这里跳过，避免按 HOME 绕过。）
    fun goHomeFromAnywhere() {
        val changed = page != Page.HOME || modalUpNow
        quickOpen = false
        quickHudSub = false
        quickPerfSub = false
        quickWifiSub = false
        quickBleSub = false
        closeOpen = false
        clearDataOpen = false
        uninstallOpen = false
        batchUninstallAsk = false
        closeUpdate()
        storageOpen = false
        manualOpen = false
        statsOpen = false
        userPickOpen = false
        userDelAsk = -1
        userProfileOpen = false
        avatarPickOpen = false
        powerOpen = false
        if (renameOpen) {
            hideIme()
            storeEditField = ""
            argsTargetKey = null
        }
        renameOpen = false
        cancelPendingLaunch()
        wakeWaitJob?.cancel()
        wakeWaitJob = null
        padPressed.clear()
        lastPadKey = null
        quickSlideDir = 0
        pickOpen = false
        showAbout = false
        infoGame = null
        infoApp = null
        menuGame = null
        menuApp = null
        pinItem = null
        switchAsk = null
        launchFailInfo = null
        saveRestoreAsk = null
        diagText = null
        idleSaverOpen = false
        albumMenu = false
        albumSelOpen = false
        albumViewing = -1
        albumPickAvatar = false
        detailGame = null
        detailBackToInfo = null
        libSelect = false
        libSel = emptySet()
        page = Page.HOME
        zone = Zone.TILES
        if (changed) KeyLog.write("ui HOME -> front page")
    }

    fun activateSetting(row: SettingRow) {
        when {
            row.action == "export_cfg" -> {
                openPick("export_cfg")
                return
            }
            row.action == "import_cfg" -> {
                openPick("import_cfg")
                return
            }
            row.action == "soundpack" -> {
                openPick("soundpack")
                return
            }
            row.action == "sfx_move" -> {
                openPick("sfx_move")
                return
            }
            row.action == "sfx_confirm" -> {
                openPick("sfx_confirm")
                return
            }
            row.action == "sfx_back" -> {
                openPick("sfx_back")
                return
            }
        }
        sfx.play(Slot.CONFIRM)
        when (row.action) {
            "sfx_on" -> {
                val next = !settings.sfxOn
                Store.update { it.copy(sfxOn = next) }
                toast(ctx, if (next) "音效已开启" else "音效已关闭")
            }
            "sfx_reset" -> {
                Store.clearSounds()
                toast(ctx, "已恢复内置音效")
            }
            "lock_on_wake" -> {
                val on = !settings.lockOnWake
                Store.update { it.copy(lockOnWake = on) }
                toast(ctx, if (on) "已开启：熄屏后再亮屏时锁屏" else "已关闭：亮屏时不再弹出锁屏")
            }
            "unlock_taps" -> {
                val next = nextStep(settings.unlockTaps, UNLOCK_TAPS_STEPS)
                Store.update { it.copy(unlockTaps = next) }
                toast(ctx, "解锁需按同一按键或点击屏幕 $next 次")
            }
            "idle_saver" -> {
                val next = nextStep(settings.idleSaverMin, IDLE_SAVER_STEPS)
                Store.update { it.copy(idleSaverMin = next) }
                toast(ctx, if (next == 0) "已关闭空闲屏保" else "无操作 ${next} 分钟后进入时钟屏保")
            }
            "sleep_timer" -> {
                val next = nextStep(settings.sleepTimerMin, SLEEP_TIMER_STEPS)
                Store.update { it.copy(sleepTimerMin = next) }
                toast(ctx, if (next == 0) "已关闭自动熄屏" else "无操作 ${next} 分钟后自动熄屏")
            }
            "root_enhance" -> {
                val on = !settings.rootEnhance
                Store.update { it.copy(rootEnhance = on) }
                if (!on) {
                    PerfHudService.stop(ctx)
                    HomeKeyMonitor.stop()
                    MoonlightList.clearHosts("需要开启 Root 增强（设置 → 系统与高级）后读取 Moonlight 主机")
                    toast(ctx, "已关闭 Root 增强：仅使用基础功能，不再调用 su")
                } else {
                    toast(ctx, "已开启 Root 增强：正在请求 Root 授权，请在系统弹窗中允许…")
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { RootEnhance.request() }
                        if (ok) {
                            withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) }
                            HomeKeyMonitor.start { KeyRouter.homeShortPress?.invoke() }
                            toast(ctx, "Root 增强已启用")
                        } else {
                            toast(ctx, "未获得 Root 授权，继续使用基础模式")
                        }
                    }
                }
            }
            "root_permission" -> {
                if (!settings.rootEnhance) {
                    toast(ctx, "请先开启 Root 增强，再请求 Root 授权")
                } else {
                    toast(ctx, "正在请求 Root 授权，请在系统弹窗中允许…")
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { RootEnhance.request() }
                        if (ok) {
                            withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) }
                            HomeKeyMonitor.start { KeyRouter.homeShortPress?.invoke() }
                            toast(ctx, "Root 已授权，增强功能已启用")
                        } else {
                            toast(ctx, "未获得 Root 授权，继续使用基础模式")
                        }
                    }
                }
            }
            "root_check" -> {
                diagTitle = "Root 能力自检"
                scope.launch {
                    val text = withContext(Dispatchers.IO) {
                        if (settings.rootEnhance) RootEnhance.recheck()
                        RootCapability.diagnose()
                    }
                    diagText = text
                }
            }
            "font" -> openPick("font")
            "font_clear" -> {
                Store.update { it.copy(fontPath = null) }
                toast(ctx, "已回到内置 MiSans")
            }
            "home_fx" -> Store.update { it.copy(homeFx = !it.homeFx) }
            "glass_on" -> {
                Store.update { it.copy(glassOn = !it.glassOn) }
            }
            "lock_gear" -> {
                Store.update { it.copy(lockGear = !it.lockGear) }
            }
            "dark" -> Store.update { it.copy(dark = !it.dark) }
            "net_cover" -> {
                val on = !settings.netCover
                Store.update { it.copy(netCover = on) }
                toast(ctx, if (on) "已开启：扫描/刷新后自动获取封面" else "已关闭：不再自动联网获取封面")
            }
            "net_intro" -> {
                val on = !settings.netIntro
                Store.update { it.copy(netIntro = on) }
                toast(ctx, if (on) "已开启：打开游戏信息时自动获取简介" else "已关闭：不再自动联网获取简介")
            }
            "storage" -> {
                storageSel = 0
                storageOpen = true
                storageReport = null
                scope.launch {
                    val report = withContext(Dispatchers.IO) { StorageUsage.measure(ctx, games, effectiveRoots()) }
                    storageReport = report
                }
            }
            "ui_scale" -> Store.update { it.copy(uiScale = nextScale(it.uiScale)) }
            "font_scale" -> Store.update { it.copy(fontScale = nextScale(it.fontScale)) }
            "manual_open" -> {
                manualScroll = 0
                manualOpen = true
            }
            "play_stats" -> {
                statsScroll = 0
                statsOpen = true
            }
            "add_root" -> openPick("tree")
            "allfiles" -> openAllFilesPage(ctx)
            "rescan" -> rescan()
            "shared_dir" -> toast(ctx, "共享游戏目录：${SharedGames.DIR}（Peanuts / Banana / DroidDeck 自动建子目录；其他游戏可直接放入或自建目录）")
            "autokill" -> {
                val on = !settings.autoKillHost
                Store.update { it.copy(autoKillHost = on) }
                toast(ctx, if (on) "已开启：回到前端时结束宿主" else "已关闭：宿主会留在后台")
            }
            "version" -> toast(ctx, versionLabel)
            "pad_test" -> {
                page = Page.PAD
                padPressed.clear()
                lastPadKey = null
            }
            "user_avatar" -> {
                avatarPickSel = avatarPickIndex(settings.users.getOrNull(settings.current)?.avatar)
                avatarPickOpen = true
            }
            "user_switch" -> {
                userPickSel = settings.current
                userPickOpen = true
            }
            "user_add" -> {
                userPickOpen = false
                storeEditField = "user_add"
                argsTargetKey = null
                renameDraft = ""
                renameOpen = true
            }
            "user_profile" -> {
                userProfileSel = 0
                userProfileOpen = true
            }
            "kill_now" -> {
                SessionGuard.stopAllNow(ctx)
                // P4-1：用户亲手清了后台，徽标必须立刻消失（SessionGuard.stop 里也会清一次）。
                Store.clearRunning()
                Liveness.observed.value = false
                scope.launch {
                    val n = withContext(Dispatchers.IO) { SessionGuard.installedHostPackages(ctx).size }
                    toast(ctx, if (n == 0) "没有检测到宿主" else "正在结束 $n 个宿主进程")
                }
            }
            "emus" -> {
                scope.launch {
                    val fresh = withContext(Dispatchers.IO) { Host.installed(ctx, fresh = true) }
                    hosts = fresh
                    toast(
                        ctx,
                        if (fresh.isEmpty()) "没有检测到宿主 App"
                        else fresh.joinToString("、") { "${it.label}（${it.pkg}）" }
                    )
                }
            }
            "update_url" -> {
                renameDraft = settings.updateUrl
                storeEditField = "update_url"
                argsTargetKey = null
                renameOpen = true
            }
            "cover_base" -> {
                renameDraft = settings.coverBase
                storeEditField = "cover_base"
                argsTargetKey = null
                renameOpen = true
            }
            "about" -> showAbout = true
            "apps" -> openApps()
            "default_home" -> openHomeSettingsPage(ctx)
            "home" -> goHomeFromAnywhere()
            "root" -> {
                // 1.0.288：row.value 是显示文案（「按 A 删除」），真实路径在 id 里（root:<路径>）。
                val path = row.id.removePrefix("root:")
                if (path.isNotEmpty()) {
                    Store.update { it.copy(roots = it.roots - path) }
                    setIndex = setIndex.coerceIn(0, (rows.size - 2).coerceAtLeast(0))
                    toast(ctx, "已移除扫描目录：$path")
                }
            }
        }
    }

    /** 首启向导收尾：记下已看过；openManual = 直接跳到 设置 → 使用说明 → 使用说明书。 */
    fun finishSetup(openManual: Boolean) {
        setupOpen = false
        setupStep = 0
        setupSel = 0
        Store.update { it.copy(firstRunSeen = true) }
        if (openManual) {
            val mi = groups.indexOfFirst { it.id == "manual" }
            if (mi >= 0) setGroup = mi
            setIndex = 0
            setLevel = 0
            manualScroll = 0
            manualOpen = true
            page = Page.SETTINGS
        }
    }

    /** 清理存储面板第 i 项；仅可清理项生效，完成后重测占用。 */
    fun storagePick(i: Int) {
        val rep = storageReport ?: return
        val item = rep.items.getOrNull(i) ?: return
        if (!item.clearable) {
            toast(ctx, "「${item.title}」不是缓存，不能在这里清理")
            return
        }
        scope.launch {
            val freed = withContext(Dispatchers.IO) { StorageUsage.clear(ctx, item.key, games) }
            toast(
                ctx,
                if (freed > 0) "已清理${item.title}，释放 ${StorageUsage.fmtBytes(freed)}"
                else "${item.title} 没有可清理的文件"
            )
            val report = withContext(Dispatchers.IO) { StorageUsage.measure(ctx, games, effectiveRoots()) }
            storageReport = report
            // 宿主图标缓存清掉后立刻重扫重建，免得主页卡片空着。
            if (item.key == "icons" && freed > 0) rescan()
        }
    }

    /** 激活电源菜单当前高亮行。 */
    fun activatePower(level: Int, index: Int) {
        sfx.play(Slot.CONFIRM)
        // Rows: level 0 = [休眠, 电源选项, 取消]; level 1 = [休眠, 重新启动, 关闭电源, 取消]
        val rows = if (level == 0) {
            listOf("sleep", "options", "cancel")
        } else {
            listOf("sleep", "reboot", "shutdown", "cancel")
        }
        when (rows.getOrNull(index)) {
            "options" -> {
                powerLevel = 1
                powerIndex = 0
            }
            "sleep" -> {
                powerOpen = false
                scope.launch {
                    val r = PowerCtl.sleep(ctx)
                    if (r.isFailure) toast(ctx, r.exceptionOrNull()?.message ?: "休眠失败")
                }
            }
            "reboot" -> {
                powerOpen = false
                scope.launch {
                    val r = PowerCtl.reboot()
                    if (r.isFailure) toast(ctx, r.exceptionOrNull()?.message ?: "重启失败")
                }
            }
            "shutdown" -> {
                powerOpen = false
                scope.launch {
                    val r = PowerCtl.shutdown()
                    if (r.isFailure) toast(ctx, r.exceptionOrNull()?.message ?: "关机失败")
                }
            }
            else -> {
                powerOpen = false
            }
        }
    }

    /** 启动一个 AppInfo：普通应用直接打开；Moonlight 串流游戏走封面遮罩 + 启动等待。 */
    fun launchApp(a: AppInfo) {
        if (!a.isMoonlight) {
            if (!AppList.launch(ctx, a.pkg)) {
                toast(ctx, "打不开这个软件")
            } else {
                // 普通应用 / DroidDeck Steam 游戏也记最近游玩与时长，统计口径与主页一致。
                Store.markPlayedKey(a.key)
                Store.noteLaunch(a.key)
            }
            return
        }
        sfx.play(Slot.LAUNCH)
        val cover = settings.covers[a.key] ?: a.artPath
        val hostLabel = listOfNotNull("Moonlight", a.moonlightHostName?.takeIf { it.isNotBlank() })
            .joinToString(" · ")
        val state = LaunchOverlayState(a.label, cover, hostLabel, "按 B 关闭遮罩")
        val spec = LaunchCoverSpec(
            name = a.label,
            cover = cover,
            hostLabel = hostLabel,
            cancelHint = state.cancelHint,
            dark = settings.dark,
            uiScale = settings.uiScale,
            fontScale = settings.fontScale,
        )
        if (LaunchCover.show(ctx, spec, onCancel = { cancelPendingLaunch() })) {
            launchJob?.cancel()
            launchJob = null
            launchOverlay = null
            launchJob = scope.launch {
                delay(250)
                launchJob = null
                if (AppList.launch(ctx, a.pkg)) {
                    recordMoonlightLaunch(a)
                    LaunchCover.watchStream(ctx, listOf(a.moonlightPkg ?: "com.limelight.unofficialA"))
                } else {
                    LaunchCover.dismiss()
                    showLaunchFail("启动失败", "打不开「${a.label}」：Moonlight 未安装或没有接住请求")
                }
            }
            return
        }
        // 没有悬浮窗权限时回退到启动器自己的窗口内遮罩。
        launchJob?.cancel()
        launchOverlay = state
        launchJob = scope.launch {
            delay(300)
            launchJob = null
            if (AppList.launch(ctx, a.pkg)) {
                recordMoonlightLaunch(a)
            } else {
                launchOverlay = null
                showLaunchFail("启动失败", "打不开「${a.label}」：Moonlight 未安装或没有接住请求")
            }
        }
    }

    /** 启动一台 Moonlight 主机的 Desktop 串流（设备磁贴点击 / 唤醒后自动调用）。 */
    fun launchStreamHost(host: MoonlightList.Host) {
        sfx.play(Slot.LAUNCH)
        // 加载页使用当前树屋封面（在线白天 / 离线夜晚），和主页磁贴保持一致。
        val cover = streamCoverFile(ctx, host.online)
        val state = LaunchOverlayState(host.label, cover, "Moonlight 串流", "按 B 关闭遮罩")
        val spec = LaunchCoverSpec(
            name = host.label,
            cover = cover,
            hostLabel = "Moonlight 串流",
            cancelHint = state.cancelHint,
            dark = settings.dark,
            uiScale = settings.uiScale,
            fontScale = settings.fontScale,
        )
        if (LaunchCover.show(ctx, spec, onCancel = { cancelPendingLaunch() })) {
            launchJob?.cancel()
            launchJob = null
            launchOverlay = null
            launchJob = scope.launch {
                delay(250)
                launchJob = null
                val (h, appId) = resolveDesktopApp(ctx, host)
                if (appId == null) {
                    LaunchCover.dismiss()
                    showLaunchFail("找不到 Desktop 应用", "请到 主机管理 → 打开 Moonlight 应用列表，让 Moonlight 拉取一次应用列表后重试")
                } else if (MoonlightList.launchDesktop(ctx, h, appId)) {
                    LaunchCover.watchStream(ctx, listOf(MoonlightList.installedPackage(ctx) ?: "com.limelight.unofficialA"))
                } else {
                    LaunchCover.dismiss()
                    showLaunchFail("启动失败", "打不开串流：Moonlight 未安装或没有接住请求")
                }
            }
            return
        }
        // 没有悬浮窗权限时回退到启动器自己的窗口内遮罩。
        launchJob?.cancel()
        launchOverlay = state
        launchJob = scope.launch {
            delay(300)
            launchJob = null
            val (h, appId) = resolveDesktopApp(ctx, host)
            if (appId == null) {
                launchOverlay = null
                showLaunchFail("找不到 Desktop 应用", "请到 主机管理 → 打开 Moonlight 应用列表，让 Moonlight 拉取一次应用列表后重试")
            } else if (!MoonlightList.launchDesktop(ctx, h, appId)) {
                launchOverlay = null
                showLaunchFail("启动失败", "打不开串流：Moonlight 未安装或没有接住请求")
            }
        }
    }

    /** 串流设备磁贴：唤醒中 → 取消；在线 → 进串流；离线 → 唤醒并等上线自动串流。 */
    fun activateStreamTile(host: MoonlightList.Host) {
        if (host.waking) {
            sfx.play(Slot.BACK)
            MoonlightList.cancelWake(host.uuid)
            toast(ctx, "已取消唤醒")
            return
        }
        if (host.online) {
            launchStreamHost(host)
            return
        }
        sfx.play(Slot.CONFIRM)
        val url = settings.remoteWakeUrl
        val token = settings.remoteWakeToken
        wakeWaitJob?.cancel()
        wakeWaitJob = scope.launch {
            val err = withContext(Dispatchers.IO) { MoonlightList.wakeHost(ctx, host.uuid, url, token) }
            if (err != null) {
                toast(ctx, err)
                return@launch
            }
            toast(ctx, "正在唤醒 ${host.label}…")
            while (true) {
                delay(1000)
                val h = MoonlightList.findHost(host.uuid) ?: break
                if (h.online) {
                    launchStreamHost(h)
                    break
                }
                if (!h.waking) {
                    h.wakeError?.let { toast(ctx, it) }
                    break
                }
            }
        }
    }

    /** A/确认 starts whatever kind of tile is selected; both columns share the key. */
    fun launchItem(item: LibItem) {
        sfx.play(Slot.CONFIRM)
        when (item) {
            is LibItem.Game -> launch(item.e)
            is LibItem.App -> launchApp(item.a)
        }
    }

    /** The +/Y "选项" action: put the selected tile in the other column, and remember it. */
    fun setKind(item: LibItem, kind: LibKind) {
        sfx.play(Slot.CONFIRM)
        // Back in its natural column: drop the override rather than storing a no-op entry.
        Store.update {
            val next = if (kind == item.defaultKind) it.kindOverride - item.key
            else it.kindOverride + (item.key to kind.name)
            it.copy(kindOverride = next)
        }
        menuGame = null
        menuApp = null
        toast(ctx, "「${item.name}」放到" + if (kind == LibKind.GAME) "「我的游戏」" else "「安卓软件」")
    }

    /** 切到下一个资料库排序方式（名称 → 最近游玩 → 游玩时长 → 宿主）；排序变了光标回第一格。 */
    fun cycleLibSort() {
        Store.update { it.copy(libSort = nextLibSort(it.libSort)) }
        libIndex = 0
        sfx.play(Slot.MOVE)
    }

    fun openItemMenu(item: LibItem) {
        sfx.play(Slot.MOVE)
        menuIndex = 0
        when (item) {
            is LibItem.Game -> { menuGame = item.e; menuApp = null }
            // Steam / Moonlight 串流游戏：和普通游戏同一套「软件信息」六栏面板（就地开，避免前向引用）
            is LibItem.App -> if (item.a.isSteam || item.a.isMoonlight) {
                infoApp = item.a
                infoGame = null
                infoLevel = 0
                infoMenu = 0
                infoRow = 0
            } else {
                menuApp = item.a; menuGame = null
            }
        }
    }

    /** 资料库 → +：所选软件的主页管理页。 */
    fun openPinScreen(item: LibItem) {
        sfx.play(Slot.CONFIRM)
        pinItem = item
        pinIndex = 0
        page = Page.PIN
    }

    /** Is this software on the home row right now? Games are unless removed, apps only when pinned. */
    fun isOnHome(item: LibItem): Boolean {
        val s = Store.state.value
        return when (item) {
            is LibItem.Game -> item.e.key !in s.homeHidden
            // Moonlight 串流游戏：必须手动加入主页；homeHidden 记录“用户主动从主页隐藏”。
            is LibItem.App -> if (item.a.isMoonlight) {
                item.key in s.homePins && item.key !in s.homeHidden && item.key !in s.libHidden
            } else item.key in s.homePins
        }
    }

    /** Row 0 of the pin page: put the software on the home row, or take it back off. */
    fun toggleHome(item: LibItem) {
        sfx.play(Slot.CONFIRM)
        when (item) {
            is LibItem.Game -> Store.update { s ->
                val hidden = item.e.key in s.homeHidden
                s.copy(homeHidden = if (hidden) s.homeHidden - item.e.key else s.homeHidden + item.e.key)
            }
            is LibItem.App -> Store.update { s ->
                if (item.a.isMoonlight) {
                    val on = item.key in s.homePins && item.key !in s.homeHidden
                    if (on) {
                        s.copy(homePins = s.homePins - item.key, homeHidden = (s.homeHidden + item.key).distinct())
                    } else {
                        s.copy(
                            homePins = if (item.key in s.homePins) s.homePins else s.homePins + item.key,
                            homeHidden = s.homeHidden - item.key,
                        )
                    }
                } else {
                    val pinned = item.key in s.homePins
                    s.copy(homePins = if (pinned) s.homePins - item.key else s.homePins + item.key)
                }
            }
        }
        val now = isOnHome(item)
        toast(ctx, if (now) "已添加到主屏幕" else "已从主屏幕移除")
    }

    /** One action list shared by the A key and a tap on a pin-page row. */
    fun activatePinRow(index: Int) {
        val item = pinItem ?: return
        sfx.play(Slot.CONFIRM)
        when (index) {
            0 -> toggleHome(item)
            1 -> toast(ctx, "设置到其他设备还没接上功能，敬请期待")
            2 -> toast(ctx, "借出给家庭成员还没接上功能，敬请期待")
            3 -> openItemMenu(item) // the same 选项 menu the library's Y key opens
        }
    }

    /** LT/RT step through 全部 → A … Z → #. */
    fun nextLetter(step: Int) {
        sfx.play(Slot.MOVE)
        libSearch = ""
        val at = LIB_LETTERS.indexOf(libLetter).coerceAtLeast(0)
        libLetter = LIB_LETTERS[(at + step + LIB_LETTERS.size) % LIB_LETTERS.size]
        libIndex = 0
    }

    /** 资料库搜索：复用文本输入弹层，输入时列表实时过滤。 */
    fun openLibSearch() {
        sfx.play(Slot.CONFIRM)
        renameDraft = libSearch
        storeEditField = "lib_search"
        renameOpen = true
    }

    /** One action list shared by the A key and a tap on a menu row. */
    fun activateMenu(index: Int) {
        val g = menuGame
        val a = menuApp
        if (g != null) {
            when (index) {
                0 -> { menuGame = null; openDetail(g) }
                1 -> { pendingCover = g.key; openPick("cover"); menuGame = null }
                2 -> {
                    // 轮换只在"能打开这个游戏文件形态"的宿主里转：确定读不了的没资格被指定。
                    val capable = Host.installed(ctx).filter { Caps.canLaunch(g, it) }
                    if (capable.isEmpty()) {
                        toast(ctx, "没有宿主能打开 ${g.format.label} 文件")
                    } else {
                        val cycle = capable.map { it.id }
                        val cur = settings.hostOverride[g.key] ?: g.host.id
                        val at = cycle.indexOf(cur)
                        setHost(g, cycle.getOrNull(at + 1)?.let { Host.of(it) })
                    }
                }
                3 -> {
                    // 启动参数编辑器：草稿 = 本游戏的覆盖，没有则预填宿主级默认。
                    argsTargetKey = g.key
                    renameDraft = settings.gameArgs[g.key]
                        ?: settings.hostArgs[settings.hostOf(g).id]
                        ?: ""
                    storeEditField = "args"
                    menuGame = null
                    renameOpen = true
                }
                4 -> {
                    val h = settings.hostOf(g)
                    if (!GameLauncher.installed(ctx, h)) toast(ctx, "${h.label} 没有安装")
                    else GameLauncher.addGame(ctx, g, h)
                    menuGame = null
                }
                5 -> {
                    val cur = settings.kindOf(LibItem.Game(g))
                    setKind(LibItem.Game(g), if (cur == LibKind.GAME) LibKind.APP else LibKind.GAME)
                }
                // 排序方式：只切排序，菜单留着让用户看到标签变化；7 = 关闭。
                6 -> cycleLibSort()
                else -> menuGame = null
            }
        } else if (a != null) {
            val hasCover = settings.covers.containsKey(a.key)
            val sortAt = if (hasCover) 3 else 2
            val kindAt = if (hasCover) 4 else 3
            when {
                index == 0 -> {
                    menuApp = null
                    launchApp(a)
                }
                index == 1 -> {
                    menuApp = null
                    pendingCover = a.key
                    openPick("cover")
                }
                hasCover && index == 2 -> {
                    Store.update { it.copy(covers = it.covers - a.key) }
                    menuApp = null
                    toast(ctx, "已恢复应用图标")
                }
                index == sortAt -> cycleLibSort()
                index == kindAt -> {
                    val cur = settings.kindOf(LibItem.App(a))
                    setKind(LibItem.App(a), if (cur == LibKind.GAME) LibKind.APP else LibKind.GAME)
                }
                else -> menuApp = null
            }
        }
    }

    /** The 软件信息 sheet shows a short blurb pulled from the web, cached by ROM path. */
    fun scrapeIntro(g: GameEntry, force: Boolean = false) {
        // 「联网获取简介」关着时只拦自动查询；用户在游戏信息里手动点「获取简介」仍可用。
        if (!force && (!settings.netIntro || GameIntro.decode(settings.descriptions[g.key]) != null)) return
        infoBusy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { GameIntro.fetch(g.name, g.altName) }
            if (result != null) {
                Store.update { it.copy(descriptions = it.descriptions + (g.key to GameIntro.encode(result.text))) }
            }
            infoBusy = false
        }
    }

    fun openWebSearch(q: String) {
        try {
            val url = "https://www.baidu.com/s?wd=" + URLEncoder.encode("$q 游戏", "UTF-8")
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast(ctx, "没有可用的浏览器")
        }
    }

    /** APK + data + cache, straight from the system's own accounting. null = not allowed yet. */
    fun statsSize(pkg: String): String? = try {
        val ssm = ctx.getSystemService(android.content.Context.STORAGE_STATS_SERVICE)
            as android.app.usage.StorageStatsManager
        val s = ssm.queryStatsForPackage(
            android.os.storage.StorageManager.UUID_DEFAULT,
            pkg,
            android.os.Process.myUserHandle()
        )
        val bytes = s.appBytes + s.dataBytes
        when {
            bytes >= 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1024f / 1024f / 1024f)
            bytes >= 1024L * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024f / 1024f)
            bytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024f)
            else -> "$bytes B"
        }
    } catch (e: Exception) {
        null
    }

    /**
     * 数据管理 needs the app's real footprint. Reading /data/data directly is blocked for our
     * su context on this ROM (KernelSU's app-side su is SELinux-restricted, unlike adb's), so
     * go through the system's StorageStatsManager instead: it needs the PACKAGE_USAGE_STATS
     * app-op, which root can grant to ourselves in one line. du stays as the last fallback.
     */
    fun queryAppSize(pkg: String) {
        appSize = null
        scope.launch {
            val out = withContext(Dispatchers.IO) {
                statsSize(pkg)
                    ?: run {
                        if (!RootEnhance.uiReady()) null else {
                            SessionGuard.su("cmd appops set ${ctx.packageName} android:get_usage_stats allow")
                            statsSize(pkg)
                        }
                    }
                    ?: SessionGuard.suOut("du -sk /data/data/$pkg 2>/dev/null")
                    ?: SessionGuard.suOut("du -sk /data/data/$pkg")
            }
            if (infoApp?.pkg != pkg) return@launch
            appSize = when {
                out == null -> "无权限读取（需 Root 增强）"
                else -> {
                    val kb = out.lineSequence()
                        .mapNotNull { it.trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull() }
                        .firstOrNull()
                    if (kb != null) StorageUsage.fmtBytes(kb * 1024L) else "无法读取"
                }
            }
        }
    }

    /** 选中游戏按 +：打开软件信息弹层并开始抓取简介。 */

    /** 1.0.289：异步算存档大小 + 是否有备份（给「保管保存数据」行显示）。 */
    fun refreshSaveInfo(g: GameEntry) {
        saveSizeText = null
        val tid = g.titleId
        val host = settings.hostOf(g)
        if (tid == null) {
            saveHasBackup = false
            saveSizeText = "—"
            return
        }
        scope.launch {
            val (bytes, hasBackup) = withContext(Dispatchers.IO) {
                SaveBackup.size(host, tid) to (SaveBackup.latestBackup(tid) != null)
            }
            if (infoGame?.key == g.key) {
                saveSizeText = SaveBackup.sizeText(bytes)
                saveHasBackup = hasBackup
            }
        }
    }

    fun openSoftwareInfo(g: GameEntry) {
        sfx.play(Slot.CONFIRM)
        infoGame = g
        infoApp = null
        infoLevel = 0
        infoMenu = 0
        infoRow = 0
        scrapeIntro(g)
        refreshSaveInfo(g)
    }

    /** 1.0.289：主页手动排序（移到最前 / 上移 / 下移）：把当前显示顺序落成 homeOrder 再调整。 */
    fun moveHomeOrder(g: GameEntry, action: String) {
        val cur = homeTiles.filterIsInstance<HomeTile.Game>().map { it.e.key }.toMutableList()
        val i = cur.indexOf(g.key)
        if (i < 0) return
        when (action) {
            "order_top" -> if (i > 0) { cur.removeAt(i); cur.add(0, g.key) }
            "order_up" -> if (i > 0) { cur.removeAt(i); cur.add(i - 1, g.key) }
            "order_down" -> if (i < cur.lastIndex) { cur.removeAt(i); cur.add(i + 1, g.key) }
        }
        // 保留当前被隐藏游戏的手动顺序（追加在可见项之后，不丢 key）
        val oldOrder = Store.state.value.homeOrder
        val hiddenOrder = oldOrder.filter { it !in cur }
        Store.update { it.copy(homeOrder = cur + hiddenOrder) }
        sfx.play(Slot.MOVE)
        toast(ctx, "已调整「${g.name}」的主页顺序")
    }

    /** + on an added Android app: the same light sheet, with the app's own facts. */
    fun openAppInfo(a: AppInfo) {
        sfx.play(Slot.CONFIRM)
        infoApp = a
        infoGame = null
        infoLevel = 0
        infoMenu = 0
        infoRow = 0
        if (!a.isSteam && !a.isMoonlight) queryAppSize(a.pkg)
    }

    /** A/确认 on a row of the app sheet. */
    fun activateAppInfoRow(index: Int) {
        val a = infoApp ?: return
        sfx.play(Slot.CONFIRM)
        when (appInfoRows(infoMenu, a, isOnHome(LibItem.App(a)), ctx, appSize).getOrNull(index)?.id) {
            "open" -> {
                launchApp(a)
            }
            "update" -> {
                toast(ctx, "请在 DroidDeck / Steam 客户端里更新游戏")
            }
            "pin" -> toggleHome(LibItem.App(a))
            "cover" -> {
                pendingCover = a.key
                infoApp = null
                infoGame = null
                openPick("cover")
            }
            "cover_clear" -> {
                Store.update { it.copy(covers = it.covers - a.key) }
                toast(ctx, "已恢复应用图标")
            }
            "rename" -> {
                storeEditField = "app_rename"
                argsTargetKey = null
                renameDraft = a.label
                renameOpen = true
            }
            "data" -> {
                if (!RootEnhance.uiReady()) {
                    toast(ctx, "清除数据：${RootCapability.requirement()}")
                } else {
                    clearDataOpen = true
                    clearDataIndex = 0 // 取消 starts focused: the wipe must never be one A press away
                }
            }
            "uninstall" -> {
                if (!RootEnhance.uiReady()) {
                    toast(ctx, "卸载软件：${RootCapability.requirement()}")
                } else {
                    uninstallOpen = true
                    uninstallIndex = 0 // 取消 starts focused
                }
            }
            "root_only" -> toast(ctx, "清除数据 / 卸载软件：${RootCapability.requirement()}")
            else -> Unit
        }
    }

    /** The 卸载 dialog's button: one root `pm uninstall`, then sweep the dead tile away. */
    fun confirmUninstall() {
        val a = infoApp ?: return
        sfx.play(Slot.CONFIRM)
        uninstallOpen = false
        if (a.isSteam) {
            toast(ctx, "Steam 游戏由 DroidDeck 管理，请到 DroidDeck 里卸载")
            return
        }
        if (a.isMoonlight) {
            toast(ctx, "Moonlight 串流游戏由 Moonlight 管理，请在 Moonlight 里移除主机或应用")
            return
        }
        if (!RootEnhance.uiReady()) {
            toast(ctx, "卸载软件：${RootCapability.requirement()}")
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { SessionGuard.su("pm uninstall --user 0 ${a.pkg}") }
            if (!ok) {
                toast(ctx, "卸载失败：${RootCapability.requirement()}")
                return@launch
            }
            // The package is gone: rescan the drawer, drop it from the home row, close the sheet.
            Store.update { s -> s.copy(homePins = s.homePins - a.key) }
            val fresh = withContext(Dispatchers.IO) { AppList.installed(ctx) }
            apps = fresh
            infoApp = null
            toast(ctx, "已卸载「${a.label}」")
        }
    }

    /** A new title is one preference and one in-memory swap: home, library and menus all follow. */
    fun saveRename() {
        sfx.play(Slot.CONFIRM)
        val g = infoGame
        val next = renameDraft.trim()
        if (g == null || next.isEmpty()) return
        renameOpen = false
        storeEditField = ""
        argsTargetKey = null
        hideIme()
        Store.update {
            it.copy(
                gameNames = it.gameNames + (g.key to next),
                descriptions = it.descriptions - g.key,
            )
        }
        val renamed = g.copy(name = next)
        games = games.map { if (it.key == g.key) renamed else it }
        infoGame = renamed
        scrapeIntro(renamed, force = true)
        toast(ctx, "已改名为「$next」")
    }

    /** 应用（含 Steam 游戏）改名：与游戏共用 gameNames，主页与库页面都跟着变。 */
    fun saveAppRename() {
        sfx.play(Slot.CONFIRM)
        val a = infoApp
        val next = renameDraft.trim()
        if (a == null || next.isEmpty()) return
        renameOpen = false
        storeEditField = ""
        argsTargetKey = null
        hideIme()
        Store.update { it.copy(gameNames = it.gameNames + (a.key to next)) }
        apps = apps.map { if (it.key == a.key) it.copy(label = next) else it }
        infoApp = a.copy(label = next)
        toast(ctx, "已改名为「$next」")
    }

    /** 保存一个游戏的启动参数；清空保存即删除。 */
    fun saveGameArgs() {
        sfx.play(Slot.CONFIRM)
        val key = argsTargetKey
        storeEditField = ""
        argsTargetKey = null
        renameOpen = false
        hideIme()
        if (key == null) return
        val text = renameDraft.trim()
        Store.update {
            if (text.isEmpty()) it.copy(gameArgs = it.gameArgs - key)
            else it.copy(gameArgs = it.gameArgs + (key to text))
        }
        toast(ctx, if (text.isEmpty()) "已清除启动参数" else "启动参数已保存")
    }

    /** 保存自更新清单地址（storeEditField == "update_url"）：留空 = 未配置，不检查更新。 */
    fun saveUpdateUrl() {
        sfx.play(Slot.CONFIRM)
        val text = renameDraft.trim()
        if (text.isNotEmpty() && !text.startsWith("https://")) {
            toast(ctx, "更新源地址必须以 https:// 开头")
            return
        }
        renameOpen = false
        storeEditField = ""
        argsTargetKey = null
        hideIme()
        Store.update { it.copy(updateUrl = text) }
        toast(ctx, if (text.isEmpty()) "已清空更新源地址" else "更新源地址已保存")
    }

    /** 保存封面源基址（storeEditField == "cover_base"）：留空 = 不联网下载标题封面。 */
    fun saveCoverBase() {
        sfx.play(Slot.CONFIRM)
        val text = renameDraft.trim()
        if (text.isNotEmpty() && !text.startsWith("https://")) {
            toast(ctx, "封面源地址必须以 https:// 开头")
            return
        }
        renameOpen = false
        storeEditField = ""
        argsTargetKey = null
        hideIme()
        Store.update { it.copy(coverBase = text) }
        toast(ctx, if (text.isEmpty()) "已清空封面源，仅用本地图标" else "封面源已保存，重新扫描后生效")
    }

    /** 保存远程唤醒地址（storeEditField == "ml_wake_url"）：留空则只走本机 WoL。 */
    fun saveMlWakeUrl() {
        sfx.play(Slot.CONFIRM)
        val text = renameDraft.trim()
        if (text.isNotEmpty() && !text.startsWith("https://")) {
            toast(ctx, "远程唤醒地址必须以 https:// 开头")
            return
        }
        renameOpen = false
        storeEditField = ""
        argsTargetKey = null
        hideIme()
        Store.update { it.copy(remoteWakeUrl = text) }
        toast(ctx, if (text.isEmpty()) "已清空远程唤醒地址" else "远程唤醒地址已保存")
    }

    /** 保存远程唤醒密钥（storeEditField == "ml_wake_token"）。 */
    fun saveMlWakeToken() {
        sfx.play(Slot.CONFIRM)
        renameOpen = false
        storeEditField = ""
        argsTargetKey = null
        hideIme()
        val text = renameDraft.trim()
        Store.update { it.copy(remoteWakeToken = text) }
        toast(ctx, if (text.isEmpty()) "已清空远程唤醒密钥" else "远程唤醒密钥已保存")
    }

    /** 重命名当前用户 / 新增用户（storeEditField == "user_rename" / "user_add"）。 */
    fun saveUserField() {
        sfx.play(Slot.CONFIRM)
        val field = storeEditField
        storeEditField = ""
        argsTargetKey = null
        renameOpen = false
        hideIme()
        val text = renameDraft.trim()
        if (text.isEmpty()) return
        when (field) {
            "user_add" -> {
                Store.update { s ->
                    val users = s.users + User("u" + System.currentTimeMillis(), text.take(20))
                    s.copy(users = users).switchTo(users.size - 1)
                }
                toast(ctx, "已添加「$text」")
            }
            "user_rename" -> {
                Store.update { it.withUser(it.current, it.users[it.current].copy(name = text.take(20))) }
                toast(ctx, "已改名为「$text」")
            }
            else -> Unit
        }
    }

    /** 选人弹层里选定某个用户：不同才切换，然后关闭弹层。 */
    fun pickUser(idx: Int) {
        val u = settings.users.getOrNull(idx) ?: return
        if (idx != settings.current) {
            sfx.play(Slot.CONFIRM)
            Store.update { it.switchTo(idx) }
            toast(ctx, "已切换到「${u.name}」")
        }
        userPickOpen = false
    }

    /** 选人弹层 → 新增用户：走改名输入框。 */
    fun openAddUser() {
        userPickOpen = false
        storeEditField = "user_add"
        argsTargetKey = null
        renameDraft = ""
        renameOpen = true
    }

    /** 选人弹层（Y 切换用户 / 头像）：打开时停当前用户。 */
    fun openUserPick() {
        sfx.play(Slot.CONFIRM)
        userPickSel = settings.current
        userPickOpen = true
    }

    /** 打开当前用户的人像弹层（改名 / 换头像 / 删除）。 */
    fun openUserProfile() {
        userProfileSel = 0
        userProfileOpen = true
    }

    /** 删除当前用户（确认后）：连同其当前快照丢掉，并切到剩余用户里的相邻一位。 */
    fun confirmDeleteUser() {
        val idx = userDelAsk
        userDelAsk = -1
        val cur = settings
        if (idx !in cur.users.indices || cur.users.size <= 1 || idx != cur.current) return
        Store.update { s ->
            val uid = s.users[idx].id
            val prof = s.profiles - uid
            val rest = s.users.toMutableList().also { it.removeAt(idx) }
            val next = idx.coerceAtMost(rest.lastIndex)
            val save = prof[rest[next].id] ?: UserSave()
            s.restore(save).copy(users = rest, current = next, profiles = prof)
        }
        toast(ctx, "已删除用户「${cur.users[idx].name}」")
    }

    /** A/确认 on a row of the right-hand column. */
    fun activateInfoRow(index: Int) {
        val g = infoGame ?: return
        sfx.play(Slot.CONFIRM)
        val onHome = isOnHome(LibItem.Game(g))
        val rows = infoRows(
            infoMenu, g, settings,
            GameIntro.decode(settings.descriptions[g.key]), infoBusy, onHome,
            saveSizeText, saveHasBackup
        )
        when (rows.getOrNull(index)?.id) {
            "name" -> {
                storeEditField = ""
                argsTargetKey = null
                renameDraft = g.name
                renameOpen = true
            }
            // 「重新搜刮介绍」：用户手动点，即使「联网获取简介」关了也允许（force = true）。
            "intro" -> scrapeIntro(g, force = true)
            "cover" -> {
                pendingCover = g.key
                infoGame = null
                infoApp = null
                openPick("cover")
            }
            "detail" -> {
                detailBackToInfo = g
                infoGame = null
                openDetail(g)
            }
            "eshop" -> openWebSearch(g.name)
            "path" -> toast(ctx, if (g.exportOnly) "宿主库里的游戏，本机没有文件" else g.path)
            "version" -> toast(ctx, "当前版本 " + (g.version ?: "1.0.0"))
            "size" -> toast(ctx, "软件大小 " + g.sizeBytes / 1024 / 1024 + " MB")
            "home_toggle" -> {
                toggleHome(LibItem.Game(g))
                infoGame = null
            }
            "order_top", "order_up", "order_down" -> moveHomeOrder(g, rows[index].id)
            "save" -> {
                val host = settings.hostOf(g)
                val tid = g.titleId
                if (tid == null) toast(ctx, "这个游戏没有标题 ID，无法定位存档")
                else scope.launch {
                    val bytes = withContext(Dispatchers.IO) { SaveBackup.size(host, tid) }
                    saveSizeText = SaveBackup.sizeText(bytes)
                    toast(ctx, if (bytes > 0L) "存档大小：${SaveBackup.sizeText(bytes)}" else "还没有找到 ${host.label} 的存档")
                }
            }
            "backup" -> {
                val host = settings.hostOf(g)
                val tid = g.titleId
                if (Store.runningOrNull()?.key == g.key) {
                    toast(ctx, "游戏正在运行，请先退出游戏再备份存档")
                } else {
                    scope.launch {
                        val (ok, msg) = withContext(Dispatchers.IO) { SaveBackup.backup(host, tid) }
                        toast(ctx, msg)
                        if (ok) refreshSaveInfo(g)
                    }
                }
            }
            "restore" -> {
                val host = settings.hostOf(g)
                scope.launch {
                    val hasBackup = withContext(Dispatchers.IO) { SaveBackup.latestBackup(g.titleId) != null }
                    if (!hasBackup) {
                        toast(ctx, "DroidHandSaves 里还没有这个游戏的备份")
                    } else if (Store.runningOrNull()?.key == g.key) {
                        toast(ctx, "游戏正在运行，请先退出游戏再还原存档")
                    } else {
                        saveRestoreAsk = g to host
                    }
                }
            }
            "vcard", "support", "important", "update_check", "points" ->
                toast(ctx, "本版本不支持：" + rows[index].label)
            else -> Unit
        }
    }

    /**
     * The ⓧ sheet's 关闭 button：Root 增强可用时直接 `am force-stop` 所有宿主包
     * （不碰别人的 App）；未授权时走基础模式降级（平台 killBackgroundProcesses）。
     */
    fun confirmClose() {
        sfx.play(Slot.CONFIRM)
        closeOpen = false
        scope.launch {
            val n = withContext(Dispatchers.IO) { SessionGuard.installedHostPackages(ctx).size }
            val parts = ArrayList<String>()
            if (n > 0) {
                val ok = SessionGuard.endAllHosts(ctx)
                parts.add(if (ok) "已结束 $n 个宿主进程" else "结束宿主失败：${RootCapability.requirement()}")
            }
            // 主页 X 关闭软件：如果之前从 DroidHand 启动了 Moonlight 串流，且 Moonlight 进程还活着，
            // 通过 Sunshine /cancel 退出 PC 上的 Steam 游戏；被 Android 清掉进程时不发 /cancel。
            val qr = withContext(Dispatchers.IO) { MoonlightList.quitActiveStream(ctx) }
            if (!qr.skipped) {
                if (qr.ok) {
                    parts.add("已退出 Steam 游戏")
                    // 立刻结束 Moonlight：/cancel 之后 Moonlight 会自动重连、再次向 Sunshine 发起 launch，
                    // 延迟结束会把刚退出的串流重新拉起来。
                    withContext(Dispatchers.IO) {
                        val pkg = MoonlightList.installedPackage(ctx)
                        if (pkg != null && !MoonlightList.hasActiveSession(ctx)) {
                            SessionGuard.su("am force-stop $pkg")
                        }
                    }
                } else {
                    qr.message?.let { parts.add(it) }
                }
            } else if (!qr.message.isNullOrBlank()) {
                parts.add(qr.message!!)
            }
            if (parts.isEmpty()) parts.add("没有检测到正在运行的软件")
            toast(ctx, parts.joinToString(" · "))
        }
    }

    /** The 清除数据 sheet's button: one root `pm clear` wipes the app's whole data directory. */
    fun confirmClearData() {
        sfx.play(Slot.CONFIRM)
        val a = infoApp ?: return
        clearDataOpen = false
        if (!RootEnhance.uiReady()) {
            toast(ctx, "清除数据：${RootCapability.requirement()}")
            return
        }
        val base = "/data/data/${a.pkg}"
        val ext = "/sdcard/Android/data/${a.pkg}"
        val bak = "/data/local/tmp/droidhand_save_" + a.pkg.replace('.', '_')
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                // 清除数据前先保护存档：备份 external 数据目录与 files/*save*。
                // 每一步都用退出码/标记校验；备份失败就不执行 pm clear；
                // 还原失败保留临时备份，不再谎报“存档已保护”。
                val backupScript =
                    "set -e; " +
                        "rm -rf \"$bak\" || exit 10; mkdir -p \"$bak\" || exit 11; " +
                        "if [ -d \"$ext\" ]; then cp -r \"$ext\" \"$bak/ext\" || exit 12; fi; " +
                        "if [ -d \"$base/files\" ]; then " +
                        "for f in \"$base\"/files/*; do [ -e \"\$f\" ] || continue; " +
                        "case \"\${f##*/}\" in *[Ss][Aa][Vv][Ee]*) cp -r \"\$f\" \"$bak/\" || exit 13;; esac; " +
                        "done; fi; echo __DROIDHAND_BACKUP_OK__"
                val backupOut = SessionGuard.suOut(backupScript, 30_000L)
                if (backupOut?.contains("__DROIDHAND_BACKUP_OK__") != true) {
                    return@withContext "backup_fail"
                }
                if (!SessionGuard.su("pm clear ${a.pkg}")) {
                    return@withContext "clear_fail"
                }
                val restoreScript =
                    "set -e; " +
                        "if [ -d \"$bak/ext\" ]; then mkdir -p \"$ext\" || exit 21; " +
                        "cp -r \"$bak/ext/.\" \"$ext/\" || exit 22; fi; " +
                        "mkdir -p \"$base/files\" || exit 23; " +
                        "if [ -d \"$bak\" ]; then for f in \"$bak\"/*; do [ -e \"\$f\" ] || continue; " +
                        "[ \"\$f\" = \"$bak/ext\" ] && continue; " +
                        "case \"\${f##*/}\" in *[Ss][Aa][Vv][Ee]*) cp -r \"\$f\" \"$base/files/\" || exit 24;; esac; " +
                        "done; fi; echo __DROIDHAND_RESTORE_OK__"
                val restoreOut = SessionGuard.suOut(restoreScript, 30_000L)
                if (restoreOut?.contains("__DROIDHAND_RESTORE_OK__") != true) {
                    return@withContext "restore_fail"
                }
                SessionGuard.su("rm -rf \"$bak\"")
                "ok"
            }
            when (outcome) {
                "ok" -> toast(ctx, "已清除「${a.label}」的数据（存档已保护）")
                "restore_fail" -> toast(ctx, "已清除「${a.label}」的数据，但存档还原失败（备份保留在 $bak）")
                "clear_fail" -> toast(ctx, "清除失败：pm clear 未成功")
                else -> toast(ctx, "清除已取消：存档备份失败，未清除任何数据")
            }
            if (outcome == "ok" || outcome == "restore_fail") queryAppSize(a.pkg)
        }
    }

    /** 自更新弹框按钮数：按键分发和绘制共用同一份，避免两边对不上。 */
    fun updateButtonCount(): Int = when (updKind) {
        "avail", "perm" -> 2
        "latest" -> 1
        "fail" -> 2
        else -> 1
    }

    fun beginUpdateCheck() {
        updOpen = true
        updKind = "check"
        updErr = ""
        updPct = 0
        updSel = 0
        updFailStage = "check"
        val url = Updater.resolveUrl(settings)
        if (url.isBlank()) {
            updKind = "fail"
            updErr = "未配置更新源\n\n请在 设置 → 系统与高级 → 更新源地址 填写 update.json 的完整 https 地址（例如项目主页给出的地址）。"
            updSel = 0
            return
        }
        updJob?.cancel()
        updJob = scope.launch {
            try {
                val m = Updater.fetchManifest(url)
                updManifest = m
                updKind = if (m.versionCode > Updater.currentVersionCode(ctx)) "avail" else "latest"
                updSel = 0
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: Exception) {
                updKind = "fail"
                updErr = e.message ?: "连不上更新服务器"
                updSel = 0
            }
        }
    }

    fun beginUpdateDownload() {
        val m = updManifest ?: return
        updKind = "dl"
        updPct = 0
        updSel = 0
        updFailStage = "dl"
        updJob?.cancel()
        updJob = scope.launch {
            try {
                val cached = Updater.findCached(ctx, m)
                if (cached != null) updPct = 100
                val f = cached ?: Updater.download(ctx, m) { p -> updPct = p }
                // 先尝试 root 静默安装（不弹窗口）；失败再退回系统安装器。
                if (Updater.installSilent(ctx, f)) {
                    updOpen = false
                    toast(ctx, "已更新，重启生效")
                    return@launch
                }
                if (!Updater.canInstall(ctx)) {
                    updKind = "perm"
                    updSel = 0
                    return@launch
                }
                if (Updater.install(ctx, f)) {
                    updOpen = false
                    toast(ctx, "已交给系统安装器")
                } else {
                    updKind = "fail"
                    updFailStage = "dl"
                    updErr = "无法打开系统安装器，请检查系统安装器/未知来源权限后重试"
                    updSel = 0
                }
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: Exception) {
                updKind = "fail"
                updErr = e.message ?: "下载失败"
                updSel = 0
            }
        }
    }

    /** 自更新弹框里的第 i 个按钮：按键和点击都走这里，保证行为一致。 */
    fun updateAct(i: Int) {
        when (updKind) {
            "avail" -> if (i == 0) beginUpdateDownload() else closeUpdate()
            "latest" -> closeUpdate()
            // 下载/安装阶段失败：直接重下（已校验通过的缓存会复用）；检查清单失败才重新检查。
            "fail" -> if (i == 0) {
                if (updFailStage == "dl") beginUpdateDownload() else beginUpdateCheck()
            } else closeUpdate()
            "perm" -> {
                if (i == 0) {
                    try {
                        Updater.openInstallPermission(ctx)
                    } catch (e: Exception) {
                        toast(ctx, "打不开安装权限设置")
                    }
                }
                closeUpdate()
            }
            else -> closeUpdate()
        }
    }

    // —— 手柄键盘的编辑助手：按当前打开的弹窗写对应的草稿 ——
    fun activateBar(idx: Int) {
        sfx.play(Slot.CONFIRM)
        when (idx) {
            // HOME_BAR 顺序：全部游戏 / 更新 / 相册 / 手柄 / 设置 / 电源
            0 -> {
                page = Page.LIBRARY
                libTab = LibTab.GAMES
                libLetter = null
                libSearch = ""
                libSelect = false
                libSel = emptySet()
                libIndex = 0
                scope.launch {
                    val fresh = withContext(Dispatchers.IO) { AppList.installed(ctx) }
                    apps = fresh
                }
            }
            1 -> beginUpdateCheck()
            2 -> openAlbum()
            3 -> openHostsHub()
            4 -> { page = Page.SETTINGS; setLevel = 0; setIndex = 0 }
            5 -> {
                powerOpen = true
                powerLevel = 0
                powerIndex = 0
            }
            else -> toast(ctx, "这个按钮还没接上功能")
        }
    }

    /** 性能监控 HUD 前台服务启停（跟随设置；仅 Root 增强已授权时启动）。 */
    fun applyPerfHud(on: Boolean, c: Context) {
        if (on && RootEnhance.activeCached()) PerfHudService.start(c) else PerfHudService.stop(c)
    }

    // 启动/设置变化时同步 HUD 服务的启停；关闭 Root 增强或未授权时自动停掉。
    LaunchedEffect(settings.perfHud, settings.rootEnhance, rootStatus) {
        applyPerfHud(
            settings.perfHud && settings.rootEnhance && rootStatus == RootEnhance.Status.GRANTED,
            ctx,
        )
    }

    /** 快速设置里开关性能 HUD：先确认 Root 增强可用，未授权时给引导而不是假装打开。 */
    fun setPerfHud(want: Boolean) {
        if (!want) {
            Store.update { it.copy(perfHud = false) }
            applyPerfHud(false, ctx)
            return
        }
        if (!RootEnhance.enabled) {
            toast(ctx, "性能 HUD：${RootCapability.requirement()}")
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { RootEnhance.active() }
            if (!ok) {
                toast(ctx, "性能 HUD：${RootCapability.requirement()}")
                return@launch
            }
            Store.update { it.copy(perfHud = true) }
            applyPerfHud(true, ctx)
        }
    }

    /** 二级页：HUD 透明度 / 栏位 / 布局；写 Store 后 HUD 服务实时跟随。 */
    fun setHudAlpha(v: Int) {
        val nv = HudConfig.clampAlpha(v)
        Store.update { it.copy(perfHudAlpha = nv) }
    }

    fun toggleHudItem(id: Int) {
        val cur = HudConfig.effectiveMask(settings.perfHudItems)
        val bit = 1 shl id
        val next = if (cur and bit != 0) cur and bit.inv() else cur or bit
        if (next == 0) {
            toast(ctx, "至少保留 1 项")
            return
        }
        Store.update { it.copy(perfHudItems = next and HudConfig.ITEMS_ALL) }
    }

    fun setHudLayout(v: Int) {
        val nv = ((v % 3) + 3) % 3
        Store.update { it.copy(perfHudLayout = nv) }
    }

    /** 把 QuickSys 读到的真实状态回填到面板（正在切换中的开关行不覆盖，避免乐观显示被旧值打回去）。 */
    fun applyQuickState(s: QuickSys.State) {
        quickBright = s.bright
        quickVolume = s.volume
        if (QuickItems.FLIGHT !in quickPending) quickFlight = s.flight
        if (QuickItems.BLUETOOTH !in quickPending) quickBluetooth = s.bluetooth
        if (QuickItems.WIFI !in quickPending) quickWifi = s.wifi
        quickPerfMode = s.perfMode
        quickFanMode = s.fanMode
    }

    /** 从系统读一次真实状态（读取时只复用已有 root 缓存，不主动探测或申请权限）。 */
    suspend fun syncQuick() {
        applyQuickState(withContext(Dispatchers.IO) { QuickSys.read(ctx) })
    }

    /** Wi-Fi / 蓝牙详情（一级状态副标题 + 二级页内容）；su / 系统 API 都放 IO 线程。 */
    suspend fun syncWifiDetail() {
        quickWifiDetail = withContext(Dispatchers.IO) { QuickSys.readWifiDetail(ctx) }
    }

    suspend fun syncBleDetail() {
        quickBleDetail = withContext(Dispatchers.IO) { QuickSys.readBleDetail(ctx) }
    }

    /** 只刷新三只系统开关的真实状态（Wi-Fi / 蓝牙 / 飞行模式），面板打开期间周期 + 广播调用。 */
    suspend fun syncQuickToggles() {
        val (w, b, f) = withContext(Dispatchers.IO) {
            Triple(QuickSys.isWifiOn(ctx), QuickSys.isBluetoothOn(ctx), QuickSys.isFlightOn(ctx))
        }
        if (QuickItems.WIFI !in quickPending) quickWifi = w
        if (QuickItems.BLUETOOTH !in quickPending) quickBluetooth = b
        if (QuickItems.FLIGHT !in quickPending) quickFlight = f
    }

    // 快速设置打开期间：Wi-Fi / 蓝牙 / 飞行模式的系统状态实时跟手——
    // 系统广播是即时的；RP6 上部分 ROM 不投递 WIFI_STATE_CHANGED，再补一条 1 秒轮询兜底。
    DisposableEffect(quickOpen) {
        if (!quickOpen) {
            onDispose { }
        } else {
            val recv = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    scope.launch { syncQuickToggles() }
                }
            }
            val filter = IntentFilter().apply {
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            }
            runCatching {
                androidx.core.content.ContextCompat.registerReceiver(
                    ctx, recv, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
                )
            }
            onDispose { runCatching { ctx.unregisterReceiver(recv) } }
        }
    }
    LaunchedEffect(quickOpen) {
        if (quickOpen) {
            while (true) {
                syncQuickToggles()
                delay(1000)
            }
        }
    }
    // 面板打开期间刷新 Wi-Fi 连接详情（root cmd wifi）和蓝牙设备：主页面 3 秒、Wi-Fi 二级页 2 秒。
    LaunchedEffect(quickOpen, quickWifiSub) {
        if (quickOpen) {
            while (true) {
                syncBleDetail()
                syncWifiDetail()
                delay(if (quickWifiSub) 2000 else 3000)
            }
        }
    }

    /** 性能选项：写入系统 performance_mode / fan_mode（root），改完回读真实值。 */
    fun setPerfMode(v: Int) {
        val nv = v.coerceIn(0, 2)
        quickPerfMode = nv
        scope.launch {
            val ok = QuickSys.setPerfMode(ctx, nv)
            syncQuick()
            if (!ok) toast(ctx, "性能模式：没能切换（${RootCapability.requirement()}）")
        }
    }

    fun setFanMode(v: Int) {
        val nv = v.coerceIn(0, 4)
        quickFanMode = nv
        scope.launch {
            val ok = QuickSys.setFanMode(ctx, nv)
            syncQuick()
            if (!ok) toast(ctx, "风扇模式：没能切换（${RootCapability.requirement()}）")
        }
    }

    /** 打开面板：先定位焦点并显示，再异步同步系统真实状态。 */
    fun openQuick(at: Int = 0) {
        sfx.play(Slot.BACK)
        quickIndex = at.coerceIn(0, QuickItems.COUNT - 1)
        quickHudSub = false
        quickHudIndex = 0
        quickPerfSub = false
        quickPerfIndex = 0
        quickWifiSub = false
        quickWifiIndex = 0
        quickBleSub = false
        quickBleIndex = 0
        quickSlideDir = 0
        quickOpen = true
        // 打开面板只读取系统状态，不主动探测或申请 root；写操作由用户明确触发。
        // 上次拖动留下的窗口级亮度会压住系统亮度，打开面板先交还给系统，面板显示的才是真实值。
        QuickSys.clearWindowBrightness(activity)
        scope.launch { syncQuick() }
    }

    /**
     * 开关行：真正去改系统（QuickSys 走 root），改完读回真实值；改不动就提示一下，
     * 不留「看起来开了其实没开」的假状态。
     */
    /**
     * 非 root 兜底：Wi-Fi / 蓝牙 / 飞行模式这三项普通应用没有写权限，改不动时跳系统
     * 自带的面板或设置页，用户在那里一按就成——不再是「点了没反应」。返回是否成功跳转。
     */
    fun openSystemQuick(item: Int): Boolean {
        val direct: Intent? = when (item) {
            QuickItems.WIFI -> Intent(SysSettings.Panel.ACTION_INTERNET_CONNECTIVITY)
            QuickItems.BLUETOOTH -> Intent(SysSettings.ACTION_BLUETOOTH_SETTINGS)
            QuickItems.FLIGHT -> Intent(SysSettings.ACTION_AIRPLANE_MODE_SETTINGS)
            else -> null
        } ?: return false
        val fallback: Intent? = when (item) {
            QuickItems.WIFI -> Intent(SysSettings.ACTION_WIFI_SETTINGS)
            else -> null
        }
        val target = listOfNotNull(direct, fallback).firstOrNull {
            runCatching { it.resolveActivity(ctx.packageManager) != null }.getOrDefault(false)
        } ?: return false
        return runCatching {
            quickOpen = false
            quickHudSub = false
            quickPerfSub = false
            quickWifiSub = false
            quickBleSub = false
            activity.startActivity(target)
            true
        }.getOrDefault(false)
    }

    /** 蓝牙权限被拒时：跳系统应用详情页让用户补授「附近的设备」权限。 */
    fun openAppPermissionSettings(): Boolean = runCatching {
        quickOpen = false
        quickHudSub = false
        quickPerfSub = false
        quickWifiSub = false
        quickBleSub = false
        val i = Intent(
            SysSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", ctx.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity.startActivity(i)
        true
    }.getOrDefault(false)

    fun toggleQuick(item: Int, want: Boolean) {
        if (item != QuickItems.FLIGHT && item != QuickItems.BLUETOOTH && item != QuickItems.WIFI) return
        // 上一次切换还没落定（svc/cmd 异步生效要 1–2 秒）：忽略连按，避免两条命令互相打架。
        if (!quickPending.add(item)) return
        // 乐观显示：开关立刻翻过去，动画不卡；真实值回来后由 syncQuick 校正（失败则翻回原状态）。
        when (item) {
            QuickItems.FLIGHT -> quickFlight = want
            QuickItems.BLUETOOTH -> quickBluetooth = want
            QuickItems.WIFI -> quickWifi = want
        }
        scope.launch {
            val ok = when (item) {
                QuickItems.FLIGHT -> QuickSys.setFlight(ctx, want)
                QuickItems.BLUETOOTH -> QuickSys.setBluetooth(ctx, want)
                QuickItems.WIFI -> QuickSys.setWifi(ctx, want)
                else -> true
            }
            quickPending.remove(item)
            syncQuick()
            if (item == QuickItems.WIFI) syncWifiDetail()
            if (item == QuickItems.BLUETOOTH) syncBleDetail()
            if (ok) return@launch
            // root 机器正常不会走到这里；非 root 时跳系统面板兜底，别留「点了没反应」。
            val hint = if (QuickSys.hasRootCached() == false) {
                "系统限制：应用不能直接切换，已打开系统设置，请在这里切换"
            } else {
                "没能直接切换，已打开系统设置，请在那里操作"
            }
            toast(ctx, "${QuickItems.labels[item]}：$hint")
            openSystemQuick(item)
        }
    }

    /** 滑条行：立刻更新界面值，再落到系统（亮度窗口级立即生效；持久化做 180ms 防抖）。 */
    fun slideQuick(item: Int, value: Int) {
        when (item) {
            QuickItems.BRIGHT -> {
                quickBright = value.coerceIn(0, 100)
                val v = quickBright
                // 先窗口级立即见效（拖动/按住键每帧都跟手），停手 180ms 再持久化到系统；
                // 持久化成功就把窗口覆盖撤掉交给系统（root: su），避免每帧都 spawn 一条 su。
                QuickSys.applyWindowBrightness(activity, v)
                quickBrightSave.value?.cancel()
                quickBrightSave.value = scope.launch {
                    delay(180)
                    if (QuickSys.persistBrightness(activity, v)) {
                        QuickSys.clearWindowBrightness(activity)
                    } else if (!quickBrightHinted) {
                        quickBrightHinted = true
                        toast(ctx, "亮度目前只在本界面生效；允许「修改系统设置」后会全局保存")
                    }
                }
            }
            QuickItems.VOLUME -> {
                quickVolume = value.coerceIn(0, 100)
                val v = quickVolume
                if (QuickSys.applyVolume(ctx, v)) return
                scope.launch { QuickSys.setVolume(ctx, v) }
            }
        }
    }

    /** 按下左右键的即时一步（2%）；按住后的连续无级滑动交给下面的 ticker。 */
    fun nudgeQuickSlider(item: Int, dir: Int) {
        val cur = if (item == QuickItems.BRIGHT) quickBright else quickVolume
        val nv = (cur + dir * 2).coerceIn(0, 100)
        if (nv != cur) slideQuick(item, nv)
    }

    // 亮度 / 音量：按住左右键无级调节（起始 50%/秒，按住 0.55 秒后加速到 115%/秒）；
    // 松手（quickSlideDir 归零）或焦点/页面变化即停。
    LaunchedEffect(quickSlideDir, quickIndex, quickOpen, quickHudSub, quickPerfSub, quickWifiSub, quickBleSub) {
        val dir = quickSlideDir
        if (dir == 0 || !quickOpen || quickHudSub || quickPerfSub || quickWifiSub || quickBleSub) return@LaunchedEffect
        val item = quickIndex
        if (item != QuickItems.BRIGHT && item != QuickItems.VOLUME) return@LaunchedEffect
        var acc = 0f
        var heldMs = 0
        val tickMs = 32L
        while (true) {
            delay(tickMs)
            heldMs += tickMs.toInt()
            val rate = if (heldMs < 550) 50f else 115f
            acc += dir * rate * (tickMs / 1000f)
            val step = acc.toInt()
            if (step != 0) {
                acc -= step
                val cur = if (item == QuickItems.BRIGHT) quickBright else quickVolume
                val nv = (cur + step).coerceIn(0, 100)
                if (nv != cur) slideQuick(item, nv)
            }
        }
    }

    /**
     * 快速设置面板里「激活」当前行：开关行翻转，滑条行只调值（左右键），
     * 「全部设置」直接落到设置页第一层。触摸点按和 A 键共用这一个入口。
     */
    fun activateQuick(i: Int) {
        sfx.play(Slot.CONFIRM)
        quickSlideDir = 0
        quickIndex = i.coerceIn(0, QuickItems.COUNT - 1)
        when (i) {
            QuickItems.BRIGHT, QuickItems.VOLUME -> Unit   // 滑条只用左右键调
            QuickItems.FLIGHT -> { toggleQuick(i, !quickFlight) }
            QuickItems.BLUETOOTH -> {
                quickPerfSub = false
                quickHudSub = false
                quickWifiSub = false
                quickBleSub = true
                quickBleIndex = 0
            }
            QuickItems.WIFI -> {
                quickPerfSub = false
                quickHudSub = false
                quickBleSub = false
                quickWifiSub = true
                quickWifiIndex = 0
            }
            QuickItems.PERF -> {
                quickWifiSub = false
                quickBleSub = false
                quickPerfSub = true
                quickPerfIndex = 0
            }
            QuickItems.HUD -> {
                quickWifiSub = false
                quickBleSub = false
                quickHudSub = true
                quickHudIndex = 0
            }
            QuickItems.ALL -> {
                quickOpen = false
                quickHudSub = false
                quickPerfSub = false
                quickWifiSub = false
                quickBleSub = false
                page = Page.SETTINGS
                setLevel = 0
                setIndex = 0
            }
        }
    }

    // ── 按键归属：全 app 唯一的判定点 ─────────────────────────────────────
    // 只有这里的规则决定"这个键归谁"，界面/弹层不再各自负责吞键，所以新增页面
    // 或弹层天然继承下面的两条保证，不需要（也无法）忘记写：
    //   1) 归 app 的键，抬起一律吞掉 —— Compose 的 clickable 会把确认键
    //      (DPAD_CENTER/Enter) 的抬起当成一次点击，漏出去就会和弹层同时响应，
    //      这正是之前"弹层里按键穿透到背后页面"的成因。
    //   2) 弹层在顶层时，归 app 的键即使没有任何分支处理也不许往下落。
    // 不在名单里的键（字母、数字、音量、系统 BACK…）原样交给系统与输入法。
    val keyConsumed = remember { mutableSetOf<Int>() }
    // 局部分发函数在下面赋值（局部函数不能前向引用，用 lambda 变量转一手）。
    var dispatchKey: ((KeyEvent) -> Boolean)? = null

    homeShortPressRef.value = {
        goHomeFromAnywhere()
    }

    // 全局快速设置面板里点「全部设置」：跳到设置页（面板先关）；冷启动时面板先把请求记在
    // KeyRouter.pendingOpenSettings，前端组合起来后在这里消费。
    KeyRouter.openSettings = {
        quickOpen = false
        quickHudSub = false
        quickPerfSub = false
        quickWifiSub = false
        quickBleSub = false
        page = Page.SETTINGS
        setLevel = 0
        setIndex = 0
    }
    LaunchedEffect(Unit) {
        if (KeyRouter.pendingOpenSettings) {
            KeyRouter.pendingOpenSettings = false
            KeyRouter.openSettings?.invoke()
        }
    }

    // 系统输入法是否可见。WindowInsets.ime 是状态读取：IME 弹出/收起都会触发重组并刷新此值，
    // 事件回调里读到的永远是最新值（局部函数会被 Compose 缓存，捕获的普通值会冻结，必须走 State）。
    val imeVisible = remember { mutableStateOf(false) }
    imeVisible.value = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(imeVisible.value) {
        android.util.Log.i("DHKEY", "ui imeVisible=${imeVisible.value}")
    }

    /** 归 app 处理的键（导航 / 确认 / 返回 / 菜单 / 肩键 / 系统 BACK）。 */
    fun appOwnedKey(k: Key, code: Int): Boolean =
        k == Key.DirectionUp || k == Key.DirectionDown ||
            k == Key.DirectionLeft || k == Key.DirectionRight ||
            k == Key.ButtonA || k == Key.ButtonB || k == Key.ButtonX || k == Key.ButtonY ||
            k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter ||
            k == Key.Menu || k == Key.Escape ||
            code == android.view.KeyEvent.KEYCODE_BACK ||
            code == android.view.KeyEvent.KEYCODE_BUTTON_START ||
            code == android.view.KeyEvent.KEYCODE_BUTTON_L1 ||
            code == android.view.KeyEvent.KEYCODE_BUTTON_R1 ||
            code == android.view.KeyEvent.KEYCODE_BUTTON_L2 ||
            code == android.view.KeyEvent.KEYCODE_BUTTON_R2

    fun handleKey(ev: KeyEvent): Boolean {
        val code = ev.nativeKeyEvent.keyCode
        // 系统输入法（拼音模式）接管一切按键：字母拼写、空格选词、方向移动候选，
        // 全部由 IME 处理。这里必须整体放行（return false）——只要吞掉任何一个键，
        // IME 的按键优先链路就断了，手柄在拼音下完全不可用。
        // 例外：系统 BACK/Escape 必须收回来——作用是收起输入法。放行的话落到
        // BackHandler 反而把弹层关掉（穿透）。手柄 B 不拦：输入法比 app 先拿到硬件键，
        // Gboard 把 BUTTON_B 当退格（实测会删一个字），我们再收输入法就双重动作丢字，
        // 所以 B 在拼音模式下就是退格，收键盘用 BACK。
        // 锁屏是最高层：亮屏后可见的是锁屏，任何键都必须计入解锁（包括改名框打开时）。
        if (lockOpen) {
            if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                lockPress(ev.nativeKeyEvent.keyCode)
            }
            return true
        }
        // 改名弹窗：文字输入整体交给系统输入法（内置手柄键盘已移除），
        // 我们只收回 BACK / ESC——收键盘并关掉弹层，其余键全部让给 IME。
        // 但更顶层的弹层（向导/启动遮罩/启动失败/存档还原/诊断）出现时让它们先收键。
        if (renameOpen && !setupOpen && !quickOpen && launchOverlay == null && launchFailInfo == null &&
            saveRestoreAsk == null && diagText == null) {
            val isBack = code == android.view.KeyEvent.KEYCODE_BACK || ev.key == Key.Escape
            if (!isBack) return false
            if (ev.type == KeyEventType.KeyDown) {
                renameOpen = false
                storeEditField = ""
                argsTargetKey = null
                hideIme()
                keyConsumed.add(code)
            }
            return true
        }
        // 按键测试页需要"松开"事件才能熄灯：KeyUp 不会进 dispatchKey，在这里收掉。
        if (page == Page.PAD && ev.type == KeyEventType.KeyUp) {
            padPressed.remove(code)
            keyConsumed.remove(code)
            return true
        }
        // 解锁消音期的"松开"：收到它就解除消音，下一次按下恢复正常。
        if (unlockSilence && ev.type == KeyEventType.KeyUp) {
            unlockSilence = false
            keyConsumed.remove(code)
            return true
        }
        // 长按重复 KeyDown：方向键保留（列表滚动/滑条），确认/返回等动作键忽略，
        // 避免弹层被第一次按下关闭后 repeat 落到下层页面重复启动/确认。
        if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount > 0) {
            val nav = ev.key == Key.DirectionUp || ev.key == Key.DirectionDown ||
                ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight
            if (!nav) return appOwnedKey(ev.key, code) || keyConsumed.contains(code)
        }
        val owned = appOwnedKey(ev.key, code)
        val ret = when (ev.type) {
            KeyEventType.KeyUp -> {
                val wasDown = keyConsumed.remove(code)
                // 快速设置亮度/音量按住左右键：松开即停无级调节。
                if (quickOpen && (ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight)) {
                    val dir = if (ev.key == Key.DirectionRight) 1 else -1
                    if (quickSlideDir == dir) quickSlideDir = 0
                }
                owned || wasDown
            }
            KeyEventType.KeyDown -> {
                val before = sfx.plays
                val handled = dispatchKey?.invoke(ev) ?: false
                // 按键兜底音效：具体动作没出声时，按确认/返回/移动给一个提示音。
                if (handled && page != Page.PAD && sfx.plays == before) {
                    when {
                        ev.key == Key.ButtonA || ev.key == Key.DirectionCenter ||
                            ev.key == Key.Enter || ev.key == Key.NumPadEnter ||
                            ev.key == Key.Spacebar -> sfx.play(Slot.CONFIRM)
                        ev.key == Key.ButtonB || ev.key == Key.Escape ||
                            code == android.view.KeyEvent.KEYCODE_BACK -> sfx.play(Slot.BACK)
                        else -> sfx.play(Slot.MOVE)
                    }
                }
                if (handled || owned) keyConsumed.add(code) else keyConsumed.remove(code)
                // 弹层在顶层时，没被分支处理的键也不许落到背后的页面。
                handled || (owned && modalUpNow)
            }
            else -> false
        }
        return ret
    }

    dispatchKey = fun(ev: KeyEvent): Boolean {
        if (ev.type != KeyEventType.KeyDown) return false
        val k = ev.key
        val left = k == Key.DirectionLeft
        val right = k == Key.DirectionRight
        val up = k == Key.DirectionUp
        val down = k == Key.DirectionDown
        // 快速设置面板：永远在最高层（可盖在锁屏/向导/启动遮罩/任意弹层上），独占按键。
        // 上下选行、左右调亮度/音量滑条、A 翻转开关/进全部设定、B（或 BACK/X）收起面板；其余键一律吞掉。
        if (quickOpen) {
            val quickStart = ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_START
            val quickOk = !quickStart && (k == Key.ButtonA || k == Key.DirectionCenter || k == Key.Enter ||
                    k == Key.NumPadEnter || k == Key.Spacebar)
            val quickBack = k == Key.ButtonB || k == Key.Escape ||
                ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK
            val quickX = k == Key.ButtonX
            val step = if (right) 5 else -5
            if (quickWifiSub) {
                when {
                    up || down -> quickWifiIndex = (quickWifiIndex + 1) % QuickWifi.ROW_COUNT
                    quickOk -> when (quickWifiIndex) {
                        QuickWifi.SWITCH_ROW -> toggleQuick(QuickItems.WIFI, !quickWifi)
                        QuickWifi.OPEN_ROW -> { openSystemQuick(QuickItems.WIFI) }
                        else -> Unit
                    }
                    quickBack || quickX -> quickWifiSub = false
                    else -> Unit
                }
                return true
            }
            if (quickBleSub) {
                when {
                    up || down -> quickBleIndex = (quickBleIndex + 1) % QuickBle.ROW_COUNT
                    quickOk -> when (quickBleIndex) {
                        QuickBle.SWITCH_ROW -> toggleQuick(QuickItems.BLUETOOTH, !quickBluetooth)
                        QuickBle.OPEN_ROW -> { openSystemQuick(QuickItems.BLUETOOTH) }
                        else -> Unit
                    }
                    quickBack || quickX -> quickBleSub = false
                    else -> Unit
                }
                return true
            }
            if (quickPerfSub) {
                val perfNow = quickPerfMode.coerceIn(0, 2)
                val fanNow = quickFanMode.coerceIn(0, 4)
                when {
                    up || down -> quickPerfIndex = (quickPerfIndex + 1) % QuickPerf.ROW_COUNT
                    left || right -> {
                        val dir = if (right) 1 else -1
                        when (quickPerfIndex) {
                            QuickPerf.PERF_ROW -> setPerfMode((perfNow + dir + 3) % 3)
                            QuickPerf.FAN_ROW -> setFanMode((fanNow + dir + 5) % 5)
                        }
                    }
                    quickOk -> when (quickPerfIndex) {
                        QuickPerf.PERF_ROW -> setPerfMode((perfNow + 1) % 3)
                        QuickPerf.FAN_ROW -> setFanMode((fanNow + 1) % 5)
                    }
                    quickBack || quickX -> quickPerfSub = false
                    else -> Unit
                }
                return true
            }
            if (quickHudSub) {
                val layoutNow = HudConfig.clampLayout(settings.perfHudLayout)
                when {
                    up -> quickHudIndex = (quickHudIndex - 1 + QuickHud.ROW_COUNT) % QuickHud.ROW_COUNT
                    down -> quickHudIndex = (quickHudIndex + 1) % QuickHud.ROW_COUNT
                    left || right -> when (quickHudIndex) {
                        QuickHud.ALPHA_ROW -> setHudAlpha(settings.perfHudAlpha + step)
                        QuickHud.LAYOUT_ROW -> setHudLayout(layoutNow + (if (right) 1 else -1))
                        else -> Unit
                    }
                    quickOk -> when {
                        quickHudIndex == QuickHud.PERF_ROW -> setPerfHud(!settings.perfHud)
                        quickHudIndex == QuickHud.ALPHA_ROW -> Unit
                        quickHudIndex == QuickHud.LAYOUT_ROW -> setHudLayout(layoutNow + 1)
                        quickHudIndex in QuickHud.ITEM_BASE until QuickHud.LAYOUT_ROW -> {
                            // 复选框的视觉顺序是 displayOrder，bit id 与之不同。
                            val pos = quickHudIndex - QuickHud.ITEM_BASE
                            val id = HudConfig.displayOrder.getOrElse(pos) { pos }
                            toggleHudItem(id)
                        }
                        else -> Unit
                    }
                    quickBack || quickX -> quickHudSub = false
                    else -> Unit
                }
                return true
            }
            when {
                up -> {
                    quickSlideDir = 0
                    quickIndex = (quickIndex - 1 + QuickItems.COUNT) % QuickItems.COUNT
                }
                down -> {
                    quickSlideDir = 0
                    quickIndex = (quickIndex + 1) % QuickItems.COUNT
                }
                left || right -> {
                    val item = quickIndex
                    if (item == QuickItems.BRIGHT || item == QuickItems.VOLUME) {
                        val dir = if (right) 1 else -1
                        // 首次按下：立刻走 2%；按住（系统重复 KeyDown 同一方向）由 ticker 连续滑动。
                        if (quickSlideDir != dir) {
                            quickSlideDir = dir
                            nudgeQuickSlider(item, dir)
                        }
                    }
                }
                quickOk -> activateQuick(quickIndex)
                quickBack || quickX -> {
                    quickSlideDir = 0
                    quickOpen = false
                }
                else -> Unit
            }
            return true
        }
        // 空闲屏保接管任意按键：任意按一下只负责唤醒，不穿透到背后的页面。
        if (idleSaverOpen) {
            idleSaverOpen = false
            UiIdle.poke()
            return true
        }
        // 改名弹层：文字输入交给系统输入法（内置手柄键盘已移除），
        // 手柄按键在这里一律吞掉，避免方向键/AB 穿透到底层页面。
        if (renameOpen && !setupOpen && !quickOpen && launchOverlay == null && launchFailInfo == null &&
            saveRestoreAsk == null && diagText == null) return true
        // 解锁后的静默期：这期间的按键全部吃掉，免得手指还没松开就把主页上的游戏又启动了。
        if (unlockSilence) {
            // 消音期内一律吃掉；超过 1.5s 还没等到松开，就自动解除，免得卡住。
            if (android.os.SystemClock.uptimeMillis() < unlockSilenceUntil) {
                android.util.Log.i("DHKEY", "ui silence drop code=${ev.nativeKeyEvent.keyCode}")
                return true
            }
            unlockSilence = false
        }
        // 1.0.289：启动失败弹窗（A/确认/B 关闭，其余吞掉）。
        if (launchFailInfo != null) {
            if (k == Key.ButtonA || k == Key.DirectionCenter || k == Key.Enter || k == Key.Spacebar ||
                k == Key.ButtonB || k == Key.Escape ||
                ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                launchFailInfo = null
            }
            return true
        }
        // 1.0.289：存档还原确认（A 还原 / B 取消）。
        if (saveRestoreAsk != null) {
            when {
                k == Key.ButtonA || k == Key.DirectionCenter || k == Key.Enter || k == Key.Spacebar -> {
                    val (g, host) = saveRestoreAsk ?: return true
                    saveRestoreAsk = null
                    scope.launch {
                        val (ok, msg) = withContext(Dispatchers.IO) { SaveBackup.restoreLatest(host, g.titleId) }
                        toast(ctx, msg)
                        if (ok && infoGame?.key == g.key) refreshSaveInfo(g)
                    }
                }
                k == Key.ButtonB || k == Key.Escape || ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK -> saveRestoreAsk = null
                else -> Unit
            }
            return true
        }
        // 诊断结果弹窗（Root 能力自检）：A/B/BACK/X 关闭，其余键吞掉。
        if (diagText != null) {
            if (k == Key.ButtonA || k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter ||
                k == Key.Spacebar || k == Key.ButtonB || k == Key.Escape || k == Key.ButtonX ||
                ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK
            ) {
                diagText = null
            }
            return true
        }
        // 启动遮罩在最顶层：B/BACK 取消遮罩（若启动 intent 还没发出，连着取消这次启动），
        // 其余键一律吃掉，免得遮罩背后的主页又启动一次。
        if (launchOverlay != null) {
            if (k == Key.ButtonB || k == Key.Escape ||
                ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK
            ) {
                cancelPendingLaunch()
                sfx.play(Slot.BACK)
            }
            return true
        }
        // KEYCODE_BUTTON_START (108) 对应手柄的 "+"/Start 键。主页提示
        // bar already advertises "+" as 选项, so it belongs with Y/X, never with the A/confirm
        // group -- only the confirm key is allowed to launch anything.
        val startKey = ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_START
        val okKey = !startKey && (k == Key.ButtonA || k == Key.DirectionCenter || k == Key.Enter ||
                k == Key.NumPadEnter || k == Key.Spacebar)
        // 系统返回键与手柄 B 等价（短按 BACK = B：退弹层/退格/收输入法）
        val bKey = k == Key.ButtonB
        val backKey = bKey || k == Key.Escape ||
            ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK
        // A/确认 without the space bar: while typing a new title, spaces belong to the text field.
        val hardOk = k == Key.ButtonA || k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
        val yKey = k == Key.ButtonY
        val xKey = k == Key.ButtonX
        val menuKey = yKey || xKey || startKey
        val optKey = k == Key.Menu
        // Shoulder buttons on the pad: LB/RB (L1/R1) switch columns, LT/RT (L2/R2) step A-Z.
        val keyCode = ev.nativeKeyEvent.keyCode
        val lbKey = keyCode == android.view.KeyEvent.KEYCODE_BUTTON_L1
        val rbKey = keyCode == android.view.KeyEvent.KEYCODE_BUTTON_R1

        val ltKey = keyCode == android.view.KeyEvent.KEYCODE_BUTTON_L2
        val rtKey = keyCode == android.view.KeyEvent.KEYCODE_BUTTON_R2

        // 解锁屏接管一切按键：任何键（含 B）都参与"按同一按键 3 次"的计数，无熄屏返回。
        if (lockOpen) {
            if (ev.nativeKeyEvent.repeatCount == 0) lockPress(ev.nativeKeyEvent.keyCode)
            return true
        }

        // 首启 3 步向导接管全部按键（含 BACK），避免穿透到主页/弹层（锁屏期间不弹）。
        if (setupOpen) {
            when (setupStep) {
                0 -> when {
                    left || right || up || down -> setupSel = if (setupSel == 0) 1 else 0
                    okKey || startKey -> if (setupSel == 0) {
                        setupStep = 1
                        setupSel = 0
                    } else finishSetup(false)
                    bKey || xKey || keyCode == android.view.KeyEvent.KEYCODE_BACK -> finishSetup(false)
                }
                1 -> when {
                    up || down -> setupSel = (setupSel + if (up) 3 else 1) % 4
                    left || right -> when (setupSel) {
                        0 -> Store.update { it.copy(netCover = !it.netCover) }
                        1 -> Store.update { it.copy(netIntro = !it.netIntro) }
                        2 -> setupSel = 3
                        3 -> setupSel = 2
                    }
                    okKey || startKey -> when (setupSel) {
                        0 -> Store.update { it.copy(netCover = !it.netCover) }
                        1 -> Store.update { it.copy(netIntro = !it.netIntro) }
                        2 -> {
                            setupStep = 0
                            setupSel = 1
                        }
                        3 -> {
                            setupStep = 2
                            setupSel = 0
                        }
                    }
                    backKey -> {
                        setupStep = 0
                        setupSel = 1
                    }
                    xKey -> finishSetup(false)
                }
                else -> when {
                    left || right || up || down -> setupSel = if (setupSel == 0) 1 else 0
                    okKey || startKey -> finishSetup(setupSel == 1)
                    backKey -> {
                        setupStep = 1
                        setupSel = 3
                    }
                    xKey -> finishSetup(false)
                }
            }
            return true
        }

        // 系统输入法开着时，BACK 只收输入法，绝不往弹层走。此前 BACK 不在 backKey 名单、
        // 也不归 app，全靠 BackHandler 兜底；IME 显示时 down/up 序列被 IME 和 app 瓜分，
        // BackHandler 被触发两次——第一次收起输入法，第二次就把弹层关了（穿透到下一层）。
        if (keyCode == android.view.KeyEvent.KEYCODE_BACK && imeVisible.value) {
            hideIme()
            return true
        }

        // 关闭软件确认框：左右选 取消/关闭，A 确认，B 取消。
        // 这里必须吞掉所有按键——之前缺这个块，弹窗打开时按 X/方向键会穿透到主页。
        if (closeOpen) {
            when {
                left -> {
                    closeIndex = 0
                }
                right -> {
                    closeIndex = 1
                }
                okKey -> {
                    if (closeIndex == 1) confirmClose() else {
                        closeOpen = false
                    }
                }
                backKey -> {
                    closeOpen = false
                }
                else -> Unit
            }
            return true
        }

        // 清除数据确认框：同样独占所有按键，防止穿透。
        if (clearDataOpen) {
            when {
                left -> {
                    clearDataIndex = 0
                }
                right -> {
                    clearDataIndex = 1
                }
                okKey -> {
                    if (clearDataIndex == 1) confirmClearData() else {
                        clearDataOpen = false
                    }
                }
                backKey -> {
                    clearDataOpen = false
                }
                else -> Unit
            }
            return true
        }

        // 换游戏确认框：左右切换「取消 / 关闭并开始」，默认聚焦取消；A 执行，B/BACK 取消。
        if (switchAsk != null) {
            when {
                left -> switchAskSel = 0
                right -> switchAskSel = 1
                okKey -> if (switchAskSel == 1) confirmSwitch() else switchAsk = null
                backKey -> {
                    switchAsk = null
                }
                else -> Unit
            }
            return true
        }

        // 内置文件/目录选择器：上下选行，A 进入目录/确定文件，X 选当前目录（目录模式），B 关闭。
        if (pickOpen) {
            val n = pickEntries.size
            when {
                up -> if (n > 0) pickIndex = (pickIndex - 1 + n) % n
                down -> if (n > 0) pickIndex = (pickIndex + 1) % n
                okKey -> {
                    val f = pickEntries.getOrNull(pickIndex.coerceIn(0, (n - 1).coerceAtLeast(0)))
                    if (f != null) pickConfirm(f)
                    else if (pickMode == "tree" || pickMode == "export_cfg" || pickMode == "soundpack") pickChooseDir()
                }
                xKey -> if (pickMode == "tree" || pickMode == "export_cfg" || pickMode == "soundpack") pickChooseDir() else pickGoUp()
                startKey -> if (pickMode == "tree" || pickMode == "export_cfg" || pickMode == "soundpack") pickChooseDir()
                left -> pickGoUp()
                backKey -> pickOpen = false
                else -> Unit
            }
            return true
        }

        // 电源弹层打开时独占全部按键，避免按键穿透到下层页面。
        if (powerOpen) {
            val count = if (powerLevel == 0) 3 else 4
            when {
                up -> {
                    powerIndex = (powerIndex - 1 + count) % count
                }
                down -> {
                    powerIndex = (powerIndex + 1) % count
                }
                okKey -> activatePower(powerLevel, powerIndex)
                backKey -> {
                    if (powerLevel == 1) {
                        powerLevel = 0
                        powerIndex = 1
                    } else {
                        powerOpen = false
                    }
                }
                else -> Unit
            }
            return true
        }

        // 头像选择弹层：预置头像（行优先 6 列网格）+ 从相册选择 + 取消。
        if (avatarPickOpen) {
            val cols = AVATAR_GRID_COLS
            val presetN = presetAvatarCount
            val album = avatarPickAlbumIndex
            val cancel = avatarPickCancelIndex
            val inPreset = avatarPickSel in 0 until presetN
            val row = avatarPickSel / cols
            val col = avatarPickSel % cols
            val lastRow = (presetN + cols - 1) / cols - 1
            when {
                left || right -> {
                    val dir = if (right) 1 else -1
                    avatarPickSel = when {
                        inPreset -> (avatarPickSel + dir).coerceIn(0, presetN - 1)
                        avatarPickSel == album -> cancel
                        avatarPickSel == cancel -> album
                        else -> avatarPickSel
                    }
                }
                up -> {
                    avatarPickSel = when {
                        avatarPickSel == cancel -> album
                        avatarPickSel == album -> if (presetN > 0) lastRow * cols + minOf(col, cols - 1) else album
                        inPreset && row > 0 -> avatarPickSel - cols
                        inPreset -> avatarPickSel
                        else -> avatarPickSel
                    }
                }
                down -> {
                    avatarPickSel = when {
                        inPreset && row < lastRow -> avatarPickSel + cols
                        inPreset -> album
                        avatarPickSel == album -> cancel
                        else -> avatarPickSel
                    }
                }
                okKey -> chooseAvatar(avatarPickSel)
                backKey || xKey -> chooseAvatar(cancel)
                else -> Unit
            }
            return true
        }

        // 用户选择弹层（v1.0.267 恢复多用户）：左右/上下移动，A 选定或新增，X 编辑当前用户，B 返回。
        if (userPickOpen) {
            val total = settings.users.size
            val n = total + 1
            val prev = { userPickSel = (userPickSel - 1 + n) % n }
            val next = { userPickSel = (userPickSel + 1) % n }
            when {
                left || up -> {
                    prev()
                    sfx.play(Slot.MOVE)
                }
                right || down -> {
                    next()
                    sfx.play(Slot.MOVE)
                }
                okKey -> {
                    if (userPickSel == total) openAddUser() else pickUser(userPickSel)
                }
                xKey -> {
                    sfx.play(Slot.CONFIRM)
                    userPickOpen = false
                    openUserProfile()
                }
                backKey -> userPickOpen = false
                else -> Unit
            }
            return true
        }

        // 删除用户确认框：左右切换按钮，A 触发，B 取消。
        if (userDelAsk >= 0) {
            when {
                left -> userDelIndex = 0
                right -> userDelIndex = 1
                okKey -> {
                    if (userDelIndex == 1) confirmDeleteUser() else userDelAsk = -1
                }
                backKey -> userDelAsk = -1
                else -> Unit
            }
            return true
        }

        // 当前用户弹层：上下移动，A 触发，B/X 取消。0 改名 / 1 换头像 / 2 删除（仅多用户）/ 最后一行取消。
        if (userProfileOpen) {
            val canDelete = settings.users.size > 1
            val n = if (canDelete) 4 else 3
            val prev = { userProfileSel = (userProfileSel - 1 + n) % n }
            val next = { userProfileSel = (userProfileSel + 1) % n }
            when {
                up -> prev()
                down -> next()
                left -> prev()
                right -> next()
                okKey -> {
                    when (userProfileSel) {
                        0 -> {
                            userProfileOpen = false
                            storeEditField = "user_rename"
                            argsTargetKey = null
                            renameDraft = settings.nickname
                            renameOpen = true
                        }
                        1 -> {
                            avatarPickSel = avatarPickIndex(settings.users.getOrNull(settings.current)?.avatar)
                            avatarPickOpen = true
                        }
                        2 -> {
                            if (canDelete) {
                                userProfileOpen = false
                                userDelIndex = 0
                                userDelAsk = settings.current
                            } else {
                                userProfileOpen = false
                            }
                        }
                        else -> {
                            userProfileOpen = false
                        }
                    }
                }
                backKey || xKey -> {
                    userProfileOpen = false
                }
                else -> Unit
            }
            return true
        }

        // 存储与数据面板：▲▼ 选行，A 清理可清理项，B/X 关闭。
        if (storageOpen) {
            val items = storageReport?.items.orEmpty()
            when {
                up && items.isNotEmpty() -> storageSel = (storageSel - 1 + items.size) % items.size
                down && items.isNotEmpty() -> storageSel = (storageSel + 1) % items.size
                okKey -> storagePick(storageSel)
                backKey || xKey -> storageOpen = false
                else -> Unit
            }
            return true
        }

        // 自更新弹框在最顶层：由自更新入口打开，按键要先于其余弹层消费。
        if (updOpen) {
            val n = updateButtonCount()
            when {
                left -> {
                    updSel = (updSel - 1 + n) % n
                }
                right -> {
                    updSel = (updSel + 1) % n
                }
                up -> scope.launch { updScrollState.animateScrollBy(-120f) }
                down -> scope.launch { updScrollState.animateScrollBy(120f) }
                backKey -> {
                    closeUpdate()
                }
                okKey -> updateAct(updSel)
                else -> Unit
            }
            return true
        }

        // 批量卸载确认：左右切换「取消 / 卸载」，默认聚焦取消；A 执行，B 取消。
        if (batchUninstallAsk) {
            when {
                left -> batchUninstallSel = 0
                right -> batchUninstallSel = 1
                okKey -> if (batchUninstallSel == 1) confirmBatchUninstall() else batchUninstallAsk = false
                backKey || xKey -> batchUninstallAsk = false
                else -> Unit
            }
            return true
        }
        // 顶层确认框的按键块必须排在所有弹层之前（真机踩过的坑：被背后弹层截胡）。
        if (uninstallOpen) {
            when {
                left -> {
                    uninstallIndex = 0
                }
                right -> {
                    uninstallIndex = 1
                }
                backKey -> {
                    uninstallOpen = false
                }
                okKey -> {
                    if (uninstallIndex == 1) confirmUninstall() else {
                        uninstallOpen = false
                    }
                }
                else -> Unit
            }
            return true
        }
        // 软件信息弹层独占按键。缺这块时，弹层打开后方向键/A 会穿透到主界面
        // （按 A 直接把背后选中的游戏启动了），B 也关不掉。
        // level 0 = 左栏分类（上下换分类），level 1 = 右栏条目（A 执行、左右换栏、B 回分类）。
        val sheetGame = infoGame
        val sheetApp = infoApp
        if (sheetGame != null || sheetApp != null) {
            val menuCount = if (sheetGame != null) {
                infoMenus(isOnHome(LibItem.Game(sheetGame))).size
            } else if (sheetApp?.isSteam == true || sheetApp?.isMoonlight == true) {
                infoMenus(isOnHome(LibItem.App(sheetApp))).size
            } else APP_INFO_MENUS.size
            val sheetRows = if (sheetGame != null) {
                infoRows(
                    infoMenu, sheetGame, settingsLive.value,
                    GameIntro.decode(settingsLive.value.descriptions[sheetGame.key]), infoBusy,
                    isOnHome(LibItem.Game(sheetGame)),
                    saveSizeText, saveHasBackup
                )
            } else {
                appInfoRows(infoMenu, sheetApp!!, isOnHome(LibItem.App(sheetApp)), ctx, appSize)
            }
            val rowCount = sheetRows.size.coerceAtLeast(1)
            if (infoLevel == 0) {
                when {
                    up -> {
                        infoMenu = (infoMenu - 1 + menuCount) % menuCount
                        infoRow = 0
                    }
                    down -> {
                        infoMenu = (infoMenu + 1) % menuCount
                        infoRow = 0
                    }
                    right || okKey -> {
                        infoLevel = 1
                        infoRow = 0
                    }
                    backKey -> {
                        infoGame = null
                        infoApp = null
                    }
                    else -> Unit
                }
            } else {
                when {
                    up -> {
                        infoRow = (infoRow - 1 + rowCount) % rowCount
                    }
                    down -> {
                        infoRow = (infoRow + 1) % rowCount
                    }
                    left -> {
                        infoLevel = 0
                    }
                    okKey -> {
                        infoRow = infoRow.coerceIn(0, rowCount - 1)
                        android.util.Log.i(
                            "DHAI",
                            "confirm menu=$infoMenu row=$infoRow level=$infoLevel rows=${sheetRows.map { it.id }}"
                        )
                        if (sheetGame != null) activateInfoRow(infoRow) else activateAppInfoRow(infoRow)
                    }
                    backKey -> {
                        infoLevel = 0
                    }
                    else -> Unit
                }
            }
            return true
        }

        // 使用说明书弹层：上下滚动，B/BACK/X 关闭，其余键吞掉。
        if (manualOpen) {
            val maxTop = (MANUAL_LINES.size - 14).coerceAtLeast(0)
            when {
                up -> {
                    manualScroll = (manualScroll - 1).coerceAtLeast(0)
                }
                down -> {
                    manualScroll = (manualScroll + 1).coerceAtMost(maxTop)
                }
                backKey || xKey -> {
                    manualOpen = false
                }
                else -> Unit
            }
            return true
        }

        // 游玩统计弹层：上下滚动，B/BACK/X 关闭，其余键吞掉。
        if (statsOpen) {
            val maxTop = (statsList.size - STATS_ROWS).coerceAtLeast(0)
            when {
                up -> {
                    statsScroll = (statsScroll - 1).coerceAtLeast(0)
                }
                down -> {
                    statsScroll = (statsScroll + 1).coerceAtMost(maxTop)
                }
                backKey || xKey -> {
                    statsOpen = false
                }
                else -> Unit
            }
            return true
        }

        val openGame = menuGame
        val openApp = menuApp
        if (openGame != null || openApp != null) {
            val count = if (openGame != null) 8 else if (settings.covers.containsKey(openApp!!.key)) 6 else 5
            when {
                up -> {
                    menuIndex = (menuIndex - 1 + count) % count
                }
                down -> {
                    menuIndex = (menuIndex + 1) % count
                }
                backKey -> {
                    menuGame = null
                    menuApp = null
                }
                okKey -> activateMenu(menuIndex)
                else -> return true
            }
            return true
        }

        // 关于弹层：上下滚动说明，B/BACK/X/A 关闭。
        if (showAbout) {
            when {
                up -> scope.launch { aboutScrollState.animateScrollBy(-120f) }
                down -> scope.launch { aboutScrollState.animateScrollBy(120f) }
                backKey || xKey || okKey -> showAbout = false
                else -> Unit
            }
            return true
        }

        val pageHandled: Boolean = when (page) {
            Page.HOME -> {
                if (zone == Zone.TILES) {
                    when {
                        left -> {
                            if (homeTilesLive.value.isNotEmpty()) {
                                val nx = (tileIndex - 1).coerceAtLeast(0)
                                if (nx != tileIndex) {
                                    tileIndex = nx
                                }
                            }
                        }
                        right -> {
                            if (homeTilesLive.value.isNotEmpty()) {
                                val nx = (tileIndex + 1).coerceAtMost(homeTilesLive.value.lastIndex)
                                if (nx != tileIndex) {
                                    tileIndex = nx
                                }
                            }
                        }
                        down -> {
                            zone = Zone.BAR
                            barIndex = 0
                        }
                        // 上：磁贴行 → 左上角用户头像（A 打开用户/切换用户，下/右回磁贴）。
                        up -> {
                            if (settings.users.getOrNull(settings.current) != null) zone = Zone.AVATAR
                        }
                        okKey -> homeTilesLive.value.getOrNull(tileIndex)?.let { tile ->
                            when (tile) {
                                is HomeTile.Game -> launch(tile.e)
                                is HomeTile.App -> launchApp(tile.a)
                                is HomeTile.Stream -> activateStreamTile(tile.host)
                            }
                        }
                        // + opens this game's 软件信息 sheet; with nothing selected it does nothing.
                        // Y 切换用户（选中卡下方也有提示），X asks before clearing the background.
                        startKey -> homeTilesLive.value.getOrNull(tileIndex)?.let {
                            when (it) {
                                is HomeTile.Game -> openSoftwareInfo(it.e)
                                is HomeTile.App -> openAppInfo(it.a)
                                is HomeTile.Stream -> openMoonlightHosts(fromHosts = true, selectUuid = it.host.uuid, backTo = Page.HOME)
                            }
                        }
                        yKey -> openUserPick()
                        xKey -> {
                            closeOpen = true
                            closeIndex = 1
                        }
                        optKey -> {
                            page = Page.SETTINGS
                            setLevel = 0
                            setIndex = 0
                        }
                        else -> return false
                    }
                } else if (zone == Zone.AVATAR) {
                    when {
                        okKey -> {
                            sfx.play(Slot.CONFIRM)
                            // 多用户：抬头像开选人弹层（切用户 / 新增）；单用户直接改名称头像。
                            if (settings.users.size > 1) {
                                userPickSel = settings.current
                                userPickOpen = true
                            } else {
                                openUserProfile()
                            }
                        }
                        down || right -> zone = Zone.TILES
                        left || up -> Unit
                        yKey -> openUserPick()
                        xKey -> {
                            closeOpen = true
                            closeIndex = 1
                        }
                        optKey -> {
                            page = Page.SETTINGS
                            setLevel = 0
                            setIndex = 0
                        }
                        else -> return false
                    }
                } else {
                    when {
                        left -> {
                            barIndex = (barIndex - 1 + HOME_BAR.size) % HOME_BAR.size
                        }
                        right -> {
                            barIndex = (barIndex + 1) % HOME_BAR.size
                        }
                        up -> {
                            zone = Zone.TILES
                        }
                        okKey -> {
                            activateBar(barIndex)
                        }
                        // No game is selected while the dock has focus: + stays idle; Y 切换用户照常。
                        startKey -> Unit
                        yKey -> openUserPick()
                        xKey -> {
                            closeOpen = true
                            closeIndex = 1
                        }
                        else -> return false
                    }
                }
                true
            }

            Page.LIBRARY -> {
                val list = shownLibLive.value
                val last = list.lastIndex.coerceAtLeast(0)
                when {
                    left -> {
                        libIndex = (libIndex - 1).coerceAtLeast(0)
                    }
                    right -> {
                        libIndex = (libIndex + 1).coerceAtMost(last)
                    }
                    up -> {
                        libIndex = libVerticalNeighbor(list, libTab, libIndex, -1)
                    }
                    down -> {
                        libIndex = libVerticalNeighbor(list, libTab, libIndex, 1)
                    }
                    // 多选模式：A 勾选、+ 加入主页、X 隐藏、Y 删除（移出资料库）、B 完成。
                    libSelect -> when {
                        okKey -> list.getOrNull(libIndex)?.let { toggleLibSel(it) }
                        startKey -> batchPinLib()
                        xKey -> batchHideLib()
                        yKey -> batchRemoveLib()
                        ltKey -> batchRefreshCovers()
                        rtKey -> batchRescan()
                        optKey -> requestBatchUninstall()
                        backKey -> exitLibSelect()
                        else -> return false
                    }
                    rbKey -> {
                        libTab = LibTab.APPS
                        libLetter = null
                        libSearch = ""
                        libIndex = 0
                        if (libSelect) { libSelect = false; libSel = emptySet() }
                    }
                    lbKey -> {
                        libTab = LibTab.GAMES
                        libLetter = null
                        libSearch = ""
                        libIndex = 0
                        if (libSelect) { libSelect = false; libSel = emptySet() }
                    }
                    rtKey -> nextLetter(1)
                    ltKey -> nextLetter(-1)
                    okKey -> list.getOrNull(libIndex)?.let { launchItem(it) }
                    // + 打开主页管理页；Y 打开选项菜单；X 搜索；MENU 多选。
                    startKey -> list.getOrNull(libIndex)?.let { openPinScreen(it) }
                    xKey -> openLibSearch()
                    yKey -> list.getOrNull(libIndex)?.let { openItemMenu(it) }
                    optKey -> enterLibSelect(null)
                    backKey -> {
                        page = Page.HOME
                    }
                    else -> return false
                }
                true
            }

            Page.PIN -> {
                when {
                    up -> {
                        pinIndex = (pinIndex - 1 + PIN_ROW_COUNT) % PIN_ROW_COUNT
                    }
                    down -> {
                        pinIndex = (pinIndex + 1) % PIN_ROW_COUNT
                    }
                    okKey -> activatePinRow(pinIndex)
                    // + again does nothing here; B goes back to the library the page came from.
                    backKey -> {
                        pinItem = null
                        page = Page.LIBRARY
                    }
                    else -> return false
                }
                true
            }

            Page.PAD -> {
                // 按键测试页：按下点亮键帽 + 震一下；SELECT + START 同时按住才退出。
                val padCode = ev.nativeKeyEvent.keyCode
                // 有的手柄（奥丁默认就这样）把左摇杆一起映射成十字键：推杆时会顺带发出
                // DPAD_* 按键，于是"摇杆一动，十字键也亮"。摇杆明显偏向该方向时忽略这条按键。
                val dpadEcho = when (padCode) {
                    21 -> PadAxes.leftX < -0.35f
                    22 -> PadAxes.leftX > 0.35f
                    19 -> PadAxes.leftY < -0.35f
                    20 -> PadAxes.leftY > 0.35f
                    else -> false
                }
                if (dpadEcho) return true
                padPressed[padCode] = true
                lastPadKey = padCode
                val both = android.view.KeyEvent.KEYCODE_BUTTON_SELECT in padPressed.keys &&
                    android.view.KeyEvent.KEYCODE_BUTTON_START in padPressed.keys
                if (both) {
                    padPressed.clear()
                    lastPadKey = null
                    page = Page.HOME
                } else if (ev.nativeKeyEvent.repeatCount == 0) {
                    buzz(ctx)
                }
                true
            }

            Page.DETAIL -> {
                when {
                    up -> {
                        detailIndex = (detailIndex - 1).coerceAtLeast(0)
                    }
                    down -> {
                        detailIndex = (detailIndex + 1).coerceAtMost(detailParts.lastIndex.coerceAtLeast(0))
                    }
                    backKey || okKey -> {
                        val back = detailBackToInfo
                        detailGame = null
                        detailBackToInfo = null
                        if (back != null) {
                            infoGame = back
                            page = Page.HOME
                        } else {
                            page = Page.LIBRARY
                        }
                    }
                    else -> return false
                }
                true
            }

            Page.ALBUM -> {
                val total = albumShots.size
                // 排序/筛选/存储面板打开时：左右（上下）切 8 个选项、A 应用、B 关闭。
                if (albumSelOpen) {
                    when {
                        left || up -> {
                            albumSelIndex = (albumSelIndex - 1 + 8) % 8
                        }
                        right || down -> {
                            albumSelIndex = (albumSelIndex + 1) % 8
                        }
                        okKey -> pickAlbumSel(albumSelIndex)
                        backKey || xKey -> {
                            albumSelOpen = false
                        }
                        else -> return false
                    }
                    return true
                }
                // 选项弹层打开时：上下选、A 执行、B/BACK 关闭，其它键吞掉。
                if (albumMenu) {
                    val items = albumMenuItems(albumShots.getOrNull(if (albumViewing >= 0) albumViewing else albumIndex))
                    when {
                        up -> {
                            albumMenuIndex = (albumMenuIndex - 1 + items.size) % items.size
                        }
                        down -> {
                            albumMenuIndex = (albumMenuIndex + 1) % items.size
                        }
                        okKey -> {
                            albumAction(items[albumMenuIndex.coerceIn(0, items.lastIndex)].second)
                        }
                        backKey || xKey -> {
                            albumMenu = false
                        }
                        else -> return false
                    }
                    return true
                }
                if (albumViewing >= 0) {
                    when {
                        left -> {
                            if (albumViewing > 0) {
                                albumViewing--
                                albumIndex = albumViewing
                            }
                        }
                        right -> {
                            if (albumViewing < total - 1) {
                                albumViewing++
                                albumIndex = albumViewing
                            }
                        }
                        okKey -> {
                            val shot = albumShots.getOrNull(albumViewing)
                            if (albumPickAvatar) {
                                confirmAvatarShot(shot)
                            } else if (shot != null && shot.isVideo) {
                                albumPlay(shot)
                            } else {
                                albumViewing = -1
                            }
                        }
                        menuKey -> {
                            if (!albumPickAvatar) {
                                albumMenu = true
                                albumMenuIndex = 0
                            }
                        }
                        backKey -> {
                            albumViewing = -1
                        }
                        else -> return false
                    }
                } else {
                    when {
                        left -> {
                            if (total > 0) albumIndex = (albumIndex - 1).coerceAtLeast(0)
                        }
                        right -> {
                            if (total > 0) albumIndex = (albumIndex + 1).coerceAtMost(total - 1)
                        }
                        up -> {
                            if (total > 0) albumIndex = (albumIndex - ALBUM_COLS).coerceAtLeast(0)
                        }
                        down -> {
                            if (total > 0) albumIndex = (albumIndex + ALBUM_COLS).coerceAtMost(total - 1)
                        }
                        okKey -> {
                            if (total > 0) {
                                // 选头像模式也先进大图预览，确认后按 A 才设为头像。
                                albumViewing = albumIndex
                                sfx.play(Slot.CONFIRM)
                            }
                        }
                        // Y：打开排序/筛选/存储面板（必须在 menuKey 之前——menuKey 里面包含 yKey）。
                        yKey -> {
                            albumSelIndex = if (albumSortNewest) 0 else 1
                            albumSelOpen = true
                        }
                        menuKey -> {
                            if (total > 0 && !albumPickAvatar) {
                                albumMenu = true
                                albumMenuIndex = 0
                            }
                        }
                        backKey -> {
                            albumPickAvatar = false
                            page = Page.HOME
                        }
                        else -> return false
                    }
                }
                true
            }

            Page.HOSTS -> {
                when {
                    up -> hostHubIndex = (hostHubIndex - 1).coerceAtLeast(0)
                    down -> hostHubIndex = (hostHubIndex + 1).coerceAtMost(hosts.size)
                    okKey -> {
                        if (hostHubIndex == 0) {
                            openMoonlightHosts(fromHosts = true)
                        } else {
                            val h = hosts.getOrNull(hostHubIndex - 1)
                            if (h != null) {
                                sfx.play(Slot.CONFIRM)
                                if (GameLauncher.openHome(ctx, h)) toast(ctx, "已打开 ${h.label}") else toast(ctx, "打不开 ${h.label}")
                            }
                        }
                    }
                    backKey -> page = Page.HOME
                    else -> return false
                }
                true
            }

            Page.MOONLIGHT -> {
                val actions = moonActionsFor(mlHosts.getOrNull(moonHostIndex.coerceIn(0, (mlHosts.size - 1).coerceAtLeast(0))))
                if (moonFocus == 0) {
                    when {
                        up -> moonHostIndex = (moonHostIndex - 1).coerceAtLeast(0)
                        down -> moonHostIndex = (moonHostIndex + 1).coerceAtMost((mlHosts.size - 1).coerceAtLeast(0))
                        right || okKey -> {
                            if (actions.isNotEmpty()) {
                                moonFocus = 1
                                moonActionIndex = 0
                            }
                        }
                        backKey -> page = moonBackPage
                        else -> return false
                    }
                } else {
                    val n = actions.size.coerceAtLeast(1)
                    when {
                        up -> moonActionIndex = (moonActionIndex - 1 + n) % n
                        down -> moonActionIndex = (moonActionIndex + 1) % n
                        left || backKey -> {
                            moonFocus = 0
                            moonActionIndex = 0
                        }
                        okKey -> actions.getOrNull(moonActionIndex)?.takeIf { it.enabled }?.let { runMoonlightAction(it.id) }
                        else -> return false
                    }
                }
                true
            }

            Page.SETTINGS -> {
                // Level 0: the left-hand category list is focused. Level 1: the rows on the right.
                // 十字键左右在两栏之间切换；
                // up/down moves inside whichever column has focus. A/B keep their old roles.
                when {
                    left -> {
                        if (setLevel != 0) {
                            setLevel = 0
                        }
                    }
                    right -> {
                        if (setLevel != 1) {
                            setLevel = 1
                            setIndex = 0
                        }
                    }
                    up -> {
                        if (setLevel == 0) {
                            setGroup = (setGroup - 1).coerceAtLeast(0)
                            setIndex = 0
                        } else {
                            setIndex = (setIndex - 1).coerceAtLeast(0)
                        }
                    }
                    down -> {
                        if (setLevel == 0) {
                            setGroup = (setGroup + 1).coerceAtMost(groupsLive.value.lastIndex.coerceAtLeast(0))
                            setIndex = 0
                        } else {
                            setIndex = (setIndex + 1).coerceAtMost(rowsLive.value.lastIndex.coerceAtLeast(0))
                        }
                    }
                    okKey -> {
                        if (setLevel == 0) {
                            setLevel = 1
                            setIndex = 0
                        } else {
                            rowsLive.value.getOrNull(setIndex)?.let { activateSetting(it) }
                        }
                    }
                    backKey -> {
                        if (setLevel == 1) {
                            setLevel = 0
                        } else {
                            page = Page.HOME
                        }
                    }
                    else -> return false
                }
                true
            }
        }
        if (!pageHandled) return false
        return true
    }

    // handleKey 已定义：挂到全局路由（每次重组刷新一次，开销可忽略）
    val __hkRef = ::handleKey
    handleKeyRef.value = __hkRef

    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            fr.requestFocus()
        } catch (e: Exception) {
        }
    }

    // Dialogs that grab Compose focus (the rename field above all) leave the root unfocused when
    // they close, and then every hardware key dies with the UI still animating. Whenever the last
    // overlay is gone, hand focus back to the root box.
    val overlaysGone = page != Page.DETAIL && !setupOpen && !lockOpen &&
        !idleSaverOpen &&
        !renameOpen && !closeOpen && !clearDataOpen && !uninstallOpen && !batchUninstallAsk && !updOpen && !storageOpen &&
        !userPickOpen && userDelAsk < 0 && !userProfileOpen && !avatarPickOpen && !manualOpen && !statsOpen && !pickOpen &&
        !albumSelOpen && !albumMenu && albumViewing < 0 && !albumPickAvatar && !powerOpen && !quickOpen && !showAbout &&
        launchOverlay == null &&
        switchAsk == null && diagText == null &&
        launchFailInfo == null && saveRestoreAsk == null &&
        infoGame == null && infoApp == null && menuGame == null && menuApp == null &&
        pinItem == null
    LaunchedEffect(overlaysGone) {
        if (overlaysGone) {
            kotlinx.coroutines.delay(120)
            try {
                fr.requestFocus()
            } catch (e: Exception) {
            }
        }
    }

    // 每次换一屏更新弹层都从正文顶部开始看（重试/发现新版本后不沿用上次滚动位置）。
    LaunchedEffect(updOpen, updKind) {
        if (updOpen) updScrollState.scrollTo(0)
    }

    // 冷启动时若配置了多个用户，解锁后自动弹一次选人（v1.0.267 恢复多用户）。
    // 只弹一次：回游戏/回桌面不重弹；锁屏/首启向导期间不弹，避免按键被弹层吃掉。
    LaunchedEffect(setupOpen, lockOpen) {
        if (!bootUserAsked && !setupOpen && !lockOpen) {
            bootUserAsked = true
            // 只在冷启动就绪的那一刻判断一次；会话中途新增用户不自动弹层。
            if (settings.users.size > 1) {
                userPickSel = settings.current
                userPickOpen = true
            }
        }
    }

    // 空闲屏保与自动熄屏：每 2 秒看一次自上次输入过了多久（分钟级定时，2 秒精度足够）。
    // 任务只在启动器前台时运行（MainActivity 的 onResume/onPause 维护 UiIdle.foreground）。
    LaunchedEffect(settings.idleSaverMin, settings.sleepTimerMin, page, modalUpNow, lockOpen, setupOpen) {
        var sleeping = false
        while (true) {
            delay(2_000L)
            if (!UiIdle.foreground) {
                sleeping = false
                continue
            }
            val idle = android.os.SystemClock.uptimeMillis() - UiIdle.last
            if (settings.sleepTimerMin > 0 && !sleeping &&
                idle >= settings.sleepTimerMin * 60_000L
            ) {
                sleeping = true
                val r = PowerCtl.sleep(ctx)
                if (r.isFailure) toast(ctx, r.exceptionOrNull()?.message ?: "休眠失败")
                continue
            }
            if (!idleSaverOpen && settings.idleSaverMin > 0 &&
                idle >= settings.idleSaverMin * 60_000L &&
                page == Page.HOME && !modalUpNow && !lockOpen && !setupOpen
            ) {
                idleSaverOpen = true
            }
        }
    }

    BackHandler(enabled = true) {
        if (lockOpen) {
            if (!lockFade) lockPress(android.view.KeyEvent.KEYCODE_BACK)
        } else if (quickOpen) {
            if (quickHudSub) quickHudSub = false
            else if (quickPerfSub) quickPerfSub = false
            else if (quickWifiSub) quickWifiSub = false
            else if (quickBleSub) quickBleSub = false
            else quickOpen = false
        } else if (setupOpen) {
            finishSetup(false)
        } else if (idleSaverOpen) {
            idleSaverOpen = false
            UiIdle.poke()
        } else if (launchFailInfo != null) {
            launchFailInfo = null
        } else if (saveRestoreAsk != null) {
            saveRestoreAsk = null
        } else if (diagText != null) {
            diagText = null
        } else if (launchOverlay != null) {
            cancelPendingLaunch()
        } else if (storageOpen) {
            storageOpen = false
        } else if (renameOpen) {
            renameOpen = false
            storeEditField = ""
            argsTargetKey = null
            hideIme()
        } else if (pickOpen) {
            pickOpen = false
        } else if (userDelAsk >= 0) {
            userDelAsk = -1
        } else if (userPickOpen) {
            userPickOpen = false
        } else if (avatarPickOpen) {
            avatarPickOpen = false
        } else if (userProfileOpen) {
            userProfileOpen = false
        } else if (showAbout) {
            showAbout = false
        } else if (manualOpen) {
            manualOpen = false
        } else if (statsOpen) {
            statsOpen = false
        } else if (closeOpen) {
            closeOpen = false
        } else if (updOpen) {
            closeUpdate()
        } else if (infoGame != null) {
            infoGame = null
        } else if (batchUninstallAsk) {
            batchUninstallAsk = false
        } else if (uninstallOpen) {
            uninstallOpen = false
        } else if (clearDataOpen) {
            clearDataOpen = false
        } else if (infoApp != null) {
            infoApp = null
        } else if (switchAsk != null) {
            switchAsk = null
        } else if (powerOpen) {
            if (powerLevel == 1) {
                powerLevel = 0
                powerIndex = 1
            } else {
                powerOpen = false
            }
        } else if (menuGame != null || menuApp != null) {
            menuGame = null
            menuApp = null
        } else if (page == Page.DETAIL) {
            val back = detailBackToInfo
            detailGame = null
            detailBackToInfo = null
            if (back != null) {
                infoGame = back
                page = Page.HOME
            } else {
                page = Page.LIBRARY
            }
        } else if (page == Page.ALBUM && albumMenu) {
            albumMenu = false
        } else if (page == Page.ALBUM && albumSelOpen) {
            albumSelOpen = false
        } else if (page == Page.ALBUM && albumViewing >= 0) {
            albumViewing = -1
        } else if (page == Page.ALBUM && albumPickAvatar) {
            albumPickAvatar = false
            page = Page.HOME
        } else if (page == Page.LIBRARY && libSelect) {
            exitLibSelect()
        } else if (page == Page.SETTINGS && setLevel == 1) {
            setLevel = 0
        } else if (page == Page.PIN) {
            pinItem = null
            page = Page.LIBRARY
        } else if (page == Page.MOONLIGHT) {
            page = moonBackPage
        } else if (page == Page.HOSTS) {
            page = Page.HOME
        } else if (page != Page.HOME) {
            page = Page.HOME
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(fr)
            .focusable()
            // 键处理改由 KeyRouter（Activity 层全局转发）驱动，见 LaunchedEffect 注册
    ) {
        when (page) {
            Page.HOME -> HomeScreen(
                tiles = homeTiles,
                selected = tileIndex,
                zone = zone,
                barIndex = barIndex,
                settings = settings,
                clock = clock,
                battery = battery,
                charging = charging,
                batteryPresent = batteryPresent,
                loading = loading,
                allFiles = allFiles,
                fx = settings.homeFx,
                runningKey = running?.key,
                runningAlive = runAlive == true,
                runningAvatar = settings.avatar,
                runningUserName = settings.nickname,
                onSelect = {
                    if (it != tileIndex) {
                        tileIndex = it
                        sfx.play(Slot.MOVE)
                    }
                },
                onLaunch = { tile ->
                    when (tile) {
                        is HomeTile.Game -> launch(tile.e)
                        is HomeTile.App -> launchApp(tile.a)
                        is HomeTile.Stream -> activateStreamTile(tile.host)
                    }
                },
                onSwitchUser = { openUserPick() },
                onAvatar = {
                    sfx.play(Slot.CONFIRM)
                    // 多用户：点头像开选人弹层（切用户 / 新增）；单用户仍直接改名称头像。
                    if (settings.users.size > 1) {
                        userPickSel = settings.current
                        userPickOpen = true
                    } else {
                        openUserProfile()
                    }
                },
                onGrant = { openAllFilesPage(ctx) },
                onBar = { idx ->
                    activateBar(idx)
                },
                // 触屏没有 HOME 键：在主页空白处（或任意未被卡片吃掉的位置）长按也能开面板。
                onSoftwareInfo = {
                    when (val tile = homeTiles.getOrNull(tileIndex)) {
                        is HomeTile.Game -> openSoftwareInfo(tile.e)
                        is HomeTile.App -> openAppInfo(tile.a)
                        is HomeTile.Stream -> openMoonlightHosts(fromHosts = true, selectUuid = tile.host.uuid, backTo = Page.HOME)
                        null -> {}
                    }
                },
                onCloseSoftware = {
                    sfx.play(Slot.CONFIRM)
                    closeOpen = true
                    closeIndex = 1
                },
                onStart = {
                    when (val tile = homeTiles.getOrNull(tileIndex)) {
                        is HomeTile.Game -> launch(tile.e)
                        is HomeTile.App -> launchApp(tile.a)
                        is HomeTile.Stream -> activateStreamTile(tile.host)
                        null -> {}
                    }
                },
            )

            Page.LIBRARY -> LibraryScreen(
                tab = libTab,
                games = libColumns.first,
                apps = libColumns.second,
                selected = libIndex,
                letter = libLetter,
                query = libSearch,
                settings = settings,
                onTab = {
                    libTab = it; libIndex = 0
                    if (libSelect) { libSelect = false; libSel = emptySet() }
                    sfx.play(Slot.MOVE)
                },
                onLetter = { libLetter = it; libIndex = 0; sfx.play(Slot.MOVE) },
                onSelect = { libIndex = it; sfx.play(Slot.MOVE) },
                onLaunch = { launchItem(it) },
                onMenu = { openItemMenu(it) },
                onPinSelected = { openPinScreen(it) },
                onSearch = {
                    if (libSelect) { libSelect = false; libSel = emptySet() }
                    openLibSearch()
                },
                onClearSearch = { libSearch = ""; libIndex = 0; sfx.play(Slot.BACK) },
                onCycleSort = { cycleLibSort() },
                onBack = {
                    if (libSelect) exitLibSelect()
                    else { sfx.play(Slot.BACK); page = Page.HOME }
                },
                selectMode = libSelect,
                selectedKeys = libSel,
                hiddenCount = settings.libHidden.size,
                onEnterSelect = { enterLibSelect(null) },
                onToggleSelect = { toggleLibSel(it) },
                onExitSelect = { exitLibSelect() },
                onBatchRemove = { batchRemoveLib() },
                onBatchHide = { batchHideLib() },
                onBatchPin = { batchPinLib() },
                onRestoreHidden = { restoreLibHidden() },
                onLongSelect = { item ->
                    if (!libSelect) enterLibSelect(item) else toggleLibSel(item)
                },
                onBatchRefresh = { batchRefreshCovers() },
                onBatchUninstall = { requestBatchUninstall() },
                onBatchRescan = { batchRescan() },
            )

            Page.PIN -> pinItem?.let { item ->
                PinToHomeScreen(
                    item = item,
                    onHome = isOnHome(item),
                    statusLabel = if (isOnHome(item)) "已添加到主屏幕" else "未添加到主屏幕",
                    rowIndex = pinIndex,
                    settings = settings,
                    onRow = { activatePinRow(it) },
                    onBack = {
                        sfx.play(Slot.BACK)
                        pinItem = null
                        page = Page.LIBRARY
                    },
                    onConfirm = { activatePinRow(pinIndex) },
                )
            }

            Page.PAD -> ControllerScreen(
                pressed = padPressed.keys.toSet(),
                lastCode = lastPadKey,
                onExit = {
                    padPressed.clear()
                    lastPadKey = null
                    page = Page.HOME
                },
            )

            Page.DETAIL -> detailGame?.let { g ->
                GameDetailScreen(
                    entry = g,
                    cover = settings.covers[g.key] ?: g.iconPath,
                    hostLabel = settings.hostOf(g).label,
                    parts = detailParts,
                    scanning = detailScanning,
                    selected = detailIndex,
                    onSelect = { detailIndex = it },
                    onBack = {
                        sfx.play(Slot.BACK)
                        val back = detailBackToInfo
                        detailGame = null
                        detailBackToInfo = null
                        if (back != null) {
                            infoGame = back
                            page = Page.HOME
                        } else {
                            page = Page.LIBRARY
                        }
                    },
                )
            }

            Page.ALBUM -> AlbumScreen(
                shots = albumShots,
                selected = albumIndex,
                loading = albumLoading,
                viewing = albumViewing,
                menuOpen = albumMenu,
                menuIndex = albumMenuIndex,
                sortNewest = albumSortNewest,
                filter = albumFilter,
                storage = albumStorage,
                selOpen = albumSelOpen,
                selIndex = albumSelIndex,
                pickAvatar = albumPickAvatar,
                onSelect = { albumIndex = it; sfx.play(Slot.MOVE) },
                onOpen = {
                    // 网格点图 / 底部 A：进入大图预览；选头像模式在预览里再确认。
                    albumViewing = albumIndex
                    sfx.play(Slot.CONFIRM)
                },
                onConfirmAvatar = { confirmAvatarShot(albumShots.getOrNull(albumViewing.coerceAtLeast(0))) },
                onPlay = { i -> albumShots.getOrNull(i)?.let { albumPlay(it) } },
                onMenu = { sfx.play(Slot.MOVE); albumMenu = true; albumMenuIndex = 0 },
                onMenuPick = { i ->
                    albumMenuIndex = i
                    albumAction(albumMenuItems(albumShots.getOrNull(if (albumViewing >= 0) albumViewing else albumIndex))[i].second)
                },
                onSelector = { i ->
                    albumSelIndex = i
                    albumSelOpen = true
                },
                onPick = { i -> pickAlbumSel(i) },
                onClose = { sfx.play(Slot.BACK); albumPickAvatar = false; page = Page.HOME },
                onViewBack = { sfx.play(Slot.BACK); albumViewing = -1 },
                onStep = { d ->
                    if (albumShots.isNotEmpty()) {
                        val cur = albumViewing.coerceIn(0, albumShots.lastIndex)
                        val next = (cur + d).coerceIn(0, albumShots.lastIndex)
                        if (next != cur) sfx.play(Slot.MOVE)
                        albumViewing = next
                        albumIndex = next
                    }
                },
                onMenuClose = { sfx.play(Slot.BACK); albumMenu = false },
            )

            Page.HOSTS -> HostsHubScreen(
                moonHosts = mlHosts,
                localHosts = hosts,
                moonInstalled = MoonlightList.isInstalled(ctx),
                selected = hostHubIndex.coerceIn(0, hosts.size.coerceAtLeast(0)),
                onSelect = { hostHubIndex = it.coerceIn(0, hosts.size.coerceAtLeast(0)); sfx.play(Slot.MOVE) },
                onOpenMoonlight = { openMoonlightHosts(fromHosts = true) },
                onOpenLocal = { h ->
                    sfx.play(Slot.CONFIRM)
                    if (GameLauncher.openHome(ctx, h)) toast(ctx, "已打开 ${h.label}") else toast(ctx, "打不开 ${h.label}")
                },
                onBack = {
                    sfx.play(Slot.BACK)
                    page = Page.HOME
                },
            )

            Page.MOONLIGHT -> {
                val selHost = moonHostIndex.coerceIn(0, (mlHosts.size - 1).coerceAtLeast(0))
                val actions = moonActionsFor(mlHosts.getOrNull(selHost))
                MoonlightHostsScreen(
                    hosts = mlHosts,
                    selectedHost = selHost,
                    focus = moonFocus,
                    actionIndex = moonActionIndex.coerceIn(0, (actions.size - 1).coerceAtLeast(0)),
                    actions = actions,
                    installed = MoonlightList.isInstalled(ctx),
                    loadError = MoonlightList.lastError,
                    onSelectHost = {
                        moonHostIndex = it
                        moonFocus = 0
                        moonActionIndex = 0
                        sfx.play(Slot.MOVE)
                    },
                    onAction = { id ->
                        sfx.play(Slot.CONFIRM)
                        runMoonlightAction(id)
                    },
                    onBack = {
                        sfx.play(Slot.BACK)
                        page = moonBackPage
                    },
                )
            }

            Page.SETTINGS -> SettingsScreen(
                groups = groups,
                groupIndex = setGroup,
                rowIndex = setIndex,
                level = setLevel,
                onPick = { r ->
                    setLevel = 1
                    setIndex = rows.indexOf(r).coerceAtLeast(0)
                    activateSetting(r)
                },
                onCategory = { i ->
                    sfx.play(Slot.MOVE)
                    setGroup = i
                    setIndex = 0
                    if (setLevel == 0) {
                        setLevel = 1
                    } else {
                    }
                },
                onBackToGroups = {
                    sfx.play(Slot.BACK)
                    setLevel = 0
                    setIndex = 0
                },
                onBack = { sfx.play(Slot.BACK); page = Page.HOME },
            )
        }

        menuGame?.let { g ->
            val kindText = if (settings.kindOf(LibItem.Game(g)) == LibKind.GAME)
                "归类：移到 安卓软件" else "归类：移到 我的游戏"
            GameMenu(g, menuIndex, settings, kindText, libSortLabel(settings.libSort), onPick = { activateMenu(it) })
        }
        menuApp?.let { a ->
            val kindText = if (settings.kindOf(LibItem.App(a)) == LibKind.GAME)
                "归类：移到 安卓软件" else "归类：移到 我的游戏"
            AppOptionsMenu(
                a, menuIndex, kindText, libSortLabel(settings.libSort),
                settings.covers.containsKey(a.key), onPick = { activateMenu(it) },
            )
        }

        if (manualOpen) {
            ManualOverlay(
                scroll = manualScroll,
                onScroll = { d ->
                    val maxTop = (MANUAL_LINES.size - 14).coerceAtLeast(0)
                    manualScroll = (manualScroll + d).coerceIn(0, maxTop)
                },
                onClose = { manualOpen = false },
            )
        }

        if (statsOpen) {
            StatsOverlay(
                entries = statsList,
                scroll = statsScroll,
                onScroll = { d ->
                    val maxTop = (statsList.size - STATS_ROWS).coerceAtLeast(0)
                    statsScroll = (statsScroll + d).coerceIn(0, maxTop)
                },
                onClose = { statsOpen = false },
            )
        }

        if (storageOpen) {
            val rep = storageReport
            if (rep != null) {
                StorageSheet(
                    report = rep,
                    sel = storageSel,
                    onPick = { i -> storagePick(i) },
                    onClose = { storageOpen = false },
                )
            }
        }

        if (pickOpen) {
            FilePickerOverlay(
                title = pickTitle(pickMode),
                mode = pickMode,
                dir = pickDir,
                entries = pickEntries,
                sel = pickIndex,
                error = pickError,
                canChooseDir = pickMode == "tree" || pickMode == "export_cfg" || pickMode == "soundpack",
                dirActionLabel = pickDirLabel(pickMode),
                onPick = { sfx.play(Slot.MOVE); pickIndex = it },
                onConfirm = { f -> pickConfirm(f) },
                onUp = { sfx.play(Slot.MOVE); pickGoUp() },
                onChooseDir = { pickChooseDir() },
                onClose = { sfx.play(Slot.BACK); pickOpen = false },
            )
        }

        if (powerOpen) {
            PowerMenu(
                level = powerLevel,
                index = powerIndex,
                onPick = { activatePower(powerLevel, it) },
                onCancel = { sfx.play(Slot.BACK); powerOpen = false }
            )
        }

        infoGame?.let { g ->
            SoftwareInfoSheet(
                game = g,
                cover = settings.covers[g.key] ?: g.iconPath,
                settings = settings,
                intro = GameIntro.decode(settings.descriptions[g.key]),
                introBusy = infoBusy,
                onHome = isOnHome(LibItem.Game(g)),
                saveSize = saveSizeText,
                saveHasBackup = saveHasBackup,
                menuIndex = infoMenu,
                rowIndex = infoRow,
                level = infoLevel,
                onMenu = { i ->
                    infoMenu = i
                    infoLevel = 1
                    infoRow = 0
                },
                onRow = { i ->
                    infoLevel = 1
                    infoRow = i
                    activateInfoRow(i)
                },
                onClose = { infoGame = null },
                onBack = {
                    if (infoLevel == 1) infoLevel = 0 else infoGame = null
                },
            )
        }

        infoApp?.let { a ->
            AppSoftwareSheet(
                app = a,
                cover = settings.covers[a.key],
                onHome = isOnHome(LibItem.App(a)),
                sizeLabel = appSize,
                menuIndex = infoMenu,
                rowIndex = infoRow,
                level = infoLevel,
                onMenu = { i ->
                    infoMenu = i
                    infoLevel = 1
                    infoRow = 0
                },
                onRow = { i ->
                    infoLevel = 1
                    infoRow = i
                    activateAppInfoRow(i)
                },
                onClose = { infoApp = null },
                onBack = {
                    if (infoLevel == 1) infoLevel = 0 else infoApp = null
                },
            )
        }

        if (closeOpen) {
            val tile = homeTiles.getOrNull(tileIndex)
            val closeTitle = when (tile) {
                is HomeTile.Game -> tile.e.name
                is HomeTile.App -> tile.a.label
                is HomeTile.Stream -> tile.host.label
                null -> null
            }
            val closeCover = when (tile) {
                is HomeTile.Game -> settings.covers[tile.e.key] ?: tile.e.iconPath
                is HomeTile.App -> settings.covers[tile.a.key] ?: tile.a.artPath
                is HomeTile.Stream -> streamCoverFile(ctx, tile.host.online)
                null -> null
            }
            CloseSoftwareDialog(
                title = closeTitle,
                cover = closeCover,
                index = closeIndex,
                onPick = { i ->
                    closeIndex = i
                    if (i == 1) confirmClose() else {
                        closeOpen = false
                    }
                }
            )
        }

        if (renameOpen) {
            RenameDialog(
                draft = renameDraft,
                title = when {
                    storeEditField == "args" -> "启动参数"
                    storeEditField == "user_add" -> "添加用户"
                    storeEditField == "user_rename" -> "重命名用户"
                    storeEditField == "app_rename" -> "重命名"
                    storeEditField == "lib_search" -> "搜索资料库"
                    storeEditField == "update_url" -> "更新源地址"
                    storeEditField == "cover_base" -> "封面源地址"
                    storeEditField == "ml_wake_url" -> "远程唤醒地址"
                    storeEditField == "ml_wake_token" -> "远程唤醒密钥"
                    else -> "更改名称"
                },
                subtitle = when {
                    storeEditField == "args" ->
                        "按 am start 的写法敲：--es 键 文本 --ez 布尔开关 --ei 整数。清空保存即删除；键与启动器自己的重复时会被丢弃。"
                    storeEditField == "user_add" ->
                        "新用户从干净状态开始，各用户的封面、隐藏、游玩时长与启动参数互不影响。"
                    storeEditField == "user_rename" ->
                        "改名只影响显示，各用户的数据互不移动。"
                    storeEditField == "app_rename" ->
                        "只改这里的显示名；主页与库页面都会同步，DroidDeck 里的原名不变。"
                    storeEditField == "lib_search" ->
                        "输入名称或包名关键词，列表实时过滤；留空显示全部。"
                    storeEditField == "update_url" ->
                        "填写 update.json 的完整 https 地址；留空 = 未配置更新源（Dock「启动器更新」会提示未配置，可自行下载新版）。"
                    storeEditField == "cover_base" ->
                        "填写封面源基址（以 / 结尾，按 <基址><标题ID>.jpg 取图）；留空 = 不联网下载标题封面，优先用本地容器图标（NUP/NX/明文 NSP·XCI）。"
                    storeEditField == "ml_wake_url" ->
                        "填写允许远程唤醒的 HTTPS 接口地址（可走 frp 到 NAS）；留空 = 只尝试本机局域网广播 WoL。"
                    storeEditField == "ml_wake_token" ->
                        "远程唤醒接口要求的访问密钥（请求头 X-DroidHand-Wake-Token）；留空 = 不携带。"
                    else ->
                        "主页游戏框和「我的游戏」都会同步使用新名字。"
                },
                maxLen = when {
                    storeEditField == "user_rename" || storeEditField == "user_add" -> 20
                    storeEditField == "app_rename" -> 60
                    storeEditField == "lib_search" -> 60
                    storeEditField == "update_url" -> 300
                    storeEditField == "cover_base" -> 300
                    storeEditField == "ml_wake_url" -> 300
                    storeEditField == "ml_wake_token" -> 200
                    else -> null
                },
                allowEmpty = storeEditField == "args" || storeEditField == "lib_search" ||
                    storeEditField == "update_url" || storeEditField == "cover_base" ||
                    storeEditField == "ml_wake_url" || storeEditField == "ml_wake_token",
                onDraft = { v ->
                    renameDraft = v
                    if (storeEditField == "lib_search") libSearch = v
                },
                onSave = {
                    when {
                        storeEditField == "args" -> saveGameArgs()
                        storeEditField == "update_url" -> saveUpdateUrl()
                        storeEditField == "cover_base" -> saveCoverBase()
                        storeEditField == "ml_wake_url" -> saveMlWakeUrl()
                        storeEditField == "ml_wake_token" -> saveMlWakeToken()
                        storeEditField == "user_rename" || storeEditField == "user_add" -> saveUserField()
                        storeEditField == "app_rename" -> saveAppRename()
                        storeEditField == "lib_search" -> {
                            renameOpen = false
                            storeEditField = ""
                            hideIme()
                        }
                        else -> saveRename()
                    }
                },
                onCancel = {
                    renameOpen = false
                    storeEditField = ""
                    argsTargetKey = null
                    hideIme()
                },
            )
        }

        if (updOpen) {
            val m = updManifest
            val pkg = try {
                ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            } catch (e: Exception) {
                null
            }
            val curName = pkg?.versionName ?: "未知版本"
            val curCode = Updater.currentVersionCode(ctx)
            when (updKind) {
                "check" -> UpdateDialog(
                    "检查更新", "正在连接更新服务器…", null, listOf("取消"), 0,
                    scroll = updScrollState,
                ) { updateAct(0) }
                "avail" -> {
                    val sizeMb = m?.size?.takeIf { it > 0 }?.let {
                        String.format(java.util.Locale.US, "%.1f MB", it / 1048576.0)
                    } ?: "大小未知"
                    UpdateDialog(
                        "发现新版本 ${m?.versionName ?: ""}",
                        buildString {
                            append("当前 $curName（$curCode）→ 新版本 ${m?.versionName ?: ""}（${m?.versionCode ?: 0}），下载包 $sizeMb。")
                            val notes = m?.notes.orEmpty().trim()
                            if (notes.isNotEmpty()) {
                                append("\n\n")
                                append(notes)
                            }
                        },
                        null, listOf("立即更新", "稍后"), updSel,
                        scroll = updScrollState,
                    ) { updateAct(it) }
                }
                "dl" -> UpdateDialog(
                    "正在下载 ${m?.versionName ?: ""}",
                    "下载完会校验 sha256，再尝试安装；如系统需要确认，会打开安装器。",
                    updPct, listOf("取消"), 0,
                    scroll = updScrollState,
                ) { updateAct(0) }
                "latest" -> UpdateDialog(
                    "已是最新版本",
                    "当前 $curName（$curCode），服务端 ${m?.versionName ?: "同版本"}。",
                    null, listOf("关闭"), updSel,
                    scroll = updScrollState,
                ) { updateAct(it) }
                "fail" -> {
                    // 校验失败 / 下载安装失败 / 检查清单失败分开给标题与下一步指引，不只丢 raw 错误。
                    val checksumFail = updErr.startsWith("sha256") || updErr.startsWith("大小不符")
                    val title = when {
                        checksumFail -> "下载校验失败"
                        updFailStage == "dl" -> "下载或安装失败"
                        else -> "检查更新失败"
                    }
                    val body = buildString {
                        append(updErr)
                        append("\n\n")
                        when {
                            checksumFail ->
                                append("下载包校验没通过，已丢弃不会安装。点「重试」重新下载；多次失败可到共享目录手动安装最新 APK。")
                            updFailStage == "dl" ->
                                append("点「重试」重新下载；如仍失败，可到共享目录手动安装最新 APK。")
                            else ->
                                append("请检查网络后点「重试」；连不上服务器时也可以到共享目录手动安装最新 APK。")
                        }
                    }
                    UpdateDialog(title, body, null, listOf("重试", "关闭"), updSel, scroll = updScrollState) { updateAct(it) }
                }
                "perm" -> UpdateDialog(
                    "需要安装权限",
                    "请在系统设置里允许本应用安装未知应用，然后回来重试更新。",
                    null, listOf("去设置", "关闭"), updSel,
                    scroll = updScrollState,
                ) { updateAct(it) }
            }
        }

        if (userPickOpen) {
            UserSheet(
                users = settings.users,
                current = settings.current,
                sel = userPickSel,
                onMove = { i ->
                    if (i in 0..settings.users.size && i != userPickSel) {
                        userPickSel = i
                        sfx.play(Slot.MOVE)
                    }
                },
                onConfirm = { i ->
                    if (i == settings.users.size) openAddUser() else pickUser(i)
                },
                onAdd = {
                    sfx.play(Slot.CONFIRM)
                    openAddUser()
                },
                onEdit = {
                    sfx.play(Slot.CONFIRM)
                    userPickOpen = false
                    openUserProfile()
                },
                onClose = { userPickOpen = false },
            )
        }

        if (userDelAsk >= 0) {
            UserDeleteDialog(
                name = settings.users.getOrNull(userDelAsk)?.name ?: "",
                index = userDelIndex,
                onPick = { i ->
                    userDelIndex = i
                    if (i == 1) confirmDeleteUser() else userDelAsk = -1
                },
            )
        }

        if (userProfileOpen) {
            UserProfileDialog(
                name = settings.nickname,
                avatarPath = settings.users.getOrNull(settings.current)?.avatar,
                index = userProfileSel,
                canDelete = settings.users.size > 1,
                onPick = { i ->
                    when (i) {
                        0 -> {
                            userProfileOpen = false
                            storeEditField = "user_rename"
                            argsTargetKey = null
                            renameDraft = settings.nickname
                            renameOpen = true
                        }
                        1 -> {
                            avatarPickSel = avatarPickIndex(settings.users.getOrNull(settings.current)?.avatar)
                            avatarPickOpen = true
                        }
                        2 -> {
                            if (settings.users.size > 1) {
                                userProfileOpen = false
                                userDelIndex = 0
                                userDelAsk = settings.current
                            } else {
                                userProfileOpen = false
                            }
                        }
                        else -> {
                            userProfileOpen = false
                        }
                    }
                },
            )
        }

        if (avatarPickOpen) {
            AvatarPickerDialog(
                name = settings.nickname,
                avatar = settings.users.getOrNull(settings.current)?.avatar,
                index = avatarPickSel,
                onPick = chooseAvatar,
            )
        }

        if (showAbout) {
            AboutOverlay(
                versionLabel = versionLabel,
                scroll = aboutScrollState,
                onClose = { showAbout = false },
            )
        }

        if (idleSaverOpen) {
            IdleSaverOverlay(onWake = {
                idleSaverOpen = false
                UiIdle.poke()
            })
        }

        if (lockOpen) {
            LockScreen(
                count = lockCount,
                fading = lockFade,
                taps = settings.unlockTaps.coerceIn(2, 5),
                // 总开关（设置里「隐藏」）永远优先；锁屏只在亮屏触发，太阳图标必画。
                showGear = settings.lockGear && lockByWake,
                onTap = { lockPress(-100) },
                onSleep = {
                    scope.launch {
                        val r = PowerCtl.sleep(ctx)
                        if (r.isFailure) toast(ctx, r.exceptionOrNull()?.message ?: "休眠失败")
                    }
                },
            )
        }

        if (clearDataOpen) {
            ClearDataDialog(
                app = infoApp,
                index = clearDataIndex,
                onPick = { i ->
                    clearDataIndex = i
                    if (i == 1) confirmClearData() else {
                        clearDataOpen = false
                    }
                }
            )
        }

        if (uninstallOpen) {
            UninstallDialog(
                app = infoApp,
                index = uninstallIndex,
                onPick = { i ->
                    uninstallIndex = i
                    if (i == 1) confirmUninstall() else {
                        uninstallOpen = false
                    }
                }
            )
        }

        if (batchUninstallAsk) {
            val n = batchUninstallKeys.size
            ConfirmOverlay(
                title = "批量卸载",
                message = "确定卸载选中的 $n 个应用？卸载后应用及其数据会被移除。",
                confirmLabel = "卸载",
                danger = true,
                selected = batchUninstallSel,
                onConfirm = { confirmBatchUninstall() },
                onCancel = { batchUninstallAsk = false },
            )
        }

        LaunchOverlayHost(state = launchOverlay, onCancel = { cancelPendingLaunch() })
    }

    // 首启 3 步向导：状态与按键都在 App.kt，组件只负责画；锁屏期间不弹。
    if (setupOpen && !lockOpen) {
        SetupWizardOverlay(
            step = setupStep,
            sel = setupSel,
            netCover = settings.netCover,
            netIntro = settings.netIntro,
            onPick = { i ->
                when (setupStep) {
                    0 -> if (i == 0) {
                        setupStep = 1
                        setupSel = 0
                    } else finishSetup(false)
                    1 -> when (i) {
                        2 -> {
                            setupStep = 0
                            setupSel = 1
                        }
                        3 -> {
                            setupStep = 2
                            setupSel = 0
                        }
                    }
                    else -> finishSetup(i == 1)
                }
            },
            onToggle = { cover ->
                if (cover) Store.update { it.copy(netCover = !it.netCover) }
                else Store.update { it.copy(netIntro = !it.netIntro) }
            },
        )
    }

    diagText?.let { text ->
        NoticeOverlay(title = diagTitle, message = text, onClose = { diagText = null })
    }

    switchAsk?.let { (fromName, target) ->
        ConfirmOverlay(
            title = "正在运行其他游戏",
            message = "正在游玩「$fromName」，启动「${target.name}」会关闭它，未保存的进度将丢失。是否继续？",
            confirmLabel = "关闭并开始",
            selected = switchAskSel,
            onConfirm = { confirmSwitch() },
            onCancel = { switchAsk = null },
        )
    }

    // 1.0.289：发现新游戏的轻提示（自动消失，不阻塞操作）。
    LaunchedEffect(newGamesToast) {
        val names = newGamesToast
        if (names.isNotEmpty()) {
            toast(ctx, "发现新游戏：${names.take(3).joinToString("、")}" + if (names.size > 3) " 等 ${names.size} 款" else "")
            newGamesToast = emptyList()
        }
    }

    // 1.0.289：启动失败 / 存档还原确认弹窗（画在主窗口里，手柄按键直接处理）。
    launchFailInfo?.let { (title, reason) ->
        NoticeOverlay(title = title, message = reason, onClose = { launchFailInfo = null })
    }
    saveRestoreAsk?.let { (g, host) ->
        SaveRestoreOverlay(
            gameName = g.name,
            backupName = SaveBackup.latestBackup(g.titleId)?.name ?: "",
            onConfirm = {
                saveRestoreAsk = null
                scope.launch {
                    val (ok, msg) = withContext(Dispatchers.IO) { SaveBackup.restoreLatest(host, g.titleId) }
                    toast(ctx, msg)
                    if (ok && infoGame?.key == g.key) refreshSaveInfo(g)
                }
            },
            onCancel = { saveRestoreAsk = null },
        )
    }
    // 快速设置面板画在最后：盖在锁屏 / 首启向导 / 启动遮罩 / 任意弹层之上（1.0.284）。
    if (quickOpen) {
        QuickSettings(
            index = quickIndex,
            onSlide = { item, v -> slideQuick(item, v) },
            st = QuickState(
                clock = clock,
                battery = battery,
                charging = charging,
                brightness = quickBright,
                volume = quickVolume,
                flight = quickFlight,
                bluetooth = quickBluetooth,
                wifi = quickWifi,
                perfHud = settings.perfHud && settings.rootEnhance && rootStatus == RootEnhance.Status.GRANTED,
                hudAlpha = settings.perfHudAlpha,
                hudItems = settings.perfHudItems,
                hudLayout = settings.perfHudLayout,
                perfMode = quickPerfMode,
                fanMode = quickFanMode,
                wifiDetail = quickWifiDetail,
                bleDetail = quickBleDetail,
            ),
            onPick = { activateQuick(it) },
            onClose = { quickOpen = false; quickHudSub = false; quickPerfSub = false; quickWifiSub = false; quickBleSub = false },
            hudSubOpen = quickHudSub,
            hudSubIndex = quickHudIndex,
            onHudSubPick = { quickHudIndex = it },
            onHudSubClose = { quickHudSub = false },
            onHudAlpha = { setHudAlpha(it) },
            onHudPerf = { want -> setPerfHud(want) },
            onHudItem = { id, wantOn ->
                val cur = HudConfig.effectiveMask(settings.perfHudItems)
                if (HudConfig.hasItem(cur, id) != wantOn) toggleHudItem(id)
            },
            onHudLayout = { setHudLayout(it) },
            perfSubOpen = quickPerfSub,
            perfSubIndex = quickPerfIndex,
            onPerfSubPick = { quickPerfIndex = it },
            onPerfSubClose = { quickPerfSub = false },
            onPerfMode = { setPerfMode(it) },
            onFanMode = { setFanMode(it) },
            wifiSubOpen = quickWifiSub,
            wifiSubIndex = quickWifiIndex,
            onWifiSubPick = { quickWifiIndex = it },
            onWifiSubClose = { quickWifiSub = false },
            onWifiToggle = { want -> toggleQuick(QuickItems.WIFI, want) },
            onOpenWifiSettings = { openSystemQuick(QuickItems.WIFI) },
            onWifiRefresh = { scope.launch { syncWifiDetail() } },
            bleSubOpen = quickBleSub,
            bleSubIndex = quickBleIndex,
            onBleSubPick = { quickBleIndex = it },
            onBleSubClose = { quickBleSub = false },
            onBleToggle = { want -> toggleQuick(QuickItems.BLUETOOTH, want) },
            onOpenBleSettings = {
                if (quickBleDetail.permissionOk) openSystemQuick(QuickItems.BLUETOOTH)
                else openAppPermissionSettings()
            },
        )
    }

}

@Composable
private fun GameMenu(
    g: GameEntry,
    index: Int,
    settings: Settings,
    kindText: String,
    sortLabel: String,
    onPick: (Int) -> Unit,
) {
    val c = LocalDroidHand.current
    val manual = settings.hostOverride[g.key]
    val manualHost = Host.ofOrNull(manual)
    val autoHost = Host.guess(g.titleId) ?: Host.BANANA
    val gameStats = settings.statsFor(g)
    val played = gameStats.first
    val gameArgSet = settings.gameArgs.containsKey(g.key)
    val hostArgSet = settings.hostArgs[settings.hostOf(g).id].orEmpty().isNotBlank()
    val argsHint = when {
        gameArgSet -> "自定义"
        hostArgSet -> "宿主默认"
        else -> "未设置"
    }
    val entries = listOf(
        "游戏详情（本体 / 更新 / 追加内容）" to null,
        "设置封面" to null,
        "指定宿主" to if (manualHost == null) "自动（${autoHost.short}）" else "${manualHost.short}（手动）",
        "启动参数" to argsHint,
        "在宿主里打开（添加/准备）" to null,
        kindText to null,
        "排序方式：$sortLabel" to null,
        "关闭" to null,
    )
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches().padding(120.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(900.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(c.bg)
                .border(1.dp, c.divider, RoundedCornerShape(22.dp))
                .padding(32.dp)
        ) {
            Text(g.name, color = c.text, fontSize = 30.sp, fontWeight = FontWeight.Medium)
            Text(if (g.exportOnly) "宿主库（本机没有游戏文件）" else g.path, color = c.sub, fontSize = 19.sp)
            val facts = listOfNotNull(
                settings.hostOf(g).label,
                g.titleId?.let { "ID $it" },
                g.version?.let { "v$it" },
                g.altName?.takeIf { it != g.name },
                if (played > 0) "已玩 " + playTime(played) else null,
                gameStats.second?.let { "上次 " + lastSeen(it) },
            ).joinToString(" · ")
            if (facts.isNotEmpty()) Text(facts, color = c.sub, fontSize = 19.sp)
            Spacer(Modifier.height(20.dp))
            entries.forEachIndexed { i, pair ->
                MenuRow(pair.first, pair.second, i == index) { onPick(i) }
            }
        }
    }
}

/** The shorter 选项 sheet shown for an installed Android app. */
@Composable
private fun AppOptionsMenu(
    app: AppInfo,
    index: Int,
    kindText: String,
    sortLabel: String,
    hasCover: Boolean,
    onPick: (Int) -> Unit,
) {
    val c = LocalDroidHand.current
    val borderline = listOf("打开这个软件", "更换封面") +
        (if (hasCover) listOf("恢复应用图标") else emptyList()) +
        listOf("排序方式：$sortLabel", kindText, "关闭")
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches().padding(120.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(760.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(c.bg)
                .border(1.dp, c.divider, RoundedCornerShape(22.dp))
                .padding(32.dp)
        ) {
            Text(app.label, color = c.text, fontSize = 30.sp, fontWeight = FontWeight.Medium)
            Text(if (app.isSteam) "由 DroidDeck 提供 · id ${app.steamId}" else app.pkg, color = c.sub, fontSize = 19.sp)
            Text(
                when {
                    app.isSteam -> "Steam 游戏"
                    app.isGame -> "安卓游戏"
                    else -> "安卓软件"
                },
                color = c.sub, fontSize = 19.sp,
            )
            Spacer(Modifier.height(20.dp))
            borderline.forEachIndexed { i, label ->
                MenuRow(label, null, i == index) { onPick(i) }
            }
        }
    }
}

/** 资料库网格上下移动：GAMES 页有「本地游戏 / Moonlight 串流」全行分区标题，按视觉行计算邻项。 */
private fun libVerticalNeighbor(list: List<LibItem>, tab: LibTab, cur: Int, delta: Int): Int {
    if (list.isEmpty()) return 0
    if (tab != LibTab.GAMES) return (cur + delta * LIB_COLS).coerceIn(0, list.lastIndex)
    val firstMoon = list.indexOfFirst { it is LibItem.App && it.a.isMoonlight }
    val localCount = if (firstMoon < 0) list.size else firstMoon
    val rows = ArrayList<IntRange>()
    var i = 0
    while (i < localCount) {
        rows.add(i until minOf(i + LIB_COLS, localCount))
        i += LIB_COLS
    }
    if (localCount < list.size) {
        i = localCount
        while (i < list.size) {
            rows.add(i until minOf(i + LIB_COLS, list.size))
            i += LIB_COLS
        }
    }
    val curRow = rows.indexOfFirst { cur in it }
    if (curRow < 0) return cur.coerceIn(0, list.lastIndex)
    val col = cur - rows[curRow].first
    val targetRow = (curRow + delta).coerceIn(0, rows.lastIndex)
    if (targetRow == curRow) return cur
    val r = rows[targetRow]
    return (r.first + col).coerceAtMost(r.last)
}

/** "2 小时 13 分" / "18 分" / "不到 1 分". */
internal fun playTime(ms: Long): String {
    val minutes = ms / 60000
    return when {
        minutes < 1 -> "不到 1 分"
        minutes < 60 -> "$minutes 分"
        minutes % 60 == 0L -> "${minutes / 60} 小时"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分"
    }
}

/** "今天 20:13" / "昨天" / "11-28". */
internal fun lastSeen(at: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val nowDate = java.time.Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).toLocalDate()
    val atDate = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val days = java.time.temporal.ChronoUnit.DAYS.between(atDate, nowDate)
    val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    return when {
        days == 0L -> "今天 " + clock.format(Date(at))
        days == 1L -> "昨天"
        else -> SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(at))
    }
}

/** One short buzz, for the controller page's test button. */
private fun buzz(ctx: Context) {
    val vib = if (android.os.Build.VERSION.SDK_INT >= 31) {
        ctx.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        ctx.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
    } ?: return
    if (!vib.hasVibrator()) return
    // 权限被拒/系统不允许时一律忽略：这里只是反馈，绝不该把界面搞崩。
    try {
        vib.vibrate(android.os.VibrationEffect.createOneShot(60, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
    } catch (e: SecurityException) {
    } catch (e: Exception) {
    }
}

private fun toast(ctx: Context, msg: String) {
    // 统一走自适应胶囊轻提示；没有悬浮窗权限时内部退回系统 Toast。
    CapsuleNotify.show(ctx, msg)
}

private fun openHomeSettingsPage(ctx: Context) {
    // Ask the system to pick a default home app; on builds without that page, fall back to
    // Settings, where "Default apps / Home app" can be reached by hand.
    try {
        ctx.startActivity(Intent(android.provider.Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        try {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e2: Exception) {
            toast(ctx, "系统没有这个设置页")
        }
    }
}

private fun openAllFilesPage(ctx: Context) {
    if (Environment.isExternalStorageManager()) {
        toast(ctx, "已经有「所有文件访问」权限了")
        return
    }
    val pkg = Uri.parse("package:" + ctx.packageName)
    try {
        ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg))
    } catch (e: Exception) {
        try {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        } catch (e2: Exception) {
            toast(ctx, "系统没有这个设置页")
        }
    }
}

/** `primary:Roms/Games` → `/storage/emulated/0/Roms/Games`, the form the host apps take. */
private fun treeUriToPath(uri: Uri): String? = try {
    val docId = DocumentsContract.getTreeDocumentId(uri)
    val parts = docId.split(":", limit = 2)
    val vol = parts[0]
    val rel = if (parts.size > 1) parts[1] else ""
    val base = if (vol.equals("primary", true)) "/storage/emulated/0" else "/storage/$vol"
    if (rel.isBlank()) base else base + "/" + rel.trimStart('/')
} catch (e: Exception) {
    null
}


/** Moonlight 主机管理页右侧操作列表（放到顶层，避免 AppRoot 字节码继续膨胀）。 */
private fun buildMoonlightActions(
    host: MoonlightList.Host?,
    installed: Boolean,
    homeHidden: Boolean,
    remoteUrl: String,
    remoteToken: String,
): List<MoonlightAction> {
    val list = ArrayList<MoonlightAction>()
    if (host != null) {
        if (host.online) list.add(MoonlightAction("open_lib", "打开 Moonlight 应用列表"))
        if (host.waking) {
            list.add(MoonlightAction("rewake", "重发唤醒包"))
            list.add(MoonlightAction("cancel_wake", "取消唤醒"))
        } else if (!host.online) {
            val canWake = host.mac != null
            list.add(MoonlightAction("wake", "唤醒主机", if (canWake) null else "未记录 MAC", enabled = canWake))
        }
        list.add(
            MoonlightAction(
                "refresh", "刷新串流信息",
                if (host.desktopAppId != null) "Desktop 已识别" else "解析 Desktop AppId",
            )
        )
    }
    if (installed) list.add(MoonlightAction("open_app", "打开 Moonlight（配对 / 管理主机）", "改地址 / 取消配对"))
    if (host != null) {
        list.add(
            MoonlightAction(
                "toggle_home_host",
                if (homeHidden) "在主页显示这台主机" else "在主页隐藏这台主机",
                if (homeHidden) "当前：隐藏" else "当前：显示",
            )
        )
    }
    list.add(
        MoonlightAction(
            "wake_url", "远程唤醒地址",
            remoteUrl.ifBlank { "未设置" },
        )
    )
    list.add(
        MoonlightAction(
            "wake_token", "远程唤醒密钥",
            if (remoteToken.isBlank()) "未设置" else "已设置",
        )
    )
    list.add(
        MoonlightAction(
            "test_wake", "测试远程唤醒",
            if (remoteUrl.isBlank()) "需先填地址" else "向配置地址发送",
            enabled = remoteUrl.isNotBlank(),
        )
    )
    return list
}

/** 串流启动成功：记最近游玩 / 游玩时长起点 / 正在游玩状态。 */
private fun recordMoonlightLaunch(a: AppInfo) {
    Store.markPlayedKey(a.key)
    Store.noteLaunch(a.key)
    a.moonlightPkg?.let { p ->
        Store.markRunning(a.key, listOf(p))
        Liveness.launched()
    }
}

/** 把树屋白天/夜晚封面资源落到缓存文件，供 LaunchCover / LaunchOverlay 当普通图片路径加载。 */
private fun streamCoverFile(ctx: Context, online: Boolean): String? {
    val name = if (online) "stream_cover_treehouse_day.png" else "stream_cover_treehouse_night.png"
    val resId = if (online) R.drawable.stream_cover_treehouse_day else R.drawable.stream_cover_treehouse_night
    val f = File(ctx.cacheDir, name)
    if (f.isFile && f.length() > 0L) return f.absolutePath
    return try {
        ctx.resources.openRawResource(resId).use { input ->
            f.outputStream().use { output -> input.copyTo(output) }
        }
        f.absolutePath
    } catch (_: Exception) {
        null
    }
}

/** 确保拿到主机的 Desktop AppId：没有缓存时先直连同步 /applist 再刷新主机列表。 */
private suspend fun resolveDesktopApp(ctx: Context, host: MoonlightList.Host): Pair<MoonlightList.Host, Int?> {
    var h = MoonlightList.findHost(host.uuid) ?: host
    var appId = h.desktopAppId
    if (appId == null) {
        val synced = withContext(Dispatchers.IO) { MoonlightList.syncAppList(ctx, h.uuid) }
        if (synced) withContext(Dispatchers.IO) { MoonlightList.refresh(ctx, preferHostUuid = h.uuid) }
        h = MoonlightList.findHost(host.uuid) ?: h
        appId = h.desktopAppId
    }
    return h to appId
}

/** 主页磁贴列表：本地游戏按最近游玩排序，手动钉在主页的应用/串流游戏排在后面并按最近游玩排。 */
private fun computeHomeTiles(
    games: List<GameEntry>,
    apps: List<AppInfo>,
    settings: Settings,
    hosts: List<MoonlightList.Host>,
): List<HomeTile> {
    val renamedApps = apps.map { a ->
        settings.gameNames[a.key]?.takeIf { it.isNotBlank() }?.let { a.copy(label = it) } ?: a
    }
    val byKey = renamedApps.associateBy { it.key }
    val orderIndex = settings.homeOrder.withIndex().associate { it.value to it.index }
    val gameTiles = games.filter { it.key !in settings.homeHidden && it.key !in settings.libHidden }
        .sortedWith(
            compareBy<GameEntry> { orderIndex[it.key] ?: (Int.MAX_VALUE) }
                .thenByDescending { if (orderIndex[it.key] == null) (settings.statsFor(it).second ?: Long.MIN_VALUE) else 0L }
        )
        .map { HomeTile.Game(it) }
    // 串流游戏默认只进资料库；主页只显示用户手动「加入主页 / 置顶」的项。
    val pinned = settings.homePins
        .filter { it !in settings.libHidden && it !in settings.homeHidden }
        .mapNotNull { byKey[it] }
        // 手动钉在主页的串流/安卓应用也跟本地游戏同口径：按最近游玩时间排，
        // 时间相同的保持原来的钉选顺序（sortedByDescending 是稳定排序）。
        .sortedByDescending { settings.lastPlayed[it.key] ?: 0L }
        .map { HomeTile.App(it) }
    // 一台 Moonlight 主机一块串流设备磁贴：排在本地游戏后面；主机管理里可隐藏这台主机。
    val streamTiles = hosts
        .filter { it.key !in settings.homeHidden }
        .map { HomeTile.Stream(it) }
    return gameTiles + streamTiles + pinned
}

/** 游玩统计列表：本地游戏 + 记录过游玩时长的应用/串流游戏。 */
private fun computePlayStats(games: List<GameEntry>, apps: List<AppInfo>, settings: Settings): List<PlayStat> {
    val out = ArrayList<PlayStat>()
    for (g in games) {
        val (ms, last) = settings.statsFor(g)
        if (ms > 0L || last != null) out.add(PlayStat(g.name, ms, last))
    }
    for (a in apps) {
        val ms = settings.playtime[a.key] ?: 0L
        val last = settings.lastPlayed[a.key]
        if (ms > 0L || last != null) {
            val name = settings.gameNames[a.key]?.takeIf { it.isNotBlank() } ?: a.label
            out.add(PlayStat(name, ms, last))
        }
    }
    return out.sortedWith(compareByDescending<PlayStat> { it.playedMs }.thenByDescending { it.lastMs ?: 0L })
}
