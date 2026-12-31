package app.droidhand.launcher.ui

import android.Manifest
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.droidhand.launcher.data.Gallery
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ALBUM_RADIUS = 8.dp

/** 1920×1080 设计值（设计 px，闭区间，页面左侧全部乘横向缩放 s）。 */
private val ALBUM_HEADER_H = 127.dp          // 页眉横线 y=127
private val ALBUM_GRID_EXPANDED_START = 400.dp
private val ALBUM_GRID_EXPANDED_RIGHT = 1848.dp
private val ALBUM_COLLAPSED_GRID_W = 1506.dp
private val ALBUM_RAIL_TOP = 166.dp
private val ALBUM_RAIL_EXPANDED_W = 300.dp
private val ALBUM_RAIL_COLLAPSED_W = 88.dp
private val ALBUM_RAIL_ROW_H = 78.dp
private val ALBUM_RAIL_COLLAPSED_ROW_H = 60.dp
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
// 10 行（2 排序 + 3 类型 + 3 存储 + 每行数量 + 文件夹）要在一屏内放下：行高 76，面板总高 792。
private val ALBUM_SEL_ROW = 76.dp
private val ALBUM_SEL_PAD = 16.dp
private val ALBUM_FOLDER_ROW = 72.dp
private val ALBUM_SEL_TEXT_X = 53.dp
private val ALBUM_SEL_RADIO = 48.dp
private val ALBUM_SEL_RADIO_END = 52.dp
private val ALBUM_SEL_RING_H = 88.dp
/**
 * 相册：直接读系统相册（MediaStore，图片 + 视频），新的在前，16:9 格子、选中加环、A 全屏查看。
 * 左侧选项栏集中显示状态和操作（文件夹/类型/存储/排序/每行数量/多选/选项），
 * 可收起成窄图标栏；收起时网格按 1506 设计宽居中。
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
    /** 文件夹管理面板是否打开。 */
    folderOpen: Boolean = false,
    folderIndex: Int = 0,
    /** 左侧选项栏：是否收起 / 是否聚焦 / 当前聚焦行（0..6）。 */
    railCollapsed: Boolean = true,
    railFocused: Boolean = false,
    railIndex: Int = 0,
    /** true = 「选择头像」模式：只列图片，点图/A 先进大图预览，预览里再按 A 设为头像。 */
    pickAvatar: Boolean = false,
    /** 多选模式：−（SELECT/MENU）或页眉「多选」进入，A 勾选。 */
    selectMode: Boolean = false,
    selectedUris: Set<String> = emptySet(),
    /** 批量操作菜单（分享所选 / 删除所选 / 全选 / 取消）。 */
    menuBatch: Boolean = false,
    selectedCount: Int = 0,
    /** 每行显示列数（3-6，默认 5）。 */
    columns: Int = 5,
    /** 当前筛选/存储范围下的文件夹列表（含隐藏标记）。 */
    folders: List<AlbumFolder> = emptyList(),
    hiddenFolderCount: Int = 0,
    /** 相册媒体权限状态：0 未授权 / 1 仅部分照片 / 2 完整。 */
    permission: Int = Gallery.PERM_FULL,
    /** 内置视频播放状态。 */
    videoUri: android.net.Uri? = null,
    videoPrepared: Boolean = false,
    videoPlaying: Boolean = false,
    videoEnded: Boolean = false,
    videoControlsVisible: Boolean = true,
    videoPositionMs: Long = 0L,
    videoDurationMs: Long = 0L,
    videoAspect: Float = 16f / 9f,
    onSelect: (Int) -> Unit,
    onOpen: () -> Unit,
    onConfirmAvatar: () -> Unit = {},
    onMenu: () -> Unit,
    onMenuPick: (Int) -> Unit,
    onClose: () -> Unit,
    onEnterSelect: () -> Unit = {},
    onToggleSelect: (Int) -> Unit = {},
    onExitSelect: () -> Unit = {},
    onSelectAll: () -> Unit = {},
    onViewBack: () -> Unit = {},
    onStep: (Int) -> Unit = {},
    onMenuClose: () -> Unit = {},
    onLongSelect: (Int) -> Unit = {},
    onRailExpand: () -> Unit = {},
    onRailCollapse: () -> Unit = {},
    onRailExpandAt: (Int) -> Unit = {},
    onRailActivate: (Int) -> Unit = {},
    onRailCycle: (Int, Int) -> Unit = { _, _ -> },
    onToggleFolder: (AlbumFolder) -> Unit = {},
    onShowAllFolders: () -> Unit = {},
    onFolderBack: () -> Unit = {},
    onPermissionChanged: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onVideoStart: () -> Unit = {},
    onVideoToggle: () -> Unit = {},
    onVideoSeekBy: (Long) -> Unit = {},
    onVideoSeekTo: (Long) -> Unit = {},
    onVideoSurface: (Surface?) -> Unit = {},
    onVideoShowControls: () -> Unit = {},
    onVideoToggleControls: () -> Unit = {},
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScroll: (Int, Int) -> Unit = { _, _ -> },
) {
    val c = LocalDroidHand.current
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
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { onPermissionChanged() }
    fun requestPermission() {
        val perms: Array<String> = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        try {
            permissionLauncher.launch(perms)
        } catch (e: Exception) {
            onOpenAppSettings()
        }
    }

    // 按 1920 宽给出：横向坐标/尺寸乘 s（超宽屏如 2400×1080 时 s>1，与首页一致），纵向不缩放。
    val pageW = LocalPageWidth.current
    val s = pageW.value / 1920f
    // 页眉/底部横线 #A2A2A2；深色主题下用主题分隔线，避免亮线刺眼。
    val lineCol = c.dividerStrong
    // 选项栏收起：窄图标栏 + 相册网格按 1506 设计宽居中；展开：300 宽选项栏 + 网格占右侧。
    val railX = 72.dp * s
    val railW = (if (railCollapsed) ALBUM_RAIL_COLLAPSED_W else ALBUM_RAIL_EXPANDED_W) * s
    val gridStart = if (railCollapsed) {
        val centered = (pageW - ALBUM_COLLAPSED_GRID_W * s) / 2
        centered.coerceAtLeast(railX + railW + 20.dp * s)
    } else {
        ALBUM_GRID_EXPANDED_START * s
    }
    val gridEnd = if (railCollapsed) {
        gridStart
    } else {
        (pageW - ALBUM_GRID_EXPANDED_RIGHT * s).coerceAtLeast(72.dp * s)
    }

    LaunchedEffect(selected, shots.size, viewing) {
        if (viewing < 0 && shots.isNotEmpty()) {
            if (skipRestoreScroll) {
                skipRestoreScroll = false
                return@LaunchedEffect
            }
            gridState.scrollToItem(selected.coerceIn(0, shots.lastIndex))
        }
    }

    if (viewing >= 0 && shots.isNotEmpty()) {
        // 过滤/删除后 viewing 可能越界：渲染、计数与回调都统一用它。
        val effective = viewing.coerceIn(0, shots.lastIndex)
        val shot = shots[effective]
        // 点画面切换提示显示；左右滑动切上一张/下一张（触屏）。
        var hintsVisible by remember(effective) { mutableStateOf(true) }
        val activeVideo = shot.isVideo && videoUri == shot.uri
        val showUi = if (activeVideo) videoControlsVisible else hintsVisible
        Box(
            Modifier
                .fillMaxSize()
                .background(c.shade)
                .pointerInput(effective, shots.size, activeVideo) {
                    detectTapGestures(onTap = {
                        if (activeVideo) onVideoToggleControls() else hintsVisible = !hintsVisible
                    })
                }
                .pointerInput(effective, shots.size, activeVideo) {
                    if (activeVideo) return@pointerInput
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
            if (activeVideo) {
                if (videoPrepared) {
                    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val aspect = videoAspect.coerceIn(0.1f, 10f)
                        val fitW: Dp
                        val fitH: Dp
                        if (maxWidth / maxHeight > aspect) {
                            fitH = maxHeight
                            fitW = maxHeight * aspect
                        } else {
                            fitW = maxWidth
                            fitH = maxWidth / aspect
                        }
                        AlbumVideoSurface(Modifier.size(fitW, fitH), onSurface = onVideoSurface)
                    }
                    if (!videoPlaying) {
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(120.dp)
                                .clip(CircleShape)
                                .background(c.mediaScrim)
                                .pointerInput(videoEnded) {
                                    detectTapGestures { onVideoToggle() }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            VideoPlayIcon(replay = videoEnded, tint = c.mediaOn, side = 44.dp)
                        }
                    }
                } else {
                    MediaPreview(shot, Modifier.fillMaxSize().padding(top = 20.dp, bottom = 40.dp))
                    Box(Modifier.align(Alignment.Center), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            color = c.mediaOn,
                            strokeWidth = 4.dp,
                            modifier = Modifier.size(64.dp),
                        )
                    }
                }
            } else {
                MediaPreview(shot, Modifier.fillMaxSize().padding(top = 20.dp, bottom = 40.dp))
            }
            // 顶部/底部渐变遮罩：浅色图片和白色提示文字不再糊在一起。
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(150.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(c.shade.copy(alpha = 0.7f), Color.Transparent)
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
                            listOf(Color.Transparent, c.shade.copy(alpha = 0.8f))
                        )
                    )
            )
            if (showUi) {
                Row(
                    Modifier.align(Alignment.TopStart).padding(48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${effective + 1} / ${shots.size}",
                        color = c.mediaOn.copy(alpha = 0.85f),
                        fontSize = DType.bodySm
                    )
                    Spacer(Modifier.width(20.dp))
                    Text(
                        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(shot.taken)),
                        color = c.mediaOn.copy(alpha = 0.55f),
                        fontSize = DType.bodySm
                    )
                    if (shot.bucketName.isNotBlank()) {
                        Spacer(Modifier.width(20.dp))
                        Text(
                            "文件夹 · ${shot.bucketName}",
                            color = c.mediaOn.copy(alpha = 0.55f),
                            fontSize = DType.bodySm,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    if (shot.isVideo) {
                        Spacer(Modifier.width(20.dp))
                        Text(
                            "视频 " + clock(if (activeVideo && videoDurationMs > 0) videoDurationMs else shot.durationMs),
                            color = c.mediaOn.copy(alpha = 0.75f),
                            fontSize = DType.bodySm
                        )
                    }
                }
                if (activeVideo && videoPrepared) {
                    Row(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = 48.dp, end = 48.dp, bottom = 118.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(c.mediaScrim)
                                .clickable { onVideoToggle() },
                            contentAlignment = Alignment.Center,
                        ) {
                            VideoPlayIcon(
                                replay = videoEnded,
                                tint = c.mediaOn,
                                side = if (videoPlaying) 24.dp else 28.dp,
                                pause = videoPlaying,
                            )
                        }
                        Spacer(Modifier.width(18.dp))
                        Text(
                            "${clock(videoPositionMs)} / ${clock(videoDurationMs)}",
                            color = c.mediaOn,
                            fontSize = 20.sp,
                        )
                        Spacer(Modifier.width(18.dp))
                        VideoProgressBar(
                            positionMs = videoPositionMs,
                            durationMs = videoDurationMs,
                            onSeekTo = onVideoSeekTo,
                            modifier = Modifier.weight(1f),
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
                        if (!activeVideo) {
                            AlbumHint("A", "播放", onClick = onVideoStart)
                        } else {
                            AlbumHint(
                                "A",
                                if (videoEnded) "重播" else if (videoPlaying) "暂停" else "播放",
                                onClick = onVideoToggle,
                                enabled = videoPrepared,
                            )
                            AlbumHint("◀", "快退 5 秒", onClick = { onVideoSeekBy(-5_000L) }, enabled = videoPrepared)
                            AlbumHint("▶", "快进 5 秒", onClick = { onVideoSeekBy(5_000L) }, enabled = videoPrepared)
                        }
                    }
                    if (!pickAvatar) AlbumHint("+", "选项", onClick = onMenu)
                    AlbumHint("B", if (pickAvatar) "重新选择" else "返回", onClick = onViewBack)
                    if (!shot.isVideo || !activeVideo) {
                        if (!pickAvatar || shots.size > 1) {
                            AlbumHint("◀", "上一张", onClick = { onStep(-1) }, enabled = shots.size > 1)
                            AlbumHint("▶", "下一张", onClick = { onStep(1) }, enabled = shots.size > 1)
                        }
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
    val storageLabel = when (storage) {
        1 -> "内部存储"
        2 -> "外接存储"
        else -> "全部存储"
    }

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
                    color = c.text, fontSize = DType.display, fontWeight = FontWeight.Medium
                )
                if (!pickAvatar && permission == Gallery.PERM_PARTIAL) {
                    Spacer(Modifier.width(20.dp))
                    Text(
                        "仅部分照片 · 管理",
                        color = c.name,
                        fontSize = DType.bodySm,
                        modifier = Modifier.pointerInput(Unit) {
                            detectTapGestures { requestPermission() }
                        }
                    )
                }
                if (selectMode) {
                    Spacer(Modifier.width(20.dp))
                    Text("已选 ${selectedUris.size} 项", color = c.sub, fontSize = DType.bodySm)
                }
            }
        }
        // 页眉横线 y=127、x 72..1847、1px #A2A2A2
        Box(Modifier.fillMaxWidth().padding(horizontal = 72.dp).height(1.dp).background(lineCol))

        if (shots.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    DhEmptyState(
                        title = when {
                            loading -> "正在读取系统相册…"
                            permission == Gallery.PERM_NONE -> "没有相册读取权限"
                            permission == Gallery.PERM_PARTIAL -> "仅可访问部分照片，当前没有可显示的内容"
                            else -> "相册里还没有内容"
                        },
                        glyph = Glyph.ALBUM,
                    )
                    if (!loading && permission < Gallery.PERM_FULL) {
                        Spacer(Modifier.height(24.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DhButton(
                                label = if (permission == Gallery.PERM_PARTIAL) "管理可访问照片" else "授予相册权限",
                                onClick = { requestPermission() },
                                kind = DhButtonKind.Secondary,
                                fontSize = 26.sp,
                                horizontalPadding = 26.dp,
                                verticalPadding = 14.dp,
                            )
                            Spacer(Modifier.width(20.dp))
                            DhButton(
                                label = "打开系统设置",
                                onClick = { onOpenAppSettings() },
                                kind = DhButtonKind.Secondary,
                                fontSize = 26.sp,
                                horizontalPadding = 26.dp,
                                verticalPadding = 14.dp,
                            )
                        }
                    }
                }
            }
        } else {
            // 网格区 y128..968：左侧选项栏 + 动态列数 16:9 网格（间隙 14）
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyVerticalGrid(
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    columns = GridCells.Fixed(columns.coerceIn(3, 6)),
                    contentPadding = PaddingValues(
                        start = gridStart,
                        top = ALBUM_GRID_TOP,
                        end = gridEnd,
                        bottom = ALBUM_GRID_TOP
                    ),
                    horizontalArrangement = Arrangement.spacedBy(ALBUM_GAP * s),
                    verticalArrangement = Arrangement.spacedBy(ALBUM_GAP * s)
                ) {
                    items(shots.size) { i ->
                        AlbumCell(
                            shot = shots[i],
                            selected = i == selected && !railFocused && !folderOpen,
                            selectMode = selectMode,
                            checked = selectMode && shots[i].uri.toString() in selectedUris,
                            s = s,
                            c = c,
                            onClick = {
                                onSelect(i)
                                if (selectMode) onToggleSelect(i) else onOpen()
                            },
                            onLongClick = if (!selectMode && !pickAvatar) {
                                {
                                    onSelect(i)
                                    onLongSelect(i)
                                }
                            } else null,
                        )
                    }
                }
            }
        }

        // 底部提示条 y968..1080：顶线 + 控制器图标 (75,987)-(162,1052) + 右侧提示（文字右缘 1821）
        AlbumBottomBar(
            c = c,
            lineCol = lineCol,
            s = s,
            enabled = shots.isNotEmpty(),
            pickAvatar = pickAvatar,
            selectMode = selectMode,
            railFocused = railFocused,
            folderOpen = folderOpen,
            selectedCount = selectedUris.size,
            onBack = onClose,
            onView = onOpen,
            onMenu = onMenu,
            onEnterSelect = onEnterSelect,
            onToggleSelect = { shots.getOrNull(selected)?.let { onToggleSelect(selected) } },
            onExitSelect = onExitSelect,
            onSelectAll = onSelectAll,
            onRailExpand = onRailExpand,
            onRailCollapse = onRailCollapse,
            onRailActivate = { onRailActivate(railIndex) },
            onRailCycle = { onRailCycle(railIndex, 1) },
            onFolderBack = onFolderBack,
            onFolderToggle = {
                if (folderIndex <= 0) onShowAllFolders()
                else folders.getOrNull(folderIndex - 1)?.let(onToggleFolder)
            },
            onShowAllFolders = onShowAllFolders,
        )
    }

        // 左侧选项栏（收起时窄图标栏，展开时显示标签/当前值）
        if (!folderOpen) {
            AlbumSidebar(
                modifier = Modifier.align(Alignment.TopStart).offset(x = railX, y = ALBUM_RAIL_TOP),
                collapsed = railCollapsed,
                focused = railFocused,
                index = railIndex,
                width = railW,
                totalCount = shots.size,
                filter = filter,
                storage = storage,
                sortNewest = sortNewest,
                columns = columns.coerceIn(3, 6),
                folders = folders,
                hiddenFolderCount = hiddenFolderCount,
                selectMode = selectMode,
                selectedCount = selectedUris.size,
                pickAvatar = pickAvatar,
                onExpand = onRailExpand,
                onCollapse = onRailCollapse,
                onExpandAt = onRailExpandAt,
                onActivate = onRailActivate,
                onCycle = onRailCycle,
            )
        }

        if (folderOpen) {
            // 遮罩只盖到提示条上方，底部提示条保持可见并切换成文件夹操作提示。
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = ALBUM_BOTTOM_H)
                    .background(c.mediaScrim)
                    .blockTouches()
            ) {
                AlbumFolderPanel(
                    index = folderIndex,
                    folders = folders,
                    hiddenCount = hiddenFolderCount,
                    onToggle = onToggleFolder,
                    onShowAll = onShowAllFolders,
                    onBack = onFolderBack,
                    modifier = Modifier.offset(x = ALBUM_GRID_EXPANDED_START * s, y = ALBUM_RAIL_TOP)
                )
            }
        }
    }

    if (menuOpen && shots.isNotEmpty()) {
        AlbumActionSheet(
            shots[selected.coerceIn(0, shots.lastIndex)],
            menuIndex,
            onMenuPick,
            onClose = onMenuClose,
            batch = menuBatch,
            selectedCount = selectedCount,
        )
    }
}

