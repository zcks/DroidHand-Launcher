package app.droidhand.launcher.ui

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.Settings
import java.io.File

/**
 * 资料库按 + 进入的软件主页管理页。
 * 标题在左上，封面在左，右侧四行选项，第一行负责添加 / 移除主页软件。
 */

// 该页跟随主题明暗，与软件信息保持一致。
// 跟随主题：深色主题下弹层变深（高亮块也换深蓝），浅色保持原样。
private val Ink: Color @Composable get() = LocalDroidHand.current.text
private val SubInk: Color @Composable get() = LocalDroidHand.current.sub
private val Line: Color @Composable get() = LocalDroidHand.current.divider
private val PageBg: Color @Composable get() = LocalDroidHand.current.surface
private val Card: Color @Composable get() = LocalDroidHand.current.surface
private val Highlight: Color @Composable get() =
    if (LocalDroidHand.current.dark) Color(0xFF2A3B52) else Color(0xFFDCEBFB)
private val Chevron: Color @Composable get() = LocalDroidHand.current.sub

/** The four rows, top to bottom. Row 0 is the one that actually does something. */
const val PIN_ROW_COUNT = 4

@Composable
fun PinToHomeScreen(
    item: LibItem,
    onHome: Boolean,
    statusLabel: String,
    rowIndex: Int,
    settings: Settings,
    onRow: (Int) -> Unit,
    onBack: () -> Unit = {},
    onConfirm: () -> Unit = {},
) {
    val rows = listOf(
        if (onHome) "从主屏幕移除" else "添加到主屏幕",
        "设置到其他设备（敬请期待）",
        "借出给家庭成员（敬请期待）",
        "软件选项",
    )

    Box(Modifier.fillMaxSize().background(PageBg)) {
        // Title + user, with the hairline underneath, exactly like the reference.
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 75.dp, end = 75.dp, top = 34.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    item.name,
                    color = Ink,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(26.dp))
            Box(Modifier.padding(start = 75.dp, end = 75.dp).height(1.5.dp).fillMaxWidth().background(Line))
        }

        Row(Modifier.fillMaxSize().padding(top = 140.dp)) {
            // 左侧：状态说明与封面卡片。
            Column(
                Modifier.width(960.dp).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(64.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DashedTileIcon()
                    Spacer(Modifier.width(16.dp))
                    Text(statusLabel, color = SubInk, fontSize = 26.sp)
                }
                Spacer(Modifier.height(40.dp))
                SoftwareCard(item, settings.covers[item.key])
            }

            // Right: the option rows with hairlines between them.
            Column(
                Modifier.width(860.dp).fillMaxSize().padding(top = 96.dp, end = 100.dp)
            ) {
                rows.forEachIndexed { i, label ->
                    val selected = i == rowIndex
                    Box(Modifier.fillMaxWidth().height(1.5.dp).background(Line))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(108.dp)
                            .background(if (selected) Highlight else Color.Transparent)
                            .clickable { onRow(i) }
                            .padding(start = 34.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            label,
                            color = Ink,
                            fontSize = 30.sp,
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(Line))
            }
        }

        // Bottom-right key hints, drawn in this page's own ink colours.
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 75.dp, bottom = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(36.dp)
        ) {
            PadKey("B", "返回", onClick = onBack)
            PadKey("A", "确定", onClick = onConfirm)
        }
    }
}

/** 尚未加入主页时显示的虚线方块占位图标。 */
@Composable
private fun DashedTileIcon() {
    Box(
        Modifier
            .size(40.dp)
            .drawBehind {
                val stroke = 2.5f
                drawRoundRect(
                    color = Color(0xFF9A9A9A),
                    topLeft = Offset(stroke, stroke),
                    size = Size(size.width - stroke * 2, size.height - stroke * 2),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(
                        width = stroke,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                    )
                )
            }
    )
}

/** The white cover card with the grey chevron strip along its bottom, as in the reference. */
@Composable
private fun SoftwareCard(item: LibItem, cover: String? = null) {
    val tile = 380.dp
    Box(
        Modifier
            .width(tile)
            .height(tile + 64.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(Card)
            .border(1.5.dp, Line, RoundedCornerShape(26.dp)),
        contentAlignment = Alignment.Center
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                // 自定义封面优先（游戏、安卓软件都一样），其次游戏自带的图标、最后应用图标
                val coverFile = cover?.let { File(it) }
                if (coverFile != null && coverFile.isFile) {
                    coil.compose.AsyncImage(
                        model = coverFile,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp)
                            .clip(RoundedCornerShape(18.dp))
                    )
                } else when (item) {
                    is LibItem.Game -> {
                        val file = File(item.e.iconPath ?: "")
                        if (file.isFile) {
                            coil.compose.AsyncImage(
                                model = file,
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(14.dp)
                                    .clip(RoundedCornerShape(18.dp))
                            )
                        } else {
                            Text(
                                item.name,
                                color = Ink,
                                fontSize = 34.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                    is LibItem.App -> {
                        val art = item.a.artPath?.let { File(it) }?.takeIf { it.isFile }
                        if (art != null) {
                            coil.compose.AsyncImage(
                                model = art,
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(14.dp)
                                    .clip(RoundedCornerShape(18.dp))
                            )
                        } else {
                            val icon = try {
                                item.a.icon?.toBitmap(256, 256)?.asImageBitmap()
                            } catch (e: Exception) {
                                null
                            }
                            // 卡片底下还有一条 56dp 的下拉条，图标只在上半区居中会整体偏高 28dp。
                            // 补一段等高的上边距，图标就落在整张卡的正中。
                            Box(
                                Modifier.fillMaxSize().padding(top = 56.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (icon != null) {
                                    Image(icon, contentDescription = item.name, modifier = Modifier.size(220.dp))
                                } else {
                                    Text(
                                        item.name.take(1).uppercase(),
                                        color = Ink, fontSize = 90.sp, fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // 封面下方一条带向下箭头的提示条。
            Box(Modifier.height(56.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val chevron = Chevron
                Box(
                    Modifier
                        .size(26.dp)
                        .drawBehind {
                            val w = size.width
                            val h = size.height
                            val p = Path().apply {
                                moveTo(w * 0.15f, h * 0.30f)
                                lineTo(w * 0.5f, h * 0.72f)
                                lineTo(w * 0.85f, h * 0.30f)
                                close()
                            }
                            drawPath(p, chevron)
                        }
                )
            }
        }
    }
}

/** 带字母的深色圆形按键 + 文字说明。 */
@Composable
private fun PadKey(letter: String, label: String, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.then(
            if (onClick != null) {
                Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .clickable(onClick = onClick)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            } else Modifier
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(Ink),
            contentAlignment = Alignment.Center
        ) {
            Text(letter, color = Card, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Text(label, color = Ink, fontSize = 26.sp)
    }
}
