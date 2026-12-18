package app.droidhand.launcher.data

import android.os.SystemClock

/**
 * 用户最近一次在启动器界面上有输入（触摸 / 手柄 / 遥控 / 键盘）的时间。
 * 由 MainActivity 的 dispatch* 入口统一打点，供首页的空闲屏保与自动熄屏计时使用。
 */
object UiIdle {
    /** 最近一次输入时刻（uptimeMillis）。 */
    @Volatile
    var last: Long = SystemClock.uptimeMillis()

    /** Activity 是否处于前台（onResume~onPause）。 */
    @Volatile
    var foreground: Boolean = false

    fun poke() {
        last = SystemClock.uptimeMillis()
    }
}
