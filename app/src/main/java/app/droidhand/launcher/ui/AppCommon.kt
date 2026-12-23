package app.droidhand.launcher.ui

import androidx.compose.runtime.mutableStateOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 普通可变引用持有者：用于按键回调这类「组合期间刷新、回调里读取」的值，避免被 Compose 快照冻结。 */
internal class Ref<T>(var value: T? = null)

enum class Page { HOME, LIBRARY, PIN, SETTINGS, ALBUM, DETAIL, PAD, HOSTS, MOONLIGHT, STORE }

/** 缩放档位循环：85% → 90% → … → 115% → 回到 85%。 */
private val SCALE_STEPS = floatArrayOf(0.85f, 0.9f, 0.95f, 1.0f, 1.05f, 1.1f, 1.15f)
/** 空闲屏保档位（分钟，0 = 关闭）。 */
internal val IDLE_SAVER_STEPS = intArrayOf(0, 5, 10, 15, 30)
/** 无操作自动熄屏档位（分钟，0 = 关闭）。 */
internal val SLEEP_TIMER_STEPS = intArrayOf(0, 15, 30, 60, 120)
/** 锁屏解锁所需次数档位（按同一按键 / 点击空白处）。 */
internal val UNLOCK_TAPS_STEPS = intArrayOf(2, 3, 4, 5)

internal fun nextStep(v: Int, steps: IntArray): Int {
    val i = steps.indexOf(v)
    return steps[(i + 1).mod(steps.size)]
}
internal fun nextScale(v: Float): Float {
    val i = SCALE_STEPS.indexOfFirst { kotlin.math.abs(it - v) < 0.001f }
    return SCALE_STEPS[(i + 1).mod(SCALE_STEPS.size)]
}

internal fun nowClock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

/** 屏幕点亮信号：MainActivity 的 SCREEN_ON 接收器自增，锁屏监听它重新弹出。 */
val screenWakeTick = mutableStateOf(0)
