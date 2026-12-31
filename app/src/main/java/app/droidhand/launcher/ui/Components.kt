package app.droidhand.launcher.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.animation.core.RepeatMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import coil.compose.AsyncImage
import app.droidhand.launcher.R
import app.droidhand.launcher.data.FrontendExport
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.GameEntry
import java.io.File

/** The ring around whatever has focus: a cyan → violet → pink sweep. */
// 焦点环：蓝 → 紫（#0266D8 → #AA8CFE）
val FOCUS_SWEEP = DFocus.sweep

/**
 * The sweep travels: a full turn every 3.4 s.
 * One transition is shared by the tile and the bar button, so both turn in step.
 */

/**
 * 弹层背景吞掉所有触摸（点击 + 拖动）：Compose 的叠加层默认不阻断命中测试，
 * 弹层打开时点击会穿透到底下页面的 tile/dock。挂在弹层全屏遮罩 Box 上即可。
 * 弹层卡片在子层级，先于父级命中，所以卡片内部交互不受影响。
 */
fun Modifier.blockTouches(): Modifier = this.pointerInput(Unit) {
    // 只监听、不消费：自己成为命中目标 → 下层页面不再收到事件；
    // 事件链上的子级按钮（先于父级处理）照常响应。
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent()
        }
    }
}

private const val SWEEP_FRAME_MS = 66L

/**
 * 焦点环扫光角度（3.4 秒一圈）。
 *
 * 原来用 rememberInfiniteTransition 会按屏幕刷新率逐帧重绘——RP6 是 120Hz 屏，主页一直有
 * 选中磁贴焦点环 + Dock 选中环两个无限动画在跑，前台待机时 CPU/GPU 无法休眠、功耗偏高。
 * 这里改成 66ms 一跳（约 15fps）：一圈时长不变、观感仍平滑，但每帧唤醒次数降到约 1/8。
 */
@Composable
fun sweepAngle(): Float {
    if (activeMotionMode == 2) return 0f
    val angle by produceState(initialValue = 0f) {
        var a = 0f
        while (true) {
            delay(SWEEP_FRAME_MS)
            val dur = activeFocusDurationMs.coerceAtLeast(400).toFloat()
            val step = 360f * (SWEEP_FRAME_MS / dur)
            a += step
            if (a >= 360f) a -= 360f
            value = a
        }
    }
    return angle
}

/** A linear gradient across a box, turned to `angle`, used as a stroke for the focus ring. */
fun sweepBrush(w: Float, h: Float, angle: Float): Brush {
    val cx = w / 2f
    val cy = h / 2f
    val rad = Math.toRadians(angle.toDouble())
    val dx = (Math.cos(rad) * w * 0.55).toFloat()
    val dy = (Math.sin(rad) * h * 0.55).toFloat()
    val colors = activeFocusSweep.ifEmpty { DFocus.sweep }
    return Brush.linearGradient(
        colors = colors + colors.first(),
        start = androidx.compose.ui.geometry.Offset(cx - dx, cy - dy),
        end = androidx.compose.ui.geometry.Offset(cx + dx, cy + dy)
    )
}

enum class Glyph {
    ALBUM, LIST, TV, GEAR, POWER, WIFI, BATTERY, BLUETOOTH, PLUS, CONTROLLER, GLOBE, BAG, CLOUD, PHONE,
    /** Bottom-bar art: C-frame, chat, stacked cards, sun. */
    CFRAME, CHAT, STACK, SUN, APP_GRID, STORE,
    /** 十字键四向：十字框 + 该方向臂上的小三角。 */
    PAD_UP, PAD_DOWN, PAD_LEFT, PAD_RIGHT,
}

/** 十字键的方向；提示里一个方向一个图标。 */
enum class PadDir { UP, DOWN, LEFT, RIGHT }

fun padGlyph(d: PadDir): Glyph = when (d) {
    PadDir.UP -> Glyph.PAD_UP
    PadDir.DOWN -> Glyph.PAD_DOWN
    PadDir.LEFT -> Glyph.PAD_LEFT
    PadDir.RIGHT -> Glyph.PAD_RIGHT
}

/** 提示里的十字键写法（▲▼◀▶ / ◀▶）→ 要画的图标；不是十字键就返回 null。 */
fun padDirs(label: String): List<PadDir>? = when (label) {
    "▲" -> listOf(PadDir.UP)
    "▲▼" -> listOf(PadDir.UP, PadDir.DOWN)
    "▼" -> listOf(PadDir.DOWN)
    "◀" -> listOf(PadDir.LEFT)
    "▶" -> listOf(PadDir.RIGHT)
    "◀▶", "◀ ▶" -> listOf(PadDir.LEFT, PadDir.RIGHT)
    else -> null
}

/** 手画的十字键：细线十字框，末端一个小实心三角指方向，和别的 Glyph 同一套笔画。 */
private fun DrawScope.drawPad(tint: Color, s: Float, lw: Float, dir: PadDir) {
    val c = center
    val arm = s * 0.165f
    val len = s * 0.450f
    val box = Path().apply {
        moveTo(c.x - arm, c.y - len); lineTo(c.x + arm, c.y - len)
        lineTo(c.x + arm, c.y - arm); lineTo(c.x + len, c.y - arm)
        lineTo(c.x + len, c.y + arm); lineTo(c.x + arm, c.y + arm)
        lineTo(c.x + arm, c.y + len); lineTo(c.x - arm, c.y + len)
        lineTo(c.x - arm, c.y + arm); lineTo(c.x - len, c.y + arm)
        lineTo(c.x - len, c.y - arm); lineTo(c.x - arm, c.y - arm)
        close()
    }
    drawPath(box, tint, style = Stroke(s * 0.058f, cap = StrokeCap.Round, join = StrokeJoin.Round))

    val hw = s * 0.115f
    val tip = s * 0.315f
    val base = s * 0.105f
    val tri = Path().apply {
        when (dir) {
            PadDir.UP -> {
                moveTo(c.x, c.y - tip); lineTo(c.x - hw, c.y - base); lineTo(c.x + hw, c.y - base)
            }
            PadDir.DOWN -> {
                moveTo(c.x, c.y + tip); lineTo(c.x - hw, c.y + base); lineTo(c.x + hw, c.y + base)
            }
            PadDir.LEFT -> {
                moveTo(c.x - tip, c.y); lineTo(c.x - base, c.y - hw); lineTo(c.x - base, c.y + hw)
            }
            PadDir.RIGHT -> {
                moveTo(c.x + tip, c.y); lineTo(c.x + base, c.y - hw); lineTo(c.x + base, c.y + hw)
            }
        }
        close()
    }
    drawPath(tri, tint)
}

/**
 * 顶栏小图标专用版本（主页 / 快速设置右上角）：图形与 [Glyph] 完全一致，
 * 只额外允许指定线宽（设计稿里顶栏图标的笔画粗细与文字竖笔对齐，不再随画布等比缩放）。
 * strokeWidth 为 null 时沿用原来的 s * 0.085f。
 */
