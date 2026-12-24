package app.droidhand.launcher.data

/**
 * 手柄按键测试页的按键捕获开关。
 *
 * 进入测试页时 active=true：无障碍服务不再把 M2(BTN_Z) 吞去开快速面板，
 * 也不让 HOME 触发系统回桌面，而是把 M1/M2/HOME 的按下/抬起转给测试页点亮并显示键码。
 * 离开测试页（或界面进入后台）立刻复位，全局映射恢复原样。
 */
object PadKeyCapture {
    @Volatile
    var active: Boolean = false

    /** 测试页处于挂载状态（即使 Activity 因 HOME 被打断/重建也保留，用于把 HOME 拦回测试页）。 */
    @Volatile
    var mounted: Boolean = false

    /** 由测试页挂载时注册；无障碍服务通过 [forward] 把被捕获的按键写进测试页状态。 */
    @Volatile
    var sink: ((code: Int, down: Boolean) -> Unit)? = null

    @Volatile
    private var homeFlashPending: Boolean = false

    fun forward(code: Int, down: Boolean) {
        sink?.invoke(code, down)
    }

    /** HOME 把 Activity 重建到测试页时，等页面挂好后补亮一下 HOME 键。 */
    fun requestHomeFlash() {
        homeFlashPending = true
    }

    fun consumeHomeFlash(): Boolean {
        val v = homeFlashPending
        homeFlashPending = false
        return v
    }

    fun clear() {
        active = false
        mounted = false
        sink = null
        homeFlashPending = false
    }
}