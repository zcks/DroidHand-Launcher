package app.droidhand.launcher.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock

/**
 * 亮屏锁屏的待解锁状态（语义：只有熄屏瞬间启动器 UI 在前台，亮屏回来才锁）。
 *
 * 旧实现靠 SCREEN_OFF/ON 广播时机 + onPause 后 2 秒窗口猜测，快速设置面板（独立
 * QuickPanelActivity）、进程/Activity 重建、广播乱序都会漏判。这里改成显式状态：
 * - 启动器 UI 可见 = MainActivity resumed 或全局快速设置面板可见；
 * - SCREEN_OFF 时据此写 pending（同时持久化，进程/Activity 被杀后重建仍记得）；
 * - SCREEN_ON / 启动器回到前台时由 LockEffects 消费 pending 弹三调解锁屏；
 * - 解锁完成 / 熄屏发生在别的 App / 关闭亮屏锁屏 → 清 pending。
 */
object LockGate {
    private const val PREFS = "droidhand_lock"
    private const val KEY_PENDING = "pending"

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var pending = false
    @Volatile private var mainResumed = false
    @Volatile private var quickVisible = false
    /** 最近一次「启动器 UI 在前台」的时刻：熄屏瞬间系统会先发 onPause 再发 SCREEN_OFF，留一个短宽限。 */
    @Volatile private var lastVisibleAt = 0L
    private const val PAUSE_GRACE_MS = 1000L

    fun init(ctx: Context) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        pending = p.getBoolean(KEY_PENDING, false)
    }

    fun setMainResumed(v: Boolean) {
        if (v) {
            mainResumed = true
            lastVisibleAt = SystemClock.elapsedRealtime()
        } else {
            if (mainResumed) lastVisibleAt = SystemClock.elapsedRealtime()
            mainResumed = false
        }
    }

    fun setQuickPanelVisible(v: Boolean) {
        if (v) {
            quickVisible = true
            lastVisibleAt = SystemClock.elapsedRealtime()
        } else {
            if (quickVisible) lastVisibleAt = SystemClock.elapsedRealtime()
            quickVisible = false
        }
    }

    fun isPending(): Boolean = pending

    /** SCREEN_OFF：只有启动器自己的界面在前台才记待解锁；否则清掉旧标记。 */
    fun onScreenOff() {
        val now = SystemClock.elapsedRealtime()
        val recent = lastVisibleAt > 0L && now - lastVisibleAt <= PAUSE_GRACE_MS
        setPending(mainResumed || quickVisible || recent)
    }

    fun clearPending() {
        setPending(false)
    }

    private fun setPending(v: Boolean) {
        pending = v
        val p = prefs ?: return
        p.edit().putBoolean(KEY_PENDING, v).apply()
    }
}