/** 文件夹管理面板：第 0 行「全部显示」，其后每个文件夹一行（勾选显示/隐藏）。 */
@Composable
private fun AlbumFolderPanel(
    index: Int,
    folders: List<AlbumFolder>,
    hiddenCount: Int,
    onToggle: (AlbumFolder) -> Unit,
    onShowAll: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalDroidHand.current
    val angle = sweepAngle()
    val panelBg = c.surface
    val labelInk = c.text
    val subInk = c.sub
    val panelShape = RoundedCornerShape(DRadius.xl)
    val listState = rememberLazyListState()
    val totalRows = folders.size + 1
    val visibleRows = totalRows.coerceIn(1, 8)
    val headerH = 64.dp
    val panelH = headerH + ALBUM_SEL_PAD * 2 + ALBUM_FOLDER_ROW * visibleRows
    LaunchedEffect(index, folders.size) {
        if (totalRows > 0) listState.scrollToItem(index.coerceIn(0, totalRows - 1))
    }
    Column(
        modifier
            .width(820.dp)
            .height(panelH)
            .shadow(18.dp, panelShape)
            .clip(panelShape)
            .background(panelBg)
            .border(1.dp, c.divider, panelShape)
    ) {
        Row(
            Modifier.fillMaxWidth().height(headerH).padding(start = 34.dp, end = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("文件夹", color = labelInk, fontSize = DType.title, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(16.dp))
            Text(
                if (hiddenCount > 0) "已隐藏 $hiddenCount 个" else "全部显示中",
                color = subInk,
                fontSize = DType.bodySm
            )
            Spacer(Modifier.weight(1f))
            Text(
                "返回",
                color = c.name,
                fontSize = DType.body,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onBack() }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f)) {
            item(key = "__all__") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(ALBUM_FOLDER_ROW)
                        .padding(horizontal = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (index == 0) c.selectFill else Color.Transparent)
                        .dhSweepBorder(index == 0, angle, radius = 14.dp, stroke = 3.dp, inset = 1.dp)
                        .pointerInput(hiddenCount) { detectTapGestures { onShowAll() } }
                        .padding(horizontal = 26.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "全部显示",
                        color = if (index == 0) c.name else labelInk,
                        fontSize = DType.titleSm,
                        modifier = Modifier.weight(1f)
                    )
                    Text(if (hiddenCount > 0) "恢复隐藏的文件夹" else "已全部显示", color = subInk, fontSize = DType.bodySm)
                }
            }
            folders.forEachIndexed { i, folder ->
                item(key = folder.key) {
                    val rowIdx = i + 1
                    val selected = rowIdx == index
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(ALBUM_FOLDER_ROW)
                            .then(
                                if (selected) Modifier.padding(horizontal = 8.dp) else Modifier
                            )
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) c.selectFill else Color.Transparent)
                            .dhSweepBorder(selected, angle, radius = 14.dp, stroke = 3.dp, inset = 1.dp)
                            .pointerInput(folder.key, folder.hidden) { detectTapGestures { onToggle(folder) } }
                            .padding(horizontal = if (selected) 26.dp else 34.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(DRadius.s))
                                .background(if (!folder.hidden) c.name else Color.Transparent)
                                .border(2.dp, if (!folder.hidden) c.name else subInk, RoundedCornerShape(DRadius.s)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!folder.hidden) {
                                Text("✓", color = c.onAccent, fontSize = DType.bodySm, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    folder.name,
                                    color = if (folder.hidden) subInk else labelInk,
                                    fontSize = DType.titleSm,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                                if (folder.external) {
                                    Spacer(Modifier.width(10.dp))
                                    Text("外接", color = c.name, fontSize = DType.caption)
                                }
                            }
                            Text(
                                (folder.path.ifBlank { "根目录" }) + if (folder.hidden) " · 已隐藏" else "",
                                color = subInk,
                                fontSize = 20.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Text("${folder.count} 项", color = subInk, fontSize = DType.body)
                    }
                }
            }
        }
    }
}

