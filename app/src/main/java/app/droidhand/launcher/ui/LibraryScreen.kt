package app.droidhand.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.LIB_LETTERS
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.LibTab
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.byLetter
import app.droidhand.launcher.data.libSortLabel
import app.droidhand.launcher.data.libraryOrder
import app.droidhand.launcher.data.matchesSearch

const val LIB_COLS = 6

/** The grid tile of this page: six across, a quarter smaller than the ones on the home row. */
private val GRID_TILE = 252.dp
private val GRID_RADIUS = 18.dp
private val LETTER_H = 28.dp

/**
 * 我的游戏 / 安卓软件. Both columns show the same grid; only what is in them differs. The
 * alphabet strip on the left can be tapped or stepped through with LT/RT, and the two titles
 * at the top are buttons as well as LB/RB targets.
 */
@Composable
fun LibraryScreen(
    tab: LibTab,
    games: List<LibItem>,
    apps: List<LibItem>,
    selected: Int,
    letter: String?,
    query: String = "",
    settings: Settings,
    onTab: (LibTab) -> Unit,
    onLetter: (String?) -> Unit,
    onSelect: (Int) -> Unit,
    onLaunch: (LibItem) -> Unit,
    onPinSelected: (LibItem) -> Unit = {},
    onSearch: () -> Unit = {},
    onClearSearch: () -> Unit = {},
    onBack: () -> Unit = {},
    /** 触屏排序入口：点击按 名称 → 最近游玩 → 游玩时长 → 宿主 循环。 */
    onCycleSort: () -> Unit = {},
    /** 多选模式：点卡片切换勾选，不直接启动。 */
    selectMode: Boolean = false,
    selectedKeys: Set<String> = emptySet(),
    hiddenCount: Int = 0,
    onEnterSelect: () -> Unit = {},
    onToggleSelect: (LibItem) -> Unit = {},
    onExitSelect: () -> Unit = {},
    onBatchRemove: () -> Unit = {},
    onBatchHide: () -> Unit = {},
    onBatchPin: () -> Unit = {},
    onRestoreHidden: () -> Unit = {},
    onLongSelect: (LibItem) -> Unit = {},
    onBatchRefresh: () -> Unit = {},
    onBatchRescan: () -> Unit = {},
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScroll: (Int, Int) -> Unit = { _, _ -> },
) {
    val c = LocalDroidHand.current
    val list = if (tab == LibTab.GAMES) games else apps
    val q = query.trim()
    val shown = (if (q.isNotEmpty()) {
        list.filter { it.matchesSearch(q) }
    } else {
        list.byLetter(letter)
    }).libraryOrder(tab)
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = initialScrollIndex.coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = initialScrollOffset.coerceAtLeast(0),
    )
    LaunchedEffect(gridState) {
        androidx.compose.runtime.snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collect { (i, o) -> onScroll(i, o) }
    }
    var skipRestoreScroll by remember {
        mutableStateOf(initialScrollIndex > 0 || initialScrollOffset > 0)
    }
    val showSections = tab == LibTab.GAMES
    val firstMoon = if (showSections) shown.indexOfFirst { it is LibItem.App && it.a.isMoonlight } else -1
    val localCount = if (firstMoon < 0) shown.size else firstMoon
    val moonCount = shown.size - localCount
    val hasLocal = localCount > 0
    val hasMoon = moonCount > 0
    fun gridIndexFor(flat: Int): Int =
        if (!showSections) flat
        else flat + (if (hasLocal) 1 else 0) + (if (hasMoon && flat >= localCount) 1 else 0)
    fun rowStartGridFor(flat: Int): Int {
        if (!showSections) return (flat / LIB_COLS) * LIB_COLS
        return if (flat < localCount) {
            if (flat < LIB_COLS) 0 else (flat / LIB_COLS) * LIB_COLS + 1
        } else {
            val j = flat - localCount
            if (j < LIB_COLS) gridIndexFor(localCount) - 1
            else gridIndexFor(localCount + (j / LIB_COLS) * LIB_COLS)
        }
    }

    LaunchedEffect(tab, letter, selected, shown.size) {
        if (shown.isEmpty()) return@LaunchedEffect
        if (skipRestoreScroll) {
            skipRestoreScroll = false
            return@LaunchedEffect
        }
        gridState.scrollToItem(rowStartGridFor(selected.coerceIn(0, shown.lastIndex)).coerceAtLeast(0))
    }

    Column(Modifier.fillMaxSize()) {
        // Two underlined tabs; 安卓软件 sits to the right of 我的游戏. The device's performance
        // overlay covers the very top of the screen and eats touches there, so the tabs sit below it.
        Box(Modifier.fillMaxWidth().height(170.dp)) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 64.dp, end = 64.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                LibTabLabel("我的游戏", tab == LibTab.GAMES) { onTab(LibTab.GAMES) }
                Spacer(Modifier.width(120.dp))
                LibTabLabel("安卓软件", tab == LibTab.APPS) { onTab(LibTab.APPS) }
            }
            Row(
                Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = 30.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    (if (q.isNotEmpty()) "搜索" else (letter ?: "全部")) + "　${shown.size} 个",
                    color = c.sub,
                    fontSize = DType.bodySm
                )
            }
            // 排序切换 / 多选模式入口 / 已隐藏项恢复：触屏直接点。
            Row(
                Modifier.align(Alignment.CenterEnd).padding(end = 64.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HeaderPill("排序：${libSortLabel(settings.libSort)}", c) { onCycleSort() }
                Spacer(Modifier.width(10.dp))
                if (selectMode) {
                    Text("已选 ${selectedKeys.size} 项", color = c.text, fontSize = DType.bodySm)
                    Spacer(Modifier.width(12.dp))
                    HeaderPill("完成", c) { onExitSelect() }
                } else {
                    if (hiddenCount > 0) {
                        HeaderPill("已隐藏 $hiddenCount · 恢复", c) { onRestoreHidden() }
                        Spacer(Modifier.width(10.dp))
                    }
                    HeaderPill("多选", c) { onEnterSelect() }
                }
            }
            // 搜索入口：触屏点这里，手柄按 X；有搜索词时显示当前关键词，× 清空。
            Row(
                Modifier.align(Alignment.BottomStart).padding(start = 64.dp, bottom = 28.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(DRadius.l))
                        .background(c.pill)
                        .clickable { onSearch() }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("搜索", color = c.sub, fontSize = DType.bodySm)
                    if (q.isNotEmpty()) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            q,
                            color = c.text,
                            fontSize = DType.bodySm,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 260.dp)
                        )
                    }
                }
                if (q.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(DRadius.xl))
                            .background(c.pill)
                            .clickable { onClearSearch() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("×", color = c.text, fontSize = DType.titleSm, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().weight(1f)) {
            // A-Z strip: tap a letter, or step through it with LT/RT.
            Column(
                Modifier.width(76.dp).padding(start = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LIB_LETTERS.forEach { l ->
                    val active = l == letter
                    Box(
                        Modifier
                            .width(60.dp)
                            .height(LETTER_H)
                            .clip(RoundedCornerShape(DRadius.s))
                            .background(if (active) c.accent else Color.Transparent)
                            .clickable { onLetter(l) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            l ?: "全",
                            color = if (active) c.bg else c.sub,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (shown.isEmpty()) {
                DhEmptyState(
                    title = if (q.isNotEmpty()) "没有找到匹配「$q」的项目"
                    else if (letter == null) if (tab == LibTab.APPS) "没有可显示的安卓软件" else "这个列表是空的"
                    else "这个字母下没有软件",
                    message = if (q.isEmpty() && letter == null && tab != LibTab.APPS)
                        "把游戏放进共享目录 DroidHand（可自建子目录），放进去就会自动显示。" else null,
                    glyph = if (tab == LibTab.APPS) Glyph.APP_GRID else Glyph.LIST,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    modifier = Modifier.weight(1f),
                    columns = GridCells.Fixed(LIB_COLS),
                    contentPadding = PaddingValues(horizontal = 64.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    if (showSections) {
                        if (hasLocal) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                LibrarySectionHeader("本地游戏", localCount, c.name, c)
                            }
                            items(localCount) { i ->
                                LibraryGridItem(
                                    item = shown[i], index = i, selected = i == selected,
                                    selectMode = selectMode, checked = selectMode && shown[i].key in selectedKeys,
                                    settings = settings, c = c,
                                    onSelect = onSelect, onLaunch = onLaunch, onToggleSelect = onToggleSelect,
                                    onLongSelect = onLongSelect, onInfo = onPinSelected,
                                )
                            }
                        }
                        if (hasMoon) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                LibrarySectionHeader("Moonlight 串流", moonCount, c.success, c)
                            }
                            items(moonCount) { j ->
                                val i = localCount + j
                                LibraryGridItem(
                                    item = shown[i], index = i, selected = i == selected,
                                    selectMode = selectMode, checked = selectMode && shown[i].key in selectedKeys,
                                    settings = settings, c = c,
                                    onSelect = onSelect, onLaunch = onLaunch, onToggleSelect = onToggleSelect,
                                    onLongSelect = onLongSelect, onInfo = onPinSelected,
                                )
                            }
                        }
                    } else {
                        items(shown.size) { i ->
                            LibraryGridItem(
                                item = shown[i], index = i, selected = i == selected,
                                selectMode = selectMode, checked = selectMode && shown[i].key in selectedKeys,
                                settings = settings, c = c,
                                onSelect = onSelect, onLaunch = onLaunch, onToggleSelect = onToggleSelect,
                                onLongSelect = onLongSelect, onInfo = onPinSelected,
                            )
                        }
                    }
                }
            }
        }

        HintBar(
            hints = if (selectMode) listOf(
                HintAction("A", "勾选", onClick = { shown.getOrNull(selected)?.let(onToggleSelect) }, enabled = shown.isNotEmpty()),
                HintAction("+", "加入主页", onClick = onBatchPin, enabled = selectedKeys.isNotEmpty()),
                HintAction("X", "隐藏", onClick = onBatchHide, enabled = selectedKeys.isNotEmpty()),
                HintAction("Y", "移出", onClick = onBatchRemove, enabled = selectedKeys.isNotEmpty()),
                HintAction("LT", "刷新封面", onClick = onBatchRefresh, enabled = selectedKeys.isNotEmpty()),
                HintAction("RT", "重扫描", onClick = onBatchRescan),
                HintAction("−", "退出", onClick = onExitSelect),
                HintAction("B", "完成", onClick = onExitSelect),
            ) else listOf(
                HintAction("LB/RB", "切栏"),
                HintAction("LT/RT", "首字母"),
                HintAction("X", "搜索", onClick = onSearch),
                HintAction("+", "软件信息", onClick = { shown.getOrNull(selected)?.let(onPinSelected) }, enabled = shown.isNotEmpty()),
                HintAction(
                    "A", if (tab == LibTab.GAMES) "开始游戏" else "打开软件",
                    onClick = { shown.getOrNull(selected)?.let(onLaunch) },
                    enabled = shown.isNotEmpty(),
                ),
                HintAction("−", "多选", onClick = onEnterSelect),
                HintAction("B", "返回", onClick = onBack),
            )
        )
    }
}

@Composable
private fun LibTabLabel(text: String, active: Boolean, onClick: () -> Unit) {
    val c = LocalDroidHand.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp)
    ) {
        Text(
            text,
            color = if (active) c.text else c.sub,
            fontSize = 34.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .width(210.dp)
                .height(3.dp)
                .background(if (active) c.text.copy(alpha = 0.85f) else Color.Transparent)
        )
    }
}

