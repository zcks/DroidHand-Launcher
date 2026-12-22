package app.droidhand.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.droidhand.launcher.data.Gallery
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val ALBUM_COLS = 5

private val ALBUM_RADIUS = 8.dp

/** 1920×1080 设计值（设计 px，闭区间，页面左侧全部乘横向缩放 s）。 */
private val ALBUM_HEADER_H = 127.dp          // 页眉横线 y=127
private val ALBUM_CELL_H = 164.dp           // 单元格 290×164（16:9）
private val ALBUM_COL_START = 255.dp        // 首列起点 x=255（列距 304、列隙 14）
private val ALBUM_GRID_RIGHT = 1761.dp      // 网格右端（255+5*290+4*14；参考墨迹 1760）
private val ALBUM_GRID_TOP = 64.dp          // 行起点 y=192 = 页眉 128 + 64
private val ALBUM_GAP = 14.dp               // 行/列间隙
private val ALBUM_TOOLS_X = 122.dp          // 左侧竖排工具按钮 x=122..164（42 宽）
private val ALBUM_TOOL_SIDE = 42.dp
private val ALBUM_TOOLS_TOP = 75.5f         // 相对网格区顶部：首钮中心 y=224.5（=224.5-128-21）
private val ALBUM_TOOL_PITCH = listOf(114f, 109.5f, 110.5f) // 中心到中心的距离
private val ALBUM_BOTTOM_H = 112.dp         // 底部提示条 y=968..1080
private val ALBUM_CTRL_ICON_W = 87.dp       // 控制器图标 bbox (75,987)-(162,1052)
private val ALBUM_CTRL_ICON_H = 65.dp
private val ALBUM_HINTS_END = 79.dp         // 末条提示文字右缘 1821 = 1920-79-20
private val ALBUM_SEL_GROW = 10.dp          // 选中环外扩（外框 310×184）
private val ALBUM_SEL_RING = 6.dp           // 渐变环宽（环内缘与图之间留 4px 白间隙）
private val ALBUM_SHADOW = 3.dp             // 普通格软阴影（2~4px）

// 排序/筛选面板：白卡 x231..830（600 宽）、y386..616（231 高），
// 两行文字墨迹 y440..469 / 534..563（节距 94、字高 30≈34sp），单选圈 48（x731..778），左右各留 53/52。
private val ALBUM_SEL_W = 600.dp
// 8 行（2 排序 + 3 类型 + 3 存储）要在一屏内放下：行高收到 84，面板总高 712，y=170 起。
private val ALBUM_SEL_ROW = 84.dp
private val ALBUM_SEL_PAD = 20.dp
private val ALBUM_SEL_TEXT_X = 53.dp
private val ALBUM_SEL_RADIO = 48.dp
private val ALBUM_SEL_RADIO_END = 52.dp
private val ALBUM_SEL_RING_H = 96.dp
private val ALBUM_SEL_BLUE = Color(0xFF0A72FD)

private val RING_PINK = Color(0xFFFEC2BE)   // 左
private val RING_BLUE = Color(0xFF0A72FD)   // 上
private val RING_PURPLE = Color(0xFF8B7DFE) // 下

/** 左侧竖排工具图标：漏斗 / 排序 / 布局 / 更多。 */
private enum class AlbumTool { FILTER, SORT, LAYOUT, MORE }

private val ALBUM_TOOLS = listOf(AlbumTool.FILTER, AlbumTool.SORT, AlbumTool.LAYOUT, AlbumTool.MORE)

/**
 * 相册：直接读系统相册（MediaStore，图片 + 视频），新的在前，16:9 格子、选中加环、A 全屏查看。
 * 手柄 +（START）在前面那一项上弹出选项：分享 / 删除；B 或 BACK 关掉选项。
 * Y（或点页眉的排序/类型/存储文字）打开排序/筛选面板：2 排序 + 3 类型 + 3 存储，共 8 行。
 */