/** 单元格：290×164、圆角 8；普通格 2~4px 软阴影，选中格外扩 10px 渐变环 + 4px 白间隙。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCell(
    shot: Gallery.Shot,
    selected: Boolean,
    selectMode: Boolean = false,
    checked: Boolean = false,
    s: Float,
    c: DroidHandColors,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val radius = (ALBUM_RADIUS.value * s).dp
    val shape = RoundedCornerShape(radius)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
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
                        colors = activeFocusSweep + activeFocusSweep.first(),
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
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        ) {
            MediaThumb(shot)
            if (shot.isVideo) VideoBadge(shot.durationMs)
        }
        if (selectMode) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (checked) c.name else c.mediaScrim)
                    .border(2.dp, c.mediaOn, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (checked) {
                    Text("✓", color = c.onAccent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** 左侧选项栏：收起时窄图标栏，展开时显示标签与当前值。 */
@Composable
private fun AlbumSidebar(
    modifier: Modifier,
    collapsed: Boolean,
    focused: Boolean,
    index: Int,
    width: Dp,
    totalCount: Int,
    filter: Int,
    storage: Int,
    sortNewest: Boolean,
    columns: Int,
    folders: List<AlbumFolder>,
    hiddenFolderCount: Int,
    selectMode: Boolean,
    selectedCount: Int,
    pickAvatar: Boolean,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onExpandAt: (Int) -> Unit,
    onActivate: (Int) -> Unit,
    onCycle: (Int, Int) -> Unit,
) {
    val c = LocalDroidHand.current
    val filterLabel = when (filter) { 1 -> "图片"; 2 -> "视频"; else -> "全部" }
    val storageLabel = when (storage) { 1 -> "内部存储"; 2 -> "外接存储"; else -> "全部存储" }
    val sortLabel = if (sortNewest) "新到旧" else "旧到新"
    val folderLabel = if (hiddenFolderCount > 0) "隐藏 $hiddenFolderCount 个" else "全部（${folders.size}）"
    val angle = sweepAngle()
    val labels = listOf("文件夹", "类型", "存储", "排序", "每行数量", "多选", "选项")
    val shape = RoundedCornerShape(DRadius.xl)
    if (collapsed) {
        Column(
            modifier
                .width(width)
                .clip(shape)
                .background(c.surface)
                .border(1.dp, c.divider, shape)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onExpand() },
                contentAlignment = Alignment.Center,
            ) {
                Text("›", color = c.sub, fontSize = 30.sp, fontWeight = FontWeight.Medium)
            }
            labels.forEachIndexed { i, _ ->
                val active = when (i) {
                    0 -> hiddenFolderCount > 0
                    1 -> filter != 0
                    2 -> storage != 0
                    3 -> !sortNewest
                    4 -> columns != 5
                    5 -> selectMode
                    else -> false
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(ALBUM_RAIL_COLLAPSED_ROW_H)
                        .clip(RoundedCornerShape(DRadius.l))
                        .clickable { onExpandAt(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    AlbumSidebarIcon(i, if (active) c.name else c.icon, 28.dp)
                    if (active) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 13.dp, end = 12.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(c.name)
                        )
                    }
                }
            }
        }
        return
    }
    Column(
        modifier
            .width(width)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.divider, shape)
            .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(54.dp).padding(start = 8.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("浏览", color = c.text, fontSize = DType.bodySm, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(10.dp))
            Text(filterLabel, color = c.sub, fontSize = DType.caption)
            Spacer(Modifier.weight(1f))
            Text("$totalCount 项", color = c.name, fontSize = 20.sp)
            Spacer(Modifier.width(10.dp))
            Text(
                "‹ 收起",
                color = c.sub,
                fontSize = DType.caption,
                modifier = Modifier
                    .clip(RoundedCornerShape(DRadius.s))
                    .clickable { onCollapse() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        labels.forEachIndexed { i, label ->
            if (i == 5) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                Spacer(Modifier.height(8.dp))
            }
            val rowFocused = focused && index == i
            val rowBg = if (rowFocused) c.selectFill else Color.Transparent
            val rowTint = if (rowFocused) c.name else c.text
            val valTint = if (rowFocused) c.name else c.sub
            val disabled = pickAvatar && i >= 5
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(ALBUM_RAIL_ROW_H)
                    .clip(RoundedCornerShape(DRadius.l))
                    .background(rowBg)
                    .dhSweepBorder(rowFocused, angle, radius = 16.dp, stroke = 3.dp, inset = 1.dp)
                    .pointerInput(i, filter, storage, sortNewest, columns, folders.size, hiddenFolderCount, selectMode, pickAvatar) {
                        detectTapGestures { if (!disabled) onActivate(i) }
                    }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlbumSidebarIcon(i, if (rowFocused) c.name else if (disabled) c.sub else c.icon, 28.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    if (i == 5 && selectMode) "完成" else label,
                    color = if (disabled) c.sub else rowTint,
                    fontSize = DType.body,
                )
                Spacer(Modifier.weight(1f))
                if (i in 1..4) {
                    Text(
                        "‹",
                        color = valTint,
                        fontSize = 20.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(DRadius.s))
                            .clickable { onCycle(i, -1) }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        when (i) {
                            1 -> filterLabel
                            2 -> storageLabel
                            3 -> sortLabel
                            else -> "$columns 列"
                        },
                        color = valTint,
                        fontSize = 20.sp,
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        "›",
                        color = valTint,
                        fontSize = 20.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(DRadius.s))
                            .clickable { onCycle(i, 1) }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                    )
                } else if (i == 0) {
                    Text(folderLabel, color = valTint, fontSize = 20.sp)
                    Spacer(Modifier.width(6.dp))
                    Text("›", color = valTint, fontSize = 20.sp)
                } else if (i == 5 && selectMode) {
                    Text("已选 $selectedCount 项", color = valTint, fontSize = 20.sp)
                }
            }
        }
    }
}

