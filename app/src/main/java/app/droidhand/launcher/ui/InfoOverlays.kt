package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.Caps
import app.droidhand.launcher.data.DumpFormat
import app.droidhand.launcher.data.Host
import app.droidhand.launcher.data.Support

/** 游玩统计一屏显示的行数（超出滚动）。 */
const val STATS_ROWS = 8

/** 按键日志一屏显示的行数（超出滚动）。 */
const val LOG_ROWS = 12

/** 启动与扫描日志一屏显示的行数（超出滚动）。 */
const val SCAN_ROWS = 12

/** 宿主能力矩阵一屏显示的行数（超出滚动）。 */
const val CAP_ROWS = 9

/** 游玩统计的一行：游戏名 + 累计时长（毫秒）+ 上次游玩时间。 */
data class PlayStat(val name: String, val playedMs: Long, val lastMs: Long?)

/** 弹层共同的外壳：全屏遮罩 + 居中卡片 + 竖直拖动手势（触屏也能滚）。 */
@Composable
private fun OverlayCard(
    width: Int,
    onScroll: (Int) -> Unit,
    content: @Composable () -> Unit,
) {
    val c = LocalDroidHand.current
    val currentScroll = rememberUpdatedState(onScroll)
    Box(
        Modifier.fillMaxSize().background(Color(0xCC000000)).blockTouches().padding(70.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(width.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(c.bg)
                .border(1.dp, c.divider, RoundedCornerShape(22.dp))
                .pointerInput(Unit) {
                    var acc = 0f
                    detectVerticalDragGestures(onDragStart = { acc = 0f }) { change, dragAmount ->
                        change.consume()
                        acc += dragAmount
                        val step = 72.dp.toPx()
                        while (acc < -step) {
                            acc += step
                            currentScroll.value(1)
                        }
                        while (acc > step) {
                            acc -= step
                            currentScroll.value(-1)
                        }
                    }
                }
                .padding(24.dp),
        ) {
            content()
        }
    }
}

/**
 * 游玩统计弹层（设置 → 宿主与数据 → 游玩统计）。
 * 只展示有累计时长或上次游玩记录的游戏，按累计时长倒序；按键在 App.kt 的 dispatchKey 里处理：
 * 上下滚动、B/BACK/X 关闭。
 */
@Composable
fun StatsOverlay(
    entries: List<PlayStat>,
    scroll: Int,
    onScroll: (Int) -> Unit = {},
    onClose: (() -> Unit)? = null,
) {
    val c = LocalDroidHand.current
    val totalMs = entries.sumOf { it.playedMs }
    OverlayCard(width = 1440, onScroll = onScroll) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("游玩统计", color = c.text, fontSize = 30.sp, fontWeight = dhW(FontWeight.Medium))
            Spacer(Modifier.width(18.dp))
            Text(
                if (entries.isEmpty()) "还没有记录" else "共 ${entries.size} 款 · 累计 ${playTime(totalMs)}",
                color = c.sub, fontSize = 20.sp,
            )
        }
        Spacer(Modifier.height(14.dp))
        if (entries.isEmpty()) {
            Text(
                "还没有游玩记录。从主页启动一次游戏、回到前端后就会开始计时；单次累计超过 6 小时不会计入。",
                color = c.sub, fontSize = 22.sp, lineHeight = 34.sp,
            )
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("#", color = c.sub, fontSize = 17.sp, modifier = Modifier.width(46.dp))
                Text("游戏", color = c.sub, fontSize = 17.sp, modifier = Modifier.weight(1f))
                Text("累计时长", color = c.sub, fontSize = 17.sp, modifier = Modifier.width(230.dp))
                Text("上次游玩", color = c.sub, fontSize = 17.sp, modifier = Modifier.width(190.dp))
            }
            Spacer(Modifier.height(6.dp))
            entries.drop(scroll).take(STATS_ROWS).forEachIndexed { i, e ->
                val rank = scroll + i + 1
                Row(
                    Modifier.fillMaxWidth().height(66.dp).clip(RoundedCornerShape(10.dp))
                        .background(c.surface).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "$rank", color = if (rank <= 3) c.title else c.sub, fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.width(46.dp),
                    )
                    Text(
                        e.name, color = c.text, fontSize = 24.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (e.playedMs > 0) playTime(e.playedMs) else "—",
                        color = c.name, fontSize = 24.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.width(230.dp),
                    )
                    Text(
                        e.lastMs?.let { lastSeen(it) } ?: "—", color = c.sub, fontSize = 21.sp,
                        modifier = Modifier.width(190.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (entries.isEmpty()) "共 0 款" else "第 ${scroll + 1} ~ ${(scroll + STATS_ROWS).coerceAtMost(entries.size)} 款，共 ${entries.size} 款",
                color = c.sub, fontSize = 17.sp,
            )
            Spacer(Modifier.weight(1f))
            KeyHint("▲▼", "滚动", gap = 26.dp)
            KeyHint("B", "关闭", gap = 26.dp, onClick = onClose)
            KeyHint("X", "关闭", gap = 26.dp, onClick = onClose)
        }
    }
}

/**
 * 日志弹层（设置 → 系统与高级 → 按键日志 / 启动与扫描日志）。
 * 显示日志文件（含滚动备份 .1 文件）的末尾若干行；按键：上下滚动、X 清空、A 分享、B/BACK 关闭。
 */
