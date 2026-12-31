package app.droidhand.launcher.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import coil.compose.AsyncImage
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Wallpaper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 屏幕解锁进度：按同一按键 / 点击空白处 N 次解锁（N = taps，每按一次亮一个点）。 */
@Composable
fun LockScreen(
    count: Int,
    fading: Boolean,
    taps: Int = 3,
    onTap: () -> Unit,
    showGear: Boolean = true,
    onSleep: () -> Unit = {},
    settings: Settings? = null,
) {
    val tapNow = rememberUpdatedState(onTap)
    val sleepNow = rememberUpdatedState(onSleep)
    val fadingNow = rememberUpdatedState(fading)
    val noRipple = remember { MutableInteractionSource() }
    // 解锁淡出：入场不再用整层 alpha（alpha < 1 时底色会变成半透明，主页卡片就会透出来）。
    val fadeAlpha by animateFloatAsState(
        targetValue = if (fading) 0f else 1f,
        animationSpec = tween(durationMillis = settings?.lockFadeMs ?: 450),
        label = "lockfade",
    )
    val c = LocalDroidHand.current
    // 锁屏背景：跟随壁纸 / 纯色 / 主题底色 / 自定义图
    val lockBgMode = settings?.lockBgMode ?: 0
    val hasLockImage = lockBgMode == 0 || (lockBgMode == 3 && settings?.lockBgPath?.let { File(it).isFile } == true)
    val bg = c.bg
    val ink = if (hasLockImage) c.mediaOn else c.text
    val dotCol = settings?.takeIf { it.lockDotColor != 0 }?.let { Color(it.lockDotColor) } ?: c.name
    val sleepBg = c.surface
    val tapsNow = taps.coerceIn(2, 5)
    val lockWall = if (settings != null) Wallpaper.forTheme(settings, c.dark) else Wallpaper.Choice(Wallpaper.KIND_NONE)
    val lockHole = if (hasLockImage) c.shade else bg

    Box(
        Modifier
            .fillMaxSize()
            // 底色永远不透明：锁屏不能把下面的主页内容透出来。
            .background(bg)
            .alpha(fadeAlpha)
            // 拦截全部触摸：不透传给底下的游戏封面。
            // 空白处计数只在抬手且位移不超过 touch slop 时触发；右下角「休眠」按钮自己在
            // Main pass 先消费 down，不会落到这里的空白计数；淡出中两者都不再响应。
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val onSleepButton = down.isConsumed
                    if (!onSleepButton) down.consume()
                    val touchSlop = viewConfiguration.touchSlop
                    var moved = false
                    var up = false
                    do {
                        val e = awaitPointerEvent()
                        e.changes.forEach { change ->
                            if (change.id == down.id) {
                                if ((change.position - down.position).getDistance() > touchSlop) moved = true
                                if (!change.pressed) up = true
                            }
                            change.consume()
                        }
                    } while (e.changes.any { it.pressed })
                    if (!onSleepButton && !fadingNow.value && up && !moved) tapNow.value()
                }
            }
    ) {
        // 锁屏背景图（自定义图 / 跟随壁纸）
        if (lockBgMode == 3 && settings?.lockBgPath != null) {
            val f = File(settings.lockBgPath)
            if (f.isFile) {
                AsyncImage(model = f, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(c.shade.copy(alpha = 0.38f)))
            }
        } else if (lockBgMode == 0 && settings != null) {
            when (lockWall.kind) {
                Wallpaper.KIND_BUILTIN -> Wallpaper.builtin(lockWall.id)?.let { w ->
                    Image(painterResource(w.res), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                }
                Wallpaper.KIND_CUSTOM -> lockWall.path?.let { p ->
                    val f = File(p)
                    if (f.isFile) AsyncImage(model = f, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                }
                else -> {}
            }
            if (lockWall.kind != Wallpaper.KIND_NONE) {
                Box(Modifier.matchParentSize().background(c.shade.copy(alpha = (settings.wallpaperMaskDark.coerceIn(0, 100) / 100f * 0.55f) + 0.16f)))
            }
        } else if (lockBgMode == 1) {
            Box(Modifier.matchParentSize().background(c.shade))
        }
        // 时钟 / 日期（可选）
        if (settings?.lockClock == true || settings?.lockDate == true) {
            Column(Modifier.align(Alignment.TopCenter).padding(top = 120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (settings.lockClock) {
                    val now = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                    Text(now, color = ink, fontSize = 78.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                }
                if (settings.lockDate) {
                    val date = SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date())
                    Text(date, color = ink.copy(alpha = 0.85f), fontSize = DType.body)
                }
            }
        }
        // 中央太阳/齿轮图标：步进动画——每按一次键转一格（45°），带一点弹性回缩
        val iconAngle by animateFloatAsState(
            targetValue = count * 45f,
            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
            label = "iconStep",
        )
        val lockIcon = settings?.lockIcon ?: 0
        if (showGear && lockIcon != 3) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 86.dp)
                    .graphicsLayer {
                        rotationZ = if (lockIcon == 0) iconAngle else 0f
                    }
            ) {
                when (lockIcon) {
                    1 -> Canvas(Modifier.size(230.dp)) {
                        val c = size.minDimension / 2f
                        val tint = ink
                        drawCircle(color = tint, radius = c * 0.46f, center = Offset(c, c))
                        drawCircle(color = lockHole, radius = c * 0.40f, center = Offset(c + c * 0.22f, c - c * 0.16f))
                    }
                    2 -> Glyph(Glyph.CONTROLLER, ink, 210.dp)
                    else -> Canvas(Modifier.size(230.dp)) {
                        val c = size.minDimension / 2f
                        val tint = ink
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
        }

        // 触屏休眠：对应电源菜单里的「休眠」。只有可见按钮自身是命中区，点空白处不会误触。
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 60.dp, bottom = 66.dp)
                .clip(RoundedCornerShape(DRadius.m))
                .border(2.dp, ink.copy(alpha = 0.55f), RoundedCornerShape(DRadius.m))
                .background(sleepBg)
                .clickable(interactionSource = noRipple, indication = null) {
                    if (!fadingNow.value) sleepNow.value()
                }
                .padding(horizontal = 22.dp, vertical = 10.dp)
        ) {
            Text("休眠", color = ink, fontSize = DType.titleSm)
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
                            .background(if (filled) dotCol else Color.Transparent)
                            .border(2.5.dp, dotCol, CircleShape)
                    )
                }
            }
        }

    }
}