@Composable
fun Glyph(g: Glyph, tint: Color, size: Dp, modifier: Modifier = Modifier, strokeWidth: Dp? = null) {
    Canvas(modifier.size(size)) {
        val s = minOf(this.size.width, this.size.height)
        val lw = (if (strokeWidth != null) strokeWidth.toPx() else s * 0.085f) * activeGlyphScale
        val cap = if (activeGlyphRound == 2) StrokeCap.Butt else StrokeCap.Round
        val join = if (activeGlyphRound == 2) StrokeJoin.Miter else StrokeJoin.Round
        val stroke = Stroke(width = lw, cap = cap, join = join)
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        when (g) {
            Glyph.ALBUM -> {
                val w = s * 0.72f
                val h = s * 0.58f
                val tl = Offset(c.x - w / 2, c.y - h / 2)
                drawRoundRect(tint, tl, Size(w, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.09f), style = stroke)
                drawCircle(tint, s * 0.055f, Offset(tl.x + w * 0.26f, tl.y + h * 0.28f))
                drawPath(
                    Path().apply {
                        moveTo(tl.x + w * 0.06f, tl.y + h * 0.88f)
                        lineTo(tl.x + w * 0.42f, tl.y + h * 0.44f)
                        lineTo(tl.x + w * 0.66f, tl.y + h * 0.70f)
                        lineTo(tl.x + w * 0.78f, tl.y + h * 0.56f)
                        lineTo(tl.x + w * 0.94f, tl.y + h * 0.88f)
                    },
                    tint, style = stroke
                )
            }
            Glyph.LIST -> {
                val w = s * 0.60f
                val gap = s * 0.17f
                for (i in -1..1) {
                    val y = c.y + i * gap
                    drawLine(tint, Offset(c.x - w / 2, y), Offset(c.x + w / 2, y), lw * 1.05f, StrokeCap.Round)
                }
            }
            Glyph.APP_GRID -> {
                val cell = s * 0.13f
                val step = s * 0.24f
                for (row in -1..1) for (col in -1..1) {
                    drawRoundRect(
                        tint,
                        Offset(c.x + col * step - cell / 2, c.y + row * step - cell / 2),
                        Size(cell, cell),
                        androidx.compose.ui.geometry.CornerRadius(cell * 0.24f)
                    )
                }
            }
            Glyph.TV -> {
                val w = s * 0.74f
                val h = s * 0.50f
                drawRoundRect(tint, Offset(c.x - w / 2, c.y - h / 2 - s * 0.06f), Size(w, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.07f), style = stroke)
                drawLine(tint, Offset(c.x - s * 0.13f, c.y + h / 2 + s * 0.10f), Offset(c.x + s * 0.13f, c.y + h / 2 + s * 0.10f), lw, StrokeCap.Round)
                drawLine(tint, Offset(c.x, c.y + h / 2 - s * 0.06f), Offset(c.x, c.y + h / 2 + s * 0.10f), lw, StrokeCap.Round)
            }
            Glyph.GEAR -> {
                drawCircle(tint, s * 0.24f, c, style = Stroke(lw * 1.3f))
                drawCircle(tint, s * 0.08f, c, style = Stroke(lw * 1.1f))
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val r1 = s * 0.24f
                    val r2 = s * 0.36f
                    drawLine(
                        tint,
                        Offset(c.x + (r1 * Math.cos(a)).toFloat(), c.y + (r1 * Math.sin(a)).toFloat()),
                        Offset(c.x + (r2 * Math.cos(a)).toFloat(), c.y + (r2 * Math.sin(a)).toFloat()),
                        lw * 1.3f, StrokeCap.Round
                    )
                }
            }
            Glyph.POWER -> {
                // 310° start / 280° sweep leaves the gap at the TOP, where a power mark belongs.
                drawArc(
                    tint, 310f, 280f, false,
                    topLeft = Offset(c.x - s * 0.30f, c.y - s * 0.30f),
                    size = Size(s * 0.60f, s * 0.60f),
                    style = stroke
                )
                drawLine(tint, Offset(c.x, c.y - s * 0.44f), Offset(c.x, c.y - s * 0.06f), lw, StrokeCap.Round)
            }
            Glyph.WIFI -> {
                // 三条弧共用一个圆心（原来每条弧各算各的偏移，看着像一把伞）。
                val apex = Offset(c.x, c.y + s * 0.24f)
                for (i in 0 until 3) {
                    val r = s * (0.17f + i * 0.135f)
                    drawArc(
                        tint, 213f, 114f, false,
                        topLeft = Offset(apex.x - r, apex.y - r),
                        size = Size(r * 2, r * 2),
                        // 显式指定线宽时（顶栏）按该线宽画；否则沿用原来的 0.95 折
                        style = Stroke(if (strokeWidth != null) lw else lw * 0.95f, cap = StrokeCap.Round)
                    )
                }
                drawCircle(tint, s * 0.055f, Offset(apex.x, apex.y - s * 0.02f))
            }
            Glyph.BLUETOOTH -> {
                // 经典蓝牙符文：一条竖线 + 上下两个 V 形
                val top = Offset(c.x, c.y - s * 0.44f)
                val bottom = Offset(c.x, c.y + s * 0.44f)
                val rightUp = Offset(c.x + s * 0.26f, c.y - s * 0.22f)
                val leftDown = Offset(c.x - s * 0.26f, c.y + s * 0.22f)
                val rightDown = Offset(c.x + s * 0.26f, c.y + s * 0.22f)
                val leftUp = Offset(c.x - s * 0.26f, c.y - s * 0.22f)
                val btW = if (strokeWidth != null) lw else lw * 0.9f
                drawLine(tint, top, bottom, btW, StrokeCap.Round)
                drawLine(tint, top, rightUp, btW, StrokeCap.Round)
                drawLine(tint, rightUp, leftDown, btW, StrokeCap.Round)
                drawLine(tint, bottom, rightDown, btW, StrokeCap.Round)
                drawLine(tint, rightDown, leftUp, btW, StrokeCap.Round)
            }
            Glyph.BATTERY -> {
                val w = s * 0.72f
                val h = s * 0.38f
                drawRoundRect(tint, Offset(c.x - w / 2, c.y - h / 2), Size(w, h), androidx.compose.ui.geometry.CornerRadius(s * 0.06f), style = Stroke(lw * 0.8f))
                drawRoundRect(tint, Offset(c.x + w / 2 + s * 0.02f, c.y - h * 0.22f), Size(s * 0.05f, h * 0.44f), androidx.compose.ui.geometry.CornerRadius(s * 0.02f))
            }
            Glyph.PLUS -> {
                drawLine(tint, Offset(c.x - s * 0.22f, c.y), Offset(c.x + s * 0.22f, c.y), lw, StrokeCap.Round)
                drawLine(tint, Offset(c.x, c.y - s * 0.22f), Offset(c.x, c.y + s * 0.22f), lw, StrokeCap.Round)
            }
            Glyph.GLOBE -> {
                drawCircle(tint, s * 0.34f, c, style = stroke)
                drawOval(
                    tint,
                    topLeft = Offset(c.x - s * 0.14f, c.y - s * 0.34f),
                    size = Size(s * 0.28f, s * 0.68f),
                    style = Stroke(lw * 0.85f)
                )
                drawLine(tint, Offset(c.x - s * 0.34f, c.y), Offset(c.x + s * 0.34f, c.y), lw * 0.85f, StrokeCap.Round)
            }
            Glyph.BAG -> {
                val w = s * 0.62f
                val h = s * 0.52f
                drawRoundRect(
                    tint,
                    Offset(c.x - w / 2, c.y - h / 2 + s * 0.08f),
                    Size(w, h),
                    androidx.compose.ui.geometry.CornerRadius(s * 0.07f),
                    style = stroke
                )
                drawArc(
                    tint, 180f, 180f, false,
                    topLeft = Offset(c.x - w * 0.28f, c.y - h / 2 - s * 0.06f),
                    size = Size(w * 0.56f, h * 0.56f),
                    style = Stroke(lw * 0.9f, cap = StrokeCap.Round)
                )
            }
            Glyph.CLOUD -> {
                val path = Path().apply {
                    moveTo(c.x - s * 0.34f, c.y + s * 0.16f)
                    cubicTo(c.x - s * 0.46f, c.y + s * 0.16f, c.x - s * 0.44f, c.y - s * 0.08f, c.x - s * 0.26f, c.y - s * 0.08f)
                    cubicTo(c.x - s * 0.24f, c.y - s * 0.32f, c.x + s * 0.10f, c.y - s * 0.34f, c.x + s * 0.14f, c.y - s * 0.12f)
                    cubicTo(c.x + s * 0.38f, c.y - s * 0.14f, c.x + s * 0.40f, c.y + s * 0.16f, c.x + s * 0.22f, c.y + s * 0.16f)
                    close()
                }
                drawPath(path, tint, style = stroke)
            }
            Glyph.PHONE -> {
                val w = s * 0.40f
                val h = s * 0.62f
                drawRoundRect(
                    tint,
                    Offset(c.x - w / 2, c.y - h / 2),
                    Size(w, h),
                    androidx.compose.ui.geometry.CornerRadius(s * 0.08f),
                    style = stroke
                )
                drawLine(tint, Offset(c.x - w * 0.22f, c.y + h * 0.34f), Offset(c.x + w * 0.22f, c.y + h * 0.34f), lw * 0.9f, StrokeCap.Round)
            }
            Glyph.CONTROLLER -> {
                val w = s * 0.78f
                val h = s * 0.44f
                drawRoundRect(tint, Offset(c.x - w / 2, c.y - h / 2), Size(w, h), androidx.compose.ui.geometry.CornerRadius(h * 0.5f), style = stroke)
                drawCircle(tint, s * 0.045f, Offset(c.x - w * 0.24f, c.y))
                drawCircle(tint, s * 0.045f, Offset(c.x + w * 0.24f, c.y - s * 0.05f))
            }
            Glyph.CFRAME -> {
                val w = s * 0.62f
                val h = s * 0.62f
                drawRoundRect(tint, Offset(c.x - w / 2, c.y - h / 2), Size(w, h), androidx.compose.ui.geometry.CornerRadius(s * 0.10f), style = stroke)
                drawArc(tint, 90f, 280f, false,
                    topLeft = Offset(c.x - s * 0.17f, c.y - s * 0.17f), size = Size(s * 0.34f, s * 0.34f),
                    style = stroke)
            }
            Glyph.CHAT -> {
                val w = s * 0.66f
                val h = s * 0.50f
                val tl = Offset(c.x - w / 2, c.y - h / 2 - s * 0.05f)
                drawRoundRect(tint, tl, Size(w, h), androidx.compose.ui.geometry.CornerRadius(s * 0.10f), style = stroke)
                drawPath(Path().apply {
                    moveTo(c.x - w * 0.18f, c.y + h * 0.42f)
                    lineTo(c.x - w * 0.06f, c.y + h * 0.12f)
                    lineTo(c.x + w * 0.06f, c.y + h * 0.42f)
                }, tint, style = stroke)
                for (i in 0 until 2) {
                    val y = tl.y + h * (0.36f + i * 0.24f)
                    drawLine(tint, Offset(tl.x + w * 0.22f, y), Offset(tl.x + w * 0.78f, y), lw * 0.9f, StrokeCap.Round)
                }
            }
            Glyph.STACK -> {
                val w = s * 0.58f
                val h = s * 0.34f
                drawRoundRect(tint, Offset(c.x - w / 2, c.y - h / 2 - s * 0.14f), Size(w, h), androidx.compose.ui.geometry.CornerRadius(s * 0.05f), style = stroke)
                drawRoundRect(tint, Offset(c.x - w / 2, c.y - h / 2 + s * 0.14f), Size(w, h), androidx.compose.ui.geometry.CornerRadius(s * 0.05f), style = stroke)
            }
            Glyph.SUN -> {
                drawCircle(tint, s * 0.15f, c, style = stroke)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    drawLine(tint,
                        Offset(c.x + (s * 0.25f * Math.cos(a)).toFloat(), c.y + (s * 0.25f * Math.sin(a)).toFloat()),
                        Offset(c.x + (s * 0.38f * Math.cos(a)).toFloat(), c.y + (s * 0.38f * Math.sin(a)).toFloat()),
                        lw, StrokeCap.Round)
                }
            }
            Glyph.STORE -> {
                // 商店：屋顶雨棚 + 店体 + 门
                val w = s * 0.62f
                val top = c.y - s * 0.28f
                val bottom = c.y + s * 0.28f
                val left = c.x - w / 2f
                drawPath(Path().apply {
                    moveTo(left, top + s * 0.14f)
                    lineTo(left + s * 0.06f, top)
                    lineTo(left + w - s * 0.06f, top)
                    lineTo(left + w, top + s * 0.14f)
                    close()
                }, tint, style = stroke)
                drawRoundRect(
                    tint,
                    Offset(left + s * 0.02f, top + s * 0.14f),
                    Size(w - s * 0.04f, s * 0.34f),
                    androidx.compose.ui.geometry.CornerRadius(s * 0.04f),
                    style = stroke,
                )
                drawRoundRect(
                    tint,
                    Offset(c.x - s * 0.075f, bottom - s * 0.12f),
                    Size(s * 0.15f, s * 0.12f),
                    androidx.compose.ui.geometry.CornerRadius(s * 0.02f),
                    style = stroke,
                )
            }
            Glyph.PAD_UP -> drawPad(tint, s, lw, PadDir.UP)
            Glyph.PAD_DOWN -> drawPad(tint, s, lw, PadDir.DOWN)
            Glyph.PAD_LEFT -> drawPad(tint, s, lw, PadDir.LEFT)
            Glyph.PAD_RIGHT -> drawPad(tint, s, lw, PadDir.RIGHT)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameTile(
    entry: GameEntry,
    cover: String?,
    selected: Boolean,
    onClick: () -> Unit,
    /** 长按（触屏长按进入多选）；为 null 时不响应长按。 */
    onLongClick: (() -> Unit)? = null,
    size: Dp = D.tile,
    radius: Dp = D.tileRadius,
    /** true = 选中放大 + 环淡入 + 按压缩放；false = 改动前那种"只是换个环"的样子。 */
    fx: Boolean = true,
    ringStyle: Int = 0,
    ringWidth: Dp = 4.dp,
    runningBadgeStyle: Int = 0,
    /** P4-1「正在游玩」徽标：这张卡是不是那个还在后台跑着的游戏（调用方已核对 key 与存活）。 */
    running: Boolean = false,
    /** 徽标里的头像：用户头像（res 名 / 本地文件）；null = 默认剪影。 */
    runningAvatar: String? = null,
    runningUserName: String = "",
    /** 1.0.289：只显示 build 好的游戏，卡片不再画准备状态角标。 */
    readyState: FrontendExport.State = FrontendExport.State.UNKNOWN,
) {
    val c = LocalDroidHand.current
    // 选中放大不推挤别人、也不压住别人：item 占位始终是 size，内部再按 size * D.tileFocusMax
    // 预留一个盒子（requiredSize 让它超出父约束但保持居中）。卡片在盒子里居中，放大到上限时
    // 正好填满盒子，多出来的面积全部落在盒子留白里——既不重排，也不会盖到隔壁卡片。
    val slot = size
    // 盒子要装得下"放大后的卡片 + 外侧的环"，放大到上限时正好填满。
    val box = (size + D.tileRingGrow * 2) * D.tileFocusMax
    // 焦点动画：选中时卡片不放大，仅靠焦点环与按压反馈（340ms 过渡），
    // 焦点环同步淡入；手指按下再压到 0.96，松手弹回，触屏也有"按下去"的手感。
    // 经典模式把时长设为 0：焦点值立即到位（环直接出现，不淡入），也不做放大和按压缩放。
    val focus by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(if (fx) D.tileAnimMs else 0, easing = FastOutSlowInEasing),
        label = "tileFocus"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (fx && pressed) 0.96f else 1f,
        animationSpec = tween(if (fx) 90 else 0),
        label = "tilePress"
    )
    // 环单独用一条更快的淡入：切卡时框马上到位，不用等卡片放大完。
    val ringAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(if (fx) 140 else 0),
        label = "tileRing"
    )
    val scale = if (fx) (1f + (D.tileFocusMax - 1f) * focus) * press else 1f
    // 第一层：占位盒。尺寸恒定，所以邻居不会移动、也不会重排。
    Box(Modifier.size(slot), contentAlignment = Alignment.Center) {
        // 第二层：预留盒。按放大上限向四周扩，多出来的面积正好落进两卡之间的空隙。
        Box(Modifier.requiredSize(box), contentAlignment = Alignment.Center) {
            // 第三层：卡片与焦点环一起缩放，最大正好等于预留盒，永远不越界、不被裁。
            Box(
                Modifier
                    .size(slot)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(size)
                        .clip(RoundedCornerShape(radius))
                        .background(tileColorFor(entry.name))
                        .combinedClickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { onClick() },
                            onLongClick = onLongClick,
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val file = remember(cover) { cover?.let { File(it) }?.takeIf { it.isFile } }
                    if (file != null) {
                        AsyncImage(
                            model = file,
                            contentDescription = entry.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(size)
                        )
                    } else {
                        // No cover art: a flat colour with two big letters reads as a broken image. Instead
                        // draw a soft gradient card with the actual title, so every tile says what it is.
                        val base = tileColorFor(entry.name)
                        Box(
                            Modifier
                                .size(size)
                                .background(
                                    Brush.linearGradient(
                                        listOf(lerp(base, c.mediaOn, 0.16f), lerp(base, c.shade, 0.30f))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                labelFor(entry.name),
                                color = c.mediaOn.copy(alpha = 0.96f),
                                fontSize = fontFor(labelFor(entry.name)),
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                lineHeight = fontFor(labelFor(entry.name)) * 1.18f,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        }
                    }
                    // P4-1：「正在游玩」贴在卡片右下角，随卡片一起缩放。
                    // 聚焦卡 = 大头像+胶囊；非聚焦卡 = 右下角小胶囊（纯文字），不随焦点消失。
                    if (running) {
                        if (selected) {
                            RunningBadge(
                                avatar = runningAvatar,
                                name = runningUserName,
                                modifier = Modifier.align(Alignment.BottomEnd),
                                style = runningBadgeStyle,
                            )
                        } else {
                            RunningMiniBadge(modifier = Modifier.align(Alignment.BottomEnd), style = runningBadgeStyle)
                        }
                    }
                }
                // 焦点环画在卡片外侧（收细贴边），随卡片一起缩放。
                // 卡片间距 20dp，焦点环外扩按当前几何预留。
                FocusRing(slot = slot, box = box, radius = radius, alpha = ringAlpha, style = ringStyle, width = ringWidth)
          }
        }
    }
}

