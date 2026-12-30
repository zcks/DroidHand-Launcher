package app.droidhand.launcher.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.AppList
import app.droidhand.launcher.data.Caps
import app.droidhand.launcher.data.FrameGenManager
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameIntro
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.LibKind
import app.droidhand.launcher.data.kindOf
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.RootCapability
import app.droidhand.launcher.data.RootEnhance
import app.droidhand.launcher.data.SaveBackup
import app.droidhand.launcher.data.SessionGuard
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.StorageUsage
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * 软件信息弹层 / 存档与数据 / 清理与卸载确认 / 自更新控制器。
 * 跨域动作直接复用已抽出的 LibraryController / LaunchController / PickerController。
 */
internal class InfoController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val pageState: MutableState<Page>,
    private val library: LibraryUiState,
    private val overlays: OverlayUiState,
    private val picker: PickerUiState,
    private val libCtrl: LibraryController,
    private val launchCtrl: LaunchController,
    private val pickerCtrl: PickerController,
) {
    /** 主页当前排序（moveHomeOrder 以显示顺序落成 homeOrder）。 */
    var homeTilesProvider: () -> List<HomeTile> = { emptyList() }

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /** The 软件信息 sheet shows a short blurb pulled from the web, cached by ROM path. */
    fun scrapeIntro(g: GameEntry, force: Boolean = false) {
        // 「联网获取简介」关着时只拦自动查询；用户在游戏信息里手动点「获取简介」仍可用。
        val s = Store.state.value
        if (!force && (!s.netIntro || GameIntro.decode(s.descriptions[g.key]) != null)) return
        overlays.infoBusy.value = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { GameIntro.fetch(g.name, g.altName) }
            if (result != null) {
                Store.update { it.copy(descriptions = it.descriptions + (g.key to GameIntro.encode(result.text))) }
            }
            overlays.infoBusy.value = false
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
    private fun statsSize(pkg: String): String? = try {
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
    private fun queryAppSize(pkg: String) {
        overlays.appSize.value = null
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
            if (overlays.modal.value.infoAppSheet()?.app?.pkg != pkg) return@launch
            overlays.appSize.value = when {
                out == null -> "无权限读取（需开启增强功能）"
                else -> {
                    val kb = out.lineSequence()
                        .mapNotNull { it.trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull() }
                        .firstOrNull()
                    if (kb != null) StorageUsage.fmtBytes(kb * 1024L) else "无法读取"
                }
            }
        }
    }

    /** 1.0.289：异步算存档大小 + 是否有备份（给「保管保存数据」行显示）。 */
    fun refreshSaveInfo(g: GameEntry) {
        overlays.saveSizeText.value = null
        val tid = g.titleId
        val host = Store.state.value.hostOf(g)
        if (tid == null) {
            overlays.saveHasBackup.value = false
            overlays.saveSizeText.value = "—"
            return
        }
        scope.launch {
            val (bytes, hasBackup) = withContext(Dispatchers.IO) {
                SaveBackup.size(host, tid) to (SaveBackup.latestBackup(host, tid) != null)
            }
            if (overlays.modal.value.infoGameSheet()?.game?.key == g.key) {
                overlays.saveSizeText.value = SaveBackup.sizeText(bytes)
                overlays.saveHasBackup.value = hasBackup
            }
        }
    }

    fun openSoftwareInfo(g: GameEntry) {
        sfx.play(Slot.CONFIRM)
        overlays.modal.value = OverlayState.InfoGame(game = g, level = 0, menu = 0, row = 0)
        scrapeIntro(g)
        refreshSaveInfo(g)
    }

    /** 1.0.289：主页手动排序（移到最前 / 上移 / 下移）：把当前显示顺序落成 homeOrder 再调整。 */
    private fun moveHomeOrder(g: GameEntry, action: String) {
        val cur = homeTilesProvider().filterIsInstance<HomeTile.Game>().map { it.e.key }.toMutableList()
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
        overlays.modal.value = OverlayState.InfoApp(app = a, level = 0, menu = 0, row = 0)
        if (!a.isSteam && !a.isMoonlight) queryAppSize(a.pkg)
    }

    /** 「管理」栏的前端插帧模式：跟随全局 → 关闭 → 补帧到 60 → 2x → 跟随全局。 */
    private fun cycleFrameGenMode(g: GameEntry) {
        val cur = FrameGenManager.modeOverride(Store.state.value, g.key)
        val next: Int? = when (cur) {
            null -> FrameGenManager.MODE_OFF
            FrameGenManager.MODE_OFF -> FrameGenManager.MODE_TARGET
            FrameGenManager.MODE_TARGET -> FrameGenManager.MODE_FIXED
            else -> null
        }
        Store.update { s ->
            val m = s.frameGenModeByGame.toMutableMap()
            if (next == null) m.remove(g.key) else m[g.key] = next.toString()
            s.copy(frameGenModeByGame = m)
        }
        val live = FrameGenManager.activeGameKey(ctx) == g.key && FrameGenManager.canLiveUpdate(ctx)
        if (live) scope.launch(Dispatchers.IO) { FrameGenManager.applyLiveConfig(ctx) }
        sfx.play(Slot.MOVE)
        if (next == null) {
            val now = Store.state.value
            toast(ctx, "前端插帧：已恢复跟随全局（${FrameGenManager.modeLabel(now.frameGenMode)}）" + if (live) "（局内立即生效）" else "")
        } else {
            toast(ctx, "前端插帧：${FrameGenManager.modeLabel(next)}" + if (live) "（局内立即生效）" else "（该游戏下次启动生效）")
        }
    }

    /** 「管理」栏的插帧适配画面：跟随全局 → 预设 → 720p → 900p → 1080p → 跟随全局。 */
    private fun cycleFrameGenPreset(g: GameEntry) {
        val cur = Store.state.value.frameGenPresetByGame[g.key]?.trim()?.toIntOrNull()
        val next: Int? = when (cur) {
            null -> 0
            0 -> 1
            1 -> 2
            2 -> 3
            else -> null
        }
        Store.update { s ->
            val m = s.frameGenPresetByGame.toMutableMap()
            if (next == null) m.remove(g.key) else m[g.key] = next.toString()
            s.copy(frameGenPresetByGame = m)
        }
        sfx.play(Slot.MOVE)
        if (next == null) {
            val now = Store.state.value
            toast(ctx, "已恢复跟随全局：${FrameGenManager.presetLabel(now.frameGenPreset)}")
        } else {
            toast(
                ctx,
                "插帧适配画面：${FrameGenManager.presetLabel(next)} — ${FrameGenManager.presetDesc(next)}（下次启动游戏生效）"
            )
        }
    }

    /** 进入主页管理页，B 返回打开菜单的页面（主页 / 资料库）。 */
    private fun openPin(item: LibItem) {
        val backTo = if (pageState.value == Page.HOME) Page.HOME else Page.LIBRARY
        overlays.modal.value = null
        libCtrl.openPinScreen(item, backTo)
    }

    /** A/确认 on a row of the app sheet. */
    fun activateAppInfoRow(index: Int) {
        val cur = overlays.modal.value as? OverlayState.InfoApp ?: return
        val a = cur.app
        sfx.play(Slot.CONFIRM)
        val row = appInfoRows(
            cur.menu, a, libCtrl.isOnHome(LibItem.App(a)), ctx, Store.state.value, overlays.appSize.value,
            hasCover = Store.state.value.covers.containsKey(a.key)
        ).getOrNull(index)
        val rowId = row?.id
        if (rowId != null && rowId.startsWith("shortcut:")) {
            launchCtrl.launchAppShortcut(a, rowId.removePrefix("shortcut:"), row.label)
            return
        }
        when (rowId) {
            "open" -> {
                launchCtrl.launchApp(a)
            }
            "update" -> {
                toast(ctx, "请在 DroidDeck / Steam 客户端里更新游戏")
            }
            "move_kind" -> {
                val item = LibItem.App(a)
                val curKind = Store.state.value.kindOf(item)
                libCtrl.setKind(item, if (curKind == LibKind.GAME) LibKind.APP else LibKind.GAME)
            }
            "pin" -> openPin(LibItem.App(a))
            "cover" -> {
                overlays.modal.value = null
                picker.pendingCover.value = a.key
                pickerCtrl.open("cover")
            }
            "cover_clear" -> {
                Store.update { it.copy(covers = it.covers - a.key) }
                overlays.modal.value = cur.copy(row = 0)
                toast(ctx, "已恢复应用图标")
            }
            "rename" -> {
                overlays.modal.value = OverlayState.Rename(field = "app_rename", draft = a.label, under = cur)
            }
            "sysinfo" -> {
                runCatching {
                    ctx.startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:${a.pkg}")
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure { toast(ctx, "打不开系统应用信息") }
            }
            "uninstall" -> {
                if (!RootEnhance.uiReady()) {
                    toast(ctx, "卸载软件：${RootCapability.requirement()}")
                } else {
                    // 取消 starts focused.
                    overlays.modal.value = OverlayState.Uninstall(index = 0, app = a, under = cur)
                }
            }
            "root_only" -> toast(ctx, "清除数据 / 卸载软件：${RootCapability.requirement()}")
            else -> Unit
        }
    }

    /** The 卸载 dialog's button: one root `pm uninstall`, then sweep the dead tile away. */
    fun confirmUninstall() {
        val m = overlays.modal.value as? OverlayState.Uninstall ?: return
        val a = m.app ?: return
        sfx.play(Slot.CONFIRM)
        overlays.modal.value = m.under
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
            library.apps.value = fresh
            if ((overlays.modal.value as? OverlayState.InfoApp)?.app?.key == a.key) {
                overlays.modal.value = null
            }
            toast(ctx, "已卸载「${a.label}」")
        }
    }

    /** A/确认 on a row of the right-hand column. */
    /** 「管理」栏的插帧引擎：跟随全局 → LSFG 3.1 → LSFG 4.0 → 跟随全局。 */
    private fun cycleFrameGenEngine(g: GameEntry) {
        val cur = FrameGenManager.engineOverride(Store.state.value, g.key)
        val next: Int? = when (cur) {
            null -> FrameGenManager.ENGINE_LSFG3
            FrameGenManager.ENGINE_LSFG3 -> FrameGenManager.ENGINE_LSFG4
            else -> null
        }
        Store.update { s ->
            val m = s.frameGenEngineByGame.toMutableMap()
            if (next == null) m.remove(g.key) else m[g.key] = next.toString()
            s.copy(frameGenEngineByGame = m)
        }
        val live = FrameGenManager.activeGameKey(ctx) == g.key && FrameGenManager.canLiveUpdate(ctx)
        if (live) scope.launch(Dispatchers.IO) { FrameGenManager.applyLiveConfig(ctx) }
        sfx.play(Slot.MOVE)
        if (next == null) {
            val now = Store.state.value
            toast(ctx, "插帧引擎：已恢复跟随全局（${FrameGenManager.engineLabel(now.frameGenEngine)}）" + if (live) "（局内立即生效）" else "")
        } else {
            toast(ctx, "插帧引擎：${FrameGenManager.engineLabel(next)}" + if (live) "（局内立即生效）" else "（该游戏下次启动生效）")
        }
    }

    fun activateInfoRow(index: Int) {
        val cur = overlays.modal.value as? OverlayState.InfoGame ?: return
        val g = cur.game
        sfx.play(Slot.CONFIRM)
        val s = Store.state.value
        val onHome = libCtrl.isOnHome(LibItem.Game(g))
        val rows = infoRows(
            cur.menu, g, s,
            GameIntro.decode(s.descriptions[g.key]), overlays.infoBusy.value, onHome,
            overlays.saveSizeText.value, overlays.saveHasBackup.value
        )
        when (rows.getOrNull(index)?.id) {
            "name" -> {
                overlays.modal.value = OverlayState.Rename(field = "", draft = g.name, under = cur)
            }
            // 「重新搜刮介绍」：用户手动点，即使「联网获取简介」关了也允许（force = true）。
            "intro" -> scrapeIntro(g, force = true)
            "cover" -> {
                overlays.modal.value = null
                picker.pendingCover.value = g.key
                pickerCtrl.open("cover")
            }
            "host_auto" -> {
                Store.update { it.copy(hostOverride = it.hostOverride - g.key) }
                toast(ctx, "已恢复自动宿主：${Store.state.value.hostOf(g).short}")
            }
            "frame_mode" -> cycleFrameGenMode(g)
            "frame_preset" -> cycleFrameGenPreset(g)
            "frame_engine" -> cycleFrameGenEngine(g)
            "move_kind" -> {
                val item = LibItem.Game(g)
                val curKind = Store.state.value.kindOf(item)
                libCtrl.setKind(item, if (curKind == LibKind.GAME) LibKind.APP else LibKind.GAME)
            }
            "pin" -> openPin(LibItem.Game(g))
            "detail" -> {
                library.detailBackToInfo.value = cur
                overlays.modal.value = null
                libCtrl.openDetail(g)
            }
            "eshop" -> openWebSearch(g.name)
            "path" -> toast(ctx, g.path)
            "version" -> toast(ctx, "当前版本 " + (g.version ?: "1.0.0"))
            "size" -> toast(ctx, "软件大小 " + g.sizeBytes / 1024 / 1024 + " MB")
            "home_toggle" -> {
                libCtrl.toggleHome(LibItem.Game(g))
                if (overlays.modal.value is OverlayState.InfoGame) overlays.modal.value = null
            }
            "order_top", "order_up", "order_down" -> moveHomeOrder(g, rows[index].id)
            "save" -> {
                val host = s.hostOf(g)
                val tid = g.titleId
                if (tid == null) toast(ctx, "这个游戏没有标题 ID，无法定位存档")
                else scope.launch {
                    val bytes = withContext(Dispatchers.IO) { SaveBackup.size(host, tid) }
                    overlays.saveSizeText.value = SaveBackup.sizeText(bytes)
                    toast(ctx, if (bytes > 0L) "存档大小：${SaveBackup.sizeText(bytes)}" else "还没有找到 ${host.label} 的存档")
                }
            }
            "backup" -> {
                val host = s.hostOf(g)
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
                val host = s.hostOf(g)
                scope.launch {
                    val hasBackup = withContext(Dispatchers.IO) { SaveBackup.latestBackup(host, g.titleId) != null }
                    if (!hasBackup) {
                        toast(ctx, "DroidHandSaves 里还没有这个游戏的备份")
                    } else if (Store.runningOrNull()?.key == g.key) {
                        toast(ctx, "游戏正在运行，请先退出游戏再还原存档")
                    } else {
                        val still = overlays.modal.value as? OverlayState.InfoGame
                        overlays.modal.value = OverlayState.SaveRestore(
                            game = g,
                            host = host,
                            under = if (still?.game?.key == g.key) still else null,
                        )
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
        overlays.modal.value = null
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
        val m = overlays.modal.value as? OverlayState.ClearData ?: return
        val a = m.app ?: return
        overlays.modal.value = m.under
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

    private fun updateModal(): OverlayState.Update? = overlays.modal.value as? OverlayState.Update

    /** 仅当自更新弹层仍打开时更新它，避免异步回调把已关闭的弹窗重新弹出来。 */
    private inline fun editUpdate(f: (OverlayState.Update) -> OverlayState.Update) {
        val cur = overlays.modal.value as? OverlayState.Update ?: return
        overlays.modal.value = f(cur)
    }

    /** 自更新弹框按钮数：按键分发和绘制共用同一份，避免两边对不上。 */
    fun updateButtonCount(): Int = when (updateModal()?.kind) {
        "avail", "perm" -> 2
        "latest" -> 1
        "fail" -> 2
        else -> 1
    }

    fun beginUpdateCheck() {
        overlays.modal.value = OverlayState.Update(kind = "check")
        val url = Updater.resolveUrl(Store.state.value)
        if (url.isBlank()) {
            editUpdate {
                it.copy(
                    kind = "fail",
                    err = "未配置更新源\n\n请在 设置 → 联网与更新 → 更新源地址 填写 update.json 的完整 https 地址（例如项目主页给出的地址）。",
                    sel = 0,
                )
            }
            return
        }
        overlays.updJob.value?.cancel()
        overlays.updJob.value = scope.launch {
            try {
                val m = Updater.fetchManifest(url)
                editUpdate {
                    it.copy(
                        manifest = m,
                        kind = if (m.versionCode > Updater.currentVersionCode(ctx)) "avail" else "latest",
                        sel = 0,
                    )
                }
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: Exception) {
                editUpdate { it.copy(kind = "fail", err = e.message ?: "连不上更新服务器", sel = 0) }
            }
        }
    }

    fun beginUpdateDownload() {
        val cur = updateModal() ?: return
        val m = cur.manifest ?: return
        overlays.modal.value = cur.copy(kind = "dl", pct = 0, sel = 0, failStage = "dl")
        overlays.updJob.value?.cancel()
        overlays.updJob.value = scope.launch {
            try {
                val cached = Updater.findCached(ctx, m)
                if (cached != null) editUpdate { it.copy(pct = 100) }
                // 进度来自 IO 线程：投递到主线程写状态，避免与「关闭弹窗」竞争把窗重新弹出来。
                val f = cached ?: Updater.download(ctx, m) { p ->
                    mainHandler.post { editUpdate { it.copy(pct = p) } }
                }
                // 先尝试 root 静默安装（不弹窗口）；失败再退回系统安装器。
                if (Updater.installSilent(ctx, f)) {
                    overlays.modal.value = null
                    toast(ctx, "已更新，重启生效")
                    return@launch
                }
                if (!Updater.canInstall(ctx)) {
                    editUpdate { it.copy(kind = "perm", sel = 0) }
                    return@launch
                }
                if (Updater.install(ctx, f)) {
                    overlays.modal.value = null
                    toast(ctx, "已交给系统安装器")
                } else {
                    editUpdate {
                        it.copy(
                            kind = "fail",
                            failStage = "dl",
                            err = "无法打开系统安装器，请检查系统安装器/未知来源权限后重试",
                            sel = 0,
                        )
                    }
                }
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: Exception) {
                editUpdate { it.copy(kind = "fail", err = e.message ?: "下载失败", sel = 0) }
            }
        }
    }

    /** 自更新弹框里的第 i 个按钮：按键和点击都走这里，保证行为一致。 */
    fun updateAct(i: Int) {
        val cur = updateModal() ?: return
        when (cur.kind) {
            "avail" -> if (i == 0) beginUpdateDownload() else closeUpdate()
            "latest" -> closeUpdate()
            // 下载/安装阶段失败：直接重下（已校验通过的缓存会复用）；检查清单失败才重新检查。
            "fail" -> if (i == 0) {
                if (cur.failStage == "dl") beginUpdateDownload() else beginUpdateCheck()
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

    /** 关掉自更新弹框并取消还在跑的检查/下载。 */
    fun closeUpdate() {
        overlays.updJob.value?.cancel()
        overlays.updJob.value = null
        if (overlays.modal.value is OverlayState.Update) overlays.modal.value = null
    }
}