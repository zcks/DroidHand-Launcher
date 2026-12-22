package app.droidhand.launcher.data

import android.os.SystemClock

/**
 * 向 RP6 的实体手柄设备注入 BTN_MODE（evdev 316 / 0x13c）。
 *
 * Moonlight 把 KEYCODE_BUTTON_MODE 映射成 ControllerPacket.SPECIAL_BUTTON_FLAG（Xbox Guide /
 * Steam 菜单键），PC 上的 Steam 收到后打开 Steam 菜单。
 *
 * 不能用 `input keyevent KEYCODE_BUTTON_MODE`：注入事件没有 InputDevice，Moonlight 会忽略，
 * 而且系统/游戏助手会把它当成 HOME 直接回桌面；直接 sendevent 到控制器设备才走真实手柄路径。
 */
object SteamGuide {
    /** 最近一次注入的时间：HomeKeyMonitor 据此忽略自己注入的 0x13c 事件。 */
    @Volatile
    var injectingUntil: Long = 0L
        private set

    fun sendSteamMenuKey() {
        // 基础模式 / 未授权时不注入 evdev；不阻塞无障碍主线程，先看缓存。
        if (!RootEnhance.enabled || RootEnhance.cached() == false) return
        val script = "E=; for d in /sys/class/input/event*; do n=\$(cat \"\$d/device/name\" 2>/dev/null); " +
            "case \"\$n\" in *Touch*|*touch*|*Headphone*|*Headset*|*Keyboard*|*keyboard*) continue;; " +
            "*Retroid*|*Controller*|*Gamepad*|*Xbox*|*Joystick*|*GameSir*|*8BitDo*|*DualSense*|*DUALSHOCK*) E=/dev/input/\${d##*/}; break;; esac; done; " +
            "[ -n \"\$E\" ] || E=/dev/input/event7; " +
            "sendevent \"\$E\" 1 316 1; sendevent \"\$E\" 0 0 0; sleep 0.10; " +
            "sendevent \"\$E\" 1 316 0; sendevent \"\$E\" 0 0 0"
        Thread({
            try {
                if (!RootEnhance.active()) return@Thread
                // 真正要发事件前再打开抑制窗口，避免 active()/su 启动慢导致窗口提前过期。
                injectingUntil = SystemClock.uptimeMillis() + 900L
                val p = Runtime.getRuntime().exec(arrayOf("su", "-c", script))
                if (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
                    try { p.destroyForcibly() } catch (_: Throwable) {}
                } else {
                    try { p.destroy() } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {
                injectingUntil = 0L
            }
        }, "droidhand-steam-key").apply { isDaemon = true }.start()
    }
}
