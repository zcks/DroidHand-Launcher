package app.droidhand.launcher.ui

import android.net.Uri
import android.os.Environment
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.DetailPart
import app.droidhand.launcher.data.DeviceDiag
import app.droidhand.launcher.data.Gallery
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameShop
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.LibTab
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.StorageReport
import app.droidhand.launcher.data.Updater
import kotlinx.coroutines.Job
import java.io.File

/**
 * AppRoot 的按域状态容器。
 *
 * 这里只搬运状态声明（由 AppRoot 用同名局部委托绑定，行为与原先散落的
 * `remember { mutableStateOf(...) }` 完全一致），不包含业务逻辑；后续 controller
 * 拆分和弹层状态收敛（sealed OverlayState）都以这些 holder 为落点。
 */

/** 主页焦点、状态栏与按键测试页。 */
internal class HomeUiState {
    val zone = mutableStateOf(Zone.TILES)
    val tileIndex = mutableStateOf(0)
    val barIndex = mutableStateOf(0)
    /** 当前选中的主页卡片 key（重排时光标跟同一款游戏走）。 */
    val selectedHomeKey = mutableStateOf<String?>(null)
    /** 新游戏提示（扫描后发现比上次多出的游戏名）。 */
    val newGamesToast = mutableStateOf<List<String>>(emptyList())
    /** 记住上次扫描到的游戏 key，用于发现新游戏（冷启动第一次不提示）。 */
    val knownGameKeys = mutableStateOf<Set<String>?>(null)
    /** 手柄按键测试页：当前按住的键码 → true；lastPadKey 是最近按下的那个（显示用）。 */
    val padPressed = mutableStateMapOf<Int, Boolean>()
    val lastPadKey = mutableStateOf<Int?>(null)
    val clock = mutableStateOf(nowClock())
    val battery = mutableStateOf(100)
    val charging = mutableStateOf(false)
    /** 设备是否带电池；false（无电池的盒子/电视）时主页右上角整组电池信息隐藏。 */
    val batteryPresent = mutableStateOf(true)
    /** 主页磁贴行滚动位置（返回主页时原位恢复，不重排到最左）。 */
    val scrollIndex = mutableStateOf(0)
    val scrollOffset = mutableStateOf(0)
}

/** 扫描结果与资料库 / 详情页 / 列表菜单。 */
internal class LibraryUiState(initialAllFiles: Boolean) {
    val games = mutableStateOf<List<GameEntry>>(emptyList())
    val loading = mutableStateOf(true)
    val allFiles = mutableStateOf(initialAllFiles)
    val apps = mutableStateOf<List<AppInfo>>(emptyList())
    val libIndex = mutableStateOf(0)
    /** 资料库当前栏（我的游戏 / 安卓软件）。 */
    val libTab = mutableStateOf(LibTab.GAMES)
    val libLetter = mutableStateOf<String?>(null)
    /** 资料库搜索词：非空时在当前标签页内按名称/包名/key 过滤。 */
    val libSearch = mutableStateOf("")
    /** 资料库多选模式：选中的项目 key 集合；长按卡片或 MENU 进入。 */
    val libSelect = mutableStateOf(false)
    val libSel = mutableStateOf(emptySet<String>())
    val detailGame = mutableStateOf<GameEntry?>(null)
    val detailParts = mutableStateOf<List<DetailPart>>(emptyList())
    val detailScanning = mutableStateOf(false)
    val detailIndex = mutableStateOf(0)
    /** 从 软件信息 打开详情页时 B 回到软件信息（保留当时的分类/条目焦点）。 */
    val detailBackToInfo = mutableStateOf<OverlayState.InfoGame?>(null)
    /** 资料库 → + 主页管理页。 */
    val pinItem = mutableStateOf<LibItem?>(null)
    val pinIndex = mutableStateOf(0)
    /** 主页管理页 B 返回的页面（资料库或主页）。 */
    val pinBackPage = mutableStateOf(Page.LIBRARY)
    /** 资料库网格滚动位置（进入详情页返回时原位恢复）。 */
    val scrollIndex = mutableStateOf(0)
    val scrollOffset = mutableStateOf(0)
}

/** 相册页：列表、排序筛选与光标（弹层/预览/选择头像模式已并入 OverlayState）。 */
data class AlbumFolder(
    val key: String,
    val name: String,
    val path: String,
    val external: Boolean,
    val count: Int,
    val hidden: Boolean,
)

