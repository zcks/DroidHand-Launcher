package app.droidhand.launcher.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.os.BatteryManager
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.droidhand.launcher.PerfHudService
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.AppList
import app.droidhand.launcher.data.AutoCovers
import app.droidhand.launcher.data.Gallery
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.FrameGenManager
import app.droidhand.launcher.data.HomeKeyMonitor
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.KeyRouter
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.Library
import app.droidhand.launcher.data.LockGate
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.PadKeyCapture
import app.droidhand.launcher.data.PowerCtl
import app.droidhand.launcher.data.RootEnhance
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.SteamList
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.ThemeMode
import app.droidhand.launcher.data.UiIdle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * AppRoot 的 Compose 副作用按域抽离。
 *
 * 这里只放 LaunchedEffect / DisposableEffect 与系统监听；状态仍由 AppRoot 的 holder /
 * controller 持有。长驻协程里一律从 holder 的 State 或 Store.state.value 读取最新值，
 * 不捕获会随重组过期的普通局部变量。
 */

/** 光标越界回收 + 资料库搜索词变化重置光标。 */
@Composable
internal fun CursorClampEffects(
    settingsUi: SettingsUiState,
    setGroup: Int,
    rows: List<SettingRow>,
    library: LibraryUiState,
    shownLib: List<LibItem>,
    hostUi: HostUiState,
    mlHosts: List<MoonlightList.Host>,
    hosts: List<Host>,
) {
    LaunchedEffect(setGroup, rows.size) {
        val last = rows.lastIndex
        if (settingsUi.setIndex.value > last) settingsUi.setIndex.value = last.coerceAtLeast(0)
    }
    LaunchedEffect(library.libSearch.value) {
        library.libIndex.value = 0
    }
    // 1.0.293：搜索/筛选/重扫后列表变短时把光标收回到有效范围。
    LaunchedEffect(shownLib.size) {
        if (library.libIndex.value > shownLib.lastIndex) {
            library.libIndex.value = shownLib.lastIndex.coerceAtLeast(0)
        }
    }
    LaunchedEffect(mlHosts.size) {
        if (hostUi.moonHostIndex.value > mlHosts.lastIndex) {
            hostUi.moonHostIndex.value = mlHosts.lastIndex.coerceAtLeast(0)
        }
    }
    LaunchedEffect(hosts.size) {
        if (hostUi.hostHubIndex.value > hosts.size) {
            hostUi.hostHubIndex.value = hosts.size.coerceAtLeast(0)
        }
    }
}

/** 启动列表 / 时钟 / 电量 / 主机探测等后台数据循环。 */
@Composable
internal fun BackgroundDataEffects(
    ctx: Context,
    scope: CoroutineScope,
    library: LibraryUiState,
    home: HomeUiState,
    hostUi: HostUiState,
) {
    // The app drawer used to be the only place that filled `apps`; the 安卓软件 tab needs it too.
    LaunchedEffect(Unit) {
        // Steam 封面在后台下；下一批到货就重扫一次，卡片自动从图标换成海报。
        SteamList.onArtReady = {
            scope.launch {
                val fresh = withContext(Dispatchers.IO) { AppList.installed(ctx) }
                library.apps.value = fresh
            }
        }
        // Moonlight 主机（配对数据 + Desktop AppId）需要 root 只读私有缓存，放 IO 线程。
        withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) }
        library.apps.value = withContext(Dispatchers.IO) { AppList.installed(ctx) }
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
                library.apps.value = fresh
            }
        }
    }

    // 时钟只精确到分钟：对齐到分钟边界再刷新，避免每秒唤醒一次。
    LaunchedEffect(Unit) {
        while (true) {
            home.clock.value = nowClock()
            val now = System.currentTimeMillis()
            delay(60_000L - (now % 60_000L) + 20L)
        }
    }

    // 电量/充电状态走系统广播实时刷新（粘性广播，插拔电源、电量变化都会推），8 秒轮询留作兜底。
    DisposableEffect(ctx) {
        val recv = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val i = intent ?: return
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scaleB = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scaleB > 0) home.battery.value = level * 100 / scaleB
                home.batteryPresent.value = i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                // 本机实测：真在充电时广播里的 status 也常被写成 4(NOT_CHARGING)，
                // EXTRA_STATUS 不可靠；以「插着充电器」(plugged) 为准，状态栏闪电同口径。
                home.charging.value = plugged != 0 ||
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
                if (level >= 0 && scaleB > 0) home.battery.value = level * 100 / scaleB
                home.batteryPresent.value = i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                // 本机实测：真在充电时广播里的 status 也常被写成 4(NOT_CHARGING)，
                // EXTRA_STATUS 不可靠；以「插着充电器」(plugged) 为准，状态栏闪电同口径。
                home.charging.value = plugged != 0 ||
                    st == BatteryManager.BATTERY_STATUS_CHARGING ||
                    st == BatteryManager.BATTERY_STATUS_FULL
            }
            library.allFiles.value = Environment.isExternalStorageManager()
            // Apps come and go behind the launcher's back; re-ask every so often.
            hostUi.hosts.value = Host.installed(ctx, fresh = true)
            delay(8000)
        }
    }
}

