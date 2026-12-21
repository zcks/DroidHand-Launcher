package app.droidhand.launcher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.ScreenShot
import app.droidhand.launcher.data.UiIdle

/**
 * 全局按键过滤（启动器不在前台时生效，BACK 是前台窗口键，无障碍可以收到并吞掉）：
 * - 长按 BACK ≥500ms → 呼出全局快速设置面板（[QuickPanelActivity]），吞掉松手；
 * - 双击 BACK（两次短按，间隔 ≤300ms）→ 截图并吞掉两下；
 * - 单击 BACK → 等双击窗口（300ms）确认不是双击后 performGlobalAction(BACK) 还原返回。
 * - 启动器在前台（UiIdle.foreground=true）时交给 MainActivity 自己处理（同样的手势规则）；
 *   全局面板可见时 BACK 的 DOWN 放行给面板关闭面板、UP 吞掉；长按呼出那一按未松手前的重复事件全部吞掉。
 * - HOME 不受支持：Android 在系统策略层消费 HOME，不会送到无障碍 onKeyEvent。
 */
class ScreenshotAccessibilityService : AccessibilityService() {
    companion object {
        /** 长按 BACK 呼出面板的时长。 */
        private const val LONG_MS = 500L
        /** 两次短按判为双击的间隔（第一次松手后等待第二下的时间）。 */
        private const val DOUBLE_MS = 300L
    }

    private val main = Handler(Looper.getMainLooper())
    private var downAt = 0L
    private var longFired = false
    private var waitingSecond = false
    private var doubleFired = false
    private var injectingUntil = 0L
    /** 面板显示期间按下过 BACK：面板关闭后的那下 UP 要吞掉，不能当成单击转发给游戏。 */
    private var panelBackDown = false
    /** 长按呼出面板的那次 BACK 还没松手：这期间的所有 BACK（含重复 DOWN）都只属于这次长按。 */
    private var longHeld = false

    /** 清掉本次手势的所有中间状态与待执行任务。 */
    private fun resetGesture() {
        main.removeCallbacks(longRunnable)
        main.removeCallbacks(singleRunnable)
        downAt = 0L
        longFired = false
        waitingSecond = false
        doubleFired = false
    }

    private val longRunnable = Runnable {
        val d = downAt
        if (d > 0L && !longFired && !doubleFired) {
            longFired = true
            longHeld = true
            KeyLog.write("a11y BACK long -> panel")
            QuickPanelActivity.show(applicationContext)
        }
    }

    private val singleRunnable = Runnable {
        waitingSecond = false
        KeyLog.write("a11y BACK single -> forward")
        try {
            injectingUntil = SystemClock.uptimeMillis() + 300L
            performGlobalAction(GLOBAL_ACTION_BACK)
        } catch (_: Throwable) {
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            serviceInfo = serviceInfo?.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            }
            KeyLog.write("a11y connected")
        } catch (_: Throwable) {
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return false
        // 启动器在前台时交给 MainActivity 自己处理
        if (UiIdle.foreground) return false
        // 长按呼出面板的那一下还没松手：按键重复事件（有的手柄 repeatCount=0，只能按「还按着」判断）
        // 全部吞掉，直到真正的 UP；否则面板刚出现就被当成一次新的 BACK 关掉。
        if (longHeld) {
            if (event.action == KeyEvent.ACTION_UP) {
                longHeld = false
                resetGesture()
            }
            return true
        }
        // 全局面板可见时：DOWN 放行给面板关闭面板；手势状态在这里复位，UP 直接吞掉，
        // 避免长按呼出/退出那下松手被误判成单击、双击，或把重复事件留成陈旧状态。
        if (QuickPanelActivity.visible) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    resetGesture()
                    panelBackDown = true
                    return false
                }
                KeyEvent.ACTION_UP -> {
                    resetGesture()
                    panelBackDown = false
                    return true
                }
            }
            return false
        }
        // 消除刚 performGlobalAction 注入的返回键，避免自己再拦一次
        if (SystemClock.uptimeMillis() < injectingUntil) return false
        if (event.action == KeyEvent.ACTION_UP && panelBackDown) {
            // 面板里按下的 BACK 在面板关闭之后才松手：吞掉，别转发给游戏。
            panelBackDown = false
            resetGesture()
            return true
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                // 长按期间系统合成的重复 DOWN 只吞掉，不能触发双击截图或重置长按计时。
                if (event.repeatCount > 0) return true
                if (waitingSecond && !doubleFired) {
                    // 第二下：双击截图
                    main.removeCallbacks(singleRunnable)
                    waitingSecond = false
                    doubleFired = true
                    downAt = SystemClock.uptimeMillis()
                    KeyLog.write("a11y BACK double -> shot")
                    ScreenShot.capture(applicationContext, "a11y")
                    return true
                }
                if (!doubleFired) {
                    downAt = SystemClock.uptimeMillis()
                    longFired = false
                    main.removeCallbacks(longRunnable)
                    main.postDelayed(longRunnable, LONG_MS)
                    KeyLog.write("a11y BACK down")
                }
                return true
            }
            KeyEvent.ACTION_UP -> {
                main.removeCallbacks(longRunnable)
                if (doubleFired) {
                    doubleFired = false
                    downAt = 0L
                    return true
                }
                val wasFired = longFired
                val held = if (downAt > 0L) SystemClock.uptimeMillis() - downAt else 0L
                downAt = 0L
                longFired = false
                if (wasFired) {
                    KeyLog.write("a11y BACK up after long ${held}ms -> swallow")
                    return true
                }
                // 第一次短按松手：等双击窗口再决定是双击还是转发返回
                waitingSecond = true
                main.removeCallbacks(singleRunnable)
                main.postDelayed(singleRunnable, DOUBLE_MS)
                return true
            }
        }
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
    }
}