internal class AlbumUiState {
    val albumShots = mutableStateOf<List<Gallery.Shot>>(emptyList())
    /** 原始列表：排序/筛选只重排 albumShots，删除时两边一起摘。 */
    val albumRaw = mutableStateOf<List<Gallery.Shot>>(emptyList())
    val albumSortNewest = mutableStateOf(true)
    /** 0 全部 / 1 图片 / 2 视频。 */
    val albumFilter = mutableStateOf(0)
    /** 0 全部存储 / 1 内部存储 / 2 外接存储（SD 卡 / U 盘）。 */
    val albumStorage = mutableStateOf(0)
    val albumIndex = mutableStateOf(0)
    val albumLoading = mutableStateOf(false)
    /** 相册多选模式：−（SELECT / MENU）或页眉「多选」进入。 */
    val albumSelect = mutableStateOf(false)
    /** 多选选中的媒体 URI 字符串集合。 */
    val albumSel = mutableStateOf(emptySet<String>())
    /** 系统删除确认的目标 URI 集合：确认期间媒体列表变化也按 URI 移除，不按可能已错位的索引。 */
    val albumPendingDeleteUris = mutableStateOf(emptySet<Uri>())
    /** 相册媒体读取权限状态：0 未授权 / 1 仅部分照片 / 2 完整。 */
    val albumPermission = mutableStateOf(Gallery.PERM_FULL)
    /** 当前筛选/存储/选头像模式下的文件夹列表（含隐藏标记），供文件夹管理面板使用。 */
    val albumFolders = mutableStateOf<List<AlbumFolder>>(emptyList())
    /** 左侧选项栏是否获得焦点（false = 网格）。 */
    val albumRailFocused = mutableStateOf(false)
    /** 左侧选项栏当前行（0..6）。 */
    val albumRailIndex = mutableStateOf(0)
    /** 内置视频播放器状态：当前会话 URI / 已准备 / 播放中 / 已结束 / 面板显示 / 进度 / 时长 / 宽高比。 */
    val videoUri = mutableStateOf<Uri?>(null)
    val videoPrepared = mutableStateOf(false)
    val videoPlaying = mutableStateOf(false)
    val videoEnded = mutableStateOf(false)
    val videoControlsVisible = mutableStateOf(true)
    val videoPositionMs = mutableStateOf(0L)
    val videoDurationMs = mutableStateOf(0L)
    val videoAspect = mutableStateOf(16f / 9f)
    /** 相册网格滚动位置（离开相册页再回来原位恢复）。 */
    val scrollIndex = mutableStateOf(0)
    val scrollOffset = mutableStateOf(0)
}

/** 设置页焦点。 */
internal class SettingsUiState {
    val setIndex = mutableStateOf(0)
    val setGroup = mutableStateOf(0)
    /** 设置焦点层级：0 = 左侧分组列表，1 = 右侧设置行。 */
    val setLevel = mutableStateOf(0)
    /** 右侧设置列表滚动位置（离开设置页再回来原位恢复，避免从顶部动画滚到选中行）。 */
    val scrollIndex = mutableStateOf(0)
    val scrollOffset = mutableStateOf(0)
    /** 从系统相册选壁纸时记住当前编辑的槽位（共用 / 浅色 / 深色）。 */
    val wallpaperTarget = mutableStateOf(0)
}

/** 主题中心页面焦点。 */
internal class ThemeUiState {
    /** 当前分类（0..9）。 */
    val section = mutableStateOf(0)
    /** 当前分类内的控件下标。 */
    val row = mutableStateOf(0)
    /** 焦点层级：0 = 页签，1 = 控件列表。 */
    val level = mutableStateOf(0)
    /** 左侧预览强制主题：-1 跟随实际 / 0 浅色 / 1 深色 / 2 纯黑。 */
    val previewTheme = mutableStateOf(-1)
    /** 锁屏页左侧预览：0 锁屏 / 1 启动遮罩。 */
    val lockStage = mutableStateOf(0)
    /** 主题中心「高级选项」展开状态（默认关闭，收起细节调参项）。 */
    val showAdvanced = mutableStateOf(false)
}

/** 设备诊断页（掌机数据 + DroidHand 数据 + 自检 + 行为日志）。 */
internal class DiagUiState {
    /** 当前页签：0 掌机数据 / 1 DroidHand 数据 / 2 自检 / 3 行为日志。 */
    val tab = mutableStateOf(0)
    val loading = mutableStateOf(false)
    val uploading = mutableStateOf(false)
    val snapshot = mutableStateOf<DeviceDiag.Snapshot?>(null)
    /** 页面底部状态行：采集/上传结果。 */
    val status = mutableStateOf("")
}

