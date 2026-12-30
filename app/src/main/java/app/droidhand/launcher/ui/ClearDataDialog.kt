package app.droidhand.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import app.droidhand.launcher.data.AppInfo

/**
 * 数据管理 → 清除数据. 清除前会先备份 external 数据目录与 files 下的 *save* 文件，`pm clear` 后再还原，
 * 但尽力而为、不保证全部存档都能保留；清除的是设置与登录状态。取消按钮默认聚焦——
 * 破坏性操作不能一次 A 误触。
 */
@Composable
fun ClearDataDialog(
    app: AppInfo?,
    index: Int,
    onPick: (Int) -> Unit,
) {
    val angle = sweepAngle()
    val c = LocalDroidHand.current
    DialogShell(
        width = DWidth.dialog,
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 36.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(236.dp).clip(RoundedCornerShape(14.dp)).background(c.placeholder),
                contentAlignment = Alignment.Center
            ) {
                val icon = try {
                    app?.icon?.toBitmap(236, 236)?.asImageBitmap()
                } catch (e: Exception) {
                    null
                }
                if (icon != null) {
                    Image(icon, contentDescription = app?.label, modifier = Modifier.size(236.dp))
                } else {
                    Text(app?.label?.take(1) ?: "▼", color = c.sub, fontSize = 76.sp)
                }
            }
            Spacer(Modifier.width(48.dp))
            Column(Modifier.weight(1f)) {
                Text("注意：将清除本软件的设置与登录状态。", color = c.danger, fontSize = 30.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(16.dp))
                Text(
                    "「${app?.label ?: "此软件"}」的设置和登录状态会被清除；清除前会尽力备份并还原文件名匹配 *save* 的存档，但不保证全部存档都能保留。此操作无法恢复。",
                    color = c.sub,
                    fontSize = 25.sp,
                    lineHeight = 36.sp
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        DhDivider()
        Spacer(Modifier.height(24.dp))
        DialogButtons(
            labels = listOf("取消", "清除数据"),
            selected = index,
            angle = angle,
            primaryIndex = 1,
            dangerIndex = 1,
            onPick = onPick,
        )
        Spacer(Modifier.height(16.dp))
        HintRow(
            hints = listOf(
                HintAction("◀▶", "选择"),
                HintAction("A", "确定", onClick = { onPick(index) }),
                HintAction("B", "取消", onClick = { onPick(0) }),
            ),
            modifier = Modifier.fillMaxWidth(),
            gap = 26.dp,
        )
    }
}