@Composable
fun AlbumScreen(
    shots: List<Gallery.Shot>,
    selected: Int,
    loading: Boolean,
    viewing: Int,
    menuOpen: Boolean,
    menuIndex: Int,
    sortNewest: Boolean,
    filter: Int,
    storage: Int = 0,
    selOpen: Boolean,
    selIndex: Int,
    /** true = 「选择头像」模式：只列图片，点图/A 先进大图预览，预览里再按 A 设为头像。 */
    pickAvatar: Boolean = false,
    onSelect: (Int) -> Unit,
    onOpen: () -> Unit,
    onConfirmAvatar: () -> Unit = {},
    onPlay: (Int) -> Unit,
    onMenu: () -> Unit,
    onMenuPick: (Int) -> Unit,
    onSelector: (Int) -> Unit,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
    onViewBack: () -> Unit = {},
    onStep: (Int) -> Unit = {},
    onMenuClose: () -> Unit = {},
) {
    val c = LocalDroidHand.current
    val gridState = rememberLazyGridState()

    // 按 1920 宽给出：横向坐标/尺寸乘 s（超宽屏如 2400×1080 时 s>1，与首页一致），纵向不缩放。
    val pageW = LocalPageWidth.current
    val s = pageW.value / 1920f
    // 页眉/底部横线 #A2A2A2；深色主题下用主题分隔线，避免亮线刺眼。
    val lineCol = if (c.dark) c.divider else Color(0xFFA2A2A2)

    LaunchedEffect(selected, shots.size, viewing) {
        if (viewing < 0 && shots.isNotEmpty()) {
            gridState.scrollToItem(selected.coerceIn(0, shots.lastIndex))
        }
    }

    if (viewing >= 0 && shots.isNotEmpty()) {
        // 过滤/删除后 viewing 可能越界：渲染、计数与回调都统一用它。
        val effective = viewing.coerceIn(0, shots.lastIndex)
        val shot = shots[effective]
        // 点画面切换提示显示；左右滑动切上一张/下一张（触屏）。
        var hintsVisible by remember(effective) { mutableStateOf(true) }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(effective, shots.size) {
                    detectTapGestures(onTap = { hintsVisible = !hintsVisible })
                }
                .pointerInput(effective, shots.size) {
                    var dragX = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onHorizontalDrag = { _, d -> dragX += d },
                        onDragEnd = {
                            if (shots.size > 1 && kotlin.math.abs(dragX) > 80f) {
                                onStep(if (dragX < 0) 1 else -1)
                            }
                            dragX = 0f
                        },
                    )
                }
        ) {
            MediaPreview(shot, Modifier.fillMaxSize().padding(top = 20.dp, bottom = 40.dp))
            // 顶部/底部渐变遮罩：浅色图片和白色提示文字不再糊在一起。
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(150.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)
                        )
                    )
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(190.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))
                        )
                    )
            )
            if (hintsVisible) {
            Row(
                Modifier.align(Alignment.TopStart).padding(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${effective + 1} / ${shots.size}",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 22.sp
                )
                Spacer(Modifier.width(20.dp))
                Text(
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(shot.taken)),
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 22.sp
                )
                if (shot.isVideo) {
                    Spacer(Modifier.width(20.dp))
                    Text(
                        "视频 " + clock(shot.durationMs),
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 22.sp
                    )
                }
            }
            Row(
                Modifier.align(Alignment.BottomEnd).padding(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pickAvatar) {
                    AlbumHint("A", "设为头像", onClick = onConfirmAvatar)
                } else if (shot.isVideo) {
                    AlbumHint(
                        "A", "播放",
                        onClick = { onPlay(effective) },
                    )
                }
                if (!pickAvatar) AlbumHint("+", "选项", onClick = onMenu)
                AlbumHint("B", if (pickAvatar) "重新选择" else "返回", onClick = onViewBack)
                if (!pickAvatar || shots.size > 1) {
                    AlbumHint("◀", "上一张", onClick = { onStep(-1) }, enabled = shots.size > 1)
                    AlbumHint("▶", "下一张", onClick = { onStep(1) }, enabled = shots.size > 1)
                }
            }
            }
        }
        if (menuOpen) AlbumActionSheet(shot, menuIndex, onMenuPick, onClose = onMenuClose)
        return
    }

    val sortLabel = if (sortNewest) "新到旧" else "旧到新"
    val filterLabel = when (filter) {
        1 -> "图片"
        2 -> "视频"
        else -> "全部"
    }
    val filterColor = if (filter == 0) c.text else ALBUM_SEL_BLUE
    val storageLabel = when (storage) {
        1 -> "内部存储"
        2 -> "外接存储"
        else -> "全部存储"
    }
    val storageColor = if (storage == 0) c.sub else ALBUM_SEL_BLUE

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        // 页眉：左侧 ALBUM 图标 + 「相册」（墨迹 (123,56)-(261,92)，37px≈40sp）；右上「新到旧 | 全部（14）」。
        Box(Modifier.fillMaxWidth().height(ALBUM_HEADER_H)) {
            Row(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = (123 - 8).dp * s, y = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Glyph(Glyph.ALBUM, c.text, 58.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (pickAvatar) "选择头像图片" else "相册",
                    color = c.text, fontSize = 40.sp, fontWeight = FontWeight.Medium
                )
            }
            Row(
                Modifier
                    .align(Alignment.CenterEnd)
                    .offset(y = 12.dp)
                    .padding(end = 127.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    sortLabel,
                    color = c.sub,
                    fontSize = 28.sp,
                    modifier = Modifier.pointerInput(sortNewest) {
                        detectTapGestures { onSelector(if (sortNewest) 0 else 1) }
                    }
                )
                Spacer(Modifier.width(19.dp))
                Box(Modifier.width(1.dp).height(36.dp).background(lineCol))
                Spacer(Modifier.width(17.dp))
                Text(
                    "$filterLabel（${shots.size}）",
                    color = filterColor,
                    fontSize = 28.sp,
                    modifier = Modifier.pointerInput(filter) {
                        detectTapGestures { onSelector(2 + filter) }
                    }
                )
                Spacer(Modifier.width(19.dp))
                Box(Modifier.width(1.dp).height(36.dp).background(lineCol))
                Spacer(Modifier.width(17.dp))
                Text(
                    storageLabel,
                    color = storageColor,
                    fontSize = 28.sp,
                    modifier = Modifier.pointerInput(storage) {
                        detectTapGestures { onSelector(5 + storage) }
                    }
                )
            }
        }
        // 页眉横线 y=127、x 72..1847、1px #A2A2A2
        Box(Modifier.fillMaxWidth().padding(horizontal = 72.dp).height(1.dp).background(lineCol))

        if (shots.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    if (loading) "正在读取系统相册…" else "相册里还没有内容",
                    color = c.sub,
                    fontSize = 26.sp
                )
            }
        } else {
            // 网格区 y128..968：左侧竖排工具列（x122..164）+ 5 列 290×164 网格（起点 255,192、列距 304、行距 178、间隙 14）
            Box(Modifier.fillMaxWidth().weight(1f)) {
                AlbumToolRail(Modifier.align(Alignment.TopStart), c.icon, s)
                LazyVerticalGrid(
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    columns = GridCells.Fixed(ALBUM_COLS),
                    contentPadding = PaddingValues(
                        start = ALBUM_COL_START * s,
                        top = ALBUM_GRID_TOP,
                        end = (pageW - ALBUM_GRID_RIGHT * s).coerceAtLeast(0.dp),
                        bottom = ALBUM_GRID_TOP
                    ),
                    horizontalArrangement = Arrangement.spacedBy(ALBUM_GAP * s),
                    verticalArrangement = Arrangement.spacedBy(ALBUM_GAP * s)
                ) {
                    items(shots.size) { i ->
                        AlbumCell(
                            shot = shots[i],
                            selected = i == selected,
                            s = s,
                            c = c,
                            onClick = { onSelect(i); onOpen() }
                        )
                    }
                }
            }
        }

        // 底部提示条 y968..1080：顶线 + 控制器图标 (75,987)-(162,1052) + 右侧提示（文字右缘 1821）
        AlbumBottomBar(c, lineCol, s, shots.isNotEmpty(), pickAvatar, onClose, onOpen, onMenu) {
            onSelector(if (sortNewest) 0 else 1)
        }
    }

        if (selOpen) {
            // 全屏遮罩吞掉触摸，点面板外留白不会穿透到底层网格（参考 AlbumActionSheet）。
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xB3000000))
                    .blockTouches()
            ) {
                AlbumSelector(
                    index = selIndex,
                    sortNewest = sortNewest,
                    filter = filter,
                    storage = storage,
                    onPick = onPick,
                    modifier = Modifier
                        .offset(x = 231.dp, y = 170.dp)
                )
            }
        }
    }

    if (menuOpen && shots.isNotEmpty()) {
        AlbumActionSheet(shots[selected.coerceIn(0, shots.lastIndex)], menuIndex, onMenuPick, onClose = onMenuClose)
    }
}

