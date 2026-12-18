package app.droidhand.launcher.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key

/**
 * 手柄 A/B 交换（设置 → 显示与主题 → 手柄 A/B 交换）。
 *
 * 职责只有两个，保证「提示怎么写，手柄就怎么按」：
 *  - [logical]：按键分发前把物理 A/B 换成逻辑 A/B（在 App.kt 的 dispatchKey 开头调用一次）；
 *  - [button] / [fix]：界面上的按键提示与文案统一经这里换字，开关一拨所有出现 A/B 的地方同步变。
 * 默认关闭（abSwapped=false）时两者都是恒等变换。
 */
object KeyLabels {
    /** 由 App 在组合时写入当前设置，供 KeyHint 等普通组件读取并触发重组。 */
    var abSwapped by mutableStateOf(false)

    /** 物理键 → 逻辑键。只互换 A/B；其它键原样返回。 */
    fun logical(k: Key): Key = if (!abSwapped) k else when (k) {
        Key.ButtonA -> Key.ButtonB
        Key.ButtonB -> Key.ButtonA
        else -> k
    }

    /** 按键标签换字："A" ↔ "B"，其它（"▲▼"、"◀▶"、"+"、"X" 等）原样返回。 */
    fun button(label: String): String = when {
        !abSwapped -> label
        label == "A" -> "B"
        label == "B" -> "A"
        else -> label
    }

    /**
     * 一段普通文案里的独立按键名 A/B 对调。
     * 只认独立 token（前后不是字母/数字/下划线），所以 BACK、App、APK、START、USB 这类不受影响；
     * "A/B" → "B/A"、"B/BACK/X" → "A/BACK/X"。
     */
    fun fix(text: String): String {
        if (!abSwapped) return text
        return text
            .replace(Regex("(?<![A-Za-z0-9_])A(?![A-Za-z0-9_])"), "\u0001")
            .replace(Regex("(?<![A-Za-z0-9_])B(?![A-Za-z0-9_])"), "A")
            .replace("\u0001", "B")
    }
}