/** 目录扫描 / 回前台重扫 / 网络恢复补封面 / 前台目录签名轮询。 */
@Composable
internal fun ScanEffects(
    ctx: Context,
    scope: CoroutineScope,
    settings: Settings,
    catalogCtrl: CatalogController,
    library: LibraryUiState,
    hostUi: HostUiState,
) {
    val iconDir = catalogCtrl.iconDir
    val hosts = hostUi.hosts.value

    LaunchedEffect(settings.roots, settings.hostOverride, hosts) {
        val seq = catalogCtrl.scanSeq.incrementAndGet()
        library.loading.value = true
        val curHosts = hostUi.hosts.value
        val scanned = catalogCtrl.withCovers(
            Library.scan(catalogCtrl.effectiveRoots(), settings.hostOverride, iconDir, ctx.assets, curHosts)
        )
        if (seq != catalogCtrl.scanSeq.get()) {
            library.loading.value = false
            return@LaunchedEffect
        }
        catalogCtrl.logScan()
        catalogCtrl.applyScanned(scanned)
        library.loading.value = false
        val st = Store.state.value
        if (st.netCover && AutoCovers.fetchMissing(ctx, scanned.mapNotNull { it.titleId }, st.coverBase)) {
            if (seq == catalogCtrl.scanSeq.get()) library.games.value = catalogCtrl.withCovers(scanned)
        }
    }

    // 1.0.285：每次回到前台（含从 Peanuts 等宿主按 HOME 回来）静默重扫一次，不闪 loading、不播提示音；
    // 宿主里刚 build 完 / 刚拷进来的游戏立刻出现在主页，不用手动点「重新扫描」。
    val foregroundTickState = remember { mutableStateOf(0) }
    KeyRouter.onForeground = { foregroundTickState.value += 1 }
    LaunchedEffect(foregroundTickState.value) {
        if (foregroundTickState.value == 0) return@LaunchedEffect
        delay(250)
        val seq = catalogCtrl.scanSeq.incrementAndGet()
        val cur = Store.state.value
        val scanned = catalogCtrl.withCovers(
            Library.scan(catalogCtrl.effectiveRoots(), cur.hostOverride, iconDir, ctx.assets, hostUi.hosts.value)
        )
        if (seq != catalogCtrl.scanSeq.get()) return@LaunchedEffect
        catalogCtrl.logScan()
        // 存储暂不可用（如 USB 挂载切换）时扫描可能为空，不拿空列表把现有主页清掉。
        catalogCtrl.applyScanned(scanned)
        if (cur.netCover && AutoCovers.fetchMissing(ctx, scanned.mapNotNull { it.titleId }, cur.coverBase)) {
            if (seq == catalogCtrl.scanSeq.get()) library.games.value = catalogCtrl.withCovers(scanned)
        }
        // 从 Moonlight 回来 / 刚配对完 / 刚改过地址：自动刷新串流主机。
        withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) }
    }

    // 1.0.289：网络恢复时自动补一次缺的封面（之前断网没拉到的封面，联网后不用等下次重扫）。
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // 网络恢复：重新探测 Moonlight 主机（离线磁贴自动回来）。
                scope.launch {
                    delay(200)
                    withContext(Dispatchers.IO) { MoonlightList.probeHosts(ctx) }
                }
                // 回调只注册一次，不能捕获首次组合时的 settings；每次读最新的 Store 状态。
                val cur = Store.state.value
                if (!cur.netCover) return
                scope.launch {
                    val ids = library.games.value.mapNotNull { it.titleId }
                    if (ids.isEmpty()) return@launch
                    val changed = withContext(Dispatchers.IO) { AutoCovers.fetchMissing(ctx, ids, cur.coverBase) }
                    if (changed) {
                        val seq = catalogCtrl.scanSeq.incrementAndGet()
                        val scanned = withContext(Dispatchers.IO) {
                            val s = Store.state.value
                            Library.scan(
                                catalogCtrl.effectiveRoots(), s.hostOverride, iconDir, ctx.assets,
                                hosts = Host.installed(ctx),
                            )
                        }
                        if (seq == catalogCtrl.scanSeq.get()) library.games.value = catalogCtrl.withCovers(scanned)
                    }
                }
            }

            override fun onLost(network: Network) {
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
            for (r in catalogCtrl.effectiveRoots()) {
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
            val seq = catalogCtrl.scanSeq.incrementAndGet()
            val cur = Store.state.value
            val scanned = catalogCtrl.withCovers(
                Library.scan(catalogCtrl.effectiveRoots(), cur.hostOverride, iconDir, ctx.assets, hostUi.hosts.value)
            )
            if (seq != catalogCtrl.scanSeq.get()) continue
            catalogCtrl.logScan()
            catalogCtrl.applyScanned(scanned)
            if (cur.netCover && AutoCovers.fetchMissing(ctx, scanned.mapNotNull { it.titleId }, cur.coverBase)) {
                if (seq == catalogCtrl.scanSeq.get()) library.games.value = catalogCtrl.withCovers(scanned)
            }
        }
    }
}