/**
 * 排序/筛选/存储选择面板：白卡 600 宽、内边距 20、行高 84、字 34sp、单选圈 48。
 * 8 行 = 2 排序（新到旧/旧到新）+ 3 类型（全部/图片/视频）+ 3 存储（全部/内部/外接）。
 * 光标所在行画渐变环（环高 96、左右各内缩 14），已生效项画蓝点；点行或 A 键应用，B 关闭。
 */
@Composable
private fun AlbumSelector(
    index: Int,
    sortNewest: Boolean,
    filter: Int,
    storage: Int,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = listOf("新到旧", "旧到新", "全部", "图片", "视频", "全部存储", "内部存储", "外接存储")
    val panelShape = RoundedCornerShape(26.dp)
    val panelH = ALBUM_SEL_PAD * 2 + ALBUM_SEL_ROW * labels.size
    Box(
        modifier
            .width(ALBUM_SEL_W)
            .height(panelH)
            .shadow(18.dp, panelShape)
            .clip(panelShape)
            .background(Color(0xFFF7F7F7))
    ) {
        Box(
            Modifier
                .offset(
                    x = 14.dp,
                    y = ALBUM_SEL_PAD + ALBUM_SEL_ROW * index -
                        (ALBUM_SEL_RING_H - ALBUM_SEL_ROW) / 2
                )
                .width(ALBUM_SEL_W - 28.dp)
                .height(ALBUM_SEL_RING_H)
                .border(
                    4.dp,
                    Brush.linearGradient(listOf(RING_PINK, RING_BLUE, RING_PURPLE)),
                    RoundedCornerShape(24.dp)
                )
        )
        Column(Modifier.padding(vertical = ALBUM_SEL_PAD)) {
            labels.forEachIndexed { i, label ->
                val checked = when (i) {
                    0 -> sortNewest
                    1 -> !sortNewest
                    2 -> filter == 0
                    3 -> filter == 1
                    4 -> filter == 2
                    5 -> storage == 0
                    6 -> storage == 1
                    else -> storage == 2
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(ALBUM_SEL_ROW)
                        .pointerInput(i) { detectTapGestures { onPick(i) } }
                        .padding(start = ALBUM_SEL_TEXT_X, end = ALBUM_SEL_RADIO_END),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        label,
                        color = if (i == index) ALBUM_SEL_BLUE else Color(0xFF1B1B1B),
                        fontSize = 34.sp
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .size(ALBUM_SEL_RADIO)
                            .clip(CircleShape)
                            .background(if (checked) ALBUM_SEL_BLUE else Color.Transparent)
                            .then(
                                if (checked) Modifier
                                else Modifier.border(2.dp, Color(0xFFB9B9B9), CircleShape)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (checked) {
                            Box(Modifier.size(15.dp).clip(CircleShape).background(Color.White))
                        }
                    }
                }
            }
        }
    }
}

