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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.ui.geometry.Offset as GeoOffset
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import app.droidhand.launcher.R
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.GameEntry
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
val HOME_BAR: List<BarItem> = listOf(
    BarItem(Glyph.CHAT, "全部游戏", tint = Color(0xFF3FA96B)),
    BarItem(Glyph.BAG, "启动器更新", tint = Color(0xFFE2544C)),
    BarItem(Glyph.ALBUM, "相册", tint = Color(0xFF3468E6)),
    BarItem(Glyph.CONTROLLER, "手柄", tint = Color(0xFFE8873C)),
    BarItem(Glyph.SUN, "设置", tint = Color(0xFF35B0AE)),
    BarItem(Glyph.POWER, "电源", tint = Color(0xFF8B6CE6)),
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
    onSwitchUser: () -> Unit = {},
    onGrant: () -> Unit,
    onBar: (Int) -> Unit,
    /** 右下角提示的点按回调：与手柄 + / X / A 的行为一致。 */
    onSoftwareInfo: () -> Unit = {},
    onCloseSoftware: () -> Unit = {},
    onStart: () -> Unit = {},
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
            ContextCompat.RECEIVER_NOT_EXPORTED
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
    val listState = rememberLazyListState()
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
    LaunchedEffect(selected, tiles.size, zone, fx) {
        if (tiles.isNotEmpty()) {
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
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 88.dp, end = 74.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 顶栏：时间→蓝牙→WiFi→电池→百分比（墨迹中心 y≈114、右缘 x≈1846）。
            // 排版/字号/线宽按定稿：时钟 30sp Medium、图标墨迹≈28px（线宽 3.0–3.6px）、间距 14dp、百分比距 4dp。
            Text(
                clock, color = c.text, fontSize = 30.sp,
                fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp
            )
            // 关掉的开关整项隐藏、不留空位：每个图标前置 14dp，这样两个都关掉时时间和电池之间也只留 14dp。
            Spacer(Modifier.width(14.dp))
            if (btOn) Glyph(Glyph.BLUETOOTH, c.text, 29.dp, strokeWidth = 3.dp)
            if (btOn && wifiOn) Spacer(Modifier.width(14.dp))
            if (wifiOn) Glyph(Glyph.WIFI, c.text, 54.dp, strokeWidth = 3.2.dp)
            // 无电池设备（EXTRA_PRESENT=false）整组隐藏，避免显示假的 0%。
            if (batteryPresent) {
                Spacer(Modifier.width(14.dp))
                // 电池 58dp（线宽 3.6px）；电量数字单列在图标右侧
                BatteryGlyph(battery, c.text, 58.dp, strokeWidth = 3.6.dp)
                Spacer(Modifier.width(4.dp))
                // 电池外框内高只有 ~12dp，数字塞不进去；放在图标右侧，24sp 与时钟同色
                Text(
                    "$battery%", color = c.text, fontSize = 24.sp,
                    fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp
                )
                // 充电标识：数字右侧的绿色闪电，电池本体保持普通填充不变绿（无电池设备整组隐藏）
                if (charging) {
                    Spacer(Modifier.width(6.dp))
                    ChargeBoltGlyph(chargeGreen(c.bg), 26.dp)
                }
            }
        }

        // 左上角用户头像（直径 90、左起 74、顶部 68）。单用户模式（v1.0.219 起）：
        // 只画当前用户那一枚——之前是把 settings.users 整个列表铺出来，用「＋」建过的
        // 第二个人就会在主页并排显示。
        settings.users.getOrNull(settings.current)?.let { u ->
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
                        avatar = u.avatar,
                        name = u.name,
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
        // 新动效下选中卡要放大 8%，卡片上边缘比原来高约 15px，标题就贴得太近了：
        // 这一档把标题（和右侧徽标）整体上提 12dp，把间距补回来。经典模式保持原位。
        // 标题墨迹 y 240–265（中心 252.5）：50dp 高的板中心对齐即可，新旧动效同位置。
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
                    .background(Color(0xFF2FA3D8)),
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
                            drawPath(p, Color.White)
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
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.surface)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(settings.hostOf(focused.e).short, color = c.sub, fontSize = 19.sp)
                }
                val v = focused.e.version
                if (v != null) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.surface)
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("v$v", color = c.sub, fontSize = 19.sp)
                    }
                }
            }
        } else if (focused is HomeTile.Stream) {
            Row(
                Modifier.offset(x = D.rowInset * wRatio + D.tile + 16.dp, y = badgeY),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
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
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "把游戏放进共享目录 DroidHand 下对应宿主的子目录（如 DroidHand/Peanuts），会自动显示",
                    color = c.sub,
                    fontSize = 24.sp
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
                            )
                            is HomeTile.Stream -> HomeStreamTile(
                                host = tile.host,
                                selected = sel,
                                onClick = { onSelect(i); onLaunch(tile) },
                                fx = fx,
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
                    .clip(RoundedCornerShape(12.dp))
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

        // 选中卡正下方是「Y 切换用户」（蓝圆 Y + 蓝字，整组居中在选中卡下方；中心 y≈728）。
        // 主界面不放「最近游玩」条；最近游玩只用于全部软件排序与游玩统计。
        Box(
            Modifier.offset(x = D.rowInset * wRatio, y = 700.dp).width(D.tile).height(56.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSwitchUser() }
                    .padding(4.dp),
            ) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(c.name),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Y", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Text("切换用户", color = c.name, fontSize = 32.sp, fontWeight = FontWeight.Normal)
            }
        }

        // dock 与底部提示行都要贴着屏幕底边：其他页面（设置/游戏库等）的 HintBar 就是贴底的，
        // 这里以前多抬了 96dp，导致主页这一行比其他页高出一截。去掉后两者处在同一条线上。
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            BottomBar(HOME_BAR, if (zone == Zone.BAR) barIndex else -1, onBar)
            // 选中按钮的名字画在圆钮下方（绝对定位），这里留出它的位置，避免被 HintBar 盖住
            // dock 放大 1.1 倍后，名字那一行也高了，留白同步放大
            // 药丸底 909 → 提示条顶 998：89dp 空隙
            Spacer(Modifier.height(89.dp))
            HintBar(
                compact = false,
                // 焦点在 Dock 时按 A 其实是进入所选项而不是「开始游戏」，所以提示随焦点切换。
                hints = when (zone) {
                    Zone.BAR -> listOf(
                        HintAction("◀▶", "选择"),
                        HintAction("A", "确定"),
                        HintAction("▲", "返回卡片"),
                    )
                    Zone.AVATAR -> listOf(
                        HintAction("A", "用户", onClick = onAvatar),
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
        host.waking -> Color(0xFFF59E0B)
        host.online -> Color(0xFF2DBE60)
        else -> Color(0xFF9CA3AF)
    }
    val pillTextColor = when {
        host.waking -> Color(0xFFFFE7B8)
        host.online -> Color(0xFFE7FFEF)
        else -> Color(0xFFE8ECFF)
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
                        .clip(RoundedCornerShape(D.tileRadius))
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
                                    1f to Color(0xA0000000),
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
                            color = Color.White,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (host.online) host.connectionKind ?: "ONLINE" else "TREEHOUSE",
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 13.sp,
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
                            .background(if (host.waking) Color(0xB03A2A10) else Color(0x9A050910))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                        Text(statusText, color = pillTextColor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    if (host.waking && host.wakeDeadline > 0L) {
                        val leftMs = (host.wakeDeadline - now).coerceIn(0L, 90_000L)
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(6.dp)
                                .background(Color(0x55000000))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth((1f - leftMs / 90_000f).coerceIn(0.02f, 1f))
                                    .height(6.dp)
                                    .background(Color(0xFFF59E0B))
                            )
                        }
                    }
                }
                FocusRing(slot = slot, box = box, radius = D.tileRadius, alpha = ringAlpha)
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
    running: Boolean = false,
    runningAvatar: String? = null,
    runningUserName: String = "",
) {
    val c = LocalDroidHand.current
    val slot = D.tile
    val box = (slot + D.tileRingGrow * 2) * D.tileFocusMax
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
                        .clip(RoundedCornerShape(D.tileRadius))
                        .background(c.pill)
                        .clickable(interactionSource = interaction, indication = null) { onClick() },
                    contentAlignment = Alignment.Center
                ) {
                    val icon = try {
                        app.icon?.toBitmap(192, 192)?.asImageBitmap()
                    } catch (e: Exception) {
                        null
                    }
                    val coverFile = cover?.let { java.io.File(it) }
                    // Steam 游戏的主页卡也用竖版海报铺满，和库页面一致
                    val steamArt = app.artPath?.let { java.io.File(it) }?.takeIf { it.isFile }
                    if (coverFile == null && steamArt != null) {
                        coil.compose.AsyncImage(
                            model = steamArt,
                            contentDescription = app.label,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.size(slot)
                        )
                    } else if (coverFile != null && coverFile.isFile) {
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
                                modifier = Modifier.align(Alignment.BottomEnd)
                            )
                        } else {
                            RunningMiniBadge(modifier = Modifier.align(Alignment.BottomEnd))
                        }
                    }
                }
                // 焦点环画在卡片外侧（收细贴边），随卡片一起缩放。
                // 选中卡两侧的间距已经放大到 60dp，环再外扩也不会碰到邻居。
                FocusRing(slot = slot, box = box, radius = D.tileRadius, alpha = ringAlpha)
            }
        }
    }
}
