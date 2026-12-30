package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.droidhand.launcher.data.DetailPart
import app.droidhand.launcher.data.FrontendExport
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.Nup
import java.io.File

/**
 * What the dump actually holds: the base, the updates it carries, and the add-ons — the things the
 * 软件信息页所展示的结构一致。容器里的包和文件夹里的零散
 * 更新/DLC 都归一成 [DetailPart]；零散文件多一行路径。
 */
@Composable
fun GameDetailScreen(
    entry: GameEntry,
    cover: String?,
    parts: List<DetailPart>,
    scanning: Boolean,
    selected: Int,
    onSelect: (Int) -> Unit = {},
    onBack: () -> Unit = {},
    hostLabel: String = entry.host.label,
) {
    val c = LocalDroidHand.current
    val angle = sweepAngle()
    val state = rememberLazyListState()
    LaunchedEffect(selected, parts.size) {
        if (parts.isNotEmpty()) {
            state.animateScrollToItem(selected.coerceIn(0, parts.lastIndex))
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 64.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("游戏详情", color = c.text, fontSize = 38.sp, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 64.dp).height(2.dp).background(c.divider))

        Row(Modifier.fillMaxWidth().padding(48.dp)) {
            Box(
                Modifier
                    .size(220.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.surface)
            ) {
                val file = cover?.let { File(it) }
                if (file != null && file.isFile) {
                    AsyncImage(
                        model = file,
                        contentDescription = entry.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(36.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name,
                    color = c.text,
                    fontSize = DType.display,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(14.dp))
                val facts = listOfNotNull(
                    entry.titleId?.let { "标题 ID  $it" },
                    entry.version?.let { "版本  v$it" },
                    hostLabel,
                    when (entry.readyState) {
                        FrontendExport.State.READY -> "准备状态  已准备"
                        FrontendExport.State.PREPARING -> "准备状态  准备中"
                        FrontendExport.State.NEEDS_SETUP -> "准备状态  需要先在宿主里准备"
                        FrontendExport.State.UNKNOWN -> null
                    },
                    sizeText(entry.sizeBytes),
                )
                for (f in facts) {
                    Text(f, color = c.sub, fontSize = DType.bodySm)
                    Spacer(Modifier.height(6.dp))
                }
            }
        }

        Text(
            "这个游戏有 ${parts.size} 个包（含容器内与零散文件）",
            color = c.sub,
            fontSize = DType.bodySm,
            modifier = Modifier.padding(start = 64.dp, bottom = 8.dp)
        )

        if (parts.isEmpty()) {
            DhEmptyState(
                title = when {
                    scanning -> "正在读取包信息…"
                    entry.path.lowercase().endsWith(".nsp") -> "零售 .nsp：包表读不出来"
                    else -> "读不出包信息"
                },
                message = if (!scanning && entry.path.lowercase().endsWith(".nsp"))
                    "包表在加密区里，本地读不出来（游戏能玩，只是列不出更新和 DLC）" else null,
                glyph = Glyph.BAG,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
        LazyColumn(
            state = state,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 64.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(parts.size) { i ->
                val part = parts[i]
                val isSel = i == selected
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(DRadius.m))
                        .background(if (isSel) c.surface else androidx.compose.ui.graphics.Color.Transparent)
                        .dhSweepBorder(isSel, angle, radius = 12.dp, stroke = 3.dp, inset = 1.dp)
                        .clickable { onSelect(i) }
                        .padding(horizontal = 24.dp, vertical = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .width(150.dp)
                                .clip(RoundedCornerShape(DRadius.s))
                                .background(c.surface)
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(kindName(part.kind), color = c.title, fontSize = 20.sp)
                        }
                        Spacer(Modifier.width(24.dp))
                        Text(
                            part.titleId ?: "—",
                            color = c.sub,
                            fontSize = 20.sp
                        )
                        if (part.standalone) {
                            Spacer(Modifier.width(12.dp))
                            Text("可独立启动", color = c.sub, fontSize = DType.caption)
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            part.versionText?.let { "v$it" } ?: "—",
                            color = c.text,
                            fontSize = DType.bodySm
                        )
                        Spacer(Modifier.width(40.dp))
                        Text(sizeText(part.size), color = c.sub, fontSize = 20.sp)
                    }
                    // 零散文件：多一行路径（容器内的包没有），文件名截短放前缀。
                    if (part.path != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            part.path,
                            color = c.sub,
                            fontSize = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        }

        HintBar(hints = listOf(HintAction("B", "返回", onClick = onBack)))
    }
}

private fun kindName(kind: Int): String = when (kind) {
    Nup.BASE -> "本体"
    Nup.UPDATE -> "更新"
    else -> "追加内容"
}

private fun sizeText(bytes: Long): String {
    if (bytes <= 0) return "—"
    val gb = bytes / 1024.0 / 1024.0 / 1024.0
    return if (gb >= 1.0) "%.2f GB".format(gb) else "%.0f MB".format(bytes / 1024.0 / 1024.0)
}