/** 单元格：290×164、圆角 8；普通格 2~4px 软阴影，选中格外扩 10px 渐变环 + 4px 白间隙。 */
@Composable
private fun AlbumCell(
    shot: Gallery.Shot,
    selected: Boolean,
    s: Float,
    c: DroidHandColors,
    onClick: () -> Unit
) {
    val radius = (ALBUM_RADIUS.value * s).dp
    val shape = RoundedCornerShape(radius)
    Box(
        Modifier
            .fillMaxWidth()
            .height(ALBUM_CELL_H * s)
            .shadow(
                elevation = if (selected) 0.dp else (ALBUM_SHADOW.value * s).dp,
                shape = shape,
                clip = false
            )
    ) {
        if (selected) {
            // 环画在格子外 10px，靠 Lazy 布局只在 viewport 边缘裁剪、不逐格裁剪来露出
            Canvas(Modifier.matchParentSize()) {
                // Canvas 里的 size/Offset 都是 px；dp×s 必须经 toPx() 按当前密度换算（uiScale≠1 时不至于错位）。
                val g = (ALBUM_SEL_GROW * s).toPx()
                val ring = (ALBUM_SEL_RING * s).toPx()
                val outerR = radius.toPx() + g
                val w = size.width
                val h = size.height
                // 环内缘到图之间的白色间隙（4~5px）
                drawRoundRect(
                    color = c.surface,
                    topLeft = Offset(-g, -g),
                    size = Size(w + g * 2f, h + g * 2f),
                    cornerRadius = CornerRadius(outerR)
                )
                // 6~7px 渐变环：左粉、上蓝、下紫（sweep 从 3 点钟起绕：0.25=下、0.5=左、0.75=上）
                drawRoundRect(
                    brush = Brush.sweepGradient(
                        0f to RING_PURPLE,
                        0.25f to RING_PURPLE,
                        0.5f to RING_PINK,
                        0.75f to RING_BLUE,
                        1f to RING_PURPLE,
                        center = Offset(w / 2f, h / 2f)
                    ),
                    topLeft = Offset(-g + ring / 2f, -g + ring / 2f),
                    size = Size(w + g * 2f - ring, h + g * 2f - ring),
                    cornerRadius = CornerRadius(outerR - ring / 2f),
                    style = Stroke(width = ring)
                )
            }
        }
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .background(c.surface)
                .clickable { onClick() }
        ) {
            MediaThumb(shot)
            if (shot.isVideo) VideoBadge(shot.durationMs)
        }
    }
}

