package app.droidhand.launcher.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.Settings

/** 设备诊断页：掌机数据 / DroidHand 数据 / 自检 / 行为日志；A 一键上传到云端。 */
@Composable
internal fun DiagScreen(
    settings: Settings,
    diagUi: DiagUiState,
    ctrl: DiagController,
    scrollState: ScrollState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalDroidHand.current
    val tab = diagUi.tab.value.coerceIn(0, DIAG_TAB_COUNT - 1)
    val snap = diagUi.snapshot.value
    val body = when (tab) {
        0 -> snap?.deviceText
        1 -> snap?.droidhandText
        2 -> snap?.selfcheckText
        else -> snap?.eventsText
    }.orEmpty().ifBlank {
        when {
            diagUi.uploading.value -> "正在采集并上传诊断数据…"
            diagUi.loading.value -> "正在采集掌机与 DroidHand 数据…"
            else -> "暂无数据"
        }
    }

    LaunchedEffect(tab) {
        scrollState.scrollTo(0)
    }

    Column(modifier.fillMaxSize()) {
        // 页眉
        Box(Modifier.fillMaxWidth().height(127.dp)) {
            Box(
                Modifier.padding(start = 70.dp, top = 52.dp).size(78.dp).clip(CircleShape)
                    .background(c.surface)
                    .clickable { onBack() },
                contentAlignment = Alignment.Center,
            ) { Text("‹", color = c.text, fontSize = 44.sp, fontWeight = FontWeight.Light) }
            Column(Modifier.padding(start = 190.dp, top = 44.dp, end = 70.dp)) {
                Text("设备诊断", color = c.text, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "采集掌机 + DroidHand 数据 · 上传到 droidhand.lifang.bond 后自动回传 NAS 诊断目录" +
                        " · 诊断日志${if (settings.diagEnabled) "开" else "关"}",
                    color = c.sub, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))

        // 页签
        Row(
            Modifier.fillMaxWidth().padding(start = 70.dp, end = 70.dp, top = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DIAG_TAB_TITLES.forEachIndexed { i, title ->
                val on = i == tab
                val shape = RoundedCornerShape(14.dp)
                Box(
                    Modifier.weight(1f).height(58.dp).clip(shape)
                        .background(if (on) c.selectFill else c.surface)
                        .border(1.dp, if (on) c.name else c.divider, shape)
                        .clickable { ctrl.setTab(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        title,
                        color = if (on) c.name else c.sub,
                        fontSize = 22.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        // 正文（可滚动）
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(start = 70.dp, end = 70.dp, top = 18.dp),
        ) {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp))
                    .background(c.surface)
                    .border(1.dp, c.divider, RoundedCornerShape(20.dp))
                    .verticalScroll(scrollState)
                    .padding(horizontal = 30.dp, vertical = 24.dp),
            ) {
                Text(
                    body,
                    color = c.text,
                    fontSize = 20.sp,
                    lineHeight = 32.sp,
                )
            }
        }

        // 底部：状态 + 上传按钮 + 键位提示
        Column(Modifier.fillMaxWidth().padding(start = 70.dp, end = 70.dp, top = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                val statusText = diagUi.status.value.ifBlank {
                    if (settings.diagLastId.isNotBlank()) "最近上传编号：${settings.diagLastId}" else "上传后显示诊断编号；本机日志仅含元数据"
                }
                Text(
                    statusText,
                    color = if (diagUi.uploading.value) c.name else c.sub,
                    fontSize = 18.sp,
                    lineHeight = 26.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val shape = RoundedCornerShape(999.dp)
                Box(
                    Modifier.height(54.dp).clip(shape)
                        .background(if (diagUi.uploading.value) c.chipBg else c.name)
                        .border(1.dp, c.name, shape)
                        .clickable(enabled = !diagUi.uploading.value) { ctrl.upload() }
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (diagUi.uploading.value) "正在上传…" else "上传诊断数据",
                        color = c.onAccent,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            HintRow(
                hints = listOf(
                    HintAction("◀▶", "切换页签"),
                    HintAction("▲▼", "滚动"),
                    HintAction("A", "上传诊断数据", onClick = { ctrl.upload() }),
                    HintAction("B", "返回", onClick = onBack),
                ),
                modifier = Modifier.fillMaxWidth(),
                gap = 24.dp,
            )
        }
        Spacer(Modifier.height(14.dp))
    }
}