/** 选项栏图标：0 文件夹 / 1 图片 / 2 存储 / 3 排序 / 4 网格 / 5 多选 / 6 更多。 */
@Composable
private fun AlbumSidebarIcon(kind: Int, tint: Color, side: Dp) {
    Canvas(Modifier.size(side)) {
        val s = size.minDimension
        val lw = s * 0.08f
        val stroke = Stroke(width = lw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            0 -> {
                val p = Path().apply {
                    moveTo(s * 0.12f, s * 0.28f)
                    lineTo(s * 0.40f, s * 0.28f)
                    lineTo(s * 0.50f, s * 0.40f)
                    lineTo(s * 0.88f, s * 0.40f)
                    lineTo(s * 0.88f, s * 0.80f)
                    lineTo(s * 0.12f, s * 0.80f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            1 -> {
                drawRoundRect(tint, Offset(s * 0.12f, s * 0.16f), Size(s * 0.76f, s * 0.68f), CornerRadius(s * 0.14f), style = stroke)
                drawCircle(tint, s * 0.075f, Offset(s * 0.34f, s * 0.38f))
                val p = Path().apply {
                    moveTo(s * 0.18f, s * 0.74f)
                    lineTo(s * 0.40f, s * 0.54f)
                    lineTo(s * 0.56f, s * 0.66f)
                    lineTo(s * 0.68f, s * 0.56f)
                    lineTo(s * 0.84f, s * 0.72f)
                }
                drawPath(p, tint, style = stroke)
            }
            2 -> {
                drawRoundRect(tint, Offset(s * 0.16f, s * 0.16f), Size(s * 0.68f, s * 0.68f), CornerRadius(s * 0.14f), style = stroke)
                drawLine(tint, Offset(s * 0.38f, s * 0.16f), Offset(s * 0.38f, s * 0.84f), lw)
                drawLine(tint, Offset(s * 0.16f, s * 0.44f), Offset(s * 0.38f, s * 0.44f), lw)
            }
            3 -> {
                drawLine(tint, Offset(s * 0.32f, s * 0.20f), Offset(s * 0.32f, s * 0.80f), lw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.32f, s * 0.20f), Offset(s * 0.20f, s * 0.34f), lw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.32f, s * 0.20f), Offset(s * 0.44f, s * 0.34f), lw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.68f, s * 0.80f), Offset(s * 0.68f, s * 0.20f), lw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.68f, s * 0.80f), Offset(s * 0.56f, s * 0.66f), lw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.68f, s * 0.80f), Offset(s * 0.80f, s * 0.66f), lw, StrokeCap.Round)
            }
            4 -> for (row in 0..1) for (col in 0..1) {
                drawRoundRect(
                    tint,
                    Offset(s * (0.14f + col * 0.40f), s * (0.14f + row * 0.40f)),
                    Size(s * 0.32f, s * 0.32f),
                    CornerRadius(s * 0.06f),
                    style = stroke,
                )
            }
            5 -> {
                drawRoundRect(tint, Offset(s * 0.14f, s * 0.14f), Size(s * 0.72f, s * 0.72f), CornerRadius(s * 0.18f), style = stroke)
                val p = Path().apply {
                    moveTo(s * 0.30f, s * 0.52f)
                    lineTo(s * 0.44f, s * 0.66f)
                    lineTo(s * 0.72f, s * 0.36f)
                }
                drawPath(p, tint, style = stroke)
            }
            else -> for (k in 0..2) {
                drawCircle(tint, s * 0.075f, Offset(s * (0.22f + k * 0.28f), s * 0.50f))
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
    selectMode: Boolean = false,
    railFocused: Boolean = false,
    folderOpen: Boolean = false,
    selectedCount: Int = 0,
    onBack: () -> Unit,
    onView: () -> Unit,
    onMenu: () -> Unit,
    onEnterSelect: () -> Unit = {},
    onToggleSelect: () -> Unit = {},
    onExitSelect: () -> Unit = {},
    onSelectAll: () -> Unit = {},
    onRailExpand: () -> Unit = {},
    onRailCollapse: () -> Unit = {},
    onRailActivate: () -> Unit = {},
    onRailCycle: () -> Unit = {},
    onFolderBack: () -> Unit = {},
    onFolderToggle: () -> Unit = {},
    onShowAllFolders: () -> Unit = {},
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
            if (folderOpen) {
                KeyHint("B", "回选项栏", gap = 20.dp, compact = true, onClick = onFolderBack)
                KeyHint("A", "勾选 / 取消", gap = 20.dp, compact = true, onClick = onFolderToggle, enabled = enabled)
                KeyHint("▲▼", "选文件夹", gap = 20.dp, compact = true)
                KeyHint("X", "全部显示", gap = 20.dp, compact = true, onClick = onShowAllFolders)
            } else if (selectMode) {
                KeyHint("B", "完成", gap = 20.dp, compact = true, onClick = onExitSelect)
                KeyHint("−", "退出", gap = 20.dp, compact = true, onClick = onExitSelect)
                KeyHint("X", "全选", gap = 20.dp, compact = true, onClick = onSelectAll, enabled = enabled)
                KeyHint(
                    "+", "操作", gap = 20.dp, compact = true, onClick = onMenu,
                    enabled = enabled && selectedCount > 0,
                )
                KeyHint("A", "勾选", gap = 20.dp, compact = true, onClick = onToggleSelect, enabled = enabled)
            } else if (railFocused) {
                KeyHint("B", "收起", gap = 20.dp, compact = true, onClick = onRailCollapse)
                KeyHint("A", "切换 / 打开", gap = 20.dp, compact = true, onClick = onRailActivate)
                KeyHint("▲▼", "选行", gap = 20.dp, compact = true)
                KeyHint("◀▶", "调整", gap = 20.dp, compact = true, onClick = onRailCycle)
            } else {
                KeyHint("B", if (pickAvatar) "取消" else "返回", gap = 20.dp, compact = true, onClick = onBack)
                KeyHint("A", if (pickAvatar) "预览" else "查看", gap = 20.dp, compact = true, onClick = onView, enabled = enabled)
                KeyHint("Y", "选项栏", gap = 20.dp, compact = true, onClick = onRailExpand)
                if (!pickAvatar) {
                    KeyHint("−", "多选", gap = 20.dp, compact = true, onClick = onEnterSelect, enabled = enabled)
                }
                KeyHint("+", "选项", gap = 20.dp, compact = true, onClick = onMenu, enabled = enabled && !pickAvatar)
            }
        }
    }
}

