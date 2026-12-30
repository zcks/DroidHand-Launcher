package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.ShortcutActions
import app.droidhand.launcher.data.ShortcutSlots

/** 快捷按键槽位的动作选择弹层：第 0 项 = 未设置（透传），其余为快捷动作目录。 */
@Composable
fun ActionPickerOverlay(
    slot: String,
    index: Int,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    val angle = sweepAngle()
    val entries = ShortcutActions.entries
    val items = listOf(null) + entries
    val sel = index.coerceIn(0, items.lastIndex)
    val listState = rememberLazyListState()
    LaunchedEffect(sel) {
        runCatching { listState.animateScrollToItem(sel) }
    }
    DialogShell(
        width = DWidth.sheet,
        contentPadding = PaddingValues(horizontal = 34.dp, vertical = 26.dp),
    ) {
        Column(Modifier.height(900.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "快捷按键 · ${ShortcutSlots.label(slot)}",
                    color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(16.dp))
                Text("选择按这个键时触发的动作", color = c.sub, fontSize = 20.sp)
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(items) { i, entry ->
                    val focused = i == sel
                    val rowShape = RoundedCornerShape(14.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(62.dp)
                            .clip(rowShape)
                            .background(if (focused) c.selectFill else c.bg)
                            .dhSweepBorder(focused, angle, radius = 14.dp, stroke = 3.dp, inset = 1.dp)
                            .clickable { onPick(i) }
                            .padding(horizontal = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (entry == null) "未设置（透传，不拦截该键）" else entry.label,
                            color = if (focused) c.name else c.text,
                            fontSize = 26.sp,
                            fontWeight = if (focused) FontWeight.Medium else FontWeight.Normal,
                        )
                        if (entry != null && entry.hint.isNotEmpty()) {
                            Spacer(Modifier.weight(1f))
                            Text(entry.hint, color = c.sub, fontSize = 19.sp, maxLines = 1)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                HintRow(
                    hints = listOf(
                        HintAction("▲▼", "选择"),
                        HintAction("A", "确定", onClick = { onPick(sel) }),
                        HintAction("B", "关闭", onClick = onClose),
                    ),
                    modifier = Modifier.weight(1f),
                    gap = 26.dp,
                )
            }
        }
    }
}
