/* 经典版（预设 1）：SFC 配色手柄图 —— 掌机上一直在用的那一版，原样保留。 */
package app.droidhand.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import app.droidhand.launcher.data.PadAxes
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 手柄按键测试页：画一张 Pro 手柄正面图。
 * 按下哪个键，图上对应的键就点亮（填色 + 白字），顶部同时显示键名和原始键码。
 *
 * 退出：同时按住 − 与 ＋（SELECT + START）。单按 B 不退出，免得测试时误触跳走。
 */

private val K_L1 = listOf(102, 188)
private val K_L2 = listOf(104, 190)
private val K_R2 = listOf(105, 191)
private val K_R1 = listOf(103, 189)
private val K_UP = listOf(19)
private val K_DOWN = listOf(20)
private val K_LEFT = listOf(21)
private val K_RIGHT = listOf(22)
// Android 键码：A=96 B=97 C=98 X=99 Y=100 Z=101
// （之前把 X 写成 98、Y 写成 99，等于把 X 报成了 C、Y 报成了 X —— 按 Y 不亮、按 X 亮 Y）
private val K_Y = listOf(100)
private val K_X = listOf(99)
private val K_B = listOf(97)
private val K_A = listOf(96)
private val K_L3 = listOf(106)
private val K_R3 = listOf(107)
private val K_SELECT = listOf(109)
private val K_START = listOf(108)
private val K_HOME = listOf(3, 82)
private val K_BACK = listOf(4, 111)

