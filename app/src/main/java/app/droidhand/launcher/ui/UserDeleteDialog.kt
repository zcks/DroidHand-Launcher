package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
 * 删除当前用户的确认框（设置 / 人像弹层 → 删除用户）。用户的封面、隐藏、游玩时长、
 * 启动参数等私人数据都存在当前快照里，删除即连同这份快照一起丢掉，无法恢复。
 * 取消默认聚焦，破坏性操作不会一次 A 就生效。
 */
@Composable
fun UserDeleteDialog(
    name: String,
    index: Int,
    onPick: (Int) -> Unit,
) {
    val angle = sweepAngle()
    val c = LocalDroidHand.current
    val shell = c.surface
    val sub = c.sub
    val warn = Color(0xFFC43B3B)
    val line = c.divider
    val blue = c.name

    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(1080.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(shell)
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 56.dp, vertical = 44.dp)) {
                Text("注意：将删除用户「$name」。", color = warn, fontSize = 30.sp, fontWeight = dhW(FontWeight.Medium))
                Spacer(Modifier.height(16.dp))
                Text(
                    "该用户的封面、隐藏游戏、游玩时长、启动参数等私人数据会一并删除，此操作无法恢复。当前用户会切换到剩余用户中的一位。",
                    color = sub,
                    fontSize = 25.sp,
                    lineHeight = 36.sp
                )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(line))

            Row(Modifier.fillMaxWidth().height(112.dp)) {
                ConfirmButton("取消", index == 0, angle, blue) { onPick(0) }
                Box(Modifier.width(1.dp).height(112.dp).background(line))
                ConfirmButton("删除用户", index == 1, angle, warn) { onPick(1) }
            }
        }
    }
}

@Composable
private fun RowScope.ConfirmButton(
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
