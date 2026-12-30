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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.Wallpaper

/** 主题壁纸选择：无 / 4 张内置原创 / 从相册选择（2 列网格，8 个位置：最后 2 个为相册与关闭）。 */
@Composable
fun WallpaperPickOverlay(
    index: Int,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    val angle = sweepAngle()
    val items = 1 + Wallpaper.builtins.size + 1 // 0=无, 1..N=内置, N+1=相册
    DialogShell(
        width = DWidth.sheet,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 36.dp, vertical = 28.dp),
    ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("主题壁纸", color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(16.dp))
                Text("仅铺主页；AMOLED 纯黑开启时不显示壁纸", color = c.sub, fontSize = 20.sp)
            }
            Spacer(Modifier.height(18.dp))
            val cols = 2
            val rows = (items + cols - 1) / cols
            for (r in 0 until rows) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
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
                                .height(210.dp)
                                .clip(cardShape)
                                .background(bg)
                                .border(1.dp, if (focused) c.name else c.divider, cardShape)
                                .dhSweepBorder(focused, angle, radius = 16.dp, stroke = 3.dp, inset = 1.dp)
                                .clickable { onPick(i) }
                                .padding(14.dp),
                        ) {
                            Box(
                                Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(10.dp))
                                    .background(c.bg),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    i == 0 -> Text("不使用壁纸", color = c.sub, fontSize = DType.body)
                                    i <= Wallpaper.builtins.size -> {
                                        val b = Wallpaper.builtins[i - 1]
                                        Image(
                                            painter = painterResource(b.res),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.matchParentSize(),
                                        )
                                    }
                                    else -> Text("从相册选择图片", color = c.name, fontSize = DType.body, fontWeight = FontWeight.Medium)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                when {
                                    i == 0 -> "无（默认）"
                                    i <= Wallpaper.builtins.size -> Wallpaper.builtins[i - 1].label
                                    else -> "相册自选"
                                },
                                color = if (focused) c.name else c.text,
                                fontSize = DType.body,
                                fontWeight = if (focused) FontWeight.Medium else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            HintRow(
                hints = listOf(
                    HintAction("▲▼◀▶", "选择"),
                    HintAction("A", "确定", onClick = { onPick(index) }),
                    HintAction("B", "关闭", onClick = onClose),
                ),
                modifier = Modifier.fillMaxWidth(),
                gap = 26.dp,
            )
            Spacer(Modifier.height(12.dp))
    }
}