/** 左侧竖排 4 个工具按钮：x122..164，中心 y=224.5/338.5/448/558.5。 */
@Composable
private fun AlbumToolRail(modifier: Modifier, tint: Color, s: Float) {
    Box(modifier) {
        var y = ALBUM_TOOLS_TOP
        ALBUM_TOOLS.forEachIndexed { i, tool ->
            AlbumToolIcon(
                kind = tool,
                tint = tint,
                side = ALBUM_TOOL_SIDE,
                modifier = Modifier.offset(x = ALBUM_TOOLS_X * s, y = y.dp)
            )
            if (i < ALBUM_TOOL_PITCH.size) y += ALBUM_TOOL_PITCH[i]
        }
    }
}

/** 手绘工具图标（4 个工具按钮为装饰位，点击行为沿用 A/选项菜单）。 */
@Composable
private fun AlbumToolIcon(kind: AlbumTool, tint: Color, side: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(side)) {
        val s = size.minDimension
        val lw = s * 0.072f
        val stroke = Stroke(width = lw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            AlbumTool.FILTER -> {
                val p = Path().apply {
                    moveTo(s * 0.13f, s * 0.20f)
                    lineTo(s * 0.87f, s * 0.20f)
                    lineTo(s * 0.60f, s * 0.52f)
                    lineTo(s * 0.60f, s * 0.82f)
                    lineTo(s * 0.40f, s * 0.70f)
                    lineTo(s * 0.40f, s * 0.52f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            AlbumTool.SORT -> {
                drawLine(tint, Offset(s * 0.32f, s * 0.18f), Offset(s * 0.32f, s * 0.84f), lw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.32f, s * 0.18f), Offset(s * 0.20f, s * 0.32f), lw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.32f, s * 0.18f), Offset(s * 0.44f, s * 0.32f), lw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.68f, s * 0.82f), Offset(s * 0.68f, s * 0.16f), lw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.68f, s * 0.82f), Offset(s * 0.56f, s * 0.68f), lw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.68f, s * 0.82f), Offset(s * 0.80f, s * 0.68f), lw, StrokeCap.Round)
            }
            AlbumTool.LAYOUT -> for (row in 0..1) {
                for (col in 0..1) {
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(s * (0.14f + col * 0.40f), s * (0.14f + row * 0.40f)),
                        size = Size(s * 0.32f, s * 0.32f),
                        cornerRadius = CornerRadius(s * 0.05f),
                        style = Stroke(width = lw)
                    )
                }
            }
            AlbumTool.MORE -> for (k in 0..2) {
                drawCircle(tint, s * 0.05f, Offset(s * 0.50f, s * (0.24f + k * 0.26f)))
            }
        }
    }
}

