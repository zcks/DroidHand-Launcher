package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.ShortcutActions
import app.droidhand.launcher.data.ShortcutSlots

/**
 * 背键映射弹层：一个菜单里同时设置「映射键/手势」和「映射目标/动作」。
 * 左侧 5 个 M1/M2 槽位，右侧动作目录（第 0 项 = 未设置/透传）。
 */
@Composable
fun KeyMapOverlay(
    keyIdx: Int,
    pane: Int,
    actionIdx: Int,
    actionOf: (String) -> Int,
    onSelectKey: (Int) -> Unit,
    onPickAction: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    val angle = sweepAngle()
    val slots = ShortcutSlots.backSlots
    val ki = keyIdx.coerceIn(0, slots.lastIndex)
    val entries = ShortcutActions.entries
    val actions = listOf(null) + entries
    val ai = actionIdx.coerceIn(0, actions.lastIndex)
    val listState = rememberLazyListState()

    LaunchedEffect(ki, ai, pane) {
        if (pane == 1) runCatching { listState.animateScrollToItem(ai) }
    }

    DialogShell(
        width = DWidth.sheet,
        contentPadding = PaddingValues(horizontal = 34.dp, vertical = 26.dp),
    ) {
        Column(Modifier.height(840.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("背键映射", color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(16.dp))
                Text(
                    "左侧选映射键/手势，右侧选映射目标动作（未设置 = 透传）",
                    color = c.sub, fontSize = 20.sp,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().weight(1f)) {
                // 左栏：映射键 / 手势
                Column(Modifier.width(380.dp).fillMaxHeight()) {
                    Text(
                        "映射键 / 手势",
                        color = if (pane == 0) c.name else c.sub,
                        fontSize = 21.sp,
                        fontWeight = if (pane == 0) FontWeight.Medium else FontWeight.Normal,
                        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        slots.forEachIndexed { i, slot ->
                            val selected = i == ki
                            val focused = selected && pane == 0
                            val action = ShortcutActions.label(actionOf(slot))
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(76.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) c.selectFill else c.bg)
                                    .dhSweepBorder(focused, angle, radius = 14.dp, stroke = 3.dp, inset = 1.dp)
                                    .clickable { onSelectKey(i) }
                                    .padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        ShortcutSlots.label(slot),
                                        color = if (selected) c.name else c.text,
                                        fontSize = 25.sp,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        action,
                                        color = c.sub,
                                        fontSize = 18.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.width(18.dp))
                // 右栏：映射目标 / 动作
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Text(
                        "映射目标（动作）· ${ShortcutSlots.label(slots[ki])}",
                        color = if (pane == 1) c.name else c.sub,
                        fontSize = 21.sp,
                        fontWeight = if (pane == 1) FontWeight.Medium else FontWeight.Normal,
                        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
                    )
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(actions) { i, entry ->
                            val selected = i == ai
                            val focused = selected && pane == 1
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(60.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) c.selectFill else c.bg)
                                    .dhSweepBorder(focused, angle, radius = 14.dp, stroke = 3.dp, inset = 1.dp)
                                    .clickable { onPickAction(i) }
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (entry == null) "未设置（透传，不拦截该键）" else entry.label,
                                    color = if (selected) c.name else c.text,
                                    fontSize = 25.sp,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                )
                                if (entry != null && entry.hint.isNotEmpty()) {
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        entry.hint,
                                        color = c.sub,
                                        fontSize = 18.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            HintRow(
                hints = listOf(
                    HintAction("◀▶", "切换栏位"),
                    HintAction("▲▼", "选择"),
                    HintAction("A", "确定", onClick = { if (pane == 0) onSelectKey(ki) else onPickAction(ai) }),
                    HintAction("B", "关闭", onClick = onClose),
                ),
                modifier = Modifier.fillMaxWidth(),
                gap = 26.dp,
            )
        }
    }
}
