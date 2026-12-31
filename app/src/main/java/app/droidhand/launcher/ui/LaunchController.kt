package app.droidhand.launcher.ui

import android.content.Context
import app.droidhand.launcher.PerfHudService
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.AppList
import app.droidhand.launcher.data.AppShortcuts
import app.droidhand.launcher.data.Args
import app.droidhand.launcher.data.Caps
import app.droidhand.launcher.data.FrameGenManager
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameLauncher
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.Liveness
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.Resume
import app.droidhand.launcher.data.Running
import app.droidhand.launcher.data.ScanLog
import app.droidhand.launcher.data.SessionConflict
import app.droidhand.launcher.data.SessionGuard
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.SteamList
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.effectiveDark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 主页 / 资料库启动控制器：宿主选择、启动遮罩、游戏/应用/串流启动、唤醒等待。
 * 对启动遮罩和读秒任务的写入直接落到 LaunchUiState，设置读取用 Store.state.value 快照。
 */
internal class LaunchController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val launch: LaunchUiState,
    private val library: LibraryUiState,
    private val overlays: OverlayUiState,
) {
    /** 取消尚未发出的启动（遮罩键盘/触摸取消、生命周期暂停统一入口）。 */
    fun cancelPendingLaunch() {
        launch.launchJob.value?.cancel()
        launch.launchJob.value = null
        launch.launchOverlay.value = null
        LaunchCover.dismiss()
        FrameGenManager.stop("cancel-launch", ctx)
    }

    /** 1.0.289：启动失败弹窗（明确原因 + 后续入口）。 */
    fun showLaunchFail(title: String, reason: String) {
        launch.launchOverlay.value = null
        overlays.modal.value = OverlayState.LaunchFail(title, reason)
    }

    /** 启动本地宿主游戏：先把启动遮罩亮起来，插帧准备放到遮罩下（IO 线程）再做。 */
    fun startGame(e: GameEntry, host: Host) {
        // 全局开启插帧时，即使该游戏单独设为关闭也预加载 hook（mult=1 透传），以便局内热切回开启。
        val needPrep = FrameGenManager.shouldPrepare(host.packages, e.key, Store.state.value)
        startGameNow(e, host, needPrep)
    }

    /** 真正启动一次：先亮启动遮罩，停留一小段让用户看清，再把游戏交给宿主。 */
    private fun startGameNow(e: GameEntry, host: Host, needPrep: Boolean) {
        sfx.play(Slot.LAUNCH)
        val s = Store.state.value
        val state = LaunchOverlayState(
            e.name, s.covers[e.key] ?: e.iconPath, host.label, "按 B 取消启动",
        )
        // 所有游戏宿主（Peanuts / Banana / Eden）都通过系统级悬浮遮罩把宿主启动期盖住，
        // 直到游戏首帧或宿主回到需要用户操作的页面；没有悬浮窗权限时回退窗口内遮罩。
        if (LaunchCover.show(
                ctx,
                LaunchCoverSpec(
                    name = state.name,
                    cover = state.cover,
                    hostLabel = host.label,
                    cancelHint = state.cancelHint,
                    dark = s.effectiveDark(ctx),
                    pureBlack = s.effectiveDark(ctx) && s.pureBlack,
                    themeSpec = s.toThemeSpec(),
                    launchBgMode = s.launchBgMode,
                    launchRadius = s.launchRadius,
                    launchName = s.launchName,
                    launchHost = s.launchHost,
                    launchCancel = s.launchCancel,
                    launchRing = s.launchRing,
                    launchBlur = s.launchBlur,
                    uiScale = s.uiScale,
                    fontScale = s.fontScale,
                ),
                onCancel = { cancelPendingLaunch() },
            )
        ) {
            launch.launchJob.value?.cancel()
            launch.launchJob.value = null
            launch.launchOverlay.value = null
            if (needPrep) {
                launch.launchJob.value = scope.launch {
                    // 插帧准备（root 拷文件 / NPU 自检 / force-stop 宿主 / setprop）耗时较长，
                    // 放在遮罩亮起之后；取消启动时补一次 stop，清掉可能残留的 wrap 属性。
                    val prepared = try {
                        withContext(Dispatchers.IO) {
                            FrameGenManager.prepareForLaunch(ctx, host.packages, e.titleId, e.key)
                        }
                    } catch (ce: CancellationException) {
                        FrameGenManager.stop("cancel-launch", ctx)
                        throw ce
                    }
                    if (!isActive) {
                        FrameGenManager.stop("cancel-launch", ctx)
                        return@launch
                    }
                    if (!prepared && FrameGenManager.resolveMode(Store.state.value, e.key) != 0) {
                        toast(ctx, "前端插帧未就绪（需增强功能与 DroidHand/Lossless.dll），本次直接启动")
                    }
                    launch.launchJob.value = null
                    withContext(Dispatchers.Main.immediate) { launchHost(e, host, watchCover = true) }
                }
            } else {
                launchHost(e, host, watchCover = true)
            }
            return
        }
        launch.launchJob.value?.cancel()
        launch.launchOverlay.value = state
        launch.launchJob.value = scope.launch {
            // 先让遮罩真正画到屏幕上并停留约 0.3s（宿主起得快时否则一帧都看不到）；
            // 之后把 intent 发出去，遮罩留着替启动器窗口挡到宿主接管（ON_STOP）。
            delay(300)
            if (needPrep) {
                val prepared = try {
                    withContext(Dispatchers.IO) {
                        FrameGenManager.prepareForLaunch(ctx, host.packages, e.titleId, e.key)
                    }
                } catch (ce: CancellationException) {
                    FrameGenManager.stop("cancel-launch", ctx)
                    throw ce
                }
                if (!isActive) {
                    FrameGenManager.stop("cancel-launch", ctx)
                    return@launch
                }
                if (!prepared && FrameGenManager.resolveMode(Store.state.value, e.key) != 0) {
                    toast(ctx, "前端插帧未就绪（需增强功能与 DroidHand/Lossless.dll），本次直接启动")
                }
            }
            launch.launchJob.value = null
            launchHost(e, host, watchCover = false)
        }
    }

    /** 遮罩已经亮起时把游戏交给宿主；失败弹 LaunchFail。 */
    private fun launchHost(e: GameEntry, host: Host, watchCover: Boolean) {
        val cur = Store.state.value
        val userArgs = Args.resolve(cur.gameArgs[e.key], cur.hostArgs[host.id])
        SessionConflict.noteOwnLaunch(host.packages)
        // 启动宿主前就压低启动器/HUD 进程的 oom 优先级，避免游戏加载时的 LMK 连带杀掉 HUD。
        PerfHudService.protectForGame(ctx)
        if (GameLauncher.launch(ctx, e, host, userArgs)) {
            Store.markPlayed(e)
            Store.noteLaunch(e.key)
            Store.markRunning(e.key, host.packages, e.name)
            Liveness.launched()
            FrameGenManager.onGameLaunched(ctx, host.packages, e.titleId, gameKey = e.key)
            if (watchCover) LaunchCover.watch(ctx, host.packages, e.titleId, host.firstFrameProbe)
        } else {
            LaunchCover.dismiss()
            FrameGenManager.stop("launch-fail", ctx)
            val why = GameLauncher.lastError
            showLaunchFail(
                "启动失败",
                "「${e.name}」交给 ${host.label} 启动失败：${why?.take(160) ?: "宿主没有接住启动请求"}"
            )
        }
    }

    /** 解析这台机器上该用哪个宿主；被拦下的情况这里已经弹过提示，返回 null。 */
    fun hostFor(e: GameEntry): Host? {
        val s = Store.state.value
        val manual = s.hostOverride[e.key] != null
        // 自动归属：目录优先（Peanuts / Banana / Eden），其次标准 Switch 容器 + 已装 Eden，最后旧标题 ID 规则；
        // 手动指定的宿主仍然最优先。
        val wanted = if (manual) s.hostOf(e) else {
            Host.defaultFor(e.path, e.titleId, e.format, Host.installed(ctx))
        }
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
        val host = when {
            Caps.canLaunch(e, base) -> base
            manual -> base
            else -> Host.installed(ctx).firstOrNull { Caps.prefers(e, it) }
                ?: Host.installed(ctx).firstOrNull { Caps.canLaunch(e, it) }
        }
        when {
            host == null -> {
                showLaunchFail("没有可用的宿主", "已安装的宿主都不支持打开 ${e.format.label} 文件。请在「设置 → 游戏与宿主」检查已装宿主，或把游戏放到对应宿主目录。")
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
        if (e.path.isNotBlank() && !File(e.path).exists()) {
            showLaunchFail("找不到游戏文件", "「${e.name}」的文件已经不在原来的位置（可能被移动或删除了）：${e.path}\n请回到主页重新扫描，或检查扫描目录。")
            return
        }
        val host = hostFor(e) ?: return
        val running = SessionConflict.activeRunning(ctx)
        // P4-2：这一局就是本机正在跑的那一个 → 把它的任务栈提上来，不重启。
        // 只有真找到它的任务才算数；进程已被杀 / 任务已被清时 Resume 返回 false，照旧启动。
        if (running?.key == e.key) {
            sfx.play(Slot.LAUNCH)
            PerfHudService.protectForGame(ctx)
            scope.launch {
                val back = withContext(Dispatchers.IO) { Resume.bringToFront(ctx, host) }
                if (back) {
                    val sNow = Store.state.value
                    val fgOn = FrameGenManager.supports(host.packages) &&
                        FrameGenManager.resolveMode(sNow, e.key) != 0
                    val wantHook = FrameGenManager.shouldPrepare(host.packages, e.key, sNow)
                    var hookAlive: Boolean? = null
                    if (wantHook) {
                        // 回到前台后确认原 Peanuts 进程里的 hook 真的还在渲染（stats 有刷新）；
                        // 若进程被杀/任务被重新拉起而没有注入：开启态结束它并走完整启动重新准备，
                        // 关闭态（预加载透传）只记录 hook 不在，局内再切换时如实提示下次启动生效。
                        val alive = withContext(Dispatchers.IO) { FrameGenManager.hookRenderingAfterResume() }
                        KeyLog.write("resume hookRendering=$alive")
                        hookAlive = alive
                        if (fgOn && !alive) {
                            withContext(Dispatchers.IO) { SessionGuard.stopAndWait(ctx, host.packages) }
                            startGame(e, host)
                            return@launch
                        }
                    }
                    SessionGuard.mark(ctx, host.packages, "emu")
                    Liveness.launched()
                    FrameGenManager.onGameLaunched(
                        ctx, host.packages, e.titleId,
                        resumed = true, gameKey = e.key, hookAlive = hookAlive,
                    )
                    if (hookAlive == true) {
                        // 在启动器里改过全局/该游戏的插帧设置时，回到游戏立即同步 config。
                        withContext(Dispatchers.IO) { FrameGenManager.applyLiveConfig(ctx) }
                    }
                } else {
                    startGame(e, host)
                }
            }
            return
        }
        // 换游戏：这一局还没退出就要被顶掉，先问一句。
        // 判死交给存活检测，这里只要「有记录」就提示——宁可多问一次，也别默默把没存档的进度删了。
        if (running != null) {
            overlays.modal.value = OverlayState.SwitchAsk(
                fromName = runningName(running),
                target = SwitchTarget.Game(e),
                sel = 0,
            )
            return
        }
        startGame(e, host)
    }

    /** 当前运行记录的可读名字（优先用启动时记下的 label，旧记录回退查表）。 */
    private fun runningName(run: Running): String = run.label.ifBlank {
        library.games.value.firstOrNull { it.key == run.key }?.name
            ?: library.apps.value.firstOrNull { it.key == run.key }?.label
            ?: "另一个游戏"
    }

    private fun isHostAppPackage(pkg: String): Boolean =
        Host.ALL.any { pkg in it.packages } || SteamList.isHostPackage(pkg) || MoonlightList.isHostPackage(pkg)

    /** AppInfo 是否属于「会占一局游戏」的启动：DroidDeck 游戏、Moonlight、安卓游戏/模拟器/宿主 App。 */
    private fun affectsSession(a: AppInfo): Boolean =
        a.isSteam || a.isMoonlight || isHostAppPackage(a.pkg)

    /** 换游戏确认框的「关闭并开始」：结束上一局后启动目标。弹窗按钮和手柄 A 键共用。 */
    fun confirmSwitch() {
        val m = overlays.modal.value as? OverlayState.SwitchAsk ?: return
        val target = m.target
        sfx.play(Slot.CONFIRM)
        overlays.modal.value = null
        scope.launch {
            // 宿主同一时刻通常只跑一个游戏：先把上一局的进程结束、并等它真的
            // 从 /proc 里消失，否则 am start 只会把旧的那一局顶回前台，新游戏起不来。
            val prev = SessionConflict.activeRunning(ctx)
            if (prev != null && prev.key != target.key) {
                val done = SessionGuard.stopAndWait(ctx, prev.pkgs)
                if (!done) toast(ctx, "没能结束上一个游戏，启动可能失败")
            }
            when (target) {
                is SwitchTarget.Game -> {
                    val host = hostFor(target.entry) ?: return@launch
                    startGame(target.entry, host)
                }
                is SwitchTarget.App -> performLaunchApp(target.app)
                is SwitchTarget.Stream -> performLaunchStreamHost(target.host)
                is SwitchTarget.AppShortcut -> performLaunchAppShortcut(
                    target.app, target.shortcutId, target.shortcutName,
                )
            }
        }
    }

    /** 启动应用的快捷方式（应用「管理」栏里的应用快捷方式）：同样先过单局闸门。 */
    fun launchAppShortcut(a: AppInfo, shortcutId: String, shortcutLabel: String) {
        val running = SessionConflict.activeRunning(ctx)
        if (affectsSession(a) && running != null && running.key != a.key) {
            overlays.modal.value = OverlayState.SwitchAsk(
                fromName = runningName(running),
                target = SwitchTarget.AppShortcut(a, shortcutId, shortcutLabel),
            )
            return
        }
        performLaunchAppShortcut(a, shortcutId, shortcutLabel)
    }

    private fun performLaunchAppShortcut(a: AppInfo, shortcutId: String, shortcutLabel: String) {
        if (affectsSession(a)) PerfHudService.protectForGame(ctx)
        var ok = AppShortcuts.start(ctx, a.pkg, shortcutId)
        if (!ok) {
            // 快捷方式可能已被应用更新移除，或本机不是默认桌面：回退为直接打开应用。
            toast(ctx, "快捷方式「$shortcutLabel」不可用，已改为打开「${a.label}」")
            ok = AppList.launch(ctx, a.pkg)
        } else {
            SessionGuard.mark(ctx, listOf(a.pkg), "app")
        }
        if (!ok) {
            FrameGenManager.stop("launch-fail", ctx)
            toast(ctx, "打不开这个软件")
            return
        }
        Store.markPlayedKey(a.key)
        Store.noteLaunch(a.key)
        val hostPkgs = when {
            a.isSteam -> listOfNotNull(SteamList.host(ctx))
            isHostAppPackage(a.pkg) -> listOf(a.pkg)
            else -> emptyList()
        }
        if (hostPkgs.isNotEmpty()) {
            SessionConflict.noteOwnLaunch(hostPkgs)
            if (a.isSteam) SessionGuard.mark(ctx, hostPkgs, "app")
            Store.markRunning(a.key, hostPkgs, a.label)
            Liveness.launched()
            FrameGenManager.onGameLaunched(ctx, hostPkgs)
        }
    }

    /** 启动一个 AppInfo：普通应用/宿主 App/DroidDeck 游戏/Moonlight 串流；先过单局闸门。 */
    fun launchApp(a: AppInfo) {
        if (!affectsSession(a)) {
            performLaunchApp(a)
            return
        }
        val running = SessionConflict.activeRunning(ctx)
        if (running != null && running.key != a.key) {
            overlays.modal.value = OverlayState.SwitchAsk(
                fromName = runningName(running),
                target = SwitchTarget.App(a),
            )
            return
        }
        performLaunchApp(a)
    }

    /** 真正启动 AppInfo（已经过单局闸门，不再提示）。 */
    private fun performLaunchApp(a: AppInfo) {
        if (!a.isMoonlight && Store.state.value.frameGenMode != 0 && a.pkg == FrameGenManager.PEANUTS_PKG) {
            launch.launchJob.value?.cancel()
            launch.launchJob.value = null
            launch.launchJob.value = scope.launch {
                val prepared = try {
                    withContext(Dispatchers.IO) {
                        FrameGenManager.prepareForLaunch(ctx, listOf(a.pkg), null)
                    }
                } catch (ce: CancellationException) {
                    FrameGenManager.stop("cancel-launch", ctx)
                    throw ce
                }
                if (!isActive) {
                    FrameGenManager.stop("cancel-launch", ctx)
                    return@launch
                }
                if (!prepared) toast(ctx, "前端插帧未就绪（需增强功能与 DroidHand/Lossless.dll），本次直接启动")
                launch.launchJob.value = null
                withContext(Dispatchers.Main.immediate) { performLaunchAppNow(a) }
            }
            return
        }
        performLaunchAppNow(a)
    }

    private fun performLaunchAppNow(a: AppInfo) {
        if (!a.isMoonlight) {
            if (affectsSession(a)) PerfHudService.protectForGame(ctx)
            if (!AppList.launch(ctx, a.pkg)) {
                FrameGenManager.stop("launch-fail", ctx)
                toast(ctx, "打不开这个软件")
            } else {
                // 普通应用 / DroidDeck Steam 游戏也记最近游玩与时长，统计口径与主页一致。
                Store.markPlayedKey(a.key)
                Store.noteLaunch(a.key)
                val hostPkgs = when {
                    a.isSteam -> listOfNotNull(SteamList.host(ctx))
                    isHostAppPackage(a.pkg) -> listOf(a.pkg)
                    else -> emptyList()
                }
                if (hostPkgs.isNotEmpty()) {
                    SessionConflict.noteOwnLaunch(hostPkgs)
                    if (a.isSteam) SessionGuard.mark(ctx, hostPkgs, "app")
                    Store.markRunning(a.key, hostPkgs, a.label)
                    Liveness.launched()
                    FrameGenManager.onGameLaunched(ctx, hostPkgs)
                }
            }
            return
        }
        sfx.play(Slot.LAUNCH)
        val s = Store.state.value
        val cover = s.covers[a.key] ?: a.artPath
        val hostLabel = listOfNotNull("Moonlight", a.moonlightHostName?.takeIf { it.isNotBlank() })
            .joinToString(" · ")
        val state = LaunchOverlayState(a.label, cover, hostLabel, "按 B 取消启动")
        val spec = LaunchCoverSpec(
            name = a.label,
            cover = cover,
            hostLabel = hostLabel,
            cancelHint = state.cancelHint,
            dark = s.effectiveDark(ctx),
            pureBlack = s.effectiveDark(ctx) && s.pureBlack,
            themeSpec = s.toThemeSpec(),
            launchBgMode = s.launchBgMode,
            launchRadius = s.launchRadius,
            launchName = s.launchName,
            launchHost = s.launchHost,
            launchCancel = s.launchCancel,
            launchRing = s.launchRing,
            launchBlur = s.launchBlur,
            uiScale = s.uiScale,
            fontScale = s.fontScale,
        )
        val streamPkgs = listOfNotNull(a.moonlightPkg, MoonlightList.installedPackage(ctx)).ifEmpty { listOf("com.limelight") }
        if (LaunchCover.show(ctx, spec, onCancel = { cancelPendingLaunch() })) {
            launch.launchJob.value?.cancel()
            launch.launchJob.value = null
            launch.launchOverlay.value = null
            launch.launchJob.value = scope.launch {
                delay(250)
                launch.launchJob.value = null
                SessionConflict.noteOwnLaunch(streamPkgs)
                if (AppList.launch(ctx, a.pkg)) {
                    recordMoonlightLaunch(a)
                    LaunchCover.watchStream(ctx, streamPkgs)
                } else {
                    LaunchCover.dismiss()
                    showLaunchFail("启动失败", "打不开「${a.label}」：Moonlight 未安装或没有接住请求")
                }
            }
            return
        }
        // 没有悬浮窗权限时回退到启动器自己的窗口内遮罩。
        launch.launchJob.value?.cancel()
        launch.launchOverlay.value = state
        launch.launchJob.value = scope.launch {
            delay(300)
            launch.launchJob.value = null
            SessionConflict.noteOwnLaunch(streamPkgs)
            if (AppList.launch(ctx, a.pkg)) {
                recordMoonlightLaunch(a)
            } else {
                launch.launchOverlay.value = null
                showLaunchFail("启动失败", "打不开「${a.label}」：Moonlight 未安装或没有接住请求")
            }
        }
    }

    /** 启动一台 Moonlight 主机的 Desktop 串流（设备磁贴点击 / 唤醒后自动调用）；先过单局闸门。 */
    fun launchStreamHost(host: MoonlightList.Host) {
        val running = SessionConflict.activeRunning(ctx)
        if (running != null && running.key != host.key) {
            overlays.modal.value = OverlayState.SwitchAsk(
                fromName = runningName(running),
                target = SwitchTarget.Stream(host),
            )
            return
        }
        performLaunchStreamHost(host)
    }

    /** 真正启动 Moonlight 主机串流（已经过单局闸门，不再提示）。 */
    private fun performLaunchStreamHost(host: MoonlightList.Host) {
        sfx.play(Slot.LAUNCH)
        PerfHudService.protectForGame(ctx)
        val s = Store.state.value
        // 加载页使用当前树屋封面（在线白天 / 离线夜晚），和主页磁贴保持一致。
        val cover = streamCoverFile(ctx, host.online)
        val state = LaunchOverlayState(host.label, cover, "Moonlight 串流", "按 B 取消启动")
        val spec = LaunchCoverSpec(
            name = host.label,
            cover = cover,
            hostLabel = "Moonlight 串流",
            cancelHint = state.cancelHint,
            dark = s.effectiveDark(ctx),
            pureBlack = s.effectiveDark(ctx) && s.pureBlack,
            themeSpec = s.toThemeSpec(),
            launchBgMode = s.launchBgMode,
            launchRadius = s.launchRadius,
            launchName = s.launchName,
            launchHost = s.launchHost,
            launchCancel = s.launchCancel,
            launchRing = s.launchRing,
            launchBlur = s.launchBlur,
            uiScale = s.uiScale,
            fontScale = s.fontScale,
        )
        val streamPkgs = listOf(MoonlightList.installedPackage(ctx) ?: "com.limelight")
        if (LaunchCover.show(ctx, spec, onCancel = { cancelPendingLaunch() })) {
            launch.launchJob.value?.cancel()
            launch.launchJob.value = null
            launch.launchOverlay.value = null
            launch.launchJob.value = scope.launch {
                delay(250)
                launch.launchJob.value = null
                val (h, appId) = resolveDesktopApp(ctx, host)
                if (appId == null) {
                    LaunchCover.dismiss()
                    showLaunchFail("找不到 Desktop 应用", "请到 主机管理 → 打开 Moonlight 应用列表，让 Moonlight 拉取一次应用列表后重试")
                } else {
                    SessionConflict.noteOwnLaunch(streamPkgs)
                    if (MoonlightList.launchDesktop(ctx, h, appId)) {
                        Store.markPlayedKey(host.key)
                        Store.noteLaunch(host.key)
                        Store.markRunning(host.key, streamPkgs, host.label)
                        Liveness.launched()
                        LaunchCover.watchStream(ctx, streamPkgs)
                    } else {
                        LaunchCover.dismiss()
                        showLaunchFail("启动失败", "打不开串流：Moonlight 未安装或没有接住请求")
                    }
                }
            }
            return
        }
        // 没有悬浮窗权限时回退到启动器自己的窗口内遮罩。
        launch.launchJob.value?.cancel()
        launch.launchOverlay.value = state
        launch.launchJob.value = scope.launch {
            delay(300)
            launch.launchJob.value = null
            val (h, appId) = resolveDesktopApp(ctx, host)
            if (appId == null) {
                launch.launchOverlay.value = null
                showLaunchFail("找不到 Desktop 应用", "请到 主机管理 → 打开 Moonlight 应用列表，让 Moonlight 拉取一次应用列表后重试")
            } else {
                SessionConflict.noteOwnLaunch(streamPkgs)
                if (MoonlightList.launchDesktop(ctx, h, appId)) {
                    Store.markPlayedKey(host.key)
                    Store.noteLaunch(host.key)
                    Store.markRunning(host.key, streamPkgs, host.label)
                    Liveness.launched()
                } else {
                    launch.launchOverlay.value = null
                    showLaunchFail("启动失败", "打不开串流：Moonlight 未安装或没有接住请求")
                }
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
        val s = Store.state.value
        val url = s.remoteWakeUrl
        val token = s.remoteWakeToken
        launch.wakeWaitJob.value?.cancel()
        launch.wakeWaitJob.value = scope.launch {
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
}