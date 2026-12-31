package app.droidhand.launcher.ui

import android.content.Context
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.PerfHudService
import app.droidhand.launcher.QuickPanelActivity
import app.droidhand.launcher.data.FrameGenManager
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameShop
import app.droidhand.launcher.data.HomeKeyMonitor
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.KeyRouter
import app.droidhand.launcher.data.Liveness
import app.droidhand.launcher.data.LockGate
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.PowerCtl
import app.droidhand.launcher.data.QuickCombo
import app.droidhand.launcher.data.RootCapability
import app.droidhand.launcher.data.RootEnhance
import app.droidhand.launcher.data.SessionGuard
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.SharedGames
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.StorageUsage
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.ThemeMode
import app.droidhand.launcher.data.Wallpaper
import app.droidhand.launcher.data.effectiveDark
import app.droidhand.launcher.data.isSystemDark
import app.droidhand.launcher.data.nextSfxPack
import app.droidhand.launcher.data.sfxPackLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置页 / 首启向导 / 存储清理 / 电源菜单控制器。
 *
 * 跨域动作（打开文件选择器、重扫、回主页、进入安卓软件页、读取分组/设置行）由组合层
 * 通过属性刷新回调；设置值以 Store.state.value 快照为准，与原局部函数捕获口径一致。
 */
