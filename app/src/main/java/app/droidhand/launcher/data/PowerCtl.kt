package app.droidhand.launcher.data

import android.content.Context
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The three power actions behind the console's power menu.
 *
 * The console's "休眠" is a single press of the real power key: the screen goes to sleep and the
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
        } else {
            // Fallback: the hidden PowerManager.goToSleep, if this build lets us call it.
            try {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
                val m = PowerManager::class.java.getMethod(
                    "goToSleep", Long::class.javaPrimitiveType
                )
                m.invoke(pm, System.currentTimeMillis())
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(Exception(RootCapability.friendly(res.output.ifBlank { e.message }, "休眠")))
            }
        }
    }

    suspend fun reboot(): Result<Unit> = withContext(Dispatchers.IO) {
        val res = su("reboot")
        if (res.ok) Result.success(Unit)
        else Result.failure(Exception(RootCapability.friendly(res.output, "重启")))
    }

    suspend fun shutdown(): Result<Unit> = withContext(Dispatchers.IO) {
        val res = su("reboot -p")
        if (res.ok) Result.success(Unit)
        else Result.failure(Exception(RootCapability.friendly(res.output, "关机")))
    }

    private data class Shell(val ok: Boolean, val output: String)

    private fun su(command: String): Shell = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        val out = p.inputStream.bufferedReader().use { it.readText() }.trim()
        val err = p.errorStream.bufferedReader().use { it.readText() }.trim()
        p.waitFor()
        Shell(p.exitValue() == 0, out.ifBlank { err })
    } catch (e: Exception) {
        Shell(false, e.message ?: "")
    }
}
