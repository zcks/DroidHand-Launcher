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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 游玩统计一屏显示的行数（超出滚动）。 */
const val STATS_ROWS = 8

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
