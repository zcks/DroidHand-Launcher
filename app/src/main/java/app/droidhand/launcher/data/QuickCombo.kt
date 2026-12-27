package app.droidhand.launcher.data

import android.view.KeyEvent

/**
 * 自定义呼出组合键：没有 M1 / M2 背键的掌机，用户可以自己录一组键来呼出菜单。
 *
 * - 预设仍是机型自带背键（M2 = 快速设置，M1 = 串流 Steam 菜单），不在这里配置；
 *   两项自定义默认都是空列表（未设置），不影响 RP6 现有手感。
 * - 一个自定义组合支持 2~3 个键同时按（例如 L1 + R1，或按住 L1 + R1 再点第三个键）。
 * - 组合键只观察、不吞单键：只按其中一个键时该键仍会传给游戏/宿主，因此有误触风险，
 *   录制弹层里会说明；A / B / X 保留给录制弹层的保存 / 取消 / 清除，不参与录制。
 */
object QuickCombo {
    const val TARGET_QUICK = "quick"
    const val TARGET_STEAM = "steam"
    const val MIN_KEYS = 2
    const val MAX_KEYS = 3

    /** 录制弹层的操作键（A 保存 / B 取消 / X 清除），不能录进组合里。 */
    val RESERVED: Set<Int> = setOf(
        KeyEvent.KEYCODE_BUTTON_A,
        KeyEvent.KEYCODE_BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_X,
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_ESCAPE,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_SPACE,
        KeyEvent.KEYCODE_DPAD_CENTER,
    )

    /**
     * 部分机型（RP6 实测）会在应用没处理按键时给这些键补发系统默认事件
     * （确认 / 返回 / 菜单），自定义时选中它们有误触风险。
     */
    val RISKY: Set<Int> = setOf(
        KeyEvent.KEYCODE_BUTTON_X,
        KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_THUMBL,
        KeyEvent.KEYCODE_BUTTON_THUMBR,
        KeyEvent.KEYCODE_BUTTON_START,
        KeyEvent.KEYCODE_BUTTON_SELECT,
    )

    /** 录制弹层打开期间为 true：无障碍服务暂停组合键 / 背键拦截，把按键完整交给录制弹层。 */
    @Volatile
    var capturing: Boolean = false

    fun isReserved(code: Int): Boolean = code in RESERVED

    fun isRisky(code: Int): Boolean = code in RISKY

    fun riskyKeys(keys: List<Int>): List<Int> = keys.filter { it in RISKY }

    fun sameSet(a: List<Int>, b: List<Int>): Boolean =
        a.isNotEmpty() && a.size == b.size && a.toSet() == b.toSet()

    /** 键码 → 给用户看的名字（不暴露内部 keycode / 背键代号）。 */
    fun keyLabel(code: Int): String = when (code) {
        KeyEvent.KEYCODE_BUTTON_L1 -> "L1"
        KeyEvent.KEYCODE_BUTTON_R1 -> "R1"
        KeyEvent.KEYCODE_BUTTON_L2 -> "L2"
        KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
        KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3"
        KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3"
        KeyEvent.KEYCODE_BUTTON_SELECT -> "SELECT"
        KeyEvent.KEYCODE_BUTTON_START -> "START"
        KeyEvent.KEYCODE_BUTTON_C -> "C"
        KeyEvent.KEYCODE_BUTTON_Z -> "Z"
        KeyEvent.KEYCODE_BUTTON_Y -> "Y"
        KeyEvent.KEYCODE_BUTTON_MODE -> "MODE"
        KeyEvent.KEYCODE_DPAD_UP -> "十字键 ↑"
        KeyEvent.KEYCODE_DPAD_DOWN -> "十字键 ↓"
        KeyEvent.KEYCODE_DPAD_LEFT -> "十字键 ←"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "十字键 →"
        else -> "键 #$code"
    }

    fun format(keys: List<Int>): String = keys.joinToString(" + ") { keyLabel(it) }
}
