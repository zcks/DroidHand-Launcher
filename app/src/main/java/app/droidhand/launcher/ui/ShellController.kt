package app.droidhand.launcher.ui

import android.content.Context
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.data.AppList
import app.droidhand.launcher.data.Caps
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.PadKeyCapture
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.LibTab
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 顶层壳动作控制器：返回主页 / 底栏 6 键 / 资料库选项菜单。
 *
 * 取代 AppRoot 里同名局部函数；设置统一读 Store.state.value，不捕获重组快照。
 * 键盘收起依赖组合层的 LocalSoftwareKeyboardController，由组合层刷新 hideIme。
 */
internal class ShellController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val pageState: MutableState<Page>,
    private val home: HomeUiState,
    private val library: LibraryUiState,
    private val settingsUi: SettingsUiState,
    private val hostUi: HostUiState,
    private val overlays: OverlayUiState,
    private val picker: PickerUiState,
    private val launch: LaunchUiState,
    private val lockUi: LockUiState,
    private val albumCtrl: AlbumController,
    private val moonCtrl: MoonlightController,
    private val libCtrl: LibraryController,
    private val infoCtrl: InfoController,
    private val launchCtrl: LaunchController,
    private val pickerCtrl: PickerController,
    private val shopCtrl: ShopController,
) {
    /** 由组合层刷新。 */
    var hideIme: () -> Unit = {}
    /** 与 handleKey 同一处口径：当前是否有顶层弹层 / 锁屏 / 屏保 / 启动遮罩（由 AppRoot 刷新）。 */
    var modalUpNow: () -> Boolean = { false }

    fun setHost(e: GameEntry, host: Host?) {
        Store.update { s ->
            val m = s.hostOverride.toMutableMap()
            if (host == null) m.remove(e.key) else m[e.key] = host.id
            s.copy(hostOverride = m)
        }
    }

    // 短按 HOME / 系统 HOME 键：面板开着先收起；其余任何页面/弹层一律回到前端主页。
    // （锁屏和首启向导不在这里跳过，避免按 HOME 绕过。）
    fun goHomeFromAnywhere() {
        // 手柄按键测试页打开时 HOME 优先给测试页捕获，不触发回主页。
        if (PadKeyCapture.mounted) return
        val changed = pageState.value != Page.HOME || modalUpNow()
        // 首启向导在 modal 里，但 HOME 不能跳过它（与锁屏一样保留）。
        val modal = overlays.modal.value
        val wasRename = modal is OverlayState.Rename
        if (modal !is OverlayState.Setup) overlays.modal.value = null
        if (wasRename) hideIme()
        infoCtrl.closeUpdate()
        launchCtrl.cancelPendingLaunch()
        launch.wakeWaitJob.value?.cancel()
        launch.wakeWaitJob.value = null
        home.padPressed.clear()
        home.lastPadKey.value = null
        library.pinItem.value = null
        lockUi.idleSaverOpen.value = false
        library.detailGame.value = null
        library.detailBackToInfo.value = null
        library.libSelect.value = false
        library.libSel.value = emptySet()
        pageState.value = Page.HOME
        home.zone.value = Zone.TILES
        if (changed) KeyLog.write("ui HOME -> front page")
    }

    /** 底栏 7 键：全部游戏 / 商店 / 启动器更新 / 相册 / 手柄 / 设置 / 电源。 */
    fun activateBar(idx: Int) {
        sfx.play(Slot.CONFIRM)
        when (idx) {
            // HOME_BAR 顺序：全部游戏 / 商店 / 更新 / 相册 / 手柄 / 设置 / 电源
            0 -> {
                pageState.value = Page.LIBRARY
                library.libTab.value = LibTab.GAMES
                library.libLetter.value = null
                library.libSearch.value = ""
                library.libSelect.value = false
                library.libSel.value = emptySet()
                library.libIndex.value = 0
                scope.launch {
                    val fresh = withContext(Dispatchers.IO) { AppList.installed(ctx) }
                    library.apps.value = fresh
                }
            }
            1 -> shopCtrl.open()
            2 -> infoCtrl.beginUpdateCheck()
            3 -> albumCtrl.open()
            4 -> moonCtrl.openHostsHub()
            5 -> {
                pageState.value = Page.SETTINGS
                settingsUi.setLevel.value = 0
                settingsUi.setIndex.value = 0
            }
            6 -> overlays.modal.value = OverlayState.Power(level = 0, index = 0)
            else -> toast(ctx, "这个按钮还没接上功能")
        }
    }
}
