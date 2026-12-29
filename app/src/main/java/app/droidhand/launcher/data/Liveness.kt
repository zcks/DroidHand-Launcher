package app.droidhand.launcher.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * P4-1：判断「正在游玩」的那个宿主 App 是不是还在后台跑着。
 *
 * Android 系统 API 拿不到别的进程的死活（`getRunningAppProcesses()` 自 5.1 起只返回自己，
 * `killBackgroundProcesses` 只杀不查），所以按下面的顺序试，**任何一步不确定都返回 null**，
 * 调用方按「不显示徽标」处理——宁可不显示，也绝不假显示。
 *
 * 1. 普通权限的 `ps -A`：有些 ROM 没开 hidepid，普通应用也能看到全表。只有能在表里看到
 *    `system_server`（说明看到的不是被过滤过的自己那一条）时，才敢用「没找到」下结论；
 * 2. `UsageStatsManager` 事件流：看清最后一次宿主进入前台的时刻。它只能证明「宿主曾经
 *    在前台」，不能证明进程还活着，所以只有在宿主之后本应用/桌面都还没回来过时才判活，
 *    其余情况一律 null。
 */
object Liveness {

    /** 事件流只往回看这么久；更早的会话本来也过期了。 */
    private const val WINDOW_MS = 6L * 3600 * 1000

    /**
     * 最近一次判定的结果，主页徽标只看它：true 才画，false / null 都不画。
     * 记录本身还在 prefs 里（见 [Store.runningOrNull]），下次回到前端会再判一次。
     */
    val observed = MutableStateFlow<Boolean?>(null)

    /** onResume 连来时只跑一遍；已有查询在跑时记下 pending，结束后自动补跑一次。 */
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    private val pending = java.util.concurrent.atomic.AtomicBoolean(false)

    /** 刚把游戏交出去：先在内存里按「活着」显示，回到前端时 [refresh] 会再复核。 */
    fun launched() {
        observed.value = true
    }

    private fun sameRecord(run: Running): Boolean {
        val cur = Store.runningOrNull() ?: return false
        return cur.key == run.key && cur.at == run.at
    }

    /**
     * 回到前端（onResume）/ 启动时调用：复核那条运行记录。
     * 判死就清掉记录；判不了（null）只保留记录、不显示徽标。
     */
    suspend fun refresh(ctx: Context) {
        // onResume 可能连着来几次（切页面、锁屏）；不叠加重复查询，但排队补跑最后一次。
        while (true) {
            if (!busy.compareAndSet(false, true)) {
                pending.set(true)
                return
            }
            try {
                pending.set(false)
                refreshOnce(ctx)
            } finally {
                busy.set(false)
            }
            if (!pending.getAndSet(false)) return
        }
    }

    private suspend fun refreshOnce(ctx: Context) {
        val run = Store.runningOrNull()
        if (run == null) {
            // 查询期间刚启动新游戏（markRunning 已写新记录）时不要覆盖 launched() 的结果。
            if (Store.runningOrNull() == null) observed.value = null
            return
        }
        var ok: Boolean? = null
        // su/PServer 偶发超时或忙时不要立刻把徽标撤掉：短退避重试几次。
        for (attempt in 0 until 3) {
            ok = alive(ctx, run.pkgs)
            if (ok != null) break
            if (attempt < 2) {
                delay(350L * (attempt + 1))
                if (!sameRecord(run)) return
            }
        }
        // 异步查询期间运行记录可能已被新启动替换/清理：旧结果作废，不能清掉新记录。
        if (!sameRecord(run)) return
        if (ok == false) {
            Store.clearRunning()
            observed.value = false
        } else {
            observed.value = ok
        }
    }

    /**
     * 宿主包列表里只要有一个进程还在就算活。
     *
     * @return true = 确认还活着；false = 确认已死；null = 问不到（系统隐藏进程且没有使用情况访问
     *         权限、命令超时、查询抛错）——调用方不显示。
     */
    suspend fun alive(ctx: Context, pkgs: List<String>): Boolean? = withContext(Dispatchers.IO) {
        val list = pkgs.distinct().filter { it.isNotBlank() && it != ctx.packageName }
        if (list.isEmpty()) return@withContext false
        rootAlive(list)?.let { return@withContext it }
        psAlive(list)?.let { return@withContext it }
        usageAlive(ctx, list)
    }

