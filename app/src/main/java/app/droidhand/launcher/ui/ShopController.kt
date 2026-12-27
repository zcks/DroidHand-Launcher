package app.droidhand.launcher.ui

import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameShop
import app.droidhand.launcher.data.SharedGames
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 商店网格列数（与资料库一致，6 列）。 */
internal const val SHOP_COLS = 6

/** 按筛选页签取商店条目：0 全部 / 1 可下载 / 2 已安装。 */
internal fun shopVisible(
    catalog: GameShop.Catalog?,
    games: List<GameEntry>,
    filter: Int,
): List<GameShop.Item> {
    val items = catalog?.items ?: return emptyList()
    return when (filter) {
        1 -> items.filter { !GameShop.isInstalled(it, games) }
        2 -> items.filter { GameShop.isInstalled(it, games) }
        else -> items
    }
}

/**
 * 游戏商店控制器：拉清单 / 筛选 / 下载安装 / 取消 / 重试。
 * 下载任务跑在 controller 的 scope 里，离开商店页继续下载；完成后调用 catalogCtrl.rescan()
 * 让扫描结果更新，页面上的「已安装」状态随 library.games 自动刷新。
 */
internal class ShopController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val pageState: MutableState<Page>,
    private val storeUi: StoreUiState,
    private val library: LibraryUiState,
    private val settingsUi: SettingsUiState,
    private val catalogCtrl: CatalogController,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var refreshJob: Job? = null
    private val jobs = HashMap<String, Job>()
    /** 每个 item.key 当前有效的下载代次；旧协程完成/取消时不能动新代次的状态。 */
    private val activeIds = HashMap<String, Long>()
    private val nextId = java.util.concurrent.atomic.AtomicLong(0L)

    fun open() {
        sfx.play(Slot.CONFIRM)
        pageState.value = Page.STORE
        storeUi.index.value = 0
        if (Store.state.value.storeUrl.isBlank()) {
            storeUi.catalog.value = null
            storeUi.loading.value = false
            storeUi.error.value = null
            return
        }
        refresh(quiet = storeUi.catalog.value != null)
    }

    /** 拉取商店清单；quiet=true 时保留旧清单，失败只 toast。 */
    fun refresh(quiet: Boolean = false) {
        val url = Store.state.value.storeUrl.trim()
        if (url.isEmpty()) {
            storeUi.catalog.value = null
            storeUi.loading.value = false
            storeUi.error.value = null
            return
        }
        refreshJob?.cancel()
        storeUi.loading.value = true
        if (!quiet) storeUi.error.value = null
        refreshJob = scope.launch {
            try {
                val catalog = withContext(Dispatchers.IO) { GameShop.fetchCatalog(url) }
                storeUi.catalog.value = catalog
                storeUi.error.value = null
                clampIndex()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = (e as? GameShop.ShopError)?.message ?: e.message ?: "加载商店失败"
                if (quiet && storeUi.catalog.value != null) {
                    toast(ctx, "商店刷新失败：$msg")
                } else {
                    storeUi.error.value = msg
                }
            } finally {
                storeUi.loading.value = false
            }
        }
    }

    fun setFilter(filter: Int) {
        if (filter == storeUi.filter.value) return
        storeUi.filter.value = filter
        storeUi.index.value = 0
        sfx.play(Slot.MOVE)
    }

    fun cycleFilter() {
        setFilter((storeUi.filter.value + 1) % 3)
    }

    private fun clampIndex() {
        val shown = shopVisible(storeUi.catalog.value, library.games.value, storeUi.filter.value)
        val last = shown.lastIndex.coerceAtLeast(0)
        if (storeUi.index.value > last) storeUi.index.value = last
    }

    /** A 键 / 点击条目：已安装提示；下载中再按取消；失败重试；否则开始下载。 */
    fun activate(item: GameShop.Item) {
        if (GameShop.isInstalled(item, library.games.value)) {
            toast(ctx, "「${item.title}」已安装，可回主页启动")
            return
        }
        val st = storeUi.downloads[item.key]
        if (st?.active == true) {
            cancel(item)
            return
        }
        install(item)
    }

    fun install(item: GameShop.Item) {
        if (!Environment.isExternalStorageManager()) {
            toast(ctx, "需要「所有文件访问」权限才能下载到 DroidHand")
            openAllFilesPage(ctx)
            return
        }
        val dir = GameShop.targetDir(item.hostId)
        if (dir == null) {
            toast(ctx, "不支持的宿主：${item.hostId}")
            return
        }
        SharedGames.ensure()
        if (!dir.isDirectory && !dir.mkdirs()) {
            val msg = "无法创建目录：${dir.absolutePath}"
            storeUi.downloads[item.key] = ShopDownload(error = msg)
            toast(ctx, msg)
            return
        }
        val target = File(dir, item.file)
        if (target.isFile && target.length() == item.size) {
            storeUi.downloads.remove(item.key)
            toast(ctx, "文件已在本地，正在重新扫描")
            catalogCtrl.rescan()
            return
        }
        if (!GameShop.hasSpace(dir, item.size)) {
            val msg = "存储空间不足：需要 ${GameShop.sizeText(item.size)}，可用 ${GameShop.sizeText(GameShop.freeBytes(dir))}"
            storeUi.downloads[item.key] = ShopDownload(error = msg)
            toast(ctx, msg)
            return
        }
        jobs[item.key]?.cancel()
        val id = nextId.incrementAndGet()
        activeIds[item.key] = id
        storeUi.downloads[item.key] = ShopDownload(progress = 0, active = true, id = id)
        sfx.play(Slot.CONFIRM)
        jobs[item.key] = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    GameShop.download(item, dir) { pct ->
                        mainHandler.post {
                            val cur = storeUi.downloads[item.key]
                            if (cur?.active == true && cur.id == id) {
                                storeUi.downloads[item.key] = ShopDownload(progress = pct, active = true, id = id)
                            }
                        }
                    }
                }
                if (storeUi.downloads[item.key]?.id != id) return@launch
                storeUi.downloads.remove(item.key)
                toast(ctx, "已下载：${item.title}")
                catalogCtrl.rescan()
            } catch (e: CancellationException) {
                if (storeUi.downloads[item.key]?.id == id) storeUi.downloads.remove(item.key)
                throw e
            } catch (e: Exception) {
                if (storeUi.downloads[item.key]?.id == id) {
                    val msg = (e as? GameShop.ShopError)?.message ?: e.message ?: "下载失败"
                    storeUi.downloads[item.key] = ShopDownload(error = msg, id = id)
                    toast(ctx, "下载失败：$msg")
                }
            } finally {
                if (activeIds[item.key] == id) {
                    activeIds.remove(item.key)
                    jobs.remove(item.key)
                }
            }
        }
    }

    fun cancel(item: GameShop.Item) {
        activeIds.remove(item.key)
        val job = jobs.remove(item.key)
        job?.cancel()
        storeUi.downloads.remove(item.key)
        toast(ctx, "已取消下载")
    }

    /** 未配置商店源时：跳到 设置 → 联网与更新 → 商店源地址。 */
    fun openStoreSourceSetting() {
        val groups = settingsGroups(Store.state.value)
        val gi = groups.indexOfFirst { it.id == "net" }.coerceAtLeast(0)
        val rows = groups.getOrNull(gi)?.rows.orEmpty()
        val ri = rows.indexOfFirst { it.id == "store_url" }.coerceAtLeast(0)
        settingsUi.setGroup.value = gi
        settingsUi.setIndex.value = ri
        settingsUi.setLevel.value = 1
        pageState.value = Page.SETTINGS
        toast(ctx, "请填写商店源地址")
    }
}