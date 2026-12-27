package app.droidhand.launcher.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 两个摇杆的当前轴值（-1..1）与左右扳机模拟量（0..1），由 MainActivity 的
 * dispatchGenericMotionEvent 持续更新。按键测试页用它把摇杆画成"被推向哪边就朝哪边倒"
 * 并显示扳机行程，顺带验证轴是否正常。
 */
object PadAxes {
    var leftX by mutableStateOf(0f)
    var leftY by mutableStateOf(0f)
    var rightX by mutableStateOf(0f)
    var rightY by mutableStateOf(0f)
    var leftTrigger by mutableStateOf(0f)
    var rightTrigger by mutableStateOf(0f)

    fun reset() {
        leftX = 0f; leftY = 0f; rightX = 0f; rightY = 0f
        leftTrigger = 0f; rightTrigger = 0f
    }
}