/**
 * P4-1「正在游玩」徽标（1920×1080 设计空间）：
 * 头像 = 粉底 d76 + 白环 10（外径 96）；胶囊 = 237×66、圆角 33、白描边 3、字 32、左右内边距 ≈53。
 * 位置：胶囊外框距卡右 25、距卡底 26，头像外框底距卡底 14。
 * 用 BottomEnd + padding(end 25, bottom 12) + 行内垂直居中还原：胶囊底距 24、头像底距 12（各差 2px 内）。
 * 所有尺寸乘 wRatio，超宽屏不偏。
 */
@Composable
fun RunningBadge(avatar: String?, name: String, modifier: Modifier = Modifier, style: Int = 0) {
    val w = LocalPageWidth.current / 1920.dp
    val c = LocalDroidHand.current
    val mediaOn = c.mediaOn
    if (style == 2) {
        Box(modifier.padding(end = 20.dp * w, bottom = 18.dp * w)) {
            Text("正在游玩", color = mediaOn, fontSize = DType.body, fontWeight = FontWeight.Medium)
        }
        return
    }
    val badgeFace = DArt.badgeFace
    val badgeInk = DArt.badgeInk
    val ring = 96.dp * w
    val face = 76.dp * w
    val pillH = 66.dp * w
    val stroke = 3.dp * w
    val padX = 53.dp * w
    Box(modifier.padding(end = 25.dp * w, bottom = 12.dp * w)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 白环就是"底色圆"：白底 d96 上盖粉底 d76，环厚自然等于 (96-76)/2 = 10。
            Box(
                Modifier.size(ring).background(mediaOn, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.size(face).clip(CircleShape).background(badgeFace),
                    contentAlignment = Alignment.Center
                ) {
                    AvatarImage(
                        avatar = avatar,
                        name = name,
                        modifier = Modifier.size(face).clip(CircleShape),
                        letterColor = badgeInk
                    )
                }
            }
            // 胶囊：黑底 + 白描边 + 左右 53 内边距；宽度由四个字撑开（≈237）。
            Box(
                Modifier
                    .height(pillH)
                    .clip(RoundedCornerShape(if (style == 1) 14.dp * w else pillH / 2))
                    .background(c.shade)
                    .border(stroke, mediaOn, RoundedCornerShape(if (style == 1) 14.dp * w else pillH / 2))
                    .padding(horizontal = padX),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "正在游玩",
                    color = mediaOn,
                    fontSize = DType.title,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * 非聚焦卡上的「正在游玩」小胶囊：右下角黑底白边纯文字，比聚焦卡的大徽标小一号，不带头像。
 */
@Composable
fun RunningMiniBadge(modifier: Modifier = Modifier, style: Int = 0) {
    val c = LocalDroidHand.current
    val w = LocalPageWidth.current / 1920.dp
    val pillH = 44.dp * w
    val stroke = 2.dp * w
    if (style == 2) {
        Box(modifier.padding(end = 14.dp * w, bottom = 14.dp * w)) {
            Text("正在游玩", color = c.mediaOn, fontSize = DType.bodySm, fontWeight = FontWeight.Medium)
        }
        return
    }
    val shape = RoundedCornerShape(if (style == 1) 8.dp * w else pillH / 2)
    Box(
        modifier
            .padding(end = 16.dp * w, bottom = 16.dp * w)
            .height(pillH)
            .clip(shape)
            .background(c.shade)
            .border(stroke, c.mediaOn, shape)
            .padding(horizontal = 16.dp * w),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "正在游玩",
            color = c.mediaOn,
            fontSize = DType.bodySm,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

/**
 * 焦点环：白色细边 + 青紫粉渐变粗边，随卡片一起缩放。
 * 关键点：Box 用整块预留盒的尺寸，线条全画在自己边界内。
 * 早先的做法是 size(slot) 且画到边界外、再挂 graphicsLayer{alpha}——alpha < 1 时
 * 这一层会被渲染进 386x386 的离屏缓冲再合成，边界外的环直接被裁掉，
 * 于是切卡时"彩色框迟迟不出现、只在四个角露一点"。
 */
@Composable
fun FocusRing(slot: Dp, box: Dp, radius: Dp, alpha: Float, style: Int = 0, width: Dp = 4.dp) {
    if (alpha <= 0.01f || style == 3) return
    val angle = sweepAngle()
    val c = LocalDroidHand.current
    val mediaOn = c.mediaOn
    Box(
        Modifier
            .size(box)
            .drawBehind {
                val slotPx = slot.toPx()
                val grow = D.tileRingGrow.toPx()
                val pad = 1.5.dp.toPx()
                val margin = (this.size.width - slotPx) / 2f
                val w = slotPx + grow * 2
                drawRoundRect(
                    color = mediaOn.copy(alpha = 0.32f),
                    topLeft = Offset(margin - grow + pad / 2, margin - grow + pad / 2),
                    size = Size(w - pad, w - pad),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius.toPx() + 4.dp.toPx()),
                    style = Stroke(1.5.dp.toPx()),
                    alpha = alpha
                )
                val strokeW = if (style == 2) 2.dp.toPx() else width.toPx()
                val tl = Offset(margin - grow + pad * 1.6f, margin - grow + pad * 1.6f)
                val sz = Size(w - pad * 3.2f, w - pad * 3.2f)
                val cr = androidx.compose.ui.geometry.CornerRadius(radius.toPx() + 4.dp.toPx() - pad)
                if (style == 0) {
                    drawRoundRect(brush = sweepBrush(w, w, angle), topLeft = tl, size = sz, cornerRadius = cr, style = Stroke(strokeW), alpha = alpha)
                } else {
                    drawRoundRect(color = c.name, topLeft = tl, size = sz, cornerRadius = cr, style = Stroke(strokeW), alpha = alpha)
                }
            }
    )
}

/** Text drawn on a cover-less tile: drop a trailing bracket tag and any release junk. */
private fun labelFor(name: String): String {
    val s = name.substringBefore('[').substringBefore('(').trim().trim('-', '·', ':', '_')
    return s.ifEmpty { name.trim() }.ifEmpty { "?" }
}

/** Rough width budget: CJK glyphs are about twice as wide as latin ones. */
private fun weight(s: String): Int = s.count { it.code > 0x2E7F } * 2 + s.count { it.code <= 0x2E7F }

private fun fontFor(s: String) = when {
    weight(s) <= 3 -> 62.sp
    weight(s) <= 5 -> 50.sp
    weight(s) <= 8 -> 40.sp
    weight(s) <= 12 -> 32.sp
    weight(s) <= 18 -> 25.sp
    else -> 20.sp
}

/**
 * One round button of the bottom bar. `tint` colours the mark; `filled` paints the whole circle with
 * it (the reference does that for the first, red button only). `wired` is false for the slots that
 * are still placeholders, so pressing one says so instead of doing nothing.
 */
data class BarItem(
    val glyph: Glyph,
    val label: String,
    val tint: Color? = null,
    val filled: Boolean = false,
    val wired: Boolean = true,
    /** 危险/退出语义项（电源）始终用主题 danger 色。 */
    val danger: Boolean = false,
    /** Bar artwork. */
    val art: Int? = null,
    val artLight: Int? = null,
)

/**
 * 液态玻璃底：dock 药丸和系统设置里的选中行共用同一份材质。
 * 参考图里那些"线"是背景透过玻璃看到的，所以这里不画装饰条纹：
 *   1) 底层压一层半透明主题色（文字靠自身颜色与描边保证可读）
 *   2) 内描边 + 顶部亮边 = 玻璃厚度
 * [corner] 圆角半径，药丸传一个很大的值（内部按半高收口），列表行传 10~12dp。
 */
@Composable
fun Modifier.liquidGlass(
    fallback: Color,
    corner: androidx.compose.ui.unit.Dp,
    topSheen: Float = 0.22f,
    edge: Float = 0.26f,
    forceOn: Boolean? = null,
    fillAlpha: Float = 0.55f,
): Modifier {
    // 总开关关掉：直接回到原来的实色
    if (!(forceOn ?: LocalGlassOn.current)) {
        return this.drawBehind { drawRect(fallback) }
    }
    val glassPct = LocalGlassStrength.current.coerceIn(0, 100)
    val effAlpha = if (forceOn != null) fillAlpha else (fillAlpha * (0.55f + 0.9f * glassPct / 100f)).coerceIn(0.2f, 0.95f)
    val c = LocalDroidHand.current
    val mediaOn = c.mediaOn
    val shade = c.shade
    return this.drawBehind {
        val w = size.width
        val h = size.height
        val r = androidx.compose.ui.geometry.CornerRadius(corner.toPx().coerceAtMost(h / 2f))
        drawRect(fallback.copy(alpha = effAlpha))
        // 折射感：上亮下暗——顶部厚玻璃的受光边
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(mediaOn.copy(alpha = topSheen), Color.Transparent),
                startY = 0f,
                endY = h * 0.30f,
            ),
            cornerRadius = r,
        )
        // 折射感：底部内侧压一道暗边，让玻璃看起来有厚度、不是色块
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, shade.copy(alpha = 0.16f)),
                startY = h * 0.62f,
                endY = h,
            ),
            cornerRadius = r,
        )
        // 光泽：一道很淡的斜向镜面（固定，不流动，避免像扫描线）
        val gloss = androidx.compose.ui.graphics.Path().apply {
            moveTo(0f, h)
            lineTo(0f, h * 0.55f)
            lineTo(w * 0.55f, 0f)
            lineTo(w, 0f)
            lineTo(w, h * 0.18f)
            lineTo(w * 0.18f, h)
            close()
        }
        drawPath(
            path = gloss,
            brush = Brush.linearGradient(
                colors = listOf(mediaOn.copy(alpha = 0.07f), Color.Transparent),
                start = androidx.compose.ui.geometry.Offset(0f, h),
                end = androidx.compose.ui.geometry.Offset(w * 0.7f, 0f),
            ),
        )
        drawRoundRect(
            color = mediaOn.copy(alpha = edge),
            cornerRadius = r,
            style = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx()),
        )
    }
}

