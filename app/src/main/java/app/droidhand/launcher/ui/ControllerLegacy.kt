/* 手柄按键测试页（RP6 实机比例 · 扁平 UI · 深/浅主题跟随 App）。 */
package app.droidhand.launcher.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.droidhand.launcher.data.PadAxes
import app.droidhand.launcher.data.PadKeyCapture
import kotlinx.coroutines.delay

/**
 * 手柄按键测试页：按白底实拍测量的 RP6 比例绘制扁平示意图。
 *
 * 布局：左上 SELECT(−) / 右上 START(＋)、左摇杆在上、十字键在下、右上 X/Y/A/B、右摇杆在下、
 * 左下 HOME / 右下 BACK；L2/L1、R2/R1 肩键分离在机外；顶部中间 M1/M2 背键可点亮。
 * 底部「按键说明」只做文字说明；测试页内 M1/M2/HOME 不触发全局功能，BACK 不退出测试页。
 * 退出：同时按住 − 与 ＋（SELECT + START），或触摸右上角「退出测试」。
 */

private val K_L1 = listOf(102, 188)
private val K_L2 = listOf(104, 190)
private val K_R2 = listOf(105, 191)
private val K_R1 = listOf(103, 189)
private val K_UP = listOf(19)
private val K_DOWN = listOf(20)
private val K_LEFT = listOf(21)
private val K_RIGHT = listOf(22)
// Android 键码：A=96 B=97 C=98 X=99 Y=100 Z=101（RP6 背键：M1=BTN_C=98，M2=BTN_Z=101）
private val K_Y = listOf(100)
private val K_X = listOf(99)
private val K_B = listOf(97)
private val K_A = listOf(96)
private val K_M1 = listOf(98)
private val K_M2 = listOf(101)
private val K_L3 = listOf(106)
private val K_R3 = listOf(107)
private val K_SELECT = listOf(109)
private val K_START = listOf(108)
private val K_HOME = listOf(3, 82)
private val K_BACK = listOf(4, 111)

private class Rp6Palette(
    val pageBg: Color,
    val headerText: Color,
    val sub: Color,
    val divider: Color,
    val surface: Color,
    val device: Color,
    val deviceEdge: Color,
    val screen: Color,
    val screenEdge: Color,
    val screenText: Color,
    val ctrl: Color,
    val ctrlEdge: Color,
    val ctrlCap: Color,
    val ctrlText: Color,
    val accent: Color,
    val onAccent: Color,
    val exitBorder: Color,
)

private fun paletteOf(c: DroidHandColors): Rp6Palette {
    val dark = c.dark
    return Rp6Palette(
        pageBg = c.bg,
        headerText = c.text,
        sub = c.sub,
        divider = c.divider,
        surface = c.surface,
        device = if (dark) Color(0xFF24272D) else Color(0xFFFFFFFF),
        deviceEdge = if (dark) Color(0xFF3B4048) else Color(0xFFC8CDD4),
        screen = if (dark) Color(0xFF0A0C0F) else Color(0xFF181B20),
        screenEdge = if (dark) Color(0xFF30343A) else Color(0xFF2E333A),
        screenText = c.mediaOn.copy(alpha = if (dark) 0.34f else 0.36f),
        ctrl = if (dark) Color(0xFF30343B) else Color(0xFFF3F5F8),
        ctrlEdge = if (dark) Color(0xFF4A5059) else Color(0xFFC2C8D0),
        ctrlCap = if (dark) Color(0xFF3D424A) else Color(0xFFE6E9EE),
        ctrlText = if (dark) Color(0xFFEEF1F5) else Color(0xFF1D2126),
        accent = c.name,
        onAccent = c.onAccent,
        exitBorder = if (dark) Color(0xFF4A5059) else Color(0xFFC2C8D0),
    )
}

