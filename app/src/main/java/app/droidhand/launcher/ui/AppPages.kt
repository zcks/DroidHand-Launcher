package app.droidhand.launcher.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameIntro
import app.droidhand.launcher.data.GameLauncher
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.LibKind
import app.droidhand.launcher.data.LibTab
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.PowerCtl
import app.droidhand.launcher.data.RootEnhance
import app.droidhand.launcher.data.Running
import app.droidhand.launcher.data.SaveBackup
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.QuickRowConfig
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.UiIdle
import app.droidhand.launcher.data.Updater
import app.droidhand.launcher.data.Wallpaper
import app.droidhand.launcher.data.effectiveDark
import app.droidhand.launcher.data.kindOf
import app.droidhand.launcher.data.libSortLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 页面与弹层的渲染输入（每次组合新建，派生列表为当前值；状态读写走 holder 的 State）。
 */
internal class RenderHost(
    val ctx: Context,
    val scope: CoroutineScope,
    val sfx: Sfx,
    val settings: Settings,
    val running: Running?,
    val runAlive: Boolean,
    val mlHosts: List<MoonlightList.Host>,
    val rootStatus: RootEnhance.Status,
    val pageState: MutableState<Page>,
    val home: HomeUiState,
    val library: LibraryUiState,
    val album: AlbumUiState,
    val settingsUi: SettingsUiState,
    val hostUi: HostUiState,
    val overlays: OverlayUiState,
    val picker: PickerUiState,
    val launch: LaunchUiState,
    val lockUi: LockUiState,
    val live: RootLiveState,
    val albumCtrl: AlbumController,
    val moonCtrl: MoonlightController,
    val userCtrl: UserController,
    val libCtrl: LibraryController,
    val settingsCtrl: SettingsController,
    val launchCtrl: LaunchController,
    val pickerCtrl: PickerController,
    val infoCtrl: InfoController,
    val catalogCtrl: CatalogController,
    val shellCtrl: ShellController,
    val storeUi: StoreUiState,
    val shopCtrl: ShopController,
    val themeUi: ThemeUiState,
    val themeCtrl: ThemeController,
    val diagUi: DiagUiState,
    val diagCtrl: DiagController,
    val diagScrollState: ScrollState,
    val homeTiles: List<HomeTile>,
    val libColumns: Pair<List<LibItem>, List<LibItem>>,
    val libItems: List<LibItem>,
    val shownLib: List<LibItem>,
    val groups: List<SettingsGroup>,
    val rows: List<SettingRow>,
    val statsList: List<PlayStat>,
    val extraHosts: List<String>,
    val versionLabel: String,
    val updScrollState: ScrollState,
    val aboutScrollState: ScrollState,
) {
    var hideIme: () -> Unit = {}
    var lockPress: (Int) -> Unit = {}

    // —— 与 AppRoot 同名的实时访问器（读写 holder 的 State） ——
    var page: Page
        get() = pageState.value
        set(v) { pageState.value = v }
    var modal: OverlayState?
        get() = overlays.modal.value
        set(v) { overlays.modal.value = v }
    var zone: Zone
        get() = home.zone.value
        set(v) { home.zone.value = v }
    var tileIndex: Int
        get() = home.tileIndex.value
        set(v) { home.tileIndex.value = v }
    var barIndex: Int
        get() = home.barIndex.value
        set(v) { home.barIndex.value = v }
    var selectedHomeKey: String?
        get() = home.selectedHomeKey.value
        set(v) { home.selectedHomeKey.value = v }
    val padPressed get() = home.padPressed
    var lastPadKey: Int?
        get() = home.lastPadKey.value
        set(v) { home.lastPadKey.value = v }
    var libIndex: Int
        get() = library.libIndex.value
        set(v) { library.libIndex.value = v }
    var libTab: LibTab
        get() = library.libTab.value
        set(v) { library.libTab.value = v }
    var libLetter: String?
        get() = library.libLetter.value
        set(v) { library.libLetter.value = v }
    var libSearch: String
        get() = library.libSearch.value
        set(v) { library.libSearch.value = v }
    var libSelect: Boolean
        get() = library.libSelect.value
        set(v) { library.libSelect.value = v }
    var libSel: Set<String>
        get() = library.libSel.value
        set(v) { library.libSel.value = v }
    var detailGame: GameEntry?
        get() = library.detailGame.value
        set(v) { library.detailGame.value = v }
    var detailParts
        get() = library.detailParts.value
        set(v) { library.detailParts.value = v }
    var detailIndex: Int
        get() = library.detailIndex.value
        set(v) { library.detailIndex.value = v }
    var detailBackToInfo: OverlayState.InfoGame?
        get() = library.detailBackToInfo.value
        set(v) { library.detailBackToInfo.value = v }
    var pinItem
        get() = library.pinItem.value
        set(v) { library.pinItem.value = v }
    var pinIndex: Int
        get() = library.pinIndex.value
        set(v) { library.pinIndex.value = v }
    var apps
        get() = library.apps.value
        set(v) { library.apps.value = v }
    var allFiles: Boolean
        get() = library.allFiles.value
        set(v) { library.allFiles.value = v }
    var albumShots
        get() = album.albumShots.value
        set(v) { album.albumShots.value = v }
    var albumSortNewest: Boolean
        get() = album.albumSortNewest.value
        set(v) { album.albumSortNewest.value = v }
    var albumIndex: Int
        get() = album.albumIndex.value
        set(v) { album.albumIndex.value = v }
    var setIndex: Int
        get() = settingsUi.setIndex.value
        set(v) { settingsUi.setIndex.value = v }
    var setGroup: Int
        get() = settingsUi.setGroup.value
        set(v) { settingsUi.setGroup.value = v }
    var setLevel: Int
        get() = settingsUi.setLevel.value
        set(v) { settingsUi.setLevel.value = v }
    var moonHostIndex: Int
        get() = hostUi.moonHostIndex.value
        set(v) { hostUi.moonHostIndex.value = v }
    var moonFocus: Int
        get() = hostUi.moonFocus.value
        set(v) { hostUi.moonFocus.value = v }
    var moonActionIndex: Int
        get() = hostUi.moonActionIndex.value
        set(v) { hostUi.moonActionIndex.value = v }
    var hostHubIndex: Int
        get() = hostUi.hostHubIndex.value
        set(v) { hostUi.hostHubIndex.value = v }
    var moonBackPage: Page
        get() = hostUi.moonBackPage.value
        set(v) { hostUi.moonBackPage.value = v }
    var hosts: List<Host>
        get() = hostUi.hosts.value
        set(v) { hostUi.hosts.value = v }
    val appSize: String?
        get() = overlays.appSize.value
    val infoBusy: Boolean
        get() = overlays.infoBusy.value
    val saveSizeText: String?
        get() = overlays.saveSizeText.value
    val saveHasBackup: Boolean
        get() = overlays.saveHasBackup.value
    var pendingCover: String?
        get() = picker.pendingCover.value
        set(v) { picker.pendingCover.value = v }
    var launchOverlay
        get() = launch.launchOverlay.value
        set(v) { launch.launchOverlay.value = v }
    var launchJob
        get() = launch.launchJob.value
        set(v) { launch.launchJob.value = v }
    var wakeWaitJob
        get() = launch.wakeWaitJob.value
        set(v) { launch.wakeWaitJob.value = v }
    var lockOpen: Boolean
        get() = lockUi.lockOpen.value
        set(v) { lockUi.lockOpen.value = v }
    var lockByWake: Boolean
        get() = lockUi.lockByWake.value
        set(v) { lockUi.lockByWake.value = v }
    var unlockSilence: Boolean
        get() = lockUi.unlockSilence.value
        set(v) { lockUi.unlockSilence.value = v }
    var unlockSilenceUntil: Long
        get() = lockUi.unlockSilenceUntil.value
        set(v) { lockUi.unlockSilenceUntil.value = v }
    var unlockSilenceOnFade: Boolean
        get() = lockUi.unlockSilenceOnFade.value
        set(v) { lockUi.unlockSilenceOnFade.value = v }
    var lockCount: Int
        get() = lockUi.lockCount.value
        set(v) { lockUi.lockCount.value = v }
    var lockKey: Int
        get() = lockUi.lockKey.value
        set(v) { lockUi.lockKey.value = v }
    var lockFade: Boolean
        get() = lockUi.lockFade.value
        set(v) { lockUi.lockFade.value = v }
    val homeTilesLive get() = live.homeTiles
    val settingsLive get() = live.settings
    val groupsLive get() = live.groups
    val rowsLive get() = live.rows
    val shownLibLive get() = live.shownLib
    /** 由组合层刷新：游玩统计行数（仅用于 Stats 弹层滚动上限）。 */
    var statsListSize: Int = 0
    var games: List<GameEntry>
        get() = library.games.value
        set(v) { library.games.value = v }
    var loading: Boolean
        get() = library.loading.value
        set(v) { library.loading.value = v }
    val detailScanning: Boolean get() = library.detailScanning.value
    var albumFilter: Int
        get() = album.albumFilter.value
        set(v) { album.albumFilter.value = v }
    var albumStorage: Int
        get() = album.albumStorage.value
        set(v) { album.albumStorage.value = v }
    var albumLoading: Boolean
        get() = album.albumLoading.value
        set(v) { album.albumLoading.value = v }
    var newGamesToast: List<String>
        get() = home.newGamesToast.value
        set(v) { home.newGamesToast.value = v }
    val clock: String get() = home.clock.value
    val battery: Int get() = home.battery.value
    val charging: Boolean get() = home.charging.value
    val batteryPresent: Boolean get() = home.batteryPresent.value
}

