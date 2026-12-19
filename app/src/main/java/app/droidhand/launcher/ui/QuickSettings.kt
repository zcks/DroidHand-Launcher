package app.droidhand.launcher.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.QuickSys

/**
 * 快速设置面板（root 版）。
 *
 * 行顺序：自動調節亮度 / 亮度 / 音量 / 飛航模式 / 提示 / 使用Bluetooth / 提示 /
 * 使用Wi-Fi / 使用NFC / 全部設定。本机两根传感器都没有（无光线传感器、无 NFC 硬件），
 * 且已 root（系统开关可以直接切、不用跳设置页），所以：
 *   去掉「自动亮度」「使用NFC」两行和两条提示行 → 7 行：亮度 / 音量 / 飞行模式 /
 *   Bluetooth / Wi-Fi / 性能监控 / 全部设置；每行 128dp + 头部 180dp ≈ 1080，不用滚动，
 *   「全部设置」首屏就能点到。
 *
 * 布局：面板贴右、全高、宽 714、底色 #272527；顶部时钟 +（飞行模式图标 / Wi-Fi）
 * + 电池；焦点行是黑卡 + 蓝紫粉渐变环；开关 74×40；滑条 483 宽。
 */
private val QS_W = 714.dp
private val PANEL_BG = Color(0xFF272527)
/** 分隔线实测 rgb(153,151,153)。 */
private val RULE = Color(0xFF999799)
/** 开关开态 / 滑条已填充实测 rgb(73,177,255)。 */
private val ACCENT = Color(0xFF49B1FF)
/** 开关关态轨道 / 滑条底槽实测 rgb(132,130,133)。 */
private val TRACK_OFF = Color(0xFF848285)
/** 「全部设置」行末尾的箭头，灰色。 */
private val CHEVRON_FG = Color(0xFF8A888B)
/** 焦点黑卡实测 rgb(10,10,10)。 */
private val CARD_BG = Color(0xFF0A0A0A)

private val HEADER_H = 180.dp
/** 7 行：180 + 7×128 = 1076，首屏仍全部可见（性能监控加入后从 150 降到 128）。 */
private val ROW_H = 128.dp

/** 行序（自上而下）。7 行、全部可聚焦。 */
object QuickItems {
    const val BRIGHT = 0
    const val VOLUME = 1
    const val FLIGHT = 2
    const val BLUETOOTH = 3
    const val WIFI = 4
    const val PERF = 5
    const val ALL = 6
    const val COUNT = 7
    val labels = listOf(
        "亮度", "音量", "飞行模式", "蓝牙", "Wi-Fi", "性能监控", "全部设置",
    )
}

/** 面板要显示的全部状态；开关/滑条值都来自 [app.droidhand.launcher.data.QuickSys] 读到的系统真实值。 */
data class QuickState(
    val clock: String,
    val battery: Int,
    val charging: Boolean,
    val brightness: Int,
    val volume: Int,
    val flight: Boolean,
    val bluetooth: Boolean,
    val wifi: Boolean,
    val perfHud: Boolean = false,
)

/** 行顶端（面板局部 y）：6 × 150 = 900，加头部 180 正好 1080。 */
private fun rowTopOf(index: Int): Dp =
    HEADER_H + ROW_H * index.coerceIn(0, QuickItems.COUNT - 1)

/**
 * 快速设置面板：右侧滑入。按键由 App 的 dispatchKey 统一分发（上下移位、左右调滑条、A/B），
 * 触摸点按某一行时通过 [onPick] 交给 App 做「移焦点 + 激活」。
 */
