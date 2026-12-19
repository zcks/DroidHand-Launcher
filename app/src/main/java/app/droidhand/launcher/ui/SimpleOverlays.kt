package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 1.0.289：通用提示弹窗（页面内画，不走独立窗口，手柄按键由 App.handleKey 直接处理）。 */
@Composable
fun NoticeOverlay(
    title: String,
    message: String,
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(980.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(c.surface)
                .padding(horizontal = 56.dp, vertical = 44.dp)
        ) {
            Text(title, color = c.text, fontSize = 34.sp, fontWeight = dhW(FontWeight.Medium))
            Spacer(Modifier.height(20.dp))
            Text(message, color = c.sub, fontSize = 24.sp, lineHeight = 36.sp)
            Spacer(Modifier.height(28.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.name)
                        .clickable { onClose() }
                        .padding(horizontal = 40.dp, vertical = 14.dp)
                ) {
                    Text("好", color = Color.White, fontSize = 26.sp, fontWeight = dhW(FontWeight.Medium))
                }
            }
        }
    }
}

/** 1.0.289：存档还原确认弹窗。 */
@Composable
fun SaveRestoreOverlay(
    gameName: String,
    backupName: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = LocalDroidHand.current
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(980.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(c.surface)
                .padding(horizontal = 56.dp, vertical = 44.dp)
        ) {
            Text("还原存档", color = c.text, fontSize = 34.sp, fontWeight = dhW(FontWeight.Medium))
            Spacer(Modifier.height(20.dp))
            Text(
                "将用 DroidHandSaves 里的备份「$backupName」覆盖「$gameName」现在的存档。请先退出游戏；覆盖后当前进度无法恢复。",
                color = c.sub, fontSize = 24.sp, lineHeight = 36.sp
            )
            Spacer(Modifier.height(28.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.divider)
                        .clickable { onCancel() }
                        .padding(horizontal = 36.dp, vertical = 14.dp)
                ) {
                    Text("取消", color = c.text, fontSize = 26.sp)
                }
                Spacer(Modifier.width(20.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFD0453F))
                        .clickable { onConfirm() }
                        .padding(horizontal = 36.dp, vertical = 14.dp)
                ) {
                    Text("还原", color = Color.White, fontSize = 26.sp, fontWeight = dhW(FontWeight.Medium))
                }
            }
        }
    }
}

/** 通用确认弹窗（站内画，不走独立窗口；手柄按键由 App.dispatchKey 独占处理：A 确认 / B 取消）。 */
@Composable
fun ConfirmOverlay(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    cancelLabel: String = "取消",
    danger: Boolean = false,
) {
    val c = LocalDroidHand.current
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(980.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(c.surface)
                .padding(horizontal = 56.dp, vertical = 44.dp)
        ) {
            Text(title, color = c.text, fontSize = 34.sp, fontWeight = dhW(FontWeight.Medium))
            Spacer(Modifier.height(20.dp))
            Text(message, color = c.sub, fontSize = 24.sp, lineHeight = 36.sp)
            Spacer(Modifier.height(28.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.divider)
                        .clickable { onCancel() }
                        .padding(horizontal = 36.dp, vertical = 14.dp)
                ) {
                    Text(cancelLabel, color = c.text, fontSize = 26.sp)
                }
                Spacer(Modifier.width(20.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (danger) Color(0xFFD0453F) else c.name)
                        .clickable { onConfirm() }
                        .padding(horizontal = 36.dp, vertical = 14.dp)
                ) {
                    Text(confirmLabel, color = Color.White, fontSize = 26.sp, fontWeight = dhW(FontWeight.Medium))
                }
            }
        }
    }
}