/** 主页焦点跟随 / 重排不丢选中 + 给按键回调同步最新快照。 */
@Composable
internal fun LiveSnapshotEffects(
    live: RootLiveState,
    home: HomeUiState,
    homeTiles: List<HomeTile>,
    settings: Settings,
    hosts: List<Host>,
    setGroup: Int,
    shownLib: List<LibItem>,
    apps: List<AppInfo>,
    games: List<GameEntry>,
    allFiles: Boolean,
    rootStatus: RootEnhance.Status,
    extraHosts: List<String>,
    versionLabel: String,
) {
    // Removing games on the 主页管理 page can shrink the home row under the cursor.
    // 1.0.289：重排（最近游玩变化 / 手动排序）后光标跟同一款游戏走，不跳到别的卡上。
    LaunchedEffect(homeTiles) {
        val want = home.selectedHomeKey.value
        if (want != null) {
            val ni = homeTiles.indexOfFirst { it.key == want }
            if (ni >= 0) home.tileIndex.value = ni
        }
        if (home.tileIndex.value > homeTiles.lastIndex) {
            home.tileIndex.value = homeTiles.lastIndex.coerceAtLeast(0)
        }
    }
    LaunchedEffect(homeTiles) { live.homeTiles.value = homeTiles }
    // 注意：不要在这里按 tileIndex 反写 selectedHomeKey。Activity 重建后首页列表会先
    // 只有异步缓存的串流设备磁贴、稍后才补上本地游戏；若初始 tileIndex=0 被写成串流磁贴的
    // key，等游戏列表加载完光标就会跟着跳到串流磁贴，回到主页看不到正在游玩的游戏徽标。
    // selectedHomeKey 由实际按键/触摸选卡时更新（见 AppKeyHandler / AppPageContent）。
    LaunchedEffect(settings, hosts, setGroup, shownLib, apps, games, allFiles, rootStatus, extraHosts) {
        live.settings.value = settings
        val g = settingsGroups(settings, hosts, versionLabel, games, rootStatus, apps, extraHosts)
        live.groups.value = g
        live.rows.value = g.getOrNull(setGroup)?.rows.orEmpty()
        live.shownLib.value = shownLib
    }
}

