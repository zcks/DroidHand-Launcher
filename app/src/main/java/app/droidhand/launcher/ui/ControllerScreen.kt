package app.droidhand.launcher.ui

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.res.painterResource
import app.droidhand.launcher.R
import androidx.compose.foundation.border
import androidx.compose.foundation.background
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

/**
 * 手柄测试页入口：style = 0 经典（SFC 配色，预设 1）、1 线稿（预设 2）。
 * 两种界面共用同一份按键状态，只是画法不同。
 */
@Composable
fun ControllerScreen(
    pressed: Set<Int>,
    lastCode: Int?,
    lineArt: Boolean = false,
    onExit: () -> Unit = {},
) {
    ControllerLegacy(pressed, lastCode, onExit)
}

/** 键码 → 人类可读的名字，测出没见过的键时也能知道是什么。 */
private fun keyName(code: Int): String = when (code) {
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
