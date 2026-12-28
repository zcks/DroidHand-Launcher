package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.droidhand.launcher.data.QuickRowConfig
import kotlin.math.roundToInt

private val QL_ROW_H = 46.dp
private val QL_ROW_GAP = 6.dp

/**
 * 快速设置项目配置弹层：勾选显示/隐藏；触屏按住右侧 ≡ 上下拖动排序；
 * 手柄 ▲▼ 选行、A 显示/隐藏、◀▶ 上移/下移、X 恢复默认、B 返回（按键在 AppKeyHandler）。
 */
@Composable
fun QuickLayoutOverlay(
    index: Int,
    order: List<Int>,
    hidden: Set<Int>,
    onFocus: (Int) -> Unit,
    onToggle: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    val rows = QuickItems.configRows(order)
    val density = LocalDensity.current
    val pitchPx = with(density) { (QL_ROW_H + QL_ROW_GAP).toPx() }
    var dragFrom by remember { mutableStateOf<Int?>(null) }
    var dragTo by remember { mutableStateOf<Int?>(null) }
    var dragDy by remember { mutableStateOf(0f) }
    val shape = RoundedCornerShape(24.dp)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0xB3000000))
            .blockTouches(),
        contentAlignment = Alignment.Center,
    ) {
        // 面板不再写死总高：界面缩放 115% / 以后增加更多行时按屏幕可用高度收敛，列表内部滚动。
        // 上下多留 120dp：顶部给常驻的性能 HUD 横条让位（系统悬浮窗始终盖在应用之上）。
        val availH = (maxHeight - 120.dp).coerceAtLeast(240.dp)
        val availW = (maxWidth - 20.dp).coerceAtLeast(360.dp)
        val panelW = if (availW < 1120.dp) availW else 1120.dp
        Column(
            Modifier
                .width(panelW)
                .heightIn(max = availH)
                .shadow(22.dp, shape)
                .clip(shape)
                .background(c.surface)
                .border(1.dp, c.divider, shape)
                .padding(horizontal = 26.dp, vertical = 16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().height(50.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("快速设置项目", color = c.text, fontSize = 30.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(16.dp))
                Text("点击显示/隐藏 · 按住 ≡ 上下拖动", color = c.sub, fontSize = 20.sp)
                Spacer(Modifier.weight(1f))
                Text(
                    "恢复默认",
                    color = c.name,
                    fontSize = 22.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onReset() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("标签：", color = c.sub, fontSize = 17.sp)
                LayoutTag("默认", c, selected = false)
                Spacer(Modifier.width(8.dp))
                Text("默认显示", color = c.sub, fontSize = 16.sp)
                Spacer(Modifier.width(14.dp))
                LayoutTag("可选", c, selected = true)
                Spacer(Modifier.width(8.dp))
                Text("可选默认隐藏", color = c.sub, fontSize = 16.sp)
                Spacer(Modifier.width(14.dp))
                LayoutTag("仅串流", c, selected = true)
                Spacer(Modifier.width(8.dp))
                Text("串流中才出现", color = c.sub, fontSize = 16.sp)
                Spacer(Modifier.width(14.dp))
                LayoutTag("需增强", c, selected = true)
                Spacer(Modifier.width(8.dp))
                Text("基础模式不可用", color = c.sub, fontSize = 16.sp)
            }
            val listState = rememberScrollState()
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                val viewPx = constraints.maxHeight.toFloat()
                val rowPx = with(density) { QL_ROW_H.toPx() }
                // 字体/界面缩放导致列表超出可视区时，让键盘焦点行自动滚进视野。
                LaunchedEffect(index, rows.size, listState.maxValue, dragFrom) {
                    if (dragFrom != null || rows.isEmpty()) return@LaunchedEffect
                    val pos = index.coerceIn(0, rows.lastIndex)
                    val top = pitchPx * pos
                    val bottom = top + rowPx
                    val delta = when {
                        top < listState.value -> top - listState.value
                        bottom > listState.value + viewPx -> bottom - (listState.value + viewPx)
                        else -> 0f
                    }
                    if (delta != 0f && listState.maxValue > 0) {
                        listState.animateScrollTo(
                            (listState.value + delta).roundToInt().coerceIn(0, listState.maxValue)
                        )
                    }
                }
                Column(
                    Modifier.fillMaxWidth().verticalScroll(listState),
                    verticalArrangement = Arrangement.spacedBy(QL_ROW_GAP),
                ) {
                    rows.forEachIndexed { pos, row ->
                        val visible = row.id !in hidden
                        val focused = dragFrom == null && index == pos
                        val dragging = dragFrom == pos
                        val rowShape = RoundedCornerShape(12.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(QL_ROW_H)
                                .zIndex(if (dragging) 2f else 0f)
                                .graphicsLayer {
                                    if (dragging) {
                                        translationY = dragDy
                                        scaleX = 1.012f
                                        scaleY = 1.012f
                                    }
                                }
                                .clip(rowShape)
                                .background(
                                    when {
                                        dragging -> c.name.copy(alpha = 0.16f)
                                        focused -> c.name.copy(alpha = 0.12f)
                                        !visible -> c.pill.copy(alpha = 0.6f)
                                        else -> Color.Transparent
                                    }
                                )
                                .border(
                                    if (focused || dragging) 2.dp else 1.dp,
                                    when {
                                        dragging -> c.name
                                        focused -> c.name
                                        else -> c.divider
                                    },
                                    rowShape,
                                )
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .pointerInput(row.id, pos) {
                                        detectTapGestures {
                                            onFocus(pos)
                                            onToggle(row.id)
                                        }
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (visible) c.name else Color.Transparent)
                                        .border(2.dp, if (visible) c.name else c.sub, RoundedCornerShape(7.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (visible) {
                                        Text("✓", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                QuickRowIcon(row.id, if (visible) c.icon else c.sub.copy(alpha = 0.6f))
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    row.title,
                                    color = if (visible) c.text else c.sub,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.width(10.dp))
                                LayoutTag(if (row.defaultVisible) "默认" else "可选", c, selected = !row.defaultVisible)
                                if (row.onlyStreaming) {
                                    Spacer(Modifier.width(6.dp))
                                    LayoutTag("仅串流", c, selected = true)
                                }
                                if (row.needsRoot) {
                                    Spacer(Modifier.width(6.dp))
                                    LayoutTag("需增强", c, selected = true)
                                }
                                Spacer(Modifier.width(6.dp))
                                LayoutTag(row.kindLabel, c, selected = false)
                            }
                            Box(
                                Modifier
                                    .width(44.dp)
                                    .fillMaxHeight()
                                    .pointerInput(row.id, pos, rows.size) {
                                        detectDragGestures(
                                            onDragStart = {
                                                onFocus(pos)
                                                dragFrom = pos
                                                dragTo = pos
                                                dragDy = 0f
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragDy += amount.y
                                                val shift = (dragDy / pitchPx).roundToInt()
                                                dragTo = (pos + shift).coerceIn(0, rows.lastIndex)
                                            },
                                            onDragEnd = {
                                                val from = dragFrom
                                                val to = dragTo
                                                dragFrom = null
                                                dragTo = null
                                                dragDy = 0f
                                                if (from != null && to != null && from != to) onMove(from, to)
                                            },
                                            onDragCancel = {
                                                dragFrom = null
                                                dragTo = null
                                                dragDy = 0f
                                            },
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier
                                        .size(width = 38.dp, height = 30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.5.dp, if (dragging) c.name else c.divider, RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "≡",
                                        color = if (dragging) c.name else c.sub,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
                val target = dragTo
                if (dragFrom != null && target != null) {
                    val scrollDp = with(density) { listState.value.toDp() }
                    Box(
                        Modifier
                            .offset(y = (QL_ROW_H + QL_ROW_GAP) * target - 2.dp - scrollDp)
                            .fillMaxWidth()
                            .height(4.dp)
                            .zIndex(3f)
                            .clip(RoundedCornerShape(2.dp))
                            .background(c.name)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                OverlayKeyHint("▲▼", "选行", c)
                OverlayKeyHint("A", "显示/隐藏", c)
                OverlayKeyHint("◀▶", "上移/下移", c)
                OverlayKeyHint("X", "恢复默认", c)
                OverlayKeyHint("B", "返回", c)
                Spacer(Modifier.weight(1f))
                Text("至少保留 1 项可见", color = c.sub, fontSize = 18.sp)
            }
        }
    }
}

@Composable
private fun LayoutTag(text: String, c: DroidHandColors, selected: Boolean) {
    val fg = if (selected) c.name else c.sub
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, fg.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text, color = fg, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
private fun OverlayKeyHint(key: String, label: String, c: DroidHandColors) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .height(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(1.5.dp, c.sub, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(key, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.width(7.dp))
        Text(label, color = c.sub, fontSize = 18.sp)
    }
}
