package app.droidhand.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** One person on this launcher: a name and a picture, the way the console's user page has them. */
data class User(
    val id: String,
    val name: String,
    val avatar: String? = null,
)

/**
 * 一个用户的全部私人数据。当前用户的数据放在 [Settings] 顶层字段里（所有现有代码零改动），
 * 其余用户的数据以快照形式存在 [Settings.profiles] 里；切换用户即交换。
 */
data class UserSave(
    val covers: Map<String, String> = emptyMap(),
    val hostOverride: Map<String, String> = emptyMap(),
    val gameArgs: Map<String, String> = emptyMap(),
    /** 宿主级启动参数（按用户保存；1.0.267 起随用户走，见 docs/待处理审查项.md §13）。 */
    val hostArgs: Map<String, String> = emptyMap(),
    val kindOverride: Map<String, String> = emptyMap(),
    val gameNames: Map<String, String> = emptyMap(),
    val descriptions: Map<String, String> = emptyMap(),
    val homePins: List<String> = emptyList(),
    val homeHidden: List<String> = emptyList(),
    /** 被批量「移出资料库」的项目 key（不删原文件，可在资料库恢复）。 */
    val libHidden: List<String> = emptyList(),
    val homeOrder: List<String> = emptyList(),
    val lastPlayed: Map<String, Long> = emptyMap(),
    val playtime: Map<String, Long> = emptyMap(),
)

/**
 * 「正在游玩」的一条记录（P4-1）：哪个游戏交出去了、宿主可能在哪些包里、什么时候交的。
 *
 * 和 [Settings.playtime] 的游戏时长统计是两件事：那条记录回到前端就结算并消费掉，
 * 这条只由存活检测（[Liveness]）或手动「清除后台」清掉——主页徽标靠它。
 */
data class Running(val key: String, val pkgs: List<String>, val at: Long)

