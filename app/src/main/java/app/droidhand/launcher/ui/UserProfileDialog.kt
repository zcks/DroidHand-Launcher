package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 个人资料弹层：改名 / 更换头像 / 查看游玩统计 / 取消。
 * 单资料（昵称 + 头像），不再是多用户切换/删除。
 * 行号即 onPick 入参：0 重命名 / 1 更换头像 / 2 查看全部游玩统计 / 3 取消。
 */
@Composable
fun UserProfileDialog(
    name: String,
    avatarPath: String?,
    index: Int,
    playTotal: String,
    recentLines: List<String>,
    onPick: (Int) -> Unit,
) {
    val angle = sweepAngle()
    val c = LocalDroidHand.current
    val shell = c.surface
    val ink = c.text
    val sub = c.sub
    val line = c.divider

    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(900.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(shell)
        ) {
            // 头部：头像预览 + 当前昵称
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 44.dp, vertical = 32.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AvatarImage(
                    avatar = avatarPath,
                    name = name,
                    modifier = Modifier.size(112.dp).clip(CircleShape).background(c.bg),
                    letterColor = ink,
                    letterSize = 52.sp
                )
                Spacer(Modifier.width(30.dp))
                Column {
                    Text("个人资料", color = sub, fontSize = 24.sp)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        name,
                        color = ink,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(line))

            // 游玩记录摘要
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 44.dp, vertical = 18.dp)
            ) {
                Text("游玩记录", color = sub, fontSize = 22.sp)
                Spacer(Modifier.height(6.dp))
                Text("累计游玩 $playTotal", color = ink, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                recentLines.forEach { lineText ->
                    Spacer(Modifier.height(4.dp))
                    Text(lineText, color = sub, fontSize = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(line))

            ProfileRow(0, "重命名", name, index, angle, ink, sub, line) { onPick(0) }
            ProfileRow(1, "更换头像", avatarSummary(avatarPath), index, angle, ink, sub, line) { onPick(1) }
            ProfileRow(2, "查看全部游玩统计", "", index, angle, ink, sub, line) { onPick(2) }
            ProfileRow(3, "取消", "", index, angle, ink, sub, line) { onPick(3) }
        }
    }
}

@Composable
private fun ProfileRow(
    row: Int,
    label: String,
    value: String,
    index: Int,
    angle: Float,
    ink: Color,
    sub: Color,
    line: Color,
    onClick: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().height(92.dp).padding(horizontal = 10.dp)) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    if (index == row) {
                        drawRoundRect(
                            brush = sweepBrush(size.width, size.height, angle),
                            cornerRadius = CornerRadius(10.dp.toPx()),
                            style = Stroke(4.dp.toPx())
                        )
                    }
                }
                .clip(RoundedCornerShape(10.dp))
                .clickable { onClick() }
                .padding(horizontal = 34.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = ink, fontSize = 30.sp)
                Spacer(Modifier.weight(1f))
                if (value.isNotBlank()) {
                    Text(
                        value,
                        color = sub,
                        fontSize = 22.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).padding(horizontal = 10.dp).background(line))
}
