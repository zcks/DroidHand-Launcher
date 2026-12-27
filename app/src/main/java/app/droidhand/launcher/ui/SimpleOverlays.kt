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
            Text(title, color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Medium)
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
                    Text("好", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Medium)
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
            Text("还原存档", color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Medium)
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
                    Text("还原", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/** 通用确认弹窗（站内画，不走独立窗口；手柄按键由 App.dispatchKey 独占处理：左右选取消/确认，A 执行 / B 取消）。 */
@Composable
fun ConfirmOverlay(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    cancelLabel: String = "取消",
    danger: Boolean = false,
    selected: Int = 0,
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
            Text(title, color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(20.dp))
            Text(message, color = c.sub, fontSize = 24.sp, lineHeight = 36.sp)
            Spacer(Modifier.height(28.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected == 0) c.name else c.divider)
                        .clickable { onCancel() }
                        .padding(horizontal = 36.dp, vertical = 14.dp)
                ) {
                    Text(cancelLabel, color = if (selected == 0) Color.White else c.text, fontSize = 26.sp)
                }
                Spacer(Modifier.width(20.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            when {
                                selected == 1 && danger -> Color(0xFFD0453F)
                                selected == 1 -> c.name
                                danger -> Color(0xFFD0453F).copy(alpha = 0.55f)
                                else -> c.name.copy(alpha = 0.45f)
                            }
                        )
                        .clickable { onConfirm() }
                        .padding(horizontal = 36.dp, vertical = 14.dp)
                ) {
                    Text(confirmLabel, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/** 自定义呼出组合键录制弹层：A 保存 / B 取消 / X 清除；同时按住 2~3 个键录入。 */
@Composable
fun ComboCaptureOverlay(
    target: String,
    keys: List<Int>,
    pressed: List<Int>,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = LocalDroidHand.current
    val danger = Color(0xFFD0453F)
    val isQuick = target == app.droidhand.launcher.data.QuickCombo.TARGET_QUICK
    val action = if (isQuick) "呼出快速设置" else "呼出 Steam 菜单（串流中）"
    val preset = if (isQuick) "M2" else "M1（仅串流中）"
    val live = if (pressed.isNotEmpty()) pressed else keys
    val shown = if (live.isEmpty()) "尚未录制" else app.droidhand.launcher.data.QuickCombo.format(live)
    val risky = app.droidhand.launcher.data.QuickCombo.riskyKeys(keys)
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(1100.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(c.surface)
                .padding(horizontal = 52.dp, vertical = 38.dp)
        ) {
            Text("自定义组合键 · $action", color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Text("预设：$preset；设置自定义组合键后该预设按键恢复原键值（不再拦截），清除自定义即恢复。默认未设置。", color = c.sub, fontSize = 22.sp)
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.divider.copy(alpha = 0.35f))
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            ) {
                Text(
                    if (live.isEmpty()) "当前录入：尚未录制" else "当前录入：$shown",
                    color = c.name, fontSize = 32.sp, fontWeight = FontWeight.Medium
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "同时按住 2~3 个键即可录入（A / B / X 只用于保存 / 取消 / 清除，不计入组合）。",
                color = c.sub, fontSize = 23.sp, lineHeight = 32.sp
            )
            Spacer(Modifier.height(18.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(danger.copy(alpha = 0.08f))
                    .padding(horizontal = 22.dp, vertical = 14.dp)
            ) {
                Text("风险说明", color = danger, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "• 组合键只用于呼出菜单，不会拦截单个按键：只按其中一个键时，该键仍会传给游戏或宿主。",
                    color = c.sub, fontSize = 22.sp, lineHeight = 32.sp
                )
                Text(
                    "• X / Y / L3 / R3 / START / SELECT 在部分机型上可能被系统补发确认 / 返回 / 菜单事件，存在误触风险；建议优先用 L1 / R1 / L2 / R2。",
                    color = c.sub, fontSize = 22.sp, lineHeight = 32.sp
                )
                if (risky.isNotEmpty()) {
                    Text(
                        "• 当前组合包含：${app.droidhand.launcher.data.QuickCombo.format(risky)}，存在误触风险。",
                        color = danger, fontSize = 22.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    "• 全局生效需要开启无障碍服务；两项自定义组合键不能相同；串流 Steam 菜单组合键仅在 Moonlight 串流中生效。",
                    color = c.sub, fontSize = 22.sp, lineHeight = 32.sp
                )
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(danger)
                        .clickable { onClear() }
                        .padding(horizontal = 30.dp, vertical = 14.dp)
                ) {
                    Text("清除自定义", color = Color.White, fontSize = 26.sp)
                }
                Spacer(Modifier.width(18.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.divider)
                        .clickable { onCancel() }
                        .padding(horizontal = 34.dp, vertical = 14.dp)
                ) {
                    Text("取消", color = c.text, fontSize = 26.sp)
                }
                Spacer(Modifier.width(18.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.name)
                        .clickable { onSave() }
                        .padding(horizontal = 40.dp, vertical = 14.dp)
                ) {
                    Text("保存", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