/** 底部控制器图标（bbox (75,987)-(162,1052)，87×65）：简化手柄轮廓。 */
@Composable
private fun ControllerIcon(tint: Color, width: Dp, height: Dp) {
    Canvas(Modifier.size(width, height)) {
        val w = size.width
        val h = size.height
        val lw = h * 0.045f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.02f, h * 0.20f),
            size = Size(w * 0.96f, h * 0.60f),
            cornerRadius = CornerRadius(h * 0.24f),
            style = Stroke(width = lw)
        )
        drawCircle(tint, h * 0.07f, Offset(w * 0.20f, h * 0.42f))
        drawCircle(tint, h * 0.07f, Offset(w * 0.34f, h * 0.62f))
        drawCircle(tint, h * 0.07f, Offset(w * 0.66f, h * 0.62f))
        drawCircle(tint, h * 0.07f, Offset(w * 0.80f, h * 0.42f))
    }
}

/** 底部提示条：顶线 y=968、左控制器图标、右侧 B/A/Y/+ 提示（末条文字右缘 1821）。 */
@Composable
private fun AlbumBottomBar(
    c: DroidHandColors,
    lineCol: Color,
    s: Float,
    enabled: Boolean,
    pickAvatar: Boolean = false,
    onBack: () -> Unit,
    onView: () -> Unit,
    onMenu: () -> Unit,
    onSort: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().height(ALBUM_BOTTOM_H)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 72.dp).height(1.dp).background(lineCol))
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 75.dp * s, end = ALBUM_HINTS_END, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ControllerIcon(c.icon, ALBUM_CTRL_ICON_W, ALBUM_CTRL_ICON_H)
            Spacer(Modifier.weight(1f))
            KeyHint("B", if (pickAvatar) "取消" else "返回", gap = 20.dp, compact = true, onClick = onBack)
            KeyHint("A", if (pickAvatar) "预览" else "查看", gap = 20.dp, compact = true, onClick = onView, enabled = enabled)
            KeyHint("Y", "排序/筛选", gap = 20.dp, compact = true, onClick = onSort, enabled = enabled)
            KeyHint("+", "选项", gap = 20.dp, compact = true, onClick = onMenu, enabled = enabled && !pickAvatar)
        }
    }
}

