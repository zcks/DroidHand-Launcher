package app.droidhand.launcher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.PadKeyCapture
import app.droidhand.launcher.data.SessionConflict
import app.droidhand.launcher.data.SteamGuide
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.StreamState

/**
 * 全局按键（无障碍按键过滤，启动器不在前台时也生效）：
 * - 右背键 M2 = BTN_Z（KEYCODE_BUTTON_Z）→ 打开 / 关闭全局快速设置面板（[QuickPanelActivity]）；
 * - 左背键 M1 = BTN_C（KEYCODE_BUTTON_C）→ 仅在 Moonlight 串流中注入 Steam 菜单键（BTN_MODE）；
 * - BACK 完全放行，交还系统 / 游戏默认处理，不再拦截单击、双击、长按。
 * - 同时维护全局前台窗口（[StreamState]），窗口事件里忽略自己的透明面板。
 * - HOME 不受支持：Android 在系统策略层消费 HOME，不会送到无障碍 onKeyEvent。
 */
class ScreenshotAccessibilityService : AccessibilityService() {

    companion object {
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
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        try {
            Store.ensureInit(applicationContext)
        } catch (_: Throwable) {
        }
        try {
            serviceInfo = serviceInfo?.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                eventTypes = eventTypes or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            }
            StreamState.accessibilityAlive = true
            // 先按当前活跃窗口同步一次，避免服务重连后状态滞后。
            try {
                val active = windows?.firstOrNull { it.isActive } ?: windows?.firstOrNull()
                val root = active?.root
                val p = root?.packageName?.toString()
                if (!p.isNullOrBlank() && p != packageName) {
                    StreamState.update(p, root?.className?.toString())
                }
            } catch (_: Throwable) {
            }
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

    override fun onKeyEvent(event: KeyEvent): Boolean {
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
        }
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_Z -> {
                // RP6 右背键 M2 = BTN_Z：快速设置面板。按下触发一次；面板已开会关闭。
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (QuickPanelActivity.visible) {
                        KeyLog.write("a11y M2(BTN_Z) -> close panel")
                        QuickPanelActivity.closeCurrent()
                    } else {
                        KeyLog.write("a11y M2(BTN_Z) -> panel")
                        QuickPanelActivity.show(applicationContext)
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_C -> {
                // RP6 左背键 M1 = BTN_C：仅串流中发 Steam 菜单键；非串流放行给游戏/宿主。
                if (StreamState.isStreaming) {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                        !QuickPanelActivity.visible
                    ) {
                        KeyLog.write("a11y M1(BTN_C) -> steam menu key")
                        SteamGuide.sendSteamMenuKey()
                    }
                    return true
                }
                return false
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
