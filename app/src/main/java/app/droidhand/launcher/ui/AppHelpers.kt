package app.droidhand.launcher.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.R
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.LibTab
import app.droidhand.launcher.data.Liveness
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.SessionConflict
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.statsFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun GameMenu(
    g: GameEntry,
    index: Int,
    settings: Settings,
    kindText: String,
    sortLabel: String,
    onPick: (Int) -> Unit,
) {
    val c = LocalDroidHand.current
    val ctx = LocalContext.current
    val manual = settings.hostOverride[g.key]
    val manualHost = Host.ofOrNull(manual)
    val autoHost = Host.defaultFor(g.path, g.titleId, g.format, Host.installed(ctx))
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
            Text(g.path, color = c.sub, fontSize = 19.sp)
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
internal fun AppOptionsMenu(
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
internal fun libVerticalNeighbor(list: List<LibItem>, tab: LibTab, cur: Int, delta: Int): Int {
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
internal fun buzz(ctx: Context) {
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

internal fun toast(ctx: Context, msg: String) {
    // 统一走自适应胶囊轻提示；没有悬浮窗权限时内部退回系统 Toast。
    CapsuleNotify.show(ctx, msg)
}

/**
 * 把某张图片设为当前用户头像（压到 512 的 jpg 存 files/avatars/u_<id>_<时间戳>.jpg）。
 * 每次换图用新文件名：路径变了 Compose 才会重绘，Coil 也不会命中旧的内存缓存。
 * 直接读 Store.state.value，不依赖组合期捕获的 settings 快照。
 */
internal fun saveAvatarFromUri(ctx: Context, scope: CoroutineScope, uri: Uri) {
    val user = Store.state.value.users.getOrNull(Store.state.value.current)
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

internal fun openHomeSettingsPage(ctx: Context) {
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

internal fun openAllFilesPage(ctx: Context) {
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
internal fun treeUriToPath(uri: Uri): String? = try {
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
internal fun buildMoonlightActions(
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
internal fun recordMoonlightLaunch(a: AppInfo) {
    Store.markPlayedKey(a.key)
    Store.noteLaunch(a.key)
    a.moonlightPkg?.let { p ->
        SessionConflict.noteOwnLaunch(listOf(p))
        Store.markRunning(a.key, listOf(p), a.label)
        Liveness.launched()
    }
}

/** 把树屋白天/夜晚封面资源落到缓存文件，供 LaunchCover / LaunchOverlay 当普通图片路径加载。 */
internal fun streamCoverFile(ctx: Context, online: Boolean): String? {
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
internal suspend fun resolveDesktopApp(ctx: Context, host: MoonlightList.Host): Pair<MoonlightList.Host, Int?> {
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
internal fun computeHomeTiles(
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
    // DroidDeck 游戏（isSteam）和本地游戏一样默认上主页，移除后记在 homeHidden。
    val steamTiles = renamedApps
        .filter { it.isSteam && it.key !in settings.homeHidden && it.key !in settings.libHidden }
        .sortedByDescending { settings.lastPlayed[it.key] ?: 0L }
        .map { HomeTile.App(it) }
    // 其余 App（安卓应用 / Moonlight 串流游戏）默认只进资料库；主页只显示用户手动「加入主页」的项。
    val pinned = settings.homePins
        .filter { it !in settings.libHidden && it !in settings.homeHidden }
        .mapNotNull { byKey[it] }
        // Steam 已由 steamTiles 自动收进主页，避免旧 homePins 重复；旧 key 仍可被清理。
        .filter { !it.isSteam }
        // 手动钉在主页的串流/安卓应用也跟本地游戏同口径：按最近游玩时间排，
        // 时间相同的保持原来的钉选顺序（sortedByDescending 是稳定排序）。
        .sortedByDescending { settings.lastPlayed[it.key] ?: 0L }
        .map { HomeTile.App(it) }
    // 一台 Moonlight 主机一块串流设备磁贴：排在本地游戏后面；主机管理里可隐藏这台主机。
    val streamTiles = hosts
        .filter { it.key !in settings.homeHidden }
        .map { HomeTile.Stream(it) }
    return gameTiles + steamTiles + streamTiles + pinned
}

/** 游玩统计列表：本地游戏 + 记录过游玩时长的应用/串流游戏。 */
internal fun computePlayStats(games: List<GameEntry>, apps: List<AppInfo>, settings: Settings): List<PlayStat> {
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