/** 预置头像选择弹层的光标：0..11 = 预置网格，12 = 从相册选择，13 = 取消。 */
internal data class AvatarPick(val sel: Int)

/** 宿主与 Moonlight 主机管理页。 */
internal class HostUiState(initialHosts: List<Host>) {
    val hosts = mutableStateOf(initialHosts)
    /** Moonlight 主机管理页：0 = 左侧主机列表，1 = 右侧操作列表。 */
    val moonHostIndex = mutableStateOf(0)
    val moonFocus = mutableStateOf(0)
    val moonActionIndex = mutableStateOf(0)
    val hostHubIndex = mutableStateOf(0)
    val moonBackPage = mutableStateOf(Page.HOSTS)
    /** Moonlight 主机列表 / 宿主总览页滚动位置（离开再回来原位恢复）。 */
    val moonScrollIndex = mutableStateOf(0)
    val moonScrollOffset = mutableStateOf(0)
    val hubScroll = mutableStateOf(0)
}

/** 单局拦截确认框的目标：游戏 / App（含 DroidDeck、Moonlight 串流、其他模拟器）/ Moonlight 主机串流。 */
internal sealed interface SwitchTarget {
    val key: String
    val name: String
    val kindLabel: String

    data class Game(val entry: GameEntry) : SwitchTarget {
        override val key: String get() = entry.key
        override val name: String get() = entry.name
        override val kindLabel: String get() = entry.host.label
    }

    data class App(val app: AppInfo) : SwitchTarget {
        override val key: String get() = app.key
        override val name: String get() = app.label
        override val kindLabel: String
            get() = when {
                app.isSteam -> "DroidDeck 游戏"
                app.isMoonlight -> "Moonlight 串流"
                app.isGame -> "安卓游戏 / 模拟器"
                else -> "应用"
            }
    }

    data class Stream(val host: MoonlightList.Host) : SwitchTarget {
        override val key: String get() = host.key
        override val name: String get() = host.label
        override val kindLabel: String get() = "Moonlight 串流"
    }

    /** 安卓应用快捷方式（长按应用图标的打开项）：按应用 key 与单局归属判断。 */
    data class AppShortcut(
        val app: AppInfo,
        val shortcutId: String,
        val shortcutName: String,
    ) : SwitchTarget {
        override val key: String get() = app.key
        override val name: String get() = app.label
        override val kindLabel: String get() = "快捷方式 · $shortcutName"
    }
}

/**
 * 顶层「叶子弹层」（确认框 / 通知 / 关于）的收敛状态。
 *
 * 同一时刻只有一个叶子弹层占最上层，所以收进 sealed 接口：5 张清单不再逐个核对
 * 布尔量，而是核对每个变体在 dispatchKey 有独占分支、slot 出现在 modalUpNow /
 * BackHandler / overlaysGone。其余弹层（软件信息、更新、设置类等）后续按层并入。
 */