/** 视频角标：右下角「▶ 时长」。 */
@Composable
private fun BoxScope.VideoBadge(durationMs: Long) {
    val c = LocalDroidHand.current
    Text(
        "视频 " + clock(durationMs),
        color = c.mediaOn,
        fontSize = 17.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(8.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(c.mediaScrim)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/** 内置视频画面：TextureView + Surface 交给 MediaPlayer。 */
@Composable
private fun AlbumVideoSurface(modifier: Modifier, onSurface: (Surface?) -> Unit) {
    val surfaceRef = remember { arrayOfNulls<Surface>(1) }
    DisposableEffect(Unit) {
        onDispose {
            onSurface(null)
            surfaceRef[0]?.let { runCatching { it.release() } }
            surfaceRef[0] = null
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
                        val s = Surface(st)
                        surfaceRef[0]?.let { runCatching { it.release() } }
                        surfaceRef[0] = s
                        onSurface(s)
                    }
                    override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, width: Int, height: Int) {}
                    override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                        onSurface(null)
                        surfaceRef[0]?.let { runCatching { it.release() } }
                        surfaceRef[0] = null
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
                }
            }
        },
    )
}

@Composable
private fun VideoPlayIcon(replay: Boolean, tint: Color, side: Dp, pause: Boolean = false) {
    Canvas(Modifier.size(side)) {
        val s = this.size.minDimension
        val lw = s * 0.14f
        when {
            pause -> {
                drawRoundRect(tint, Offset(s * 0.22f, s * 0.16f), Size(s * 0.20f, s * 0.68f), CornerRadius(s * 0.05f))
                drawRoundRect(tint, Offset(s * 0.58f, s * 0.16f), Size(s * 0.20f, s * 0.68f), CornerRadius(s * 0.05f))
            }
            replay -> {
                drawArc(tint, -55f, 285f, false, Offset(lw * 0.7f, lw * 0.7f), Size(s - lw * 1.4f, s - lw * 1.4f), style = Stroke(lw, cap = StrokeCap.Round))
                val p = Path().apply {
                    moveTo(s * 0.10f, s * 0.14f)
                    lineTo(s * 0.12f, s * 0.42f)
                    lineTo(s * 0.38f, s * 0.30f)
                    close()
                }
                drawPath(p, tint)
            }
            else -> {
                val p = Path().apply {
                    moveTo(s * 0.24f, s * 0.14f)
                    lineTo(s * 0.86f, s * 0.50f)
                    lineTo(s * 0.24f, s * 0.86f)
                    close()
                }
                drawPath(p, tint)
            }
        }
    }
}

