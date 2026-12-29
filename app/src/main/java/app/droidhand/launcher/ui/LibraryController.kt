package app.droidhand.launcher.ui

import android.content.Context
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.data.AutoCovers
import app.droidhand.launcher.data.DetailPart
import app.droidhand.launcher.data.DumpFormat
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.LIB_LETTERS
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.LibKind
import app.droidhand.launcher.data.Nsp
import app.droidhand.launcher.data.Nup
import app.droidhand.launcher.data.Nx
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.Sniff
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.libraryColumns
import app.droidhand.launcher.data.nextLibSort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 资料库 / 详情页 / 列表菜单 / 批量管理控制器。
 * 列表列顺序按当前 Store 设置与扫描结果即时计算，不捕获组合期快照。
 */
internal class LibraryController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val pageState: MutableState<Page>,
    private val library: LibraryUiState,
    private val overlays: OverlayUiState,
) {
    /** 由组合层在扫描入口就绪后刷新。 */
    var requestRescan: () -> Unit = {}
    /** 主页管理页 → 软件信息：由组合层注入打开软件信息弹层的入口。 */
    var openSoftwareInfo: (LibItem) -> Unit = {}

    private fun columns(): Pair<List<LibItem>, List<LibItem>> =
        libraryColumns(library.games.value, library.apps.value, Store.state.value)

    // ---- 资料库批量管理：多选后加入主页 / 从主页隐藏 / 移出资料库（不删原文件） ----

    fun enterLibSelect(item: LibItem?) {
        library.libSelect.value = true
        library.libSel.value = if (item != null) setOf(item.key) else emptySet()
        sfx.play(Slot.MOVE)
    }

    fun toggleLibSel(item: LibItem) {
        val sel = library.libSel.value
        library.libSel.value = if (item.key in sel) sel - item.key else sel + item.key
        sfx.play(Slot.MOVE)
    }

    fun exitLibSelect() {
        library.libSelect.value = false
        library.libSel.value = emptySet()
        sfx.play(Slot.BACK)
    }

    fun batchPinLib() {
        val keys = library.libSel.value
        if (keys.isEmpty()) return
        val all = (columns().first + columns().second).associateBy { it.key }
        // Steam（DroidDeck）默认自动上主页，不需要写 homePins；只需清掉隐藏标记。
        val pinnedAppKeys = keys.filter { k ->
            (all[k] as? LibItem.App)?.let { !it.a.isSteam } == true
        }.toSet()
        Store.update { st ->
            val pins = st.homePins.toMutableList()
            for (k in pinnedAppKeys) if (k !in pins) pins.add(k)
            st.copy(
                homePins = pins,
                // 选中的本地游戏/应用都取消「从主页隐藏」，否则提示加入主页却仍被过滤掉
                homeHidden = st.homeHidden.filter { it !in keys },
                libHidden = st.libHidden.filter { it !in keys },
            )
        }
        toast(ctx, "已把 ${keys.size} 项加入主页")
        sfx.play(Slot.CONFIRM)
        exitLibSelect()
    }

    fun batchHideLib() {
        val keys = library.libSel.value
        if (keys.isEmpty()) return
        val all = (columns().first + columns().second).associateBy { it.key }
        val hiddenKeys = keys.filter { k ->
            val it = all[k]
            it is LibItem.Game || (it is LibItem.App && (it.a.isMoonlight || it.a.isSteam))
        }.toSet()
        Store.update { st ->
            st.copy(
                homeHidden = (st.homeHidden + hiddenKeys).distinct(),
                homePins = st.homePins.filter { it !in keys },
            )
        }
        toast(ctx, "已从主页隐藏 ${hiddenKeys.size} 项")
        sfx.play(Slot.CONFIRM)
        exitLibSelect()
    }

    fun batchRemoveLib() {
        val keys = library.libSel.value
        if (keys.isEmpty()) return
        Store.update { st ->
            st.copy(
                libHidden = (st.libHidden + keys).distinct(),
                homePins = st.homePins.filter { it !in keys },
                homeHidden = st.homeHidden.filter { it !in keys },
            )
        }
        toast(ctx, "已移出资料库 ${keys.size} 项（原文件保留，可点「已隐藏 · 恢复」找回）")
        sfx.play(Slot.CONFIRM)
        exitLibSelect()
    }

    fun restoreLibHidden() {
        val n = Store.state.value.libHidden.size
        if (n == 0) return
        Store.update { it.copy(libHidden = emptyList()) }
        toast(ctx, "已恢复 $n 项到资料库")
        sfx.play(Slot.CONFIRM)
    }

    /** 把一项在「我的游戏 / 安卓软件」之间移动；回到自然归属时删掉覆盖项。 */
    fun setKind(item: LibItem, kind: LibKind) {
        sfx.play(Slot.CONFIRM)
        Store.update {
            val next = if (kind == item.defaultKind) it.kindOverride - item.key
            else it.kindOverride + (item.key to kind.name)
            it.copy(kindOverride = next)
        }
        toast(ctx, "「${item.name}」已移到" + if (kind == LibKind.GAME) "「我的游戏」" else "「安卓软件」")
    }

    fun batchRefreshCovers() {
        val sel = library.libSel.value
        if (sel.isEmpty()) return
        val all = (columns().first + columns().second).associateBy { it.key }
        val ids = sel.mapNotNull { (all[it] as? LibItem.Game)?.e?.titleId }
        if (ids.isEmpty()) {
            toast(ctx, "选中项里没有带标题 ID 的游戏封面")
            return
        }
        val s = Store.state.value
        if (!s.netCover) {
            toast(ctx, "「联网获取封面」已关闭：请先在 设置 → 联网与更新 开启")
            return
        }
        if (s.coverBase.isBlank()) {
            toast(ctx, "还没配置封面源地址（设置 → 联网与更新）")
            return
        }
        AutoCovers.invalidate(ctx, ids)
        requestRescan()
        toast(ctx, "正在刷新 ${ids.size} 个封面")
    }

    fun batchRescan() {
        requestRescan()
        toast(ctx, "正在重新扫描资料库")
    }

    // ---- 详情页 ----

    fun openDetail(e: GameEntry) {
        sfx.play(Slot.CONFIRM)
        val key = e.key
        library.pinItem.value = null
        library.detailGame.value = e
        library.detailParts.value = emptyList()
        library.detailIndex.value = 0
        library.detailScanning.value = true
        pageState.value = Page.DETAIL
        scope.launch {
            val parts: List<DetailPart> = withContext(Dispatchers.IO) {
                try {
                    val f = File(e.path)
                    // 容器里的包表：NUP 与 NX 各自读，归一成 DetailPart。
                    val packed: List<DetailPart> = when (e.format) {
                        DumpFormat.NUP -> Nup.read(f)?.parts?.map {
                            DetailPart(
                                it.kind,
                                "%016X".format(it.titleId),
                                it.versionText,
                                it.size,
                            )
                        }.orEmpty()
                        DumpFormat.NX -> Nx.read(f)?.parts?.map {
                            DetailPart(
                                it.kind,
                                it.contentId?.let { c -> "%016X".format(c) }
                                    ?: (if (it.kind == Nup.ADDON) null else e.titleId),
                                it.versionLabel,
                                0L,
                                standalone = it.standalone,
                            )
                        }.orEmpty()
                        DumpFormat.NSP, DumpFormat.XCI -> Nsp.read(f)?.parts?.map {
                            DetailPart(it.kind, it.titleId, it.versionText, it.size)
                        }.orEmpty()
                        else -> emptyList()
                    }
                    // 零散更新/DLC：扫游戏所在文件夹（含一级子文件夹），按标题 ID 规则认领。
                    val loose: List<DetailPart> = e.titleId?.let { tid ->
                        f.parentFile?.let { dir ->
                            Sniff.looseFor(tid, dir, e.path).map {
                                DetailPart(it.kind, it.titleId, null, it.size, it.path)
                            }
                        }
                    }.orEmpty()
                    packed + loose
                } catch (err: Exception) {
                    emptyList()
                }
            }
            if (library.detailGame.value?.key == key) {
                library.detailParts.value = parts
                library.detailScanning.value = false
            }
        }
    }

    // ---- 列表排序 / 主页管理页 ----

    /** 切到下一个资料库排序方式（名称 → 最近游玩 → 游玩时长 → 宿主）；排序变了光标回第一格。 */
    fun cycleLibSort() {
        Store.update { it.copy(libSort = nextLibSort(it.libSort)) }
        library.libIndex.value = 0
        sfx.play(Slot.MOVE)
    }

    /** 资料库 → + / 软件信息 → 管理：所选软件的主页管理页。 */
    fun openPinScreen(item: LibItem, backTo: Page = Page.LIBRARY) {
        sfx.play(Slot.CONFIRM)
        library.pinItem.value = item
        library.pinIndex.value = 0
        library.pinBackPage.value = backTo
        pageState.value = Page.PIN
    }

    /** Is this software on the home row right now? Games/Steam are unless removed, apps only when pinned. */
    fun isOnHome(item: LibItem): Boolean {
        val s = Store.state.value
        return when (item) {
            is LibItem.Game -> item.e.key !in s.homeHidden
            // DroidDeck（Steam）游戏和本地游戏一样默认在主页，可用 homeHidden 移除。
            is LibItem.App -> when {
                item.a.isSteam -> item.key !in s.homeHidden && item.key !in s.libHidden
                // Moonlight 串流游戏：必须手动加入主页；homeHidden 记录"用户主动从主页隐藏"。
                item.a.isMoonlight ->
                    item.key in s.homePins && item.key !in s.homeHidden && item.key !in s.libHidden
                else -> item.key in s.homePins
            }
        }
    }

    /** Row 0 of the pin page: put the software on the home row, or take it back off. */
    fun toggleHome(item: LibItem) {
        sfx.play(Slot.CONFIRM)
        when (item) {
            is LibItem.Game -> Store.update { s ->
                val hidden = item.e.key in s.homeHidden
                s.copy(homeHidden = if (hidden) s.homeHidden - item.e.key else s.homeHidden + item.e.key)
            }
            is LibItem.App -> Store.update { s ->
                when {
                    item.a.isSteam -> {
                        val hidden = item.key in s.homeHidden
                        s.copy(
                            homeHidden = if (hidden) s.homeHidden - item.key else (s.homeHidden + item.key).distinct(),
                            homePins = s.homePins - item.key,
                        )
                    }
                    item.a.isMoonlight -> {
                        val on = item.key in s.homePins && item.key !in s.homeHidden
                        if (on) {
                            s.copy(homePins = s.homePins - item.key, homeHidden = (s.homeHidden + item.key).distinct())
                        } else {
                            s.copy(
                                homePins = if (item.key in s.homePins) s.homePins else s.homePins + item.key,
                                homeHidden = s.homeHidden - item.key,
                            )
                        }
                    }
                    else -> {
                        val pinned = item.key in s.homePins
                        s.copy(homePins = if (pinned) s.homePins - item.key else s.homePins + item.key)
                    }
                }
            }
        }
        val now = isOnHome(item)
        toast(ctx, if (now) "已添加到主屏幕" else "已从主屏幕移除")
    }

    /** One action list shared by the A key and a tap on a pin-page row. */
    fun activatePinRow(index: Int) {
        val item = library.pinItem.value ?: return
        sfx.play(Slot.CONFIRM)
        when (index) {
            0 -> toggleHome(item)
            1 -> {
                val backTo = library.pinBackPage.value
                library.pinItem.value = null
                pageState.value = backTo
                openSoftwareInfo(item)
            }
        }
    }

    /** LT/RT step through 全部 → A … Z → #. */
    fun nextLetter(step: Int) {
        sfx.play(Slot.MOVE)
        library.libSearch.value = ""
        val at = LIB_LETTERS.indexOf(library.libLetter.value).coerceAtLeast(0)
        library.libLetter.value = LIB_LETTERS[(at + step + LIB_LETTERS.size) % LIB_LETTERS.size]
        library.libIndex.value = 0
    }

    /** 资料库搜索：复用文本输入弹层，输入时列表实时过滤。 */
    fun openLibSearch() {
        sfx.play(Slot.CONFIRM)
        overlays.modal.value = OverlayState.Rename(field = "lib_search", draft = library.libSearch.value)
    }
}