package app.droidhand.launcher.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.droidhand.launcher.data.User
import java.io.File

/**
 * 用户页：底部弹层，「由哪位遊玩軟體呢？」式用户选择。
 *
 * v1.0.219 曾移除多用户界面、只留人像弹层 [UserProfileDialog]；v1.0.267 恢复：
 *  - 主页左上头像：用户 > 1 时打开本弹层，单用户仍直接开 [UserProfileDialog]；
 *  - 设置 → 用户与音效 → 「切换用户」打开本弹层，「当前用户」仍开人像弹层（改名 / 换头像 / 删除）；
 *  - 冷启动时若配置了多个用户，解锁后自动弹一次选人；
 *  - 弹层内 X 直接打开当前用户的人像弹层（编辑），B 关闭，A 选定（选到当前用户仅关闭）。
 *
 * 全部数值按 1920×1080 设计空间量得（本工程 1dp = 1 设计像素）：
 *  - 面板：全宽、高 630、贴底、顶部圆角 30（弹层顶边 y=450，正好铺满下半屏）
 *  - 标题：左起 123、墨迹顶边面板内 60、24sp 粗体
 *  - 头像行：中心 y=723（面板内 273）；头像槽宽 212；普通头像 176、选中 200（渐变环 4 + 间隙 3）
 *  - 名字：24sp，头像槽内水平居中，墨迹顶边面板内 404
 *  - ＋：直径 84，跟最后一个头像槽隔 44；与头像中心同高（中心 y=273）
 *  - 分隔线：面板内 y=518、左右 80；底部提示条：面板内 y=548（高 82）
 *
 * 横向：「头像块」本身以屏幕中线居中（单用户时头像中心 960.5，双用户时槽中心
 * 854 / 1066），＋ 挂在头像块右侧。所以 Row 先用 128 的引导空位（= 44 间距 + 84 的＋）
 * 把头像块拉回中线，＋ 自然落在右侧 —— 见 ref 量图：单用户 ＋ 中心 1151.5，双用户 1257.5。
 * 用户超过 6 个时只显示以选中项为中心的 6 个槽，避免一行溢出屏幕。
 *
 * 深色主题一律取 LocalDroidHand，不写死浅色。
 */
@Composable
fun UserSheet(
    users: List<User>,
    current: Int,
    sel: Int,
    onMove: (Int) -> Unit,
    onConfirm: (Int) -> Unit,
    onAdd: () -> Unit,
    onEdit: () -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    val angle = sweepAngle()
    val noRipple = remember { MutableInteractionSource() }
    val plusSlot = users.size
    val maxSlots = 6
    val anchor = if (sel in users.indices) sel else users.lastIndex
    val windowStart = if (users.size <= maxSlots) 0 else (anchor - maxSlots / 2).coerceIn(0, users.size - maxSlots)
    val shown = users.subList(windowStart, minOf(users.size, windowStart + maxSlots))
    val confirmSel = { if (sel == plusSlot) onAdd() else onConfirm(sel) }

    Box(Modifier.fillMaxSize()) {
        // 遮罩：弹层下约 33% 黑。点它就是关闭。
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x55000000))
                .blockTouches()
                .clickable(interactionSource = noRipple, indication = null) { onClose() }
        )

        Box(
            Modifier
                .fillMaxWidth()
                .height(630.dp)
                .align(Alignment.BottomCenter)
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(c.bg)
                // 面板自己也要成为命中目标，否则点空白处会落到下面的遮罩上把弹层关掉。
                .blockTouches()
        ) {
            Text(
                "切换用户",
                color = c.text,
                fontSize = 24.sp,
                fontWeight = dhW(FontWeight.Bold),
                modifier = Modifier.padding(start = 123.dp, top = 60.dp)
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .offset(y = 173.dp)
                    .padding(start = 128.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.Top
            ) {
                shown.forEachIndexed { j, u ->
                    val i = windowStart + j
                    UserSlot(
                        user = u,
                        selected = sel == i,
                        isCurrent = current == i,
                        angle = angle,
                        // 点未选中的槽 = 移动焦点；点已选中的槽 = 直接确定（旧的触屏习惯）。
                        onClick = { if (sel == i) confirmSel() else onMove(i) },
                    )
                }
                Spacer(Modifier.width(44.dp))
                PlusSlot(
                    selected = sel == plusSlot,
                    angle = angle,
                    onClick = onAdd,
                )
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .offset(y = 518.dp)
                    .padding(horizontal = 80.dp)
            ) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
            }

            Box(Modifier.fillMaxWidth().offset(y = 548.dp)) {
                HintBar(
                    hints = listOf(
                        HintAction("B", "返回", onClick = onClose),
                        HintAction("X", "编辑当前用户", onClick = onEdit),
                        HintAction("A", "确定", onClick = { confirmSel() }),
                    ),
                    compact = false
                )
            }
        }
    }
}

