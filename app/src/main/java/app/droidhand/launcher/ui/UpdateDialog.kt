package app.droidhand.launcher.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * dock「商店」点开后的自更新弹框：检查中 / 有新版本 / 已是最新 / 下载中 / 需要装未知来源权限。
 * 只负责画，按键由 App.kt 的 handleKey 统一分发（和其他弹层一致）。
 */
@Composable
fun UpdateDialog(
    title: String,
    body: String,
    progress: Int?,
    labels: List<String>,
    sel: Int,
    /** 正文滚动位置：说明可能很长（多个版本的更新日志），由调用方配合 ▲▼ 按键滚动。 */
    scroll: ScrollState = rememberScrollState(),
    onClose: (() -> Unit)? = null,
    onPick: (Int) -> Unit,
) {
    val angle = sweepAngle()
    val c = LocalDroidHand.current
    DialogShell(
        width = DWidth.dialog,
        contentPadding = PaddingValues(horizontal = 56.dp, vertical = 36.dp),
    ) {
        Text(title, color = c.text, fontSize = DType.title, fontWeight = FontWeight.Medium)
        if (body.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            // 版本说明/错误引导放全，不截断：超长时在限定高度内滚动，配 ▲▼ 提示。
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (progress != null) 280.dp else 360.dp)
                    .verticalScroll(scroll)
            ) {
                Text(body, color = c.sub, fontSize = 23.sp, lineHeight = 32.sp)
            }
            if (scroll.maxValue > 0) {
                Spacer(Modifier.height(8.dp))
                Text("▲▼ 滚动查看完整说明", color = c.sub, fontSize = 17.sp)
            }
        }
        if (progress != null) {
            Spacer(Modifier.height(24.dp))
            DhProgress(
                progress = progress.coerceIn(0, 100) / 100f,
                modifier = Modifier.fillMaxWidth(),
                height = 10.dp,
            )
            Spacer(Modifier.height(10.dp))
            Text("$progress%", color = c.sub, fontSize = DType.bodySm)
        }
        Spacer(Modifier.height(24.dp))
        DialogButtons(
            labels = labels,
            selected = sel,
            angle = angle,
            primaryIndex = 0,
            onPick = onPick,
        )
        // 只有一个按钮时（检查中 / 下载中 / 已是最新）不画键位提示条：按钮本身可点，A/B 都能操作。
        if (onClose != null && labels.size > 1) {
            Spacer(Modifier.height(14.dp))
            val hints = buildList {
                if (scroll.maxValue > 0) add(HintAction("▲▼", "滚动"))
                add(HintAction("◀▶", "选择"))
                add(HintAction("A", "确定", onClick = { onPick(sel) }))
                add(HintAction("B", "关闭", onClick = onClose))
            }
            HintRow(
                hints = hints,
                modifier = Modifier.fillMaxWidth(),
                gap = 26.dp,
            )
        }
    }
}
