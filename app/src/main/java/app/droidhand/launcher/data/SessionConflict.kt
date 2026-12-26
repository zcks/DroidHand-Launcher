package app.droidhand.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.SystemClock
import app.droidhand.launcher.MainActivity
import app.droidhand.launcher.SessionConflictActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 单局冲突检测：DroidHand 启动了一个游戏后，用户又从系统/通知/其他入口打开了另一款
 * 宿主/模拟器或游戏 App。Android 不允许普通应用直接拦住别的 App 启动，这里在无障碍服务
 * 收到前台窗口变化时立刻弹系统悬浮确认框，让用户选择「结束当前游戏并继续」或「返回原游戏」，
 * 避免两个宿主同时运行，也避免「正在游玩」徽标被悄悄顶掉。
 */
object SessionConflict {

    data class Conflict(
        val oldKey: String,
        val oldPkgs: List<String>,
        val oldName: String,
        val newPkg: String,
        val newName: String,
    )

    /** 悬浮确认框当前是否显示（避免重复弹）。 */
    @Volatile
    var prompting: Boolean = false
        private set

    @Volatile
    private var conflict: Conflict? = null

    /** 本启动器刚刚主动拉起的包：短暂忽略这些包的前台事件，避免自己触发的误报。 */
    @Volatile
    private var ownPkgs: List<String> = emptyList()
    @Volatile
    private var ownUntil: Long = 0L

    @Volatile
    private var lastPromptAt: Long = 0L

    fun noteOwnLaunch(pkgs: List<String>, holdMs: Long = 6_000L) {
        ownPkgs = pkgs.distinct().filter { it.isNotBlank() }
        ownUntil = SystemClock.elapsedRealtime() + holdMs
    }

    fun isHostPackage(pkg: String): Boolean =
        Host.ALL.any { pkg in it.packages } || SteamList.isHostPackage(pkg) || MoonlightList.isHostPackage(pkg)

    private fun isGameLikePackage(ctx: Context, pkg: String): Boolean {
        if (isHostPackage(pkg)) return true
        return try {
            val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
            (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0 ||
                (Build.VERSION.SDK_INT >= 26 && ai.category == ApplicationInfo.CATEGORY_GAME)
        } catch (_: Exception) {
            false
        }
    }

    private fun appLabel(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        val ai = pm.getApplicationInfo(pkg, 0)
        pm.getApplicationLabel(ai).toString().ifBlank { pkg }
    } catch (_: Exception) {
        pkg
    }

    /** 无障碍服务收到前台窗口变化时调用（主线程）。 */
    fun onForeground(ctx: Context, pkg: String?, cls: String?) {
        if (pkg.isNullOrBlank() || pkg == ctx.packageName) return
        if (prompting) return
        val now = SystemClock.elapsedRealtime()
        if (now < ownUntil && pkg in ownPkgs) return
        if (now - lastPromptAt < 1_500L) return
        if (!isGameLikePackage(ctx, pkg)) return
        Store.ensureInit(ctx)
        val run = Store.runningOrNull() ?: return
        if (pkg in run.pkgs) return
        val oldName = run.label.ifBlank { "当前游戏" }
        val newName = appLabel(ctx, pkg)
        val c = Conflict(run.key, run.pkgs, oldName, pkg, newName)
        conflict = c
        if (SessionConflictActivity.show(ctx, c)) {
            prompting = true
            lastPromptAt = now
            KeyLog.write("session conflict prompt: old=${run.key}(${run.pkgs}) new=$pkg($newName)")
        } else {
            conflict = null
        }
    }

    fun current(): Conflict? = conflict

    fun onPromptClosed() {
        prompting = false
        conflict = null
    }

    /** 用户选择「结束并继续」：结束当前游戏（清运行记录），新打开的界面留在前台。 */
    suspend fun confirmSwitch(ctx: Context, oldPkgs: List<String>) {
        val list = oldPkgs.filter { it.isNotBlank() }
        if (list.isNotEmpty()) SessionGuard.stopAndWait(ctx, list, clearRunning = true)
        Liveness.observed.value = false
        KeyLog.write("session conflict: switch, stopped=$list")
    }

    /** 用户选择「返回原游戏」：结束刚打开的宿主/游戏（不动运行记录），把原宿主任务提回前台。 */
    suspend fun returnToOld(ctx: Context, oldPkgs: List<String>, newPkg: String) {
        if (newPkg.isNotBlank()) {
            withContext(Dispatchers.IO) {
                SessionGuard.stopAndWait(ctx, listOf(newPkg), clearRunning = false)
            }
        }
        val back = withContext(Dispatchers.IO) { Resume.bringPackageToFront(ctx, oldPkgs) }
        if (back) {
            Liveness.observed.value = true
            KeyLog.write("session conflict: return ok $oldPkgs, stopped=$newPkg")
        } else {
            Store.clearRunning()
            Liveness.observed.value = false
            KeyLog.write("session conflict: return miss $oldPkgs, home")
            try {
                ctx.startActivity(
                    Intent(ctx, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            } catch (_: Throwable) {
            }
        }
    }
}
