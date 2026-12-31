package app.droidhand.launcher.ui

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import app.droidhand.launcher.R
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.Wallpaper
import coil.compose.AsyncImage
import java.io.File
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.QuickSys
import app.droidhand.launcher.data.Settings

enum class Zone { AVATAR, TILES, BAR }

/**
 * One tile of the home row. Usually a scanned game; an Android app the user added with
 * 加入主页的应用接在游戏卡片之后。
 */
sealed class HomeTile {
    abstract val label: String
    abstract val key: String

    data class Game(val e: GameEntry) : HomeTile() {
        override val label: String get() = e.name
        override val key: String get() = e.key
    }

    data class App(val a: AppInfo) : HomeTile() {
        override val label: String get() = a.label
        override val key: String get() = a.key
    }

    /** 一台 Moonlight 主机 = 一块「串流设备磁贴」。 */
    data class Stream(val host: MoonlightList.Host) : HomeTile() {
        override val label: String get() = host.label
        override val key: String get() = host.key
    }
}

/**
 * The round buttons of the bottom bar, in the reference's order. The three placeholder slots
 * (更新与 DLC / 联机 / 投屏) were removed so the bar only shows what actually works.
 * 「启动器更新」只做启动器 APK 自检（检查更新/静默安装），不检查游戏本体/更新包/DLC。
 */
// 底栏 7 键：默认跟随主题 Token（未选中墨灰 / 选中主题蓝 / 电源 danger），不再使用固定七彩。
val HOME_BAR: List<BarItem> = listOf(
    BarItem(Glyph.CHAT, "全部游戏"),
    BarItem(Glyph.STORE, "商店"),
    BarItem(Glyph.BAG, "启动器更新"),
    BarItem(Glyph.ALBUM, "相册"),
    BarItem(Glyph.CONTROLLER, "手柄"),
    BarItem(Glyph.SUN, "设置"),
    BarItem(Glyph.POWER, "电源", danger = true),
)