@Composable
fun QuickSettings(
    index: Int,
    st: QuickState,
    onPick: (Int) -> Unit,
    /** 触摸拖滑条：(行, 0..100)。鼠标/手指拖动和顶部点按都走这里。 */
    onSlide: (Int, Int) -> Unit,
    /** 点面板外侧空白处关闭（B / HOME / 点外侧三种关闭方式之一）。 */
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val slide by animateDpAsState(
        targetValue = if (shown) 0.dp else QS_W,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "qsSlide"
    )
    val focusAlpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(160),
        label = "qsFocus"
    )
    val angle = sweepAngle()

    Box(
        Modifier
            .fillMaxSize()
            .blockTouches()
            // 点「快速设置面板之外」的区域就关闭。面板占右侧 QS_W，
            // 左侧 x < 屏宽-QS_W 的空白区算外侧；落在面板上的点击不拦（交给行/滑条）。
            .pointerInput(Unit) {
                detectTapGestures { off ->
                    if (off.x < size.width - QS_W.toPx()) onClose()
                }
            },
        contentAlignment = Alignment.CenterEnd
    ) {
        Box(
            Modifier
                .width(QS_W)
                .fillMaxHeight()
                .offset(x = slide)
                .background(PANEL_BG)
                .drawBehind { drawRules(index) }
        ) {
            // 焦点黑卡 + 渐变环：画在内容下层，焦点行整体被它托起来。
            val top = rowTopOf(index)
            // 焦点卡：左边距 32、右边距 55（面板 714 时 x 32..659）。
            Box(
                Modifier
                    .offset(x = 32.dp, y = top + 4.dp)
                    .width(QS_W - 87.dp)
                    .height(ROW_H - 8.dp)
                    .drawBehind {
                        drawRoundRect(
                            color = CARD_BG.copy(alpha = focusAlpha),
                            cornerRadius = CornerRadius(20.dp.toPx())
                        )
                        if (focusAlpha > 0.01f) {
                            val pad = 6.dp.toPx()
                            drawRoundRect(
                                brush = sweepBrush(size.width + pad * 2, size.height + pad * 2, angle),
                                topLeft = Offset(-pad, -pad),
                                size = Size(size.width + pad * 2, size.height + pad * 2),
                                cornerRadius = CornerRadius(26.dp.toPx()),
                                style = Stroke(6.dp.toPx()),
                                alpha = focusAlpha
                            )
                        }
                    }
            )

            Column(Modifier.fillMaxSize()) {
                HeaderRow(st, c)
                RowItem(QuickItems.BRIGHT, onPick) {
                    SliderRow(st.brightness, isVolume = false) { onSlide(QuickItems.BRIGHT, it) }
                }
                RowItem(QuickItems.VOLUME, onPick) {
                    SliderRow(st.volume, isVolume = true) { onSlide(QuickItems.VOLUME, it) }
                }
                RowItem(QuickItems.FLIGHT, onPick) {
                    QuickLabel(QuickItems.labels[QuickItems.FLIGHT], insetX = 93.dp)
                    QuickSwitch(st.flight)
                }
                RowItem(QuickItems.BLUETOOTH, onPick) {
                    QuickLabel(QuickItems.labels[QuickItems.BLUETOOTH], insetX = 93.dp)
                    QuickSwitch(st.bluetooth)
                }
                RowItem(QuickItems.WIFI, onPick) {
                    QuickLabel(QuickItems.labels[QuickItems.WIFI], insetX = 93.dp)
                    QuickSwitch(st.wifi)
                }
                RowItem(QuickItems.PERF, onPick) {
                    QuickLabel(QuickItems.labels[QuickItems.PERF], insetX = 93.dp)
                    QuickSwitch(st.perfHud)
                }
                RowItem(QuickItems.ALL, onPick) {
                    QuickLabel(QuickItems.labels[QuickItems.ALL], insetX = 93.dp)
                    Box(
                        Modifier.fillMaxSize().padding(end = 88.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        ChevronGlyph(CHEVRON_FG, 40.dp)
                    }
                }
            }
        }

    }
}

/**
 * 分隔线：头部下那条左缩进 40、其余 68，右端统一 651（面板宽 714）。
 * 焦点行的上下两条让位给黑卡 + 渐变环。
 */
private fun DrawScope.drawRules(index: Int) {
    val focusTop = rowTopOf(index).toPx() - 8.dp.toPx()
    val focusBottom = (rowTopOf(index) + ROW_H).toPx() + 8.dp.toPx()
    for (i in 0..QuickItems.COUNT) {
        val y = HEADER_H + ROW_H * i
        val px = y.toPx()
        if (px < focusTop || px > focusBottom) {
            drawLine(
                color = RULE,
                start = Offset((if (i == 0) 40.dp else 68.dp).toPx(), px),
                end = Offset(651.dp.toPx(), px),
                strokeWidth = 1.dp.toPx()
            )
        }
    }
}