@Composable
fun LogOverlay(
    text: String,
    scroll: Int,
    onScroll: (Int) -> Unit = {},
    onShare: () -> Unit = {},
    onClear: () -> Unit = {},
    onClose: (() -> Unit)? = null,
    title: String = "按键日志",
    desc: String = "记录按键路由与生命周期异常（界面重建、按键处理器丢失、按键兜底重建、HOME 键/快速设置切换等）；写盘位置 Android/data/<包名>/files/logs/keys.log。",
    empty: String = "还没有记录。触发一次 HOME 键/快速设置切换，或重启一次前端后再回来查看。",
    rows: Int = LOG_ROWS,
) {
    val c = LocalDroidHand.current
    val lines = if (text.isBlank()) emptyList() else text.lines()
    OverlayCard(width = 1500, onScroll = onScroll) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, color = c.text, fontSize = 30.sp, fontWeight = dhW(FontWeight.Medium))
            Spacer(Modifier.width(18.dp))
            Text("最近 ${lines.size} 行", color = c.sub, fontSize = 20.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(desc, color = c.sub, fontSize = 18.sp)
        Spacer(Modifier.height(12.dp))
        if (lines.isEmpty()) {
            Text(empty, color = c.sub, fontSize = 22.sp)
        } else {
            Column(
                Modifier.fillMaxWidth().height((rows * 24 + 24).dp)
                    .clip(RoundedCornerShape(12.dp)).background(c.surface)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            ) {
                lines.drop(scroll).take(rows).forEach { line ->
                    Text(
                        line, color = c.text, fontSize = 17.sp, fontFamily = FontFamily.Monospace,
                        lineHeight = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (lines.isEmpty()) "共 0 条" else "第 ${scroll + 1} ~ ${(scroll + rows).coerceAtMost(lines.size)} 条，共 ${lines.size} 条",
                color = c.sub, fontSize = 17.sp,
            )
            Spacer(Modifier.weight(1f))
            KeyHint("▲▼", "滚动", gap = 26.dp)
            KeyHint("A", "分享", gap = 26.dp, onClick = onShare)
            KeyHint("X", "清空", gap = 26.dp, onClick = onClear)
            KeyHint("B", "关闭", gap = 26.dp, onClick = onClose)
        }
    }
}

/**
 * 宿主能力矩阵弹层（设置 → 系统与高级 → 宿主能力矩阵）。
 * 行 = 宿主（已安装在前，未安装在后），列 = 文件形态；✓ 确定支持、? 未知（放行，让宿主自己试）、× 确定不支持。
 * 按键：上下滚动、B/BACK 关闭。
 */
@Composable
fun CapabilityOverlay(
    hosts: List<Host>,
    installedIds: Set<String>,
    scroll: Int,
    onScroll: (Int) -> Unit = {},
    onClose: (() -> Unit)? = null,
) {
    val c = LocalDroidHand.current
    val formats = DumpFormat.values()
    val installedCount = hosts.count { it.id in installedIds }
    val ok = Color(0xFF3FA96B)
    val bad = Color(0xFFD9534F)
    OverlayCard(width = 1560, onScroll = onScroll) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("宿主能力矩阵", color = c.text, fontSize = 30.sp, fontWeight = dhW(FontWeight.Medium))
            Spacer(Modifier.width(18.dp))
            Text("已安装 $installedCount / ${hosts.size} 个宿主", color = c.sub, fontSize = 20.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "✓ 确定支持 · ? 未知（放行，由宿主自己判断，不等于不能跑）· × 确定不支持；表来自内置能力规则，仅按宿主家系与 id 判定，可手动指定宿主强行尝试。",
            color = c.sub, fontSize = 18.sp,
        )
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("宿主", color = c.sub, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Text("状态", color = c.sub, fontSize = 17.sp, modifier = Modifier.width(96.dp))
            formats.forEach { f ->
                Text(
                    f.label, color = c.sub, fontSize = 17.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.width(84.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (hosts.isEmpty()) {
            Text("还没有可用的宿主条目。", color = c.sub, fontSize = 22.sp)
        } else {
            hosts.drop(scroll).take(CAP_ROWS).forEach { h ->
                val on = h.id in installedIds
                Row(
                    Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp))
                        .background(c.surface).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        h.label, color = c.text, fontSize = 20.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (on) "已安装" else "未安装", color = if (on) ok else c.sub,
                        fontSize = 18.sp, modifier = Modifier.width(96.dp),
                    )
                    formats.forEach { f ->
                        val sup = Caps.support(h, f)
                        Text(
                            when (sup) {
                                Support.YES -> "✓"
                                Support.NO -> "×"
                                Support.UNKNOWN -> "?"
                            },
                            color = when (sup) {
                                Support.YES -> ok
                                Support.NO -> bad
                                Support.UNKNOWN -> c.sub
                            },
                            fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center, modifier = Modifier.width(84.dp),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (hosts.isEmpty()) "共 0 行" else "第 ${scroll + 1} ~ ${(scroll + CAP_ROWS).coerceAtMost(hosts.size)} 行，共 ${hosts.size} 行",
                color = c.sub, fontSize = 17.sp,
            )
            Spacer(Modifier.weight(1f))
            KeyHint("▲▼", "滚动", gap = 26.dp)
            KeyHint("B", "关闭", gap = 26.dp, onClick = onClose)
            KeyHint("X", "关闭", gap = 26.dp, onClick = onClose)
        }
    }
}