internal sealed interface OverlayState {
    /** 主页 → X：关闭正在运行软件的确认框。 */
    data class CloseConfirm(val index: Int = 1) : OverlayState
    /** 数据管理 → 清除数据（危险操作，默认聚焦取消）；under 是底下的 InfoApp，确认/取消后回去。 */
    data class ClearData(
        val index: Int = 0,
        val app: AppInfo? = null,
        val under: OverlayState? = null,
    ) : OverlayState
    /** 数据管理 → 卸载软件（默认聚焦取消）；under 是底下的 InfoApp。 */
    data class Uninstall(
        val index: Int = 0,
        val app: AppInfo? = null,
        val under: OverlayState? = null,
    ) : OverlayState
    /** 资料库批量卸载确认。 */
    /** 换游戏确认：正在玩的游戏名 → 要启动的那一个（游戏 / App / 串流）。 */
    data class SwitchAsk(val fromName: String, val target: SwitchTarget, val sel: Int = 0) : OverlayState
    /** 启动失败弹窗（标题 + 原因）。 */
    data class LaunchFail(val title: String, val reason: String) : OverlayState
    /** 存档还原确认（游戏 + 宿主）；under 是底下的 InfoGame。 */
    data class SaveRestore(
        val game: GameEntry,
        val host: Host,
        val under: OverlayState? = null,
    ) : OverlayState
    /** 诊断结果弹层（Root 能力自检）。 */
    data class Diag(val title: String, val text: String) : OverlayState
    /** 关于弹层。 */
    data object About : OverlayState
    /** 自定义呼出组合键录制弹层：target = quick（快速设置）/ steam（串流 Steam 菜单）。 */
    data class ComboCapture(
        val target: String,
        val keys: List<Int> = emptyList(),
        val pressed: List<Int> = emptyList(),
    ) : OverlayState
    /** 首启 3 步向导：step 0 欢迎 / 1 联网与隐私 / 2 准备就绪；sel 为当步焦点。 */
    data class Setup(val step: Int = 0, val sel: Int = 0) : OverlayState
    /** 使用说明书弹层（scroll 是窗口顶行）。 */
    data class Manual(val scroll: Int = 0) : OverlayState
    /** 游玩统计弹层（scroll 是窗口顶行）。 */
    data class Stats(val scroll: Int = 0) : OverlayState
    /** 存储与数据面板：打开时测一次占用，清理后重测。 */
    data class Storage(val sel: Int = 0, val report: StorageReport? = null) : OverlayState
    /** 电源菜单：level 0 是简短菜单，level 1 是展开项。 */
    data class Power(val level: Int = 0, val index: Int = 0) : OverlayState
    /** 当前用户弹层（改名 / 换头像 / 删除）；avatar 非空时其上叠着预置头像选择弹层。 */
    data class UserProfile(val sel: Int = 0, val avatar: AvatarPick? = null) : OverlayState
    /** 预置头像选择弹层（从设置直接打开，没有用户卡片垫底）。 */
    data class UserAvatar(val sel: Int = 0) : OverlayState
    /**
     * 自更新弹窗：清单 → 比 versionCode → 下载 → 校验 → 系统安装器。
     * kind: check / avail / dl / latest / fail / perm；
     * failStage 区分失败发生在「检查清单(check)」还是「下载/安装(dl)」。
     */
    data class Update(
        val kind: String = "check",
        val manifest: Updater.Manifest? = null,
        val pct: Int = 0,
        val err: String = "",
        val sel: Int = 0,
        val failStage: String = "check",
    ) : OverlayState
    /** 内置文件/目录选择器（替代系统 DocumentsUI，见 FilePickerOverlay.kt）。 */
    data class Pick(
        val mode: String,
        val dir: File,
        val entries: List<File> = emptyList(),
        val index: Int = 0,
        val error: String? = null,
    ) : OverlayState
    /**
     * 改名 / 文本输入弹层（文字输入交给系统输入法）。
     * field: args / user_rename / app_rename / lib_search / update_url / cover_base / store_url / ml_wake_url / ml_wake_token；
     * targetKey 仅 field == "args" 时是目标游戏 key。
     */
    data class Rename(
        val field: String,
        val draft: String,
        val targetKey: String? = null,
        val under: OverlayState? = null,
    ) : OverlayState
    /** 相册页「选择头像」模式（网格层：只列图片，确认后回主页）。 */
    data object AlbumPickAvatar : OverlayState
    /** 相册选择面板：page=0 排序/筛选/存储/列数/文件夹入口（10 行），page=1 文件夹管理。 */
    data class AlbumSelect(
        val sel: Int = 0,
        val pickAvatar: Boolean = false,
        val page: Int = 0,
        val folderIndex: Int = 0,
    ) : OverlayState
    /** 快速设置项目配置弹层（显示/隐藏 + 排序）。 */
    data class QuickLayout(val index: Int = 0) : OverlayState
    /** 主题壁纸选择弹层：slot = 共用 / 浅色 / 深色；index 为当前焦点条目。 */
    data class WallpaperPick(
        val index: Int = 0,
        val slot: Int = app.droidhand.launcher.data.Wallpaper.SLOT_SHARED,
    ) : OverlayState
    /** 主题自定义颜色选择弹层：field = 设置字段名；argb 当前颜色；sel 0..2 RGB / 3 恢复默认 / 4 应用。 */
    data class ColorPicker(
        val field: String,
        val argb: Int = 0,
        val sel: Int = 0,
    ) : OverlayState
    /** 快捷按键动作选择弹层（组合键用）：slot = combo1/combo2 等。 */
    data class ActionPicker(val slot: String, val index: Int = 0) : OverlayState
    /** 背键映射弹层：左侧选映射键（M1/M2 手势，keyIdx 对应 ShortcutSlots.backSlots），右侧选动作目标；pane 0=键 1=目标。 */
    data class KeyMap(
        val keyIdx: Int = 0,
        val pane: Int = 0,
        val actionIdx: Int = 0,
    ) : OverlayState
    /** 相册大图预览。 */
    data class AlbumViewing(val index: Int, val pickAvatar: Boolean = false) : OverlayState
    /** 相册选项菜单（分享 / 删除 / 取消）；viewing 非空时表示底下保持大图预览，batch 表示多选批量菜单。 */
    data class AlbumMenu(val index: Int = 0, val viewing: AlbumViewing? = null, val batch: Boolean = false) : OverlayState
    /** 软件信息弹层（游戏）：level 0 聚焦左侧分类，level 1 右侧条目。 */
    data class InfoGame(
        val game: GameEntry,
        val level: Int = 0,
        val menu: Int = 0,
        val row: Int = 0,
    ) : OverlayState
    /** 软件信息弹层（安卓软件 / Steam / Moonlight）。 */
    data class InfoApp(
        val app: AppInfo,
        val level: Int = 0,
        val menu: Int = 0,
        val row: Int = 0,
    ) : OverlayState
}

