package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.Host as LocalHost
import app.droidhand.launcher.data.MoonlightDiscovery
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.StreamState
import kotlinx.coroutines.delay
import java.io.File

data class MoonlightAction(
    val id: String,
    val label: String,
    val value: String? = null,
    val enabled: Boolean = true,
)

private val MlGreen = Color(0xFF2DBE60)
private val MlAmber = Color(0xFFD97706)
private val MlRed = Color(0xFFD9534F)

@Composable
private fun Tag(text: String, color: Color, bg: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = color, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun BackHeader(title: String, subtitle: String, onBack: () -> Unit) {
    val c = LocalDroidHand.current
    // 页眉基准 127dp；放大字体时标题/副标题变高，按字号倍率长高避免挤到下方内容。
    val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val headerH = 127.dp * fs.coerceAtLeast(1f)
    Box(Modifier.fillMaxWidth().height(headerH)) {
        Box(
            Modifier
                .padding(start = 70.dp, top = 52.dp)
                .size(78.dp)
                .clip(CircleShape)
                .background(c.surface)
                .clickable { onBack() },
            contentAlignment = Alignment.Center,
        ) {
            Text("‹", color = c.text, fontSize = 44.sp, fontWeight = FontWeight.Light)
        }
        Column(Modifier.padding(start = 190.dp, top = 48.dp)) {
            Text(title, color = c.text, fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = c.sub, fontSize = 21.sp)
        }
    }
}

@Composable
private fun HintBar(left: String, hints: List<Pair<String, String>>) {
    val c = LocalDroidHand.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(88.dp)
            .padding(horizontal = 80.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(left, color = c.sub, fontSize = 20.sp, modifier = Modifier.weight(1f), maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((k, label) in hints) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(c.surface)
                            .border(1.5.dp, c.divider, RoundedCornerShape(9.dp))
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(k, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(label, color = c.sub, fontSize = 20.sp, maxLines = 1)
                }
            }
        }
    }
}

/**
 * 设置 → Moonlight 主机：主机列表（左）、当前主机状态/唤醒/同步与显示（右）。
 * 主页保持纯磁贴，不出现这里的任何状态浮层。
 */
