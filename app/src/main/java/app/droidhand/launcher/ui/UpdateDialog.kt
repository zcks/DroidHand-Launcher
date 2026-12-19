package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * dock「商店」点开后的自更新弹框：检查中 / 有新版本 / 已是最新 / 下载中 / 需要装未知来源权限。
 * 只负责画，按键由 App.kt 的 handleKey 统一分发（和其他弹层一致）。
 */
@Composable
fun UpdateDialog(
    title: String,
    body: String,
    progress: Int?,
    labels: List<String>,
    sel: Int,
    /** 正文滚动位置：说明可能很长（多个版本的更新日志），由调用方配合 ▲▼ 按键滚动。 */
    scroll: ScrollState = rememberScrollState(),
    onPick: (Int) -> Unit,
) {
    val angle = sweepAngle()
    val c = LocalDroidHand.current
    val ink = c.text
    val sub = c.sub
    val line = c.divider
    val blue = c.name
    val n = labels.size

    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(1080.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(c.surface)
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 56.dp, vertical = 36.dp)) {
                Text(title, color = ink, fontSize = 32.sp, fontWeight = dhW(FontWeight.Medium))
                if (body.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    // 版本说明/错误引导放全，不截断：超长时在限定高度内滚动，配 ▲▼ 提示。
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = if (progress != null) 280.dp else 360.dp)
                            .verticalScroll(scroll)
                    ) {
                        Text(body, color = sub, fontSize = 23.sp, lineHeight = 32.sp)
                    }
                    if (scroll.maxValue > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text("▲▼ 滚动查看完整说明", color = sub, fontSize = 17.sp)
                    }
                }
                if (progress != null) {
                    Spacer(Modifier.height(24.dp))
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
                        color = blue,
                        trackColor = line,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("$progress%", color = sub, fontSize = 22.sp)
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(line))

            Row(Modifier.fillMaxWidth().height(112.dp)) {
                labels.forEachIndexed { i, label ->
                    if (i > 0) Box(Modifier.width(1.dp).height(112.dp).background(line))
                    UpdateButton(label, sel == i, angle, blue) { onPick(i) }
                }
            }
        }
    }
}

@Composable
private fun RowScope.UpdateButton(
    label: String,
    focused: Boolean,
    angle: Float,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .weight(1f)
            .height(112.dp)
            .drawBehind {
                if (focused) {
                    drawRoundRect(
                        brush = sweepBrush(size.width, size.height, angle),
                        cornerRadius = CornerRadius(10.dp.toPx()),
                        style = Stroke(5.dp.toPx())
                    )
                }
            }
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = tint, fontSize = 28.sp)
    }
}