data class Settings(
    val users: List<User> = listOf(User("u0", "玩家")),
    /** Index into [users]; the one whose row is on the home screen. */
    val current: Int = 0,
    val roots: List<String> = emptyList(),
    /** Also scan the default ROM folders of the emulators installed on the device. */
    val autoScanHosts: Boolean = true,
    /**
     * End the emulator's processes when the user comes back to HOME from a game.
     * 默认关：回前端只是去开别的应用，不等于不玩了；要不要回收内存由用户自己决定
     * （设置 →「回到前端时结束模拟器」）。开着它时「正在游玩」徽标只闪一下就消失。
     */
    val autoKillHost: Boolean = false,
    /** Also reap every other installed emulator/frontend, not just the one just used. */
    val autoKillAllHosts: Boolean = false,
    /** Treat apps started from "查找软件" the same way as emulators. */
    val autoKillApps: Boolean = false,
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
    /** Android apps the user added to the home row (加入主机), in the order they were added. */
    val homePins: List<String> = emptyList(),
    /** Games the user removed from the home row; every scanned game shows unless it is here. */
    val homeHidden: List<String> = emptyList(),
    /** 被批量「移出资料库」的项目 key（不删原文件，可在资料库恢复）。 */
    val libHidden: List<String> = emptyList(),
    /** 主页手动顺序：列在里面的 key 按列表顺序排在前面，其余仍按最近游玩排。 */
    val homeOrder: List<String> = emptyList(),
    /** 资料库排序：0 名称 / 1 最近游玩 / 2 游玩时长 / 3 宿主（全局偏好，不随用户切换）。 */
    val libSort: Int = 0,
    /** 用户填包名添加的自定义宿主，每项 "包名|家族id"（yuzu/native/ryujinx/skyline）。 */
    val customHosts: List<String> = emptyList(),
    /**
     * 「宿主接入」里为每个宿主选的前端清单目录（host id → 目录路径）。空 = 不读清单，
     * 一切照旧；选了就按 [FrontendExport] 读，给磁贴补「已准备」状态。
     */
    val exportDirs: Map<String, String> = emptyMap(),
    /** 不在当前用户的用户们的私人数据，keyed by User.id；当前用户的在顶层字段里。 */
    val profiles: Map<String, UserSave> = emptyMap(),
    val lastPlayed: Map<String, Long> = emptyMap(),
    /** Milliseconds actually spent in each game, added up across sessions. */
    val playtime: Map<String, Long> = emptyMap(),
    val dark: Boolean = false,
    /** 整体界面缩放（0.85..1.15），影响所有 dp 尺寸。 */
    val uiScale: Float = 1f,
    /** 字体缩放（0.85..1.15），只影响文字大小。 */
    val fontScale: Float = 1f,
    /** 全界面粗体：开 = 所有文字加粗（含原本 Medium 的标题/标签）。 */
    val bold: Boolean = false,
    /** 自定义壁纸的本地文件路径；null = 用主题背景（系统默认）。 */
    val wallpaper: String? = null,
    /** 壁纸铺法：cover = 居中裁切铺满；blur = 原图居中 + 两侧同图模糊。 */
    val wallpaperMode: String = "cover",
    /** 界面玻璃效果（dock 药丸、设置里的选中行）：开 = 液态玻璃，关 = 原来的实色。 */
    val glassOn: Boolean = true,
    /** 手柄测试页样式：false = 经典（SFC 配色），true = 线稿。 */
    val padLineArt: Boolean = false,
    /** 首次启动的开机动画是否已经放过（只在第一次启动时播一遍）。 */
    val firstRunSeen: Boolean = false,
    /** 锁屏中间那颗齿轮：显示 / 隐藏。 */
    val lockGear: Boolean = true,
    /** 亮屏（熄屏后再点亮）时是否弹出锁屏；关掉后只有冷启动会锁。 */
    val lockOnWake: Boolean = true,
    /** 空闲多少分钟后进入时钟屏保（0 = 关闭）。 */
    val idleSaverMin: Int = 5,
    /** 空闲多少分钟后自动熄屏（0 = 关闭）。 */
    val sleepTimerMin: Int = 0,
    /** 内置文件选择器上次停留的目录（记忆最近目录）。 */
    val recentDir: String? = null,
    /** 动态壁纸（视频）的本地副本路径；和静态壁纸互斥，有它就不显示静态图。 */
    val videoWallpaper: String? = null,
    /** 自定义背景音乐的文件路径 + 开关；开着且可用时压过壁纸自带音轨。 */
    val bgmPath: String? = null,
    val bgmOn: Boolean = false,
    /** 主界面动效：true = 滑动/放大/环淡入/按下回弹，false = 改动前的瞬跳无放大。 */
    val homeFx: Boolean = true,
    /** 主页右上角电池图标旁是否显示「100%」数字；无电池设备整组电池信息会隐藏。 */
    val showBatteryPercent: Boolean = true,
    /** A .ttf/.otf the user picked: the whole UI is drawn with it instead of the system font. */
    val fontPath: String? = null,
    /** 音效：move/confirm/back 可换成用户自己的音频，其余两个槽位固定内置。 */
    val sfxMove: String? = null,
    val sfxConfirm: String? = null,
    val sfxBack: String? = null,
    val sfxOn: Boolean = true,
    /** 手柄 A/B 互换：开 = 物理 A/B 当作 B/A 用，界面上的按键提示同步换字。 */
    val abSwap: Boolean = false,
    /** 联网获取封面：扫描/刷新后自动补封面缓存；关掉后不自动联网（手动找封面仍可用）。 */
    val netCover: Boolean = true,
    /** 联网获取游戏简介：打开游戏信息时自动查简介；关掉后不自动联网（手动获取仍可用）。 */
    val netIntro: Boolean = true,
    /** 自更新清单地址（update.json 的完整 https 地址）；留空 = 未配置，不检查更新。 */
    val updateUrl: String = "",
    /** 封面源基址（以 / 结尾的 https 地址；按 <基址><titleId>.jpg 取封面）；留空 = 不联网下标题封面。 */
    val coverBase: String = "",
) {
    val nickname: String get() = users.getOrNull(current)?.name ?: "玩家"

    val avatar: String? get() = users.getOrNull(current)?.avatar

    /** Replace one user in the list without disturbing the rest. */
    fun withUser(index: Int, user: User): Settings =
        if (index !in users.indices) this else copy(users = users.toMutableList().also { it[index] = user })

    /** 当前用户的私人数据快照。 */
    fun snapshot(): UserSave = UserSave(
        covers = covers, hostOverride = hostOverride, gameArgs = gameArgs, hostArgs = hostArgs,
        kindOverride = kindOverride, gameNames = gameNames, descriptions = descriptions,
        homePins = homePins, homeHidden = homeHidden, libHidden = libHidden,
        homeOrder = homeOrder,
        lastPlayed = lastPlayed, playtime = playtime,
    )

    /** 用一份快照换掉当前用户的私人数据。 */
    fun restore(s: UserSave): Settings = copy(
        covers = s.covers,
        hostOverride = s.hostOverride,
        gameArgs = s.gameArgs,
        hostArgs = s.hostArgs,
        kindOverride = s.kindOverride,
        gameNames = s.gameNames,
        descriptions = s.descriptions,
        homePins = s.homePins,
        homeHidden = s.homeHidden,
        homeOrder = s.homeOrder,
        lastPlayed = s.lastPlayed,
        playtime = s.playtime,
        libHidden = s.libHidden,
    )

    /**
     * 切换用户：把当前用户的数据存回 profiles，再把目标用户的数据放到顶层。
     * 目标用户没有存档就从干净状态开始（首次切换不丢任何东西——当前数据已存回）。
     */
    fun switchTo(index: Int): Settings {
        if (index !in users.indices || index == current) return this
        val map = profiles.toMutableMap()
        map[users[current].id] = snapshot()
        val next = map[users[index].id] ?: UserSave()
        map[users[index].id] = next
        return restore(next).copy(profiles = map, current = index)
    }

    fun hostOf(entry: GameEntry): Host =
        hostOverride[entry.key]?.let { Host.of(it) } ?: entry.host

    /** The user's renamed title wins over whatever the file name (or the dump) said. */
    fun displayName(entry: GameEntry): String = gameNames[entry.key]?.takeIf { it.isNotBlank() } ?: entry.name
}