@Composable
fun HomeScreen(
    tiles: List<HomeTile>,
    selected: Int,
    zone: Zone,
    barIndex: Int,
    settings: Settings,
    clock: String,
    battery: Int,
    charging: Boolean,
    /** 设备是否带电池；false（无电池的盒子/电视等）时不画电池图标与百分比。 */
    batteryPresent: Boolean = true,
    loading: Boolean,
    allFiles: Boolean,
    /** true = 新动效（滑动/放大/环淡入/按压缩放）；false = 改动前的瞬跳不放大。 */
    fx: Boolean = true,
    /** P4-1「正在游玩」：记录里那张卡的 key、存活判定结果，以及头像用的用户信息。 */
    runningKey: String? = null,
    runningAlive: Boolean = false,
    runningAvatar: String? = null,
    runningUserName: String = "",
    onSelect: (Int) -> Unit,
    onLaunch: (HomeTile) -> Unit,
    onAvatar: () -> Unit,
    onGrant: () -> Unit,
    onBar: (Int) -> Unit,
    /** 右下角提示的点按回调：与手柄 + / X / A 的行为一致。 */
    onSoftwareInfo: () -> Unit = {},
    onCloseSoftware: () -> Unit = {},
    onStart: () -> Unit = {},
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScroll: (Int, Int) -> Unit = { _, _ -> },
) {
    val c = LocalDroidHand.current
    // 顶栏蓝牙状态：系统开关变化即刷新（BLUETOOTH_CONNECT 的运行时申请在 MainActivity 启动时做）
    val ctx = LocalContext.current
    var btOn by remember { mutableStateOf(QuickSys.isBluetoothOn(ctx)) }
    var wifiOn by remember { mutableStateOf(QuickSys.isWifiOn(ctx)) }
    DisposableEffect(ctx) {
        val recv = object : BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                btOn = QuickSys.isBluetoothOn(ctx)
                wifiOn = QuickSys.isWifiOn(ctx)
            }
        }
        ContextCompat.registerReceiver(
            ctx, recv,
            IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            },
            ContextCompat.RECEIVER_EXPORTED
        )
        // 兜底：部分 ROM 不投递 WIFI_STATE_CHANGED 给已注册接收者，5 秒补读一次
        val tick = android.os.Handler(android.os.Looper.getMainLooper())
        val poll = object : Runnable {
            override fun run() {
                btOn = QuickSys.isBluetoothOn(ctx)
                wifiOn = QuickSys.isWifiOn(ctx)
                tick.postDelayed(this, 5000)
            }
        }
        tick.postDelayed(poll, 5000)
        onDispose {
            tick.removeCallbacksAndMessages(null)
            runCatching { ctx.unregisterReceiver(recv) }
        }
    }
    // 左右边距随屏幕宽度等比放大：16:9 时 = 1，超宽屏时 > 1（内容铺满而不是居中留黑边）
    val pageW = LocalPageWidth.current
    val wRatio = pageW / 1920.dp
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialScrollIndex.coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = initialScrollOffset.coerceAtLeast(0),
    )
    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (i, o) -> onScroll(i, o) }
    }
    val focused = tiles.getOrNull(selected)
    val focusedKey = when (val f = focused) {
        is HomeTile.Game -> f.e.key
        is HomeTile.App -> f.a.key
        is HomeTile.Stream -> f.host.key
        else -> null
    }
    val focusedStream = (focused as? HomeTile.Stream)?.host

    // 焦点移动时整行平滑滑过去（原来 scrollToItem 是一下跳到位的）。第一次进入不滑，
    // 直接落在选中项上，免得从第 0 张飞过来。
    var firstScroll by remember { mutableStateOf(true) }
    // 返回主页时沿用上次滚动位置：首帧不重新滚动（选中卡原本就在视区里）。
    var skipRestoreScroll by remember {
        mutableStateOf(initialScrollIndex > 0 || initialScrollOffset > 0)
    }
    LaunchedEffect(selected, tiles.size, zone, fx) {
        if (tiles.isNotEmpty()) {
            if (skipRestoreScroll) {
                skipRestoreScroll = false
                firstScroll = false
                return@LaunchedEffect
            }
            val target = selected.coerceIn(0, tiles.lastIndex)
            // 经典模式不做平滑滚动，直接落位（改动前就是这样）。
            if (firstScroll || !fx) {
                listState.scrollToItem(target)
                firstScroll = false
            } else {
                // 用和卡片缩放完全相同的时长/缓动滚过去：两者同时收尾，动作是一整段。
                // 目标卡的位移从当前 layoutInfo 现算，布局宽度不会在动画中变化，所以不会漂。
                val info = listState.layoutInfo
                val item = info.visibleItemsInfo.firstOrNull { it.index == target }
                if (item != null) {
                    // item.offset 是相对内容起点（已扣掉 contentPadding）的，直接滚这么多就正好落到行首
                    val delta = item.offset.toFloat()
                    if (kotlin.math.abs(delta) > 0.5f) {
                        listState.animateScrollBy(
                            delta,
                            tween(D.tileAnimMs, easing = FastOutSlowInEasing)
                        )
                    }
                } else {
                    listState.animateScrollToItem(target)
                }
            }
        } else {
            firstScroll = true
        }
    }

    // The reference screenshot is 1280x720 and this design space is 1920x1080: exactly 1.5x, so
    // every position below is a coordinate read off that screenshot, multiplied by 1.5.
    Box(Modifier.fillMaxSize()) {
        // 主题壁纸（主页）：浅色/深色槽位、填充/模糊/亮度/裁切、蒙版颜色/均匀/渐变、纯黑显示、轮播与视差。
        val wallBase = Wallpaper.forTheme(settings, c.dark)
        val wall = if (settings.wallpaperCarousel) {
            val intervalMs = when (settings.wallpaperCarouselInterval) { 0 -> 15 * 60_000L; 1 -> 3_600_000L; else -> 86_400_000L }
            val slotIdx = ((System.currentTimeMillis() / intervalMs) % 4).toInt()
            val ids = listOf("night", "dusk", "aurora", "sunset")
            if (settings.wallpaperCarouselSource == 0) {
                Wallpaper.builtin(ids[slotIdx])?.let { b -> Wallpaper.Choice(Wallpaper.KIND_BUILTIN, b.id) }
            } else {
                val customs = listOfNotNull(
                    wallBase.takeIf { it.kind == Wallpaper.KIND_CUSTOM && it.path != null },
                    settings.wallpaperLightPath?.takeIf { settings.wallpaperLightKind == Wallpaper.KIND_CUSTOM }
                        ?.let { Wallpaper.Choice(Wallpaper.KIND_CUSTOM, null, it) },
                    settings.wallpaperDarkPath?.takeIf { settings.wallpaperDarkKind == Wallpaper.KIND_CUSTOM }
                        ?.let { Wallpaper.Choice(Wallpaper.KIND_CUSTOM, null, it) },
                )
                if (customs.isNotEmpty()) customs[slotIdx % customs.size] else null
            }
        } else null
        val wallFinal = wall ?: wallBase
        if (wallFinal.kind != Wallpaper.KIND_NONE && (!c.pureBlack || settings.pureBlackWallpaper)) {
            val wpMod = Modifier.matchParentSize()
                .then(if (settings.wallpaperBlur > 0) Modifier.blur(settings.wallpaperBlur.dp) else Modifier)
            val fit = if (settings.wallpaperFit == 1) ContentScale.Fit else ContentScale.Crop
            val align = BiasAlignment(
                (settings.wallpaperCropX.coerceIn(0, 100) / 50f) - 1f,
                (settings.wallpaperCropY.coerceIn(0, 100) / 50f) - 1f,
            )
            when (wallFinal.kind) {
                Wallpaper.KIND_BUILTIN -> Wallpaper.builtin(wallFinal.id)?.let { w ->
                    Image(
                        painter = painterResource(w.res),
                        contentDescription = null,
                        contentScale = fit,
                        alignment = align,
                        modifier = wpMod,
                    )
                }
                Wallpaper.KIND_CUSTOM -> wallFinal.path?.let { path ->
                    val f = File(path)
                    if (f.isFile) {
                        AsyncImage(
                            model = f,
                            contentDescription = null,
                            contentScale = fit,
                            alignment = align,
                            modifier = wpMod,
                        )
                    }
                }
            }
            if (settings.wallpaperParallax) {
                // 视差：按横向滚动轻微偏移（叠一层半透明修正，避免边缘露底）
                val shift = (listState.firstVisibleItemScrollOffset / 1000f) * settings.wallpaperParallaxStrength * 6f
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(c.shade.copy(alpha = (0.04f * settings.wallpaperParallaxStrength).coerceAtMost(0.25f)), Color.Transparent))).graphicsLayer { translationX = -shift })
            }
            if (settings.wallpaperBright < 100) {
                Box(Modifier.matchParentSize().background(c.shade.copy(alpha = ((100 - settings.wallpaperBright) / 100f) * 0.55f)))
            } else if (settings.wallpaperBright > 100) {
                Box(Modifier.matchParentSize().background(c.mediaOn.copy(alpha = ((settings.wallpaperBright - 100) / 20f).coerceIn(0f, 1f) * 0.18f)))
            }
            if (c.dark) {
                val base = settings.wallpaperMaskDark.coerceIn(0, 100) / 100f
                val mcol = if (settings.wallpaperMaskDarkColor == 0) c.shade else Color(settings.wallpaperMaskDarkColor)
                if (settings.wallpaperMaskDarkUniform) {
                    Box(Modifier.matchParentSize().background(mcol.copy(alpha = base)))
                } else {
                    val g = settings.wallpaperMaskGradient.coerceIn(0, 100) / 100f
                    val topA = (base * (1f + 0.55f * g)).coerceIn(0f, 0.95f)
                    val midA = (base * (1f - 0.35f * g)).coerceIn(0f, 0.8f)
                    val botA = (base * (1f + 0.25f * g)).coerceIn(0f, 0.95f)
                    Box(
                        Modifier.matchParentSize().background(
                            Brush.verticalGradient(
                                0f to mcol.copy(alpha = topA),
                                0.28f to mcol.copy(alpha = midA),
                                0.68f to mcol.copy(alpha = midA),
                                1f to mcol.copy(alpha = botA),
                            )
                        )
                    )
                }
            } else {
                val mcol = if (settings.wallpaperMaskLightColor == 0 || settings.wallpaperMaskLightColor == -1) c.mediaOn else Color(settings.wallpaperMaskLightColor)
                Box(Modifier.matchParentSize().background(mcol.copy(alpha = settings.wallpaperMaskLight.coerceIn(0, 100) / 100f)))
            }
        }
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 88.dp, end = 74.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val clockText = when (settings.statusTimeFormat) {
                1 -> {
                    val hm = clock.split(":")
                    val h = hm.getOrNull(0)?.toIntOrNull() ?: 0
                    val m = hm.getOrNull(1) ?: "00"
                    val ampm = if (h >= 12) "PM" else "AM"
                    val h12 = if (h % 12 == 0) 12 else h % 12
                    "%02d:%s %s".format(h12, m, ampm)
                }
                2 -> {
                    val sec = ((System.currentTimeMillis() / 1000) % 60).toInt()
                    "%s:%02d".format(clock, sec)
                }
                else -> clock
            }
            var shownAny = false
            if (settings.statusClock) {
                Text(clockText, color = c.text, fontSize = 30.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp)
                shownAny = true
            }
            if (settings.statusBt && btOn) {
                if (shownAny) Spacer(Modifier.width(14.dp))
                Glyph(Glyph.BLUETOOTH, c.text, 29.dp, strokeWidth = 3.dp)
                shownAny = true
            }
            if (settings.statusWifi && wifiOn) {
                if (shownAny) Spacer(Modifier.width(14.dp))
                Glyph(Glyph.WIFI, c.text, 54.dp, strokeWidth = 3.2.dp)
                shownAny = true
            }
            if (settings.statusBattery && batteryPresent) {
                if (shownAny) Spacer(Modifier.width(14.dp))
                BatteryGlyph(battery, c.text, 58.dp, strokeWidth = 3.6.dp)
                shownAny = true
                if (settings.statusPct) {
                    Spacer(Modifier.width(4.dp))
                    Text("$battery%", color = c.text, fontSize = DType.body, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp)
                }
                if (charging) {
                    Spacer(Modifier.width(6.dp))
                    ChargeBoltGlyph(chargeGreen(c.bg), 26.dp)
                }
            } else if (settings.statusPct && batteryPresent) {
                if (shownAny) Spacer(Modifier.width(14.dp))
                Text("$battery%", color = c.text, fontSize = DType.body, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp)
            }
        }

        // 左上角个人资料头像（直径 90、左起 74、顶部 68）。
        run {
            // 外层 96 = 头像 90 + 当前用户外圈描边 3dp 的余地；描边画在外层，不占布局宽度
            Box(
                Modifier.align(Alignment.TopStart).padding(start = 74.dp, top = 68.dp).size(D.avatar + 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(D.avatar)
                        .clip(CircleShape)
                        .background(c.surface)
                        .clickable { onAvatar() },
                    contentAlignment = Alignment.Center
                ) {
                    AvatarImage(
                        avatar = settings.avatar,
                        name = settings.nickname,
                        modifier = Modifier.size(D.avatar).clip(CircleShape),
                        letterColor = c.text,
                    )
                }
                Box(
                    Modifier
                        .size(D.avatar + 6.dp)
                        .border(
                            if (zone == Zone.AVATAR) 5.dp else 3.dp,
                            if (zone == Zone.AVATAR) c.name else c.text.copy(alpha = 0.8f),
                            CircleShape
                        )
                )
            }
        }

        // The name itself must sit exactly over the middle of the focused cover. The plate is one
        // cover wide at the row's start (scrollToItem pins the selection there). Decorations are
        // pinned to the plate's edges / outside it, so changing a name or adding a badge can
        // never shift the text away from the centre.
        // 标题墨迹 y 240–265（中心 252.5）：50dp 高的板放在 y=228，中心 253 对齐；右侧徽标顶部 y=234。
        val plateY = 228.dp
        val badgeY = 234.dp
        Box(
            Modifier.offset(x = D.rowInset * wRatio, y = plateY).width(D.tile).height(50.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                when {
                    loading -> "正在扫描游戏…"
                    focused != null -> focused.label
                    else -> "还没有找到游戏"
                },
                color = c.name,
                fontSize = 34.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 46.dp)
            )
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .size(34.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(c.name),
                contentAlignment = Alignment.Center
            ) {
                // 软件卡片上的向下箭头
                Box(
                    Modifier
                        .size(17.dp)
                        .drawBehind {
                            val w = size.width
                            val h = size.height
                            val p = Path().apply {
                                moveTo(w * 0.12f, h * 0.34f)
                                lineTo(w * 0.5f, h * 0.70f)
                                lineTo(w * 0.88f, h * 0.34f)
                                close()
                            }
                            drawPath(p, c.onAccent)
                        }
                )
            }
        }
        // Version / host badges live to the right of the plate, never inside the centred text.
        // Only a game has a host and a version; an added Android app just shows its name.
        if (focused is HomeTile.Game) {
            Row(
                Modifier.offset(x = D.rowInset * wRatio + D.tile + 16.dp, y = badgeY),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(DRadius.s))
                        .background(c.surface)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(settings.hostOf(focused.e).short, color = c.sub, fontSize = 19.sp)
                }

            }
        } else if (focused is HomeTile.Stream) {
            Row(
                Modifier.offset(x = D.rowInset * wRatio + D.tile + 16.dp, y = badgeY),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(DRadius.s))
                        .background(c.surface)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text("Moonlight 串流", color = c.sub, fontSize = 19.sp)
                }
            }
        }

        if (tiles.isEmpty()) {
            Column(Modifier.offset(x = D.rowInset * wRatio, y = D.rowTop)) {
                Text(
                    if (loading) "扫描中…" else "还没有找到游戏",
                    color = c.text,
                    fontSize = DType.title,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "把游戏放进共享目录 DroidHand（如 DroidHand/Peanuts，也可自建子目录），会自动显示",
                    color = c.sub,
                    fontSize = DType.body
                )
            }
        } else {
            LazyRow(
                state = listState,
                modifier = Modifier.offset(y = D.rowTop).height(D.tileSlot),
                // A long tail lets even the last game scroll all the way to the row's start,
                // which is where the name plate is: otherwise the last few covers drift right
                // and the name stops lining up with them.
                contentPadding = PaddingValues(
                    start = D.rowInset * wRatio,
                    end = (pageW - D.rowInset - D.tile - D.tileGap * 4) // 保持最后一张卡右侧也有等宽留白
                ),
                // 间距固定用 spacedBy；选中卡两侧的"放宽"改成绘制期位移（下面的 shift），
                // 因为 Modifier.offset 不改布局宽度。原来用 padding 放宽会让 item 宽度跟着变，
                // LazyRow 的目标位置一路漂移，动画收尾时会突然补一下——那就是"卡一下"。
                horizontalArrangement = Arrangement.spacedBy(if (fx) D.tileGapNormal else D.tileGapClassic),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(tiles.size) { i ->
                    val sel = i == selected && zone == Zone.TILES
                    // 选中卡两侧各让出 (tileGapSelected - tileGapNormal)dp：整侧统一外移，
                    // 于是只放宽"朝向选中卡"的那一侧，外侧不会凭空多出一道没人用的缝。
                    val widen = when {
                        !fx -> 0.dp
                        zone == Zone.TILES && selected >= 0 -> D.tileGapSelected - D.tileGapNormal
                        else -> 0.dp
                    }
                    val shiftTarget = when {
                        widen <= 0.dp || i == selected -> 0.dp
                        i < selected -> -widen
                        else -> widen
                    }
                    val shift by animateDpAsState(
                        shiftTarget,
                        tween(if (fx) D.tileAnimMs else 0, easing = FastOutSlowInEasing),
                        label = "tileShift"
                    )
                    Box(Modifier.offset(x = shift)) {
                        when (val tile = tiles[i]) {
                            is HomeTile.Game -> GameTile(
                                entry = tile.e,
                                cover = settings.covers[tile.e.key] ?: tile.e.iconPath,
                                selected = sel,
                                onClick = { onSelect(i); onLaunch(tile) },
                                fx = fx,
                                running = runningAlive && runningKey == tile.e.key,
                                runningAvatar = runningAvatar,
                                runningUserName = runningUserName,
                                ringStyle = settings.tileRingStyle,
                                ringWidth = settings.tileRingWidth.dp,
                                runningBadgeStyle = settings.runningBadgeStyle,
                                radius = settings.tileRadius.dp,
                            )
                            is HomeTile.App -> HomeAppTile(
                                app = tile.a,
                                cover = settings.covers[tile.a.key],
                                selected = sel,
                                onClick = { onSelect(i); onLaunch(tile) },
                                fx = fx,
                                running = runningAlive && runningKey == tile.a.key,
                                runningAvatar = runningAvatar,
                                runningUserName = runningUserName,
                                ringStyle = settings.tileRingStyle,
                                ringWidth = settings.tileRingWidth.dp,
                                runningBadgeStyle = settings.runningBadgeStyle,
                                radius = settings.tileRadius.dp,
                            )
                            is HomeTile.Stream -> HomeStreamTile(
                                host = tile.host,
                                selected = sel,
                                onClick = { onSelect(i); onLaunch(tile) },
                                fx = fx,
                                ringStyle = settings.tileRingStyle,
                                ringWidth = settings.tileRingWidth.dp,
                                radius = settings.tileRadius.dp,
                            )
                        }
                    }
                }
            }
        }

        if (!allFiles) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 330.dp)
                    .clip(RoundedCornerShape(DRadius.m))
                    .background(c.surface)
                    .clickable { onGrant() }
                    .padding(horizontal = 22.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("需要「所有文件访问」权限才能扫描和启动游戏", color = c.text, fontSize = 20.sp)
                Spacer(Modifier.width(16.dp))
                Text("点这里授予 ›", color = c.title, fontSize = 20.sp)
            }
        }

        // dock 与底部提示行都要贴着屏幕底边：其他页面（设置/游戏库等）的 HintBar 就是贴底的，
        // 这里以前多抬了 96dp，导致主页这一行比其他页高出一截。去掉后两者处在同一条线上。
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            BottomBar(HOME_BAR, if (zone == Zone.BAR) barIndex else -1, onBar, settings = settings)
            // 选中按钮的名字画在圆钮下方（绝对定位），这里留出它的位置，避免被 HintBar 盖住
            // dock 放大 1.1 倍后，名字那一行也高了，留白同步放大
            // 药丸底 909 → 提示条顶 998：89dp 空隙
            Spacer(Modifier.height(89.dp))
            HintBar(
                compact = false,
                settings = settings,
                // 焦点在 Dock 时按 A 其实是进入所选项而不是「开始游戏」，所以提示随焦点切换。
                hints = when (zone) {
                    Zone.BAR -> listOf(
                        HintAction("◀▶", "选择"),
                        HintAction("A", "确定"),
                        HintAction("▲", "返回卡片"),
                    )
                    Zone.AVATAR -> listOf(
                        HintAction("A", "个人资料", onClick = onAvatar),
                        HintAction("▼", "返回卡片"),
                    )
                    else -> listOf(
                        HintAction(
                            "+",
                            if (focusedStream != null) "主机管理" else "软件信息",
                            onClick = onSoftwareInfo,
                            enabled = tiles.isNotEmpty(),
                        ),
                        HintAction("X", "关闭软件", onClick = onCloseSoftware),
                        HintAction(
                            "A",
                            when {
                                focusedStream != null -> when {
                                    focusedStream.waking -> "取消唤醒"
                                    focusedStream.online -> "进入串流"
                                    else -> "唤醒主机"
                                }
                                runningAlive && runningKey != null && focusedKey == runningKey -> "继续游戏"
                                else -> "开始游戏"
                            },
                            onClick = onStart,
                            enabled = tiles.isNotEmpty(),
                        ),
                    )
                }
            )
        }
    }
}

