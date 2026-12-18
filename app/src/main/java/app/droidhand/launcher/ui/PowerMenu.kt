package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One row of the console's power sheet. */
data class PowerRow(val id: String, val label: String, val hint: String? = null)

/** 1920×1080 设计空间（dp=px）：菜单宽 582、行高 113、选中行 211、选中卡外沿 582×124、分隔线 1px #909090。 */
private val MENU_W = 582.dp
private val ROW_H = 113.dp
private val ROW_H_SEL = 211.dp
private val CARD_H = 118.dp       // 118 + 6dp 描边居中 → 外沿 124
private val CARD_INSET = 3.dp     // 描边一半，使外沿与菜单左右齐平
private val CARD_RADIUS = 19.dp
private val HINT_H = 49.dp
private val RULE = Color(0xFF909090)

/**
 * The console's power dialog. Level 0 offers 休眠 / 电源选项 / 取消; choosing 电源选项 expands
 * to 休眠 / 重新启动 / 关闭电源 / 取消 — exactly the two screens in the reference capture. The
 * focused row wears the same travelling sweep as a selected cover, with a white power glyph.
 */
@Composable
fun PowerMenu(level: Int, index: Int, onPick: (Int) -> Unit, onCancel: () -> Unit) {
    val angle = sweepAngle()
    val rows = if (level == 0) {
        listOf(
            PowerRow("sleep", "休眠"),
            PowerRow("options", "电源选项", "将关闭处于暂停状态的软件。"),
            PowerRow("cancel", "取消"),
        )
    } else {
        listOf(
            PowerRow("sleep", "休眠"),
            PowerRow("reboot", "重新启动"),
            PowerRow("shutdown", "关闭电源"),
            PowerRow("cancel", "取消"),
        )
    }
    val safe = index.coerceIn(0, rows.lastIndex)

    Box(
        // 遮罩四角 RGB(27,24,27)：0xE6050505 (alpha .9) 叠在 235 背景上 ≈ 27
        Modifier.fillMaxSize().background(Color(0xE6050505)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(MENU_W)
                // 菜单最上一条分隔线
                .drawBehind {
                    drawLine(RULE, Offset(0f, 0.5f), Offset(size.width, 0.5f), 1.dp.toPx())
                }
        ) {
            rows.forEachIndexed { i, r ->
                val focused = i == safe
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(if (focused) ROW_H_SEL else ROW_H)
                        .drawBehind {
                            if (focused) {
                                val cardH = CARD_H.toPx()
                                val inset = CARD_INSET.toPx()
                                val cardW = size.width - 2 * inset
                                val top = (size.height - cardH) / 2f
                                drawRoundRect(
                                    Color(0xFF0A0A0A),
                                    topLeft = Offset(inset, top),
                                    size = Size(cardW, cardH),
                                    cornerRadius = CornerRadius(CARD_RADIUS.toPx())
                                )
                                drawRoundRect(
                                    brush = sweepBrush(cardW, cardH, angle),
                                    topLeft = Offset(inset, top),
                                    size = Size(cardW, cardH),
                                    cornerRadius = CornerRadius(CARD_RADIUS.toPx()),
                                    style = Stroke(6.dp.toPx())
                                )
                            }
                            // 行间分隔线：1px #909090，通栏
                            drawLine(
                                RULE,
                                Offset(0f, size.height - 0.5f),
                                Offset(size.width, size.height - 0.5f),
                                1.dp.toPx()
                            )
                        }
                        .clip(RoundedCornerShape(if (focused) CARD_RADIUS else 0.dp))
                        .clickable {
                            if (r.id == "cancel") onCancel() else onPick(i)
                        }
                        // 文字左缘 x700、菜单左缘 x669 → 内缩 31
                        .padding(horizontal = 31.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (r.id == "sleep") {
                            Glyph(Glyph.POWER, Color.White, 36.dp) // 电源图标 bbox 36×39
                            Spacer(Modifier.width(22.dp))
                        }
                        Text(
                            r.label,
                            color = Color.White,
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Normal
                        )
                    }
                }
                if (r.hint != null) {
                    // 提示占独立 49 高带，上下各一条分隔线
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(HINT_H)
                            .padding(horizontal = 31.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(r.hint, color = LocalNs2.current.sub, fontSize = 24.sp)
                    }
                    // 该带的底部分隔线
                    Box(Modifier.fillMaxWidth().height(1.dp).background(RULE))
                }
            }
        }
    }
}
