package app.droidhand.launcher.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Environment
import android.provider.DocumentsContract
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
import app.droidhand.launcher.data.ScanLog
import app.droidhand.launcher.data.ScanStats
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameLauncher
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

    // 按域状态容器（ui/AppUiState.kt）。下面保留同名局部委托，页面与按键代码无需改动。
    val home = remember { HomeUiState() }
    val library = remember { LibraryUiState(Environment.isExternalStorageManager()) }
    val album = remember { AlbumUiState() }
    val settingsUi = remember { SettingsUiState() }
    val userUi = remember { UserUiState() }
    val hostUi = remember { HostUiState(Host.installed(ctx)) }
    val overlays = remember { OverlayUiState(settings.firstRunSeen) }
    val picker = remember { PickerUiState() }
    val launch = remember { LaunchUiState() }
    val lockUi = remember { LockUiState() }
    val albumCtrl = remember { AlbumController(ctx, scope, sfx, pageState, album, overlays) }
    val moonCtrl = remember { MoonlightController(ctx, scope, sfx, pageState, hostUi, overlays) }
    val userCtrl = remember { UserController(ctx, scope, sfx, albumCtrl, overlays) }
    val libCtrl = remember { LibraryController(ctx, scope, sfx, pageState, library, overlays) }
    val settingsCtrl = remember {
        SettingsController(ctx, scope, sfx, pageState, settingsUi, overlays, home, library, hostUi)
    }
    val launchCtrl = remember { LaunchController(ctx, scope, sfx, launch, library, overlays) }
    val pickerCtrl = remember { PickerController(ctx, scope, sfx, picker, overlays) }
    val infoCtrl = remember {
        InfoController(ctx, scope, sfx, library, overlays, picker, libCtrl, launchCtrl, pickerCtrl)
    }
    val catalogCtrl = remember {
        CatalogController(ctx, scope, sfx, pageState, library, home, hostUi, overlays)
    }
    val shellCtrl = remember {
        ShellController(
            ctx, scope, sfx, pageState, home, library, settingsUi, hostUi, overlays, picker, launch, lockUi,
            albumCtrl, moonCtrl, libCtrl, infoCtrl, launchCtrl, pickerCtrl,
        )
    }

    var games by library.games
    var loading by library.loading
    var allFiles by library.allFiles

    var zone by home.zone
    var tileIndex by home.tileIndex
    var barIndex by home.barIndex
    var libIndex by library.libIndex
    // Library page: which column is on screen, and the A-Z strip's current letter.
    var libTab by library.libTab
    var libLetter by library.libLetter
    /** 资料库搜索词：非空时在当前标签页内按名称/包名/key 过滤。 */
    var libSearch by library.libSearch
    /** 资料库多选模式：选中的项目 key 集合；长按卡片或 MENU 进入。 */
    var libSelect by library.libSelect
    var libSel by library.libSel
    /** 叶子弹层（确认框 / 通知 / 关于）：同一时刻只有一个，取代原先散落的布尔量。 */
    var modal by overlays.modal
    var setIndex by settingsUi.setIndex
    var setGroup by settingsUi.setGroup
    // Settings focus level: 0 = the group list on the left, 1 = the rows of that group on the right.
    var setLevel by settingsUi.setLevel
    // Moonlight 主机管理页：0 = 左侧主机列表，1 = 右侧操作列表。
    var moonHostIndex by hostUi.moonHostIndex
    var moonFocus by hostUi.moonFocus
    var moonActionIndex by hostUi.moonActionIndex
    var hostHubIndex by hostUi.hostHubIndex
    var moonBackPage by hostUi.moonBackPage

    /** 手柄按键测试页：当前按住的键码 → true；lastPadKey 是最近按下的那个（显示用）。 */
    val padPressed = home.padPressed
    var lastPadKey by home.lastPadKey

    var detailGame by library.detailGame
    var detailParts by library.detailParts
    var detailScanning by library.detailScanning
    var detailIndex by library.detailIndex
    /** When the detail page was opened from 软件信息, B comes back to the sheet, not the library. */
    var detailBackToInfo by library.detailBackToInfo

    var albumShots by album.albumShots
    /** 原始列表：排序/筛选只重排 albumShots，删除时两边一起摘。 */
    var albumRaw by album.albumRaw
    var albumSortNewest by album.albumSortNewest
    /** 0 全部 / 1 图片 / 2 视频。 */
    var albumFilter by album.albumFilter
    /** 0 全部存储 / 1 内部存储 / 2 外接存储（SD 卡 / U 盘）。 */
    var albumStorage by album.albumStorage
    var albumIndex by album.albumIndex
    var albumLoading by album.albumLoading

    var apps by library.apps

    // 资料库 → +：主页管理页。第 0 行添加 / 移除主页软件
    // on the home row; the other rows are placeholders for now.
    var pinItem by library.pinItem
    var pinIndex by library.pinIndex

    var pendingCover by picker.pendingCover
    // chooseAvatar 定义在 openPick 之前，用一个前向引用转一手。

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
    /** 1.0.289：新游戏提示（扫描后发现比上次多出的游戏名）。 */
    var newGamesToast by home.newGamesToast
    /** 1.0.289：记住上次扫描到的游戏 key，用于发现新游戏（冷启动第一次不提示）。 */
    var knownGameKeys by home.knownGameKeys
    /** 1.0.289：当前选中的主页卡片 key（重排时光标跟同一款游戏走）。 */
    var selectedHomeKey by home.selectedHomeKey
    /** 1.0.289：软件信息页的存档大小缓存 + 是否有备份（打开时异步测）。 */
    var saveSizeText by overlays.saveSizeText
    var saveHasBackup by overlays.saveHasBackup

    /** 启动遮罩：从按 A 到宿主把画面接过去之前那段黑窗，由前端自己画「正在启动」。 */
    var launchOverlay by launch.launchOverlay
    /** 还没把 intent 发出去的启动（遮罩最少显示那几百毫秒里）；null 表示已经在路上或没有。 */
    var launchJob by launch.launchJob
    /** 离线主机唤醒后等上线自动串流的轮询任务（HOME 回主页时取消）。 */
    var wakeWaitJob by launch.wakeWaitJob
    // 启动遮罩生命周期：ON_PAUSE 取消未发出的启动，ON_STOP 清遮罩，15 秒兜底撤掉。
    LaunchLifecycleEffects(launch, launchCtrl)


    // 解锁屏：只在「熄屏后再亮屏」时弹出（参照掌机/NS 主机的睡眠锁），冷启动、从游戏回到主页都不锁。
    // 按同一按键连续 N 次（N 可在 设置 → 显示与主题 → 解锁次数 调，默认 3）或点击空白处 N 次淡出解锁；
    // 熄屏走锁屏右下角「休眠」或电源菜单，B 不是熄屏键。
    var lockOpen by lockUi.lockOpen
    /** 这次锁屏是不是「熄屏后亮屏」唤出来的（未触发锁屏/解锁后会复位）。 */
    var lockByWake by lockUi.lockByWake
    /** 解锁后先"消音"：第一个按下的键连它的松开一起吃掉，之后立刻恢复正常。
     *  用"等松手"而不是固定时长：手指按着 A 时的余波一定是"按下+松开"，
     *  整段吃掉最稳；同时给个 1.5s 上限，避免松开事件丢了以后一直没反应。 */
    var unlockSilence by lockUi.unlockSilence
    var unlockSilenceUntil by lockUi.unlockSilenceUntil
    /** 本次解锁是否需要消音：只有按键解锁（手指还按着）需要，触摸解锁不该吞下一个按键。 */
    var unlockSilenceOnFade by lockUi.unlockSilenceOnFade
    var lockCount by lockUi.lockCount
    var lockKey by lockUi.lockKey
    var lockFade by lockUi.lockFade
    /** 空闲时钟屏保是否显示中；任意键/触摸唤醒。 */
    var idleSaverOpen by lockUi.idleSaverOpen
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
    userCtrl.hideIme = { hideIme() }
    shellCtrl.hideIme = { hideIme() }
    // 亮屏锁屏 + 解锁淡出计时。
    LockEffects(settings, overlays, lockUi)
    // 主页 → +：软件信息弹层（状态在 OverlayState.InfoGame / InfoApp）。
    /** Real on-disk size of the sheet's app, read through root; null while counting. */
    var appSize by overlays.appSize
    var infoBusy by overlays.infoBusy

    // dock → 商店只走自更新：清单 → 比 versionCode → 下载 → 校验 → 系统安装器（弹窗状态在 OverlayState.Update）。
    /** 更新说明正文的滚动位置：版本说明可能很长，用 ▲▼ 滚动查看。 */
    val updScrollState = rememberScrollState()
    /** 关于弹层正文滚动：长说明可上下滚动查看。 */
    val aboutScrollState = rememberScrollState()
    /** 冷启动自动选人只弹一次。 */
    var bootUserAsked by userUi.bootUserAsked

    var clock by home.clock
    var battery by home.battery
    var charging by home.charging
    /** 设备是否带电池；false（无电池的盒子/电视）时主页右上角整组电池信息隐藏。 */
    var batteryPresent by home.batteryPresent

    /** Where a scan parks the icons it reads out of the dumps (`Nup.Info.icon`). */
    val iconDir = catalogCtrl.iconDir

    var hosts by hostUi.hosts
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
    CursorClampEffects(settingsUi, setGroup, rows, library, shownLib, hostUi, mlHosts, hosts)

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

    // 后台数据循环（应用列表 / 时钟 / 电量 / Moonlight 探测 / DroidDeck 目录指纹）。
    BackgroundDataEffects(ctx, scope, library, home, hostUi)

    // 目录扫描 / 回前台重扫 / 网络恢复补封面 / 前台目录签名轮询。
    ScanEffects(ctx, scope, settings, catalogCtrl, library, hostUi)

    // 供 Activity 层按键回调读取的最新快照（组合外回调不能直接捕获普通局部变量）。
    val live = remember { RootLiveState(settings) }
    val homeTilesLive = live.homeTiles
    val settingsLive = live.settings
    val groupsLive = live.groups
    val rowsLive = live.rows
    val shownLibLive = live.shownLib
    LiveSnapshotEffects(
        live = live,
        home = home,
        homeTiles = homeTiles,
        settings = settings,
        hosts = hosts,
        setGroup = setGroup,
        shownLib = shownLib,
        apps = apps,
        games = games,
        allFiles = allFiles,
        rootStatus = rootStatus,
        extraHosts = extraHosts,
        versionLabel = versionLabel,
    )

    // 相册系统删除回执 + MediaStore 变化监听。
    AlbumSystemEffects(ctx, page, scope, album, albumCtrl)

    fun openGallery() {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            toast(ctx, "没有可用的相册应用")
        }
    }

    // 顶层弹层是否打开。与 handleKey 同一处判定，避免各处各写一遍漏掉新弹层。
    val modalUpNow = lockOpen || modal != null ||
        launchOverlay != null || idleSaverOpen || libSelect ||
        pinItem != null

    // SettingsController 的组合期回调（每次重组刷新，不捕获过期快照）。
    settingsCtrl.openPick = { m -> pickerCtrl.open(m) }
    settingsCtrl.rescan = { catalogCtrl.rescan() }
    settingsCtrl.goHome = { shellCtrl.goHomeFromAnywhere() }
    settingsCtrl.openApps = { catalogCtrl.openApps() }
    settingsCtrl.effectiveRoots = { catalogCtrl.effectiveRoots() }
    settingsCtrl.settingGroups = { groups }
    settingsCtrl.currentRows = { rows }
    settingsCtrl.versionLabelText = { versionLabel }
    settingsCtrl.hideIme = { hideIme() }
    settingsCtrl.scrapeIntro = { g, force -> infoCtrl.scrapeIntro(g, force) }
    infoCtrl.homeTilesProvider = { homeTiles }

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

    // ── 按键归属：全 app 唯一的判定点 ─────────────────────────────────────
    // 只有这里的规则决定"这个键归谁"，界面/弹层不再各自负责吞键，所以新增页面
    // 或弹层天然继承下面的两条保证，不需要（也无法）忘记写：
    //   1) 归 app 的键，抬起一律吞掉 —— Compose 的 clickable 会把确认键
    //      (DPAD_CENTER/Enter) 的抬起当成一次点击，漏出去就会和弹层同时响应，
    //      这正是之前"弹层里按键穿透到背后页面"的成因。
    //   2) 弹层在顶层时，归 app 的键即使没有任何分支处理也不许往下落。
    // 不在名单里的键（字母、数字、音量、系统 BACK…）原样交给系统与输入法。
    homeShortPressRef.value = {
        shellCtrl.goHomeFromAnywhere()
    }

    // 全局快速设置面板里点「全部设置」：跳到设置页（面板先关）；冷启动时面板先把请求记在
    // KeyRouter.pendingOpenSettings，前端组合起来后在这里消费。
    KeyRouter.openSettings = {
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

    val keyHandler = remember {
        AppKeyHandler(
            ctx, scope, sfx, pageState, home, library, album, settingsUi, userUi, hostUi, overlays, picker, launch, lockUi,
            live, updScrollState, aboutScrollState, imeVisible,
            albumCtrl, moonCtrl, userCtrl, libCtrl, settingsCtrl, launchCtrl, pickerCtrl, infoCtrl, catalogCtrl, shellCtrl,
        )
    }
    keyHandler.hideIme = { hideIme() }
    keyHandler.statsListSize = statsList.size
    handleKeyRef.value = keyHandler::handleKey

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
    val overlaysGone = page != Page.DETAIL && !lockOpen &&
        modal == null && !idleSaverOpen &&
        launchOverlay == null &&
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
    val updCur = modal as? OverlayState.Update
    LaunchedEffect(updCur != null, updCur?.kind) {
        if (updCur != null) updScrollState.scrollTo(0)
    }

    // 冷启动时若配置了多个用户，解锁后自动弹一次选人（v1.0.267 恢复多用户）。
    // 只弹一次：回游戏/回桌面不重弹；锁屏/首启向导期间不弹，避免按键被弹层吃掉。
    LaunchedEffect(modal is OverlayState.Setup, lockOpen) {
        if (!bootUserAsked && modal !is OverlayState.Setup && !lockOpen) {
            bootUserAsked = true
            // 只在冷启动就绪的那一刻判断一次；会话中途新增用户不自动弹层。
            if (settings.users.size > 1) {
                modal = OverlayState.UserPick(settings.current)
            }
        }
    }

    // 空闲屏保与自动熄屏：每 2 秒看一次自上次输入过了多久（分钟级定时，2 秒精度足够）。
    // 任务只在启动器前台时运行（MainActivity 的 onResume/onPause 维护 UiIdle.foreground）。
    LaunchedEffect(settings.idleSaverMin, settings.sleepTimerMin, page, modalUpNow, lockOpen, modal is OverlayState.Setup) {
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
                page == Page.HOME && !modalUpNow && !lockOpen && modal !is OverlayState.Setup
            ) {
                idleSaverOpen = true
            }
        }
    }

    BackHandler(enabled = true) {
        if (lockOpen) {
            if (!lockFade) keyHandler.lockPress(android.view.KeyEvent.KEYCODE_BACK)
        } else if (modal is OverlayState.Setup) {
            settingsCtrl.finishSetup(false)
        } else if (idleSaverOpen) {
            idleSaverOpen = false
            UiIdle.poke()
        } else if (modal is OverlayState.Power && (modal as OverlayState.Power).level == 1) {
            modal = OverlayState.Power(level = 0, index = 1)
        } else if (modal is OverlayState.UserProfile && (modal as OverlayState.UserProfile).avatar != null) {
            // 头像选择叠在用户卡片上：先关头像网格，退回用户卡片。
            modal = (modal as OverlayState.UserProfile).copy(avatar = null)
        } else if (modal is OverlayState.Update) {
            // 自更新弹层：关窗同时取消还在跑的检查/下载。
            infoCtrl.closeUpdate()
        } else if (modal is OverlayState.Rename) {
            // 改名弹层：关窗同时收输入法，回到打开它的上层（软件信息 / 网格）。
            modal = (modal as OverlayState.Rename).under
            hideIme()
        } else if (modal is OverlayState.AlbumMenu) {
            modal = (modal as OverlayState.AlbumMenu).viewing
        } else if (modal is OverlayState.AlbumSelect) {
            modal = if ((modal as OverlayState.AlbumSelect).pickAvatar) OverlayState.AlbumPickAvatar else null
        } else if (modal is OverlayState.AlbumViewing) {
            modal = if ((modal as OverlayState.AlbumViewing).pickAvatar) OverlayState.AlbumPickAvatar else null
        } else if (modal is OverlayState.AlbumPickAvatar) {
            modal = null
            page = Page.HOME
        } else if (modal is OverlayState.ClearData) {
            modal = (modal as OverlayState.ClearData).under
        } else if (modal is OverlayState.Uninstall) {
            modal = (modal as OverlayState.Uninstall).under
        } else if (modal is OverlayState.SaveRestore) {
            modal = (modal as OverlayState.SaveRestore).under
        } else if (modal != null) {
            // 其余已收敛弹层（确认框 / 通知 / 关于 / 说明书 / 统计 / 存储 / 电源一级 / 用户弹层 / 软件信息）：B/BACK 直接关闭。
            modal = null
        } else if (launchOverlay != null) {
            launchCtrl.cancelPendingLaunch()
        } else if (page == Page.DETAIL) {
            val back = detailBackToInfo
            detailGame = null
            detailBackToInfo = null
            if (back != null) {
                modal = back
                page = Page.HOME
            } else {
                page = Page.LIBRARY
            }
        } else if (page == Page.LIBRARY && libSelect) {
            libCtrl.exitLibSelect()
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

    val renderHost = RenderHost(
        ctx, scope, sfx, settings, running, runAlive == true, mlHosts, rootStatus,
        pageState, home, library, album, settingsUi, userUi, hostUi, overlays, picker, launch, lockUi, live,
        albumCtrl, moonCtrl, userCtrl, libCtrl, settingsCtrl, launchCtrl, pickerCtrl, infoCtrl, catalogCtrl, shellCtrl,
        homeTiles, libColumns, libItems, shownLib, groups, rows, statsList, extraHosts, versionLabel,
        updScrollState, aboutScrollState,
    )
    renderHost.hideIme = { hideIme() }
    renderHost.lockPress = keyHandler::lockPress

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(fr)
            .focusable()
            // 键处理改由 KeyRouter（Activity 层全局转发）驱动，见 LaunchedEffect 注册
    ) {
        AppPageContent(renderHost)
        AppBoxOverlays(renderHost)
    }

    AppTopOverlays(renderHost)

}
