package app.droidhand.launcher.ui

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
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
    val shell = c.surface
    val ink = c.text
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
            Row(
                Modifier.fillMaxWidth().height(350.dp).padding(horizontal = 56.dp, vertical = 44.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(236.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFE0E0E0)),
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
                        Text(app?.label?.take(1) ?: "▼", color = Color(0xFF8A8A8A), fontSize = 76.sp)
                    }
                }
                Spacer(Modifier.width(48.dp))
                Column {
                    Text("注意：将卸载本软件。", color = warn, fontSize = 30.sp, fontWeight = dhW(FontWeight.Medium))
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "「${app?.label ?: "此软件"}」会从这台设备上删除，软件本身连同它的全部数据、存档和设置一起消失，此操作无法恢复。",
                        color = sub,
                        fontSize = 25.sp,
                        lineHeight = 36.sp
                    )
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(line))

            Row(Modifier.fillMaxWidth().height(112.dp)) {
                ConfirmButton("取消", index == 0, angle, blue) { onPick(0) }
                Box(Modifier.width(1.dp).height(112.dp).background(line))
                ConfirmButton("卸载", index == 1, angle, warn) { onPick(1) }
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