@Composable
private fun LibrarySectionHeader(title: String, count: Int, dot: Color, c: DroidHandColors) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(5.dp).height(24.dp).clip(RoundedCornerShape(3.dp)).background(dot))
        Spacer(Modifier.width(10.dp))
        Text(title, color = c.text, fontSize = DType.body, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        Text("· $count", color = c.sub, fontSize = 20.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryGridItem(
    item: LibItem,
    index: Int,
    selected: Boolean,
    selectMode: Boolean,
    checked: Boolean,
    settings: Settings,
    c: DroidHandColors,
    onSelect: (Int) -> Unit,
    onLaunch: (LibItem) -> Unit,
    onToggleSelect: (LibItem) -> Unit,
    onLongSelect: (LibItem) -> Unit,
    onInfo: (LibItem) -> Unit,
) {
    val angle = sweepAngle()
    Column(
        Modifier
            .clip(RoundedCornerShape(GRID_RADIUS + 8.dp))
            .dhSweepBorder(selected || checked, angle, radius = GRID_RADIUS + 8.dp, stroke = if (checked) 4.dp else 3.dp, inset = 1.dp)
            .padding(10.dp)
    ) {
        when (item) {
            is LibItem.Game -> GameTile(
                entry = item.e,
                cover = settings.covers[item.key] ?: item.e.iconPath,
                selected = false,
                onClick = {
                    onSelect(index)
                    if (selectMode) onToggleSelect(item) else onLaunch(item)
                },
                onLongClick = { onLongSelect(item) },
                size = GRID_TILE,
                radius = GRID_RADIUS,
            )
            is LibItem.App -> AppTile(
                app = item.a,
                cover = settings.covers[item.key],
                onClick = {
                    onSelect(index)
                    if (selectMode) onToggleSelect(item) else onLaunch(item)
                },
                onLongClick = { onLongSelect(item) },
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                (if (selectMode) (if (checked) "✓ " else "○ ") else "") + item.name,
                color = if (checked) c.accent else c.text,
                fontSize = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            // 触屏入口：与 + 一致，打开软件信息弹层。
            Text(
                "…",
                color = c.sub,
                fontSize = DType.body,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(DRadius.s))
                    .clickable { onSelect(index); onInfo(item) }
                    .padding(horizontal = 8.dp)
            )
        }
        Text(
            item.subtitleFor(settings),
            color = c.sub,
            fontSize = 17.sp,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** An installed Android app in the same 252 dp slot a ROM cover uses. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppTile(
    app: AppInfo,
    cover: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val c = LocalDroidHand.current
    // 应用图标解码较重：按 icon 实例缓存，避免每次重组都 toBitmap。
    val icon = remember(app.icon) {
        try {
            app.icon?.toBitmap(160, 160)?.asImageBitmap()
        } catch (e: Exception) {
            null
        }
    }
    Box(
        Modifier
            .size(GRID_TILE)
            .clip(RoundedCornerShape(GRID_RADIUS))
            .background(c.pill)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center
    ) {
        // 用户自己换的封面优先；封面文件失效时回退 Steam 海报，再没有才画应用图标/首字母
        val coverFile = cover?.let { java.io.File(it) }?.takeIf { it.isFile }
        // Steam 游戏：封面按方形裁切铺满，与游戏封面观感一致（不缩放成小方块）
        val steamArt = app.artPath?.let { java.io.File(it) }?.takeIf { it.isFile }
        if (steamArt != null && coverFile == null) {
            coil.compose.AsyncImage(
                model = steamArt,
                contentDescription = app.label,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (coverFile != null) {
            coil.compose.AsyncImage(
                model = coverFile,
                contentDescription = app.label,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.size(GRID_TILE)
            )
        } else if (icon != null) {
            Image(icon, contentDescription = app.label, modifier = Modifier.size(180.dp))
        } else {
            Text(
                app.label.take(1).uppercase(),
                color = c.icon,
                fontSize = 72.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun HeaderPill(text: String, c: DroidHandColors, onClick: () -> Unit) {
    DhChip(text = text, selected = false, onClick = onClick, fontSize = 20.sp)
}