@Composable
internal fun AppPageContent(host: RenderHost) {
    with(host) {
        when (page) {
            Page.HOME -> HomeScreen(
                tiles = homeTiles,
                selected = tileIndex,
                zone = zone,
                barIndex = barIndex,
                settings = settings,
                clock = clock,
                battery = battery,
                charging = charging,
                batteryPresent = batteryPresent,
                loading = loading,
                allFiles = allFiles,
                fx = settings.homeFx && settings.motionMode != 2,
                runningKey = running?.key,
                runningAlive = runAlive == true,
                runningAvatar = settings.avatar,
                runningUserName = settings.nickname,
                onSelect = {
                    if (it != tileIndex) {
                        tileIndex = it
                        selectedHomeKey = homeTiles.getOrNull(it)?.key
                        sfx.play(Slot.MOVE)
                    }
                },
                onLaunch = { tile ->
                    selectedHomeKey = tile.key
                    when (tile) {
                        is HomeTile.Game -> launchCtrl.launch(tile.e)
                        is HomeTile.App -> launchCtrl.launchApp(tile.a)
                        is HomeTile.Stream -> launchCtrl.activateStreamTile(tile.host)
                    }
                },
                onAvatar = {
                    sfx.play(Slot.CONFIRM)
                    userCtrl.openUserProfile()
                },
                onGrant = { openAllFilesPage(ctx) },
                onBar = { idx ->
                    shellCtrl.activateBar(idx)
                },
                // 触屏没有 HOME 键：在主页空白处（或任意未被卡片吃掉的位置）长按也能开面板。
                onSoftwareInfo = {
                    when (val tile = homeTiles.getOrNull(tileIndex)) {
                        is HomeTile.Game -> infoCtrl.openSoftwareInfo(tile.e)
                        is HomeTile.App -> infoCtrl.openAppInfo(tile.a)
                        is HomeTile.Stream -> moonCtrl.openMoonlightHosts(fromHosts = true, selectUuid = tile.host.uuid, backTo = Page.HOME)
                        null -> {}
                    }
                },
                onCloseSoftware = {
                    if (Store.runningOrNull() == null) {
                        toast(ctx, "没有正在运行的软件")
                    } else {
                        sfx.play(Slot.CONFIRM)
                        modal = OverlayState.CloseConfirm(index = 0)
                    }
                },
                onStart = {
                    when (val tile = homeTiles.getOrNull(tileIndex)) {
                        is HomeTile.Game -> launchCtrl.launch(tile.e)
                        is HomeTile.App -> launchCtrl.launchApp(tile.a)
                        is HomeTile.Stream -> launchCtrl.activateStreamTile(tile.host)
                        null -> {}
                    }
                },
                initialScrollIndex = home.scrollIndex.value,
                initialScrollOffset = home.scrollOffset.value,
                onScroll = { i, o ->
                    home.scrollIndex.value = i
                    home.scrollOffset.value = o
                },
            )

            Page.LIBRARY -> LibraryScreen(
                tab = libTab,
                games = libColumns.first,
                apps = libColumns.second,
                selected = libIndex,
                letter = libLetter,
                query = libSearch,
                settings = settings,
                onTab = {
                    libTab = it; libIndex = 0
                    if (libSelect) { libSelect = false; libSel = emptySet() }
                    sfx.play(Slot.MOVE)
                },
                onLetter = { libLetter = it; libIndex = 0; sfx.play(Slot.MOVE) },
                onSelect = { libIndex = it; sfx.play(Slot.MOVE) },
                onLaunch = { launchCtrl.launchItem(it) },
                onPinSelected = { item ->
                    when (item) {
                        is LibItem.Game -> infoCtrl.openSoftwareInfo(item.e)
                        is LibItem.App -> infoCtrl.openAppInfo(item.a)
                    }
                },
                onSearch = {
                    if (libSelect) { libSelect = false; libSel = emptySet() }
                    libCtrl.openLibSearch()
                },
                onClearSearch = { libSearch = ""; libIndex = 0; sfx.play(Slot.BACK) },
                onCycleSort = { libCtrl.cycleLibSort() },
                onBack = {
                    if (libSelect) libCtrl.exitLibSelect()
                    else { sfx.play(Slot.BACK); page = Page.HOME }
                },
                selectMode = libSelect,
                selectedKeys = libSel,
                hiddenCount = settings.libHidden.size,
                onEnterSelect = { libCtrl.enterLibSelect(null) },
                onToggleSelect = { libCtrl.toggleLibSel(it) },
                onExitSelect = { libCtrl.exitLibSelect() },
                onBatchRemove = { libCtrl.batchRemoveLib() },
                onBatchHide = { libCtrl.batchHideLib() },
                onBatchPin = { libCtrl.batchPinLib() },
                onRestoreHidden = { libCtrl.restoreLibHidden() },
                onLongSelect = { item ->
                    if (!libSelect) libCtrl.enterLibSelect(item) else libCtrl.toggleLibSel(item)
                },
                onBatchRefresh = { libCtrl.batchRefreshCovers() },
                onBatchRescan = { libCtrl.batchRescan() },
                initialScrollIndex = library.scrollIndex.value,
                initialScrollOffset = library.scrollOffset.value,
                onScroll = { i, o ->
                    library.scrollIndex.value = i
                    library.scrollOffset.value = o
                },
            )

            Page.PIN -> pinItem?.let { item ->
                PinToHomeScreen(
                    item = item,
                    onHome = libCtrl.isOnHome(item),
                    statusLabel = if (libCtrl.isOnHome(item)) "已添加到主屏幕" else "未添加到主屏幕",
                    rowIndex = pinIndex,
                    settings = settings,
                    onRow = { libCtrl.activatePinRow(it) },
                    onBack = {
                        sfx.play(Slot.BACK)
                        pinItem = null
                        page = library.pinBackPage.value
                    },
                    onConfirm = { libCtrl.activatePinRow(pinIndex) },
                )
            }

            Page.PAD -> ControllerScreen(
                pressed = padPressed.keys.toSet(),
                lastCode = lastPadKey,
                onExit = {
                    padPressed.clear()
                    lastPadKey = null
                    app.droidhand.launcher.data.PadAxes.reset()
                    // 返回进入测试页前的上级页（设置 → 增强与设备 → 通用手柄测试），不再直接回主页。
                    page = Page.SETTINGS
                },
                onCapturedKey = { code, down ->
                    if (down) {
                        padPressed[code] = true
                        lastPadKey = code
                    } else {
                        padPressed.remove(code)
                    }
                },
            )

            Page.DETAIL -> detailGame?.let { g ->
                GameDetailScreen(
                    entry = g,
                    cover = settings.covers[g.key] ?: g.iconPath,
                    hostLabel = settings.hostOf(g).label,
                    parts = detailParts,
                    scanning = detailScanning,
                    selected = detailIndex,
                    onSelect = { detailIndex = it },
                    onBack = {
                        sfx.play(Slot.BACK)
                        val back = detailBackToInfo
                        detailGame = null
                        detailBackToInfo = null
                        if (back != null) {
                            modal = back
                            page = Page.HOME
                        } else {
                            page = Page.LIBRARY
                        }
                    },
                )
            }

            Page.ALBUM -> {
                val albumModal = modal
                val albumPickNow = albumModal.albumPickAvatarMode()
                val albumViewNow = when (albumModal) {
                    is OverlayState.AlbumViewing -> albumModal.index
                    is OverlayState.AlbumMenu -> albumModal.viewing?.index ?: -1
                    else -> -1
                }
                val albumMenuNow = albumModal as? OverlayState.AlbumMenu
                val albumSelNow = albumModal as? OverlayState.AlbumSelect
                AlbumScreen(
                    shots = albumShots,
                    selected = albumIndex,
                    loading = albumLoading,
                    viewing = albumViewNow,
                    menuOpen = albumMenuNow != null,
                    menuIndex = albumMenuNow?.index ?: 0,
                    sortNewest = albumSortNewest,
                    filter = albumFilter,
                    storage = albumStorage,
                    folderOpen = albumSelNow != null,
                    folderIndex = albumSelNow?.folderIndex ?: 0,
                    railCollapsed = settings.albumRailCollapsed,
                    railFocused = album.albumRailFocused.value,
                    railIndex = album.albumRailIndex.value,
                    pickAvatar = albumPickNow,
                    selectMode = album.albumSelect.value,
                    selectedUris = album.albumSel.value,
                    menuBatch = albumMenuNow?.batch ?: false,
                    selectedCount = album.albumSel.value.size,
                    columns = settings.albumCols.coerceIn(3, 6),
                    folders = album.albumFolders.value,
                    hiddenFolderCount = settings.albumHiddenFolders.size,
                    permission = album.albumPermission.value,
                    videoUri = album.videoUri.value,
                    videoPrepared = album.videoPrepared.value,
                    videoPlaying = album.videoPlaying.value,
                    videoEnded = album.videoEnded.value,
                    videoControlsVisible = album.videoControlsVisible.value,
                    videoPositionMs = album.videoPositionMs.value,
                    videoDurationMs = album.videoDurationMs.value,
                    videoAspect = album.videoAspect.value,
                    onSelect = { idx ->
                        albumIndex = idx
                        if (!album.albumSelect.value) sfx.play(Slot.MOVE)
                    },
                    onOpen = {
                        // 网格点图 / 底部 A：进入大图预览；选头像模式在预览里再确认。
                        val pa = modal.albumPickAvatarMode()
                        modal = OverlayState.AlbumViewing(index = albumIndex, pickAvatar = pa)
                        sfx.play(Slot.CONFIRM)
                    },
                    onConfirmAvatar = {
                        val idx = (modal as? OverlayState.AlbumViewing)?.index ?: albumIndex
                        albumCtrl.confirmAvatarShot(albumShots.getOrNull(idx))
                    },
                    onMenu = {
                        if (album.videoUri.value != null) albumCtrl.pauseVideo()
                        sfx.play(Slot.MOVE)
                        when (val cur = modal) {
                            is OverlayState.AlbumViewing ->
                                if (!cur.pickAvatar) modal = OverlayState.AlbumMenu(index = 0, viewing = cur)
                            is OverlayState.AlbumPickAvatar -> Unit
                            else -> modal = OverlayState.AlbumMenu(
                                index = 0,
                                viewing = null,
                                batch = album.albumSelect.value,
                            )
                        }
                    },
                    onMenuPick = { i ->
                        val cur = modal as? OverlayState.AlbumMenu
                        if (cur != null) {
                            val items = albumMenuItems(albumShots.getOrNull(cur.viewing?.index ?: albumIndex), cur.batch)
                            if (i in items.indices) {
                                modal = cur.copy(index = i)
                                albumCtrl.action(items[i].second)
                            }
                        }
                    },
                    onClose = {
                        if (album.albumSelect.value) {
                            albumCtrl.exitAlbumSelect()
                        } else {
                            sfx.play(Slot.BACK)
                            if (modal is OverlayState.AlbumPickAvatar) modal = null
                            page = Page.HOME
                        }
                    },
                    onEnterSelect = { albumCtrl.enterAlbumSelect() },
                    onToggleSelect = { i ->
                        albumShots.getOrNull(i)?.let { albumCtrl.toggleAlbumSelect(it) }
                    },
                    onExitSelect = { albumCtrl.exitAlbumSelect() },
                    onSelectAll = { albumCtrl.selectAllAlbum() },
                    onLongSelect = { i ->
                        albumShots.getOrNull(i)?.let { albumCtrl.enterAlbumSelectWith(it) }
                    },
                    onRailExpand = { albumCtrl.expandRail() },
                    onRailCollapse = { albumCtrl.collapseRail() },
                    onRailExpandAt = { row -> albumCtrl.expandRail(row) },
                    onRailActivate = { row -> albumCtrl.activateRailRow(row) },
                    onRailCycle = { row, dir -> albumCtrl.cycleRailRow(row, dir) },
                    onToggleFolder = { folder ->
                        val cur = modal as? OverlayState.AlbumSelect
                        val idx = album.albumFolders.value.indexOfFirst { it.key == folder.key } + 1
                        if (cur != null && idx in 1..album.albumFolders.value.size) {
                            modal = cur.copy(folderIndex = idx)
                        }
                        albumCtrl.toggleFolder(folder)
                    },
                    onShowAllFolders = {
                        val cur = modal as? OverlayState.AlbumSelect
                        if (cur != null) modal = cur.copy(folderIndex = 0)
                        albumCtrl.showAllFolders()
                    },
                    onFolderBack = { albumCtrl.closeFolders() },
                    onVideoStart = {
                        val idx = (modal as? OverlayState.AlbumViewing)?.index ?: albumIndex
                        albumShots.getOrNull(idx)?.let { albumCtrl.startVideo(it) }
                    },
                    onVideoToggle = { albumCtrl.toggleVideoPlay() },
                    onVideoSeekBy = { d -> albumCtrl.seekVideoBy(d) },
                    onVideoSeekTo = { ms -> albumCtrl.seekVideoTo(ms) },
                    onVideoSurface = { s -> albumCtrl.setVideoSurface(s) },
                    onVideoShowControls = { albumCtrl.showVideoControls() },
                    onVideoToggleControls = { albumCtrl.toggleVideoControls() },
                    onPermissionChanged = { albumCtrl.refreshFromStore(preserve = true) },
                    onOpenAppSettings = {
                        try {
                            ctx.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.fromParts("package", ctx.packageName, null),
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {
                        }
                    },
                    onViewBack = {
                        sfx.play(Slot.BACK)
                        albumCtrl.stopVideo()
                        val cur = modal as? OverlayState.AlbumViewing
                        if (cur != null) modal = if (cur.pickAvatar) OverlayState.AlbumPickAvatar else null
                    },
                    onStep = { d ->
                        if (albumShots.isNotEmpty()) {
                            val cur = modal as? OverlayState.AlbumViewing
                            if (cur != null) {
                                val from = cur.index.coerceIn(0, albumShots.lastIndex)
                                val next = (from + d).coerceIn(0, albumShots.lastIndex)
                                if (next != from) sfx.play(Slot.MOVE)
                                modal = cur.copy(index = next)
                                albumIndex = next
                            }
                        }
                    },
                    onMenuClose = {
                        sfx.play(Slot.BACK)
                        val cur = modal as? OverlayState.AlbumMenu
                        if (cur != null) modal = cur.viewing
                    },
                    initialScrollIndex = album.scrollIndex.value,
                    initialScrollOffset = album.scrollOffset.value,
                    onScroll = { i, o ->
                        album.scrollIndex.value = i
                        album.scrollOffset.value = o
                    },
                )
            }

            Page.HOSTS -> HostsHubScreen(
                moonHosts = mlHosts,
                localHosts = hosts,
                moonInstalled = MoonlightList.isInstalled(ctx),
                selected = hostHubIndex.coerceIn(0, hosts.size.coerceAtLeast(0)),
                onSelect = { hostHubIndex = it.coerceIn(0, hosts.size.coerceAtLeast(0)); sfx.play(Slot.MOVE) },
                onOpenMoonlight = { moonCtrl.openMoonlightHosts(fromHosts = true) },
                onOpenLocal = { h ->
                    sfx.play(Slot.CONFIRM)
                    if (GameLauncher.openHome(ctx, h)) toast(ctx, "已打开 ${h.label}") else toast(ctx, "打不开 ${h.label}")
                },
                onBack = {
                    sfx.play(Slot.BACK)
                    page = Page.HOME
                },
                initialScroll = hostUi.hubScroll.value,
                onScroll = { hostUi.hubScroll.value = it },
            )

            Page.MOONLIGHT -> {
                val selHost = moonHostIndex.coerceIn(0, (mlHosts.size - 1).coerceAtLeast(0))
                val actions = moonCtrl.actionsFor(mlHosts.getOrNull(selHost))
                MoonlightHostsScreen(
                    hosts = mlHosts,
                    selectedHost = selHost,
                    focus = moonFocus,
                    actionIndex = moonActionIndex.coerceIn(0, (actions.size - 1).coerceAtLeast(0)),
                    actions = actions,
                    installed = MoonlightList.isInstalled(ctx),
                    loadError = MoonlightList.lastError,
                    onSelectHost = {
                        moonHostIndex = it
                        moonFocus = 0
                        moonActionIndex = 0
                        sfx.play(Slot.MOVE)
                    },
                    onAction = { id ->
                        sfx.play(Slot.CONFIRM)
                        moonCtrl.runAction(id)
                    },
                    onBack = {
                        sfx.play(Slot.BACK)
                        page = moonBackPage
                    },
                    initialScrollIndex = hostUi.moonScrollIndex.value,
                    initialScrollOffset = hostUi.moonScrollOffset.value,
                    onScroll = { i, o ->
                        hostUi.moonScrollIndex.value = i
                        hostUi.moonScrollOffset.value = o
                    },
                )
            }

            Page.STORE -> ShopScreen(
                catalog = storeUi.catalog.value,
                loading = storeUi.loading.value,
                error = storeUi.error.value,
                configured = settings.storeUrl.isNotBlank(),
                games = library.games.value,
                filter = storeUi.filter.value,
                selected = storeUi.index.value,
                downloads = storeUi.downloads,
                onSelect = { i ->
                    if (i != storeUi.index.value) {
                        storeUi.index.value = i
                        sfx.play(Slot.MOVE)
                    }
                },
                onActivate = { item -> shopCtrl.activate(item) },
                onFilter = { f -> shopCtrl.setFilter(f) },
                onRefresh = { shopCtrl.refresh() },
                onOpenSettings = { shopCtrl.openStoreSourceSetting() },
                onBack = {
                    sfx.play(Slot.BACK)
                    page = Page.HOME
                },
                initialScrollIndex = storeUi.scrollIndex.value,
                initialScrollOffset = storeUi.scrollOffset.value,
                onScroll = { i, o ->
                    storeUi.scrollIndex.value = i
                    storeUi.scrollOffset.value = o
                },
            )

            Page.THEME -> ThemeScreen(
                settings = settings,
                themeUi = themeUi,
                ctrl = themeCtrl,
                modifier = Modifier.fillMaxSize(),
            )

            Page.DIAG -> DiagScreen(
                settings = settings,
                diagUi = diagUi,
                ctrl = diagCtrl,
                scrollState = diagScrollState,
                onBack = {
                    sfx.play(Slot.BACK)
                    page = Page.SETTINGS
                },
                modifier = Modifier.fillMaxSize(),
            )

            Page.SETTINGS -> SettingsScreen(
                groups = groups,
                groupIndex = setGroup,
                rowIndex = setIndex,
                level = setLevel,
                onPick = { r ->
                    setLevel = 1
                    setIndex = rows.indexOf(r).coerceAtLeast(0)
                    settingsCtrl.activateSetting(r)
                },
                onCategory = { i ->
                    sfx.play(Slot.MOVE)
                    setGroup = i
                    setIndex = 0
                    if (setLevel == 0) {
                        setLevel = 1
                    } else {
                    }
                },
                onBackToGroups = {
                    sfx.play(Slot.BACK)
                    setLevel = 0
                    setIndex = 0
                },
                onBack = { sfx.play(Slot.BACK); page = Page.HOME },
                initialScrollIndex = settingsUi.scrollIndex.value,
                initialScrollOffset = settingsUi.scrollOffset.value,
                onScroll = { i, o ->
                    settingsUi.scrollIndex.value = i
                    settingsUi.scrollOffset.value = o
                },
            )
        }
    }
}

@Composable
internal fun AppBoxOverlays(host: RenderHost) {
    with(host) {
        (modal as? OverlayState.Manual)?.let { m ->
            val manualFs = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
            val manualPageLines = (MANUAL_PAGE_LINES / manualFs).toInt().coerceIn(6, MANUAL_PAGE_LINES)
            val maxTop = (MANUAL_LINES.size - manualPageLines).coerceAtLeast(0)
            ManualOverlay(
                scroll = m.scroll.coerceIn(0, maxTop),
                pageLines = manualPageLines,
                onScroll = { d ->
                    val cur = modal as? OverlayState.Manual
                    if (cur != null) modal = cur.copy(scroll = (cur.scroll + d).coerceIn(0, maxTop))
                },
                onClose = { modal = null },
            )
        }

        (modal as? OverlayState.Stats)?.let { m ->
            StatsOverlay(
                entries = statsList,
                scroll = m.scroll,
                onScroll = { d ->
                    val maxTop = (statsList.size - STATS_ROWS).coerceAtLeast(0)
                    val cur = modal as? OverlayState.Stats
                    if (cur != null) modal = cur.copy(scroll = (cur.scroll + d).coerceIn(0, maxTop))
                },
                onClose = { modal = null },
            )
        }

        (modal as? OverlayState.Storage)?.let { m ->
            val rep = m.report
            if (rep != null) {
                StorageSheet(
                    report = rep,
                    sel = m.sel,
                    onPick = { i -> settingsCtrl.storagePick(i) },
                    onClose = { modal = null },
                )
            }
        }

        (modal as? OverlayState.Pick)?.let { p ->
            val dirMode = p.mode == "tree" || p.mode == "export_cfg" || p.mode == "soundpack"
            FilePickerOverlay(
                title = pickerCtrl.title(p.mode),
                mode = p.mode,
                dir = p.dir,
                entries = p.entries,
                sel = p.index,
                error = p.error,
                canChooseDir = dirMode,
                dirActionLabel = pickerCtrl.dirLabel(p.mode),
                onPick = { sfx.play(Slot.MOVE); modal = p.copy(index = it) },
                onConfirm = { f -> pickerCtrl.confirm(f) },
                onUp = { sfx.play(Slot.MOVE); pickerCtrl.goUp() },
                onChooseDir = { pickerCtrl.chooseDir() },
                onClose = { sfx.play(Slot.BACK); modal = null },
            )
        }

        (modal as? OverlayState.Power)?.let { m ->
            PowerMenu(
                level = m.level,
                index = m.index,
                onPick = { settingsCtrl.activatePower(m.level, it) },
                onCancel = { sfx.play(Slot.BACK); modal = null }
            )
        }

        (modal as? OverlayState.InfoGame)?.let { s ->
            val g = s.game
            SoftwareInfoSheet(
                game = g,
                cover = settings.covers[g.key] ?: g.iconPath,
                settings = settings,
                intro = GameIntro.decode(settings.descriptions[g.key]),
                introBusy = infoBusy,
                onHome = libCtrl.isOnHome(LibItem.Game(g)),
                saveSize = saveSizeText,
                saveHasBackup = saveHasBackup,
                menuIndex = s.menu,
                rowIndex = s.row,
                level = s.level,
                onMenu = { i ->
                    val cur = modal as? OverlayState.InfoGame ?: return@SoftwareInfoSheet
                    modal = cur.copy(menu = i, level = 1, row = 0)
                },
                onRow = { i ->
                    val cur = modal as? OverlayState.InfoGame ?: return@SoftwareInfoSheet
                    modal = cur.copy(level = 1, row = i)
                    infoCtrl.activateInfoRow(i)
                },
                onClose = { modal = null },
                onBack = {
                    val cur = modal as? OverlayState.InfoGame ?: return@SoftwareInfoSheet
                    modal = if (cur.level == 1) cur.copy(level = 0) else null
                },
            )
        }

        (modal as? OverlayState.InfoApp)?.let { s ->
            val a = s.app
            AppSoftwareSheet(
                app = a,
                settings = settings,
                cover = settings.covers[a.key],
                onHome = libCtrl.isOnHome(LibItem.App(a)),
                sizeLabel = appSize,
                menuIndex = s.menu,
                rowIndex = s.row,
                level = s.level,
                onMenu = { i ->
                    val cur = modal as? OverlayState.InfoApp ?: return@AppSoftwareSheet
                    modal = cur.copy(menu = i, level = 1, row = 0)
                },
                onRow = { i ->
                    val cur = modal as? OverlayState.InfoApp ?: return@AppSoftwareSheet
                    modal = cur.copy(level = 1, row = i)
                    infoCtrl.activateAppInfoRow(i)
                },
                onClose = { modal = null },
                onBack = {
                    val cur = modal as? OverlayState.InfoApp ?: return@AppSoftwareSheet
                    modal = if (cur.level == 1) cur.copy(level = 0) else null
                },
            )
        }

        (modal as? OverlayState.CloseConfirm)?.let { m ->
            // 按「正在游玩」记录展示真正要关闭的游戏，而不是当前选中的磁贴。
            val run = Store.runningOrNull()
            val closeTitle = run?.label?.takeIf { it.isNotBlank() }
                ?: run?.key?.let { k ->
                    library.games.value.firstOrNull { it.key == k }?.name
                        ?: library.apps.value.firstOrNull { it.key == k }?.label
                }
            val closeCover = run?.key?.let { k ->
                settings.covers[k]
                    ?: library.games.value.firstOrNull { it.key == k }?.iconPath
                    ?: library.apps.value.firstOrNull { it.key == k }?.artPath
            }
            CloseSoftwareDialog(
                title = closeTitle,
                cover = closeCover,
                index = m.index,
                onPick = { i ->
                    modal = m.copy(index = i)
                    if (i == 1) infoCtrl.confirmClose() else {
                        modal = null
                    }
                }
            )
        }

        (modal as? OverlayState.Rename)?.let { r ->
            val field = r.field
            RenameDialog(
                draft = r.draft,
                title = when {
                    field == "args" -> "启动参数"
                    field == "user_rename" -> "修改昵称"
                    field == "app_rename" -> "重命名"
                    field == "lib_search" -> "搜索资料库"
                    field == "update_url" -> "更新源地址"
                    field == "cover_base" -> "封面源地址"
                    field == "store_url" -> "商店源地址"
                    field == "ml_wake_url" -> "远程唤醒地址"
                    field == "ml_wake_token" -> "远程唤醒密钥"
                    else -> "更改名称"
                },
                subtitle = when {
                    field == "args" ->
                        "按 am start 的写法敲：--es 键 文本 --ez 布尔开关 --ei 整数。清空保存即删除；键与启动器自己的重复时会被丢弃。"
                    field == "user_rename" ->
                        "昵称只影响显示，会跟着配置备份一起导出 / 导入。"
                    field == "app_rename" ->
                        "只改这里的显示名；主页与库页面都会同步，DroidDeck 里的原名不变。"
                    field == "lib_search" ->
                        "输入名称或包名关键词，列表实时过滤；留空显示全部。"
                    field == "update_url" ->
                        "填写 update.json 的完整 https 地址；留空 = 未配置更新源（Dock「启动器更新」会提示未配置，可自行下载新版）。"
                    field == "cover_base" ->
                        "填写封面源基址（以 / 结尾，按 <基址><标题ID>.jpg 取图）；留空 = 不联网下载标题封面，优先用本地容器图标（NUP/NX/明文 NSP·XCI）。"
                    field == "store_url" ->
                        "填写商店清单（store.json）的完整地址；公网需 https://，家里 NAS 可用 http://NAS的IP:端口/store.json。留空 = 未配置，Dock「商店」会提示去设置。"
                    field == "ml_wake_url" ->
                        "填写允许远程唤醒的 HTTPS 接口地址（可走 frp 到 NAS）；留空 = 只尝试本机局域网广播 WoL。"
                    field == "ml_wake_token" ->
                        "远程唤醒接口要求的访问密钥（请求头 X-DroidHand-Wake-Token）；留空 = 不携带。"
                    else ->
                        "主页游戏框和「我的游戏」都会同步使用新名字。"
                },
                maxLen = when {
                    field == "user_rename" -> 20
                    field == "app_rename" -> 60
                    field == "lib_search" -> 60
                    field == "update_url" -> 300
                    field == "cover_base" -> 300
                    field == "store_url" -> 300
                    field == "ml_wake_url" -> 300
                    field == "ml_wake_token" -> 200
                    else -> null
                },
                allowEmpty = field == "args" || field == "lib_search" ||
                    field == "update_url" || field == "cover_base" || field == "store_url" ||
                    field == "ml_wake_url" || field == "ml_wake_token",
                onDraft = { v ->
                    modal = r.copy(draft = v)
                    if (field == "lib_search") libSearch = v
                },
                onSave = {
                    when {
                        field == "args" -> settingsCtrl.saveGameArgs()
                        field == "update_url" -> settingsCtrl.saveUpdateUrl()
                        field == "cover_base" -> settingsCtrl.saveCoverBase()
                        field == "store_url" -> settingsCtrl.saveStoreUrl()
                        field == "ml_wake_url" -> settingsCtrl.saveMlWakeUrl()
                        field == "ml_wake_token" -> settingsCtrl.saveMlWakeToken()
                        field == "user_rename" -> userCtrl.saveUserField()
                        field == "app_rename" -> settingsCtrl.saveAppRename()
                        field == "lib_search" -> {
                            modal = r.under
                            hideIme()
                        }
                        else -> settingsCtrl.saveRename()
                    }
                },
                onCancel = {
                    modal = r.under
                    hideIme()
                },
            )
        }

        (modal as? OverlayState.Update)?.let { u ->
            val m = u.manifest
            val pkg = try {
                ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            } catch (e: Exception) {
                null
            }
            val curName = pkg?.versionName ?: "未知版本"
            val curCode = Updater.currentVersionCode(ctx)
            val updClose: () -> Unit = { infoCtrl.closeUpdate() }
            when (u.kind) {
                "check" -> UpdateDialog(
                    "检查更新", "正在连接更新服务器…", null, listOf("取消"), 0,
                    scroll = updScrollState, onClose = updClose,
                ) { infoCtrl.updateAct(0) }
                "avail" -> {
                    val sizeMb = m?.size?.takeIf { it > 0 }?.let {
                        String.format(java.util.Locale.US, "%.1f MB", it / 1048576.0)
                    } ?: "大小未知"
                    UpdateDialog(
                        "发现新版本 ${m?.versionName ?: ""}",
                        buildString {
                            append("当前 $curName（$curCode）→ 新版本 ${m?.versionName ?: ""}（${m?.versionCode ?: 0}），下载包 $sizeMb。")
                            val notes = m?.notes.orEmpty().trim()
                            if (notes.isNotEmpty()) {
                                append("\n\n")
                                append(notes)
                            }
                        },
                        null, listOf("立即更新", "稍后"), u.sel,
                        scroll = updScrollState, onClose = updClose,
                    ) { infoCtrl.updateAct(it) }
                }
                "dl" -> UpdateDialog(
                    "正在下载 ${m?.versionName ?: ""}",
                    "下载完会校验 sha256，再尝试安装；如系统需要确认，会打开安装器。",
                    u.pct, listOf("取消"), 0,
                    scroll = updScrollState, onClose = updClose,
                ) { infoCtrl.updateAct(0) }
                "latest" -> UpdateDialog(
                    "已是最新版本",
                    "当前 $curName（$curCode），服务端 ${m?.versionName ?: "同版本"}。",
                    null, listOf("关闭"), u.sel,
                    scroll = updScrollState, onClose = updClose,
                ) { infoCtrl.updateAct(it) }
                "fail" -> {
                    // 校验失败 / 下载安装失败 / 检查清单失败分开给标题与下一步指引，不只丢 raw 错误。
                    val checksumFail = u.err.startsWith("sha256") || u.err.startsWith("大小不符")
                    val title = when {
                        checksumFail -> "下载校验失败"
                        u.failStage == "dl" -> "下载或安装失败"
                        else -> "检查更新失败"
                    }
                    val body = buildString {
                        append(u.err)
                        append("\n\n")
                        when {
                            checksumFail ->
                                append("下载包校验没通过，已丢弃不会安装。点「重试」重新下载；多次失败可到共享目录手动安装最新 APK。")
                            u.failStage == "dl" ->
                                append("点「重试」重新下载；如仍失败，可到共享目录手动安装最新 APK。")
                            else ->
                                append("请检查网络后点「重试」；连不上服务器时也可以到共享目录手动安装最新 APK。")
                        }
                    }
                    UpdateDialog(title, body, null, listOf("重试", "关闭"), u.sel, scroll = updScrollState, onClose = updClose) { infoCtrl.updateAct(it) }
                }
                "perm" -> UpdateDialog(
                    "需要安装权限",
                    "请在系统设置里允许本应用安装未知应用，然后回来重试更新。",
                    null, listOf("去设置", "关闭"), u.sel,
                    scroll = updScrollState, onClose = updClose,
                ) { infoCtrl.updateAct(it) }
            }
        }

        (modal as? OverlayState.UserProfile)?.let { m ->
            val (playTotal, recentLines) = remember(settings.playtime, settings.lastPlayed, settings.gameNames, games, apps) {
                profilePlaySummary(settings, games, apps)
            }
            UserProfileDialog(
                name = settings.nickname,
                avatarPath = settings.avatar,
                index = m.sel,
                playTotal = playTotal,
                recentLines = recentLines,
                onPick = { i ->
                    when (i) {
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
                },
            )
        }

        val avatarSelRender = when (val cur = modal) {
            is OverlayState.UserAvatar -> cur.sel
            is OverlayState.UserProfile -> cur.avatar?.sel
            else -> null
        }
        if (avatarSelRender != null) {
            AvatarPickerDialog(
                name = settings.nickname,
                avatar = settings.avatar,
                index = avatarSelRender,
                onPick = { i -> userCtrl.chooseAvatar(i) },
            )
        }

        if (modal is OverlayState.About) {
            AboutOverlay(
                versionLabel = versionLabel,
                scroll = aboutScrollState,
                onClose = { modal = null },
            )
        }

        (modal as? OverlayState.ClearData)?.let { m ->
            ClearDataDialog(
                app = m.app,
                index = m.index,
                onPick = { i ->
                    modal = m.copy(index = i)
                    if (i == 1) infoCtrl.confirmClearData() else {
                        modal = m.under
                    }
                }
            )
        }

        (modal as? OverlayState.Uninstall)?.let { m ->
            UninstallDialog(
                app = m.app,
                index = m.index,
                onPick = { i ->
                    modal = m.copy(index = i)
                    if (i == 1) infoCtrl.confirmUninstall() else {
                        modal = m.under
                    }
                }
            )
        }

        LaunchOverlayHost(state = launchOverlay, onCancel = { launchCtrl.cancelPendingLaunch() })
    }
}

@Composable
internal fun AppTopOverlays(host: RenderHost) {
    with(host) {

    // 首启 3 步向导：状态与按键都在 App.kt，组件只负责画；锁屏期间不弹。
    if (modal is OverlayState.Setup && !lockOpen) {
        val m = modal as OverlayState.Setup
        SetupWizardOverlay(
            step = m.step,
            sel = m.sel,
            netCover = settings.netCover,
            netIntro = settings.netIntro,
            onPick = { i ->
                when (m.step) {
                    0 -> if (i == 0) {
                        modal = OverlayState.Setup(step = 1, sel = 0)
                    } else settingsCtrl.finishSetup(false)
                    1 -> when (i) {
                        2 -> {
                            modal = OverlayState.Setup(step = 0, sel = 1)
                        }
                        3 -> {
                            modal = OverlayState.Setup(step = 2, sel = 0)
                        }
                    }
                    else -> settingsCtrl.finishSetup(i == 1)
                }
            },
            onToggle = { cover ->
                if (cover) Store.update { it.copy(netCover = !it.netCover) }
                else Store.update { it.copy(netIntro = !it.netIntro) }
            },
        )
    }

    (modal as? OverlayState.ComboCapture)?.let { m ->
        ComboCaptureOverlay(
            target = m.target,
            keys = m.keys,
            pressed = m.pressed,
            onSave = { settingsCtrl.saveComboCapture() },
            onClear = { settingsCtrl.clearComboCapture() },
            onCancel = { modal = null },
        )
    }

    (modal as? OverlayState.Diag)?.let { m ->
        NoticeOverlay(title = m.title, message = m.text, onClose = { modal = null })
    }

    (modal as? OverlayState.ActionPicker)?.let { m ->
        val count = app.droidhand.launcher.data.ShortcutActions.entries.size + 1
        val idx = m.index.coerceIn(0, count - 1)
        ActionPickerOverlay(
            slot = m.slot,
            index = idx,
            onPick = { i -> settingsCtrl.applyActionPick(m.slot, i) },
            onClose = { modal = null },
        )
    }

    (modal as? OverlayState.KeyMap)?.let { m ->
        val slots = app.droidhand.launcher.data.ShortcutSlots.backSlots
        val ki = m.keyIdx.coerceIn(0, slots.lastIndex)
        KeyMapOverlay(
            keyIdx = ki,
            pane = m.pane,
            actionIdx = m.actionIdx,
            actionOf = { slot -> settings.shortcutAction(slot) },
            onSelectKey = { i ->
                val slot = slots[i.coerceIn(0, slots.lastIndex)]
                val ai = app.droidhand.launcher.data.ShortcutActions.actionIndex(settings.shortcutAction(slot))
                modal = m.copy(keyIdx = i, pane = 0, actionIdx = ai)
            },
            onPickAction = { i ->
                settingsCtrl.applyKeyMap(ki, i)
                modal = m.copy(keyIdx = ki, pane = 1, actionIdx = i)
            },
            onClose = { modal = null },
        )
    }

    (modal as? OverlayState.ColorPicker)?.let { m ->
        ColorPickerOverlay(
            field = m.field,
            argb = m.argb,
            sel = m.sel,
            onUpdate = { v -> modal = m.copy(argb = v) },
            onApply = { v ->
                applyThemeColor(m.field, v)
                modal = null
            },
            onReset = {
                applyThemeColor(m.field, themeColorDefault(m.field))
                modal = null
            },
            onClose = { modal = null },
        )
    }

    (modal as? OverlayState.WallpaperPick)?.let { m ->
        val slot = m.slot
        val count = Wallpaper.itemCount(slot)
        val idx = m.index.coerceIn(0, count - 1)
        val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
        WallpaperPickOverlay(
            index = idx,
            slot = slot,
            settings = settings,
            activeDark = settings.effectiveDark(systemDark),
            onPick = { i -> settingsCtrl.applyWallpaperPick(i, slot) },
            onClose = { modal = null },
        )
    }

    (modal as? OverlayState.QuickLayout)?.let { m ->
        val order = QuickRowConfig.normalizeOrder(settings.quickRowOrder)
        val hidden = QuickRowConfig.normalizeHidden(settings.quickRowHidden)
        val rows = QuickItems.configRows(order)
        val idx = m.index.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
        QuickLayoutOverlay(
            index = idx,
            order = order,
            hidden = hidden.toSet(),
            onFocus = { i -> modal = m.copy(index = i) },
            onToggle = { id ->
                val nh = QuickRowConfig.toggleHidden(order, hidden, id)
                if (nh == null) toast(ctx, "至少保留 1 项可见") else Store.update { it.copy(quickRowHidden = nh) }
            },
            onMove = { from, to ->
                Store.update { it.copy(quickRowOrder = QuickRowConfig.moveOrder(order, from, to)) }
                modal = m.copy(index = to)
            },
            onReset = {
                Store.update {
                    it.copy(
                        quickRowOrder = QuickRowConfig.DEFAULT_ORDER,
                        quickRowHidden = QuickRowConfig.DEFAULT_HIDDEN,
                    )
                }
                modal = m.copy(index = 0)
                toast(ctx, "已恢复默认快速设置")
            },
            onClose = { modal = null },
        )
    }

    (modal as? OverlayState.SwitchAsk)?.let { m ->
        val target = m.target
        val what = when (target) {
            is SwitchTarget.Game -> "启动「${target.name}」"
            is SwitchTarget.App -> "打开「${target.name}」（${target.kindLabel}）"
            is SwitchTarget.Stream -> "启动「${target.name}」串流"
            is SwitchTarget.AppShortcut -> "打开「${target.name}」的快捷方式「${target.shortcutName}」"
        }
        ConfirmOverlay(
            title = "正在运行其他游戏",
            message = "正在游玩「${m.fromName}」，${what}会结束当前游戏，未保存的进度将丢失。是否继续？",
            confirmLabel = "关闭并开始",
            selected = m.sel,
            onConfirm = { launchCtrl.confirmSwitch() },
            onCancel = { modal = null },
        )
    }

    // 1.0.289：发现新游戏的轻提示（自动消失，不阻塞操作）。
    LaunchedEffect(newGamesToast) {
        val names = newGamesToast
        if (names.isNotEmpty()) {
            toast(ctx, "发现新游戏：${names.take(3).joinToString("、")}" + if (names.size > 3) " 等 ${names.size} 款" else "")
            newGamesToast = emptyList()
        }
    }

    // 1.0.289：启动失败 / 存档还原确认弹窗（画在主窗口里，手柄按键直接处理）。
    (modal as? OverlayState.LaunchFail)?.let { m ->
        NoticeOverlay(title = m.title, message = m.reason, onClose = { modal = null })
    }
    (modal as? OverlayState.SaveRestore)?.let { m ->
        val g = m.game
        val host = m.host
        SaveRestoreOverlay(
            gameName = g.name,
            backupName = SaveBackup.latestBackup(host, g.titleId)?.name ?: "",
            onConfirm = {
                modal = m.under
                scope.launch {
                    val (ok, msg) = withContext(Dispatchers.IO) { SaveBackup.restoreLatest(host, g.titleId) }
                    toast(ctx, msg)
                    if (ok && (modal as? OverlayState.InfoGame)?.game?.key == g.key) infoCtrl.refreshSaveInfo(g)
                }
            },
            onCancel = { modal = m.under },
        )
    }

    // 锁屏永远画在最顶层：亮屏锁屏时必须盖住底层所有弹层（含快速设置项目等 top overlay）。
    if (lockOpen) {
        LockScreen(
            settings = settings,
            count = lockCount,
            fading = lockFade,
            taps = settings.unlockTaps.coerceIn(2, 5),
            // 总开关（设置里「隐藏」）永远优先；锁屏只在亮屏触发，太阳图标必画。
            showGear = settings.lockGear && lockByWake,
            onTap = { lockPress(-100) },
            onSleep = {
                scope.launch {
                    val r = PowerCtl.sleep(ctx)
                    if (r.isFailure) toast(ctx, r.exceptionOrNull()?.message ?: "休眠失败")
                }
            },
        )
    }
    }
}
