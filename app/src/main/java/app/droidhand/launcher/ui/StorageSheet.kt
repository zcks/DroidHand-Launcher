package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.StorageItem
import app.droidhand.launcher.data.StorageReport
import app.droidhand.launcher.data.StorageUsage

/**
 * 存储与数据弹层（设置 → 宿主与数据 → 存储与数据）。
 *
 * 纯展示、不处理硬件按键：▲▼ 选行 / A 清理 / B 关闭由 App.kt 的 dispatchKey 处理；
 * 本组件只把点按/确认回调 [onPick]、关闭回调 [onClose] 交给调用方，
 * 是否可清、清哪一项由调用方决定。视觉与 InfoOverlays 里的弹层一致：
 * 全屏 0xCC000000 遮罩 + blockTouches() + 居中圆角卡片（1240 宽、22 圆角、24 内边距）。
 */
@Composable
fun StorageSheet(
    report: StorageReport,
    sel: Int,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    val items = report.items
    // sel 来自调用方，越界时兜底到第 0 行，避免空列表/越界把选中态画丢。
    val selected = sel.coerceIn(0, items.lastIndex.coerceAtLeast(0))
    val selClearable = items.getOrNull(selected)?.clearable == true
    // 「已用」按整块内部存储算：总容量 - 可用（appBytes / romBytes 只是其中两类去向）。
    val usedBytes = (report.totalBytes - report.freeBytes).coerceAtLeast(0L)
    val usedFrac = if (report.totalBytes > 0L) {
        (usedBytes.toFloat() / report.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    SheetShell {
        // 标题 + 右侧内部存储摘要。
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text("存储与数据", color = c.text, fontSize = 30.sp, fontWeight = dhW(FontWeight.Medium))
            Spacer(Modifier.weight(1f))
            Text("内部存储", color = c.sub, fontSize = 20.sp)
            Spacer(Modifier.width(12.dp))
            Text(
                "已用 ${StorageUsage.fmtBytes(usedBytes)} / 共 ${StorageUsage.fmtBytes(report.totalBytes)} · 可用 ${StorageUsage.fmtBytes(report.freeBytes)}",
                color = c.sub,
                fontSize = 20.sp,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(14.dp))

        // 已用占比条：高 8dp、圆角 4dp，轨道 divider、填充 name。
        Box(
            Modifier.fillMaxWidth().height(8.dp)
                .clip(RoundedCornerShape(4.dp)).background(c.divider),
        ) {
            if (usedFrac > 0f) {
                Box(
                    Modifier.fillMaxWidth(usedFrac).height(8.dp)
                        .clip(RoundedCornerShape(4.dp)).background(c.name),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "游戏文件占 ${StorageUsage.fmtBytes(report.romBytes)}（${report.romCount} 款），其余为启动器数据与缓存",
            color = c.sub,
            fontSize = 18.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(14.dp))

        // 固定 6 行（covers / steamart / icons / logs / roms / app），不滚动。
        items.forEachIndexed { i, item ->
            StorageRow(item = item, selected = i == selected, onClick = { onPick(i) })
            if (i != items.lastIndex) Spacer(Modifier.height(6.dp))
        }
        Spacer(Modifier.height(14.dp))

        // 右下角按键提示；A 仅在选中可清理行时可点/可清理，B 提示与 onClose 绑定（触摸也能关）。
        HintRow(
            hints = listOf(
                HintAction("▲▼", "选择"),
                HintAction(
                    "A",
                    "清理选中项",
                    onClick = if (selClearable) {
                        { onPick(selected) }
                    } else {
                        null
                    },
                    enabled = selClearable,
                ),
                HintAction("B", "关闭", onClick = onClose),
            ),
            modifier = Modifier.fillMaxWidth(),
            gap = 26.dp,
        )
    }
}

/** 本文件的弹层外壳：与 InfoOverlays.OverlayCard 同款（那个是 private，不能跨文件调用）。 */
@Composable
private fun SheetShell(content: @Composable () -> Unit) {
    val c = LocalDroidHand.current
    Box(
        Modifier.fillMaxSize().background(Color(0xCC000000)).blockTouches().padding(70.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(1240.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(c.bg)
                .border(1.dp, c.divider, RoundedCornerShape(22.dp))
                .padding(24.dp),
        ) {
            content()
        }
    }
}

/** 一行：左标题 25sp Medium + 下方 detail 18sp sub；右大小 26sp Medium + 胶囊标签。 */
@Composable
private fun StorageRow(
    item: StorageItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = LocalDroidHand.current
    Row(
        Modifier
            .fillMaxWidth()
            // 58dp 是基准行高；字体缩放拉大时按内容长高，仍能一屏放下。
            .heightIn(min = 58.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.surface)
            .then(if (selected) Modifier.background(c.name.copy(alpha = 0.12f)) else Modifier)
            .then(if (selected) Modifier.border(2.dp, c.name, RoundedCornerShape(12.dp)) else Modifier)
            .clickable { onClick() }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                color = c.text,
                fontSize = 25.sp,
                fontWeight = dhW(FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                item.detail,
                color = c.sub,
                fontSize = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(16.dp))
        Text(
            StorageUsage.fmtBytes(item.bytes),
            color = c.text,
            fontSize = 26.sp,
            fontWeight = dhW(FontWeight.Medium),
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(150.dp),
        )
        Spacer(Modifier.width(14.dp))
        StorageTag(clearable = item.clearable)
    }
}

/** 行尾标签：可清理 = 蓝色胶囊「可清理」；不可清理 = 灰色「仅统计」，宽度一致让大小列对齐。 */
@Composable
private fun StorageTag(clearable: Boolean) {
    val c = LocalDroidHand.current
    if (clearable) {
        Box(
            Modifier.height(30.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(c.name.copy(alpha = 0.14f))
                .border(1.dp, c.name.copy(alpha = 0.6f), RoundedCornerShape(15.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "可清理",
                color = c.name,
                fontSize = 17.sp,
                fontWeight = dhW(FontWeight.Medium),
                maxLines = 1,
            )
        }
    } else {
        Box(
            Modifier.height(30.dp).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("仅统计", color = c.sub, fontSize = 17.sp, maxLines = 1)
        }
    }
}