/** dock 那根药丸：圆角按半高收口，就是满圆。 */
@Composable
fun Modifier.liquidGlassPill(fallback: Color, forceOn: Boolean? = null, fillAlpha: Float = 0.55f): Modifier =
    liquidGlass(fallback = fallback, corner = 999.dp, forceOn = forceOn, fillAlpha = fillAlpha)

@Composable
fun BottomBar(items: List<BarItem>, selected: Int, onActivate: (Int) -> Unit, settings: Settings? = null) {
    val c = LocalDroidHand.current
    val scale = (settings?.dockScale ?: 100).coerceIn(80, 120) / 100f
    val barH = D.barHeight * scale
    val btn = D.barButton * scale
    val slot = D.barSlot * scale
    val endPad = D.barEndPad * scale
    val dockStyle = settings?.dockStyle ?: 0
    val dockAlpha = (settings?.dockAlpha ?: 92).coerceIn(0, 100) / 100f
    val dockBg = settings?.takeIf { it.dockBgColor != 0 }?.let { Color(it.dockBgColor) } ?: c.pill
    val shape = RoundedCornerShape(barH / 2)
    val labels = settings?.dockLabels == true
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.align(Alignment.TopCenter)) {
            val dockMod = when (dockStyle) {
                2 -> Modifier.height(barH).clip(shape)
                1 -> Modifier.height(barH).shadow(6.dp, shape).clip(shape).background(dockBg.copy(alpha = dockAlpha))
                    .border(1.dp, c.divider, shape)
                else -> Modifier.height(barH).shadow(6.dp, shape).clip(shape)
                    .liquidGlassPill(dockBg, forceOn = true, fillAlpha = (dockAlpha * 0.62f).coerceIn(0.15f, 0.95f))
            }
            Row(
                dockMod.padding(horizontal = endPad),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { i, item ->
                    val isSel = i == selected
                    Box(Modifier.size(slot), contentAlignment = Alignment.Center) {
                        if (isSel && dockStyle != 2) {
                            val angle = sweepAngle()
                            Box(
                                Modifier
                                    .size(btn + 14.dp)
                                    .drawBehind {
                                        val w = 5.dp.toPx()
                                        drawCircle(
                                            brush = sweepBrush(size.width, size.height, angle),
                                            radius = size.minDimension / 2 - w / 2,
                                            style = Stroke(w)
                                        )
                                    }
                            )
                        }
                        val tint = when {
                            settings?.dockIconScheme == 1 -> Color(DOCK_CLASSIC_COLORS[i % DOCK_CLASSIC_COLORS.size])
                            settings?.dockIconScheme == 2 -> Color(dockIconColor(settings, i))
                            item.danger -> c.danger
                            isSel -> c.name
                            else -> c.icon
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(btn)
                                    .clip(CircleShape)
                                    .clickable { onActivate(i) },
                                contentAlignment = Alignment.Center
                            ) {
                                BarArt(item, btn * (if (item.wired) 0.98f else 0.82f), tint)
                            }
                            if (labels) {
                                Text(
                                    item.label,
                                    color = if (isSel) tint else c.sub,
                                    fontSize = 13.sp, maxLines = 1,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 电量图标：外框 + 右侧电极 + 按电量填充。
 * 充电不再把电池主体变绿——充电标识是画在百分比数字右侧的绿色闪电（ChargeBoltGlyph）。
 */
@Composable
fun BatteryGlyph(
    level: Int, tint: Color, size: Dp,
    strokeWidth: Dp? = null,
) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val w = s * 0.82f
        val h = s * 0.42f
        val lw = strokeWidth?.toPx() ?: (s * 0.075f)
        val left = (this.size.width - w - s * 0.07f) / 2f
        val top = (this.size.height - h) / 2f
        val corner = androidx.compose.ui.geometry.CornerRadius(h * 0.30f)
        drawRoundRect(tint, Offset(left, top), Size(w, h), corner, style = Stroke(lw))
        // 电极
        drawRoundRect(
            tint,
            Offset(left + w + lw * 0.5f, top + h * 0.30f),
            Size(s * 0.05f, h * 0.40f),
            androidx.compose.ui.geometry.CornerRadius(s * 0.02f)
        )
        // 电量填充
        val inset = lw * 1.75f
        val innerW = w - inset * 2
        val innerH = h - inset * 2
        val lvl = level.coerceIn(0, 100) / 100f
        if (lvl > 0.02f) {
            drawRoundRect(
                tint,
                Offset(left + inset, top + inset),
                Size(innerW * lvl, innerH),
                androidx.compose.ui.geometry.CornerRadius(innerH * 0.28f)
            )
        }
    }
}

/** 充电闪电：独立的绿色小图标，画在百分比数字右侧（顶栏）或电池右侧（快捷设置）。 */
@Composable
fun ChargeBoltGlyph(tint: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val bw = s * 0.30f
        val bh = s * 0.42f
        val bolt = Path().apply {
            moveTo(cx + bw * 0.55f, cy - bh)
            lineTo(cx - bw, cy + bh * 0.12f)
            lineTo(cx - bw * 0.06f, cy + bh * 0.12f)
            lineTo(cx - bw * 0.55f, cy + bh)
            lineTo(cx + bw, cy - bh * 0.12f)
            lineTo(cx + bw * 0.06f, cy - bh * 0.12f)
            close()
        }
        drawPath(bolt, tint)
    }
}

/** 充电绿：深底用亮绿 30D158，浅底用标准绿 34C759（顶栏与快捷设置共用这一个取色）。 */
fun chargeGreen(bg: Color): Color =
    droidHandColors(dark = bg.luminance() < 0.5f).success

/**
 * 锁屏图标的"液态玻璃"效果：只有图标灰色那一部分变成玻璃，背景保持全透明。
 * 做法：把图标画进一个离屏层，再用 SrcATop 叠加三层渐变——SrcATop 会自动按图标的
 * alpha 裁切，所以高光/折射只会落在灰色笔画里，不会在图标外面糊一圈。
 *   1) 左上亮、右下暗的斜向渐变 = 水滴的受光面与背面
 *   2) 中透外亮的径向环 = 边缘折射（水滴把背景弯折过来的那圈亮边）
 *   3) 左上镜面高光点 = 液体反光
 * 高光色写死（冷白偏蓝），不随深色/浅色主题变化；深浅色只差强度补偿。
 */
@Composable
fun PadChip(tint: Color, compact: Boolean = false) {
    Canvas(Modifier.size(if (compact) 58.dp else 104.dp, if (compact) 30.dp else 44.dp)) {
        val k = minOf(size.width / 1600f, size.height / 720f)
        val ox = (size.width - 1600f * k) / 2f
        val oy = (size.height - 720f * k) / 2f
        translate(ox, oy) {
            scale(k, k, Offset.Zero) {
                // 设计空间里的笔宽：80 约等于 3.3dp（原来 3.0dp），略粗一点更好认
                val swBody = 80f
                val sw = 56f
                // 机身：一体壳
                drawRoundRect(
                    tint, Offset(0f, 120f), Size(1600f, 600f),
                    androidx.compose.ui.geometry.CornerRadius(150f), style = Stroke(swBody)
                )
                // 屏幕：16:9
                drawRoundRect(
                    tint, Offset(330f, 155f), Size(940f, 529f),
                    androidx.compose.ui.geometry.CornerRadius(26f), style = Stroke(sw)
                )
                // 左摇杆 + 右十字键
                drawCircle(tint, 78f, Offset(150f, 300f), style = Stroke(sw))
                val d = 96f
                drawLine(tint, Offset(1450f - d, 300f), Offset(1450f + d, 300f), strokeWidth = sw)
                drawLine(tint, Offset(1450f, 300f - d), Offset(1450f, 300f + d), strokeWidth = sw)
            }
        }
    }
}

/** 符号字体的私用区按键字形（U+E0E0 Ⓐ, U+E0E1 Ⓑ, U+E0EF ⊕ …）。 */
private val SYMBOLS = mapOf(
    "A" to "\uE0E0", "B" to "\uE0E1", "X" to "\uE0E2", "Y" to "\uE0E3",
    "L" to "\uE0E4", "R" to "\uE0E5",
    "+" to "\uE0EF", "-" to "\uE0F0", "HOME" to "\uE0F4",
    "▲" to "\uE0EB", "▼" to "\uE0EC", "◀" to "\uE0ED", "▶" to "\uE0EE",
    "◀▶" to "\uE0ED\uE0EE",
)

@Composable
fun KeyHint(
    button: String,
    text: String,
    tint: Color? = null,
    gap: Dp = 34.dp,
    compact: Boolean = false,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    // 顶对齐的提示行（HintBar / 设置页脚）要传 true：所有提示统一贴盒顶，
    // 可点击与不可点击的提示才会落在同一条线上（可点击的盒子会撑到 48dp 触摸高度）。
    anchorTop: Boolean = false,
) {
    val c = LocalDroidHand.current
    val fg = tint ?: c.text
    val symbols = LocalSymFont.current
    val label = button
    val glyph = SYMBOLS[label]
    val dirs = padDirs(label)
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.92f else 1f,
        animationSpec = tween(90),
        label = "hintPress",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .then(
                    if (onClick != null) {
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.surface.copy(alpha = if (pressed) 0.5f else 0f))
                            .clickable(
                                enabled = enabled,
                                interactionSource = press,
                                indication = null,
                                onClick = onClick,
                            )
                            // 触摸目标不小于 48dp，视觉内容仍按 compact 字号排布。
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .padding(horizontal = 6.dp, vertical = if (anchorTop) 0.dp else 6.dp)
                    } else Modifier
                )
                .then(if (anchorTop) Modifier.heightIn(min = 48.dp) else Modifier)
                .alpha(if (enabled) 1f else 0.38f),
            contentAlignment = if (anchorTop) Alignment.TopStart else Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
            if (dirs != null) {
                // 十字键画成图标（不依赖设备上有没有装符号字体）。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    dirs.forEachIndexed { i, d ->
                        Glyph(padGlyph(d), fg, if (compact) 26.dp else 32.dp)
                        if (i != dirs.lastIndex) Spacer(Modifier.width(2.dp))
                    }
                }
            } else if (symbols != null && glyph != null) {
                Text(
                    glyph,
                    color = fg,
                    fontSize = if (compact) (if (glyph.length > 4) 27.sp else 30.sp) else (if (glyph.length > 4) 30.sp else 34.sp),
                    fontFamily = symbols
                )
            } else if (label.length > 2) {
                // "LB/RB" 等是文本标签，不是单个按键，再按文字宽度画在框里。
                // the 40 dp chip would squash them into an unreadable smudge.
                Text(label, color = fg, fontSize = if (compact) 20.sp else 21.sp, fontWeight = FontWeight.SemiBold)
            } else {
                Box(
                    Modifier
                        .size(if (compact) 32.dp else 34.dp)
                        .clip(CircleShape)
                        .border(if (compact) 2.dp else 3.dp, c.sub, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = fg, fontSize = if (compact) 20.sp else 21.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
            Text(text, color = fg, fontSize = if (compact) 22.sp else 32.sp, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.width(gap))
    }
}

/** 一条底部按键提示；[onClick] 非空时提示本身可点按，[enabled]=false 时置灰且不响应。 */
data class HintAction(
    val button: String,
    val text: String,
    val onClick: (() -> Unit)? = null,
    val enabled: Boolean = true,
)

/**
 * 一行按键提示，永远靠右：页面底部、弹层卡片底部都用它，位置统一在右下角。
 * [trailing] 是可选的说明文字，排在提示左边。
 */
@Composable
fun HintRow(
    hints: List<HintAction>,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    trailingSize: TextUnit = 20.sp,
    gap: Dp = 34.dp,
) {
    val c = LocalDroidHand.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (trailing != null) {
            Text(trailing, color = c.sub, fontSize = trailingSize)
            Spacer(Modifier.width(gap))
        }
        Spacer(Modifier.weight(1f))
        hints.forEach { h -> KeyHint(h.button, h.text, gap = gap, onClick = h.onClick, enabled = h.enabled) }
    }
}

/** 按键提示位于右下角。 */
@Composable
fun HintBar(
    hints: List<HintAction>,
    trailing: String? = null,
    compact: Boolean = true,
    settings: Settings? = null,
) {
    val c = LocalDroidHand.current
    val alpha = (settings?.hintAlpha ?: 100).coerceIn(0, 100) / 100f
    if (settings != null && !settings.hintShow) return
    val useHints = if (settings?.hintIconOnly == true) hints.map { it.copy(text = "") } else hints
    Row(
        Modifier.fillMaxWidth().height(82.dp).padding(horizontal = 80.dp).graphicsLayer { this.alpha = alpha },
        verticalAlignment = Alignment.Top
    ) {
        if (settings?.hintCtrl != false) PadChip(c.sub, compact = compact)
        Spacer(Modifier.weight(1f))
        if (trailing != null) {
            Text(trailing, color = c.sub, fontSize = DType.bodySm)
            Spacer(Modifier.width(34.dp))
        }
        useHints.forEach { h ->
            KeyHint(
                h.button, h.text,
                gap = if (compact) 20.dp else 34.dp,
                compact = compact,
                onClick = h.onClick,
                enabled = h.enabled,
                anchorTop = true,
            )
        }
    }
}

/**
 * One button of the bottom bar. All six marks are our own vector drawings, so they stay
 * crisp at any scale and follow the light/dark theme.
 */
/** 底栏中性色（手柄/电源）：偏柔和的灰。 */
private fun neutralIcon(dark: Boolean): Color = droidHandColors(dark = dark).icon

@Composable
fun BarArt(item: BarItem, size: Dp, tint: Color? = item.tint) {
    BarDrawn(item.glyph, size, tint ?: item.tint)
}

@Composable
fun BarDrawn(id: Glyph, size: Dp, tint: Color? = null) {
    val c = LocalDroidHand.current
    val mediaOn = c.mediaOn
    val neutral = c.icon
    // 默认回退走主题 Token；Dock 7 键由 BottomBar 按选中/危险语义传入 tint。
    val green = c.success
    val red = c.danger
    val blue = c.name
    val orange = c.warning
    val teal = c.name
    val grey = neutral
    when (id) {
        // ---- 底栏 7 个图标：柔和描边风（约 6.6% 圆头线宽、无叠层）；颜色由 BottomBar 按主题 Token 传入 ----
        // 默认墨灰（icon）/ 选中主题蓝（name）/ 电源 danger，三套主题自动跟随。
        Glyph.CHAT -> Canvas(Modifier.size(size)) {
            val u = this.size.minDimension / 100f
            val ox = (this.size.width - 100f * u) / 2f
            val oy = (this.size.height - 100f * u) / 2f
            fun px(x: Float) = ox + x * u
            fun py(y: Float) = oy + y * u
            val col = tint ?: green
            val cell = 29f
            val gap = 10f
            val x0 = 16f
            val y0 = 16f
            val stroke = Stroke(6.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
            for (r in 0 until 2) for (c2 in 0 until 2) {
                val left = px(x0 + c2 * (cell + gap))
                val top = py(y0 + r * (cell + gap))
                drawRoundRect(
                    color = col,
                    topLeft = Offset(left, top),
                    size = Size(cell * u, cell * u),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(cell * 0.26f * u),
                    style = stroke,
                )
            }
        }
        // 启动器更新：圆环（缺口右上）+ 箭头 + 环内向下箭头
        Glyph.BAG -> Canvas(Modifier.size(size)) {
            val u = this.size.minDimension / 100f
            val ox = (this.size.width - 100f * u) / 2f
            val oy = (this.size.height - 100f * u) / 2f
            fun px(x: Float) = ox + x * u
            fun py(y: Float) = oy + y * u
            val col = tint ?: red
            val cx = 50f
            val cy = 50f
            val r = 30f
            val lw = 6.6f * u
            // 3 点钟方向为 0°、顺时针：从 35° 画到 325°
            drawArc(
                color = col,
                startAngle = 35f,
                sweepAngle = 290f,
                useCenter = false,
                topLeft = Offset(px(cx - r), py(cy - r)),
                size = Size(2 * r * u, 2 * r * u),
                style = Stroke(lw, cap = StrokeCap.Round),
            )
            // 箭头接在 325° 端，沿切线方向
            val a = Math.toRadians(325.0)
            val tx = cx + (r * Math.cos(a)).toFloat()
            val ty = cy + (r * Math.sin(a)).toFloat()
            val dx = -Math.sin(a).toFloat()
            val dy = Math.cos(a).toFloat()
            val h = 14f
            val dir = Math.atan2(dy.toDouble(), dx.toDouble())
            for (sgn in intArrayOf(-1, 1)) {
                val ang = dir + sgn * Math.toRadians(42.0)
                val ex = tx - (Math.cos(ang) * h).toFloat()
                val ey = ty - (Math.sin(ang) * h).toFloat()
                drawLine(col, Offset(px(tx), py(ty)), Offset(px(ex), py(ey)), lw, StrokeCap.Round)
            }
            // 环内向下箭头
            drawLine(col, Offset(px(50f), py(36f)), Offset(px(50f), py(62f)), lw, StrokeCap.Round)
            drawPath(Path().apply {
                moveTo(px(39f), py(51f))
                lineTo(px(50f), py(63f))
                lineTo(px(61f), py(51f))
            }, col, style = Stroke(lw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        // 商店：雨棚 + 店体 + 门（与顶栏小图标同一造型，底栏用暖金色）
        Glyph.STORE -> Canvas(Modifier.size(size)) {
            val u = this.size.minDimension / 100f
            val ox = (this.size.width - 100f * u) / 2f
            val oy = (this.size.height - 100f * u) / 2f
            fun px(x: Float) = ox + x * u
            fun py(y: Float) = oy + y * u
            val col = tint ?: c.warning
            val stroke = Stroke(6.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(Path().apply {
                moveTo(px(16f), py(36f))
                lineTo(px(23f), py(18f))
                lineTo(px(77f), py(18f))
                lineTo(px(84f), py(36f))
                close()
            }, col, style = stroke)
            drawRoundRect(
                color = col,
                topLeft = Offset(px(20f), py(36f)),
                size = Size(60f * u, 46f * u),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(7f * u),
                style = stroke,
            )
            drawRoundRect(
                color = col,
                topLeft = Offset(px(41f), py(58f)),
                size = Size(18f * u, 24f * u),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f * u),
                style = stroke,
            )
        }
        // 相册：单相框 + 太阳 + 山
        Glyph.ALBUM -> Canvas(Modifier.size(size)) {
            val u = this.size.minDimension / 100f
            val ox = (this.size.width - 100f * u) / 2f
            val oy = (this.size.height - 100f * u) / 2f
            fun px(x: Float) = ox + x * u
            fun py(y: Float) = oy + y * u
            val col = tint ?: blue
            val lw = 6.6f * u
            drawRoundRect(
                color = col,
                topLeft = Offset(px(12f), py(21f)),
                size = Size(76f * u, 58f * u),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(11f * u),
                style = Stroke(lw, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawCircle(col, 5.2f * u, Offset(px(66f), py(38f)))
            drawPath(Path().apply {
                moveTo(px(22f), py(70f))
                lineTo(px(40f), py(48f))
                lineTo(px(53f), py(61f))
                lineTo(px(64f), py(51f))
                lineTo(px(79f), py(70f))
            }, col, style = Stroke(6.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        // 手柄：粗线圆角机身 + 十字键 + 两个按键点
        Glyph.CONTROLLER -> Canvas(Modifier.size(size)) {
            val u = this.size.minDimension / 100f
            val ox = (this.size.width - 100f * u) / 2f
            val oy = (this.size.height - 100f * u) / 2f
            fun px(x: Float) = ox + x * u
            fun py(y: Float) = oy + y * u
            val col = tint ?: neutralIcon(c.dark)
            val lw = 6.6f * u
            drawRoundRect(
                color = col,
                topLeft = Offset(px(9f), py(28f)),
                size = Size(82f * u, 44f * u),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(22f * u),
                style = Stroke(lw, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            val dx = 34f
            val dy = 50f
            val arm = 7f
            drawLine(col, Offset(px(dx - arm), py(dy)), Offset(px(dx + arm), py(dy)), 6.0f * u, StrokeCap.Round)
            drawLine(col, Offset(px(dx), py(dy - arm)), Offset(px(dx), py(dy + arm)), 6.0f * u, StrokeCap.Round)
            drawCircle(col, 4.0f * u, Offset(px(62f), py(45f)))
            drawCircle(col, 4.0f * u, Offset(px(71f), py(55f)))
        }
        // 设置：太阳 —— 圆环 + 8 个圆头齿（C 版太阳）
        Glyph.SUN -> Canvas(Modifier.size(size)) {
            val u = this.size.minDimension / 100f
            val ox = (this.size.width - 100f * u) / 2f
            val oy = (this.size.height - 100f * u) / 2f
            fun px(x: Float) = ox + x * u
            fun py(y: Float) = oy + y * u
            val col = tint ?: neutralIcon(c.dark)
            val cx = 50f
            val cy = 50f
            drawCircle(
                color = col,
                radius = 22.0f * u,
                center = Offset(px(cx), py(cy)),
                style = Stroke(6.6f * u, cap = StrokeCap.Round),
            )
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0 + 22.5)
                val r1 = 27.0f
                val r2 = 35.0f
                drawLine(
                    color = col,
                    start = Offset(px(cx + (r1 * Math.cos(a)).toFloat()), py(cy + (r1 * Math.sin(a)).toFloat())),
                    end = Offset(px(cx + (r2 * Math.cos(a)).toFloat()), py(cy + (r2 * Math.sin(a)).toFloat())),
                    strokeWidth = 8.0f * u,
                    cap = StrokeCap.Round,
                )
            }
        }
        // 电源：上方开口圆弧 + 竖线
        Glyph.POWER -> Canvas(Modifier.size(size)) {
            val u = this.size.minDimension / 100f
            val ox = (this.size.width - 100f * u) / 2f
            val oy = (this.size.height - 100f * u) / 2f
            fun px(x: Float) = ox + x * u
            fun py(y: Float) = oy + y * u
            val col = tint ?: neutralIcon(c.dark)
            val lw = 6.6f * u
            val r = 27.5f
            drawArc(
                color = col,
                startAngle = 310f,
                sweepAngle = 280f,
                useCenter = false,
                topLeft = Offset(px(50f - r), py(53f - r)),
                size = Size(2 * r * u, 2 * r * u),
                style = Stroke(lw, cap = StrokeCap.Round),
            )
            drawLine(col, Offset(px(50f), py(15f)), Offset(px(50f), py(46f)), lw, StrokeCap.Round)
        }
        // 以下保留给其它页面/占位用的旧画法
        Glyph.GLOBE -> Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(size)) {
                val s = this.size.minDimension
                val c = Offset(this.size.width / 2, this.size.height / 2)
                val online = DArt.onlineBadge // ONLINE 占位徽标画作：红底白字
                drawCircle(online, s * 0.44f, c)
                val jw = s * 0.085f
                val jh = s * 0.20f
                drawRoundRect(mediaOn, Offset(c.x - s * 0.15f, c.y - s * 0.19f), Size(jw, jh),
                    androidx.compose.ui.geometry.CornerRadius(jw * 0.5f))
                drawRoundRect(mediaOn, Offset(c.x + s * 0.065f, c.y - s * 0.19f), Size(jw, jh),
                    androidx.compose.ui.geometry.CornerRadius(jw * 0.5f))
                drawCircle(online, jw * 0.22f, Offset(c.x - s * 0.107f, c.y - s * 0.10f))
                drawCircle(online, jw * 0.22f, Offset(c.x + s * 0.107f, c.y - s * 0.02f))
            }
            Text(
                "ONLINE",
                color = c.mediaOn,
                fontSize = (size.value * 0.115f).sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = size * 0.20f)
            )
        }
        Glyph.LIST -> Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val c = Offset(this.size.width / 2, this.size.height / 2)
            val w = s * 0.50f
            val h = s * 0.60f
            val tl = Offset(c.x - w / 2, c.y - h / 2)
            drawRoundRect(green, tl, Size(w, h), androidx.compose.ui.geometry.CornerRadius(s * 0.05f),
                style = Stroke(s * 0.07f))
            for (i in 0 until 3) {
                val y = tl.y + h * (0.28f + i * 0.20f)
                drawLine(green, Offset(tl.x + w * 0.20f, y), Offset(tl.x + w * 0.80f, y), s * 0.055f, StrokeCap.Round)
            }
        }
        Glyph.APP_GRID -> Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val c = Offset(this.size.width / 2, this.size.height / 2)
            val cell = s * 0.13f
            val step = s * 0.24f
            val appBlue = DArt.appGridBlue
            for (row in -1..1) for (col2 in -1..1) {
                drawRoundRect(
                    appBlue,
                    Offset(c.x + col2 * step - cell / 2, c.y + row * step - cell / 2),
                    Size(cell, cell),
                    androidx.compose.ui.geometry.CornerRadius(cell * 0.2f)
                )
            }
        }
        Glyph.PHONE -> Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val c = Offset(this.size.width / 2, this.size.height / 2)
            val w = s * 0.38f
            val h = s * 0.60f
            drawRoundRect(grey, Offset(c.x - w / 2, c.y - h / 2), Size(w, h),
                androidx.compose.ui.geometry.CornerRadius(s * 0.05f), style = Stroke(s * 0.065f))
            drawLine(grey, Offset(c.x, c.y - s * 0.10f), Offset(c.x, c.y + s * 0.10f), s * 0.06f, StrokeCap.Round)
        }
        Glyph.GEAR -> Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val c = Offset(this.size.width / 2, this.size.height / 2)
            drawCircle(grey, s * 0.20f, c, style = Stroke(s * 0.075f))
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0 + 22.5)
                val r1 = s * 0.20f
                val r2 = s * 0.34f
                drawLine(grey,
                    Offset(c.x + (r1 * Math.cos(a)).toFloat(), c.y + (r1 * Math.sin(a)).toFloat()),
                    Offset(c.x + (r2 * Math.cos(a)).toFloat(), c.y + (r2 * Math.sin(a)).toFloat()),
                    s * 0.075f, StrokeCap.Round)
            }
        }
        Glyph.CFRAME -> Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val c = Offset(this.size.width / 2, this.size.height / 2)
            val w = s * 0.60f
            val h = s * 0.60f
            drawRoundRect(orange, Offset(c.x - w / 2, c.y - h / 2), Size(w, h),
                androidx.compose.ui.geometry.CornerRadius(s * 0.09f), style = Stroke(s * 0.07f))
            drawArc(orange, 90f, 285f, false,
                topLeft = Offset(c.x - s * 0.16f, c.y - s * 0.16f), size = Size(s * 0.32f, s * 0.32f),
                style = Stroke(s * 0.075f, cap = StrokeCap.Round))
        }
        Glyph.STACK -> Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val c = Offset(this.size.width / 2, this.size.height / 2)
            val w = s * 0.56f
            val h = s * 0.30f
            drawRoundRect(teal, Offset(c.x - w / 2, c.y - h / 2 - s * 0.16f), Size(w, h),
                androidx.compose.ui.geometry.CornerRadius(s * 0.05f), style = Stroke(s * 0.07f))
            drawRoundRect(teal, Offset(c.x - w / 2, c.y - h / 2 + s * 0.16f), Size(w, h),
                androidx.compose.ui.geometry.CornerRadius(s * 0.05f), style = Stroke(s * 0.07f))
        }
        else -> Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val c = Offset(this.size.width / 2, this.size.height / 2)
            drawArc(grey, 310f, 280f, false,
                topLeft = Offset(c.x - s * 0.24f, c.y - s * 0.24f), size = Size(s * 0.48f, s * 0.48f),
                style = Stroke(s * 0.075f, cap = StrokeCap.Round))
            drawLine(grey, Offset(c.x, c.y - s * 0.34f), Offset(c.x, c.y - s * 0.02f), s * 0.075f, StrokeCap.Round)
        }
    }
}


