package app.droidhand.launcher.data

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * A play session starts when the launcher hands a game (or an Android app) to another package.
 * Coming back to HOME ends it: most emulators keep their emulation thread, GPU context and audio
 * running in the background, which costs battery and thermal headroom on a handheld.
 *
 * The pending session is stored in preferences rather than in memory, because the launcher is
 * often killed by the system while a game runs. A short grace period protects a quick peek at HOME
 * (tap HOME, then jump straight back into the game) from having unsaved progress killed.
 */
object SessionGuard {

    private const val TAG = "SessionGuard"
    private const val FILE = "droidhand_session"
    private const val K_PKGS = "pkgs"
    private const val K_AT = "at"
    private const val K_KIND = "kind"

    /** A session shorter than this is a transient focus change, not a return from a game. */
    private const val MIN_AWAY_MS = 1_500L
    /** Wait this long before reaping, so a quick switch back into the game cancels the kill. */
    private const val GRACE_MS = 2_500L
    /** A stale session (clock jump, device off for a day) must not kill anything. */
    private const val MAX_AGE_MS = 6L * 3600 * 1000

    /** Maintained by MainActivity; true only while our own Activity is resumed. */
    @Volatile
    var launcherResumed = false

    /** 共享的 su 流读线程池：随用随起、闲置回收，避免每次 suOut 新建又漏关（线程泄漏）。 */
    private val pool = java.util.concurrent.Executors.newCachedThreadPool()

    /** 共享 IO 协程作用域：settle/stopAllNow 不再每次 new 一个 Scope。 */
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Remember what we just started. `at` is preserved when a cancelled kill is re-queued. */
    fun mark(ctx: Context, pkgs: List<String>, kind: String, at: Long = System.currentTimeMillis()) {
        val arr = JSONArray()
        pkgs.distinct()
            .filter { it.isNotBlank() && it != ctx.packageName }
            .forEach { arr.put(it) }
        if (arr.length() == 0) return
        prefs(ctx).edit()
            .putString(K_PKGS, arr.toString())
            .putLong(K_AT, at)
            .putString(K_KIND, kind)
            .apply()
    }

    /**
     * Called on every return to the front. Consumes the pending session and, after the grace
     * period, force-stops its packages if the launcher is still in the foreground.
     */
    /** @return 真的是"从一局游戏回来"（离开超过 MIN_AWAY_MS）时为 true。 */
    fun settle(ctx: Context, settings: Settings): Boolean {
        val p = prefs(ctx)
        val raw = p.getString(K_PKGS, null) ?: return false
        val at = p.getLong(K_AT, 0L)
        val kind = p.getString(K_KIND, "emu") ?: "emu"
        p.edit().remove(K_PKGS).remove(K_AT).remove(K_KIND).apply()
        if (at <= 0L) return false
        val away = System.currentTimeMillis() - at
        trace( "settle: kind=$kind away=${away}ms raw=$raw")
        if (away < MIN_AWAY_MS || away > MAX_AGE_MS) return false

        val enabled = settings.autoKillHost
        trace( "settle: enabled=$enabled")
        if (!enabled) return true

        val pkgs = try {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }.filter { it != ctx.packageName }
        if (pkgs.isEmpty()) return true

        val targets = pkgs

        io.launch {
            delay(GRACE_MS)
            if (!inForeground(ctx)) {
                // Back into the game before the grace period elapsed: keep the session pending,
                // unless a newer launch has already replaced it.
                trace( "grace cancelled: launcher not in foreground, session re-queued")
                if (prefs(ctx).getString(K_PKGS, null) == null) mark(ctx, pkgs, kind, at)
                return@launch
            }
            stop(ctx, targets)
        }
        return true
    }

    /**
     * Process importance is more reliable than an Activity flag: a second launcher instance can
     * pause the first one *after* the new one has already resumed, which would flip a plain
     * boolean to false while HOME is actually on screen.
     */
    private fun inForeground(ctx: Context): Boolean {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val running = am?.runningAppProcesses ?: return launcherResumed
        return running.any {
            it.processName.startsWith(ctx.packageName) &&
                it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }
    }

    /** Every emulator/frontend package known to be installed, for the manual clean-up row. */
    fun installedHostPackages(ctx: Context): List<String> =
        Host.installed(ctx, fresh = true).flatMap { it.packages }.distinct()

    /** A manual "clear background" already did the work: don't reap the same session twice. */
    fun clearPending(ctx: Context) {
        prefs(ctx).edit().remove(K_PKGS).remove(K_AT).remove(K_KIND).apply()
    }

    /** The settings row "立即结束所有模拟器进程". */
    fun stopAllNow(ctx: Context) {
        val pkgs = installedHostPackages(ctx)
        if (pkgs.isEmpty()) return
        io.launch { stop(ctx, pkgs) }
    }

    /**
     * 有 root 时的"关闭后台"：直接 force-stop 所有已知宿主导航包，不碰无障碍、不动别人的 App。
     * @return true 表示真的结束了（root 拿到了且命令执行成功）。
     */
    suspend fun endAllHosts(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        val pkgs = installedHostPackages(ctx)
        if (pkgs.isEmpty()) return@withContext false
        stop(ctx, pkgs)
    }