/** 顶部：时钟 +（飞行模式图标 / Wi-Fi）+ 电池，和主页右上角同一套排版。 */
@Composable
private fun HeaderRow(st: QuickState, c: DroidHandColors) {
    Box(Modifier.fillMaxWidth().height(HEADER_H)) {
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 88.dp, end = 64.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                st.clock,
                color = c.text,
                fontSize = 30.sp,
                fontWeight = dhW(FontWeight.Medium),
                letterSpacing = 0.4.sp
            )
            Spacer(Modifier.width(14.dp))
            if (st.flight) AirplaneGlyph(c.text, 30.dp) else Glyph(Glyph.WIFI, c.text, 54.dp, strokeWidth = 3.2.dp)
            Spacer(Modifier.width(14.dp))
            BatteryGlyph(st.battery, c.text, 58.dp, strokeWidth = 3.6.dp)
            // 这里没有百分比数字，充电闪电跟在电池右侧（与顶栏同一取色）
            if (st.charging) {
                Spacer(Modifier.width(6.dp))
                ChargeBoltGlyph(chargeGreen(c.bg), 26.dp)
            }
        }
    }
}

/** 一行可聚焦内容。触摸点按 = App 把焦点移过去并激活（滑条行只移焦点）。 */
@Composable
private fun RowItem(item: Int, onPick: (Int) -> Unit, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(ROW_H)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onPick(item) },
        contentAlignment = Alignment.CenterStart,
        content = content
    )
}

@Composable
private fun QuickLabel(text: String, insetX: Dp) {
    Box(Modifier.fillMaxSize().padding(start = insetX), contentAlignment = Alignment.CenterStart) {
        Text(text, color = Color.White, fontSize = 34.sp, fontWeight = dhW(FontWeight.Normal))
    }
}

/** 开关：74×40 轨道 + 白色圆钮；开态蓝轨、关态灰轨。 */
@Composable
private fun QuickSwitch(on: Boolean) {
    val p by animateFloatAsState(if (on) 1f else 0f, tween(140), label = "qsSwitch")
    Box(Modifier.fillMaxSize().padding(end = 86.dp), contentAlignment = Alignment.CenterEnd) {
        Box(
            Modifier.size(74.dp, 40.dp).drawBehind {
                drawRoundRect(
                    color = lerp(TRACK_OFF, ACCENT, p),
                    cornerRadius = CornerRadius(size.height / 2f)
                )
                val knob = size.height - 6.dp.toPx()
                val x = 3.dp.toPx() + knob / 2f + (size.width - knob - 6.dp.toPx()) * p
                drawCircle(Color.White, knob / 2f, Offset(x, size.height / 2f))
            }
        )
    }
}

/**
 * 亮度 / 音量滑条：52dp 图标 + 483dp 轨道（x 144–627），蓝色填充到白色圆钮。
 * 轨道上支持触摸点按/拖动（之前只有手柄左右键，触摸用户会觉得「拖不动」）。
 */
@Composable
private fun SliderRow(value: Int, isVolume: Boolean, onSlide: (Int) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.align(Alignment.CenterStart).padding(start = 62.dp).size(52.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isVolume) SpeakerGlyph(Color.White, 52.dp) else SunGlyph(Color.White, 52.dp)
        }
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 144.dp, end = 87.dp)
                .fillMaxWidth()
                .height(44.dp)
                .pointerInput(isVolume) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        fun pct(x: Float): Int =
                            ((x / size.width) * 100f).toInt().coerceIn(0, 100)
                        onSlide(pct(down.position.x))
                        down.consume()
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            onSlide(pct(ch.position.x))
                            ch.consume()
                        }
                    }
                }
                .drawBehind {
                    val cy = size.height / 2f
                    val th = 10.dp.toPx()
                    drawRoundRect(
                        color = TRACK_OFF,
                        topLeft = Offset(0f, cy - th / 2f),
                        size = Size(size.width, th),
                        cornerRadius = CornerRadius(th / 2f)
                    )
                    val knob = 44.dp.toPx()
                    val kx = knob / 2f + (size.width - knob) * (value.coerceIn(0, 100) / 100f)
                    drawRoundRect(
                        color = ACCENT,
                        topLeft = Offset(0f, cy - th / 2f),
                        size = Size(kx, th),
                        cornerRadius = CornerRadius(th / 2f)
                    )
                    drawCircle(Color.White, knob / 2f, Offset(kx, cy))
                }
        )
    }
}