@Composable
fun MenuRow(label: String, value: String?, selected: Boolean, onClick: () -> Unit) {
    DhRow(
        label = label,
        value = value,
        selected = selected,
        angle = 0f,
        height = 84.dp,
        labelSize = 26.sp,
        valueSize = 22.sp,
        onClick = onClick,
    )
}

/** 使用说明书内容：■ 开头的是小节标题。只写怎么用，不写缺点/限制。 */
val MANUAL_LINES = listOf(
    "■ 基本操作",
    "十字键上下左右移动光标；A 确认 / 开始；B 或系统 BACK 返回上一级；+（START）在主页/资料库打开软件信息（游戏 4 栏：软件信息 / 数据管理 / 保管保存数据 / 管理；安卓软件 3 栏：软件信息 / 数据管理 / 管理）；X 关闭弹层（主页为「关闭软件」确认框）；资料库按 −（SELECT / MENU）进入或退出多选。",
    "■ 解锁",
    "熄屏后再亮屏时弹出锁屏（只有熄屏瞬间启动器界面或快速设置面板在前台才锁，状态会持久化），按同一按键连续（设置里可调的次数，默认 3 次）或点击屏幕空白处同样次数解锁；锁屏界面也使用「无操作自动熄屏」的统一时间（任意按键或触摸会重置计时）；回到主页不会锁屏。锁屏右下角「休眠」可熄屏，也可用电源键或电源菜单。",
    "■ 主页",
    "左右切换游戏 / 软件卡片（L1/R1 同样可左右切换），A 开始游戏或打开软件；X 弹出结束宿主确认框，确认后尝试结束宿主进程（需要开启增强功能，基础模式会提示）；+ 查看软件信息（含「管理」栏）；左上角头像按 A 打开个人资料；按「下」进入底部 Dock，按「上」回到卡片行。",
    "■ 底部 Dock（7 键）",
    "从左到右：全部游戏 / 商店 / 启动器更新 / 相册 / 手柄 / 设置 / 电源。左右（或 L1/R1）选择、A 进入；电源菜单提供休眠、重新启动、关闭电源。「启动器更新」只检查启动器 APK 有没有新版本（有 Root 时静默安装，否则调起系统安装器），不检查游戏本体、更新包或 DLC。",
    "■ 快速设置",
    "按右背键 M2（单击固定）打开快速设置：亮度、音量、截屏、蓝牙、Wi-Fi、性能选项、性能监控、返回、前端插帧模式、前端插帧引擎（局内切换立即热生效；与游戏管理共用同一份游戏单独设置，无活跃 hook 时提示下次启动生效）、休眠、系统设置，另可在 设置 → 快捷入口 → 快速设置项目 中勾选显示飞行模式、性能模式、风扇模式、性能监控 HUD 开关、截屏与串流专属行（Steam 菜单键 / 退出串流），并拖动调整顺序；上下选行（长按可连续快速滚动，带移动音效）、左右调亮度/音量、A 打开或切换，B 或 BACK 收起。M2 单击固定打开快速设置，其余 M1/M2 槽位与自定义组合键默认全部未设置，可在 设置 → 增强与设备 → 快捷入口 → 快捷按键 里为它们分别选择动作（快速设置、返回、截屏、Steam 菜单、休眠、性能 HUD、飞行模式、性能/风扇模式、前端插帧模式/引擎等；未绑定动作时按键透传给游戏或宿主）。",
    "■ 截图",
    "双击 BACK 截图（可在 设置 → 增强与设备 → 快捷入口 里开关，默认开启；开启时先吞下第一下，300ms 内再按一次判定双击并截图，保存到系统截图相册，两下都不会触发返回，避免先弹出游戏或模拟器自己的返回菜单；单按 BACK 会在约 0.3 秒后正常返回；关闭后 BACK 全部直接透传给游戏/宿主，适合 DroidDeck 等自带双击 BACK 的场景）；需要开启无障碍服务；按键测试页和组合键录制时不触发。",
    "■ 音量键",
    "按设备音量加 / 减 / 静音键直接调节媒体音量，屏幕顶部显示 DroidHand 音量胶囊（喇叭 + 渐变滑条 + 百分比 / 静音，跟随深 / 浅主题，约 1.6 秒后自动隐藏），不弹系统音量面板；需开启无障碍服务，无障碍在线时在主页 / 设置 / 游戏 / 其他 App 上方都生效；无障碍关闭时仅在启动器界面内生效，其他 App 上方仍显示系统音量面板。",
    "■ 后台清理",
    "设置 → 游戏与宿主：可开关「回到前端时结束宿主」，需要时用「立即结束残留进程」手动清理一次；关闭自动结束时，「正在游玩」徽标会留在卡片上。",
    "■ 游玩统计",
    "设置 → 游戏与宿主 → 游玩统计：按累计时长排行并显示上次游玩时间。",
    "■ 个人资料与锁屏",
    "设置 → 用户与音效：修改昵称、选预置头像或从相册选图；左上角头像按 A 打开个人资料，可查看累计游玩与最近游玩摘要并进入完整游玩统计。宿主游戏存档由宿主统一管理，不随启动器个人资料切换。设置 → 显示与主题：可调熄屏后亮屏锁屏、解锁次数、锁屏太阳图标与无操作自动熄屏。",
    "■ 手柄（按键测试）",
    "手柄按键测试页显示一张手柄正面示意图（白机身＋细线轮廓、16:9 屏幕、中央为 DROIDHAND 字标）。按下哪个键，图上对应的键就点亮（填实＋白字），摇杆会朝推动方向倒，L2/R2 扳机还会显示模拟量百分比与进度条；开启扳机模拟量输入模式时 L2/R2 也会自动当成按键触发页面快捷键（如资料库 LT/RT 首字母）。左下角小房子是 HOME、右下角圈箭头是 BACK。退出要同时按住 − 与 ＋（SELECT + START）；单独按 B 不退出，以免测试时误触。",
    "■ 安卓软件",
    "从 Dock 的「全部游戏」进资料库后，用 RB（或点顶部标签）切到「安卓软件」，那里是已安装应用列表。",
    "■ 相册",
    "直接读系统相册（MediaStore 里的图片 + 视频，尽量按拍摄时间新的在前，全屏顶部显示所在文件夹）。左右上下选、A 全屏看；视频在全屏里按 A 用内置播放器播放/暂停、◀▶ 快退/快进 5 秒、触屏可拖/点进度条，播放结束可重播；内置解码失败会自动回退系统播放器，+ 选项菜单里也可选「用系统播放器打开」。格子或全屏下按 +（START）弹选项：分享 / 删除 / 取消；上下选、A 确定、B 或 BACK 关闭。左侧「浏览选项栏」集中显示和操作：文件夹（打开管理面板，X 全部显示）、类型、存储、排序、每行数量（3/4/5/6 列）、多选、选项；默认收起成窄图标栏让网格居中，按 Y 或点 › 展开；展开后 ↑↓ 选行、A 切换/打开、◀▶ 调整值、B 收起，触屏直接点行。网格里按 −（SELECT / MENU）或长按卡片进入多选：A 勾选、X 全选 / 取消全选、+ 打开批量菜单（分享所选 / 删除所选 / 全选 / 取消）、B 或 − 退出；触屏点格同样勾选。未授权相册或 Android 14 仅部分照片时，空列表会显示授权/管理入口。",
    "■ 全部游戏（资料库）",
    "左右选游戏、A 开始；按 + 打开软件信息（游戏 4 栏：软件信息 / 数据管理 / 保管保存数据 / 管理；安卓软件 3 栏：软件信息 / 数据管理 / 管理。版本、发行商、追加内容、累计/上次游玩、存档备份/还原在其中）；「管理」栏为 设置封面 /（Peanuts 游戏）前端插帧·插帧适配画面 / 加入主页·主页管理（安卓软件与 Steam / Moonlight 为 更换封面 / 恢复封面 / 加入主页·主页管理；安卓软件还列出应用快捷方式，需为默认桌面）；触屏点卡片「…」同样打开软件信息。安卓软件的「数据管理」里有「打开系统应用信息」去系统设置管理/卸载。按 −（SELECT）或长按卡片进入多选：A 勾选、+ 加入主页、X 隐藏、Y 移出、LT 刷新封面、RT 重扫描、B 完成；多选里再按 − 或 B 退出。",
    "■ 封面来源",
    "封面优先级：用户自设封面 > 设置里手填的封面源 > 本地容器图标（NUP/NX/明文 NSP·XCI）> 默认占位；Steam 游戏（DroidDeck）还会按 App ID 从 Steam 公开接口取封面。设置 → 联网与更新 可关闭「联网获取封面」「联网获取简介」或填写封面源地址。",
    "■ 改名与输入（系统输入法）",
    "改名等文本输入使用系统输入法：触屏点一下输入框即可弹出键盘。输入法开着时按 BACK 收起键盘并关闭弹层（不保存）。",
    "■ 保存与退出",
    "触屏点「保存」或输入法「完成」保存；按 BACK（或 ESC）收起键盘并关闭弹层，不保存。",
    "■ 设置",
    "上下选分类、A 进入；条目按 A 切换开关或循环档位（界面缩放、字体缩放均为 85% ~ 115%）。",
    "■ 游戏目录",
    "游戏统一放在共享目录 DroidHand 下（Peanuts / Banana / DroidDeck / Eden 子目录启动器自动创建；放在 Peanuts / Banana / Eden 目录里的游戏按目录归属对应宿主，其他目录里的标准 Switch 容器在装了 Eden 时默认交给 Eden，否则按标题 ID 归属），放进去就会自动显示；外接存储可用「添加扫描目录」兜底。",
    "■ 外观与头像",
    "全应用界面统一为 DroidHand 风格：所有弹层共用同一套实色卡片壳 / 圆角 / 遮罩 / 按钮 / 底部键位提示，开关、列表行、标签胶囊与焦点扫光也使用同一套规则；提示胶囊、音量 HUD、性能监控 HUD、启动遮罩、锁屏与电源菜单都跟随当前主题、自定义字体与界面/字体缩放。显示与主题可切深色主题、AMOLED 纯黑（深色主题下背景纯黑，卡片保留极暗层次）、界面字体、Dock 玻璃效果、主页动效、锁屏设置、无操作自动熄屏（15 秒 / 30 秒 / 1 分钟 / 2 分钟 / 5 分钟 / 10 分钟，默认 5 分钟；启动器、快速设置面板和锁屏界面统一超时，到点直接熄屏，用电源键或双击屏幕唤醒，不再显示时钟屏保）与界面/字体缩放；用户与音效可改昵称、选预置头像或从相册选图、开关音效，以及给移动 / 确认 / 返回三个槽位分别导入自定义音效或从文件夹导入音效包。",
    "■ 音效、备份与配置",
    "设置 → 用户与音效 可开关音效、替换三个槽位的音效（选音频文件或整个音效包文件夹）或恢复内置音效；内置音效为自绘合成音，导入的音频优先播放。关于与帮助 → 导出配置/导入配置 可备份全部设置与文件（昵称头像、封面、音效、字体），导入后重启生效。",
    "■ 首次启动",
    "首次冷启动直接进入向导：确认联网获取封面/简介（可关）、浏览使用要点，最后开始使用；之后可随时在 设置 → 关于与帮助 打开使用说明书。",
    "■ 触屏操作",
    "所有按钮和列表都可直接点按；文件选择器里点一下选中，再点一下打开 / 确定。",
)

