package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.GameShop
import app.droidhand.launcher.data.Store
import coil.compose.AsyncImage

private val SHOP_TILE = 252.dp
private val SHOP_RADIUS = 18.dp

/**
 * 游戏商店页：展示商店清单，把未安装的已 build 包下载到 DroidHand/<Host>/。
 * 状态判定只保留「已安装 / 可下载」，下载中 / 失败在条目上显示进度与重试提示。
 */
@Composable
internal fun ShopScreen(
    catalog: GameShop.Catalog?,
    loading: Boolean,
    error: String?,
    configured: Boolean,
    games: List<GameEntry>,
    filter: Int,
    selected: Int,
    downloads: Map<String, ShopDownload>,
    onSelect: (Int) -> Unit,
    onActivate: (GameShop.Item) -> Unit,
    onFilter: (Int) -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScroll: (Int, Int) -> Unit = { _, _ -> },
) {
    val c = LocalDroidHand.current
    val all = catalog?.items.orEmpty()
    val installedCount = all.count { GameShop.isInstalled(it, games) }
    val shown = shopVisible(catalog, games, filter)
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
        androidx.compose.runtime.mutableStateOf(initialScrollIndex > 0 || initialScrollOffset > 0)
    }

    LaunchedEffect(filter, selected, shown.size) {
        if (shown.isNotEmpty()) {
            if (skipRestoreScroll) {
                skipRestoreScroll = false
                return@LaunchedEffect
            }
            gridState.scrollToItem((selected.coerceIn(0, shown.lastIndex) / SHOP_COLS) * SHOP_COLS)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(160.dp)) {
            Column(Modifier.align(Alignment.BottomStart).padding(start = 64.dp, bottom = 18.dp)) {
                Text("游戏商店", color = c.text, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        !configured -> "未配置商店源 · 去 设置 → 联网与更新 填写"
                        catalog != null -> "${catalog.name} · 共 ${all.size} 个游戏"
                        else -> Store.state.value.storeUrl
                    },
                    color = c.sub,
                    fontSize = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShopPill("全部 ${all.size}", filter == 0, c) { onFilter(0) }
                Spacer(Modifier.width(10.dp))
                ShopPill("可下载 ${all.size - installedCount}", filter == 1, c) { onFilter(1) }
                Spacer(Modifier.width(10.dp))
                ShopPill("已安装 $installedCount", filter == 2, c) { onFilter(2) }
                Spacer(Modifier.width(16.dp))
                ShopPill(if (loading) "刷新中…" else "刷新", false, c) { onRefresh() }
            }
        }

        when {
            !configured -> ShopNotice(
                title = "还没有配置商店源",
                body = "在 设置 → 联网与更新 → 商店源地址 填写商店清单地址（如 http://192.168.x.x:5012/store.json）。\n配置后这里会列出服务器上的游戏，可直接下载到 DroidHand 文件夹。",
                action = "去设置商店源" to onOpenSettings,
                c = c,
                modifier = Modifier.weight(1f),
            )
            loading && catalog == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = c.name)
                    Spacer(Modifier.height(18.dp))
                    Text("正在获取商店清单…", color = c.sub, fontSize = DType.body)
                }
            }
            error != null && catalog == null -> ShopNotice(
                title = "加载商店失败",
                body = "$error\n可在 设置 → 联网与更新 → 商店源地址 修改",
                action = "按 A 重试" to onRefresh,
                c = c,
                modifier = Modifier.weight(1f),
            )
            shown.isEmpty() -> DhEmptyState(
                title = when (filter) {
                    1 -> "没有可下载的游戏（全部已安装）"
                    2 -> "还没有已安装的商店游戏"
                    else -> "商店里还没有游戏"
                },
                glyph = Glyph.STORE,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            else -> LazyVerticalGrid(
                state = gridState,
                modifier = Modifier.weight(1f),
                columns = GridCells.Fixed(SHOP_COLS),
                contentPadding = PaddingValues(horizontal = 64.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                items(shown.size) { i ->
                    ShopTile(
                        item = shown[i],
                        index = i,
                        selected = i == selected,
                        installed = GameShop.isInstalled(shown[i], games),
                        download = downloads[shown[i].key],
                        c = c,
                        onSelect = onSelect,
                        onActivate = onActivate,
                    )
                }
            }
        }

        val focus = shown.getOrNull(selected.coerceIn(0, shown.lastIndex.coerceAtLeast(0)))
        val focusDl = focus?.let { downloads[it.key] }
        val focusInstalled = focus != null && GameShop.isInstalled(focus, games)
        HintBar(
            hints = when {
                !configured -> listOf(
                    HintAction("A", "去设置商店源", onClick = onOpenSettings),
                    HintAction("B", "返回", onClick = onBack),
                )
                catalog == null && error != null -> listOf(
                    HintAction("A", "重试", onClick = onRefresh),
                    HintAction("+", "刷新", onClick = onRefresh),
                    HintAction("MENU", "改地址", onClick = onOpenSettings),
                    HintAction("B", "返回", onClick = onBack),
                )
                else -> listOf(
                    HintAction("X", "筛选", onClick = { onFilter((filter + 1) % 3) }),
                    HintAction("+", "刷新", onClick = onRefresh),
                    HintAction(
                        "A",
                        when {
                            focus == null -> "下载"
                            focusInstalled -> "已安装"
                            focusDl?.active == true -> "取消下载"
                            focusDl?.error != null -> "重试"
                            else -> "下载"
                        },
                        onClick = { focus?.let(onActivate) },
                        enabled = focus != null && !focusInstalled,
                    ),
                    HintAction("B", "返回", onClick = onBack),
                )
            }
        )
    }
}

