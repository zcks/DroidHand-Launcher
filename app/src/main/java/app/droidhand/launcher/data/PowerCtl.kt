package app.droidhand.launcher.data

import android.content.Context
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The three power actions behind the power menu.
 *
 * "休眠" is a single press of the real power key: the screen goes to sleep and the
 * system carries on in the background. On Android the equivalent is KEYCODE_POWER (26); since a
 * third-party launcher cannot inject keys or suspend the device itself, these run through `su`
 * (the launcher is in KernelSU's allowlist). Each helper also has a no-root attempt so the menu
 * still does something on a device without a root grant.
 */
object PowerCtl {

    suspend fun sleep(ctx: Context): Result<Unit> = withContext(Dispatchers.IO) {
        // A single physical power-key tap is exactly KEYCODE_POWER; on Android that sleeps the
        // screen without shutting down. Shell owns the INJECT_EVENTS permission, so use su.
        val res = su("input keyevent 26")
        if (res.ok) {
            Result.success(Unit)
        } else if (app.droidhand.launcher.ScreenshotAccessibilityService.lockScreen()) {
            // 基础模式兜底：无障碍服务在线时用系统锁屏动作（Android 9+ 公开 API）。
            Result.success(Unit)
        } else {
            // 最后尝试隐藏 API PowerManager.goToSleep（部分 ROM 允许）。
            try {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
                val m = PowerManager::class.java.getMethod(
                    "goToSleep", Long::class.javaPrimitiveType
                )
                m.invoke(pm, System.currentTimeMillis())
                Result.success(Unit)
            } catch (e: Exception) {
                val base = RootCapability.friendly(res.output.ifBlank { e.message }, "休眠")
                Result.failure(Exception("$base 也可在系统设置里开启 DroidHand 无障碍服务后锁屏休眠。"))
            }
        }
    }

    suspend fun reboot(): Result<Unit> = withContext(Dispatchers.IO) {
        val res = su(powerCommand("reboot"))
        if (res.ok) Result.success(Unit)
        else Result.failure(Exception(RootCapability.friendly(res.output, "重启")))
    }

    suspend fun shutdown(): Result<Unit> = withContext(Dispatchers.IO) {
        val res = su(powerCommand("reboot -p"))
        if (res.ok) Result.success(Unit)
        else Result.failure(Exception(RootCapability.friendly(res.output, "关机")))
    }

    /**
     * PServer 的调用会等命令退出才返回；直接 reboot 会在系统重启前把 pservice 带走，
     * 调用方等不到结果。固件通道下改成后台延时执行，先让调用成功返回。
     */
    private fun powerCommand(base: String): String =
        if (RootEnhance.backendNow() == PrivilegeKind.PSERVER) {
            "sh -c '(sleep 0.8; $base) >/dev/null 2>&1 </dev/null &'"
        } else {
            base
        }

    private data class Shell(val ok: Boolean, val output: String)

    private fun su(command: String): Shell = if (!RootEnhance.active()) {
        Shell(false, "")
    } else try {
        val out = RootEnhance.suOut(command, 30_000L)
        Shell(out != null, out.orEmpty())
    } catch (e: Exception) {
        Shell(false, e.message ?: "")
    }
}