/** 相册系统删除确认回执 + 相册页存续期间监听 MediaStore 变化。 */
@Composable
internal fun AlbumSystemEffects(
    ctx: Context,
    page: Page,
    scope: CoroutineScope,
    album: AlbumUiState,
    overlays: OverlayUiState,
    albumCtrl: AlbumController,
) {
    /** 系统删除确认的结果回到这里：成功就把这张从列表里拿掉。 */
    val albumDelete = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        albumCtrl.onDeleteResult(res.resultCode == android.app.Activity.RESULT_OK)
    }
    albumCtrl.launchSystemDelete = { sender ->
        albumDelete.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build())
    }

    // 相册页存续期间监听 MediaStore 变化：拍新图、删图、下载后自动刷新（去抖 + 保留当前位置）。
    DisposableEffect(page) {
        if (page != Page.ALBUM) return@DisposableEffect onDispose {}
        var refreshJob: kotlinx.coroutines.Job? = null
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refreshJob?.cancel()
                refreshJob = scope.launch {
                    delay(350L)
                    albumCtrl.refreshFromStore(preserve = true)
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
            refreshJob?.cancel()
            try {
                ctx.contentResolver.unregisterContentObserver(observer)
            } catch (e: Exception) {
            }
        }
    }
    // 从系统设置授权/修改部分照片后回到相册：权限状态变化时刷新列表；离开前台暂停视频。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, page) {
        if (page != Page.ALBUM) return@DisposableEffect onDispose {}
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_RESUME -> scope.launch {
                    if (Gallery.permissionState(ctx) != album.albumPermission.value) {
                        albumCtrl.refreshFromStore(preserve = true)
                    }
                }
                Lifecycle.Event.ON_PAUSE -> albumCtrl.pauseVideo()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    // 离开全屏查看（或切走相册页）时停止并释放内置视频播放器。
    val videoViewing = page == Page.ALBUM && when (val m = overlays.modal.value) {
        is OverlayState.AlbumViewing -> true
        is OverlayState.AlbumMenu -> m.viewing != null
        else -> false
    }
    LaunchedEffect(page, videoViewing) {
        if (!videoViewing) albumCtrl.stopVideo()
    }
}

/** 启动遮罩生命周期：ON_PAUSE 取消未发出的启动，ON_STOP 清遮罩，15 秒兜底撤掉。 */
@Composable
internal fun LaunchLifecycleEffects(launch: LaunchUiState, launchCtrl: LaunchController) {
    val launchLifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(launchLifecycle) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_PAUSE) {
                if (launch.launchJob.value != null) launchCtrl.cancelPendingLaunch()
            } else if (ev == Lifecycle.Event.ON_STOP) {
                launch.launchJob.value?.cancel()
                launch.launchJob.value = null
                launch.launchOverlay.value = null
            }
        }
        launchLifecycle.addObserver(obs)
        onDispose { launchLifecycle.removeObserver(obs) }
    }
    val overlay = launch.launchOverlay.value
    LaunchedEffect(overlay) {
        val shown = overlay ?: return@LaunchedEffect
        delay(15_000)
        if (launch.launchOverlay.value === shown) launch.launchOverlay.value = null
    }
}

/** 亮屏锁屏 + 解锁淡出计时。 */
@Composable
internal fun LockEffects(settings: Settings, overlays: OverlayUiState, lockUi: LockUiState) {
    // 亮屏 / 启动器回到前台时消费 LockGate 的待解锁标记（语义 A：熄屏时启动器 UI 在前台才锁）。
    LaunchedEffect(screenWakeTick.value) {
        if (screenWakeTick.value > 0) {
            if (!settings.lockOnWake || overlays.modal.value is OverlayState.Setup) {
                LockGate.clearPending()
                return@LaunchedEffect
            }
            if (LockGate.isPending()) {
                lockUi.lockOpen.value = true
                lockUi.lockByWake.value = true
                lockUi.lockCount.value = 0
                lockUi.lockKey.value = -1
                lockUi.lockFade.value = false
                lockUi.unlockHoldCode.value = -1
                // 亮屏这一刻算一次输入：锁屏自动熄屏从亮屏开始计时，不沿用熄屏前的空闲时长。
                UiIdle.poke()
            }
        }
    }
    // 第 3 次按键后的淡出计时，结束后真正解锁。
    LaunchedEffect(lockUi.lockFade.value) {
        if (lockUi.lockFade.value) {
            delay(settings.lockFadeMs.coerceIn(150, 1200).toLong())
            // 只有解锁键在淡出结束时仍被按住（正常点按解锁早已松开），才需要挡它后续的
            // repeat/松开余波；否则解锁后的第一次方向/确认键会被误吞并只响一声提示音。
            val held = lockUi.unlockSilenceOnFade.value && lockUi.unlockHoldCode.value >= 0
            lockUi.lockOpen.value = false
            lockUi.lockCount.value = 0
            lockUi.lockKey.value = -1
            lockUi.lockFade.value = false
            lockUi.lockByWake.value = false
            LockGate.clearPending()
            lockUi.unlockSilence.value = held
            lockUi.unlockSilenceUntil.value = if (held) {
                android.os.SystemClock.uptimeMillis() + 1500
            } else 0L
            if (!held) lockUi.unlockHoldCode.value = -1
        }
    }
}

