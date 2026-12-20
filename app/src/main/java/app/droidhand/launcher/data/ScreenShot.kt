package app.droidhand.launcher.data

import android.app.NotificationManager
import android.content.Context
import app.droidhand.launcher.ScreenshotAccessibilityService
import app.droidhand.launcher.ui.CapsuleNotify
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 全局长按返回键截图。
 *
 * 走 root 执行系统截屏组合键 `input keycombination 25 26`（音量下 + 电源），
 * 由系统原生截屏流程保存到 Pictures/Screenshots 并进相册（与 RP 工具箱同款做法）。
 * 组合键不可用时退回 `screencap -p` + 媒体扫描广播。
 */
object ScreenShot {
    fun capture(ctx: Context, note: String = "back-long") {
        val app = ctx.applicationContext
        Thread({
            try {
                val ts = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                val dir = "/sdcard/Pictures/Screenshots"
                val name = "DroidHand_$ts.png"
                val path = "$dir/$name"
                // RP6 实测：su 下 `input keycombination 25 26` 只触发音量键、不截屏；
                // 直接 screencap 落盘最稳，然后用 MediaScannerConnection 登记进相册。
                val r = SessionGuard.suOut(
                    "mkdir -p '$dir'; screencap -p '$path' && echo OK",
                    6000L,
                )
                val ok = r != null && r.contains("OK")
                KeyLog.write("shot $note ok=$ok")
                if (ok) {
                    try {
                        android.media.MediaScannerConnection.scanFile(
                            app, arrayOf(path), arrayOf("image/png"), null
                        )
                    } catch (_: Throwable) {
                    }
                    toastSaved(app, name)
                }
            } catch (e: Throwable) {
                KeyLog.write("shot $note error=${e.message}")
            }
        }, "droidhand-shot").apply { isDaemon = true }.start()
    }

    /** 截图保存后的自适应胶囊轻提示（文案只留「已保存截图」）。 */
    private fun toastSaved(app: Context, name: String) {
        // 顺手清掉之前试过的截图通知通道（旧版本留下的）。
        runCatching {
            val nm = app.getSystemService(NotificationManager::class.java) ?: return@runCatching
            nm.deleteNotificationChannel("droidhand_shot")
            nm.deleteNotificationChannel("droidhand_shot_v2")
        }
        KeyLog.write("shot toast $name")
        CapsuleNotify.show(app, "已保存截图")
    }
}

/**
 * 全局返回键监听靠无障碍服务的按键过滤（FLAG_REQUEST_FILTER_KEY_EVENTS）：
 * 用 root 把本应用追加进系统的 enabled_accessibility_services（保留已有服务，不覆盖）。
 */
object ScreenshotAccessibility {
    fun ensureEnabled(ctx: Context) {
        val app = ctx.applicationContext
        val comp = "${app.packageName}/${ScreenshotAccessibilityService::class.java.name}"
        try {
            val cur = SessionGuard.suOut("settings get secure enabled_accessibility_services")?.trim().orEmpty()
            val parts = cur.split(':')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != "null" }
                .toMutableList()
            if (comp !in parts) {
                parts.add(comp)
                val joined = parts.joinToString(":")
                SessionGuard.suOut("settings put secure enabled_accessibility_services '$joined'")
                KeyLog.write("a11y add $comp")
            }
            val en = SessionGuard.suOut("settings get secure accessibility_enabled")?.trim()
            if (en != "1") {
                SessionGuard.suOut("settings put secure accessibility_enabled 1")
                KeyLog.write("a11y enabled=1")
            }
        } catch (e: Throwable) {
            KeyLog.write("a11y ensure error=${e.message}")
        }
    }
}
