package app.droidhand.launcher.ui

import android.content.Context
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.MutableState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameIntro
import app.droidhand.launcher.data.GameLauncher
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.LibKind
import app.droidhand.launcher.data.LibTab
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.PadAxes
import app.droidhand.launcher.data.SaveBackup
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.QuickCombo
import app.droidhand.launcher.data.QuickRowConfig
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.UiIdle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 全局按键归属与分发（由 AppRoot 通过 KeyRouter 挂载为唯一入口）。
 *
 * 状态一律通过属性访问器直读/直写 holder，避免组合外回调捕获过期快照；
 * 长驻动画滚动状态与 IME 可见状态由 AppRoot 刷新后注入。
 */
internal class AppKeyHandler(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val pageState: MutableState<Page>,
    private val home: HomeUiState,
    private val library: LibraryUiState,
    private val album: AlbumUiState,
    private val settingsUi: SettingsUiState,
    private val hostUi: HostUiState,
    private val overlays: OverlayUiState,
    private val picker: PickerUiState,
    private val launch: LaunchUiState,
    private val lockUi: LockUiState,
    private val live: RootLiveState,
    private val updScrollState: ScrollState,
    private val aboutScrollState: ScrollState,
    private val imeVisible: MutableState<Boolean>,
    private val albumCtrl: AlbumController,
    private val moonCtrl: MoonlightController,
    private val userCtrl: UserController,
    private val libCtrl: LibraryController,
    private val settingsCtrl: SettingsController,
    private val launchCtrl: LaunchController,
    private val pickerCtrl: PickerController,
    private val infoCtrl: InfoController,
    private val catalogCtrl: CatalogController,
    private val shellCtrl: ShellController,
    private val storeUi: StoreUiState,
    private val shopCtrl: ShopController,
    private val themeUi: ThemeUiState,
    private val themeCtrl: ThemeController,
    private val diagUi: DiagUiState,
    private val diagCtrl: DiagController,
    private val diagScrollState: ScrollState,
) {
    /** 由组合层刷新（LocalSoftwareKeyboardController 可用后）。 */
    var hideIme: () -> Unit = {}

    private val keyConsumed = mutableSetOf<Int>()

    // 方向键长按连发：不依赖系统 repeat（奥丁/摇杆模拟十字键时系统 repeat 会丢或停），
    // 首次按下走一格，按住 420ms 后每 70ms 连续走一格，松手/失焦/切页立即停。
    private val repeatHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var repeatCode = -1
    private var repeatPressCount = 0
    private var repeatRunnable: Runnable? = null

    private fun stopRepeat() {
        repeatRunnable?.let { repeatHandler.removeCallbacks(it) }
        repeatRunnable = null
        repeatCode = -1
        repeatPressCount = 0
    }

    /** MainActivity 失焦/暂停时清掉按键状态，避免丢 KeyUp 后长按自己一直走。 */
    fun resetInput() {
        stopRepeat()
        keyConsumed.clear()
    }

    private fun startRepeat(code: Int) {
        stopRepeat()
        repeatCode = code
        val run = object : Runnable {
            override fun run() {
                if (repeatCode != code) return
                repeatPressCount += 1
                val now = android.os.SystemClock.uptimeMillis()
                val native = android.view.KeyEvent(
                    now, now, android.view.KeyEvent.ACTION_DOWN, code, repeatPressCount
                )
                val before = sfx.plays
                val handled = dispatchKey(KeyEvent(native))
                if (handled && sfx.plays == before) sfx.play(Slot.MOVE)
                if (repeatCode == code) repeatHandler.postDelayed(this, 70L)
            }
        }
        repeatRunnable = run
        repeatHandler.postDelayed(run, 420L)
    }

    // —— 与 AppRoot 同名的实时访问器（读写 holder 的 State） ——
    private val settings: Settings
        get() = Store.state.value
    private var page: Page
        get() = pageState.value
        set(v) { pageState.value = v }
    private var modal: OverlayState?
        get() = overlays.modal.value
        set(v) { overlays.modal.value = v }
    private var zone: Zone
        get() = home.zone.value
        set(v) { home.zone.value = v }
    private var tileIndex: Int
        get() = home.tileIndex.value
        set(v) { home.tileIndex.value = v }
    private var barIndex: Int
        get() = home.barIndex.value
        set(v) { home.barIndex.value = v }
    private var selectedHomeKey: String?
        get() = home.selectedHomeKey.value
        set(v) { home.selectedHomeKey.value = v }
    private val padPressed get() = home.padPressed
    private var lastPadKey: Int?
        get() = home.lastPadKey.value
        set(v) { home.lastPadKey.value = v }
    private var libIndex: Int
        get() = library.libIndex.value
        set(v) { library.libIndex.value = v }
    private var libTab: LibTab
        get() = library.libTab.value
        set(v) { library.libTab.value = v }
    private var libLetter: String?
        get() = library.libLetter.value
        set(v) { library.libLetter.value = v }
    private var libSearch: String
        get() = library.libSearch.value
        set(v) { library.libSearch.value = v }
    private var libSelect: Boolean
        get() = library.libSelect.value
        set(v) { library.libSelect.value = v }
    private var libSel: Set<String>
        get() = library.libSel.value
        set(v) { library.libSel.value = v }
    private var detailGame: GameEntry?
        get() = library.detailGame.value
        set(v) { library.detailGame.value = v }
    private var detailParts
        get() = library.detailParts.value
        set(v) { library.detailParts.value = v }
    private var detailIndex: Int
        get() = library.detailIndex.value
        set(v) { library.detailIndex.value = v }
    private var detailBackToInfo: OverlayState.InfoGame?
        get() = library.detailBackToInfo.value
        set(v) { library.detailBackToInfo.value = v }
    private var pinItem
        get() = library.pinItem.value
        set(v) { library.pinItem.value = v }
    private var pinIndex: Int
        get() = library.pinIndex.value
        set(v) { library.pinIndex.value = v }
    private var apps
        get() = library.apps.value
        set(v) { library.apps.value = v }
    private var allFiles: Boolean
        get() = library.allFiles.value
        set(v) { library.allFiles.value = v }
    private var albumShots
        get() = album.albumShots.value
        set(v) { album.albumShots.value = v }
    private var albumSortNewest: Boolean
        get() = album.albumSortNewest.value
        set(v) { album.albumSortNewest.value = v }
    private var albumIndex: Int
        get() = album.albumIndex.value
        set(v) { album.albumIndex.value = v }
    private var setIndex: Int
        get() = settingsUi.setIndex.value
        set(v) { settingsUi.setIndex.value = v }
    private var setGroup: Int
        get() = settingsUi.setGroup.value
        set(v) { settingsUi.setGroup.value = v }
    private var setLevel: Int
        get() = settingsUi.setLevel.value
        set(v) { settingsUi.setLevel.value = v }
    private var moonHostIndex: Int
        get() = hostUi.moonHostIndex.value
        set(v) { hostUi.moonHostIndex.value = v }
    private var moonFocus: Int
        get() = hostUi.moonFocus.value
        set(v) { hostUi.moonFocus.value = v }
    private var moonActionIndex: Int
        get() = hostUi.moonActionIndex.value
        set(v) { hostUi.moonActionIndex.value = v }
    private var hostHubIndex: Int
        get() = hostUi.hostHubIndex.value
        set(v) { hostUi.hostHubIndex.value = v }
    private var moonBackPage: Page
        get() = hostUi.moonBackPage.value
        set(v) { hostUi.moonBackPage.value = v }
    private var hosts: List<Host>
        get() = hostUi.hosts.value
        set(v) { hostUi.hosts.value = v }
    private val mlHosts: List<MoonlightList.Host>
        get() = MoonlightList.hosts.value
    private val appSize: String?
        get() = overlays.appSize.value
    private val infoBusy: Boolean
        get() = overlays.infoBusy.value
    private val saveSizeText: String?
        get() = overlays.saveSizeText.value
    private val saveHasBackup: Boolean
        get() = overlays.saveHasBackup.value
    private var pendingCover: String?
        get() = picker.pendingCover.value
        set(v) { picker.pendingCover.value = v }
    private var launchOverlay
        get() = launch.launchOverlay.value
        set(v) { launch.launchOverlay.value = v }
    private var launchJob
        get() = launch.launchJob.value
        set(v) { launch.launchJob.value = v }
    private var wakeWaitJob
        get() = launch.wakeWaitJob.value
        set(v) { launch.wakeWaitJob.value = v }
    private var lockOpen: Boolean
        get() = lockUi.lockOpen.value
        set(v) { lockUi.lockOpen.value = v }
    private var lockByWake: Boolean
        get() = lockUi.lockByWake.value
        set(v) { lockUi.lockByWake.value = v }
    private var unlockSilence: Boolean
        get() = lockUi.unlockSilence.value
        set(v) { lockUi.unlockSilence.value = v }
    private var unlockSilenceUntil: Long
        get() = lockUi.unlockSilenceUntil.value
        set(v) { lockUi.unlockSilenceUntil.value = v }
    private var unlockSilenceOnFade: Boolean
        get() = lockUi.unlockSilenceOnFade.value
        set(v) { lockUi.unlockSilenceOnFade.value = v }
    private var unlockHoldCode: Int
        get() = lockUi.unlockHoldCode.value
        set(v) { lockUi.unlockHoldCode.value = v }
    private var lockCount: Int
        get() = lockUi.lockCount.value
        set(v) { lockUi.lockCount.value = v }
    private var lockKey: Int
        get() = lockUi.lockKey.value
        set(v) { lockUi.lockKey.value = v }
    private var lockFade: Boolean
        get() = lockUi.lockFade.value
        set(v) { lockUi.lockFade.value = v }
    private val homeTilesLive get() = live.homeTiles
    private val settingsLive get() = live.settings
    private val groupsLive get() = live.groups
    private val rowsLive get() = live.rows
    private val shownLibLive get() = live.shownLib
    /** 由组合层刷新：游玩统计行数（仅用于 Stats 弹层滚动上限）。 */
    var statsListSize: Int = 0
    private val modalUpNow: Boolean
        get() = topOverlayUp(lockOpen, modal, launchOverlay, libSelect, album.albumSelect.value, pinItem)

    /** 锁屏的一次按键（手柄键值或触摸 -100）：同键连续 N 次解锁（N = settings.unlockTaps）。 */
    fun lockPress(code: Int) {
        // 已经进入淡出：忽略这一下（也不播提示音），避免"只响一声但界面不动"。
        if (lockFade) return
        sfx.play(Slot.MOVE)
        if (code == lockKey) lockCount += 1 else {
            lockKey = code
            lockCount = 1
        }
        if (lockCount >= settings.unlockTaps.coerceIn(2, 5)) {
            unlockSilenceOnFade = code != -100
            unlockHoldCode = if (code != -100) code else -1
            lockFade = true
        }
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
            stopRepeat()
            if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                lockPress(ev.nativeKeyEvent.keyCode)
            } else if (ev.type == KeyEventType.KeyUp && code == unlockHoldCode) {
                // 淡出完成前就松开了解锁键：属于正常点按解锁，不需要后续消音。
                unlockHoldCode = -1
            }
            return true
        }
        // 改名弹窗：文字输入整体交给系统输入法（内置手柄键盘已移除），
        // 我们只收回 BACK / ESC——收键盘并关掉弹层，其余键全部让给 IME。
        if (modal is OverlayState.Rename && launchOverlay == null) {
            val isBack = code == android.view.KeyEvent.KEYCODE_BACK ||
                ev.key == Key.Escape || ev.key == Key.ButtonB
            if (!isBack) return false
            if (ev.type == KeyEventType.KeyDown) {
                modal = (modal as? OverlayState.Rename)?.under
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
        // 解锁消音：只收掉解锁键仍按住时产生的 repeat / 松开余波，不吞用户解锁后新按的键。
        if (unlockSilence) {
            val heldCode = unlockHoldCode
            val expired = android.os.SystemClock.uptimeMillis() >= unlockSilenceUntil
            if (expired) {
                unlockSilence = false
                unlockHoldCode = -1
            } else if (ev.type == KeyEventType.KeyUp) {
                if (code == repeatCode) stopRepeat()
                if (heldCode < 0 || code == heldCode) {
                    unlockSilence = false
                    unlockHoldCode = -1
                    keyConsumed.remove(code)
                    return true
                }
            } else if (ev.type == KeyEventType.KeyDown) {
                val repeat = ev.nativeKeyEvent.repeatCount > 0
                if (heldCode >= 0 && code == heldCode) {
                    // 解锁键还没松开：后续首按/repeat 一律吞掉，不播提示音、不启 ticker。
                    keyConsumed.add(code)
                    return true
                }
                if (repeat) return true
                // 其他新按键 = 用户主动操作：结束消音放行。
                unlockSilence = false
                unlockHoldCode = -1
            }
        }
        // 自定义组合键录制弹层：松开事件只用来把键从"当前按住"里移除。
        if (modal is OverlayState.ComboCapture && ev.type == KeyEventType.KeyUp) {
            val m = modal as OverlayState.ComboCapture
            val next = m.pressed - code
            if (next != m.pressed) modal = m.copy(pressed = next)
            keyConsumed.remove(code)
            return true
        }
        // 长按重复 KeyDown：方向键由应用内 ticker 驱动（忽略系统 repeat，避免摇杆模拟十字键
        // 丢事件/停发导致卡住）；若 handler 没收到初次按下（如面板刚打开），用首个 repeat 补启 ticker。
        if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount > 0) {
            val nav = ev.key == Key.DirectionUp || ev.key == Key.DirectionDown ||
                ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight
            if (nav) {
                if (page != Page.PAD && repeatCode != code) startRepeat(code)
                return appOwnedKey(ev.key, code) || keyConsumed.contains(code)
            }
            return appOwnedKey(ev.key, code) || keyConsumed.contains(code)
        }
        val owned = appOwnedKey(ev.key, code)
        val isNav = ev.key == Key.DirectionUp || ev.key == Key.DirectionDown ||
            ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight
        val ret = when (ev.type) {
            KeyEventType.KeyUp -> {
                if (code == repeatCode) stopRepeat()
                val wasDown = keyConsumed.remove(code)
                owned || wasDown
            }
            KeyEventType.KeyDown -> {
                val before = sfx.plays
                val handled = dispatchKey(ev)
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
                if (isNav && (handled || owned) && page != Page.PAD) startRepeat(code) else stopRepeat()
                // 弹层在顶层时，没被分支处理的键也不许落到背后的页面。
                handled || (owned && modalUpNow)
            }
            else -> false
        }
        return ret
    }

    fun dispatchKey(ev: KeyEvent): Boolean {
        if (ev.type != KeyEventType.KeyDown) return false
        val k = ev.key
        val left = k == Key.DirectionLeft
        val right = k == Key.DirectionRight
        val up = k == Key.DirectionUp
        val down = k == Key.DirectionDown
        // 改名弹层：文字输入交给系统输入法（内置手柄键盘已移除），
        // 手柄按键在这里一律吞掉，避免方向键/AB 穿透到底层页面。
        if (modal is OverlayState.Rename && launchOverlay == null) return true
        // 解锁后的消音已在 handleKey 入口按「解锁键是否仍按住」过滤，这里不再整段吞键。
        // 1.0.289：启动失败弹窗（A/确认/B 关闭，其余吞掉）。
        if (modal is OverlayState.LaunchFail) {
            if (k == Key.ButtonA || k == Key.DirectionCenter || k == Key.Enter || k == Key.Spacebar ||
                k == Key.ButtonB || k == Key.Escape ||
                ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                modal = null
            }
            return true
        }
        // 1.0.289：存档还原确认（A 还原 / B 取消）。
        if (modal is OverlayState.SaveRestore) {
            val m = modal as OverlayState.SaveRestore
            when {
                k == Key.ButtonA || k == Key.DirectionCenter || k == Key.Enter || k == Key.Spacebar -> {
                    modal = m.under
                    scope.launch {
                        val (ok, msg) = withContext(Dispatchers.IO) { SaveBackup.restoreLatest(m.host, m.game.titleId) }
                        toast(ctx, msg)
                        if (ok && (modal as? OverlayState.InfoGame)?.game?.key == m.game.key) infoCtrl.refreshSaveInfo(m.game)
                    }
                }
                k == Key.ButtonB || k == Key.Escape || ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK -> modal = m.under
                else -> Unit
            }
            return true
        }
        // 自定义呼出组合键录制弹层：A 保存 / B 取消 / X 清除；其余键（除保留键）实时录入，
        // 同时按住 2~3 个键即成为候选组合。录制期间按键全部由弹层独占。
        if (modal is OverlayState.ComboCapture) {
            val m = modal as OverlayState.ComboCapture
            val capCode = ev.nativeKeyEvent.keyCode
            val capBack = k == Key.ButtonB || k == Key.Escape || capCode == android.view.KeyEvent.KEYCODE_BACK
            val capClear = k == Key.ButtonX
            val capSave = capCode != android.view.KeyEvent.KEYCODE_BUTTON_START &&
                (k == Key.ButtonA || k == Key.DirectionCenter || k == Key.Enter ||
                    k == Key.NumPadEnter || k == Key.Spacebar)
            when {
                capBack -> {
                    sfx.play(Slot.BACK)
                    modal = null
                }
                capClear -> settingsCtrl.clearComboCapture()
                capSave -> settingsCtrl.saveComboCapture()
                ev.nativeKeyEvent.repeatCount == 0 && !QuickCombo.isReserved(capCode) -> {
                    val startFresh = m.pressed.isEmpty()
                    val pressed = (m.pressed + capCode).distinct().take(QuickCombo.MAX_KEYS)
                    val keys = when {
                        pressed.size >= QuickCombo.MIN_KEYS -> pressed
                        startFresh -> emptyList()
                        else -> m.keys
                    }
                    modal = m.copy(keys = keys, pressed = pressed)
                }
                else -> Unit
            }
            return true
        }
        // 诊断结果弹窗（Root 能力自检）：A/B/BACK/X 关闭，其余键吞掉。
        if (modal is OverlayState.Diag) {
            if (k == Key.ButtonA || k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter ||
                k == Key.Spacebar || k == Key.ButtonB || k == Key.Escape || k == Key.ButtonX ||
                ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK
            ) {
                modal = null
            }
            return true
        }
        // 启动遮罩在最顶层：B/BACK 取消遮罩（若启动 intent 还没发出，连着取消这次启动），
        // 其余键一律吃掉，免得遮罩背后的主页又启动一次。
        if (launchOverlay != null) {
            if (k == Key.ButtonB || k == Key.Escape ||
                ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK
            ) {
                launchCtrl.cancelPendingLaunch()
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
        // Shoulder buttons on the pad: LB/RB (L1/R1) switch columns, LT/RT (L2/R2) step A-Z.
        val keyCode = ev.nativeKeyEvent.keyCode
        val optKey = k == Key.Menu
        // Switch 习惯的「−」(SELECT) 与旧 MENU 键：资料库进入/退出多选。
        val selectKey = k == Key.Menu || keyCode == android.view.KeyEvent.KEYCODE_BUTTON_SELECT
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
        if (modal is OverlayState.Setup) {
            val m = modal as OverlayState.Setup
            fun setSetup(step: Int, sel: Int) {
                modal = OverlayState.Setup(step = step, sel = sel)
            }
            when (m.step) {
                0 -> when {
                    left || right || up || down -> setSetup(0, if (m.sel == 0) 1 else 0)
                    okKey || startKey -> if (m.sel == 0) {
                        setSetup(1, 0)
                    } else settingsCtrl.finishSetup(false)
                    bKey || xKey || keyCode == android.view.KeyEvent.KEYCODE_BACK -> settingsCtrl.finishSetup(false)
                }
                1 -> when {
                    up || down -> setSetup(1, (m.sel + if (up) 3 else 1) % 4)
                    left || right -> when (m.sel) {
                        0 -> Store.update { it.copy(netCover = !it.netCover) }
                        1 -> Store.update { it.copy(netIntro = !it.netIntro) }
                        2 -> setSetup(1, 3)
                        3 -> setSetup(1, 2)
                    }
                    okKey || startKey -> when (m.sel) {
                        0 -> Store.update { it.copy(netCover = !it.netCover) }
                        1 -> Store.update { it.copy(netIntro = !it.netIntro) }
                        2 -> setSetup(0, 1)
                        3 -> setSetup(2, 0)
                    }
                    backKey -> setSetup(0, 1)
                    xKey -> settingsCtrl.finishSetup(false)
                }
                else -> when {
                    left || right || up || down -> setSetup(2, if (m.sel == 0) 1 else 0)
                    okKey || startKey -> settingsCtrl.finishSetup(m.sel == 1)
                    backKey -> setSetup(1, 3)
                    xKey -> settingsCtrl.finishSetup(false)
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
        if (modal is OverlayState.CloseConfirm) {
            val m = modal as OverlayState.CloseConfirm
            when {
                left -> {
                    modal = m.copy(index = 0)
                }
                right -> {
                    modal = m.copy(index = 1)
                }
                okKey -> {
                    if (m.index == 1) infoCtrl.confirmClose() else {
                        modal = null
                    }
                }
                backKey -> {
                    modal = null
                }
                else -> Unit
            }
            return true
        }

        // 清除数据确认框：同样独占所有按键，防止穿透。
        if (modal is OverlayState.ClearData) {
            val m = modal as OverlayState.ClearData
            when {
                left -> {
                    modal = m.copy(index = 0)
                }
                right -> {
                    modal = m.copy(index = 1)
                }
                okKey -> {
                    if (m.index == 1) infoCtrl.confirmClearData() else {
                        modal = m.under
                    }
                }
                backKey -> {
                    modal = m.under
                }
                else -> Unit
            }
            return true
        }

        // 换游戏确认框：左右切换「取消 / 关闭并开始」，默认聚焦取消；A 执行，B/BACK 取消。
        if (modal is OverlayState.SwitchAsk) {
            val m = modal as OverlayState.SwitchAsk
            when {
                left -> modal = m.copy(sel = 0)
                right -> modal = m.copy(sel = 1)
                okKey -> if (m.sel == 1) launchCtrl.confirmSwitch() else modal = null
                backKey -> {
                    modal = null
                }
                else -> Unit
            }
            return true
        }

        // 内置文件/目录选择器：上下选行，A 进入目录/确定文件，X 选当前目录（目录模式），B 关闭。
        if (modal is OverlayState.Pick) {
            val p = modal as OverlayState.Pick
            val n = p.entries.size
            val dirMode = p.mode == "tree" || p.mode == "export_cfg" || p.mode == "soundpack"
            when {
                up -> if (n > 0) modal = p.copy(index = (p.index - 1 + n) % n)
                down -> if (n > 0) modal = p.copy(index = (p.index + 1) % n)
                okKey -> {
                    val f = p.entries.getOrNull(p.index.coerceIn(0, (n - 1).coerceAtLeast(0)))
                    if (f != null) pickerCtrl.confirm(f)
                    else if (dirMode) pickerCtrl.chooseDir()
                }
                xKey -> if (dirMode) pickerCtrl.chooseDir() else pickerCtrl.goUp()
                startKey -> if (dirMode) pickerCtrl.chooseDir()
                left -> pickerCtrl.goUp()
                backKey -> modal = null
                else -> Unit
            }
            return true
        }

        // 电源弹层打开时独占全部按键，避免按键穿透到下层页面。
        if (modal is OverlayState.Power) {
            val m = modal as OverlayState.Power
            val count = if (m.level == 0) 3 else 4
            when {
                up -> {
                    modal = m.copy(index = (m.index - 1 + count) % count)
                }
                down -> {
                    modal = m.copy(index = (m.index + 1) % count)
                }
                okKey -> settingsCtrl.activatePower(m.level, m.index)
                backKey -> {
                    if (m.level == 1) {
                        modal = OverlayState.Power(level = 0, index = 1)
                    } else {
                        modal = null
                    }
                }
                else -> Unit
            }
            return true
        }

        // 头像选择弹层：预置头像（行优先 6 列网格）+ 从相册选择 + 取消。
        // 可从设置直接打开（UserAvatar），也可叠在用户卡片上（UserProfile.avatar）。
        val avatarSel = when (val cur = modal) {
            is OverlayState.UserAvatar -> cur.sel
            is OverlayState.UserProfile -> cur.avatar?.sel
            else -> null
        }
        if (avatarSel != null) {
            fun setAvatarSel(n: Int) {
                when (val cur = modal) {
                    is OverlayState.UserAvatar -> modal = cur.copy(sel = n)
                    is OverlayState.UserProfile ->
                        if (cur.avatar != null) modal = cur.copy(avatar = cur.avatar.copy(sel = n))
                    else -> Unit
                }
            }
            val cols = AVATAR_GRID_COLS
            val presetN = presetAvatarCount
            val album = avatarPickAlbumIndex
            val cancel = avatarPickCancelIndex
            val inPreset = avatarSel in 0 until presetN
            val row = avatarSel / cols
            val col = avatarSel % cols
            val lastRow = (presetN + cols - 1) / cols - 1
            when {
                left || right -> {
                    val dir = if (right) 1 else -1
                    setAvatarSel(when {
                        inPreset -> (avatarSel + dir).coerceIn(0, presetN - 1)
                        avatarSel == album -> cancel
                        avatarSel == cancel -> album
                        else -> avatarSel
                    })
                }
                up -> {
                    setAvatarSel(when {
                        avatarSel == cancel -> album
                        avatarSel == album -> if (presetN > 0) lastRow * cols + minOf(col, cols - 1) else album
                        inPreset && row > 0 -> avatarSel - cols
                        inPreset -> avatarSel
                        else -> avatarSel
                    })
                }
                down -> {
                    setAvatarSel(when {
                        inPreset && row < lastRow -> avatarSel + cols
                        inPreset -> album
                        avatarSel == album -> cancel
                        else -> avatarSel
                    })
                }
                okKey -> userCtrl.chooseAvatar(avatarSel)
                backKey || xKey -> userCtrl.chooseAvatar(cancel)
                else -> Unit
            }
            return true
        }

        // 个人资料弹层：上下移动，A 触发，B/X 取消。0 改名 / 1 换头像 / 2 查看全部游玩统计 / 3 取消。
        if (modal is OverlayState.UserProfile) {
            val m = modal as OverlayState.UserProfile
            val n = 4
            val prev = { modal = m.copy(sel = (m.sel - 1 + n) % n) }
            val next = { modal = m.copy(sel = (m.sel + 1) % n) }
            when {
                up -> prev()
                down -> next()
                left -> prev()
                right -> next()
                okKey -> {
                    when (m.sel) {
                        0 -> {
                            modal = OverlayState.Rename(field = "user_rename", draft = settings.nickname)
                        }
                        1 -> {
                            modal = m.copy(avatar = AvatarPick(avatarPickIndex(settings.avatar)))
                        }
                        2 -> {
                            modal = OverlayState.Stats(scroll = 0)
                        }
                        else -> {
                            modal = null
                        }
                    }
                }
                backKey || xKey -> {
                    modal = null
                }
                else -> Unit
            }
            return true
        }

        // 存储与数据面板：▲▼ 选行，A 清理可清理项，B/X 关闭。
        if (modal is OverlayState.Storage) {
            val m = modal as OverlayState.Storage
            val items = m.report?.items.orEmpty()
            when {
                up && items.isNotEmpty() -> modal = m.copy(sel = (m.sel - 1 + items.size) % items.size)
                down && items.isNotEmpty() -> modal = m.copy(sel = (m.sel + 1) % items.size)
                okKey -> settingsCtrl.storagePick(m.sel)
                backKey || xKey -> modal = null
                else -> Unit
            }
            return true
        }

        // 自更新弹框：清单 → 下载 → 校验 → 安装；左右切按钮，上下滚说明，B 关闭并取消任务。
        if (modal is OverlayState.Update) {
            val m = modal as OverlayState.Update
            val n = infoCtrl.updateButtonCount()
            when {
                left -> {
                    modal = m.copy(sel = (m.sel - 1 + n) % n)
                }
                right -> {
                    modal = m.copy(sel = (m.sel + 1) % n)
                }
                up -> scope.launch { updScrollState.animateScrollBy(-120f) }
                down -> scope.launch { updScrollState.animateScrollBy(120f) }
                backKey -> {
                    infoCtrl.closeUpdate()
                }
                okKey -> infoCtrl.updateAct(m.sel)
                else -> Unit
            }
            return true
        }

        // 顶层确认框的按键块必须排在所有弹层之前（真机踩过的坑：被背后弹层截胡）。
        if (modal is OverlayState.Uninstall) {
            val m = modal as OverlayState.Uninstall
            when {
                left -> {
                    modal = m.copy(index = 0)
                }
                right -> {
                    modal = m.copy(index = 1)
                }
                backKey -> {
                    modal = m.under
                }
                okKey -> {
                    if (m.index == 1) infoCtrl.confirmUninstall() else {
                        modal = m.under
                    }
                }
                else -> Unit
            }
            return true
        }
        // 软件信息弹层独占按键。缺这块时，弹层打开后方向键/A 会穿透到主界面
        // （按 A 直接把背后选中的游戏启动了），B 也关不掉。
        // level 0 = 左栏分类（上下换分类），level 1 = 右栏条目（A 执行、左右换栏、B 回分类）。
        val sheetInfoG = modal as? OverlayState.InfoGame
        val sheetInfoA = modal as? OverlayState.InfoApp
        if (modal is OverlayState.InfoGame || modal is OverlayState.InfoApp) {
            val sheetGame = sheetInfoG?.game
            val sheetApp = sheetInfoA?.app
            val level = sheetInfoG?.level ?: sheetInfoA!!.level
            val menu = sheetInfoG?.menu ?: sheetInfoA!!.menu
            val row = sheetInfoG?.row ?: sheetInfoA!!.row
            fun setSheet(levelNew: Int = level, menuNew: Int = menu, rowNew: Int = row) {
                when {
                    sheetInfoG != null -> modal = sheetInfoG.copy(level = levelNew, menu = menuNew, row = rowNew)
                    sheetInfoA != null -> modal = sheetInfoA.copy(level = levelNew, menu = menuNew, row = rowNew)
                }
            }
            val menuCount = if (sheetGame != null) {
                infoMenus(libCtrl.isOnHome(LibItem.Game(sheetGame))).size
            } else if (sheetApp?.isSteam == true || sheetApp?.isMoonlight == true) {
                infoMenus(libCtrl.isOnHome(LibItem.App(sheetApp))).size
            } else APP_INFO_MENUS.size
            val sheetRows = if (sheetGame != null) {
                infoRows(
                    menu, sheetGame, settingsLive.value,
                    GameIntro.decode(settingsLive.value.descriptions[sheetGame.key]), infoBusy,
                    libCtrl.isOnHome(LibItem.Game(sheetGame)),
                    saveSizeText, saveHasBackup
                )
            } else {
                appInfoRows(
                    menu, sheetApp!!, libCtrl.isOnHome(LibItem.App(sheetApp)), ctx, settingsLive.value, appSize,
                    hasCover = settingsLive.value.covers.containsKey(sheetApp.key)
                )
            }
            val rowCount = sheetRows.size.coerceAtLeast(1)
            if (level == 0) {
                when {
                    up -> setSheet(menuNew = (menu - 1 + menuCount) % menuCount, rowNew = 0)
                    down -> setSheet(menuNew = (menu + 1) % menuCount, rowNew = 0)
                    right || okKey -> setSheet(levelNew = 1, rowNew = 0)
                    backKey -> modal = null
                    else -> Unit
                }
            } else {
                when {
                    up -> setSheet(rowNew = (row - 1 + rowCount) % rowCount)
                    down -> setSheet(rowNew = (row + 1) % rowCount)
                    left -> setSheet(levelNew = 0)
                    okKey -> {
                        val r = row.coerceIn(0, rowCount - 1)
                        if (r != row) setSheet(rowNew = r)
                        android.util.Log.i(
                            "DHAI",
                            "confirm menu=$menu row=$r level=$level rows=${sheetRows.map { it.id }}"
                        )
                        if (sheetGame != null) infoCtrl.activateInfoRow(r) else infoCtrl.activateAppInfoRow(r)
                    }
                    backKey -> setSheet(levelNew = 0)
                    else -> Unit
                }
            }
            return true
        }

        // 使用说明书弹层：上下滚动，B/BACK/X 关闭，其余键吞掉。
        if (modal is OverlayState.Manual) {
            val m = modal as OverlayState.Manual
            val maxTop = (MANUAL_LINES.size - 14).coerceAtLeast(0)
            when {
                up -> {
                    modal = m.copy(scroll = (m.scroll - 1).coerceAtLeast(0))
                }
                down -> {
                    modal = m.copy(scroll = (m.scroll + 1).coerceAtMost(maxTop))
                }
                backKey || xKey -> {
                    modal = null
                }
                else -> Unit
            }
            return true
        }

        // 游玩统计弹层：上下滚动，B/BACK/X 关闭，其余键吞掉。
        if (modal is OverlayState.Stats) {
            val m = modal as OverlayState.Stats
            val maxTop = (statsListSize - STATS_ROWS).coerceAtLeast(0)
            when {
                up -> {
                    modal = m.copy(scroll = (m.scroll - 1).coerceAtLeast(0))
                }
                down -> {
                    modal = m.copy(scroll = (m.scroll + 1).coerceAtMost(maxTop))
                }
                backKey || xKey -> {
                    modal = null
                }
                else -> Unit
            }
            return true
        }

        // 关于弹层：上下滚动说明，B/BACK/X/A 关闭。
        if (modal is OverlayState.About) {
            when {
                up -> scope.launch { aboutScrollState.animateScrollBy(-120f) }
                down -> scope.launch { aboutScrollState.animateScrollBy(120f) }
                backKey || xKey || okKey -> modal = null
                else -> Unit
            }
            return true
        }
        // 快捷按键动作选择弹层：上下选，A 确定，B 关闭。
        if (modal is OverlayState.ActionPicker) {
            val m = modal as OverlayState.ActionPicker
            val count = app.droidhand.launcher.data.ShortcutActions.entries.size + 1
            val cur = m.index.coerceIn(0, count - 1)
            when {
                up -> {
                    if (cur > 0) { sfx.play(Slot.MOVE); modal = m.copy(index = cur - 1) }
                }
                down -> {
                    if (cur < count - 1) { sfx.play(Slot.MOVE); modal = m.copy(index = cur + 1) }
                }
                okKey -> settingsCtrl.applyActionPick(m.slot, cur)
                backKey || xKey || yKey -> {
                    sfx.play(Slot.BACK)
                    modal = null
                }
                else -> Unit
            }
            return true
        }
        // 背键映射弹层：左右切换「映射键 / 映射目标」栏位，上下选择，A 确定/应用，B 关闭。
        if (modal is OverlayState.KeyMap) {
            val m = modal as OverlayState.KeyMap
            val slots = app.droidhand.launcher.data.ShortcutSlots.backSlots
            val actionCount = app.droidhand.launcher.data.ShortcutActions.entries.size + 1
            val ki = m.keyIdx.coerceIn(0, slots.lastIndex)
            val ai = m.actionIdx.coerceIn(0, actionCount - 1)
            fun bindingIndex(k: Int): Int =
                app.droidhand.launcher.data.ShortcutActions.actionIndex(Store.state.value.shortcutAction(slots[k]))
            when {
                left -> if (m.pane == 1) {
                    sfx.play(Slot.MOVE)
                    modal = m.copy(pane = 0, keyIdx = ki, actionIdx = ai)
                }
                right -> if (m.pane == 0) {
                    sfx.play(Slot.MOVE)
                    modal = m.copy(pane = 1, keyIdx = ki, actionIdx = bindingIndex(ki))
                }
                up -> if (m.pane == 0) {
                    if (ki > 0) {
                        sfx.play(Slot.MOVE)
                        modal = m.copy(keyIdx = ki - 1, actionIdx = bindingIndex(ki - 1))
                    }
                } else if (ai > 0) {
                    sfx.play(Slot.MOVE)
                    modal = m.copy(actionIdx = ai - 1)
                }
                down -> if (m.pane == 0) {
                    if (ki < slots.lastIndex) {
                        sfx.play(Slot.MOVE)
                        modal = m.copy(keyIdx = ki + 1, actionIdx = bindingIndex(ki + 1))
                    }
                } else if (ai < actionCount - 1) {
                    sfx.play(Slot.MOVE)
                    modal = m.copy(actionIdx = ai + 1)
                }
                okKey -> if (m.pane == 0) {
                    modal = m.copy(pane = 1, keyIdx = ki, actionIdx = bindingIndex(ki))
                } else {
                    settingsCtrl.applyKeyMap(ki, ai)
                }
                backKey || xKey || yKey -> {
                    sfx.play(Slot.BACK)
                    modal = null
                }
                else -> Unit
            }
            return true
        }

        // 主题自定义颜色选择弹层：▲▼ 选 RGB 通道 / 恢复默认 / 应用，◀▶ 调通道，A 确定，B 取消。
        if (modal is OverlayState.ColorPicker) {
            val m = modal as OverlayState.ColorPicker
            when {
                up -> { sfx.play(Slot.MOVE); modal = m.copy(sel = (m.sel - 1 + 5) % 5) }
                down -> { sfx.play(Slot.MOVE); modal = m.copy(sel = (m.sel + 1) % 5) }
                left -> if (m.sel in 0..2) {
                    sfx.play(Slot.MOVE)
                    modal = m.copy(argb = colorPickerAdjust(m.argb, m.sel, -8))
                }
                right -> if (m.sel in 0..2) {
                    sfx.play(Slot.MOVE)
                    modal = m.copy(argb = colorPickerAdjust(m.argb, m.sel, 8))
                }
                okKey -> when (m.sel) {
                    3 -> { applyThemeColor(m.field, themeColorDefault(m.field)); modal = null }
                    4 -> { applyThemeColor(m.field, m.argb); modal = null }
                    else -> Unit
                }
                backKey || xKey || yKey -> { sfx.play(Slot.BACK); modal = null }
                else -> Unit
            }
            return true
        }
        // 主题壁纸选择弹层：2 列网格；方向键选，A 确定，B 关闭。
        if (modal is OverlayState.WallpaperPick) {
            val m = modal as OverlayState.WallpaperPick
            val count = app.droidhand.launcher.data.Wallpaper.itemCount(m.slot)
            val cols = 2
            val cur = m.index.coerceIn(0, count - 1)
            when {
                up -> {
                    val n = cur - cols
                    if (n >= 0) { sfx.play(Slot.MOVE); modal = m.copy(index = n) }
                }
                down -> {
                    val n = cur + cols
                    if (n < count) { sfx.play(Slot.MOVE); modal = m.copy(index = n) }
                }
                left -> {
                    if (cur % cols != 0) { sfx.play(Slot.MOVE); modal = m.copy(index = cur - 1) }
                }
                right -> {
                    if (cur % cols != cols - 1 && cur + 1 < count) { sfx.play(Slot.MOVE); modal = m.copy(index = cur + 1) }
                }
                okKey -> settingsCtrl.applyWallpaperPick(cur, m.slot)
                backKey || xKey || yKey -> {
                    sfx.play(Slot.BACK)
                    modal = null
                }
                else -> Unit
            }
            return true
        }
        // 快速设置项目配置：选行 / 显示隐藏 / 上下移动 / X 恢复默认 / B 返回。
        if (modal is OverlayState.QuickLayout) {
            val m = modal as OverlayState.QuickLayout
            val order = QuickRowConfig.normalizeOrder(settings.quickRowOrder)
            val hidden = QuickRowConfig.normalizeHidden(settings.quickRowHidden)
            val rows = QuickItems.configRows(order)
            val cur = m.index.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
            val rowId = rows.getOrNull(cur)?.id
            when {
                up -> {
                    sfx.play(Slot.MOVE)
                    modal = m.copy(index = (cur - 1).coerceAtLeast(0))
                }
                down -> {
                    sfx.play(Slot.MOVE)
                    modal = m.copy(index = (cur + 1).coerceAtMost(rows.lastIndex.coerceAtLeast(0)))
                }
                okKey && rowId != null -> {
                    val nh = QuickRowConfig.toggleHidden(order, hidden, rowId)
                    if (nh == null) {
                        toast(ctx, "至少保留 1 项可见")
                    } else {
                        sfx.play(Slot.CONFIRM)
                        Store.update { it.copy(quickRowHidden = nh) }
                    }
                }
                left && cur > 0 -> {
                    sfx.play(Slot.MOVE)
                    Store.update { it.copy(quickRowOrder = QuickRowConfig.moveOrder(order, cur, cur - 1)) }
                    modal = m.copy(index = cur - 1)
                }
                right && cur < rows.lastIndex -> {
                    sfx.play(Slot.MOVE)
                    Store.update { it.copy(quickRowOrder = QuickRowConfig.moveOrder(order, cur, cur + 1)) }
                    modal = m.copy(index = cur + 1)
                }
                xKey -> {
                    sfx.play(Slot.CONFIRM)
                    Store.update {
                        it.copy(
                            quickRowOrder = QuickRowConfig.DEFAULT_ORDER,
                            quickRowHidden = QuickRowConfig.DEFAULT_HIDDEN,
                        )
                    }
                    modal = m.copy(index = 0)
                    toast(ctx, "已恢复默认快速设置")
                }
                backKey || yKey -> {
                    sfx.play(Slot.BACK)
                    modal = null
                }
                else -> Unit
            }
            return true
        }

        val pageHandled: Boolean = when (page) {
            Page.HOME -> {
                if (zone == Zone.TILES) {
                    when {
                        left || lbKey -> {
                            if (homeTilesLive.value.isNotEmpty()) {
                                val nx = (tileIndex - 1).coerceAtLeast(0)
                                if (nx != tileIndex) {
                                    tileIndex = nx
                                    selectedHomeKey = homeTilesLive.value.getOrNull(nx)?.key
                                }
                            }
                        }
                        right || rbKey -> {
                            if (homeTilesLive.value.isNotEmpty()) {
                                val nx = (tileIndex + 1).coerceAtMost(homeTilesLive.value.lastIndex)
                                if (nx != tileIndex) {
                                    tileIndex = nx
                                    selectedHomeKey = homeTilesLive.value.getOrNull(nx)?.key
                                }
                            }
                        }
                        down -> {
                            zone = Zone.BAR
                            barIndex = 0
                        }
                        // 上：磁贴行 → 左上角用户头像（A 打开用户/切换用户，下/右回磁贴）。
                        up -> {
                            zone = Zone.AVATAR
                        }
                        backKey -> {
                            zone = Zone.TILES
                        }
                        okKey -> homeTilesLive.value.getOrNull(tileIndex)?.let { tile ->
                            selectedHomeKey = tile.key
                            when (tile) {
                                is HomeTile.Game -> launchCtrl.launch(tile.e)
                                is HomeTile.App -> launchCtrl.launchApp(tile.a)
                                is HomeTile.Stream -> launchCtrl.activateStreamTile(tile.host)
                            }
                        }
                        // + opens this game's 软件信息 sheet; with nothing selected it does nothing.
                        // Y 选项菜单已并入 + 软件信息 → 管理；Y 不再触发。
                        startKey -> homeTilesLive.value.getOrNull(tileIndex)?.let {
                            when (it) {
                                is HomeTile.Game -> infoCtrl.openSoftwareInfo(it.e)
                                is HomeTile.App -> infoCtrl.openAppInfo(it.a)
                                is HomeTile.Stream -> moonCtrl.openMoonlightHosts(fromHosts = true, selectUuid = it.host.uuid, backTo = Page.HOME)
                            }
                        }
                        yKey -> Unit
                        xKey -> {
                            if (Store.runningOrNull() == null) {
                                toast(ctx, "没有正在运行的软件")
                            } else {
                                modal = OverlayState.CloseConfirm(index = 0)
                            }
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
                        backKey -> zone = Zone.TILES
                        okKey -> {
                            sfx.play(Slot.CONFIRM)
                            userCtrl.openUserProfile()
                        }
                        down || right -> zone = Zone.TILES
                        left || up -> Unit
                        yKey -> userCtrl.openUserProfile()
                        xKey -> {
                            if (Store.runningOrNull() == null) {
                                toast(ctx, "没有正在运行的软件")
                            } else {
                                modal = OverlayState.CloseConfirm(index = 0)
                            }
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
                        backKey -> zone = Zone.TILES
                        left || lbKey -> {
                            barIndex = (barIndex - 1 + HOME_BAR.size) % HOME_BAR.size
                        }
                        right || rbKey -> {
                            barIndex = (barIndex + 1) % HOME_BAR.size
                        }
                        up -> {
                            zone = Zone.TILES
                        }
                        okKey -> {
                            shellCtrl.activateBar(barIndex)
                        }
                        // No game is selected while the dock has focus: + / Y stay idle.
                        startKey -> Unit
                        yKey -> Unit
                        xKey -> {
                            if (Store.runningOrNull() == null) {
                                toast(ctx, "没有正在运行的软件")
                            } else {
                                modal = OverlayState.CloseConfirm(index = 0)
                            }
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
                    // 多选模式：A 勾选、+ 加入主页、X 隐藏、Y 移除（移出资料库）、B 完成、−/MENU 退出。
                    libSelect -> when {
                        okKey -> list.getOrNull(libIndex)?.let { libCtrl.toggleLibSel(it) }
                        startKey -> libCtrl.batchPinLib()
                        xKey -> libCtrl.batchHideLib()
                        yKey -> libCtrl.batchRemoveLib()
                        ltKey -> libCtrl.batchRefreshCovers()
                        rtKey -> libCtrl.batchRescan()
                        optKey || selectKey -> libCtrl.exitLibSelect()
                        backKey -> libCtrl.exitLibSelect()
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
                    rtKey -> libCtrl.nextLetter(1)
                    ltKey -> libCtrl.nextLetter(-1)
                    okKey -> list.getOrNull(libIndex)?.let { launchCtrl.launchItem(it) }
                    // + 打开软件信息；Y 打开选项菜单；X 搜索；−/MENU 多选。
                    startKey -> list.getOrNull(libIndex)?.let { item ->
                        when (item) {
                            is LibItem.Game -> infoCtrl.openSoftwareInfo(item.e)
                            is LibItem.App -> infoCtrl.openAppInfo(item.a)
                        }
                    }
                    xKey -> libCtrl.openLibSearch()
                    yKey -> Unit // Y 选项菜单已并入 + 软件信息 → 管理
                    optKey || selectKey -> libCtrl.enterLibSelect(null)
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
                    okKey -> libCtrl.activatePinRow(pinIndex)
                    // + again does nothing here; B goes back to the library the page came from.
                    backKey -> {
                        pinItem = null
                        page = library.pinBackPage.value
                    }
                    else -> return false
                }
                true
            }

            Page.STORE -> {
                val shown = shopVisible(storeUi.catalog.value, library.games.value, storeUi.filter.value)
                val last = shown.lastIndex.coerceAtLeast(0)
                if (storeUi.index.value > last) storeUi.index.value = last
                when {
                    left -> {
                        if (storeUi.index.value > 0) storeUi.index.value =
                            (storeUi.index.value - 1).coerceAtMost(last)
                    }
                    right -> {
                        if (storeUi.index.value < last) storeUi.index.value++
                    }
                    up -> {
                        storeUi.index.value = (storeUi.index.value - SHOP_COLS).coerceAtLeast(0)
                    }
                    down -> {
                        storeUi.index.value = (storeUi.index.value + SHOP_COLS).coerceAtMost(last)
                    }
                    xKey -> shopCtrl.cycleFilter()
                    startKey -> shopCtrl.refresh()
                    optKey -> shopCtrl.openStoreSourceSetting()
                    okKey -> {
                        when {
                            settings.storeUrl.isBlank() -> shopCtrl.openStoreSourceSetting()
                            storeUi.catalog.value == null -> shopCtrl.refresh()
                            else -> shown.getOrNull(storeUi.index.value)?.let { shopCtrl.activate(it) }
                        }
                    }
                    backKey -> {
                        sfx.play(Slot.BACK)
                        page = Page.HOME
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
                    PadAxes.reset()
                    // 退出测试页回到上级设置页（保留原分类/选中行）。
                    page = Page.SETTINGS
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
                            modal = back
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
                if (modal is OverlayState.AlbumSelect) {
                    val m = modal as OverlayState.AlbumSelect
                    val total = album.albumFolders.value.size + 1
                    when {
                        left || up -> modal = m.copy(page = 1, folderIndex = (m.folderIndex - 1 + total) % total)
                        right || down -> modal = m.copy(page = 1, folderIndex = (m.folderIndex + 1) % total)
                        okKey -> {
                            if (m.folderIndex <= 0) albumCtrl.showAllFolders()
                            else album.albumFolders.value.getOrNull(m.folderIndex - 1)?.let { albumCtrl.toggleFolder(it) }
                        }
                        xKey -> albumCtrl.showAllFolders()
                        backKey -> albumCtrl.closeFolders()
                        else -> return false
                    }
                    return true
                }
                // 选项弹层打开时：上下选、A 执行、B/BACK 关闭，其它键吞掉。
                if (modal is OverlayState.AlbumMenu) {
                    val m = modal as OverlayState.AlbumMenu
                    val items = albumMenuItems(albumShots.getOrNull(m.viewing?.index ?: albumIndex), m.batch)
                    when {
                        up -> modal = m.copy(index = (m.index - 1 + items.size) % items.size)
                        down -> modal = m.copy(index = (m.index + 1) % items.size)
                        okKey -> albumCtrl.action(items[m.index.coerceIn(0, items.lastIndex)].second)
                        backKey || xKey -> modal = m.viewing
                        else -> return false
                    }
                    return true
                }
                if (modal is OverlayState.AlbumViewing) {
                    val m = modal as OverlayState.AlbumViewing
                    val shotNow = albumShots.getOrNull(m.index)
                    val videoActive = shotNow?.isVideo == true && album.videoUri.value == shotNow.uri
                    when {
                        left -> {
                            if (videoActive) {
                                if (album.videoPrepared.value) albumCtrl.seekVideoBy(-5_000L)
                            } else if (m.index > 0) {
                                modal = m.copy(index = m.index - 1)
                                albumIndex = m.index - 1
                            }
                        }
                        right -> {
                            if (videoActive) {
                                if (album.videoPrepared.value) albumCtrl.seekVideoBy(5_000L)
                            } else if (m.index < total - 1) {
                                modal = m.copy(index = m.index + 1)
                                albumIndex = m.index + 1
                            }
                        }
                        okKey -> {
                            if (m.pickAvatar) {
                                albumCtrl.confirmAvatarShot(shotNow)
                            } else if (shotNow != null && shotNow.isVideo) {
                                if (album.videoUri.value == shotNow.uri) albumCtrl.toggleVideoPlay()
                                else albumCtrl.startVideo(shotNow)
                                sfx.play(Slot.CONFIRM)
                            } else {
                                modal = null
                            }
                        }
                        menuKey -> {
                            if (!m.pickAvatar) {
                                if (videoActive) albumCtrl.pauseVideo()
                                modal = OverlayState.AlbumMenu(index = 0, viewing = m)
                            }
                        }
                        backKey -> {
                            albumCtrl.stopVideo()
                            modal = if (m.pickAvatar) OverlayState.AlbumPickAvatar else null
                        }
                        else -> return false
                    }
                } else {
                    val inPickAvatar = modal is OverlayState.AlbumPickAvatar
                    val selecting = album.albumSelect.value
                    if (album.albumRailFocused.value) {
                        val row = album.albumRailIndex.value.coerceIn(0, ALBUM_RAIL_ROWS - 1)
                        when {
                            up -> album.albumRailIndex.value = (row - 1 + ALBUM_RAIL_ROWS) % ALBUM_RAIL_ROWS
                            down -> album.albumRailIndex.value = (row + 1) % ALBUM_RAIL_ROWS
                            okKey -> albumCtrl.activateRailRow(row)
                            left -> albumCtrl.cycleRailRow(row, -1)
                            right -> albumCtrl.cycleRailRow(row, 1)
                            backKey || yKey -> albumCtrl.collapseRail()
                            else -> Unit
                        }
                    } else {
                        val cols = settings.albumCols.coerceIn(3, 6)
                        when {
                            left -> {
                                if (total > 0) albumIndex = (albumIndex - 1).coerceAtLeast(0)
                            }
                            right -> {
                                if (total > 0) albumIndex = (albumIndex + 1).coerceAtMost(total - 1)
                            }
                            up -> {
                                if (total > 0) albumIndex = (albumIndex - cols).coerceAtLeast(0)
                            }
                            down -> {
                                if (total > 0) albumIndex = (albumIndex + cols).coerceAtMost(total - 1)
                            }
                            okKey -> {
                                if (total > 0) {
                                    if (selecting) {
                                        albumShots.getOrNull(albumIndex)?.let { albumCtrl.toggleAlbumSelect(it) }
                                    } else {
                                        // 选头像模式也先进大图预览，确认后按 A 才设为头像。
                                        modal = OverlayState.AlbumViewing(index = albumIndex, pickAvatar = inPickAvatar)
                                        sfx.play(Slot.CONFIRM)
                                    }
                                }
                            }
                            // Y：展开并聚焦左侧选项栏（必须在 menuKey 之前——menuKey 里面包含 yKey）。
                            yKey -> {
                                if (!selecting) albumCtrl.expandRail()
                            }
                            // 多选里 X = 全选/取消全选；普通网格保持 X 与 + 同为选项菜单。
                            xKey -> {
                                if (selecting) {
                                    albumCtrl.selectAllAlbum()
                                } else if (total > 0 && !inPickAvatar) {
                                    modal = OverlayState.AlbumMenu(index = 0, viewing = null)
                                }
                            }
                            selectKey -> {
                                if (!inPickAvatar) {
                                    if (selecting) albumCtrl.exitAlbumSelect() else albumCtrl.enterAlbumSelect()
                                }
                            }
                            menuKey -> {
                                if (selecting) {
                                    if (total > 0) modal = OverlayState.AlbumMenu(index = 0, viewing = null, batch = true)
                                } else if (total > 0 && !inPickAvatar) {
                                    modal = OverlayState.AlbumMenu(index = 0, viewing = null)
                                }
                            }
                            backKey -> {
                                if (selecting) {
                                    albumCtrl.exitAlbumSelect()
                                } else {
                                    if (inPickAvatar) modal = null
                                    page = Page.HOME
                                }
                            }
                            else -> return false
                        }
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
                            moonCtrl.openMoonlightHosts(fromHosts = true)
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
                val actions = moonCtrl.actionsFor(mlHosts.getOrNull(moonHostIndex.coerceIn(0, (mlHosts.size - 1).coerceAtLeast(0))))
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
                        okKey -> actions.getOrNull(moonActionIndex)?.takeIf { it.enabled }?.let { moonCtrl.runAction(it.id) }
                        else -> return false
                    }
                }
                true
            }

            Page.THEME -> {
                val level = themeUi.level.value
                val section = themeUi.section.value.coerceIn(0, THEME_SECTION_COUNT - 1)
                when {
                    level == 0 -> when {
                        up -> { if (section >= 5) themeUi.section.value = section - 5; themeUi.row.value = 0 }
                        down -> { if (section < 5) themeUi.section.value = section + 5; themeUi.row.value = 0 }
                        left || lbKey -> { themeCtrl.moveSection(-1); sfx.play(Slot.MOVE) }
                        right || rbKey -> { themeCtrl.moveSection(1); sfx.play(Slot.MOVE) }
                        okKey -> { themeUi.level.value = 1; themeUi.row.value = 0; sfx.play(Slot.CONFIRM) }
                        backKey -> { sfx.play(Slot.BACK); page = Page.SETTINGS }
                        else -> return false
                    }
                    else -> when {
                        up -> themeCtrl.moveRow(-1)
                        down -> themeCtrl.moveRow(1)
                        left -> { themeCtrl.adjust(-1) }
                        right -> { themeCtrl.adjust(1) }
                        okKey -> { themeCtrl.activate() }
                        lbKey -> { themeCtrl.moveSection(-1); themeUi.row.value = 0; sfx.play(Slot.MOVE) }
                        rbKey -> { themeCtrl.moveSection(1); themeUi.row.value = 0; sfx.play(Slot.MOVE) }
                        backKey -> { sfx.play(Slot.BACK); themeUi.level.value = 0 }
                        else -> return false
                    }
                }
                true
            }

            Page.DIAG -> {
                when {
                    left || lbKey -> { diagCtrl.switchTab(-1); sfx.play(Slot.MOVE) }
                    right || rbKey -> { diagCtrl.switchTab(1); sfx.play(Slot.MOVE) }
                    up -> scope.launch { diagScrollState.animateScrollBy(-120f) }
                    down -> scope.launch { diagScrollState.animateScrollBy(120f) }
                    okKey -> { sfx.play(Slot.CONFIRM); diagCtrl.upload() }
                    backKey -> { sfx.play(Slot.BACK); page = Page.SETTINGS }
                    else -> return false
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
                            rowsLive.value.getOrNull(setIndex)?.let { settingsCtrl.activateSetting(it) }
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
    // dispatchKey-end（tools/check_overlays.py 扫描结束标记，勿删）
}
