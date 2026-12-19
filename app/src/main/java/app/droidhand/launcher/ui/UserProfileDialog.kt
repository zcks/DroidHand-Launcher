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
 * 点击头像或 设置 → 当前用户 弹出的小卡片：重命名 / 更换头像 / 删除用户 / 取消。
 *
 * 数据层是 Store 的 users/profile 快照：名称和头像会跟着配置一起写进 SharedPreferences，
 * 也就能被 设置 → 配置备份 导出/导入带走（v1.0.267 起多用户的选人弹层 [UserSheet] 已恢复；
 * 这里管当前用户本身，切换/新增走选人弹层）。
 * [canDelete] 为 false（只剩一个用户）时不显示「删除用户」行，末尾仍是「取消」。
 * 行号即 onPick 的入参：0 重命名 / 1 更换头像 / 2 删除用户（仅 canDelete）/ 最后一行取消。
 *
 * 键盘：上下移动焦点，A 触发当前行，B 关闭。
 */
@Composable
fun UserProfileDialog(
    name: String,
    avatarPath: String?,
    index: Int,
    canDelete: Boolean = true,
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
                .width(880.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(shell)
        ) {
            // 头部：头像预览 + 当前昵称
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 44.dp, vertical = 34.dp),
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
                    Text("当前用户", color = sub, fontSize = 24.sp)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        name,
                        color = ink,
                        fontSize = 36.sp,
                        fontWeight = dhW(FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(line))

            ProfileRow(0, "重命名", name, index, angle, ink, sub, line) { onPick(0) }
            ProfileRow(1, "更换头像", avatarSummary(avatarPath), index, angle, ink, sub, line) { onPick(1) }
            if (canDelete) {
                ProfileRow(2, "删除用户", "私人数据一并删除", index, angle, ink, sub, line) { onPick(2) }
                ProfileRow(3, "取消", "", index, angle, ink, sub, line) { onPick(3) }
            } else {
                ProfileRow(2, "取消", "", index, angle, ink, sub, line) { onPick(2) }
            }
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
    Box(Modifier.fillMaxWidth().height(112.dp).padding(horizontal = 10.dp)) {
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
                Text(label, color = ink, fontSize = 32.sp)
                Spacer(Modifier.weight(1f))
                if (value.isNotBlank()) {
                    Text(
                        value,
                        color = sub,
                        fontSize = 24.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).padding(horizontal = 10.dp).background(line))
}
