package app.droidhand.launcher.ui

import android.content.Context
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.data.AppList
import app.droidhand.launcher.data.AutoCovers
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.LibTab
import app.droidhand.launcher.data.Library
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.ScanLog
import app.droidhand.launcher.data.ScanStats
import app.droidhand.launcher.data.SharedGames
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.StorageUsage
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.rekeyByTitleIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * 扫描 / 资料库重扫 / 安卓软件入口控制器。
 * 扫描代次与图标目录由控制器持有，效果循环继续在 AppRoot 里驱动。
 */
internal class CatalogController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val pageState: MutableState<Page>,
    private val library: LibraryUiState,
    private val home: HomeUiState,
    private val hostUi: HostUiState,
    private val overlays: OverlayUiState,
) {
    /** 扫描代次：后发起的扫描完成时丢弃更早扫描的结果，避免旧列表/旧封面覆盖新结果。 */
    val scanSeq = AtomicInteger(0)
    /** Where a scan parks the icons it reads out of the dumps (`Nup.Info.icon`). */
    val iconDir: File = File(ctx.filesDir, "icons")

    /** 1.0.286：始终扫前端自己创建的共享目录 + 用户手动添加的扫描目录（不再猜宿主默认 ROM 目录）。 */
    fun effectiveRoots(): List<String> {
        SharedGames.ensure()
        val roots = mutableListOf(SharedGames.DIR)
        for (r in Store.state.value.roots) if (r !in roots) roots.add(r)
        return roots
    }

    /** A title renamed in 软件信息 replaces the scanned name everywhere, even after a re-scan. */
    private fun withNames(list: List<GameEntry>): List<GameEntry> = list.map { e ->
        val n = Store.state.value.gameNames[e.key]
        if (!n.isNullOrBlank()) e.copy(name = n) else e
    }

    /**
     * 封面优先级：用户自设封面（settings.covers，UI 层优先取）> 手填封面源缓存（AutoCovers）>
     * 本地容器图标（e.iconPath，扫描时从 NUP/NX/明文 NSP·XCI 读出的图标）> 默认占位。Steam 公开接口只用于 DroidDeck 游戏（SteamList）。
     */
    fun withCovers(list: List<GameEntry>): List<GameEntry> = withNames(list).map { e ->
        AutoCovers.cached(ctx, e.titleId)?.let { e.copy(iconPath = it.absolutePath) } ?: e
    }

    /** 一次扫描的摘要（根目录、候选数、命中数、跳过原因、耗时），写进启动与扫描日志。 */
    private fun scanSummary(st: ScanStats): String =
        "roots=${st.roots.joinToString("; ")} | files=${st.filesSeen} | matched=${st.matched} | " +
            "skipped=${st.skipped.entries.joinToString(", ") { "${it.key}=${it.value}" }} | ${st.durationMs}ms"

    /** 把最近一次扫描摘要追加到 scan.log；没有扫描记录时什么也不做。 */
    fun logScan() {
        Library.lastScan?.let { ScanLog.write(ctx, "scan", scanSummary(it)) }
    }

    /** 1.0.290：统一落扫描结果；发现比上次多出的游戏时给个提示（冷启动首次不提示）。
     *  扫描根目录可读时，空结果也要照常应用（游戏被移走后主页/资料库同步消失）；
     *  只有存储暂时不可用（根目录都读不到）才保留旧列表。 */
    fun applyScanned(scanned: List<GameEntry>) {
        // 1.0.293：按标题 ID 把旧路径留下的记录迁到当前路径 key（同一款游戏换目录不丢封面/改名/参数/隐藏/排序）。
        val before = Store.state.value
        val rekeyed = before.rekeyByTitleIds(scanned)
        if (rekeyed != before) Store.update { it.rekeyByTitleIds(scanned) }
        val identity: (GameEntry) -> String = { g -> g.titleId?.let { "tid:${it.uppercase()}" } ?: g.key }
        val prev = home.knownGameKeys.value
        // 所有扫描根目录都必须存在且可列出；目录存在但权限被撤销（listFiles 返回 null）时
        // 不把空扫描结果当成“游戏都删了”，避免把现有主页/资料库清空。
        val rootsOk = effectiveRoots().all { r ->
            val d = File(r)
            d.isDirectory && runCatching { d.listFiles() }.getOrNull() != null
        }
        val applied = scanned.isNotEmpty() || library.games.value.isEmpty() || rootsOk
        if (applied) {
            home.knownGameKeys.value = scanned.map(identity).toSet()
            library.games.value = scanned
            val added = scanned.filter { prev != null && identity(it) !in prev!! }
            if (prev != null && added.isNotEmpty()) {
                val names = added.map { it.name }
                home.newGamesToast.value = names
            }
        }
        if (library.libIndex.value > library.games.value.lastIndex) {
            library.libIndex.value = library.games.value.lastIndex.coerceAtLeast(0)
        }
    }

    fun openApps() {
        sfx.play(Slot.CONFIRM)
        // 资料库「安卓软件」页与设置的「查找软件（安卓软件）」统一进入同一份安卓软件列表（Dock 没有独立入口）。
        pageState.value = Page.LIBRARY
        library.libTab.value = LibTab.APPS
        library.libLetter.value = null
        library.libSearch.value = ""
        library.libSelect.value = false
        library.libSel.value = emptySet()
        library.libIndex.value = 0
        scope.launch {
            library.apps.value = withContext(Dispatchers.IO) { AppList.installed(ctx) }
        }
    }

    fun rescan() {
        sfx.play(Slot.CONFIRM)
        scope.launch {
            library.loading.value = true
            val seq = scanSeq.incrementAndGet()
            val cur = Store.state.value
            val hosts = hostUi.hosts.value
            val scanned = withCovers(
                Library.scan(effectiveRoots(), cur.hostOverride, iconDir, ctx.assets, hosts)
            )
            if (seq != scanSeq.get()) {
                library.loading.value = false
                return@launch
            }
            logScan()
            applyScanned(scanned)
            library.loading.value = false
            if (cur.netCover && AutoCovers.fetchMissing(ctx, scanned.mapNotNull { it.titleId }, cur.coverBase)) {
                if (seq == scanSeq.get()) library.games.value = withCovers(scanned)
            }
            withContext(Dispatchers.IO) { MoonlightList.refresh(ctx) }
            library.apps.value = withContext(Dispatchers.IO) { AppList.installed(ctx) }
            if (overlays.modal.value is OverlayState.Storage) {
                val report = withContext(Dispatchers.IO) {
                    StorageUsage.measure(ctx, library.games.value, effectiveRoots())
                }
                val cur = overlays.modal.value
                if (cur is OverlayState.Storage) overlays.modal.value = cur.copy(report = report)
            }
        }
    }
}