@Composable
fun ControllerLegacy(pressed: Set<Int>, lastCode: Int?, onExit: () -> Unit = {}) {
    val c = LocalNs2.current
    val tm = rememberTextMeasurer()

    val held = listOf(
        "L" to K_L1, "ZL" to K_L2, "R" to K_R1, "ZR" to K_R2,
        "▲" to K_UP, "▼" to K_DOWN, "←" to K_LEFT, "→" to K_RIGHT,
        "Y" to K_Y, "X" to K_X, "B" to K_B, "A" to K_A,
        "L3" to K_L3, "R3" to K_R3, "−" to K_SELECT, "＋" to K_START,
    ).filter { s -> s.second.any { it in pressed } }.joinToString(" + ") { it.first }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 64.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("手柄按键测试", color = c.text, fontSize = 38.sp, fontWeight = nsW(FontWeight.Medium))
            Spacer(Modifier.width(24.dp))
            Text(
                when {
                    held.isNotEmpty() -> "按下：$held"
                    lastCode != null -> "最近：#$lastCode · " + keyNameLegacy(lastCode)
                    else -> "按任意键试试"
                },
                color = c.sub,
                fontSize = 22.sp
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(2.dp, c.ring, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                    .clickable { onExit() }
                    .padding(horizontal = 22.dp, vertical = 8.dp)
            ) {
                Text("退出测试", color = c.text, fontSize = 20.sp)
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(c.divider))

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // 设计坐标 1600x760；先平移再缩放（pivot 用 0），这样 ox/oy 就是真正的边距，
            // 之前 pivot 传了 (ox,oy)，等于绕那个点缩放，整张图会往左上偏。
            Canvas(Modifier.fillMaxSize()) {
                // 实际内容范围：x 0..1600、y 6..720（含机身顶上的肩键）。
                // 按"内容"而不是"设计框"来居中，整机才会正好落在页面中间。
                // 外侧肩键会越过机身轮廓，所以按"含肩键的外接框"来算尺寸与居中
                val cx0 = 0f
                val cx1 = 1600f
                val cy0 = 52f
                val cy1 = 720f
                val contentW = cx1 - cx0
                val contentH = cy1 - cy0
                // 整机比页面略小一圈（原来 0.97 顶满，看着太满）
                val k = minOf(size.width / contentW, size.height / contentH) * 0.86f
                val ox = (size.width - contentW * k) / 2f - cx0 * k
                val oy = (size.height - contentH * k) / 2f - cy0 * k

                val ink = c.text
                val paper = c.surface
                val accent = c.name
                val sw = 5f
                val sw2 = 3.4f

                fun lit(codes: List<Int>) = codes.any { it in pressed }

                fun glyph(text: String, cx: Float, cy: Float, color: Color, sizeSp: Float) {
                    val laid = tm.measure(
                        AnnotatedString(text),
                        TextStyle(color = color, fontSize = sizeSp.sp, fontWeight = FontWeight.Bold)
                    )
                    drawText(laid, topLeft = Offset(cx - laid.size.width / 2f, cy - laid.size.height / 2f))
                }

                translate(left = ox, top = oy) {
                    scale(k, k, Offset.Zero) {
                        // ---- 机身：白色一体壳 + 一道细线（参考实机：握把略高于中段）----
                        drawRoundRect(paper, Offset(0f, 120f), Size(1600f, 600f), CornerRadius(150f))
                        drawRoundRect(ink, Offset(0f, 120f), Size(1600f, 600f), CornerRadius(150f), style = Stroke(sw))

                        // ---- 屏幕：16:9，白面 + 双层边框 ----
                        drawRoundRect(paper, Offset(330f, 155f), Size(940f, 529f), CornerRadius(26f))
                        drawRoundRect(ink, Offset(330f, 155f), Size(940f, 529f), CornerRadius(26f), style = Stroke(sw))
                        drawRoundRect(
                            ink.copy(alpha = 0.4f), Offset(348f, 173f), Size(904f, 493f), CornerRadius(20f),
                            style = Stroke(2f)
                        )

                        // ---- 屏幕中央：DROIDHAND 字标 ----
                        val word = tm.measure(
                            AnnotatedString("DROIDHAND"),
                            TextStyle(
                                color = ink, fontSize = 44.sp, fontWeight = FontWeight.Bold,
                                letterSpacing = 8.sp
                            )
                        )
                        drawText(word, topLeft = Offset(800f - word.size.width / 2f, 396f))

                        // ---- 肩键：贴着机身上下两角的圆角弧线 ----
                        // ZL/ZR 走圆角"外侧"（比机身圆角更大的半径），L/R 走"内侧"（更小的半径）。
                        /**
                         * 肩键：圆头的弧形按键，**一侧边缘正好压在机身轮廓上**。
                         * 用"圆头描边"画，两端就是半圆，摸起来是圆润的；压住轮廓那侧之后
                         * 再把机身轮廓补描一遍，接缝就只有一条线。
                         */
                        fun shoulderArc(
                            cx: Float, cy: Float, edgeRadius: Float, thickness: Float,
                            start: Float, sweep: Float, codes: List<Int>, label: String,
                            labelFrac: Float,
                        ) {
                            val on = lit(codes)
                            // edgeRadius 是贴合轮廓的那条边；中心线往回退半个线宽
                            val center = if (edgeRadius > 150f) edgeRadius + thickness / 2f
                            else edgeRadius - thickness / 2f
                            val outer = center + thickness / 2f + sw2
                            val tl = Offset(cx - outer, cy - outer)
                            val sz = Size(outer * 2f, outer * 2f)
                            drawArc(ink, start, sweep, false, tl, sz, style = Stroke(thickness + sw2 * 2f, cap = StrokeCap.Round))
                            drawArc(
                                if (on) ink else paper, start, sweep, false, tl, sz,
                                style = Stroke(thickness, cap = StrokeCap.Round)
                            )
                            // 标签压在弧带中间
                            val mid = start + sweep * labelFrac
                            val rad = Math.toRadians(mid.toDouble())
                            val pos = Offset(
                                cx + (center * kotlin.math.cos(rad)).toFloat(),
                                cy + (center * kotlin.math.sin(rad)).toFloat()
                            )
                            val laid = tm.measure(
                                AnnotatedString(label),
                                TextStyle(
                                    color = if (on) paper else ink, fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            drawRoundRect(
                                if (on) ink else paper,
                                Offset(pos.x - laid.size.width / 2f - 7f, pos.y - laid.size.height / 2f - 3f),
                                Size(laid.size.width + 14f, laid.size.height + 6f),
                                CornerRadius(7f)
                            )
                            drawText(
                                laid,
                                topLeft = Offset(pos.x - laid.size.width / 2f, pos.y - laid.size.height / 2f)
                            )
                        }
                        val bodyR = 150f
                        // 左上角圆心 (150,270)、右上角圆心 (1450,270)；只贴上半段圆弧
                        // 半径按"贴着机身轮廓"算：外侧带的内沿离轮廓 4、内侧带的外沿离轮廓 4
                        // ZL/ZR 压在外沿、L/R 压在内沿；两端圆头
                        // ZL/ZR：机顶上的圆顶扳机（照着示意图：底座坐在机身边缘，顶上是圆角）
                        fun trigger(cx: Float, w: Float, h: Float, codes: List<Int>, label: String) {
                            val on = lit(codes)
                            val top = 120f - h
                            val rr = androidx.compose.ui.geometry.RoundRect(
                                cx - w / 2f, top, cx + w / 2f, 120f,
                                CornerRadius(28f, 28f), CornerRadius(28f, 28f),
                                CornerRadius(0f, 0f), CornerRadius(0f, 0f)
                            )
                            val p = Path().apply { addRoundRect(rr) }
                            drawPath(p, if (on) ink else paper)
                            drawPath(p, ink, style = Stroke(sw2))
                            drawCircle(ink, 4.5f, Offset(cx, top + h * 0.28f))
                            glyph(label, cx, top + h * 0.66f, if (on) paper else ink, 19f)
                        }
                        trigger(240f, 206f, 62f, K_L2, "ZL")
                        trigger(1360f, 206f, 62f, K_R2, "ZR")

                        // L/R：圆顶扳机底下那条底板（窄条，坐在机身边缘上）
                        fun bumperBar(cx: Float, w: Float, codes: List<Int>, label: String) {
                            val on = lit(codes)
                            val h = 34f
                            drawRoundRect(
                                if (on) ink else paper,
                                Offset(cx - w / 2f, 120f), Size(w, h), CornerRadius(h / 2f)
                            )
                            drawRoundRect(
                                ink, Offset(cx - w / 2f, 120f), Size(w, h), CornerRadius(h / 2f),
                                style = Stroke(sw2)
                            )
                            glyph(label, cx, 120f + h / 2f, if (on) paper else ink, 19f)
                        }
                        bumperBar(240f, 170f, K_L1, "L")
                        bumperBar(1360f, 170f, K_R1, "R")

                        // ---- 摇杆：外圈 + 内芯（推杆时朝对应方向倒）----
                        fun stick(cx: Float, cy: Float, codes: List<Int>, ax: Float, ay: Float) {
                            val on = lit(codes)
                            drawCircle(paper, 78f, Offset(cx, cy))
                            drawCircle(ink, 78f, Offset(cx, cy), style = Stroke(sw2))
                            val dx = ax.coerceIn(-1f, 1f) * 24f
                            val dy = ay.coerceIn(-1f, 1f) * 24f
                            val cap = Offset(cx + dx, cy + dy)
                            if (dx * dx + dy * dy > 9f) {
                                drawLine(ink.copy(alpha = 0.3f), Offset(cx, cy), cap, strokeWidth = 2.5f)
                            }
                            // 按下 L3/R3：中间圈整块变黑，松开恢复白心（不再叠强调色外圈）
                            drawCircle(if (on) ink else paper, 46f, cap)
                            drawCircle(ink, 46f, cap, style = Stroke(sw2))
                        }
                        stick(150f, 330f, K_L3, PadAxes.leftX, PadAxes.leftY)
                        stick(1450f, 508f, K_R3, PadAxes.rightX, PadAxes.rightY)

                        // ---- 十字键：一个"十"字（四臂各自点亮），跟实机一致 ----
                        fun dpad(cx: Float, cy: Float) {
                            val armHalf = 26f     // 臂宽的一半
                            val armLen = 78f      // 从中心到臂端
                            val r = 14f
                            fun armPath(w: Float, h: Float, x: Float, y: Float): Path {
                                val rr = androidx.compose.ui.geometry.RoundRect(x, y, x + w, y + h, CornerRadius(r, r))
                                return Path().apply { addRoundRect(rr) }
                            }
                            val up = armPath(armHalf * 2, armLen + armHalf, cx - armHalf, cy - armLen)
                            val down = armPath(armHalf * 2, armLen + armHalf, cx - armHalf, cy - armHalf)
                            val left = armPath(armLen + armHalf, armHalf * 2, cx - armLen, cy - armHalf)
                            val right = armPath(armLen + armHalf, armHalf * 2, cx - armHalf, cy - armHalf)
                            // 四条臂先并成一个十字再描边，内部才不会出现叠线
                            var cross = Path.combine(PathOperation.Union, up, down)
                            cross = Path.combine(PathOperation.Union, cross, left)
                            cross = Path.combine(PathOperation.Union, cross, right)
                            drawPath(cross, paper)
                            drawPath(cross, ink, style = Stroke(sw2))
                            if (lit(K_UP)) drawPath(up, ink)
                            if (lit(K_DOWN)) drawPath(down, ink)
                            if (lit(K_LEFT)) drawPath(left, ink)
                            if (lit(K_RIGHT)) drawPath(right, ink)
                            // 方向三角
                            fun tri(up: Boolean, left: Boolean, right: Boolean, color: Color, size: Float) {
                                val p = Path().apply {
                                    if (up) { moveTo(cx, cy - 58f); lineTo(cx - size, cy - 58f + size * 1.4f); lineTo(cx + size, cy - 58f + size * 1.4f) }
                                    else if (!left && !right) { moveTo(cx, cy + 58f); lineTo(cx - size, cy + 58f - size * 1.4f); lineTo(cx + size, cy + 58f - size * 1.4f) }
                                    else if (left) { moveTo(cx - 58f, cy); lineTo(cx - 58f + size * 1.4f, cy - size); lineTo(cx - 58f + size * 1.4f, cy + size) }
                                    else { moveTo(cx + 58f, cy); lineTo(cx + 58f - size * 1.4f, cy - size); lineTo(cx + 58f - size * 1.4f, cy + size) }
                                    close()
                                }
                                drawPath(p, color)
                            }
                            tri(true, false, false, if (lit(K_UP)) paper else ink, 13f)
                            tri(false, false, false, if (lit(K_DOWN)) paper else ink, 13f)
                            tri(false, true, false, if (lit(K_LEFT)) paper else ink, 13f)
                            tri(false, false, true, if (lit(K_RIGHT)) paper else ink, 13f)
                        }
                        dpad(150f, 520f)

                        // ---- ABXY ----
                        fun faceBtn(cx: Float, cy: Float, letter: String, codes: List<Int>) {
                            val on = lit(codes)
                            drawCircle(if (on) ink else paper, 38f, Offset(cx, cy))
                            drawCircle(ink, 38f, Offset(cx, cy), style = Stroke(sw2))
                            glyph(letter, cx, cy, if (on) paper else ink, 25f)
                        }
                        faceBtn(1450f, 246f, "Y", K_Y)
                        faceBtn(1382f, 314f, "X", K_X)
                        faceBtn(1518f, 314f, "B", K_B)
                        faceBtn(1450f, 382f, "A", K_A)

                        // ---- − / ＋ ----
                        fun pill(cx: Float, cy: Float, codes: List<Int>, label: String) {
                            val on = lit(codes)
                            val w = 54f
                            val h = 30f
                            drawRoundRect(
                                if (on) ink else paper,
                                Offset(cx - w / 2f, cy - h / 2f), Size(w, h), CornerRadius(h / 2f)
                            )
                            drawRoundRect(
                                ink, Offset(cx - w / 2f, cy - h / 2f), Size(w, h), CornerRadius(h / 2f), style = Stroke(sw2)
                            )
                            glyph(label, cx, cy, if (on) paper else ink, 19f)
                        }
                        pill(268f, 216f, K_SELECT, "−")
                        pill(1332f, 216f, K_START, "＋")

                        // ---- 左下 小房子（HOME），右下 一圈箭头（BACK）----
                        fun roundBtn(cx: Float, cy: Float, codes: List<Int>, kind: String) {
                            val on = lit(codes)
                            drawCircle(if (on) ink else paper, 27f, Offset(cx, cy))
                            drawCircle(ink, 27f, Offset(cx, cy), style = Stroke(sw2))
                            val col = if (on) paper else ink
                            if (kind == "HOME") {
                                val p = Path().apply {
                                    moveTo(cx, cy - 11f)
                                    lineTo(cx + 11f, cy - 1f)
                                    lineTo(cx + 5f, cy - 1f)
                                    lineTo(cx + 5f, cy + 10f)
                                    lineTo(cx - 5f, cy + 10f)
                                    lineTo(cx - 5f, cy - 1f)
                                    lineTo(cx - 11f, cy - 1f)
                                    close()
                                }
                                drawPath(p, col)
                            } else {
                                // 绕一圈的箭头
                                drawArc(
                                    col, 130f, 280f, false,
                                    topLeft = Offset(cx - 10f, cy - 10f), size = Size(20f, 20f),
                                    style = Stroke(3.2f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                )
                                val head = Path().apply {
                                    moveTo(cx + 11f, cy - 9f)
                                    lineTo(cx + 3f, cy - 9f)
                                    lineTo(cx + 9f, cy - 2.5f)
                                    close()
                                }
                                drawPath(head, col)
                            }
                        }
                        roundBtn(150f, 658f, K_HOME, "HOME")
                        roundBtn(1450f, 646f, K_BACK, "BACK")
                    }
                }

                // 底部提示（画布坐标）
                val hint = tm.measure(
                    AnnotatedString("退出：同时按住 − 与 ＋（SELECT + START）"),
                    TextStyle(color = c.sub, fontSize = 19.sp)
                )
                drawText(
                    hint,
                    topLeft = Offset((size.width - hint.size.width) / 2f, size.height - hint.size.height - 6f)
                )
            }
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
