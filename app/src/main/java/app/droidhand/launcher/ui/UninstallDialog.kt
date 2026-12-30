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
 * 数据管理 → 卸载软件. This ROM's system uninstaller loses the package URI when launched by
 * command line, and we already hold the confirm-dialog pattern, so the uninstall runs through
 * root `pm uninstall` behind this dialog instead. 取消 starts focused: deleting a whole app must
 * never be one accidental A press away.
 */
@Composable
fun UninstallDialog(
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
                Text("注意：将卸载本软件。", color = c.danger, fontSize = 30.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(16.dp))
                Text(
                    "「${app?.label ?: "此软件"}」会从这台设备上删除，软件本身连同它的全部数据、存档和设置一起消失，此操作无法恢复。",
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
            labels = listOf("取消", "卸载"),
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