@Composable
fun ControllerLegacy(
    pressed: Set<Int>,
    lastCode: Int?,
    onExit: () -> Unit = {},
    onCapturedKey: (Int, Boolean) -> Unit = { _, _ -> },
) {
    val c = LocalDroidHand.current
    val p = paletteOf(c)
    val tm = rememberTextMeasurer()
    val textFamily = LocalTextStyle.current.fontFamily

    // 测试页打开期间接管 M1/M2/HOME（无障碍服务放行并转发到本页），离开或退后台立即复位。
    val capturedCb by rememberUpdatedState(onCapturedKey)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val mySink: (Int, Boolean) -> Unit = { code, down -> capturedCb(code, down) }
        PadKeyCapture.sink = mySink
        PadKeyCapture.mounted = true
        PadKeyCapture.active = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_RESUME -> PadKeyCapture.active = true
                Lifecycle.Event.ON_PAUSE -> PadKeyCapture.active = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            if (PadKeyCapture.sink === mySink) PadKeyCapture.clear()
        }
    }
    // 物理 HOME 被系统处理成 HOME Intent 回到桌面时，若本来在测试页，重进后补亮一下 HOME。
    LaunchedEffect(Unit) {
        if (PadKeyCapture.consumeHomeFlash()) {
            capturedCb(android.view.KeyEvent.KEYCODE_HOME, true)
            delay(180)
            capturedCb(android.view.KeyEvent.KEYCODE_HOME, false)
        }
    }

    val held = listOf(
        "L1" to K_L1, "L2" to K_L2, "R1" to K_R1, "R2" to K_R2,
        "▲" to K_UP, "▼" to K_DOWN, "←" to K_LEFT, "→" to K_RIGHT,
        "Y" to K_Y, "X" to K_X, "B" to K_B, "A" to K_A,
        "L3" to K_L3, "R3" to K_R3, "−" to K_SELECT, "＋" to K_START,
        "HOME" to K_HOME, "BACK" to K_BACK, "M1" to K_M1, "M2" to K_M2,
    ).filter { s -> s.second.any { it in pressed } }.joinToString(" + ") { it.first }

    Column(Modifier.fillMaxSize().background(p.pageBg)) {
        // 页眉
        Row(
            Modifier.fillMaxWidth().height(112.dp).padding(horizontal = 64.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("手柄按键测试", color = p.headerText, fontSize = 38.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(
                    when {
                        held.isNotEmpty() -> "按下：$held"
                        lastCode != null -> "最近：#$lastCode · " + keyNameLegacy(lastCode)
                        else -> "按任意键试试 · 按下时按键高亮为蓝色"
                    },
                    color = p.sub,
                    fontSize = 21.sp
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(RoundedCornerShape(DRadius.m))
                    .background(p.surface)
                    .border(2.dp, p.exitBorder, RoundedCornerShape(DRadius.m))
                    .clickable { onExit() }
                    .padding(horizontal = 24.dp, vertical = 10.dp)
            ) {
                Text("退出测试", color = p.headerText, fontSize = 20.sp)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.divider))

        // 主体：掌机示意图 + 按键说明
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Canvas(Modifier.width(1340.dp).height(620.dp)) {
                drawRp6Device(pressed, tm, p, textFamily)
            }
            Spacer(Modifier.height(8.dp))
            Rp6Legend(p)
        }

        // 页脚
        Box(Modifier.fillMaxWidth().padding(horizontal = 72.dp).height(1.dp).background(p.divider))
        Row(
            Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 80.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("DroidHand · 手柄按键测试", color = p.sub, fontSize = 21.sp)
            Spacer(Modifier.weight(1f))
            FootKey("−", p)
            Text("+", color = p.sub, fontSize = DType.caption, modifier = Modifier.padding(horizontal = 8.dp))
            FootKey("＋", p)
            Spacer(Modifier.width(10.dp))
            Text("同时按住退出测试（SELECT + START）", color = p.sub, fontSize = 21.sp)
        }
    }
}