@Composable
private fun VideoProgressBar(
    positionMs: Long,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val frac = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    fun seekAt(x: Float, width: Int) {
        if (durationMs > 0L && width > 0) {
            onSeekTo((x.coerceIn(0f, width.toFloat()) / width * durationMs).toLong())
        }
    }
    val on = LocalDroidHand.current.mediaOn
    Box(
        modifier
            .height(40.dp)
            .pointerInput(durationMs) {
                detectTapGestures { off -> seekAt(off.x, size.width) }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { off -> seekAt(off.x, size.width) },
                    onHorizontalDrag = { change, _ -> seekAt(change.position.x, size.width) },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxWidth().height(24.dp)) {
            val cy = size.height / 2f
            val trackH = 8.dp.toPx()
            drawRoundRect(
                color = on.copy(alpha = 0.28f),
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(trackH / 2f),
            )
            val fw = size.width * frac
            if (fw > 0f) {
                drawRoundRect(
                    color = on,
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(fw, trackH),
                    cornerRadius = CornerRadius(trackH / 2f),
                )
            }
            val r = 10.dp.toPx()
            drawCircle(on, r, Offset(fw.coerceIn(r, (size.width - r).coerceAtLeast(r)), cy))
        }
    }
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
            Text("视频", color = LocalDroidHand.current.mediaOn.copy(alpha = 0.6f), fontSize = 20.sp)
        }
    }
}