    /**
     * root 通道（本机是 root 分支，KernelSU 已授权）：`pidof pkg` 有输出 = 进程在跑，无输出 = 已退出。
     * 优先于 ps -A（RP6 的 /proc 是 hidepid=invisible，普通 App 看不到别的进程）和 UsageStats
     * （需要「使用情况访问」权限，RP6 默认未授权）。root 不可用/被拒时返回 null，继续走后面的通道。
     */
    private fun rootAlive(pkgs: List<String>): Boolean? {
        if (QuickSys.hasRootCached() == false) return null
        val safe = pkgs.filter { it.matches(Regex("[A-Za-z0-9_.]+")) }
        if (safe.isEmpty()) return false
        // Peanuts 等宿主的游戏进程是 `<pkg>:game`，pidof <pkg> 匹配不到它；
        // Peanuts 主进程可能只是被系统拉起的壳，判活只看 :game，避免游戏已死却假显示徽标。
        // 其他宿主两个名字都查，任一有 pid 就算活着。
        // 末尾 echo 保证退出码为 0（pidof 未命中会返回 1，被 suOut 当成失败返回 null）。
        val cmd = safe.joinToString("; ") {
            if (it == FrameGenManager.PEANUTS_PKG) "pidof $it:game"
            else "pidof $it; pidof $it:game"
        } + "; echo __END__"
        val out = SessionGuard.suOut(cmd, 3_000L) ?: return null
        if (!out.contains("__END__")) return null
        return out.lineSequence().any { line ->
            val t = line.trim()
            t.isNotEmpty() && t != "__END__" && t.all { it.isDigit() || it == ' ' }
        }
    }

    /**
     * 无 root 的进程表探针。Android 7 起 `/proc` 默认按 uid 隐藏（hidepid），这时 `ps -A`
     * 只剩自己几行，不能拿来判死；能看见 `system_server` 才说明这张表是全的。
     */
    private fun psAlive(pkgs: List<String>): Boolean? {
        val table = try {
            // 先起后台线程抽干 stdout+stderr，再 waitFor，避免 ps 输出较大时把管道写满卡死。
            val p = ProcessBuilder("ps", "-A").redirectErrorStream(true).start()
            val out = StringBuilder()
            val reader = Thread {
                runCatching {
                    p.inputStream.bufferedReader().use { r -> out.append(r.readText()) }
                }
            }.apply {
                isDaemon = true
                start()
            }
            if (!p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) {
                try { p.destroyForcibly() } catch (e: Exception) {}
                try { reader.join(500) } catch (e: Exception) {}
                return null
            }
            try { reader.join(1000) } catch (e: Exception) {}
            out.toString()
        } catch (e: Exception) {
            return null
        }
        if (!table.contains("system_server")) return null
        return pkgs.any { pkg ->
            table.lineSequence().any { line ->
                line.split(Regex("\\s+")).any { token -> token == pkg || token.startsWith("$pkg:") }
            }
        }
    }

    /**
     * UsageStats 兜底：在最近 6 小时的事件流里找宿主最后一次「进入前台」，再看它之后
     * 本应用和桌面有没有进来过。都没有 → 宿主还在后面挂着；有 → 分不清是「宿主被系统
     * 杀掉」还是「宿主还在后台但用户回过桌面」，只能返回 null。
     */
    private fun usageAlive(ctx: Context, pkgs: List<String>): Boolean? {
        if (!usageGranted(ctx)) return null
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val now = System.currentTimeMillis()
        val events = try {
            usm.queryEvents(now - WINDOW_MS, now)
        } catch (e: Exception) {
            null
        } ?: return null

        val homed = homePackages(ctx) + ctx.packageName
        var lastHost = 0L
        var lastFront = 0L
        val ev = UsageEvents.Event()
        try {
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                if (ev.eventType != UsageEvents.Event.ACTIVITY_RESUMED &&
                    ev.eventType != UsageEvents.Event.MOVE_TO_FOREGROUND
                ) continue
                val pkg = ev.packageName ?: continue
                if (pkg in pkgs) {
                    if (ev.timeStamp > lastHost) lastHost = ev.timeStamp
                } else if (pkg in homed) {
                    if (ev.timeStamp > lastFront) lastFront = ev.timeStamp
                }
            }
        } catch (e: Exception) {
            return null
        }
        if (lastHost <= 0L) return null
        return if (lastHost > lastFront) true else null
    }

    /** PACKAGE_USAGE_STATS 是 appops 权限：清单声明只是前提，还得这一项真被打开。 */
    private fun usageGranted(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = try {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } catch (e: Exception) {
            return false
        }
        if (mode == AppOpsManager.MODE_DEFAULT) {
            return ctx.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) ==
                PackageManager.PERMISSION_GRANTED
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** 桌面包名：这台机器上响应 HOME 的应用（可能是系统桌面，也可能是别的启动器）。 */
    private fun homePackages(ctx: Context): Set<String> = try {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        ctx.packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.toSet()
    } catch (e: Exception) {
        emptySet()
    }
}