/** 把 AppRoot 的按键回调挂到 Activity 全局路由（KeyRouter）。 */
@Composable
internal fun AppKeyRouterEffect(
    handleKeyRef: Ref<(androidx.compose.ui.input.key.KeyEvent) -> Boolean>,
    homeShortPressRef: Ref<() -> Unit>,
    returnedFromGameRef: Ref<() -> Unit>,
) {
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
        KeyRouter.onReturnedFromGame = { returnedFromGameRef.value?.invoke() }
        KeyRouter.armed = true
        KeyLog.write("ui install h=${System.identityHashCode(mine)}")
        onDispose {
            val stillMine = KeyRouter.handler === mine
            KeyLog.write("ui dispose stillMine=$stillMine")
            if (stillMine) {
                KeyRouter.handler = null
                KeyRouter.homeShortPress = null
                KeyRouter.onReturnedFromGame = null
                KeyRouter.openSettings = null
                KeyRouter.armed = false
            }
        }
    }
}

/** 全局面板「系统设置」入口：刷新跳转回调并消费冷启动时的待处理请求。 */
@Composable
internal fun OpenSettingsEffect(pageState: MutableState<Page>, settingsUi: SettingsUiState) {
    KeyRouter.openSettings = {
        pageState.value = Page.SETTINGS
        settingsUi.setLevel.value = 0
        settingsUi.setIndex.value = 0
    }
    LaunchedEffect(Unit) {
        if (KeyRouter.pendingOpenSettings) {
            KeyRouter.pendingOpenSettings = false
            KeyRouter.openSettings?.invoke()
        }
    }
}

/** 性能监控 HUD 前台服务启停（跟随设置；仅 Root 增强已授权时启动）。 */
@Composable
internal fun PerfHudEffect(ctx: Context, settings: Settings, rootStatus: RootEnhance.Status) {
    LaunchedEffect(settings.perfHud, settings.rootEnhance, rootStatus) {
        PerfHudService.sync(ctx)
    }
}

/** 根布局焦点：首次进入请求焦点；弹层全部关闭后把焦点还给根布局。 */
@Composable
internal fun RootFocusEffect(fr: FocusRequester, overlaysGone: Boolean) {
    LaunchedEffect(Unit) {
        try {
            fr.requestFocus()
        } catch (e: Exception) {
        }
    }
    // Dialog 关掉后焦点可能留在系统窗口，等弹层全部退场再把焦点还给根布局。
    LaunchedEffect(overlaysGone) {
        if (overlaysGone) {
            delay(120)
            try {
                fr.requestFocus()
            } catch (e: Exception) {
            }
        }
    }
}

/** 每次换一屏更新弹层都从正文顶部开始看。 */
@Composable
internal fun UpdateScrollEffect(modal: OverlayState?, updScrollState: ScrollState) {
    val updCur = modal as? OverlayState.Update
    LaunchedEffect(updCur != null, updCur?.kind) {
        if (updCur != null) updScrollState.scrollTo(0)
    }
}

/**
 * 无操作自动熄屏：每秒看一次自上次输入过了多久。
 * 任务只在启动器或全局快速设置面板可见时运行（UiIdle.active）；
 * 锁屏界面也走同一个计时（亮屏时 LockEffects 会刷新 UiIdle.last）。
 */
