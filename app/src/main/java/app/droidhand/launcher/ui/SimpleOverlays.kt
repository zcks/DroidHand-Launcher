package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    DialogShell(
        width = DWidth.dialog,
        contentPadding = PaddingValues(horizontal = 56.dp, vertical = 44.dp),
    ) {
        Text(title, color = c.text, fontSize = DType.title, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(20.dp))
        Text(message, color = c.sub, fontSize = DType.body, lineHeight = 36.sp)
        Spacer(Modifier.height(28.dp))
        DialogButtons(
            labels = listOf("好"),
            selected = -1,
            angle = 0f,
            primaryIndex = 0,
            onPick = { onClose() },
        )
        Spacer(Modifier.height(18.dp))
        HintRow(
            hints = listOf(
                HintAction("A", "好", onClick = onClose),
                HintAction("B", "关闭", onClick = onClose),
            ),
            modifier = Modifier.fillMaxWidth(),
            gap = 26.dp,
        )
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
    DialogShell(
        width = DWidth.dialog,
        contentPadding = PaddingValues(horizontal = 56.dp, vertical = 44.dp),
    ) {
        Text("还原存档", color = c.text, fontSize = DType.title, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(20.dp))
        Text(
            "将用 DroidHandSaves 里的备份「$backupName」覆盖「$gameName」现在的存档。请先退出游戏；覆盖后当前进度无法恢复。",
            color = c.sub, fontSize = DType.body, lineHeight = 36.sp
        )
        Spacer(Modifier.height(28.dp))
        DialogButtons(
            labels = listOf("取消", "还原"),
            selected = 1,
            angle = 0f,
            primaryIndex = 1,
            dangerIndex = 1,
            onPick = { i -> if (i == 1) onConfirm() else onCancel() },
        )
        Spacer(Modifier.height(18.dp))
        HintRow(
            hints = listOf(
                HintAction("A", "还原", onClick = onConfirm),
                HintAction("B", "取消", onClick = onCancel),
            ),
            modifier = Modifier.fillMaxWidth(),
            gap = 26.dp,
        )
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
    DialogShell(
        width = DWidth.dialog,
        contentPadding = PaddingValues(horizontal = 56.dp, vertical = 44.dp),
    ) {
        Text(title, color = c.text, fontSize = DType.title, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(20.dp))
        Text(message, color = c.sub, fontSize = DType.body, lineHeight = 36.sp)
        Spacer(Modifier.height(28.dp))
        DialogButtons(
            labels = listOf(cancelLabel, confirmLabel),
            selected = selected,
            angle = 0f,
            primaryIndex = 1,
            dangerIndex = if (danger) 1 else -1,
            onPick = { i -> if (i == 1) onConfirm() else onCancel() },
        )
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
    val danger = c.danger
    val comboIdx = when (target) {
        app.droidhand.launcher.data.ShortcutSlots.COMBO1 -> 1
        app.droidhand.launcher.data.ShortcutSlots.COMBO2 -> 2
        else -> 0
    }
    val isQuick = target == app.droidhand.launcher.data.QuickCombo.TARGET_QUICK
    val action = when {
        comboIdx > 0 -> "组合键 $comboIdx"
        isQuick -> "呼出快速设置"
        else -> "呼出 Steam 菜单（串流中）"
    }
    val preset = when {
        comboIdx > 0 -> "自定义组合键（录制后在「快捷入口」选择触发的动作）"
        isQuick -> "M2"
        else -> "M1（仅串流中）"
    }
    val live = if (pressed.isNotEmpty()) pressed else keys
    val shown = if (live.isEmpty()) "尚未录制" else app.droidhand.launcher.data.QuickCombo.format(live)
    val risky = app.droidhand.launcher.data.QuickCombo.riskyKeys(keys)
    DialogShell(
        width = DWidth.sheet,
        contentPadding = PaddingValues(horizontal = 52.dp, vertical = 38.dp),
    ) {
        Text("自定义组合键 · $action", color = c.text, fontSize = DType.title, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Text(
            if (comboIdx > 0) "$preset。录制后请在「快捷入口 → 组合键 $comboIdx 动作」选择触发动作。"
            else "预设：$preset；设置自定义组合键后该预设按键恢复原键值（不再拦截），清除自定义即恢复。默认未设置。",
            color = c.sub, fontSize = DType.bodySm,
        )
        Spacer(Modifier.height(18.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(DRadius.m))
                .background(c.pill)
                .padding(horizontal = 24.dp, vertical = 18.dp)
        ) {
            Text(
                if (live.isEmpty()) "当前录入：尚未录制" else "当前录入：$shown",
                color = c.name, fontSize = DType.title, fontWeight = FontWeight.Medium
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
                .clip(RoundedCornerShape(DRadius.m))
                .background(danger.copy(alpha = 0.08f))
                .padding(horizontal = 22.dp, vertical = 14.dp)
        ) {
            Text("风险说明", color = danger, fontSize = 26.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Text(
                "• 组合键只用于呼出菜单，不会拦截单个按键：只按其中一个键时，该键仍会传给游戏或宿主。",
                color = c.sub, fontSize = DType.bodySm, lineHeight = 32.sp
            )
            Text(
                "• X / Y / L3 / R3 / START / SELECT 在部分机型上可能被系统补发确认 / 返回 / 菜单事件，存在误触风险；建议优先用 L1 / R1 / L2 / R2。",
                color = c.sub, fontSize = DType.bodySm, lineHeight = 32.sp
            )
            if (risky.isNotEmpty()) {
                Text(
                    "• 当前组合包含：${app.droidhand.launcher.data.QuickCombo.format(risky)}，存在误触风险。",
                    color = danger, fontSize = DType.bodySm, lineHeight = 32.sp, fontWeight = FontWeight.Medium
                )
            }
            Text(
                "• 全局生效需要开启无障碍服务；两组自定义组合键不能相同；未绑定动作时不会触发任何操作。",
                color = c.sub, fontSize = DType.bodySm, lineHeight = 32.sp
            )
        }
        Spacer(Modifier.height(24.dp))
        DialogButtons(
            labels = listOf("清除自定义", "取消", "保存"),
            selected = 2,
            angle = 0f,
            primaryIndex = 2,
            dangerIndex = 0,
            onPick = { i ->
                when (i) {
                    0 -> onClear()
                    1 -> onCancel()
                    else -> onSave()
                }
            },
        )
        Spacer(Modifier.height(16.dp))
        HintRow(
            hints = listOf(
                HintAction("A", "保存", onClick = onSave),
                HintAction("B", "取消", onClick = onCancel),
                HintAction("X", "清除", onClick = onClear),
            ),
            modifier = Modifier.fillMaxWidth(),
            gap = 26.dp,
        )
    }
}
