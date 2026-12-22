package app.droidhand.launcher.data

import android.content.Context
import app.droidhand.launcher.ScreenshotAccessibilityService

/**
 * 全局背键服务（M1/M2 按键过滤）的无障碍启用助手：
 * 用 root 把本应用追加进系统的 enabled_accessibility_services（保留已有服务，不覆盖）。
 * 旧的「长按返回键截图」功能已移除；类名/组件名保持兼容避免已授权设备失效。
 */
object ScreenshotAccessibility {
    fun ensureEnabled(ctx: Context) {
        val app = ctx.applicationContext
        val comp = "${app.packageName}/${ScreenshotAccessibilityService::class.java.name}"
        try {
            // 读不到当前列表（无 root / su 超时 / 被拒）时必须放弃，不能拿空列表覆盖用户已开启的其他无障碍服务。
            val rawCur = SessionGuard.suOut("settings get secure enabled_accessibility_services")
                ?: run {
                    KeyLog.write("a11y get failed: skip")
                    return
                }
            val cur = rawCur.trim()
            val parts = cur.split(':')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != "null" }
                .toMutableList()
            if (comp !in parts) {
                parts.add(comp)
                val joined = parts.joinToString(":").replace("'", "'\\''")
                SessionGuard.suOut("settings put secure enabled_accessibility_services '$joined'")
                KeyLog.write("a11y add $comp")
            }
            val en = SessionGuard.suOut("settings get secure accessibility_enabled")
            if (en != null && en.trim() != "1") {
                SessionGuard.suOut("settings put secure accessibility_enabled 1")
                KeyLog.write("a11y enabled=1")
            }
        } catch (e: Throwable) {
            KeyLog.write("a11y ensure error=${e.message}")
        }
    }
}