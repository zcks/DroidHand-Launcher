package app.droidhand.launcher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.blur
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Store

/** 启动遮罩要显示的一条：游戏名、封面（可为空，空则画首字）、这次交给哪个宿主。 */
data class LaunchOverlayState(
    val name: String,
    val cover: String?,
    val hostLabel: String,
    /**
     * B 键的说明文案。真实启动时这一下只是把遮罩收起来——启动 intent 已经发出去了，
     * 收不回来；只有设置里的「预览」才是真的取消。
     */
    val cancelHint: String = "按 B 取消启动",
)

/**
 * 启动遮罩。宿主是另一个 App，按下 A 之后到它把画面接过去之间，系统只会给一段黑屏；
 * 这里用启动器自己的皮画「正在启动」，让这段空窗看起来还是前端在管。
 *
 * 撤掉由 App.kt 负责：本 Activity 进入后台（宿主接管）或超时；B/BACK 只是取消显示，
 * 不打断已经在路上的启动。
 */
@Composable
fun LaunchOverlayHost(state: LaunchOverlayState?, onCancel: () -> Unit) {
    // 淡出期间还要有内容可画，所以最后一份非空状态留到动画结束；
    // 不在组合期直接写 State，改在 SideEffect 里同步。
    var last by remember { mutableStateOf<LaunchOverlayState?>(null) }
    val shown = state ?: last
    val settings by Store.state.collectAsState()
    SideEffect { if (state != null) last = state }
    AnimatedVisibility(
        visible = state != null,
        enter = fadeIn(tween(90)) + scaleIn(initialScale = 0.96f, animationSpec = tween(160)),
        exit = fadeOut(tween(220)),
    ) {
        if (shown != null) LaunchOverlay(shown, onCancel, settings)
    }
}

@Composable
private fun LaunchOverlay(state: LaunchOverlayState, onCancel: () -> Unit, settings: Settings) {
    val c = LocalDroidHand.current
    val sweep by rememberInfiniteTransition(label = "launchSweep").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(if (settings.launchBgMode == 1) c.surface else c.bg)
            .blockTouches(),
        contentAlignment = Alignment.Center,
    ) {
        if (settings.launchBgMode == 0 && state.cover != null) {
            AsyncImage(
                model = state.cover, contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().blur(settings.launchBlur.dp),
            )
            Box(Modifier.matchParentSize().background(c.shade.copy(alpha = 0.55f)))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(260.dp)
                    .clip(RoundedCornerShape(settings.launchRadius.coerceIn(0, 40).dp))
                    .background(c.surface),
                contentAlignment = Alignment.Center,
            ) {
                if (state.cover != null) {
                    AsyncImage(
                        model = state.cover,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Text(
                        coverLabel(state.name),
                        color = c.text,
                        fontSize = 92.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Spacer(Modifier.height(40.dp))
            if (settings.launchName) {
                Text(
                    state.name,
                    color = c.text,
                    fontSize = DType.display,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(14.dp))
            }
            if (settings.launchHost) {
                Text(
                    "正在启动 · ${state.hostLabel}",
                    color = c.sub,
                    fontSize = DType.bodySm,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(28.dp))
            }
            if (settings.launchRing) {
                Spacer(Modifier.height(20.dp))
                SweepBar(sweep)
                Spacer(Modifier.height(44.dp))
            }
            if (settings.launchCancel) {
                Text(
                    state.cancelHint,
                    color = c.sub,
                    fontSize = 19.sp,
                    modifier = Modifier.clickable { onCancel() },
                )
            }
        }
    }
}

/** 一条来回扫的高光条：没有真进度可报，只表示「在动了」。 */
@Composable
private fun SweepBar(t: Float) {
    val c = LocalDroidHand.current
    Canvas(Modifier.width(720.dp).height(12.dp)) {
        val r = size.height / 2f
        drawRoundRect(color = c.title.copy(alpha = 0.18f), cornerRadius = CornerRadius(r, r))
        val seg = size.width * 0.38f
        val x = (size.width + seg) * t - seg
        val clip = Path().apply {
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    0f, 0f, size.width, size.height, CornerRadius(r, r),
                )
            )
        }
        clipPath(clip) {
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.Transparent,
                    0.5f to c.title,
                    1f to Color.Transparent,
                    startX = x,
                    endX = x + seg,
                ),
                topLeft = Offset(x, 0f),
                size = Size(seg, size.height),
            )
        }
    }
}

/** 没封面时按磁贴的老规矩取字：去掉方括号/圆括号尾巴和发布杂讯，留前两个字符。 */
private fun coverLabel(name: String): String {
    val s = name.substringBefore('[').substringBefore('(').trim().trim('-', '·', ':', '_')
    val t = s.ifEmpty { name.trim() }.ifEmpty { "?" }
    return t.take(2)
}