/** 当前最上层若是「软件信息(游戏)」或其子弹层（改名 / 存档还原），返回该 sheet 状态。 */
internal fun OverlayState?.infoGameSheet(): OverlayState.InfoGame? = when (this) {
    is OverlayState.InfoGame -> this
    is OverlayState.Rename -> under as? OverlayState.InfoGame
    is OverlayState.SaveRestore -> under as? OverlayState.InfoGame
    else -> null
}

/** 当前最上层若是「软件信息(应用)」或其子弹层（改名 / 清除数据 / 卸载），返回该 sheet 状态。 */
internal fun OverlayState?.infoAppSheet(): OverlayState.InfoApp? = when (this) {
    is OverlayState.InfoApp -> this
    is OverlayState.Rename -> under as? OverlayState.InfoApp
    is OverlayState.ClearData -> under as? OverlayState.InfoApp
    is OverlayState.Uninstall -> under as? OverlayState.InfoApp
    else -> null
}

/** 当前是否处于相册「选择头像」模式（网格层 / 排序面板 / 大图预览变体里都可能带此标记）。 */
internal fun OverlayState?.albumPickAvatarMode(): Boolean = when (this) {
    is OverlayState.AlbumPickAvatar -> true
    is OverlayState.AlbumSelect -> pickAvatar
    is OverlayState.AlbumViewing -> pickAvatar
    else -> false
}

/** 商店里一条游戏的下载进度/错误。 */
internal data class ShopDownload(
    val progress: Int = 0,
    val active: Boolean = false,
    val error: String? = null,
    /** 下载代次：取消后立刻重下时，旧协程不能用过期回调覆盖新任务状态。 */
    val id: Long = 0L,
)

/** 游戏商店页：清单、加载状态、筛选/光标与每条游戏的下载进度。 */
internal class StoreUiState {
    val catalog = mutableStateOf<GameShop.Catalog?>(null)
    val loading = mutableStateOf(false)
    val error = mutableStateOf<String?>(null)
    val index = mutableStateOf(0)
    /** 0 全部 / 1 可下载 / 2 已安装。 */
    val filter = mutableStateOf(0)
    val downloads = mutableStateMapOf<String, ShopDownload>()
    /** 商店网格滚动位置（离开商店页再回来原位恢复）。 */
    val scrollIndex = mutableStateOf(0)
    val scrollOffset = mutableStateOf(0)
}

/**
 * 顶层弹层 / 确认框 / 面板的状态。
 *
 * 已收敛的弹层走 [modal]（sealed [OverlayState]）；其余散落状态仍由
 * tools/check_overlays.py 逐项核对 5 张清单，后续逐步并入。
 */
internal class OverlayUiState(firstRunSeen: Boolean) {
    /** 当前顶层弹层；null = 没有。首次启动直接进 3 步首启向导。 */
    val modal = mutableStateOf<OverlayState?>(if (firstRunSeen) null else OverlayState.Setup())

    /** Real on-disk size of the sheet's app, read through root; null while counting. */
    val appSize = mutableStateOf<String?>(null)
    val infoBusy = mutableStateOf(false)
    /** 软件信息页的存档大小缓存 + 是否有备份（打开时异步测）。 */
    val saveSizeText = mutableStateOf<String?>(null)
    val saveHasBackup = mutableStateOf(false)

    // 自更新检查 / 下载协程句柄（弹层状态已并入 OverlayState.Update）。
    val updJob = mutableStateOf<Job?>(null)
}