@Composable
internal fun IdleSleepEffect(
    ctx: Context,
    settings: Settings,
) {
    LaunchedEffect(settings.sleepTimerSec) {
        while (true) {
            delay(1_000L)
            if (!UiIdle.active) continue
            val idle = android.os.SystemClock.uptimeMillis() - UiIdle.last
            if (idle >= settings.sleepTimerSec * 1000L && UiIdle.claimAutoSleep()) {
                // 进程内可能同时有多个 MainActivity 跑本效果；共用标记保证只发一次休眠，
                // 屏幕保持熄灭，直到用户亮屏（onResume / SCREEN_ON 会重新 poke 清标记）。
                val r = PowerCtl.sleep(ctx)
                if (r.isFailure) {
                    UiIdle.clearAutoSleep()
                    UiIdle.last = android.os.SystemClock.uptimeMillis()
                    toast(ctx, r.exceptionOrNull()?.message ?: "休眠失败")
                }
            }
        }
    }
}

/** 启动期 Root 增强探测、HOME 旁路监听开关与启动遮罩悬浮窗权限。 */
@Composable
internal fun RootStartupEffects(
    ctx: Context,
    settings: Settings,
    rootStatus: RootEnhance.Status,
) {
    // 启动时若开关开着，在后台探测一次 su（不阻塞界面）；关闭时完全不调用 su。
    // 运行中切换开关由设置页 handler 负责请求授权/清理状态，这里不再重复探测。
    LaunchedEffect(Unit) {
        if (settings.rootEnhance) {
            withContext(Dispatchers.IO) { RootEnhance.available() }
        }
    }
    // HOME 旁路监听依赖 root getevent：只在已授权时启动，关闭增强/未授权时停掉。
    LaunchedEffect(rootStatus) {
        if (rootStatus == RootEnhance.Status.GRANTED) {
            HomeKeyMonitor.start(ctx) {
                // 手柄按键测试页打开时 HOME 交给测试页捕获，不触发回主页。
                if (!PadKeyCapture.mounted) KeyRouter.homeShortPress?.invoke()
            }
        } else {
            HomeKeyMonitor.stop()
        }
    }
    // 有 Root 增强且已授权时自动打开启动遮罩的悬浮窗权限；没有则走窗口内遮罩兜底。
    LaunchedEffect(Unit) {
        LaunchCover.ensurePermission(ctx)
        withContext(Dispatchers.IO) { FrameGenManager.clearStaleWrap(ctx) }
    }
}

/** 音效槽位变化时重载。 */
@Composable
internal fun SfxReloadEffect(settings: Settings, sfx: Sfx) {
    LaunchedEffect(settings.sfxOn, settings.sfxMove, settings.sfxConfirm, settings.sfxBack, settings.sfxPack) {
        sfx.reload(settings)
    }
}

/** 组合层收起输入法（IMM + SoftwareKeyboardController 双保险）。 */
@Composable
internal fun rememberHideIme(ctx: Context): () -> Unit {
    val imeController = LocalSoftwareKeyboardController.current
    return {
        try {
            val imm = ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            val view = (ctx as? android.app.Activity)?.window?.decorView
            if (imm != null && view != null) {
                imm.hideSoftInputFromWindow(view.windowToken, 0)
            }
        } catch (_: Exception) {
        }
        try {
            imeController?.hide()
        } catch (_: Exception) {
        }
    }
}


/** 主题方案自动切换：跟随系统（切到系统主题模式）/ 日出日落（本地时间 06:30–18:30 浅色，其余深色）。 */
@Composable
internal fun ThemeAutoEffect(settings: Settings) {
    val mode = settings.presetAutoMode
    if (mode == 0) return
    LaunchedEffect(mode) {
        if (mode == 1) {
            if (Store.state.value.themeMode != ThemeMode.SYSTEM) {
                Store.update { it.copy(themeMode = ThemeMode.SYSTEM) }
            }
            return@LaunchedEffect
        }
        while (true) {
            val cal = java.util.Calendar.getInstance()
            val mins = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
            val day = mins in 390..1110
            val id = if (day) "light" else "dark"
            if (Store.state.value.activePresetId != id) {
                val p = THEME_PRESETS.firstOrNull { it.id == id }
                if (p != null) Store.update { p.apply(it) }
            }
            delay(60_000L)
        }
    }
}
