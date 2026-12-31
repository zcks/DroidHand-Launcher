package app.droidhand.launcher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import app.droidhand.launcher.data.BackShotGesture
import app.droidhand.launcher.data.DiagLog
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.PadKeyCapture
import app.droidhand.launcher.data.QuickCombo
import app.droidhand.launcher.data.SessionConflict
import app.droidhand.launcher.data.ScreenShot
import app.droidhand.launcher.data.ShortcutActions
import app.droidhand.launcher.data.ShortcutSlots
import app.droidhand.launcher.data.SteamGuide
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.StreamState
import app.droidhand.launcher.data.UiIdle
import app.droidhand.launcher.ui.CapsuleNotify
import app.droidhand.launcher.ui.VolumeKeys

/**
 * 全局按键（无障碍按键过滤，启动器不在前台时也生效）：
 * - 右背键 M2 = BTN_Z（KEYCODE_BUTTON_Z）→ 打开 / 关闭全局快速设置面板（[QuickPanelActivity]）；仅当「呼出快速设置」的自定义组合键未设置时生效，设置后 M2 恢复原键值透传；
 * - 左背键 M1 = BTN_C（KEYCODE_BUTTON_C）→ 仅在 Moonlight 串流中注入 Steam 菜单键（BTN_MODE）；仅当「呼出 Steam 菜单」的自定义组合键未设置时生效，设置后 M1 恢复原键值透传；
 * - 自定义呼出组合键（设置 → 增强与设备 → 快捷入口里录制，默认未设置）：
 *   可呼出快速设置面板（开 / 关 [QuickPanelActivity]），串流中可发送 Steam 菜单键；
 *   供没有 M1/M2 背键的掌机使用，只观察不吞单键；
 * - BACK：双击（先吞第一下，确认不是双击后补发单按返回）截图，由 [BackShotGesture] 判定；避免双击时先触发游戏/模拟器自己的返回菜单。
 * - 音量键（UP / DOWN / MUTE，含长按重复）：全局接管为 DroidHand 音量 HUD，直接调整媒体音量并吞掉按键，不弹系统音量面板。
 * - 同时维护全局前台窗口（[StreamState]），窗口事件里忽略自己的透明面板。
 * - HOME 不受支持：Android 在系统策略层消费 HOME，不会送到无障碍 onKeyEvent。
 */
class ScreenshotAccessibilityService : AccessibilityService() {

