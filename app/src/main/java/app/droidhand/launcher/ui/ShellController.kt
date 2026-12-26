package app.droidhand.launcher.ui

import android.content.Context
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.data.AppList
import app.droidhand.launcher.data.Caps
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameLauncher
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.PadKeyCapture
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.LibKind
import app.droidhand.launcher.data.LibTab
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.kindOf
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

    /** One action list shared by the A key and a tap on a menu row. */
    fun activateMenu(index: Int) {
        val modal = overlays.modal.value
        val g = (modal as? OverlayState.GameMenu)?.game
        val a = (modal as? OverlayState.AppMenu)?.app
        val settings = Store.state.value
        if (g != null) {
            when (index) {
                0 -> {
                    overlays.modal.value = null
                    libCtrl.openDetail(g)
                }
                1 -> {
                    overlays.modal.value = null
                    picker.pendingCover.value = g.key
                    pickerCtrl.open("cover")
                }
                2 -> {
                    // 轮换只在"能打开这个游戏文件形态"的宿主里转：确定读不了的没资格被指定。
                    val capable = Host.installed(ctx).filter { Caps.canLaunch(g, it) }
                    if (capable.isEmpty()) {
                        toast(ctx, "没有宿主能打开 ${g.format.label} 文件")
                    } else {
                        val cycle = capable.map { it.id }
                        val manual = settings.hostOverride[g.key]
                        val autoHost = Host.defaultFor(g.path, g.titleId, g.format, Host.installed(ctx))
                        val cur = manual ?: autoHost.id
                        val at = cycle.indexOf(cur)
                        // 自动 → 其它宿主依次轮换 → 自动；手动停在最后一个宿主时回到自动。
                        val next = when {
                            at < 0 -> cycle.firstOrNull()
                            at + 1 < cycle.size -> cycle[at + 1]
                            manual == null && cycle.size > 1 -> cycle.firstOrNull()
                            else -> null
                        }
                        setHost(g, next?.let { Host.of(it) })
                    }
                }
                3 -> {
                    // 启动参数编辑器：草稿 = 本游戏的覆盖，没有则预填宿主级默认。
                    overlays.modal.value = OverlayState.Rename(
                        field = "args",
                        draft = settings.gameArgs[g.key]
                            ?: settings.hostArgs[settings.hostOf(g).id]
                            ?: "",
                        targetKey = g.key,
                    )
                }
                4 -> {
                    val h = settings.hostOf(g)
                    if (!GameLauncher.installed(ctx, h)) toast(ctx, "${h.label} 没有安装")
                    else GameLauncher.addGame(ctx, g, h)
                    overlays.modal.value = null
                }
                5 -> {
                    val cur = settings.kindOf(LibItem.Game(g))
                    libCtrl.setKind(LibItem.Game(g), if (cur == LibKind.GAME) LibKind.APP else LibKind.GAME)
                }
                // 排序方式：只切排序，菜单留着让用户看到标签变化；7 = 关闭。
                6 -> libCtrl.cycleLibSort()
                else -> overlays.modal.value = null
            }
        } else if (a != null) {
            val hasCover = settings.covers.containsKey(a.key)
            val sortAt = if (hasCover) 3 else 2
            val kindAt = if (hasCover) 4 else 3
            when {
                index == 0 -> {
                    overlays.modal.value = null
                    launchCtrl.launchApp(a)
                }
                index == 1 -> {
                    overlays.modal.value = null
                    picker.pendingCover.value = a.key
                    pickerCtrl.open("cover")
                }
                hasCover && index == 2 -> {
                    Store.update { it.copy(covers = it.covers - a.key) }
                    overlays.modal.value = null
                    toast(ctx, "已恢复应用图标")
                }
                index == sortAt -> libCtrl.cycleLibSort()
                index == kindAt -> {
                    val cur = settings.kindOf(LibItem.App(a))
                    libCtrl.setKind(LibItem.App(a), if (cur == LibKind.GAME) LibKind.APP else LibKind.GAME)
                }
                else -> overlays.modal.value = null
            }
        }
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