@Composable
private fun SunGlyph(tint: Color, size: Dp) {
    Box(
        Modifier.size(size).drawBehind {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val stroke = this.size.minDimension * 0.075f
            val r = this.size.minDimension * 0.19f
            drawCircle(tint, r, Offset(cx, cy), style = Stroke(stroke))
            val inner = r + this.size.minDimension * 0.12f
            val outer = this.size.minDimension * 0.44f
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                val dx = Math.cos(a).toFloat()
                val dy = Math.sin(a).toFloat()
                drawLine(
                    color = tint,
                    start = Offset(cx + dx * inner, cy + dy * inner),
                    end = Offset(cx + dx * outer, cy + dy * outer),
                    strokeWidth = stroke
                )
            }
        }
    )
}

@Composable
private fun SpeakerGlyph(tint: Color, size: Dp) {
    Box(
        Modifier.size(size).drawBehind {
            val w = this.size.width
            val h = this.size.height
            val path = Path().apply {
                moveTo(w * 0.08f, h * 0.36f)
                lineTo(w * 0.26f, h * 0.36f)
                lineTo(w * 0.48f, h * 0.14f)
                lineTo(w * 0.48f, h * 0.86f)
                lineTo(w * 0.26f, h * 0.64f)
                lineTo(w * 0.08f, h * 0.64f)
                close()
            }
            drawPath(path, tint)
            val sx = w * 0.56f
            for (k in 1..2) {
                val rr = w * (0.10f + 0.12f * k)
                drawArc(
                    color = tint,
                    startAngle = -55f,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(sx - rr, h / 2f - rr),
                    size = Size(rr * 2f, rr * 2f),
                    style = Stroke(w * 0.06f)
                )
            }
        }
    )
}

@Composable
private fun AirplaneGlyph(tint: Color, size: Dp) {
    Box(
        Modifier.size(size).drawBehind {
            val w = this.size.width
            val h = this.size.height
            val path = Path().apply {
                moveTo(w * 0.46f, h * 0.03f)
                lineTo(w * 0.58f, h * 0.03f)
                lineTo(w * 0.68f, h * 0.42f)
                lineTo(w * 0.96f, h * 0.60f)
                lineTo(w * 0.96f, h * 0.70f)
                lineTo(w * 0.58f, h * 0.58f)
                lineTo(w * 0.54f, h * 0.84f)
                lineTo(w * 0.66f, h * 0.96f)
                lineTo(w * 0.62f, h * 0.97f)
                lineTo(w * 0.46f, h * 0.89f)
                lineTo(w * 0.30f, h * 0.97f)
                lineTo(w * 0.26f, h * 0.96f)
                lineTo(w * 0.38f, h * 0.84f)
                lineTo(w * 0.34f, h * 0.58f)
                lineTo(w * 0.02f, h * 0.70f)
                lineTo(w * 0.02f, h * 0.60f)
                lineTo(w * 0.28f, h * 0.42f)
                close()
            }
            drawPath(path, tint)
        }
    )
}

/**
 * 二级窗口（Wi-Fi / 蓝牙）：左侧 884×880 的卡片，和线稿一致。
 *
 * 出现方式按用户定的交互：面板焦点停在 Wi-Fi/蓝牙行约 0.8s → 自动弹预览（[entered]=false，
 * 只展示不抢按键）；此时按 ← 进入操作态（[entered]=true），方向键在列表里选网络、A 连接、
 * B 返回面板。面板行上的 A 仍然是开关，老习惯不变。
 */
@Composable
private fun ChevronGlyph(tint: Color, size: Dp) {
    Box(
        Modifier.size(size).drawBehind {
            val w = this.size.width
            val h = this.size.height
            val stroke = size.toPx() * 0.09f
            drawLine(
                color = tint,
                start = Offset(w * 0.32f, h * 0.24f),
                end = Offset(w * 0.62f, h * 0.5f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = tint,
                start = Offset(w * 0.62f, h * 0.5f),
                end = Offset(w * 0.32f, h * 0.76f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
    )
}