@Composable
fun MoonlightHostsScreen(
    hosts: List<MoonlightList.Host>,
    selectedHost: Int,
    focus: Int,
    actionIndex: Int,
    actions: List<MoonlightAction>,
    installed: Boolean,
    loadError: String?,
    onSelectHost: (Int) -> Unit,
    onAction: (String) -> Unit,
    onBack: () -> Unit,
) {
    val c = LocalDroidHand.current
    val blue = c.name
    val ctx = LocalContext.current
    // 页面存活期间做 mDNS 发现（离开页面自动停），并观察前台是不是 Moonlight 串流页。
    DisposableEffect(Unit) {
        MoonlightDiscovery.start(ctx)
        onDispose { MoonlightDiscovery.stop() }
    }
    val discovered by MoonlightDiscovery.hosts.collectAsState()
    val fg by StreamState.foreground.collectAsState()
    val streaming = StreamState.isMoonlightGame(fg.first, fg.second)
    val streamingHost = hosts.firstOrNull { it.runningAppId != null }?.label
    val host = if (hosts.isEmpty()) null else hosts.getOrNull(selectedHost.coerceIn(0, hosts.lastIndex))
    // mDNS 发现但还没在 Moonlight 里配对的 Sunshine 主机（按名称或 IP 去重已配对主机）。
    val unpaired = discovered.filter { d ->
        hosts.none { h -> h.name == d.name || h.addresses.any { a -> a.host == d.host } }
    }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val anyWaking = hosts.any { it.waking }
    LaunchedEffect(anyWaking) {
        while (anyWaking) {
            // 先刷新再等待：进入唤醒后的首 500ms 也显示当前时间/进度。
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val hostListState = rememberLazyListState()
    LaunchedEffect(selectedHost, hosts.size) {
        if (hosts.isNotEmpty()) {
            hostListState.animateScrollToItem(selectedHost.coerceIn(0, hosts.lastIndex))
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        BackHeader("Moonlight 主机", "已配对主机、在线状态与串流入口", onBack)
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 70.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            // 左侧主机列表
            Column(Modifier.width(430.dp).fillMaxHeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(5.dp).height(24.dp).clip(RoundedCornerShape(3.dp)).background(blue))
                    Spacer(Modifier.width(10.dp))
                    Text("已配对主机", color = c.text, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(22.dp))
                LazyColumn(
                    state = hostListState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (hosts.isEmpty()) {
                        item {
                            Box(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.surface).padding(24.dp)
                            ) {
                                Column {
                                    Text(
                                        if (!installed) "未安装 Moonlight（原版 / 衍生版）" else "还没有已配对主机",
                                        color = c.text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        if (!installed) "请先安装 Moonlight（原版 / 衍生版），配对一台 PC 后再回来刷新。"
                                        else "先在 Moonlight 里配对一台 PC 并打开一次它的库，再按右上角刷新。",
                                        color = c.sub, fontSize = 19.sp, lineHeight = 27.sp,
                                    )
                                }
                            }
                        }
                    }
                    itemsIndexed(hosts) { i, h ->
                        val selected = i == selectedHost
                        val border = if (selected) Modifier.border(3.dp, blue, RoundedCornerShape(22.dp)) else Modifier
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(c.surface)
                                .then(border)
                                .clickable { onSelectHost(i) }
                                .padding(horizontal = 22.dp, vertical = 16.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    h.label, color = c.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                when {
                                    h.waking -> Tag("唤醒中…", MlAmber, MlAmber.copy(alpha = 0.14f))
                                    h.online -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(10.dp).clip(CircleShape).background(MlGreen))
                                        Spacer(Modifier.width(7.dp))
                                        Text("在线", color = MlGreen, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                    }
                                    else -> Tag("离线", c.sub, c.divider.copy(alpha = 0.55f))
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            val addr = h.primaryAddress() + (h.rttMs?.let { " · ${it} ms" } ?: "")
                            Text(addr, color = c.sub, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(8.dp))
                            val line = when {
                                h.waking -> "正在唤醒，等待主机上线…"
                                h.runningAppName != null -> "正在运行：${h.runningAppName}"
                                h.desktopAppId != null -> "Desktop 已识别 · 主页磁贴可直接串流"
                                else -> "尚未识别 Desktop 应用"
                            }
                            Text(line, color = if (h.waking || h.desktopAppId == null) MlAmber else c.text, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (h.waking && h.wakeDeadline > 0L) {
                                Spacer(Modifier.height(8.dp))
                                val left = ((h.wakeDeadline - now).coerceAtLeast(0L) / 1000L).toInt()
                                val leftMs = (h.wakeDeadline - now).coerceIn(0L, 90_000L)
                                val progress = (1f - leftMs / 90_000f).coerceIn(0f, 1f)
                                Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(c.divider)) {
                                    Box(Modifier.fillMaxWidth(progress).height(7.dp).background(MlAmber))
                                }
                                Spacer(Modifier.height(4.dp))
                                Text("剩余 %02d:%02d".format(left / 60, left % 60), color = MlAmber, fontSize = 16.sp)
                            }
                        }
                    }
                    if (unpaired.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(5.dp).height(22.dp).clip(RoundedCornerShape(3.dp)).background(MlAmber))
                                Spacer(Modifier.width(10.dp))
                                Text("局域网发现 · 未配对", color = c.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        itemsIndexed(unpaired) { _, d ->
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                                    .background(c.bg.copy(alpha = 0.55f))
                                    .border(1.5.dp, c.divider, RoundedCornerShape(18.dp))
                                    .padding(horizontal = 18.dp, vertical = 12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(d.name, color = c.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Tag("未配对", MlAmber, MlAmber.copy(alpha = 0.14f))
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(d.address, color = c.sub, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(4.dp))
                                Text("在 Moonlight 里配对后回到这里刷新", color = c.sub, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // 右侧详情
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(26.dp)).background(c.surface)
            ) {
                if (host == null) {
                    Column(Modifier.fillMaxSize().padding(40.dp)) {
                        if (!installed) {
                            Text("Moonlight 未安装", color = c.text, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(10.dp))
                            Text("安装 Moonlight（原版 / 衍生版），配对主机并打开一次主机库后，这里会显示主机状态与串流入口。", color = c.sub, fontSize = 21.sp, lineHeight = 31.sp)
                        } else {
                            Text("还没有可显示的串流主机", color = c.text, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                loadError ?: if (unpaired.isNotEmpty())
                                    "局域网里发现了 ${unpaired.size} 台未配对的 Sunshine 主机（见左侧）；请点下方「打开 Moonlight」完成配对，配对后回到这里刷新。"
                                else "在 Moonlight 里完成配对后，回到这里点「刷新串流信息」；同一局域网里的 Sunshine 主机会自动出现在左侧。",
                                color = c.sub, fontSize = 21.sp, lineHeight = 31.sp,
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                        ActionList(
                            actions, actionIndex, focus == 1, c, blue, onAction,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                    }
                } else {
                    Row(Modifier.fillMaxSize()) {
                        Column(Modifier.weight(1f).fillMaxHeight().padding(36.dp)) {
                            // 标题行
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(host.label, color = c.text, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(16.dp))
                                when {
                                    host.waking -> Tag("唤醒中", MlAmber, MlAmber.copy(alpha = 0.14f))
                                    host.online -> Tag("在线 · ${host.rttMs ?: 0} ms", Color(0xFF16803D), Color(0xFFE3F7EA))
                                    else -> Tag("离线", c.sub, c.divider.copy(alpha = 0.55f))
                                }
                                Spacer(Modifier.weight(1f))
                                if (host.desktopAppId != null) Tag("Desktop 已识别", Color(0xFF16803D), Color(0xFFE3F7EA))
                                else if (host.online) Tag("Desktop 未识别", MlAmber, MlAmber.copy(alpha = 0.12f))
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "UUID ${host.uuid} · ${host.primaryAddress()}",
                                color = c.sub, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(22.dp))

                            // 三格状态
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                StatBox("主机状态（/serverinfo）", when {
                                    host.waking -> "等待上线"
                                    host.online -> if (host.runningAppName != null) "正在运行" else "空闲"
                                    else -> "离线"
                                }, when {
                                    host.waking -> "TCP 47989 尚未响应"
                                    host.online -> host.runningAppName ?: "可接受串流"
                                    else -> "网络不可达或主机休眠"
                                }, c, Modifier.weight(1f))
                                StatBox(
                                    "当前串流设备",
                                    if (streaming) "本机正在串流" else "本机未串流",
                                    if (streaming) "Moonlight · ${streamingHost ?: "PC"}" else "DroidHand 前端",
                                    c, Modifier.weight(1f),
                                )
                                StatBox(
                                    "串流入口",
                                    if (host.desktopAppId != null) "Desktop 已识别" else "未识别",
                                    if (host.desktopAppId != null) "点主页设备磁贴直接串流" else "点下方刷新串流信息",
                                    c, Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(20.dp))

                            // 唤醒 / 空缓存 / 普通引导
                            if (host.waking) {
                                val left = ((host.wakeDeadline - now).coerceAtLeast(0L) / 1000L).toInt()
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                                        .background(MlAmber.copy(alpha = 0.10f))
                                        .border(2.dp, MlAmber.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                                        .padding(22.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("正在唤醒 ${host.label}", color = Color(0xFFB45C00), fontSize = 27.sp, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.weight(1f))
                                        Text("%02d:%02d".format(left / 60, left % 60), color = Color(0xFFB45C00), fontSize = 46.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text("✓ 已发送 Wake-on-LAN 魔术包", color = c.text, fontSize = 20.sp)
                                    Spacer(Modifier.height(4.dp))
                                    Text("● 正在探测 ${host.primaryAddress()}（每 2 秒）", color = c.text, fontSize = 20.sp)
                                    Spacer(Modifier.height(4.dp))
                                    Text("○ 主机上线后自动刷新状态与串流磁贴（最多等待 90 秒）", color = c.sub, fontSize = 20.sp)
                                    Spacer(Modifier.height(12.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        MlButton("重发唤醒包", true, c, blue) { onAction("rewake") }
                                        MlButton("取消", false, c, blue) { onAction("cancel_wake") }
                                    }
                                }
                            } else if (host.online && host.desktopAppId == null) {
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                                        .background(blue.copy(alpha = 0.07f))
                                        .border(2.dp, blue.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                                        .padding(22.dp)
                                ) {
                                    Text("尚未识别 Desktop 应用", color = c.text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "设备磁贴需要从 Sunshine 的 /applist 里解析 Desktop AppId。点「刷新串流信息」可通过已配对证书直接同步；也可以打开 Moonlight 应用列表，让 Moonlight 拉取一次主机库后返回。",
                                        color = c.sub, fontSize = 20.sp, lineHeight = 29.sp,
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        MlButton("刷新串流信息", true, c, blue) { onAction("refresh") }
                                        MlButton("打开 Moonlight 应用列表", false, c, blue) { onAction("open_lib") }
                                    }
                                }
                            } else if (!host.online) {
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                                        .background(c.bg.copy(alpha = 0.45f))
                                        .border(2.dp, c.divider, RoundedCornerShape(22.dp))
                                        .padding(22.dp)
                                ) {
                                    Text("主机离线", color = c.text, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        if (host.mac != null) "${host.label} 离线时主页设备磁贴仍保留；可以直接点磁贴或右侧「唤醒主机」，上线后自动进入串流。"
                                        else "${host.label} 没有记录 MAC，无法远程 / 网络唤醒；请先开机，或回到同一局域网后再试。",
                                        color = c.sub, fontSize = 20.sp, lineHeight = 29.sp,
                                    )
                                    if (host.wakeError != null) {
                                        Spacer(Modifier.height(8.dp))
                                        Text("⚠ ${host.wakeError}", color = MlRed, fontSize = 19.sp)
                                    }
                                }
                            }
                            if (host.wakeError != null && !host.waking) {
                                Spacer(Modifier.height(8.dp))
                                Text("⚠ ${host.wakeError}", color = MlRed, fontSize = 19.sp)
                            }
                            if (loadError != null) {
                                Spacer(Modifier.height(8.dp))
                                Text("⚠ $loadError", color = MlRed, fontSize = 18.sp)
                            }
                            Spacer(Modifier.height(18.dp))
                            Text("操作", color = c.text, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            ActionList(
                                actions, actionIndex, focus == 1, c, blue, onAction,
                                modifier = Modifier.fillMaxWidth().weight(1f),
                            )
                        }
                    }
                }
            }
        }
        HintBar("DroidHand · Moonlight 主机", listOf("A" to "选择 / 确认", "B" to "返回"))
    }
}

@Composable
private fun StatBox(title: String, value: String, sub: String, c: DroidHandColors, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(c.bg.copy(alpha = 0.5f)).padding(16.dp)
    ) {
        Text(title, color = c.sub, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Text(value, color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(3.dp))
        Text(sub, color = c.sub, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MlButton(label: String, primary: Boolean, c: DroidHandColors, blue: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (primary) blue else c.bg.copy(alpha = 0.55f))
            .border(if (primary) 0.dp else 1.5.dp, if (primary) Color.Transparent else c.divider, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (primary) Color.White else c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ActionList(
    actions: List<MoonlightAction>,
    actionIndex: Int,
    focused: Boolean,
    c: DroidHandColors,
    blue: Color,
    onAction: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(actionIndex, actions.size) {
        if (actions.isNotEmpty()) {
            listState.animateScrollToItem(actionIndex.coerceIn(0, actions.lastIndex))
        }
    }
    LazyColumn(modifier = modifier, state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(actions) { i, a ->
            val on = focused && i == actionIndex
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (on) blue.copy(alpha = 0.12f) else Color.Transparent)
                    .then(if (on) Modifier.border(2.dp, blue, RoundedCornerShape(13.dp)) else Modifier)
                    .clickable(enabled = a.enabled) { onAction(a.id) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    a.label,
                    color = if (!a.enabled) c.sub.copy(alpha = 0.5f) else if (on) blue else c.text,
                    fontSize = 21.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (a.value != null) {
                    Text(a.value, color = if (a.enabled) c.sub else c.sub.copy(alpha = 0.5f), fontSize = 19.sp, maxLines = 1)
                }
            }
        }
    }
}

/**
 * 宿主总览（一级页）：Dock 手柄图标进入这里。
 * 串流宿主 Moonlight 点进二级主机管理；本地宿主显示安装状态，点击打开宿主主页。
 */
@Composable
fun HostsHubScreen(
    moonHosts: List<MoonlightList.Host>,
    localHosts: List<LocalHost>,
    moonInstalled: Boolean,
    selected: Int,
    onSelect: (Int) -> Unit,
    onOpenMoonlight: () -> Unit,
    onOpenLocal: (LocalHost) -> Unit,
    onBack: () -> Unit,
) {
    val c = LocalDroidHand.current
    val blue = c.name
    val wakingCount = moonHosts.count { it.waking }
    val onlineCount = moonHosts.count { !it.waking && it.online }
    val offlineCount = moonHosts.count { !it.waking && !it.online }
    val desktopCount = moonHosts.count { it.desktopAppId != null }
    val scroll = rememberScrollState()

    Column(Modifier.fillMaxSize().background(c.bg)) {
        BackHeader("宿主", "管理串流主机与本地游戏宿主", onBack)
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 70.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(5.dp).height(24.dp).clip(RoundedCornerShape(3.dp)).background(blue))
                Spacer(Modifier.width(10.dp))
                Text("串流宿主", color = c.text, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(12.dp))
                Text("通过 Moonlight 串流 PC 游戏", color = c.sub, fontSize = 19.sp)
            }
            Spacer(Modifier.height(16.dp))
            val mlSel = selected == 0
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(c.surface)
                    .then(if (mlSel) Modifier.border(3.dp, blue, RoundedCornerShape(26.dp)) else Modifier)
                    .clickable { onSelect(0); onOpenMoonlight() }
                    .padding(horizontal = 30.dp, vertical = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(104.dp).clip(RoundedCornerShape(26.dp)).background(blue.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("ML", color = blue, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f)) {
                    Text("Moonlight 串流", color = c.text, fontSize = 31.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    val summary = when {
                        !moonInstalled -> "未安装 Moonlight（原版 / 衍生版）"
                        moonHosts.isEmpty() -> "还没有已配对主机 · 在 Moonlight 里配对后进入管理"
                        else -> moonHosts.joinToString(" ｜ ") { h ->
                            h.label + " " + when {
                                h.waking -> "唤醒中"
                                h.online -> "在线"
                                else -> "离线"
                            } + if (h.desktopAppId != null) " · Desktop 已识别" else " · Desktop 未识别"
                        }
                    }
                    Text(summary, color = c.sub, fontSize = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (moonHosts.isNotEmpty()) {
                            Tag("$onlineCount 台在线", Color(0xFF16803D), Color(0xFFE3F7EA))
                            if (wakingCount > 0) Tag("$wakingCount 台唤醒中", MlAmber, MlAmber.copy(alpha = 0.14f))
                            if (offlineCount > 0) Tag("$offlineCount 台离线", c.sub, c.divider.copy(alpha = 0.5f))
                        }
                        if (desktopCount > 0) Tag("$desktopCount 台 Desktop 已识别", c.sub, c.divider.copy(alpha = 0.4f))
                    }
                }
                Spacer(Modifier.width(20.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(blue).padding(horizontal = 24.dp, vertical = 15.dp)
                ) {
                    Text("进入主机管理 →", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }

            Spacer(Modifier.height(34.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(5.dp).height(24.dp).clip(RoundedCornerShape(3.dp)).background(c.sub))
                Spacer(Modifier.width(10.dp))
                Text("本地游戏宿主", color = c.text, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(12.dp))
                Text("前端宿主 · 点击打开宿主主页", color = c.sub, fontSize = 19.sp)
            }
            Spacer(Modifier.height(16.dp))
            if (localHosts.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surface).padding(22.dp)
                ) {
                    Text("没有检测到本地游戏宿主", color = c.sub, fontSize = 20.sp)
                }
            } else {
                for ((rowIdx, pair) in localHosts.chunked(2).withIndex()) {
                    if (rowIdx > 0) Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        for ((col, h) in pair.withIndex()) {
                            val idx = 1 + rowIdx * 2 + col
                            val sel = selected == idx
                            Row(
                                Modifier
                                    .weight(1f)
                                    .height(118.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(c.surface)
                                    .then(if (sel) Modifier.border(3.dp, blue, RoundedCornerShape(22.dp)) else Modifier)
                                    .clickable { onSelect(idx); onOpenLocal(h) }
                                    .padding(horizontal = 22.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(c.bg.copy(alpha = 0.6f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(h.short, color = blue, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(h.label, color = c.text, fontSize = 25.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(5.dp))
                                    Text("已安装 · ${h.pkg}", color = c.sub, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Tag("已安装", Color(0xFF16803D), Color(0xFFE3F7EA))
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surface).padding(horizontal = 24.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Dock 手柄图标  ›  宿主总览  ›  Moonlight 主机管理", color = c.sub, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                Text("手柄测试：设置 → 增强与设备 → 通用手柄测试", color = c.sub, fontSize = 18.sp, maxLines = 1)
            }
            Spacer(Modifier.height(12.dp))
        }
        HintBar("DroidHand · 宿主总览", listOf("A" to "进入二级管理", "B" to "返回主页"))
    }
}
