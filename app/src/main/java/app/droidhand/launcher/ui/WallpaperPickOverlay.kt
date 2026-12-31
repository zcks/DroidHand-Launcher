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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Wallpaper
import coil.compose.AsyncImage
import java.io.File

/**
 * 主题壁纸选择：共用槽位（无 / 4 张内置原创 / 从相册选择）与浅色 / 深色专属槽位
 * （多一项「沿用主题壁纸」）。左侧按当前槽位主题与蒙版设置实时预览选中项。
 */
@Composable
fun WallpaperPickOverlay(
    index: Int,
    slot: Int,
    settings: Settings,
    activeDark: Boolean,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    val angle = sweepAngle()
    val items = Wallpaper.itemCount(slot)
    val shared = slot == Wallpaper.SLOT_SHARED
    val previewDark = when (slot) {
        Wallpaper.SLOT_LIGHT -> false
        Wallpaper.SLOT_DARK -> true
        else -> activeDark
    }
    val previewChoice = Wallpaper.itemChoice(slot, index.coerceIn(0, items - 1), settings)
    val previewPure = previewDark && settings.pureBlack
    val previewColors = droidHandColors(previewDark, previewPure)
    DialogShell(
        width = DWidth.picker,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 32.dp, vertical = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            // 左：实时预览（按槽位对应主题 + 蒙版设置渲染，随焦点条目变化）
            Column(Modifier.width(540.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(DRadius.l))
                        .background(previewColors.bg),
                ) {
                    if (!previewPure) WallpaperImage(previewChoice, Modifier.matchParentSize())
                    if (previewChoice.kind != Wallpaper.KIND_NONE && !previewPure) {
                        if (previewDark) {
                            val base = settings.wallpaperMaskDark.coerceIn(0, 100) / 100f
                            val topA = (base * 1.35f).coerceIn(0f, 0.95f)
                            val midA = (base * 0.65f).coerceIn(0f, 0.8f)
                            val botA = (base * 1.15f).coerceIn(0f, 0.95f)
                            Box(
                                Modifier.matchParentSize().background(
                                    Brush.verticalGradient(
                                        0f to previewColors.shade.copy(alpha = topA),
                                        0.28f to previewColors.shade.copy(alpha = midA),
                                        0.68f to previewColors.shade.copy(alpha = midA),
                                        1f to previewColors.shade.copy(alpha = botA),
                                    )
                                )
                            )
                        } else {
                            Box(
                                Modifier.matchParentSize().background(
                                    previewColors.mediaOn.copy(
                                        alpha = settings.wallpaperMaskLight.coerceIn(0, 100) / 100f
                                    )
                                )
                            )
                        }
                    }
                    // 示意元素：右上角时钟 + 底部 Dock 药丸，便于检查文字/按钮可读性。
                    Text(
                        "12:30",
                        color = previewColors.text,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 18.dp),
                    )
                    Row(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp)
                            .width(270.dp)
                            .height(34.dp)
                            .clip(RoundedCornerShape(DRadius.pill))
                            .background(previewColors.pill),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        repeat(5) {
                            Box(
                                Modifier.size(10.dp).clip(CircleShape)
                                    .background(if (it == 0) previewColors.name else previewColors.icon)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "实时预览 · " + when {
                        slot == Wallpaper.SLOT_LIGHT -> "浅色主题"
                        slot == Wallpaper.SLOT_DARK -> "深色主题"
                        else -> if (previewDark) "深色主题" else "浅色主题"
                    },
                    color = c.text,
                    fontSize = DType.body,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (previewDark) "深色渐变遮罩 ${settings.wallpaperMaskDark}%"
                    else "浅色白色柔化 ${settings.wallpaperMaskLight}%",
                    color = c.sub,
                    fontSize = DType.caption,
                )
                if (previewDark && settings.pureBlack) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "AMOLED 纯黑开启时深色主页不显示壁纸（关闭后生效）",
                        color = c.warning,
                        fontSize = DType.caption,
                    )
                }
                if (!shared && index == 0) {
                    Spacer(Modifier.height(4.dp))
                    val baseLabel = Wallpaper.label(settings.wallpaperKind, settings.wallpaperId)
                    Text("沿用「主题壁纸」：$baseLabel", color = c.sub, fontSize = DType.caption)
                }
            }
            Spacer(Modifier.width(28.dp))
            // 右：选项网格
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(Wallpaper.slotTitle(slot), color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(16.dp))
                    Text(
                        "仅铺主页；AMOLED 纯黑开启时不显示壁纸",
                        color = c.sub,
                        fontSize = 18.sp,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(14.dp))
                val cols = 2
                val rows = (items + cols - 1) / cols
                for (r in 0 until rows) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        for (col in 0 until cols) {
                            val i = r * cols + col
                            if (i >= items) {
                                Spacer(Modifier.weight(1f))
                                continue
                            }
                            val focused = i == index
                            val cardShape = RoundedCornerShape(DRadius.l)
                            val bg = if (focused) c.selectFill else c.bg
                            Column(
                                Modifier
                                    .weight(1f)
                                    .height(152.dp)
                                    .clip(cardShape)
                                    .background(bg)
                                    .border(1.dp, if (focused) c.name else c.divider, cardShape)
                                    .dhSweepBorder(focused, angle, radius = 16.dp, stroke = 3.dp, inset = 1.dp)
                                    .clickable { onPick(i) }
                                    .padding(10.dp),
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(8.dp))
                                        .background(c.bg),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val choice = Wallpaper.itemChoice(slot, i, settings)
                                    val reserved = (shared && i == 0) || (!shared && i == 1)
                                    when {
                                        reserved -> Text("不使用壁纸", color = c.sub, fontSize = DType.bodySm)
                                        !shared && i == 0 -> {
                                            WallpaperImage(choice, Modifier.matchParentSize())
                                            if (choice.kind == Wallpaper.KIND_NONE) {
                                                Text("沿用主题壁纸", color = c.name, fontSize = DType.bodySm, fontWeight = FontWeight.Medium)
                                            }
                                        }
                                        i - (if (shared) 0 else 1) <= Wallpaper.builtins.size -> {
                                            WallpaperImage(choice, Modifier.matchParentSize())
                                        }
                                        else -> Text("从相册选择图片", color = c.name, fontSize = DType.bodySm, fontWeight = FontWeight.Medium)
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    when {
                                        !shared && i == 0 -> "沿用主题壁纸"
                                        (shared && i == 0) || (!shared && i == 1) -> "无（默认）"
                                        else -> {
                                            val j = i - (if (shared) 0 else 1)
                                            if (j <= Wallpaper.builtins.size) Wallpaper.builtins[j - 1].label else "相册自选"
                                        }
                                    },
                                    color = if (focused) c.name else c.text,
                                    fontSize = DType.bodySm,
                                    fontWeight = if (focused) FontWeight.Medium else FontWeight.Normal,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                HintRow(
                    hints = listOf(
                        HintAction("▲▼◀▶", "选择"),
                        HintAction("A", "确定", onClick = { onPick(index) }),
                        HintAction("B", "关闭", onClick = onClose),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    gap = 26.dp,
                )
            }
        }
    }
}

/** 选择器里的壁纸缩略图 / 预览图：内置用资源，相册用文件，无则留空。 */
@Composable
private fun WallpaperImage(choice: Wallpaper.Choice, modifier: Modifier) {
    when (choice.kind) {
        Wallpaper.KIND_BUILTIN -> Wallpaper.builtin(choice.id)?.let { b ->
            Image(
                painter = painterResource(b.res),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = modifier,
            )
        }
        Wallpaper.KIND_CUSTOM -> choice.path?.let { path ->
            if (File(path).isFile) {
                AsyncImage(
                    model = File(path),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = modifier,
                )
            }
        }
    }
}