/** 一个用户槽：212 宽，头像在上（选中时放大 + 蓝→粉渐变环），名字在下居中。 */
@Composable
private fun UserSlot(
    user: User,
    selected: Boolean,
    isCurrent: Boolean,
    angle: Float,
    onClick: () -> Unit,
) {
    val c = LocalDroidHand.current
    val noRipple = remember { MutableInteractionSource() }
    // 选中放大到 200（含环），普通 176；过渡跟主页卡片同一条时间轴（轻量版 160ms）。
    val size by animateDpAsState(if (selected) 200.dp else 176.dp, tween(160), label = "userAvatar")
    val inner = if (selected) 186.dp else 176.dp
    val file = user.avatar?.let { File(it) }

    Column(
        Modifier.width(212.dp).clickable(interactionSource = noRipple, indication = null) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(size)
                    .drawBehind {
                        if (selected) {
                            // 环画在外径上：4dp 描边 + 3dp 间隙 + 186 头像 = 200。
                            drawCircle(
                                brush = sweepBrush(this.size.width, this.size.height, angle),
                                radius = this.size.minDimension / 2f - 2.dp.toPx(),
                                style = Stroke(4.dp.toPx())
                            )
                        }
                    }
                    .clip(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(inner)
                        .clip(CircleShape)
                        .background(c.surface),
                    contentAlignment = Alignment.Center
                ) {
                    if (file != null && file.isFile) {
                        AsyncImage(
                            model = file,
                            contentDescription = user.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(CircleShape)
                        )
                    } else {
                        Text(
                            user.name.take(1),
                            color = c.text,
                            fontSize = 72.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        Text(
            user.name,
            // 当前用户用主题蓝标出来。
            color = if (isCurrent) c.name else c.text,
            fontSize = 24.sp,
            fontWeight = dhW(FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 「＋」槽：直径 84 的灰圈 + 十字；选中时同样套渐变环（占位恒为 100，避免行宽跳动）。 */
@Composable
private fun PlusSlot(
    selected: Boolean,
    angle: Float,
    onClick: () -> Unit,
) {
    val c = LocalDroidHand.current
    val noRipple = remember { MutableInteractionSource() }
    val gray = if (c.dark) c.sub else Color(0xFF969696)

    Box(Modifier.width(84.dp).height(200.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(100.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Box(
                    Modifier
                        .size(100.dp)
                        .drawBehind {
                            drawCircle(
                                brush = sweepBrush(size.width, size.height, angle),
                                radius = size.minDimension / 2f - 2.dp.toPx(),
                                style = Stroke(4.dp.toPx())
                            )
                        }
                )
            }
            Box(
                Modifier
                    .size(84.dp)
                    .border(4.dp, gray, CircleShape)
                    .clip(CircleShape)
                    .clickable(interactionSource = noRipple, indication = null) { onClick() },
                contentAlignment = Alignment.Center
            ) {
                // 十字：两臂各 42 × 4。
                Box(Modifier.width(42.dp).height(4.dp).background(gray))
                Box(Modifier.width(4.dp).height(42.dp).background(gray))
            }
        }
    }
}