/** 视频角标：右下角「▶ 时长」。 */
@Composable
private fun BoxScope.VideoBadge(durationMs: Long) {
    Text(
        "视频 " + clock(durationMs),
        color = Color.White,
        fontSize = 17.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(8.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xB3000000))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/** 图片直接交给 Coil；视频用系统缩略图（loadThumbnail），失败就显示一枚占位。 */
@Composable
private fun MediaThumb(shot: Gallery.Shot) {
    val ctx = LocalContext.current
    if (!shot.isVideo) {
        AsyncImage(
            model = shot.uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        return
    }
    val bmp by produceState<android.graphics.Bitmap?>(initialValue = null, shot.uri) {
        value = Gallery.videoThumb(ctx, shot)
    }
    val image = bmp
    if (image != null) {
        Image(
            bitmap = image.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("视频", color = Color.White.copy(alpha = 0.6f), fontSize = 20.sp)
        }
    }
}

/** 全屏查看：图片按 Fit 显示；视频显示缩略图 + 播放圆钮（提示按 A 播放）。 */
@Composable
private fun MediaPreview(shot: Gallery.Shot, modifier: Modifier) {
    val ctx = LocalContext.current
    if (!shot.isVideo) {
        AsyncImage(
            model = shot.uri,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
        return
    }
    val bmp by produceState<android.graphics.Bitmap?>(initialValue = null, shot.uri) {
        value = Gallery.videoThumb(ctx, shot)
    }
    val image = bmp
    Box(modifier, contentAlignment = Alignment.Center) {
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            Modifier
                .size(120.dp)
                .clip(CircleShape)
                .background(Color(0x99000000)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(44.dp)) {
                val h = size.height
                val w = size.width
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.12f)
                    lineTo(w * 0.88f, h * 0.50f)
                    lineTo(w * 0.22f, h * 0.88f)
                    close()
                }
                drawPath(p, Color.White)
            }
        }
    }
}

/**
 * 选项弹层：分享 / 删除 / 取消。
 * 文字与顺序由 [albumMenuItems] 决定，App.kt 用同一份定义决定按 A 执行什么。
 * A 确定、B 或 BACK 关闭（按键在 App.kt 里处理）。
 */
@Composable
fun AlbumActionSheet(
    shot: Gallery.Shot,
    index: Int,
    onPick: (Int) -> Unit,
    onClose: () -> Unit = {},
) {
    val c = LocalDroidHand.current
    val items = albumMenuItems(shot)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xB3000000))
            .blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(760.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(c.bg)
                .border(1.dp, c.divider, RoundedCornerShape(20.dp))
                .padding(vertical = 22.dp)
        ) {
            Text(
                shot.name.ifBlank { if (shot.isVideo) "视频" else "图片" },
                color = c.sub,
                fontSize = 20.sp,
                modifier = Modifier.padding(horizontal = 34.dp, vertical = 10.dp)
            )
            items.forEachIndexed { i, pair ->
                val on = i == index
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(78.dp)
                        .padding(horizontal = 18.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (on) c.surface else Color.Transparent)
                        .clickable { onPick(i) }
                        .padding(horizontal = 26.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        pair.first,
                        color = if (pair.second == "delete") c.accent else c.text,
                        fontSize = 28.sp,
                        fontWeight = if (on) FontWeight.Medium else FontWeight.Normal
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 34.dp)) {
                Spacer(Modifier.weight(1f))
                KeyHint("A", "确定", gap = 12.dp, onClick = { onPick(index.coerceIn(0, items.lastIndex)) })
                KeyHint("B", "取消", gap = 0.dp, onClick = onClose)
            }
        }
    }
}

/** 选项（顺序 = 光标顺序）：分享、删除、取消。 */
fun albumMenuItems(shot: Gallery.Shot?): List<Pair<String, String>> = buildList {
    add("分享" to "share")
    add("删除" to "delete")
    add("取消" to "cancel")
}

private fun clock(ms: Long): String {
    if (ms <= 0) return "--:--"
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun AlbumHint(
    button: String,
    text: String,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val dirs = padDirs(button)
    Row(
        modifier = Modifier
            .padding(start = 18.dp)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.35f))
                        .clickable(enabled = enabled, onClick = onClick)
                        .alpha(if (enabled) 1f else 0.35f)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                } else Modifier
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dirs != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                dirs.forEachIndexed { i, d ->
                    Glyph(padGlyph(d), Color.White, 26.dp)
                    if (i != dirs.lastIndex) Spacer(Modifier.width(2.dp))
                }
            }
        } else {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(button, color = Color.White, fontSize = 19.sp)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(text, color = Color.White.copy(alpha = 0.8f), fontSize = 22.sp)
    }
}
