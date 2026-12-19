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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 网格列数。 */
internal const val AVATAR_GRID_COLS = 6

/** 每一行的高度（dp）。 */
private const val AVATAR_GRID_ROW_H = 132

/** 弹层里可滚动区域的固定高度（dp），约 3.2 行。 */
private const val AVATAR_GRID_VIEW_H = 452

/**
 * 选择头像弹层：12 张自绘预置头像，6 列滚动网格。
 *
 * 键盘/手柄索引（与 [avatarPickAlbumIndex]/[avatarPickCancelIndex] 对齐）：
 * 0..11 = 预置头像（行优先），12 = 从相册选择，13 = 取消。
 * 上下移动会滚动网格；B/X 关闭（等同取消）。
 */
@Composable
fun AvatarPickerDialog(
    name: String,
    avatar: String?,
    index: Int,
    onPick: (Int) -> Unit,
) {
    val angle = sweepAngle()
    val c = LocalDroidHand.current
    val ink = c.text
    val sub = c.sub
    val line = c.divider
    val currentPreset = presetAvatarIndex(avatar)
    val scroll = rememberScrollState()

    // 选中的格子滚进视野。
    LaunchedEffect(index) {
        val target = when {
            index in 0 until presetAvatarCount ->
                72 + (index / AVATAR_GRID_COLS) * AVATAR_GRID_ROW_H
            else -> scroll.maxValue
        }
        scroll.animateScrollTo(target.coerceIn(0, scroll.maxValue))
    }

    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(880.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(c.surface)
        ) {
            // 头部：标题 + 当前昵称
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 26.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "选择头像",
                    color = ink,
                    fontSize = 36.sp,
                    fontWeight = dhW(FontWeight.Bold)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "当前：$name",
                    color = sub,
                    fontSize = 24.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(line))

            // 预置头像网格（6 列，可上下滚动）
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(AVATAR_GRID_VIEW_H.dp)
                    .verticalScroll(scroll)
                    .padding(horizontal = 28.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SectionTitle("预置头像 · ${presetAvatarCount}", sub)
                for (row in 0 until (presetAvatarCount + AVATAR_GRID_COLS - 1) / AVATAR_GRID_COLS) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (col in 0 until AVATAR_GRID_COLS) {
                            val i = row * AVATAR_GRID_COLS + col
                            if (i < presetAvatarCount) {
                                AvatarCell(
                                    avatarKey = presetAvatarKey(i),
                                    selected = index == i,
                                    current = currentPreset == i,
                                    angle = angle,
                                    cellBg = c.bg,
                                    ink = ink,
                                    modifier = Modifier.weight(1f)
                                ) { onPick(i) }
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(line))

            // 底部：从相册选择 / 取消
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FooterButton(
                    label = "从相册选择",
                    selected = index == avatarPickAlbumIndex,
                    angle = angle,
                    ink = ink,
                    modifier = Modifier.weight(1f)
                ) { onPick(avatarPickAlbumIndex) }
                FooterButton(
                    label = "取消",
                    selected = index == avatarPickCancelIndex,
                    angle = angle,
                    ink = ink,
                    modifier = Modifier.weight(1f)
                ) { onPick(avatarPickCancelIndex) }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, sub: Color) {
    Text(
        text,
        color = sub,
        fontSize = 22.sp,
        modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun AvatarCell(
    avatarKey: String,
    selected: Boolean,
    current: Boolean,
    angle: Float,
    cellBg: Color,
    ink: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(modifier.height(122.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(112.dp)
                .drawBehind {
                    if (selected) {
                        drawCircle(
                            brush = sweepBrush(size.width, size.height, angle),
                            radius = size.minDimension / 2f - 3.dp.toPx(),
                            style = Stroke(4.dp.toPx())
                        )
                    }
                }
                .clip(CircleShape)
                .clickable { onClick() },
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .size(98.dp)
                    .clip(CircleShape)
                    .background(cellBg)
            ) {
                AvatarImage(
                    avatar = avatarKey,
                    name = "",
                    modifier = Modifier.fillMaxSize(),
                    letterColor = ink
                )
            }
            // 当前正在用的头像：右下角一个小圆点标记
            if (current) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(ink)
                )
            }
        }
    }
}

@Composable
private fun FooterButton(
    label: String,
    selected: Boolean,
    angle: Float,
    ink: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .height(96.dp)
            .drawBehind {
                if (selected) {
                    drawRoundRect(
                        brush = sweepBrush(size.width, size.height, angle),
                        cornerRadius = CornerRadius(12.dp.toPx()),
                        style = Stroke(4.dp.toPx())
                    )
                }
            }
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = ink, fontSize = 32.sp)
    }
}