@Composable
private fun FootKey(label: String, p: Rp6Palette) {
    Box(
        Modifier.size(32.dp).clip(CircleShape).border(2.dp, p.sub, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = p.headerText, fontSize = DType.caption, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Rp6Legend(p: Rp6Palette) {
    Column(Modifier.width(1140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("按键说明", color = p.sub, fontSize = DType.micro, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                LegendItem("M1 · 左背键", "串流中发 Steam 菜单键；非串流透传", p)
                LegendItem("HOME · 左下圆键", "回主页 / 收起弹层 / 关快速面板", p)
            }
            Column(
                Modifier.width(340.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "SELECT − · START ＋ · 同时按住退出测试\n测试页内 M1/M2/HOME 不触发全局功能",
                    color = p.sub,
                    fontSize = DType.micro,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.Center
                )
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                LegendItem("M2 · 右背键", "全局开关快速设置面板", p)
                LegendItem("BACK · 右下圆键", "系统默认：返回上一级，游戏内透传", p)
            }
        }
    }
}

@Composable
private fun LegendItem(title: String, sub: String, p: Rp6Palette) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = p.headerText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(sub, color = p.sub, fontSize = DType.micro, textAlign = TextAlign.Center)
    }
}

/** 在 1600×740 设计坐标里画 RP6：机身、屏幕、按键与 M1/M2；按下时高亮为强调蓝。 */
private fun DrawScope.drawRp6Device(pressed: Set<Int>, tm: TextMeasurer, p: Rp6Palette, fontFamily: FontFamily?) {
    val cx0 = 0f
    val cx1 = 1600f
    val cy0 = 40f
    val cy1 = 720f
    val contentW = cx1 - cx0
    val contentH = cy1 - cy0
    val k = minOf(size.width / contentW, size.height / contentH) * 0.995f
    val ox = (size.width - contentW * k) / 2f - cx0 * k
    val oy = (size.height - contentH * k) / 2f - cy0 * k

    fun lit(codes: List<Int>) = codes.any { it in pressed }

    fun label(text: String, cx: Float, cy: Float, color: Color, sizeSp: Float, bold: Boolean = true) {
        val laid = tm.measure(
            AnnotatedString(text),
            TextStyle(
                color = color,
                fontSize = sizeSp.sp,
                fontFamily = fontFamily,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold
            )
        )
        drawText(laid, topLeft = Offset(cx - laid.size.width / 2f, cy - laid.size.height / 2f))
    }

    fun pill(x: Float, y: Float, w: Float, h: Float, r: Float, codes: List<Int>, text: String, sizeSp: Float) {
        val on = lit(codes)
        val fill = if (on) p.accent else p.ctrl
        val edge = if (on) p.accent else p.ctrlEdge
        drawRoundRect(fill, Offset(x, y), Size(w, h), CornerRadius(r, r))
        drawRoundRect(edge, Offset(x, y), Size(w, h), CornerRadius(r, r), style = Stroke(2.5f))
        label(text, x + w / 2f, y + h / 2f, if (on) p.onAccent else p.ctrlText, sizeSp)
    }

    /** 扳机胶囊：数字按下点亮 + 模拟量进度条与百分比，直观看到 0..100% 行程。 */
    fun triggerPill(
        x: Float, y: Float, w: Float, h: Float, r: Float,
        codes: List<Int>, analog: Float, text: String, sizeSp: Float,
    ) {
        val digital = lit(codes)
        val rawAnalog = analog.coerceIn(0f, 1f)
        // 有模拟轴数据时只用 analog 显示，不再被合成的 L2/R2 数字键顶成 100%；
        // 只有设备只报数字键（无模拟量）时才退回 0/100%。
        val v = if (rawAnalog > 0.03f) rawAnalog else if (digital) 1f else 0f
        val on = v > 0.04f
        // 取色也跟线性量走：只有真的满行程（或纯数字键）才满色，半按只亮边和进度条。
        val full = v >= 0.99f || (digital && rawAnalog <= 0.03f)
        val fill = if (full) p.accent else p.ctrl
        val edge = if (on) p.accent else p.ctrlEdge
        drawRoundRect(fill, Offset(x, y), Size(w, h), CornerRadius(r, r))
        val pad = 10f
        val barH = 7f
        val barY = y + h - 12f
        drawRoundRect(
            p.accent.copy(alpha = 0.22f),
            Offset(x + pad, barY),
            Size(w - pad * 2f, barH),
            CornerRadius(barH / 2f, barH / 2f),
        )
        if (v > 0f) {
            drawRoundRect(
                p.accent,
                Offset(x + pad, barY),
                Size((w - pad * 2f) * v, barH),
                CornerRadius(barH / 2f, barH / 2f),
            )
        }
        drawRoundRect(edge, Offset(x, y), Size(w, h), CornerRadius(r, r), style = Stroke(2.5f))
        label("$text ${(v * 100).toInt()}%", x + w / 2f, y + h / 2f - 4f, if (full) p.onAccent else p.ctrlText, sizeSp)
    }

    fun circleBtn(cx: Float, cy: Float, r: Float, codes: List<Int>, fillBase: Color = p.ctrl) {
        val on = lit(codes)
        drawCircle(if (on) p.accent else fillBase, r, Offset(cx, cy))
        drawCircle(if (on) p.accent else p.ctrlEdge, r, Offset(cx, cy), style = Stroke(2.5f))
    }

    fun keyTextColor(codes: List<Int>) = if (lit(codes)) p.onAccent else p.ctrlText

    translate(left = ox, top = oy) {
        scale(k, k, Offset.Zero) {
            // 肩键：分离在机外（L2/R2 支持模拟量显示百分比）
            triggerPill(178f, 46f, 130f, 40f, 20f, K_L2, PadAxes.leftTrigger, "L2", 16f)
            pill(160f, 96f, 166f, 42f, 21f, K_L1, "L1", 18f)
            triggerPill(1290f, 46f, 130f, 40f, 20f, K_R2, PadAxes.rightTrigger, "R2", 16f)
            pill(1272f, 96f, 166f, 42f, 21f, K_R1, "R1", 18f)

            // M1 / M2：L 与 R 之间空白处，测试时点亮
            pill(688f, 66f, 104f, 44f, 22f, K_M1, "M1", 20f)
            pill(808f, 66f, 104f, 44f, 22f, K_M2, "M2", 20f)

            // 机身（白底实拍比例 2.49:1）
            val body = Path().apply {
                moveTo(240f, 150f)
                lineTo(1360f, 150f)
                cubicTo(1440f, 150f, 1490f, 190f, 1500f, 265f)
                cubicTo(1508f, 330f, 1508f, 390f, 1502f, 450f)
                cubicTo(1496f, 510f, 1492f, 560f, 1480f, 610f)
                cubicTo(1465f, 665f, 1420f, 704f, 1350f, 710f)
                lineTo(250f, 710f)
                cubicTo(180f, 704f, 135f, 665f, 120f, 610f)
                cubicTo(108f, 560f, 104f, 510f, 98f, 450f)
                cubicTo(92f, 390f, 92f, 330f, 100f, 265f)
                cubicTo(110f, 190f, 160f, 150f, 240f, 150f)
                close()
            }
            drawPath(body, p.device)
            drawPath(body, p.deviceEdge, style = Stroke(3f, join = StrokeJoin.Round))

            // 屏幕 + DroidHand
            drawRoundRect(p.screen, Offset(376f, 194f), Size(848f, 490f), CornerRadius(18f))
            drawRoundRect(p.screenEdge, Offset(376f, 194f), Size(848f, 490f), CornerRadius(18f), style = Stroke(2.5f))
            val word = tm.measure(
                AnnotatedString("DroidHand"),
                TextStyle(
                    color = p.screenText,
                    fontSize = 46.sp,
                    fontFamily = fontFamily,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 3.sp
                )
            )
            drawText(word, topLeft = Offset(800f - word.size.width / 2f, 439f - word.size.height / 2f))

            // SELECT(−) / START(＋)：图标在键内，文字标注在外上方
            label("SELECT −", 302f, 174f, p.sub, 13f, bold = false)
            circleBtn(302f, 216f, 20f, K_SELECT)
            drawRoundRect(
                keyTextColor(K_SELECT), Offset(294f, 208f), Size(16f, 16f), CornerRadius(2f),
                style = Stroke(2.4f, join = StrokeJoin.Round)
            )
            label("START ＋", 1298f, 170f, p.sub, 13f, bold = false)
            circleBtn(1298f, 211f, 20f, K_START)
            drawPath(
                Path().apply {
                    moveTo(1292f, 203f); lineTo(1305f, 211f); lineTo(1292f, 219f); close()
                },
                keyTextColor(K_START)
            )

            // 左摇杆
            val lOn = lit(K_L3)
            drawCircle(p.ctrl, 74f, Offset(230f, 312f))
            drawCircle(p.ctrlEdge, 74f, Offset(230f, 312f), style = Stroke(2.5f))
            val lcap = Offset(
                230f + PadAxes.leftX.coerceIn(-1f, 1f) * 18f,
                312f + PadAxes.leftY.coerceIn(-1f, 1f) * 18f
            )
            drawCircle(if (lOn) p.accent else p.ctrlCap, 39f, lcap)
            drawCircle(if (lOn) p.accent else p.ctrlEdge, 39f, lcap, style = Stroke(2.5f))
            drawCircle(if (lOn) p.onAccent else p.ctrlEdge, 24f, lcap, style = Stroke(2f))

            // 十字键
            val cross = Path().apply {
                moveTo(208f, 438f); lineTo(252f, 438f); lineTo(252f, 482f); lineTo(296f, 482f)
                lineTo(296f, 526f); lineTo(252f, 526f); lineTo(252f, 570f); lineTo(208f, 570f)
                lineTo(208f, 526f); lineTo(164f, 526f); lineTo(164f, 482f); lineTo(208f, 482f); close()
            }
            drawPath(cross, p.ctrl)
            val upOn = lit(K_UP)
            val downOn = lit(K_DOWN)
            val leftOn = lit(K_LEFT)
            val rightOn = lit(K_RIGHT)
            if (upOn) drawRect(p.accent, Offset(208f, 438f), Size(44f, 66f))
            if (downOn) drawRect(p.accent, Offset(208f, 504f), Size(44f, 66f))
            if (leftOn) drawRect(p.accent, Offset(164f, 482f), Size(66f, 44f))
            if (rightOn) drawRect(p.accent, Offset(230f, 482f), Size(66f, 44f))
            drawPath(cross, p.ctrlEdge, style = Stroke(2.5f, join = StrokeJoin.Round))
            val xCol = p.ctrlText.copy(alpha = 0.5f)
            drawLine(xCol, Offset(230f, 504f), Offset(212f, 486f), 3.6f, StrokeCap.Round)
            drawLine(xCol, Offset(230f, 504f), Offset(248f, 486f), 3.6f, StrokeCap.Round)
            drawLine(xCol, Offset(230f, 504f), Offset(212f, 522f), 3.6f, StrokeCap.Round)
            drawLine(xCol, Offset(230f, 504f), Offset(248f, 522f), 3.6f, StrokeCap.Round)
            fun dirColor(on: Boolean) = if (on) p.onAccent else p.ctrlText
            val upCol = dirColor(upOn)
            drawPath(Path().apply { moveTo(230f, 444f); lineTo(221f, 458f); lineTo(239f, 458f); close() }, upCol)
            drawLine(upCol, Offset(222f, 472f), Offset(238f, 472f), 2.4f, StrokeCap.Round)
            val downCol = dirColor(downOn)
            drawPath(Path().apply { moveTo(230f, 564f); lineTo(221f, 550f); lineTo(239f, 550f); close() }, downCol)
            drawLine(downCol, Offset(222f, 536f), Offset(238f, 536f), 2.4f, StrokeCap.Round)
            val leftCol = dirColor(leftOn)
            drawPath(Path().apply { moveTo(172f, 504f); lineTo(186f, 495f); lineTo(186f, 513f); close() }, leftCol)
            drawLine(leftCol, Offset(200f, 496f), Offset(200f, 512f), 2.4f, StrokeCap.Round)
            val rightCol = dirColor(rightOn)
            drawPath(Path().apply { moveTo(288f, 504f); lineTo(274f, 495f); lineTo(274f, 513f); close() }, rightCol)
            drawLine(rightCol, Offset(260f, 496f), Offset(260f, 512f), 2.4f, StrokeCap.Round)

            // ABXY：X 上 / Y 左 / A 右 / B 下
            fun face(cx: Float, cy: Float, letter: String, codes: List<Int>) {
                circleBtn(cx, cy, 30f, codes)
                label(letter, cx, cy, keyTextColor(codes), 22f)
            }
            face(1370f, 262f, "X", K_X)
            face(1322f, 312f, "Y", K_Y)
            face(1418f, 312f, "A", K_A)
            face(1370f, 362f, "B", K_B)

            // 右摇杆
            val rOn = lit(K_R3)
            drawCircle(p.ctrl, 72f, Offset(1370f, 512f))
            drawCircle(p.ctrlEdge, 72f, Offset(1370f, 512f), style = Stroke(2.5f))
            val rcap = Offset(
                1370f + PadAxes.rightX.coerceIn(-1f, 1f) * 17f,
                512f + PadAxes.rightY.coerceIn(-1f, 1f) * 17f
            )
            drawCircle(if (rOn) p.accent else p.ctrlCap, 38f, rcap)
            drawCircle(if (rOn) p.accent else p.ctrlEdge, 38f, rcap, style = Stroke(2.5f))
            drawCircle(if (rOn) p.onAccent else p.ctrlEdge, 24f, rcap, style = Stroke(2f))

            // 左下 HOME / 右下 BACK
            val hOn = lit(K_HOME)
            drawCircle(if (hOn) p.accent else p.ctrlCap, 21f, Offset(290f, 642f))
            drawCircle(if (hOn) p.accent else p.ctrlEdge, 21f, Offset(290f, 642f), style = Stroke(2.5f))
            drawPath(
                Path().apply {
                    moveTo(281f, 652f); lineTo(281f, 641f); lineTo(290f, 633f); lineTo(299f, 641f)
                    lineTo(299f, 652f); lineTo(293f, 652f); lineTo(293f, 647f); lineTo(287f, 647f)
                    lineTo(287f, 652f); close()
                },
                if (hOn) p.onAccent else p.ctrlText,
                style = Stroke(2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            label("HOME", 290f, 688f, p.sub, 13f, bold = false)

            val bOn = lit(K_BACK)
            drawCircle(if (bOn) p.accent else p.ctrlCap, 21f, Offset(1310f, 642f))
            drawCircle(if (bOn) p.accent else p.ctrlEdge, 21f, Offset(1310f, 642f), style = Stroke(2.5f))
            val backCol = if (bOn) p.onAccent else p.ctrlText
            drawArc(
                color = backCol,
                startAngle = -70f,
                sweepAngle = 285f,
                useCenter = false,
                topLeft = Offset(1300f, 632f),
                size = Size(20f, 20f),
                style = Stroke(2.4f, cap = StrokeCap.Round)
            )
            drawPath(
                Path().apply { moveTo(1315f, 631f); lineTo(1321f, 637f); lineTo(1313f, 640f); close() },
                backCol
            )
            label("BACK", 1310f, 688f, p.sub, 13f, bold = false)
        }
    }
}

/** 键码 → 人类可读的名字，测出没见过的键时也能知道是什么。 */
private fun keyNameLegacy(code: Int): String = when (code) {
    96 -> "BUTTON_A"
    97 -> "BUTTON_B"
    98 -> "BUTTON_C"
    99 -> "BUTTON_X"
    100 -> "BUTTON_Y"
    101 -> "BUTTON_Z"
    19 -> "DPAD_UP"
    20 -> "DPAD_DOWN"
    21 -> "DPAD_LEFT"
    22 -> "DPAD_RIGHT"
    102 -> "BUTTON_L1"
    103 -> "BUTTON_R1"
    104 -> "BUTTON_L2"
    105 -> "BUTTON_R2"
    106 -> "BUTTON_THUMBL"
    107 -> "BUTTON_THUMBR"
    108 -> "BUTTON_START"
    109 -> "BUTTON_SELECT"
    3 -> "HOME"
    4 -> "BACK"
    82 -> "MENU"
    187 -> "APP_SWITCH"
    else -> "KEYCODE_$code"
}