/** 一台 Moonlight 主机的「串流设备磁贴」：在线 / 离线 / 唤醒中三态。 */
@Composable
private fun HomeStreamTile(
    host: MoonlightList.Host,
    selected: Boolean,
    onClick: () -> Unit,
    fx: Boolean = true,
    ringStyle: Int = 0,
    ringWidth: Dp = 4.dp,
    radius: Dp = D.tileRadius,
) {
    val c = LocalDroidHand.current
    val slot = D.tile
    val box = (slot + D.tileRingGrow * 2) * D.tileFocusMax
    val focus by animateFloatAsState(
        if (selected) 1f else 0f,
        tween(if (fx) D.tileAnimMs else 0, easing = FastOutSlowInEasing),
        label = "streamTileFocus"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (fx && pressed) 0.96f else 1f, tween(if (fx) 90 else 0), label = "streamTilePress")
    val ringAlpha by animateFloatAsState(
        if (selected) 1f else 0f,
        tween(if (fx) 140 else 0),
        label = "streamTileRing"
    )
    val scale = if (fx) (1f + (D.tileFocusMax - 1f) * focus) * press else 1f
    val dayAlpha by animateFloatAsState(
        if (host.online) 1f else 0f,
        tween(if (fx) 500 else 0),
        label = "streamDayNight"
    )
    var now by remember(host.waking, host.wakeDeadline) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(host.waking, host.wakeDeadline) {
        while (host.waking) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val statusText = when {
        host.waking -> {
            val left = ((host.wakeDeadline - now).coerceAtLeast(0L) / 1000L).toInt()
            "正在唤醒 %02d:%02d".format(left / 60, left % 60)
        }
        host.online -> "在线" + (host.rttMs?.let { " · ${it} ms" } ?: "")
        else -> "离线 · 按 A 唤醒"
    }
    val dotColor = when {
        host.waking -> c.warning
        host.online -> c.success
        else -> c.sub
    }
    val pillTextColor = when {
        host.waking -> c.warning
        host.online -> c.success
        else -> c.sub
    }
    Box(Modifier.size(slot), contentAlignment = Alignment.Center) {
        Box(Modifier.requiredSize(box), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(slot)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(slot)
                        .clip(RoundedCornerShape(radius))
                        .clickable(interactionSource = interaction, indication = null) { onClick() },
                ) {
                    // 夜晚（离线）打底，在线时白天封面淡入：同一构图，在线=白天，离线=夜晚。
                    Image(
                        painter = painterResource(R.drawable.stream_cover_treehouse_night),
                        contentDescription = host.label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (dayAlpha > 0f) {
                        Image(
                            painter = painterResource(R.drawable.stream_cover_treehouse_day),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().alpha(dayAlpha)
                        )
                    }
                    // 底部压暗，保证封面标题与状态小胶囊在任何画面上可读。
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.56f to Color.Transparent,
                                    1f to c.shade.copy(alpha = 0.63f),
                                )
                            )
                    )
                    Column(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 24.dp, end = 170.dp, bottom = 22.dp)
                    ) {
                        Text(
                            host.label,
                            color = c.mediaOn,
                            fontSize = DType.title,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (host.online) host.connectionKind ?: "ONLINE" else "TREEHOUSE",
                            color = c.mediaOn.copy(alpha = 0.82f),
                            fontSize = DType.micro,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.4.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    Row(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 18.dp, bottom = 18.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (host.waking) c.warning.copy(alpha = 0.30f) else c.mediaScrim)
                            .border(1.dp, c.mediaOn.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                        Text(statusText, color = pillTextColor, fontSize = DType.hint, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    if (host.waking && host.wakeDeadline > 0L) {
                        val leftMs = (host.wakeDeadline - now).coerceIn(0L, 90_000L)
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(6.dp)
                                .background(c.mediaScrim)
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth((1f - leftMs / 90_000f).coerceIn(0.02f, 1f))
                                    .height(6.dp)
                                    .background(c.warning)
                            )
                        }
                    }
                }
                FocusRing(slot = slot, box = box, radius = radius, alpha = ringAlpha, style = ringStyle, width = ringWidth)
            }
        }
    }
}