/** 内置文件/目录选择器的待处理封面 key（选择器弹层状态已并入 OverlayState.Pick）。 */
internal class PickerUiState {
    val pendingCover = mutableStateOf<String?>(null)
}

/**
 * 供 Activity 层按键回调读取的最新快照（在组合层由 effect 同步）。
 * 按键处理跑在组合之外，局部函数直接捕获普通列表/设置会冻结在首次组合，
 * 因此统一经这些 State 中转。
 */
internal class RootLiveState(initialSettings: Settings) {
    val homeTiles = mutableStateOf<List<HomeTile>>(emptyList())
    val settings = mutableStateOf(initialSettings)
    val groups = mutableStateOf<List<SettingsGroup>>(emptyList())
    val rows = mutableStateOf<List<SettingRow>>(emptyList())
    val shownLib = mutableStateOf<List<LibItem>>(emptyList())
}

/** 启动遮罩与后台等待任务。 */
internal class LaunchUiState {
    /** 启动遮罩：从按 A 到宿主把画面接过去之前那段黑窗，由前端自己画「正在启动」。 */
    val launchOverlay = mutableStateOf<LaunchOverlayState?>(null)
    /** 还没把 intent 发出去的启动（遮罩最少显示那几百毫秒里）；null 表示已经在路上或没有。 */
    val launchJob = mutableStateOf<Job?>(null)
    /** 离线主机唤醒后等上线自动串流的轮询任务（HOME 回主页时取消）。 */
    val wakeWaitJob = mutableStateOf<Job?>(null)
}

/**
 * 解锁屏与自动熄屏状态。
 *
 * 解锁屏只在「熄屏后再亮屏」时弹出（参照掌机/NS 主机的睡眠锁），冷启动、从游戏回到主页都不锁。
 */
internal class LockUiState {
    val lockOpen = mutableStateOf(false)
    /** 这次锁屏是不是「熄屏后亮屏」唤出来的（未触发锁屏/解锁后会复位）。 */
    val lockByWake = mutableStateOf(false)
    /**
     * 解锁后先"消音"：第一个按下的键连它的松开一起吃掉，之后立刻恢复正常。
     * 用"等松手"而不是固定时长：手指按着 A 时的余波一定是"按下+松开"，
     * 整段吃掉最稳；同时给个 1.5s 上限，避免松开事件丢了以后一直没反应。
     */
    val unlockSilence = mutableStateOf(false)
    val unlockSilenceUntil = mutableStateOf(0L)
    /** 本次解锁是否需要消音：只有按键解锁（手指还按着）需要，触摸解锁不该吞下一个按键。 */
    val unlockSilenceOnFade = mutableStateOf(true)
    /** 触发解锁淡出的那个按键 keyCode（-1 = 触摸解锁或已松开）；淡出结束时仍 >=0 才真正进入消音。 */
    val unlockHoldCode = mutableStateOf(-1)
    val lockCount = mutableStateOf(0)
    val lockKey = mutableStateOf(-1)
    val lockFade = mutableStateOf(false)
}

/**
 * 进程共享的锁屏状态：HOME 任务与普通任务可能同时存活两个 MainActivity 实例，
 * 锁屏状态必须共享，否则一个实例解锁 / 亮屏时另一个实例的界面会不同步。
 */
internal val sharedLockUi = LockUiState()

/**
 * 顶层弹层是否占着按键（锁屏 / 叶子弹层 / 启动遮罩 / 资料库多选 / 相册多选 / 主页管理）。
 * AppRoot、AppKeyHandler 与 ShellController 共用同一口径，新增弹层时只需改这里。
 */
internal fun topOverlayUp(
    lockOpen: Boolean,
    modal: OverlayState?,
    launchOverlay: LaunchOverlayState?,
    libSelect: Boolean,
    albumSelect: Boolean,
    pinItem: LibItem?,
): Boolean = lockOpen || modal != null || launchOverlay != null ||
    libSelect || albumSelect || pinItem != null

/**
 * 弹层/页内模态全部退场、可把焦点还给根布局（含详情页与主页管理页）。
 * 与 [topOverlayUp] 同源；libSelect 是资料库页内多选态，不阻止根布局拿焦点。
 */
internal fun overlaysGoneNow(
    page: Page,
    lockOpen: Boolean,
    modal: OverlayState?,
    launchOverlay: LaunchOverlayState?,
    pinItem: LibItem?,
): Boolean = page != Page.DETAIL && !lockOpen && modal == null &&
    launchOverlay == null && pinItem == null
