package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设置 → 自定义宿主 → 添加宿主：弹出本机应用列表，每行「名字（包名）」。手柄上下移动、
 * A 确定后由 app 做家族分析与探测；B/BACK/X 取消。触屏：点一下选中，再点一下确定。
 */
@Composable
fun AppPickOverlay(
    apps: List<Pair<String, String>>,
    sel: Int,
    onMove: (Int) -> Unit,
    onConfirm: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val angle = sweepAngle()
    val c = LocalNs2.current
    val listState = rememberLazyListState()

    // 手柄移动选中项时把列表滚到可见位置。
    LaunchedEffect(sel) {
        if (apps.isNotEmpty()) listState.animateScrollToItem(sel.coerceIn(0, apps.lastIndex))
    }

    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(1240.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(c.surface)
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 56.dp, vertical = 36.dp)) {
                Text("添加自定义宿主", color = c.text, fontSize = 32.sp, fontWeight = nsW(FontWeight.Medium))
                Spacer(Modifier.height(10.dp))
                Text(
                    "选择要接入的应用（名字（包名）），确定后自动分析宿主类型。",
                    color = c.sub, fontSize = 23.sp
                )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))

            LazyColumn(Modifier.fillMaxWidth().height(760.dp)) {
                itemsIndexed(apps) { i, app ->
                    val (label, pkg) = app
                    val focused = sel == i
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(92.dp)
                            .drawBehind {
                                if (focused) {
                                    drawRoundRect(
                                        brush = sweepBrush(size.width, size.height, angle),
                                        cornerRadius = CornerRadius(10.dp.toPx()),
                                        style = Stroke(4.dp.toPx())
                                    )
                                }
                            }
                            .clickable { if (focused) onConfirm(i) else onMove(i) }
                            .padding(horizontal = 56.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Column {
                            Text(
                                label,
                                color = if (focused) c.text else c.text.copy(alpha = 0.85f),
                                fontSize = 26.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                pkg,
                                color = c.sub,
                                fontSize = 18.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
            Box(Modifier.fillMaxWidth().height(86.dp).padding(horizontal = 24.dp)) {
                HintRow(
                    hints = listOf(
                        HintAction("▲▼", "选择"),
                        HintAction(
                            "A", "确定并分析",
                            onClick = {
                                if (apps.isNotEmpty()) onConfirm(sel.coerceIn(0, apps.lastIndex))
                            },
                            enabled = apps.isNotEmpty(),
                        ),
                        HintAction("B", "返回", onClick = onClose),
                    ),
                    modifier = Modifier.align(Alignment.CenterEnd),
                    gap = 26.dp
                )
            }
        }
    }
}