/**
 * An Android app the user added to the home row, drawn in the same slot as a game cover so the
 * row's rhythm and the travelling ring stay identical.
 */
@Composable
private fun HomeAppTile(
    app: AppInfo,
    cover: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
    fx: Boolean = true,
    ringStyle: Int = 0,
    ringWidth: Dp = 4.dp,
    runningBadgeStyle: Int = 0,
    radius: Dp = D.tileRadius,
    running: Boolean = false,
    runningAvatar: String? = null,
    runningUserName: String = "",
) {
    val c = LocalDroidHand.current
    val slot = D.tile
    val box = (slot + D.tileRingGrow * 2) * D.tileFocusMax
    // 应用图标解码较重：按 icon 实例缓存，避免每次重组都 toBitmap。
    val icon = remember(app.icon) {
        try {
            app.icon?.toBitmap(192, 192)?.asImageBitmap()
        } catch (e: Exception) {
            null
        }
    }
    // 和 GameTile 同一套：占位不变、放大上限刚好装进预留盒，邻居不移动也不被覆盖。
    // 经典模式：时长 0 = 立即到位、不放大、不压按（就是改动前的样子）。
    val focus by animateFloatAsState(
        if (selected) 1f else 0f,
        tween(if (fx) D.tileAnimMs else 0, easing = FastOutSlowInEasing),
        label = "appTileFocus"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (fx && pressed) 0.96f else 1f, tween(if (fx) 90 else 0), label = "appTilePress")
    // 环比缩放更快出现（120ms）：切卡时框先到位，不用等卡片放大完。
    val ringAlpha by animateFloatAsState(
        if (selected) 1f else 0f,
        tween(if (fx) 140 else 0),
        label = "appTileRing"
    )
    val scale = if (fx) (1f + (D.tileFocusMax - 1f) * focus) * press else 1f
    Box(Modifier.size(slot), contentAlignment = Alignment.Center) {
        Box(Modifier.requiredSize(box), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(slot)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(slot)
                        .clip(RoundedCornerShape(radius))
                        .background(c.pill)
                        .clickable(interactionSource = interaction, indication = null) { onClick() },
                    contentAlignment = Alignment.Center
                ) {
                    // 用户换的封面文件失效时（路径在但文件没了）也回退到 Steam 海报。
                    val coverFile = cover?.let { java.io.File(it) }?.takeIf { it.isFile }
                    // Steam 游戏的主页卡也用竖版海报铺满，和库页面一致
                    val steamArt = app.artPath?.let { java.io.File(it) }?.takeIf { it.isFile }
                    if (coverFile == null && steamArt != null) {
                        coil.compose.AsyncImage(
                            model = steamArt,
                            contentDescription = app.label,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.size(slot)
                        )
                    } else if (coverFile != null) {
                        coil.compose.AsyncImage(
                            model = coverFile,
                            contentDescription = app.label,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.size(slot)
                        )
                    } else if (icon != null) {
                        Image(icon, contentDescription = app.label, modifier = Modifier.size(240.dp))
                    } else {
                        Text(
                            app.label.take(1).uppercase(),
                            color = c.icon,
                            fontSize = 96.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                    // 串流游戏「正在游玩」徽标与本地游戏同一套。
                    if (running) {
                        if (selected) {
                            RunningBadge(
                                avatar = runningAvatar,
                                name = runningUserName,
                                modifier = Modifier.align(Alignment.BottomEnd),
                                style = runningBadgeStyle,
                            )
                        } else {
                            RunningMiniBadge(modifier = Modifier.align(Alignment.BottomEnd), style = runningBadgeStyle)
                        }
                    }
                }
                // 焦点环画在卡片外侧（收细贴边），随卡片一起缩放。
                // 选中卡两侧的间距已经放大到 60dp，环再外扩也不会碰到邻居。
                FocusRing(slot = slot, box = box, radius = radius, alpha = ringAlpha, style = ringStyle, width = ringWidth)
            }
        }
    }
}
