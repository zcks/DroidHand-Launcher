package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    DialogShell(width = DWidth.dialog) {
        // 头部：头像预览 + 当前昵称
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 44.dp, vertical = 32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarImage(
                avatar = avatarPath,
                name = name,
                modifier = Modifier.size(112.dp).clip(CircleShape).background(c.bg),
                letterColor = c.text,
                letterSize = 52.sp
            )
            Spacer(Modifier.width(30.dp))
            Column {
                Text("个人资料", color = c.sub, fontSize = DType.body)
                Spacer(Modifier.height(10.dp))
                Text(
                    name,
                    color = c.text,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        DhDivider(Modifier.padding(horizontal = 24.dp))

        // 游玩记录摘要
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 44.dp, vertical = 18.dp)
        ) {
            Text("游玩记录", color = c.sub, fontSize = DType.bodySm)
            Spacer(Modifier.height(6.dp))
            Text("累计游玩 $playTotal", color = c.text, fontSize = 26.sp, fontWeight = FontWeight.Medium)
            recentLines.forEach { lineText ->
                Spacer(Modifier.height(4.dp))
                Text(lineText, color = c.sub, fontSize = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        DhDivider(Modifier.padding(horizontal = 24.dp))

        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            ProfileRow(0, "重命名", name, index, angle) { onPick(0) }
            ProfileRow(1, "更换头像", avatarSummary(avatarPath), index, angle) { onPick(1) }
            ProfileRow(2, "查看全部游玩统计", "", index, angle) { onPick(2) }
            ProfileRow(3, "取消", "", index, angle) { onPick(3) }
        }
        Spacer(Modifier.height(12.dp))
        HintRow(
            hints = listOf(
                HintAction("▲▼", "选择"),
                HintAction("A", "确定", onClick = { onPick(index.coerceIn(0, 3)) }),
                HintAction("B", "取消", onClick = { onPick(3) }),
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 34.dp),
            gap = 26.dp,
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun ProfileRow(
    row: Int,
    label: String,
    value: String,
    index: Int,
    angle: Float,
    onClick: () -> Unit,
) {
    val c = LocalDroidHand.current
    Column {
        DhRow(
            label = label,
            value = value.ifBlank { null },
            selected = index == row,
            angle = angle,
            height = 92.dp,
            labelSize = 30.sp,
            valueSize = 22.sp,
            modifier = Modifier.padding(horizontal = 0.dp),
            onClick = onClick,
        )
        if (row < 3) {
            DhDivider(Modifier.padding(horizontal = 22.dp))
        }
        if (row == 0) Spacer(Modifier.height(2.dp))
        if (row == 1) Spacer(Modifier.height(2.dp))
    }
}
