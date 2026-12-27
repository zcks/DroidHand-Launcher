package app.droidhand.launcher.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import app.droidhand.launcher.ScreenshotAccessibilityService
import app.droidhand.launcher.ui.CapsuleNotify
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 双击 BACK 截图。
 *
 * 优先让无障碍服务执行系统全局截图（API 31+，走系统截图流程，自动存到 Pictures/Screenshots）；
 * 不可用时退回 AccessibilityService.takeScreenshot() 并自己写入 MediaStore 的 Pictures/Screenshots。
 * 两种方式都不需要 Root / 增强功能。
 */
object ScreenShot {
    fun capture(ctx: Context, note: String = "back-double") {
        val app = ctx.applicationContext
        if (ScreenshotAccessibilityService.globalTakeScreenshot()) {
            KeyLog.write("shot $note global")
            return
        }
        if (ScreenshotAccessibilityService.captureToGallery(app, note)) {
            KeyLog.write("shot $note api")
            return
        }
        KeyLog.write("shot $note unavailable")
        CapsuleNotify.show(app, "截图失败：请先开启无障碍服务")
    }

    /** 把无障碍 takeScreenshot 拿到的位图写入系统截图目录（相册可见）。 */
    internal fun saveBitmap(ctx: Context, bitmap: Bitmap, note: String): Boolean = try {
        val name = "DroidHand_${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Screenshots")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            KeyLog.write("shot $note insert fail")
            false
        } else {
            val ok = resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } == true
            if (ok) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } else {
                // 写入失败别留下 IS_PENDING 的坏条目。
                runCatching { resolver.delete(uri, null, null) }
            }
            KeyLog.write("shot $note save ok=$ok")
            ok
        }
    } catch (e: Throwable) {
        KeyLog.write("shot $note save error=${e.message}")
        false
    }
}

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
