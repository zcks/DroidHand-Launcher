package app.droidhand.launcher.ui

import androidx.compose.runtime.mutableStateOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 普通可变引用持有者：用于按键回调这类「组合期间刷新、回调里读取」的值，避免被 Compose 快照冻结。 */
internal class Ref<T>(var value: T? = null)

enum class Page { HOME, LIBRARY, PIN, SETTINGS, ALBUM, DETAIL, PAD, HOSTS, MOONLIGHT, STORE, THEME, DIAG }

/** 缩放档位循环：85% → 90% → … → 115% → 回到 85%。 */
private val SCALE_STEPS = floatArrayOf(0.85f, 0.9f, 0.95f, 1.0f, 1.05f, 1.1f, 1.15f)
/** 锁屏解锁所需次数档位（按同一按键 / 点击空白处）。 */
internal val UNLOCK_TAPS_STEPS = intArrayOf(2, 3, 4, 5)
/** 相册左侧选项栏行数：文件夹 / 类型 / 存储 / 排序 / 每行数量 / 多选 / 选项。 */
internal const val ALBUM_RAIL_ROWS = 7
internal val ALBUM_COL_STEPS = intArrayOf(3, 4, 5, 6)

internal fun sleepTimerLabel(sec: Int): String = when (sec) {
    15, 30 -> "${sec} 秒"
    60 -> "1 分钟"
    120 -> "2 分钟"
    300 -> "5 分钟"
    600 -> "10 分钟"
    else -> if (sec % 60 == 0) "${sec / 60} 分钟" else "${sec} 秒"
}

internal fun nextStep(v: Int, steps: IntArray): Int {
    val i = steps.indexOf(v)
    return steps[(i + 1).mod(steps.size)]
}
internal fun nextScale(v: Float): Float {
    val i = SCALE_STEPS.indexOfFirst { kotlin.math.abs(it - v) < 0.001f }
    return SCALE_STEPS[(i + 1).mod(SCALE_STEPS.size)]
}

internal fun nowClock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

/** 屏幕点亮/回到前台信号：单调递增，不归零（多 MainActivity 实例各自响应，避免互相消费掉）。 */
val screenWakeTick = mutableStateOf(0)