/** 使用说明书每屏行数（与 AppPages 的滚动上限共用）。 */
const val MANUAL_PAGE_LINES = 10

/** 使用说明书弹层：设置 → 关于与帮助 → A 查看。上下滚动、B/BACK/X 关闭（按键在 App.kt 处理）。 */
@Composable
fun ManualOverlay(
    scroll: Int,
    onScroll: (Int) -> Unit = {},
    onClose: (() -> Unit)? = null,
    /** 每屏行数：字体缩放 >1 时由调用方按比例减少，保证底部键位提示始终可见。 */
    pageLines: Int = MANUAL_PAGE_LINES,
) {
    val c = LocalDroidHand.current
    val lines = pageLines.coerceIn(1, MANUAL_LINES.size)
    DialogShell(
        width = DWidth.picker,
        outerPadding = 70.dp,
        contentPadding = PaddingValues(30.dp),
        onScroll = onScroll,
    ) {
        Text("使用说明书", color = c.text, fontSize = 30.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))

        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).clipToBounds()) {
            MANUAL_LINES.drop(scroll).take(lines).forEach { line ->
                val head = line.startsWith("■")
                Text(
                    line.removePrefix("■ "),
                    color = if (head) c.name else c.text,
                    fontSize = if (head) 24.sp else 20.sp,
                    fontWeight = if (head) FontWeight.Medium else FontWeight.Normal,
                    lineHeight = if (head) 32.sp else 28.sp,
                )
                Spacer(Modifier.height(if (head) 8.dp else 2.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("第 ${scroll + 1} ~ ${(scroll + lines).coerceAtMost(MANUAL_LINES.size)} 行，共 ${MANUAL_LINES.size} 行", color = c.sub, fontSize = 17.sp)
            Spacer(Modifier.weight(1f))
            KeyHint("▲▼", "滚动", gap = 26.dp)
            KeyHint("B", "关闭", onClick = onClose)
        }
    }
}

/** 关于弹层正文（版本号显示在标题行；这里只写事实，不写宣传语）。 */
private val ABOUT_PARAS = listOf(
    "启动游戏时，这个前端只做两件事：列出游戏文件，把它交给宿主 App 的前端入口。",
    "已适配的宿主入口（示例）：",
    "Peanuts Native：dev.nxnative.android.peanuts/dev.nxnative.android.peanuts.Launch",
    "Banana Native：dev.bananative.android/dev.bananative.android.Launch",
    "DroidDeck：com.droiddeck.launcher/com.droiddeck.launcher.FrontEndActivity（Steam / PC 游戏；前端文件目录选 DroidHand/DroidDeck）",
    "Eden：dev.eden.eden_emulator/org.yuzu.yuzu_emu.activities.EmulationActivity（Switch 模拟器）",
    "启动方式：原生前端宿主用 -e game <文件路径>；DroidDeck 走自己的 FrontEndActivity；Eden 通过 content URI 打开游戏。宿主自己判断有没有准备好；没准备好它会打开自己的主页让你处理。",
    "基础模式无需 Root：本地扫描游戏、启动宿主、封面、用户与主题、亮度/音量等直接用系统功能。设置 → 增强与设备 → 增强功能 开启后，部分掌机固件（如 Retroid / AYN）自带系统通道可直接启用；其他设备需 Root（su）授权。启用后可休眠/重启/关机、Wi-Fi/蓝牙/飞行直控、性能/风扇模式、性能 HUD、Moonlight 主机读取、宿主进程清理与启动遮罩悬浮窗等增强；未授权或关闭时自动降级为基础模式，不会停在门禁页。扫描时会以只读方式列出宿主 Android/data 下的 packs/、readiness-*.txt 与 build-logs/*.log 判断准备状态（需开启增强功能）；仅在用户主动备份/还原存档时读写宿主的存档目录。",
    "界面字体：本软件使用了 MiSans 字体（© 2020-2025 Beijing Xiaomi Mobile Software Co., Ltd.，依 MiSans 字体知识产权许可协议使用，协议全文见 assets/licenses/MiSans-License.txt），也可在设置里自选本地字体。",
    "许可证与来源：",
    "DroidHand Launcher 源自原作者小满的早期项目 root 分支（© 2026 小满），由 zck 修改与继续开发（© 2026 zck），按 GNU GPL-3.0 发布，不提供任何担保。",
    "源码、许可证（LICENSE / NOTICE.md）与第三方许可清单：https://github.com/zcks/DroidHand-Launcher",
    "致谢：Banana Native / Peanuts Native、DroidDeck、Eden，以及 AndroidX / Jetpack Compose / Coil / OkHttp（Apache-2.0）。",
    "本项目是非官方第三方启动器，与各游戏平台厂商及其关联公司没有任何关联，不包含任何游戏本体、密钥或固件资源。",
)

/**
 * 关于 / 启动器接口。做成站内卡片而不是系统 AlertDialog：弹窗会带出系统导航栏，
 * 而且长文案会被裁掉。上下滚动、B/BACK/X/A 关闭（按键在 App.kt 分发）。
 */
@Composable
fun AboutOverlay(
    versionLabel: String,
    scroll: ScrollState,
    onClose: (() -> Unit)? = null,
) {
    val c = LocalDroidHand.current
    DialogShell(
        width = DWidth.dialog,
        outerPadding = 70.dp,
        contentPadding = PaddingValues(horizontal = 42.dp, vertical = 30.dp),
    ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("关于 / 启动器接口", color = c.text, fontSize = DType.title, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text("DroidHand Launcher $versionLabel", color = c.sub, fontSize = 20.sp)
            }
            Spacer(Modifier.height(18.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(scroll)
            ) {
                ABOUT_PARAS.forEach { p ->
                    val head = p.startsWith("已适配")
                    Text(
                        p,
                        color = if (head) c.name else c.text,
                        fontSize = if (head) 21.sp else 20.sp,
                        fontWeight = if (head) FontWeight.Medium else FontWeight.Normal,
                        lineHeight = 31.sp,
                    )
                    Spacer(Modifier.height(if (head) 8.dp else 12.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                KeyHint("▲▼", "滚动", gap = 26.dp)
                Spacer(Modifier.weight(1f))
                KeyHint("B", "关闭", onClick = onClose)
            }
    }
}