/**
 * 1.0.292：按游戏（标题 ID）合并游玩记录。
 * 游玩记录历史上按文件路径存；游戏移动过目录或换过文件名后旧路径的记录还在，直接计数会重复。
 * 规则：key 完全相同，或 key 含该游戏的标题 ID（如旧路径、tid:<TID>）都算同一款，时长相加、上次取最新。
 */
fun Settings.statsFor(g: GameEntry): Pair<Long, Long?> {
    val tid = g.titleId?.uppercase()
    val bn = normBase(g.path)
    fun match(k: String): Boolean =
        k == g.key ||
            (tid != null && (k.equals("tid:$tid", true) || k.uppercase().contains(tid))) ||
            (bn.isNotEmpty() && normBase(k) == bn)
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
        val existing = keyByBase[bn]
        if (existing == null) keyByBase[bn] = g.key
        else if (existing != g.key) keyByBase[bn] = null  // 同名歧义不自动迁移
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
        for ((k, v) in this) {
            val t = target(k)
            if (t == null) {
                out[k] = v
            } else {
                changed = true
                val cur = out[t]
                out[t] = if (cur == null) v else merge(cur, v)
            }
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
    val newPlaytime = playtime.remap { a, b -> a + b }
    val newLast = lastPlayed.remap { a, b -> maxOf(a, b) }
    val newHomeHidden = homeHidden.remapKeys()
    val newLibHidden = libHidden.remapKeys()
    val newOrder = homeOrder.remapKeys()
    if (newCovers === covers && newNames === gameNames && newDescs === descriptions &&
        newHostOverride === hostOverride && newGameArgs === gameArgs && newKind === kindOverride &&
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

    fun init(ctx: Context) {
        base = File(ctx.filesDir, "").also { it.mkdirs() }
        // 1.0.286：前端自己维护的共享游戏目录（不再猜宿主默认 ROM 目录）。
        SharedGames.ensure()
        sp = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        var s = Settings(
            users = readUsers(),
            current = sp.getInt("currentUser", 0),
            roots = readList("roots"),
            autoScanHosts = sp.getBoolean("autoScanHosts", true),
            autoKillHost = sp.getBoolean("autoKillHost", false),
            autoKillAllHosts = sp.getBoolean("autoKillAllHosts", false),
            autoKillApps = sp.getBoolean("autoKillApps", false),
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
            customHosts = readList("customHosts"),
            exportDirs = readMap("exportDirs"),
            lastPlayed = readMap("lastPlayed").mapValues { it.value.toLongOrNull() ?: 0L },
            playtime = readMap("playtime").mapValues { it.value.toLongOrNull() ?: 0L },
            dark = sp.getBoolean("dark", false),
            uiScale = sp.getFloat("uiScale", 1f),
            fontScale = sp.getFloat("fontScale", 1f),
            bold = sp.getBoolean("bold", false),
            wallpaper = sp.getString("wallpaper", null)?.takeIf { java.io.File(it).isFile },
            wallpaperMode = sp.getString("wallpaperMode", "cover") ?: "cover",
            glassOn = sp.getBoolean("glassOn", true),
            padLineArt = sp.getBoolean("padLineArt", false),
            firstRunSeen = sp.getBoolean("firstRunSeen", false),
            lockGear = sp.getBoolean("lockGear", true),
            lockOnWake = sp.getBoolean("lockOnWake", true),
            idleSaverMin = sp.getInt("idleSaverMin", 5),
            sleepTimerMin = sp.getInt("sleepTimerMin", 0),
            recentDir = sp.getString("recentDir", null),
            videoWallpaper = sp.getString("videoWallpaper", null)?.takeIf { java.io.File(it).isFile },
            bgmPath = sp.getString("bgmPath", null)?.takeIf { java.io.File(it).isFile },
            bgmOn = sp.getBoolean("bgmOn", false),
            homeFx = sp.getBoolean("homeFx", true),
            showBatteryPercent = sp.getBoolean("showBatteryPercent", true),
            fontPath = sp.getString("fontPath", null),
            sfxMove = sp.getString("sfxMove", null),
            sfxConfirm = sp.getString("sfxConfirm", null),
            sfxBack = sp.getString("sfxBack", null),
            sfxOn = sp.getBoolean("sfxOn", true),
            abSwap = sp.getBoolean("abSwap", false),
            netCover = sp.getBoolean("netCover", true),
            netIntro = sp.getBoolean("netIntro", true),
            updateUrl = sp.getString("updateUrl", "") ?: "",
            coverBase = sp.getString("coverBase", "") ?: "",
            profiles = readProfiles(),
        )
        // 1.0.291：共享游戏目录 DroidHand 是固定根目录，不放在可删除的「扫描目录」列表里；
        // 旧版本把它写进 roots 的，这里顺手清理掉（列表里只留用户额外添加的目录）。
        SharedGames.ensure()
        val extraRoots = s.roots.filter { it != SharedGames.DIR }
        if (extraRoots.size != s.roots.size) {
            s = s.copy(roots = extraRoots)
            writeList("roots", extraRoots)
        }
        state.value = s
        running.value = runningOrNull()
    }

    fun update(block: (Settings) -> Settings) {
        val next = block(state.value)
        state.value = next
        val ed = sp.edit()
        ed
            .putBoolean("autoScanHosts", next.autoScanHosts)
            .putBoolean("autoKillHost", next.autoKillHost)
            .putBoolean("autoKillAllHosts", next.autoKillAllHosts)
            .putBoolean("autoKillApps", next.autoKillApps)
            .putBoolean("dark", next.dark)
            .putFloat("uiScale", next.uiScale)
            .putFloat("fontScale", next.fontScale)
            .putBoolean("bold", next.bold)
            .putString("wallpaper", next.wallpaper)
            .putString("wallpaperMode", next.wallpaperMode)
            .putBoolean("glassOn", next.glassOn)
            .putBoolean("padLineArt", next.padLineArt)
            .putBoolean("firstRunSeen", next.firstRunSeen)
            .putBoolean("lockGear", next.lockGear)
            .putBoolean("lockOnWake", next.lockOnWake)
            .putInt("idleSaverMin", next.idleSaverMin)
            .putInt("sleepTimerMin", next.sleepTimerMin)
            .putString("recentDir", next.recentDir)
            .putString("videoWallpaper", next.videoWallpaper)
            .putString("bgmPath", next.bgmPath)
            .putBoolean("bgmOn", next.bgmOn)
            .putBoolean("homeFx", next.homeFx)
            .putBoolean("showBatteryPercent", next.showBatteryPercent)
            .putString("fontPath", next.fontPath)
            .putString("sfxMove", next.sfxMove)
            .putString("sfxConfirm", next.sfxConfirm)
            .putString("sfxBack", next.sfxBack)
            .putBoolean("sfxOn", next.sfxOn)
            .putBoolean("abSwap", next.abSwap)
            .putBoolean("netCover", next.netCover)
            .putBoolean("netIntro", next.netIntro)
            .putString("updateUrl", next.updateUrl)
            .putString("coverBase", next.coverBase)
            .putInt("currentUser", next.current)
            .putInt("libSort", next.libSort)
        putList(ed, "roots", next.roots)
        putMap(ed, "covers", next.covers)
        putMap(ed, "hostOverride", next.hostOverride)
        putMap(ed, "kindOverride", next.kindOverride)
        putMap(ed, "gameNames", next.gameNames)
        putMap(ed, "hostArgs", next.hostArgs)
        putMap(ed, "gameArgs", next.gameArgs)
        putMap(ed, "intros", next.descriptions)
        putList(ed, "homePins", next.homePins)
        putList(ed, "homeHidden", next.homeHidden)
        putList(ed, "libHidden", next.libHidden)
        putList(ed, "homeOrder", next.homeOrder)
        putList(ed, "customHosts", next.customHosts)
        putMap(ed, "exportDirs", next.exportDirs)
        putMapLong(ed, "lastPlayed", next.lastPlayed)
        putMapLong(ed, "playtime", next.playtime)
        putUsers(ed, next.users)
        putProfiles(ed, next.profiles)
        ed.apply()
    }

    fun markPlayed(entry: GameEntry) = update {
        it.copy(lastPlayed = it.lastPlayed + (entry.key to System.currentTimeMillis()))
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
    fun markRunning(key: String, pkgs: List<String>) {
        val list = pkgs.distinct().filter { it.isNotBlank() }
        if (key.isBlank() || list.isEmpty()) return
        val at = System.currentTimeMillis()
        sp.edit()
            .putString("runKey", key)
            .putString("runPkgs", list.joinToString(","))
            .putLong("runAt", at)
            .apply()
        running.value = Running(key, list, at)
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
        return Running(key, pkgs, at)
    }

    /** 宿主确认已死、或用户手动清了后台：徽标立刻消失。 */
    fun clearRunning() {
        if (::sp.isInitialized) sp.edit().remove("runKey").remove("runPkgs").remove("runAt").apply()
        running.value = null
    }


    /** Users are stored as JSON; a pre-multi-user install seeds the first one from its old fields. */
    private fun readUsers(): List<User> {
        val raw = sp.getString("users", null)
        if (raw != null) {
            try {
                val arr = JSONArray(raw)
                val out = ArrayList<User>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    out.add(User(o.optString("id", "u$i"), o.optString("name", "玩家$i"), migrateOldAvatar(o.optString("avatar").ifEmpty { null })))
                }
                if (out.isNotEmpty()) return out
            } catch (e: Exception) {
            }
        }
        return listOf(User("u0", sp.getString("nickname", "玩家") ?: "玩家", migrateOldAvatar(sp.getString("avatar", null))))
    }

    /** 旧配置里的 official:NNN 字符串映射到 12 张预置头像之一。 */
    private fun migrateOldAvatar(avatar: String?): String? {
        if (avatar == null || !avatar.startsWith("official:")) return avatar
        val n = avatar.removePrefix("official:").toIntOrNull() ?: 1
        return "preset:" + (((n - 1).mod(12)) + 1).toString().padStart(2, '0')
    }

    private fun writeUsers(users: List<User>) {
        val ed = sp.edit()
        putUsers(ed, users)
        ed.apply()
    }

    private fun putUsers(ed: android.content.SharedPreferences.Editor, users: List<User>) {
        val arr = JSONArray()
        for (u in users) {
            arr.put(JSONObject().put("id", u.id).put("name", u.name).put("avatar", u.avatar ?: ""))
        }
        ed.putString("users", arr.toString())
    }

    /** 每用户存档：一个 JSON 对象，键是 User.id。写坏了就从干净状态开始，不炸启动器。 */
    private fun readProfiles(): Map<String, UserSave> {
        val raw = sp.getString("profiles", null) ?: return emptyMap()
        val out = LinkedHashMap<String, UserSave>()
        try {
            val o = JSONObject(raw)
            val keys = o.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val u = o.getJSONObject(id)
                fun map(k: String): Map<String, String> {
                    val m = u.optJSONObject(k) ?: JSONObject()
                    val r = LinkedHashMap<String, String>()
                    val it = m.keys()
                    while (it.hasNext()) {
                        val key = it.next()
                        r[key] = m.optString(key)
                    }
                    return r
                }
                fun longMap(k: String): Map<String, Long> = map(k).mapValues { it.value.toLongOrNull() ?: 0L }
                fun list(k: String): List<String> {
                    val a = u.optJSONArray(k) ?: return emptyList()
                    return (0 until a.length()).map { a.optString(it) }
                }
                out[id] = UserSave(
                    covers = map("covers"),
                    hostOverride = map("hostOverride"),
                    gameArgs = map("gameArgs"),
                    hostArgs = map("hostArgs"),
                    kindOverride = map("kindOverride"),
                    gameNames = map("gameNames"),
                    descriptions = map("descriptions"),
                    homePins = list("homePins"),
                    homeHidden = list("homeHidden"),
                    libHidden = list("libHidden"),
                    homeOrder = list("homeOrder"),
                    lastPlayed = longMap("lastPlayed"),
                    playtime = longMap("playtime"),
                )
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun writeProfiles(profiles: Map<String, UserSave>) {
        val ed = sp.edit()
        putProfiles(ed, profiles)
        ed.apply()
    }

    private fun putProfiles(ed: android.content.SharedPreferences.Editor, profiles: Map<String, UserSave>) {
        val o = JSONObject()
        for ((id, s) in profiles) {
            val u = JSONObject()
                .put("covers", JSONObject(s.covers))
                .put("hostOverride", JSONObject(s.hostOverride))
                .put("gameArgs", JSONObject(s.gameArgs))
                .put("hostArgs", JSONObject(s.hostArgs))
                .put("kindOverride", JSONObject(s.kindOverride))
                .put("gameNames", JSONObject(s.gameNames))
                .put("descriptions", JSONObject(s.descriptions))
                .put("homePins", JSONArray(s.homePins))
                .put("homeHidden", JSONArray(s.homeHidden))
                .put("libHidden", JSONArray(s.libHidden))
                .put("homeOrder", JSONArray(s.homeOrder))
                .put("lastPlayed", JSONObject(s.lastPlayed.mapValues { it.value.toString() }))
                .put("playtime", JSONObject(s.playtime.mapValues { it.value.toString() }))
            o.put(id, u)
        }
        ed.putString("profiles", o.toString())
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

    /**
     * 壁纸：把用户选的图拷进 files/wallpaper/wall.jpg，长边压到 1920（1:1 内存 ≈ 8MB，够全屏铺）。
     * 先 decodeBounds 校验是不是真图片、尺寸别太小；解码失败返回 null，调用方回退默认背景。
     */
    fun importWallpaper(ctx: Context, uri: Uri, name: String = "wall.jpg"): String? {
        return try {
            val resolver = ctx.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            if (minOf(w, h) < 240) return null
            val long = maxOf(w, h)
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
                    true
                )
            } else bmp
            val out = File(dir("wallpaper"), name)
            out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (scaled !== bmp) bmp.recycle()
            out.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 每次存壁纸都用一个新文件名（wall_<时间戳>.jpg），旧的全部删掉。
     * 用固定文件名时，界面那层按 path 缓存的位图不会重载，换图后仍显示上一张。
     */
    private fun newWallFile(): File = File(dir("wallpaper"), "wall_" + System.currentTimeMillis() + ".jpg")

    private fun sweepOldWalls(keep: File?) {
        try {
            dir("wallpaper").listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("wall_") && f.name != keep?.name) f.delete()
            }
        } catch (e: Exception) {
        }
    }

    /** 比例没对上时先存成 pending.jpg，选定处理方式后再提升成正式壁纸。 */
    fun promoteWallpaper(pending: String): String? = try {
        val src = File(pending)
        val dst = newWallFile()
        src.copyTo(dst, overwrite = true)
        src.delete()
        sweepOldWalls(dst)
        dst.absolutePath
    } catch (e: Exception) {
        null
    }

    /** 用户取消：把 pending 图删掉，设置保持不变。 */
    fun dropPendingWallpaper() {
        try {
            File(dir("wallpaper"), "pending.jpg").delete()
        } catch (e: Exception) {
        }
    }

    /** AI 扩图产出的 16:9 图直接当壁纸。 */
    fun saveWallpaperBitmap(bmp: Bitmap): String? = try {
        val out = newWallFile()
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        sweepOldWalls(out)
        out.absolutePath
    } catch (e: Exception) {
        null
    }

    /** 动态壁纸：把系统相册里的视频拷一份到 files/wallpaper/video.mp4（副本不受相册权限影响）。 */
    fun importVideoWallpaper(ctx: Context, uri: Uri): String? = try {
        val dst = File(dir("wallpaper"), "video.mp4")
        ctx.contentResolver.openInputStream(uri)?.use { i ->
            dst.outputStream().use { o -> i.copyTo(o) }
        }
        if (dst.length() < 64 * 1024L) {
            dst.delete()
            null
        } else {
            dst.absolutePath
        }
    } catch (e: Exception) {
        null
    }

    /** 背景音乐：拷进 files/bgm.mp3。 */
    fun importBgm(ctx: Context, uri: Uri): String? = try {
        val dst = File(base, "bgm.mp3")
        ctx.contentResolver.openInputStream(uri)?.use { i ->
            dst.outputStream().use { o -> i.copyTo(o) }
        }
        if (dst.length() < 4096L) {
            dst.delete()
            null
        } else {
            dst.absolutePath
        }
    } catch (e: Exception) {
        null
    }

    fun clearVideoWallpaper() {
        try {
            File(dir("wallpaper"), "video.mp4").delete()
        } catch (e: Exception) {
        }
    }

    /** 恢复默认背景：删掉所有壁纸文件（设置里的 wallpaper 由调用方清空）。 */
    fun clearWallpaper() {
        try {
            sweepOldWalls(null)
            File(dir("wallpaper"), "wall.jpg").delete()
            File(dir("wallpaper"), "pending.jpg").delete()
        } catch (e: Exception) {
        }
    }

    /** Copies a font the user picked into app storage; the picker's URI may not outlive a reboot. */
    fun importFont(ctx: Context, uri: Uri): String? = try {
        val target = File(dir("fonts"), "ui.ttf")
        val input = ctx.contentResolver.openInputStream(uri) ?: return null
        input.use { i -> target.outputStream().use { o -> i.copyTo(o) } }
        if (target.length() < 4096L) {
            target.delete()
            null
        } else {
            target.absolutePath
        }
    } catch (e: Exception) {
        null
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
        var next = state.value
        for ((slot, names) in slots) {
            val hit = folder.listFiles()?.firstOrNull { f ->
                f.isFile && f.extension.lowercase() in exts &&
                    f.nameWithoutExtension.lowercase() in names
            } ?: continue
            try {
                val out = File(dir("sounds"), "$slot." + hit.extension.lowercase())
                hit.inputStream().use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                val path = out.absolutePath
                next = when (slot) {
                    "move" -> next.copy(sfxMove = path)
                    "confirm" -> next.copy(sfxConfirm = path)
                    else -> next.copy(sfxBack = path)
                }
                n++
            } catch (e: Exception) {
            }
        }
        if (n > 0) update { next }
        return n
    }

    fun importSound(ctx: Context, uri: Uri, slot: String): String? = try {
        // 保留原扩展名：SoundPool / MediaPlayer 认后缀来决定解码器，统一写 .m4a 会让 wav/ogg 解不出来。
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: ""
        val ext = name.substringAfterLast('.', "").lowercase()
            .takeIf { it in setOf("wav", "ogg", "mp3", "m4a", "flac") } ?: "ogg"
        val dir = dir("sounds")
        // 同一槽位换格式时清掉旧文件，避免 ConfigBackup 带走两份
        dir.listFiles()?.filter { it.nameWithoutExtension == slot }?.forEach { it.delete() }
        val out = File(dir, "$slot.$ext")
        val input = ctx.contentResolver.openInputStream(uri) ?: return null
        input.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        if (out.length() < 256L) {
            out.delete()
            null
        } else {
            out.absolutePath
        }
    } catch (e: Exception) {
        null
    }

    fun clearSounds() = update { it.copy(sfxMove = null, sfxConfirm = null, sfxBack = null) }
}
