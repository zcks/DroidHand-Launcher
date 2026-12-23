package app.droidhand.launcher.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * 空闲时钟屏保：纯黑底 + 缓慢移动的大时钟，避免 OLED/液晶长时间静止烧屏。
 * 触摸或按任意键唤醒（由上层负责关闭）。
 */
@Composable
fun IdleSaverOverlay(onWake: () -> Unit) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            now = System.currentTimeMillis()
        }
    }
    val clock = remember(now / 60_000) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now))
    }
    val date = remember(now / 60_000) {
        SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date(now))
    }
    // 相对时间换算出缓慢漂移目标（水平 ±150dp、垂直 ±60dp），动画线性过渡避免跳变。
    val t = now / 60_000.0
    val targetX = (sin(t * 0.35) * 150f).dp
    val targetY = (cos(t * 0.23) * 60f).dp
    val dx by animateDpAsState(targetX, tween(30_000, easing = LinearEasing), label = "saverx")
    val dy by animateDpAsState(targetY, tween(30_000, easing = LinearEasing), label = "savery")
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onWake()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.offset(x = dx, y = dy),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(clock, color = Color(0xFFEDEDED), fontSize = 170.sp, fontWeight = FontWeight.Light)
            Text(date, color = Color(0xFF8A8A8A), fontSize = 30.sp)
            Spacer(Modifier.height(28.dp))
            Text("触摸或按任意键唤醒", color = Color(0xFF5E5E5E), fontSize = 22.sp)
        }
    }
}