internal class SettingsController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val pageState: MutableState<Page>,
    private val settingsUi: SettingsUiState,
    private val overlays: OverlayUiState,
    private val home: HomeUiState,
    private val library: LibraryUiState,
    private val hostUi: HostUiState,
) {
    var openPick: (String) -> Unit = {}
    var rescan: () -> Unit = {}
    var goHome: () -> Unit = {}
    var openApps: () -> Unit = {}
    var effectiveRoots: () -> List<String> = { emptyList() }
    var settingGroups: () -> List<SettingsGroup> = { emptyList() }
    var currentRows: () -> List<SettingRow> = { emptyList() }
    var versionLabelText: () -> String = { "" }
    var hideIme: () -> Unit = {}
    var scrapeIntro: (GameEntry, Boolean) -> Unit = { _, _ -> }
    /** 设置 → 增强与设备 → 远程唤醒：跳到 Moonlight 主机管理（设置里只放入口，不重复配置）。 */
    var openMoonlight: () -> Unit = {}
    /** 由组合层提供：拉起系统相册选择壁纸图片。 */
    var pickWallpaper: () -> Unit = {}
    /** 打开主题中心页面。 */
    var openTheme: () -> Unit = {}
    /** 打开设备诊断页面。 */
    var openDiag: () -> Unit = {}

    private fun setWallpaperSlot(slot: Int, kind: Int, id: String?, path: String?) {
        Store.update { s ->
            when (slot) {
                Wallpaper.SLOT_LIGHT -> s.copy(wallpaperLightKind = kind, wallpaperLightId = id, wallpaperLightPath = path)
                Wallpaper.SLOT_DARK -> s.copy(wallpaperDarkKind = kind, wallpaperDarkId = id, wallpaperDarkPath = path)
                else -> s.copy(wallpaperKind = kind, wallpaperId = id, wallpaperPath = path)
            }
        }
        Store.pruneWallpapers()
    }

    /** 壁纸选择弹层的结果：共用槽位 0 无 / 1..N 内置 / N+1 相册；专属槽位 0 沿用 / 1 无 / 2..N+1 内置 / N+2 相册。 */
    fun applyWallpaperPick(i: Int, slot: Int = Wallpaper.SLOT_SHARED) {
        val builtins = Wallpaper.builtins
        val off = if (slot == Wallpaper.SLOT_SHARED) 0 else 1
        sfx.play(Slot.CONFIRM)
        if (slot != Wallpaper.SLOT_SHARED && i <= 0) {
            setWallpaperSlot(slot, -1, null, null)
            overlays.modal.value = null
            toast(ctx, "${Wallpaper.slotTitle(slot)}：沿用主题壁纸")
            return
        }
        val j = i - off
        when {
            j <= 0 -> {
                setWallpaperSlot(slot, 0, null, null)
                overlays.modal.value = null
                toast(ctx, "已关闭${wallpaperTitle(slot)}")
            }
            j <= builtins.size -> {
                val b = builtins[j - 1]
                setWallpaperSlot(slot, 1, b.id, null)
                overlays.modal.value = null
                toast(ctx, "${wallpaperTitle(slot)}：${b.label}")
            }
            else -> {
                overlays.modal.value = null
                settingsUi.wallpaperTarget.value = slot
                pickWallpaper()
            }
        }
    }

    private fun wallpaperTitle(slot: Int): String =
        if (slot == Wallpaper.SLOT_SHARED) "主题壁纸" else Wallpaper.slotTitle(slot)

    /** 从设置页打开壁纸选择弹层，焦点落在当前槽位的选项。 */
    fun openWallpaperPick(slot: Int = Wallpaper.SLOT_SHARED) {
        val s = Store.state.value
        overlays.modal.value = OverlayState.WallpaperPick(index = Wallpaper.savedIndex(s, slot), slot = slot)
    }

    /** 打开动作选择弹层（组合键槽位）。 */
    fun openActionPicker(slot: String) {
        val cur = Store.state.value.shortcutAction(slot)
        val idx = app.droidhand.launcher.data.ShortcutActions.actionIndex(cur)
        overlays.modal.value = OverlayState.ActionPicker(slot, idx)
    }

    /** 绑定槽位当前动作对应的列表下标（0 = 未设置，其余 1..entries.size）。 */
    fun actionIndexForSlot(slot: String): Int =
        app.droidhand.launcher.data.ShortcutActions.actionIndex(Store.state.value.shortcutAction(slot))

    /** 打开背键映射弹层（M1/M2 槽位，默认落在第一个已设置的键上）。 */
    fun openKeyMap() {
        val s = Store.state.value
        val slots = app.droidhand.launcher.data.ShortcutSlots.backSlots
        val idx = slots.indexOfFirst {
            s.shortcutAction(it) != app.droidhand.launcher.data.ShortcutActions.NONE
        }.takeIf { it >= 0 } ?: 0
        overlays.modal.value = OverlayState.KeyMap(
            keyIdx = idx,
            pane = 0,
            actionIdx = actionIndexForSlot(slots[idx]),
        )
    }

    private fun saveBinding(slot: String, index: Int): app.droidhand.launcher.data.ShortcutActions.Entry? {
        val e = app.droidhand.launcher.data.ShortcutActions.entries.getOrNull(index - 1)
        Store.update { s ->
            val m = s.shortcutBindings.toMutableMap()
            if (e == null) m.remove(slot) else m[slot] = e.id.toString()
            s.copy(shortcutBindings = m)
        }
        return e
    }

    /** 动作选择结果：0 = 未设置（透传），否则 entries[index-1]。 */
    fun applyActionPick(slot: String, index: Int) {
        val e = saveBinding(slot, index)
        sfx.play(Slot.CONFIRM)
        overlays.modal.value = null
        val title = app.droidhand.launcher.data.ShortcutSlots.label(slot)
        toast(ctx, if (e == null) "$title：未设置（透传）" else "$title：${e.label}")
    }

    /** 背键映射弹层里应用某个 M 槽位的动作（弹层保持打开，方便连续改多个键）。 */
    fun applyKeyMap(keyIdx: Int, index: Int) {
        val slots = app.droidhand.launcher.data.ShortcutSlots.backSlots
        val slot = slots.getOrNull(keyIdx.coerceIn(0, slots.lastIndex)) ?: return
        val e = saveBinding(slot, index)
        sfx.play(Slot.CONFIRM)
        val title = app.droidhand.launcher.data.ShortcutSlots.label(slot)
        toast(ctx, if (e == null) "$title：未设置（透传）" else "$title：${e.label}")
    }

    fun activateSetting(row: SettingRow) {
        when {
            row.action == "shortcut_keymap" -> {
                openKeyMap()
                return
            }
            row.action.startsWith("shortcut_") -> {
                openActionPicker(row.action.removePrefix("shortcut_"))
                return
            }
            row.action == "frame_gen_dll" -> {
                openPick("frame_dll")
                return
            }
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
            row.action == "sfx_pack" -> {
                val next = nextSfxPack(Store.state.value.sfxPack)
                Store.update { it.copy(sfxPack = next) }
                sfx.reload(Store.state.value)
                // SoundPool 加载是异步的，稍等一拍再播确认音，保证切换后可立即试听
                scope.launch {
                    delay(180)
                    sfx.play(Slot.CONFIRM)
                }
                toast(ctx, "已切换到「${sfxPackLabel(next)}」音效")
                return
            }
        }
        val s = Store.state.value
        sfx.play(Slot.CONFIRM)
        when (row.action) {
            "sfx_on" -> {
                val next = !s.sfxOn
                Store.update { it.copy(sfxOn = next) }
                toast(ctx, if (next) "音效已开启" else "音效已关闭")
            }
            "sfx_reset" -> {
                Store.clearSounds()
                toast(ctx, "已清空自定义音效，使用当前内置方案")
            }
            "lock_on_wake" -> {
                val on = !s.lockOnWake
                Store.update { it.copy(lockOnWake = on) }
                if (!on) LockGate.clearPending()
                toast(ctx, if (on) "已开启：熄屏后再亮屏时锁屏" else "已关闭：亮屏时不再弹出锁屏")
            }
            "back_shot" -> {
                val on = !s.backShot
                Store.update { it.copy(backShot = on) }
                toast(ctx, if (on) "已开启：双击 BACK 截图" else "已关闭：BACK 直接透传给游戏/宿主")
            }
            "diag_log" -> {
                val on = !s.diagEnabled
                Store.update { it.copy(diagEnabled = on) }
                toast(ctx, if (on) "已开启：诊断日志（仅按键/手势元数据）" else "已关闭：诊断日志")
            }
            "unlock_taps" -> {
                val next = nextStep(s.unlockTaps, UNLOCK_TAPS_STEPS)
                Store.update { it.copy(unlockTaps = next) }
                toast(ctx, "解锁需按同一按键或点击屏幕 $next 次")
            }
            "sleep_timer" -> {
                val next = nextStep(s.sleepTimerSec, app.droidhand.launcher.data.SLEEP_TIMER_STEPS)
                Store.update { it.copy(sleepTimerSec = next) }
                toast(ctx, "无操作 ${sleepTimerLabel(next)}后自动熄屏")
            }
            "root_enhance" -> {
                val on = !s.rootEnhance
                if (!on) {
                    // 必须先清 wrap 再禁用特权后端：Store.update 会立刻 RootEnhance.setEnabled(false)，
                    // 之后 suOut 直接返回 null，setprop wrap.* '' 就再也执行不了。
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            FrameGenManager.stopBlocking("enhance-off", ctx)
                        }
                        withContext(Dispatchers.Main.immediate) {
                            Store.update { it.copy(rootEnhance = false) }
                            PerfHudService.stop(ctx)
                            HomeKeyMonitor.stop()
                            MoonlightList.clearHosts("需要开启增强功能（设置 → 增强与设备）后读取 Moonlight 主机")
                            toast(ctx, "已关闭增强功能：仅使用基础功能，不再调用特权命令")
                        }
                    }
                } else {
                    Store.update { it.copy(rootEnhance = true) }
                    toast(ctx, "已开启增强功能：正在检测可用授权方式…")
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { RootEnhance.request() }
                        if (ok) {
                            withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) }
                            HomeKeyMonitor.start(ctx) { KeyRouter.homeShortPress?.invoke() }
                            val msg = if (RootEnhance.backendNow() == app.droidhand.launcher.data.PrivilegeKind.SU) {
                                "已获得 Root 授权，增强功能已启用"
                            } else {
                                "已启用本机系统通道，增强功能可用（无需 Root）"
                            }
                            toast(ctx, msg)
                        } else {
                            toast(ctx, "未检测到可用系统通道或 Root 授权，继续使用基础模式")
                        }
                    }
                }
            }
            "root_permission" -> {
                if (!s.rootEnhance) {
                    toast(ctx, "请先开启增强功能，再检测授权")
                } else {
                    toast(ctx, "正在检测可用授权方式…")
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { RootEnhance.request() }
                        if (ok) {
                            withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) }
                            HomeKeyMonitor.start(ctx) { KeyRouter.homeShortPress?.invoke() }
                            val msg = if (RootEnhance.backendNow() == app.droidhand.launcher.data.PrivilegeKind.SU) {
                                "Root 已授权，增强功能已启用"
                            } else {
                                "已启用本机系统通道，增强功能可用（无需 Root）"
                            }
                            toast(ctx, msg)
                        } else {
                            toast(ctx, "未检测到可用系统通道或 Root 授权，继续使用基础模式")
                        }
                    }
                }
            }
            "root_check" -> {
                scope.launch {
                    val text = withContext(Dispatchers.IO) {
                        if (s.rootEnhance) RootEnhance.recheck()
                        RootCapability.diagnose()
                    }
                    overlays.modal.value = OverlayState.Diag("增强能力自检", text)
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
            "theme_center" -> openTheme()
            "diag" -> openDiag()
            "theme_mode" -> {
                val next = ThemeMode.next(s.themeMode)
                val darkNow = when (next) {
                    ThemeMode.DARK -> true
                    ThemeMode.SYSTEM -> isSystemDark(ctx)
                    else -> false
                }
                Store.update {
                    it.copy(
                        themeMode = next,
                        dark = darkNow,
                        pureBlack = if (next == ThemeMode.LIGHT) false else it.pureBlack,
                    )
                }
                val suffix = if (next == ThemeMode.SYSTEM) "（当前${if (darkNow) "深色" else "浅色"}）" else ""
                toast(ctx, "主题模式：${ThemeMode.label(next)}$suffix")
            }
            "pure_black" -> {
                val on = !s.pureBlack
                Store.update {
                    if (on) {
                        // 开启纯黑必须是深色主题；当前已是深色（深色或跟随系统且夜间）时保留原主题模式。
                        val alreadyDark = it.effectiveDark(ctx)
                        it.copy(
                            pureBlack = true,
                            dark = true,
                            themeMode = if (alreadyDark) it.themeMode else ThemeMode.DARK,
                        )
                    } else it.copy(pureBlack = false)
                }
                toast(ctx, if (on) "已开启 AMOLED 纯黑" else "已关闭 AMOLED 纯黑")
            }
            "net_cover" -> {
                val on = !s.netCover
                Store.update { it.copy(netCover = on) }
                toast(ctx, if (on) "已开启：扫描/刷新后自动获取封面" else "已关闭：不再自动联网获取封面")
            }
            "frame_gen" -> {
                val next = ((s.frameGenMode.coerceIn(0, 2)) + 1) % 3
                Store.update { it.copy(frameGenMode = next) }
                val label = when (next) { 1 -> "补帧到 60"; 2 -> "2x"; else -> "关闭" }
                val live = FrameGenManager.canLiveUpdate(ctx)
                if (next == 0 && !live) {
                    FrameGenManager.stop("toggle-off", ctx)
                } else if (live) {
                    scope.launch(Dispatchers.IO) { FrameGenManager.applyLiveConfig(ctx) }
                }
                toast(ctx, "前端插帧（NPU）：$label" + if (live) "（局内立即生效）" else "（下次启动游戏生效）")
            }
            "frame_gen_preset" -> {
                val next = ((s.frameGenPreset.coerceIn(0, 3)) + 1) % FrameGenManager.PRESET_COUNT
                Store.update { it.copy(frameGenPreset = next) }
                toast(
                    ctx,
                    "插帧适配画面：${FrameGenManager.presetLabel(next)} — ${FrameGenManager.presetDesc(next)}（下次启动游戏生效）"
                )
            }
            "frame_gen_engine" -> {
                val next = ((s.frameGenEngine.coerceIn(0, 1)) + 1) % FrameGenManager.ENGINE_COUNT
                Store.update { it.copy(frameGenEngine = next) }
                val live = FrameGenManager.canLiveUpdate(ctx)
                if (live) scope.launch(Dispatchers.IO) { FrameGenManager.applyLiveConfig(ctx) }
                toast(
                    ctx,
                    "插帧引擎：${FrameGenManager.engineLabel(next)}" +
                        if (live) "（局内立即切换，可能有短暂重建）" else "（下次启动游戏生效）"
                )
            }
            "net_intro" -> {
                val on = !s.netIntro
                Store.update { it.copy(netIntro = on) }
                toast(ctx, if (on) "已开启：打开游戏信息时自动获取简介" else "已关闭：不再自动联网获取简介")
            }
            "perf_hud" -> {
                // 打开快速设置面板并直接进入「性能监控」二级页。
                if (!QuickPanelActivity.showHud(ctx)) toast(ctx, "打不开快速设置面板")
            }
            "quick_layout" -> {
                overlays.modal.value = OverlayState.QuickLayout()
            }
            "wallpaper" -> openWallpaperPick(Wallpaper.SLOT_SHARED)
            "wallpaper_light" -> openWallpaperPick(Wallpaper.SLOT_LIGHT)
            "wallpaper_dark" -> openWallpaperPick(Wallpaper.SLOT_DARK)
            "remote_wake" -> openMoonlight()
            "quick_combo" -> {
                overlays.modal.value = OverlayState.ComboCapture(
                    target = QuickCombo.TARGET_QUICK,
                    keys = s.quickComboKeys,
                )
            }
            "steam_combo" -> {
                overlays.modal.value = OverlayState.ComboCapture(
                    target = QuickCombo.TARGET_STEAM,
                    keys = s.steamComboKeys,
                )
            }
            "combo1_keys" -> {
                overlays.modal.value = OverlayState.ComboCapture(
                    target = app.droidhand.launcher.data.ShortcutSlots.COMBO1,
                    keys = s.comboKeys1,
                )
            }
            "combo2_keys" -> {
                overlays.modal.value = OverlayState.ComboCapture(
                    target = app.droidhand.launcher.data.ShortcutSlots.COMBO2,
                    keys = s.comboKeys2,
                )
            }
            "storage" -> {
                overlays.modal.value = OverlayState.Storage(sel = 0, report = null)
                scope.launch {
                    val report = withContext(Dispatchers.IO) {
                        StorageUsage.measure(ctx, library.games.value, effectiveRoots())
                    }
                    val cur = overlays.modal.value
                    if (cur is OverlayState.Storage) overlays.modal.value = cur.copy(report = report)
                }
            }
            "wallpaper_mask_light" -> {
                val nxt = ((s.wallpaperMaskLight + 10) / 10 * 10) % 110
                val v = if (nxt == 0 && s.wallpaperMaskLight != 100) 0 else nxt
                Store.update { it.copy(wallpaperMaskLight = v.coerceIn(0, 100)) }
            }
            "wallpaper_mask_dark" -> {
                val nxt = ((s.wallpaperMaskDark + 10) / 10 * 10) % 110
                val v = if (nxt == 0 && s.wallpaperMaskDark != 100) 0 else nxt
                Store.update { it.copy(wallpaperMaskDark = v.coerceIn(0, 100)) }
            }
            "ui_scale" -> Store.update { it.copy(uiScale = nextScale(it.uiScale)) }
            "font_scale" -> Store.update { it.copy(fontScale = nextScale(it.fontScale)) }
            "manual_open" -> {
                overlays.modal.value = OverlayState.Manual(scroll = 0)
            }
            "play_stats" -> {
                overlays.modal.value = OverlayState.Stats(scroll = 0)
            }
            "add_root" -> openPick("tree")
            "allfiles" -> openAllFilesPage(ctx)
            "rescan" -> rescan()
            "shared_dir" -> toast(ctx, "共享游戏目录：${SharedGames.DIR}（Peanuts / Banana / DroidDeck / Eden 自动建子目录并按目录归属宿主；其他游戏可直接放入或自建目录）")
            "autokill" -> {
                val on = !s.autoKillHost
                Store.update { it.copy(autoKillHost = on) }
                toast(ctx, if (on) "已开启：回到前端时结束宿主" else "已关闭：宿主会留在后台")
            }
            "version" -> toast(ctx, versionLabelText())
            "pad_test" -> {
                pageState.value = Page.PAD
                home.padPressed.clear()
                home.lastPadKey.value = null
            }
            "user_avatar" -> {
                overlays.modal.value = OverlayState.UserAvatar(sel = avatarPickIndex(s.avatar))
            }
            "user_rename" -> {
                overlays.modal.value = OverlayState.Rename(field = "user_rename", draft = s.nickname)
            }
            "user_profile" -> {
                overlays.modal.value = OverlayState.UserProfile(sel = 0)
            }
            "kill_now" -> {
                SessionGuard.stopAllNow(ctx)
                // P4-1：用户亲手清了后台，徽标必须立刻消失（SessionGuard.stop 里也会清一次）。
                Store.clearRunning()
                Liveness.observed.value = false
                scope.launch {
                    val n = withContext(Dispatchers.IO) { SessionGuard.installedHostPackages(ctx).size }
                    toast(ctx, if (n == 0) "没有检测到宿主" else "正在结束 $n 个宿主")
                }
            }
            "emus" -> {
                scope.launch {
                    val fresh = withContext(Dispatchers.IO) { Host.installed(ctx, fresh = true) }
                    hostUi.hosts.value = fresh
                    toast(
                        ctx,
                        if (fresh.isEmpty()) "没有检测到宿主 App"
                        else fresh.joinToString("、") { "${it.label}（${it.pkg}）" }
                    )
                }
            }
            "update_url" -> {
                overlays.modal.value = OverlayState.Rename(field = "update_url", draft = s.updateUrl)
            }
            "cover_base" -> {
                overlays.modal.value = OverlayState.Rename(field = "cover_base", draft = s.coverBase)
            }
            "store_url" -> {
                overlays.modal.value = OverlayState.Rename(field = "store_url", draft = s.storeUrl)
            }
            "about" -> overlays.modal.value = OverlayState.About
            "apps" -> openApps()
            "default_home" -> openHomeSettingsPage(ctx)
            "home" -> goHome()
            "root" -> {
                // 1.0.288：row.value 是显示文案（「按 A 删除」），真实路径在 id 里（root:<路径>）。
                val path = row.id.removePrefix("root:")
                if (path.isNotEmpty()) {
                    Store.update { it.copy(roots = it.roots - path) }
                    val rows = currentRows()
                    settingsUi.setIndex.value = settingsUi.setIndex.value.coerceIn(0, (rows.size - 2).coerceAtLeast(0))
                    toast(ctx, "已移除扫描目录：$path")
                }
            }
        }
    }

    /** 首启向导收尾：记下已看过；openManual = 直接跳到 设置 → 关于与帮助 → 使用说明书。 */
    fun finishSetup(openManual: Boolean) {
        overlays.modal.value = null
        Store.update { it.copy(firstRunSeen = true) }
        if (openManual) {
            val mi = settingGroups().indexOfFirst { it.id == "manual" }
            if (mi >= 0) settingsUi.setGroup.value = mi
            settingsUi.setIndex.value = 0
            settingsUi.setLevel.value = 0
            overlays.modal.value = OverlayState.Manual(scroll = 0)
            pageState.value = Page.SETTINGS
        }
    }

    /** 清理存储面板第 i 项；仅可清理项生效，完成后重测占用。 */
    fun storagePick(i: Int) {
        val rep = (overlays.modal.value as? OverlayState.Storage)?.report ?: return
        val item = rep.items.getOrNull(i) ?: return
        if (!item.clearable) {
            toast(ctx, "「${item.title}」不是缓存，不能在这里清理")
            return
        }
        scope.launch {
            val freed = withContext(Dispatchers.IO) {
                StorageUsage.clear(ctx, item.key, library.games.value)
            }
            toast(
                ctx,
                if (freed > 0) "已清理${item.title}，释放 ${StorageUsage.fmtBytes(freed)}"
                else "${item.title} 没有可清理的文件"
            )
            val report = withContext(Dispatchers.IO) {
                StorageUsage.measure(ctx, library.games.value, effectiveRoots())
            }
            val cur = overlays.modal.value
            if (cur is OverlayState.Storage) overlays.modal.value = cur.copy(report = report)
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
                val cur = overlays.modal.value
                if (cur is OverlayState.Power) overlays.modal.value = cur.copy(level = 1, index = 0)
            }
            "sleep" -> {
                overlays.modal.value = null
                scope.launch {
                    val r = PowerCtl.sleep(ctx)
                    if (r.isFailure) toast(ctx, r.exceptionOrNull()?.message ?: "休眠失败")
                }
            }
            "reboot" -> {
                overlays.modal.value = null
                scope.launch {
                    val r = PowerCtl.reboot()
                    if (r.isFailure) toast(ctx, r.exceptionOrNull()?.message ?: "重启失败")
                }
            }
            "shutdown" -> {
                overlays.modal.value = null
                scope.launch {
                    val r = PowerCtl.shutdown()
                    if (r.isFailure) toast(ctx, r.exceptionOrNull()?.message ?: "关机失败")
                }
            }
            else -> {
                overlays.modal.value = null
            }
        }
    }

    /** A new title is one preference and one in-memory swap: home, library and menus all follow. */
    fun saveRename() {
        sfx.play(Slot.CONFIRM)
        val cur = overlays.modal.value as? OverlayState.Rename ?: return
        val under = cur.under as? OverlayState.InfoGame
        val g = under?.game ?: return
        val next = cur.draft.trim()
        if (next.isEmpty()) return
        val renamed = g.copy(name = next)
        overlays.modal.value = under.copy(game = renamed)
        hideIme()
        Store.update {
            it.copy(
                gameNames = it.gameNames + (g.key to next),
                descriptions = it.descriptions - g.key,
            )
        }
        library.games.value = library.games.value.map { if (it.key == g.key) renamed else it }
        // 遵守「联网获取简介」开关：开着才自动补新简介，关着不联网。
        scrapeIntro(renamed, false)
        toast(ctx, "已改名为「$next」")
    }

    /** 应用（含 Steam 游戏）改名：与游戏共用 gameNames，主页与库页面都跟着变。 */
    fun saveAppRename() {
        sfx.play(Slot.CONFIRM)
        val cur = overlays.modal.value as? OverlayState.Rename ?: return
        val under = cur.under as? OverlayState.InfoApp
        val a = under?.app ?: return
        val next = cur.draft.trim()
        if (next.isEmpty()) return
        overlays.modal.value = under.copy(app = a.copy(label = next))
        hideIme()
        Store.update { it.copy(gameNames = it.gameNames + (a.key to next)) }
        library.apps.value = library.apps.value.map { if (it.key == a.key) it.copy(label = next) else it }
        toast(ctx, "已改名为「$next」")
    }

    /** 保存一个游戏的启动参数；清空保存即删除。 */
    fun saveGameArgs() {
        sfx.play(Slot.CONFIRM)
        val cur = overlays.modal.value as? OverlayState.Rename
        val key = cur?.targetKey
        val text = cur?.draft?.trim().orEmpty()
        overlays.modal.value = cur?.under
        hideIme()
        if (key == null) return
        Store.update {
            if (text.isEmpty()) it.copy(gameArgs = it.gameArgs - key)
            else it.copy(gameArgs = it.gameArgs + (key to text))
        }
        toast(ctx, if (text.isEmpty()) "已清除启动参数" else "启动参数已保存")
    }

    /** 保存自更新清单地址（Rename.field == "update_url"）：留空 = 未配置，不检查更新。 */
    fun saveUpdateUrl() {
        sfx.play(Slot.CONFIRM)
        val cur = overlays.modal.value as? OverlayState.Rename
        val text = cur?.draft?.trim().orEmpty()
        if (text.isNotEmpty() && !text.startsWith("https://")) {
            toast(ctx, "更新源地址必须以 https:// 开头")
            return
        }
        overlays.modal.value = cur?.under
        hideIme()
        Store.update { it.copy(updateUrl = text) }
        toast(ctx, if (text.isEmpty()) "已清空更新源地址" else "更新源地址已保存")
    }

    /** 保存封面源基址（Rename.field == "cover_base"）：留空 = 不联网下载标题封面。 */
    fun saveCoverBase() {
        sfx.play(Slot.CONFIRM)
        val cur = overlays.modal.value as? OverlayState.Rename
        val text = cur?.draft?.trim().orEmpty()
        if (text.isNotEmpty() && !text.startsWith("https://")) {
            toast(ctx, "封面源地址必须以 https:// 开头")
            return
        }
        overlays.modal.value = cur?.under
        hideIme()
        Store.update { it.copy(coverBase = text) }
        toast(ctx, if (text.isEmpty()) "已清空封面源，仅用本地图标" else "封面源已保存，重新扫描后生效")
    }

    /** 保存商店清单地址（Rename.field == "store_url"）：公网 https，家里 NAS 可用 http 私有地址。 */
    fun saveStoreUrl() {
        sfx.play(Slot.CONFIRM)
        val cur = overlays.modal.value as? OverlayState.Rename
        val text = cur?.draft?.trim().orEmpty()
        if (text.isNotEmpty() && !GameShop.urlAllowed(text)) {
            toast(ctx, "商店源地址需以 https:// 开头（局域网可用 http://192.168.x.x:端口）")
            return
        }
        overlays.modal.value = cur?.under
        hideIme()
        Store.update { it.copy(storeUrl = text) }
        toast(ctx, if (text.isEmpty()) "已清空商店源地址" else "商店源地址已保存")
    }

    /** 保存组合键录制结果：2~3 键，且不能与另一项的自定义组合键重复。 */
    fun saveComboCapture() {
        val cur = overlays.modal.value as? OverlayState.ComboCapture ?: return
        val keys = cur.keys.distinct().take(QuickCombo.MAX_KEYS)
        if (keys.size < QuickCombo.MIN_KEYS) {
            toast(ctx, "请同时按住 2~3 个键")
            return
        }
        val s = Store.state.value
        val c1 = app.droidhand.launcher.data.ShortcutSlots.COMBO1
        val c2 = app.droidhand.launcher.data.ShortcutSlots.COMBO2
        val other = when (cur.target) {
            c1 -> s.comboKeys2
            c2 -> s.comboKeys1
            QuickCombo.TARGET_QUICK -> s.comboKeys1 + s.comboKeys2
            else -> s.comboKeys1 + s.comboKeys2
        }
        if (other.isNotEmpty() && QuickCombo.sameSet(keys, other)) {
            toast(ctx, "与另一项的自定义组合键相同，请换一组")
            return
        }
        sfx.play(Slot.CONFIRM)
        Store.update {
            when (cur.target) {
                c1 -> it.copy(comboKeys1 = keys)
                c2 -> it.copy(comboKeys2 = keys)
                QuickCombo.TARGET_QUICK -> it.copy(quickComboKeys = keys)
                else -> it.copy(steamComboKeys = keys)
            }
        }
        overlays.modal.value = null
        val what = when (cur.target) {
            c1 -> "组合键 1"
            c2 -> "组合键 2"
            QuickCombo.TARGET_QUICK -> "呼出快速设置"
            else -> "呼出 Steam 菜单"
        }
        toast(ctx, "已保存「$what」组合键：${QuickCombo.format(keys)}")
    }

    /** 清除当前项的自定义组合键。 */
    fun clearComboCapture() {
        val cur = overlays.modal.value as? OverlayState.ComboCapture ?: return
        val c1 = app.droidhand.launcher.data.ShortcutSlots.COMBO1
        val c2 = app.droidhand.launcher.data.ShortcutSlots.COMBO2
        sfx.play(Slot.CONFIRM)
        Store.update {
            when (cur.target) {
                c1 -> it.copy(comboKeys1 = emptyList())
                c2 -> it.copy(comboKeys2 = emptyList())
                QuickCombo.TARGET_QUICK -> it.copy(quickComboKeys = emptyList())
                else -> it.copy(steamComboKeys = emptyList())
            }
        }
        overlays.modal.value = null
        toast(ctx, "已清除自定义组合键")
    }

    /** 保存远程唤醒地址（Rename.field == "ml_wake_url"）：留空则只走本机 WoL。 */
    fun saveMlWakeUrl() {
        sfx.play(Slot.CONFIRM)
        val cur = overlays.modal.value as? OverlayState.Rename
        val text = cur?.draft?.trim().orEmpty()
        if (text.isNotEmpty() && !text.startsWith("https://")) {
            toast(ctx, "远程唤醒地址必须以 https:// 开头")
            return
        }
        overlays.modal.value = cur?.under
        hideIme()
        Store.update { it.copy(remoteWakeUrl = text) }
        toast(ctx, if (text.isEmpty()) "已清空远程唤醒地址" else "远程唤醒地址已保存")
    }

    /** 保存远程唤醒密钥（Rename.field == "ml_wake_token"）。 */
    fun saveMlWakeToken() {
        sfx.play(Slot.CONFIRM)
        val cur = overlays.modal.value as? OverlayState.Rename
        val text = cur?.draft?.trim().orEmpty()
        overlays.modal.value = cur?.under
        hideIme()
        Store.update { it.copy(remoteWakeToken = text) }
        toast(ctx, if (text.isEmpty()) "已清空远程唤醒密钥" else "远程唤醒密钥已保存")
    }
}