@Composable
private fun ShopNotice(
    title: String,
    body: String,
    action: Pair<String, () -> Unit>,
    c: DroidHandColors,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(horizontal = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, color = c.text, fontSize = DType.title, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Text(body, color = c.sub, fontSize = DType.body, lineHeight = 32.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(26.dp))
            DhButton(label = action.first, onClick = action.second, fontSize = DType.body)
        }
    }
}

@Composable
private fun ShopPill(text: String, active: Boolean, c: DroidHandColors, onClick: () -> Unit) {
    DhChip(text = text, selected = active, onClick = onClick, fontSize = 20.sp)
}

@Composable
private fun ShopTile(
    item: GameShop.Item,
    index: Int,
    selected: Boolean,
    installed: Boolean,
    download: ShopDownload?,
    c: DroidHandColors,
    onSelect: (Int) -> Unit,
    onActivate: (GameShop.Item) -> Unit,
) {
    val angle = sweepAngle()
    Column(
        Modifier
            .clip(RoundedCornerShape(SHOP_RADIUS + 8.dp))
            .dhSweepBorder(selected, angle, radius = SHOP_RADIUS + 8.dp, stroke = 3.dp, inset = 1.dp)
            .padding(10.dp)
            .clickable {
                onSelect(index)
                onActivate(item)
            }
    ) {
        Box(
            Modifier
                .size(SHOP_TILE)
                .clip(RoundedCornerShape(SHOP_RADIUS))
                .background(c.pill),
            contentAlignment = Alignment.Center
        ) {
            if (item.cover != null) {
                AsyncImage(
                    model = item.cover,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    item.title.take(2),
                    color = c.icon,
                    fontSize = 56.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.title,
            color = c.text,
            fontSize = 20.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        val sub = buildList {
            item.version?.takeIf { it.isNotBlank() }?.let { add("v$it") }
            add(GameShop.sizeText(item.size))
        }.joinToString(" · ")
        Text(
            sub,
            color = c.sub,
            fontSize = 17.sp,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        when {
            installed -> Text(
                "已安装",
                color = c.success,
                fontSize = DType.caption,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            download?.active == true -> Column(Modifier.fillMaxWidth()) {
                val pct = download.progress.coerceIn(0, 100)
                DhProgress(progress = pct / 100f, modifier = Modifier.fillMaxWidth(), height = 6.dp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "下载中 $pct%",
                    color = c.name,
                    fontSize = 17.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            download?.error != null -> Text(
                "失败 · 按 A 重试",
                color = c.danger,
                fontSize = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            else -> Text(
                "可下载",
                color = c.name,
                fontSize = DType.caption,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}