package app.droidhand.launcher.data

import android.os.SystemClock

/**
 * 用户最近一次在启动器界面上有输入（触摸 / 手柄 / 遥控 / 键盘）的时间。
 * 由 MainActivity / QuickPanelActivity 的 dispatch* 入口统一打点，供无操作自动熄屏计时使用。
 */
object UiIdle {
    /** 最近一次输入时刻（uptimeMillis）。 */
    @Volatile
    var last: Long = SystemClock.uptimeMillis()

    /** MainActivity 是否处于前台（onResume~onPause）。 */
    @Volatile
    var foreground: Boolean = false

    /** 全局快速设置面板是否可见（独立 QuickPanelActivity）。 */
    @Volatile
    private var quickPanelVisible: Boolean = false

    /** 启动器或快速设置面板任一可见，自动熄屏计时才运行。 */
    val active: Boolean
        get() = foreground || quickPanelVisible

    /**
     * 自动熄屏共用的「本轮已休眠」标记：多实例的 IdleSleepEffect 同时跨过阈值时只有一个能抢占成功，
     * 避免两个实例先后发两次电源键（第一次熄屏、第二次又亮屏并弹出锁屏）。
     */
    @Volatile
    private var autoSleeping: Boolean = false

    fun setQuickPanelVisible(v: Boolean) {
        quickPanelVisible = v
        if (v) poke()
    }

    /** 抢占本次自动熄屏；返回 true 的调用者负责执行休眠。 */
    fun claimAutoSleep(): Boolean = synchronized(this) {
        if (autoSleeping) false else {
            autoSleeping = true
            true
        }
    }

    fun clearAutoSleep() {
        synchronized(this) { autoSleeping = false }
    }

    /** 任意用户输入 / 回到前台 / 亮屏都重置计时并解除本轮休眠标记（之后可再次自动熄屏）。 */
    fun poke() {
        last = SystemClock.uptimeMillis()
        clearAutoSleep()
    }
}