    companion object {
        /** 组合键两键按下的最大间隔：超过这个时间就不算“同时按”。 */
        private const val COMBO_WINDOW_MS = 300L

        @Volatile
        private var instance: ScreenshotAccessibilityService? = null

        /** 基础模式休眠兜底：无障碍服务在线时调用系统锁屏；成功返回 true。 */
        fun lockScreen(): Boolean {
            val s = instance ?: return false
            return try {
                s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            } catch (_: Throwable) {
                false
            }
        }

        /** 向当前前台应用发送一次返回（「返回」快捷动作）。 */
        fun performBack(): Boolean {
            val s = instance ?: return false
            return try {
                val ok = s.performGlobalAction(GLOBAL_ACTION_BACK)
                KeyLog.write("a11y back action=$ok")
                ok
            } catch (_: Throwable) {
                false
            }
        }

        /** 双击 BACK 截图：优先走系统全局截图动作（API 31+），自带系统截图流程与反馈。 */
        fun globalTakeScreenshot(): Boolean {
            val s = instance ?: return false
            return try {
                val ok = s.performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                KeyLog.write("a11y shot global=$ok")
                ok
            } catch (e: Throwable) {
                KeyLog.write("a11y shot global err=${e.message}")
                false
            }
        }

        /** 全局截图动作不可用时的兜底：takeScreenshot() 拿图后自己写入 Pictures/Screenshots。 */
        fun captureToGallery(ctx: android.content.Context, note: String): Boolean {
            val s = instance ?: return false
            val app = ctx.applicationContext
            return try {
                s.takeScreenshot(Display.DEFAULT_DISPLAY, s.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val hb = result.hardwareBuffer
                        val cs = result.colorSpace
                        Thread({
                            try {
                                val copy = Bitmap.wrapHardwareBuffer(hb, cs)?.copy(Bitmap.Config.ARGB_8888, false)
                                if (copy != null && ScreenShot.saveBitmap(app, copy, note)) {
                                    CapsuleNotify.show(app, "已保存截图")
                                }
                            } catch (e: Throwable) {
                                KeyLog.write("a11y shot api err=${e.message}")
                            } finally {
                                try { hb.close() } catch (_: Throwable) {}
                            }
                        }, "droidhand-shot").start()
                    }

                    override fun onFailure(errorCode: Int) {
                        KeyLog.write("a11y shot api fail=$errorCode")
                    }
                })
                true
            } catch (e: Throwable) {
                KeyLog.write("a11y shot api throw=${e.message}")
                false
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        try {
            Store.ensureInit(applicationContext)
            DiagLog.init(applicationContext)
        } catch (_: Throwable) {
        }
        try {
            serviceInfo = serviceInfo?.apply {
                // 不申请 canRetrieveWindowContent；前台窗口统一由 TYPE_WINDOW_STATE_CHANGED 事件更新。
                flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
                eventTypes = eventTypes or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            }
            StreamState.accessibilityAlive = true
            KeyLog.write("a11y connected")
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        StreamState.accessibilityAlive = false
        super.onDestroy()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        StreamState.accessibilityAlive = false
        return super.onUnbind(intent)
    }

    /**
     * 自定义组合键匹配：记录每个键按下的时刻；全部键同时按住，且最早按下的两键间隔在
     * [COMBO_WINDOW_MS] 内即可触发（支持“按住两键 + 再点第三键”，也支持三键同时按）。
     * 触发后锁存到全部松开，避免长按连发。
     */
    private class ComboTracker {
        private var keys: List<Int> = emptyList()
        private val downAt = HashMap<Int, Long>()
        private var fired = false

        fun handle(event: KeyEvent, now: Long, configured: List<Int>): Boolean {
            val norm = configured.distinct().take(QuickCombo.MAX_KEYS).sorted()
            if (norm != keys) {
                keys = norm
                downAt.clear()
                fired = false
            }
            if (keys.size < QuickCombo.MIN_KEYS) return false
            val code = event.keyCode
            if (code !in keys) return false
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount > 0) return false
                    downAt[code] = now
                    if (!fired && downAt.size == keys.size) {
                        val times = downAt.values.sorted()
                        if (times.size >= 2 && times[1] - times[0] <= COMBO_WINDOW_MS) {
                            fired = true
                            return true
                        }
                    }
                }
                KeyEvent.ACTION_UP -> {
                    downAt.remove(code)
                    if (downAt.isEmpty()) fired = false
                }
            }
            return false
        }
    }

    private val quickTracker = ComboTracker()
    private val steamTracker = ComboTracker()
    private val comboTracker1 = ComboTracker()
    private val comboTracker2 = ComboTracker()
    private val m1Gesture = SlotGesture()
    private val m2Gesture = SlotGesture()
    // 补发单按 BACK 后的防回环窗口：忽略自己注入的 BACK。
    private var backInjectUntil = 0L
    private val backShot = BackShotGesture(
        onSingleBack = {
            backInjectUntil = SystemClock.uptimeMillis() + 300L
            KeyLog.write("a11y BACK single -> inject back")
            try {
                performGlobalAction(GLOBAL_ACTION_BACK)
            } catch (_: Throwable) {
            }
        },
        onDoubleBack = { ScreenShot.capture(applicationContext, "a11y-back") },
        onEvent = { DiagLog.write("backshot-a11y", it) },
    )

    private fun trackCustomCombos(event: KeyEvent) {
        val now = SystemClock.uptimeMillis()
        val s = Store.state.value
        val c1 = s.comboKeys1
        if (c1.isNotEmpty()) {
            val act = s.shortcutAction(ShortcutSlots.COMBO1)
            if (act != ShortcutActions.NONE && comboTracker1.handle(event, now, c1)) {
                KeyLog.write("a11y combo1 -> action=$act")
                ShortcutActions.run(applicationContext, act)
            }
        }
        val c2 = s.comboKeys2
        if (c2.isNotEmpty()) {
            val act = s.shortcutAction(ShortcutSlots.COMBO2)
            if (act != ShortcutActions.NONE && comboTracker2.handle(event, now, c2)) {
                KeyLog.write("a11y combo2 -> action=$act")
                ShortcutActions.run(applicationContext, act)
            }
        }
    }

    private fun toggleQuickPanel(from: String) {
        if (QuickPanelActivity.visible) {
            KeyLog.write("a11y $from -> close panel")
            QuickPanelActivity.closeCurrent()
        } else {
            KeyLog.write("a11y $from -> panel")
            QuickPanelActivity.show(applicationContext)
        }
    }

    /** M1/M2 槽位手势：短按 / 双击 / 长按分别绑定动作；全部未绑定时由调用方决定是否透传。 */
    private class SlotGesture {
        private val handler = Handler(Looper.getMainLooper())
        private var downAt = 0L
        private var waitingSecond = false
        private var swallowingSecond = false
        private var longFired = false
        private var immediateFired = false
        private var curShort = ShortcutActions.NONE
        private var curDouble = ShortcutActions.NONE
        private var curLong = ShortcutActions.NONE
        private var fire: ((Int) -> Unit)? = null

        private val singleRunnable = Runnable {
            if (waitingSecond) {
                waitingSecond = false
                downAt = 0L
                val id = curShort
                if (id != ShortcutActions.NONE) fire?.invoke(id)
            }
        }
        private val longRunnable = Runnable {
            if (downAt > 0L && !waitingSecond && !longFired) {
                longFired = true
                val id = curLong
                if (id != ShortcutActions.NONE) fire?.invoke(id)
            }
        }

        fun reset() {
            handler.removeCallbacks(singleRunnable)
            handler.removeCallbacks(longRunnable)
            downAt = 0L
            waitingSecond = false
            swallowingSecond = false
            longFired = false
            immediateFired = false
        }

        fun handle(
            event: KeyEvent,
            shortId: Int,
            doubleId: Int,
            longId: Int,
            onFire: (Int) -> Unit,
        ): Boolean {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount > 0) return true
                    if (swallowingSecond) return true
                    if (waitingSecond) {
                        handler.removeCallbacks(singleRunnable)
                        waitingSecond = false
                        downAt = 0L
                        swallowingSecond = true
                        val id = curDouble
                        if (id != ShortcutActions.NONE) onFire(id)
                        return true
                    }
                    downAt = SystemClock.uptimeMillis()
                    curShort = shortId
                    curDouble = doubleId
                    curLong = longId
                    fire = onFire
                    longFired = false
                    immediateFired = false
                    handler.removeCallbacks(longRunnable)
                    handler.removeCallbacks(singleRunnable)
                    if (longId != ShortcutActions.NONE) handler.postDelayed(longRunnable, 500L)
                    if (doubleId == ShortcutActions.NONE && longId == ShortcutActions.NONE) {
                        immediateFired = true
                        if (shortId != ShortcutActions.NONE) onFire(shortId)
                    }
                    return true
                }
                KeyEvent.ACTION_UP -> {
                    handler.removeCallbacks(longRunnable)
                    if (swallowingSecond) {
                        swallowingSecond = false
                        downAt = 0L
                        return true
                    }
                    if (longFired) {
                        longFired = false
                        downAt = 0L
                        return true
                    }
                    if (immediateFired) {
                        immediateFired = false
                        downAt = 0L
                        return true
                    }
                    if (downAt > 0L) {
                        downAt = 0L
                        if (curDouble != ShortcutActions.NONE) {
                            waitingSecond = true
                            handler.removeCallbacks(singleRunnable)
                            handler.postDelayed(singleRunnable, 280L)
                        } else {
                            val id = curShort
                            if (id != ShortcutActions.NONE) fire?.invoke(id)
                        }
                    }
                    return true
                }
                else -> return true
            }
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        DiagLog.key("a11y", event)
        // 录制自定义组合键期间：组合键 / 背键都不拦截，按键原样交回启动器录制弹层。
        if (QuickCombo.capturing) {
            m1Gesture.reset()
            m2Gesture.reset()
            return false
        }
        // 媒体音量键：全局替换成 DroidHand 音量 HUD（吞掉事件，避免系统音量面板）。
        if (VolumeKeys.isVolumeKey(event.keyCode)) {
            return VolumeKeys.handle(this, event)
        }
        // 双击 BACK 截图（先吞后补版）：启动器前台交给 MainActivity；面板/测试页/录制中不参与。
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (!Store.state.value.backShot || app.droidhand.launcher.data.isGamepadFaceBack(event)) {
                backShot.reset()
                return false
            }
            if (UiIdle.foreground || QuickPanelActivity.visible || PadKeyCapture.active || QuickCombo.capturing) {
                backShot.reset()
                return false
            }
            if (SystemClock.uptimeMillis() < backInjectUntil) {
                // 自己刚补发的 BACK：直接放过，不能再被拦一次。
                backShot.reset()
                return false
            }
            return backShot.handle(event)
        }
        // 手柄按键测试页打开时：M1/M2/HOME 都交给测试页捕获（不弹快速设置、不回桌面、不注入 Steam 键）。
        if (PadKeyCapture.active) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_Z, KeyEvent.KEYCODE_BUTTON_C, KeyEvent.KEYCODE_HOME -> {
                    if (!(event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0)) {
                        PadKeyCapture.forward(event.keyCode, event.action == KeyEvent.ACTION_DOWN)
                    }
                    return true
                }
            }
        } else {
            // 自定义组合键只观察不吞事件：单键动作照常交给游戏/宿主，避免“不是组合键时丢按键”。
            trackCustomCombos(event)
        }
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_Z -> {
                // M2 单击固定打开/关闭快速设置；双击/长按可选绑定（默认未设置）。
                val s = Store.state.value
                val dbl = s.shortcutAction(ShortcutSlots.M2_DOUBLE)
                val lng = s.shortcutAction(ShortcutSlots.M2_LONG)
                return m2Gesture.handle(
                    event, ShortcutActions.ACTION_QUICK_PANEL, dbl, lng,
                ) { id ->
                    if (id == ShortcutActions.ACTION_QUICK_PANEL) toggleQuickPanel("M2(BTN_Z)")
                    else {
                        KeyLog.write("a11y M2 slot -> action=$id")
                        ShortcutActions.run(applicationContext, id)
                    }
                }
            }
            KeyEvent.KEYCODE_BUTTON_C -> {
                // M1 短按/双击/长按全部由用户绑定，默认空 = 透传给游戏/宿主。
                val s = Store.state.value
                val sh = s.shortcutAction(ShortcutSlots.M1_SHORT)
                val dbl = s.shortcutAction(ShortcutSlots.M1_DOUBLE)
                val lng = s.shortcutAction(ShortcutSlots.M1_LONG)
                if (sh == ShortcutActions.NONE && dbl == ShortcutActions.NONE && lng == ShortcutActions.NONE) {
                    m1Gesture.reset()
                    return false
                }
                return m1Gesture.handle(event, sh, dbl, lng) { id ->
                    KeyLog.write("a11y M1 slot -> action=$id")
                    ShortcutActions.run(applicationContext, id)
                }
            }
            else -> return false
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            // 自己的透明面板（QuickPanelActivity / SessionConflictActivity）盖在串流上时不改变
            // 「前台是 Moonlight 串流」的判断。回到 DroidHand 主界面时由 MainActivity.onResume 主动更新。
            if (pkg == packageName) return
            val cls = event.className?.toString()
            StreamState.update(pkg, cls)
            SessionConflict.onForeground(applicationContext, pkg, cls)
        }
    }

    override fun onInterrupt() {
    }
}