/** 全屏查看：图片按 Fit 显示；视频显示缩略图 + 播放圆钮（提示按 A 播放）。 */
@Composable
private fun MediaPreview(shot: Gallery.Shot, modifier: Modifier) {
    val ctx = LocalContext.current
    val c = LocalDroidHand.current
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
                .background(c.mediaScrim),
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
                drawPath(p, c.mediaOn)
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
    onClose: (() -> Unit)? = null,
    batch: Boolean = false,
    selectedCount: Int = 0,
) {
    val c = LocalDroidHand.current
    val angle = sweepAngle()
    val items = albumMenuItems(if (batch) null else shot, batch)
    val sel = index.coerceIn(0, items.lastIndex.coerceAtLeast(0))
    DialogShell(
        width = DWidth.dialog,
        contentPadding = PaddingValues(vertical = 22.dp),
    ) {
        Text(
            if (batch) "已选 $selectedCount 项" else shot.name.ifBlank { if (shot.isVideo) "视频" else "图片" },
            color = c.sub,
            fontSize = 20.sp,
            modifier = Modifier.padding(horizontal = 34.dp, vertical = 10.dp)
        )
        items.forEachIndexed { i, pair ->
            val delete = pair.second == "delete" || pair.second == "delete_many"
            val rowShape = RoundedCornerShape(DRadius.m)
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .height(78.dp)
                    .clip(rowShape)
                    .background(if (i == sel) c.selectFill else Color.Transparent)
                    .dhSweepBorder(i == sel, angle, radius = DRadius.m, stroke = 3.dp, inset = 1.dp)
                    .clickable { onPick(i) }
                    .padding(horizontal = 26.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    pair.first,
                    color = if (delete) c.danger else if (i == sel) c.name else c.text,
                    fontSize = DType.titleSm,
                    fontWeight = if (i == sel) FontWeight.Medium else FontWeight.Normal
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        HintRow(
            hints = listOf(
                HintAction("▲▼", "选择"),
                HintAction("A", "确定", onClick = { onPick(sel) }),
                HintAction("B", "取消", onClick = onClose),
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 34.dp),
            gap = 26.dp,
        )
    }
}

/** 选项（顺序 = 光标顺序）：单项分享 / 删除 / 取消；批量分享所选 / 删除所选 / 全选 / 取消。 */
fun albumMenuItems(shot: Gallery.Shot?, batch: Boolean = false): List<Pair<String, String>> = buildList {
    if (batch) {
        add("分享所选" to "share_many")
        add("删除所选" to "delete_many")
        add("全选 / 取消全选" to "select_all")
        add("取消" to "cancel")
    } else {
        add("分享" to "share")
        if (shot?.isVideo == true) add("用系统播放器打开" to "play_external")
        add("删除" to "delete")
        add("取消" to "cancel")
    }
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
    val c = LocalDroidHand.current
    val dirs = padDirs(button)
    Row(
        modifier = Modifier
            .padding(start = 18.dp)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(DRadius.s))
                        .background(c.mediaScrim)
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
                    Glyph(padGlyph(d), c.mediaOn, 26.dp)
                    if (i != dirs.lastIndex) Spacer(Modifier.width(2.dp))
                }
            }
        } else {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .border(2.dp, c.mediaOn.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(button, color = c.mediaOn, fontSize = 19.sp)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(text, color = c.mediaOn.copy(alpha = 0.8f), fontSize = DType.bodySm)
    }
}