    /**
     * 换游戏专用：先把上一局宿主真的结束，再等它的进程从 /proc 里消失。
     *
     * 花生一类模拟器同一时刻只肯跑一个游戏，旧进程还活着时再 `am start` 只会把旧的那一局
     * 顶回前台（或者干脆失败）。所以 force-stop 之后按 200ms 轮询 `pidof`，直到查不到为止。
     *
     * @return true = 确认已经结束（或本来就不在）；false = 超时仍在跑，调用方据此提示。
     */
    suspend fun stopAndWait(ctx: Context, pkgs: List<String>, timeoutMs: Long = 3000): Boolean =
        withContext(Dispatchers.IO) {
            val list = pkgs.filter { it.isNotBlank() }.distinct()
            if (list.isEmpty()) return@withContext true
            stop(ctx, list)
            if (!anyAlive(list)) return@withContext true
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                delay(200)
                if (!anyAlive(list)) return@withContext true
            }
            false
        }

    /** 任意一个候选包还有 pid 就算活；root 拿不到时按「还活着」处理，宁可多等也不谎报。 */
    private fun anyAlive(pkgs: List<String>): Boolean {
        val safe = pkgs.filter { PKG_RE.matches(it) }
        if (safe.isEmpty()) return false
        val out = suOut(safe.joinToString(" ; ") { "pidof $it" } + " ; true") ?: return true
        if (out.contains("Permission denied", true) || out.contains("not allowed", true)) return true
        return out.trim().split(Regex("\\s+")).any { it.toIntOrNull() != null }
    }

    private val PKG_RE = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")

    private fun stop(ctx: Context, pkgs: List<String>): Boolean {
        val safe = pkgs.filter { PKG_RE.matches(it) }
        if (safe.isEmpty()) return false
        trace( "stop: ${safe.joinToString()}")
        // 宿主要被结束了，「正在游玩」的记录随之作废（P4-1）：留着它就会在主页假显示。
        Store.clearRunning()
        Liveness.observed.value = false
        // `am force-stop` stops every process of the package, its services and its alarms. It
        // needs shell/root privileges; the launcher has a KernelSU grant on this device.
        val cmd = safe.joinToString(" ; ") { "am force-stop $it" }
        val ok = su(cmd)
        trace( "su result: $ok")
        if (ok) return true
        // No root grant: the platform API can at least reap background processes.
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        for (pkg in safe) {
            try {
                am.killBackgroundProcesses(pkg)
            } catch (e: Exception) {
            }
        }
        return false
    }

    /** One seam for diagnostics, so troubleshooting needs only a single edit. */
    private fun trace(msg: String) {
        Log.i(TAG, msg)
    }

    /** Diagnostics: run one command and return its merged output (bounded + timeout). */
    fun suDetail(command: String): String? {
        if (!RootEnhance.active()) return null
        val out = suOutRaw("$command 2>&1; echo __DH_RC__\$?", 8_000L) ?: return null
        return out.take(1200)
    }

    /** Shared with the manual "clear background" action so both use the same root path. */
    fun su(command: String): Boolean = suOut(command) != null

    /**
     * 业务侧统一入口：先过 [RootEnhance] 开关/授权门禁；关闭增强或未授权时返回 null，
     * 绝不启动 su。底层实现见 [suOutRaw]。
     */
    fun suOut(command: String, timeoutMillis: Long = 8_000L): String? =
        RootEnhance.suOut(command, timeoutMillis)

    /**
     * 真正执行 su 的底层实现，只给 [RootEnhance] 探测/授权使用；业务代码请走 [suOut]。
     *
     * Run one root command and return its stdout, or null when it failed / was denied / took too
     * long. Every step is bounded: a hung `su` must never leave the 数据管理 size row on
     * 「计算中…」 forever. Streams are drained on worker threads — reading them inline would
     * deadlock when one pipe fills while we wait on the other.
     */
    fun suOutRaw(command: String, timeoutMillis: Long = 8_000L): String? {
        // KernelSU exposes `su` on the app's PATH; some builds only resolve the absolute path.
        // 只有 exec 本身失败（找不到 su）才换下一个路径；命令已执行过就不再重放，
        // 避免有副作用的命令跑两遍、超时预算翻倍。
        for (bin in arrayOf("su", "/system/bin/su")) {
            val p = try {
                Runtime.getRuntime().exec(arrayOf(bin, "-c", command))
            } catch (e: Exception) {
                trace( "su[$bin] threw: ${e.message}")
                continue
            }
            try {
                val outF = pool.submit(java.util.concurrent.Callable { p.inputStream.bufferedReader().readText() })
                val errF = pool.submit(java.util.concurrent.Callable { p.errorStream.bufferedReader().readText() })
                val finished = p.waitFor(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
                if (!finished) {
                    trace( "su[$bin] timed out")
                    outF.cancel(true)
                    errF.cancel(true)
                    try { p.inputStream.close() } catch (_: Exception) {}
                    try { p.errorStream.close() } catch (_: Exception) {}
                    try { p.destroyForcibly() } catch (_: Exception) {}
                    return null
                }
                val code = p.exitValue()
                val out = try { outF.get(2, java.util.concurrent.TimeUnit.SECONDS) } catch (e: Exception) { "" }
                val err = try { errF.get(2, java.util.concurrent.TimeUnit.SECONDS) } catch (e: Exception) { "" }
                trace( "su[$bin] exit=$code out=${out.take(120)} err=${err.take(120)}")
                val denied = err.contains("Permission denied", true) ||
                    out.contains("Permission denied", true) ||
                    err.contains("not allowed", true)
                // A zero exit with real output wins even if stderr grumbled: du prints its
                // summary while complaining about the odd unreadable subdirectory, and that
                // summary is exactly what 数据管理 wants. An empty stdout is only trusted when
                // nothing in the output smells like a denial (pm clear answers with silence).
                if (code == 0 && out.isNotBlank()) return out.trim()
                if (code == 0 && !denied) return out
                return null
            } catch (e: Exception) {
                trace( "su[$bin] threw: ${e.message}")
                return null
            } finally {
                try { p.destroy() } catch (e: Exception) {}
            }
        }
        return null
    }
}
