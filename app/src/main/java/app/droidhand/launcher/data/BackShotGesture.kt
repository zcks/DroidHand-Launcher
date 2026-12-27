package app.droidhand.launcher.data

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent

/**
 * 双击 BACK 截图手势（先吞下、确认不是双击后再补发返回）：
 * - 第一下 BACK 先吞掉，不让游戏 / 模拟器 / 页面立刻收到“返回”（避免双击时先弹出模拟器自己的菜单）；
 * - 第一下松开后 [WINDOW_MS] 内再次按下 BACK → 判定双击：两下都不补发，只触发 [onDoubleBack]（截图）；
 * - 窗口内没有第二下 → 补发一次单按返回 [onSingleBack]（约延迟 [WINDOW_MS]）；
 * - 第一下按住超过 [HOLD_MS]（长按）或一直不松手 → 按单按处理，立即补发一次返回并吞掉后续重复；
 * - 启动器前台由 MainActivity 处理（重新分发给原键处理链），其他 App / 游戏上方由无障碍服务处理
 *   （`performGlobalAction(GLOBAL_ACTION_BACK)`）。
 */
class BackShotGesture(
    private val onSingleBack: () -> Unit,
    private val onDoubleBack: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var downAt = 0L
    private var waitingSecond = false
    private var swallowingSecond = false
    private var singleFired = false

    private val singleRunnable = Runnable {
        if (waitingSecond) {
            waitingSecond = false
            downAt = 0L
            onSingleBack()
        }
    }

    private val holdRunnable = Runnable {
        if (downAt > 0L && !waitingSecond && !swallowingSecond && !singleFired) {
            singleFired = true
            onSingleBack()
        }
    }

    fun reset() {
        handler.removeCallbacks(singleRunnable)
        handler.removeCallbacks(holdRunnable)
        downAt = 0L
        waitingSecond = false
        swallowingSecond = false
        singleFired = false
    }

    /** BACK 事件处理：返回 true 表示吞掉该事件（BACK 的所有事件都由本手势接管）。 */
    fun handle(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (swallowingSecond) return true
                if (event.repeatCount > 0) return true
                if (waitingSecond) {
                    // 第二下：双击截图；两下都不交给 App。
                    handler.removeCallbacks(singleRunnable)
                    handler.removeCallbacks(holdRunnable)
                    waitingSecond = false
                    downAt = 0L
                    swallowingSecond = true
                    onDoubleBack()
                    return true
                }
                if (singleFired) return true
                downAt = SystemClock.uptimeMillis()
                handler.removeCallbacks(holdRunnable)
                handler.postDelayed(holdRunnable, HOLD_MS)
                return true
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(holdRunnable)
                if (swallowingSecond) {
                    swallowingSecond = false
                    downAt = 0L
                    return true
                }
                if (singleFired) {
                    singleFired = false
                    downAt = 0L
                    return true
                }
                if (downAt > 0L) {
                    downAt = 0L
                    waitingSecond = true
                    handler.removeCallbacks(singleRunnable)
                    handler.postDelayed(singleRunnable, WINDOW_MS)
                }
                return true
            }
            else -> return true
        }
    }

    companion object {
        /** 第一下松开到第二下按下的最大间隔；也是单按返回的延迟。 */
        const val WINDOW_MS = 300L
        /** 第一下按住超过这个时长按长按单按处理（立即补发一次返回，不再等第二下）。 */
        const val HOLD_MS = 400L
    }
}
