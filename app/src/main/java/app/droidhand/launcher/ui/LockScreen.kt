package app.droidhand.launcher.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

/** 屏幕解锁进度：按同一按键 / 点击空白处 N 次解锁（N = taps，每按一次亮一个点）。 */
@Composable
fun LockScreen(
    count: Int,
    fading: Boolean,
    taps: Int = 3,
    onTap: () -> Unit,
    showGear: Boolean = true,
    onSleep: () -> Unit = {},
) {
    val tapNow = rememberUpdatedState(onTap)
    val sleepNow = rememberUpdatedState(onSleep)
    // 入场淡入（亮屏/启动时）+ 解锁淡出，两层动画叠加。
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val enterAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 380),
        label = "lockenter",
    )
    val fadeAlpha by animateFloatAsState(
        targetValue = if (fading) 0f else 1f,
        animationSpec = tween(durationMillis = 450),
        label = "lockfade",
    )
    // 入场不再用整层 alpha：alpha < 1 时白色底会变成半透明，主页卡片就会透出来。
    // 解锁淡出仍然需要，所以只保留 fadeAlpha。
    val alpha = fadeAlpha
    val ink = Color(0xFF3C3C46)
    val iconGrey = Color(0xFF8A8F98)
    val dotGrey = Color(0xFF9AA0A6)
    val tapsNow = taps.coerceIn(2, 5)

    Box(
        Modifier
            .fillMaxSize()
            // 底色永远是不透明白：锁屏不能把下面的主页内容透出来。
            .background(Color.White)
            .alpha(alpha)
            // 拦截全部触摸：不透传给底下的游戏封面；点击空白处任意位置都计数（右下角「休眠」除外）。
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val sleepZone = 260.dp.toPx()
                    if (down.position.x > size.width - sleepZone &&
                        down.position.y > size.height - 170.dp.toPx()
                    ) {
                        sleepNow.value()
                    } else {
                        tapNow.value()
                    }
                    do {
                        val e = awaitPointerEvent()
                        e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                }
            }
    ) {
        // 中央太阳/齿轮图标：步进动画——每按一次键转一格（45°），带一点弹性回缩
        val iconAngle by animateFloatAsState(
            targetValue = count * 45f,
            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
            label = "iconStep",
        )
        if (showGear) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 86.dp)
                    .graphicsLayer {
                        rotationZ = iconAngle
                    }
            ) {
                Canvas(Modifier.size(230.dp)) {
                    val c = size.minDimension / 2f
                    val tint = Color(0xFF3C3C46)
                    // 太阳/齿轮替代图标：中心圆 + 8 条短辐条
                    drawCircle(color = tint.copy(alpha = 0.92f), radius = c * 0.32f, center = Offset(c, c))
                    drawCircle(color = tint, radius = c * 0.46f, center = Offset(c, c), style = Stroke(width = c * 0.09f))
                    for (i in 0 until 8) {
                        val rad = Math.toRadians(i * 45.0)
                        val r1 = c * 0.55f
                        val r2 = c * 0.82f
                        drawLine(
                            color = tint,
                            start = Offset(c + (kotlin.math.cos(rad) * r1).toFloat(), c + (kotlin.math.sin(rad) * r1).toFloat()),
                            end = Offset(c + (kotlin.math.cos(rad) * r2).toFloat(), c + (kotlin.math.sin(rad) * r2).toFloat()),
                            strokeWidth = c * 0.10f,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
        }

        // 触屏休眠：对应电源菜单里的「休眠」。点击区由外层 pointerInput 判定（整屏计数需要吞掉触摸）。
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 60.dp, bottom = 66.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(2.dp, ink.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.75f))
                .padding(horizontal = 22.dp, vertical = 10.dp)
        ) {
            Text("休眠", color = ink, fontSize = 28.sp)
        }

        // 底部：提示文字 + 进度点（数量跟随解锁次数设置）
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 70.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "按同一按键或点击空白处 $tapsNow 次解锁",
                color = ink,
                fontSize = 38.sp,
            )
            Spacer(Modifier.height(26.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(46.dp)) {
                repeat(tapsNow) { i ->
                    val filled = count > i
                    Box(
                        Modifier
                            .size(21.dp)
                            .clip(CircleShape)
                            .background(if (filled) dotGrey else Color.Transparent)
                            .border(2.5.dp, dotGrey, CircleShape)
                    )
                }
            }
        }

    }
}
