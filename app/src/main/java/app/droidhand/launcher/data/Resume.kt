package app.droidhand.launcher.data

import android.app.ActivityManager
import android.content.Context

/**
 * P4-2：把后台正在跑的那一局拿回前台，而不是重新启动它。
 *
 * 为什么不是「再发一次启动 intent」：宿主收到带游戏路径的 intent 就会（重新）载入那个游戏，
 * 这正是 P4-1 之前「点卡片 = 重启」的来源。真正合理的做法只有「把它的任务栈提到最前」，
 * 不投递任何新 intent：
 *
 *  1. root 读 `dumpsys activity activities` 找到宿主的 taskId，再用
 *     [ActivityManager.moveTaskToFront] 把整个任务前置（需要 REORDER_TASKS，普通权限）。
 *  2. 第 1 步被系统挡下时，退回 root `am start --activity-reorder-to-front`：只把任务提上来、
 *     不带 data/extras，宿主收到的 onNewIntent 是空 intent，多数实现会直接忽略。
 *  3. 都不行返回 false，调用方照旧走正常启动（等于重启，与旧行为一致）。
 *
 * 任务不存在（进程已被杀 / 任务已被清）时第 1 步就找不到 id，直接返回 false——不会假「切回」。
 */
object Resume {

    fun bringToFront(ctx: Context, host: Host): Boolean {
        for (pkg in host.packages) {
            val id = taskIdOf(pkg) ?: continue
            val moved = moveTask(ctx, id)
            if (moved) {
                if (waitOnTop(pkg)) {
                    KeyLog.write("resume ok $pkg task=$id")
                    return true
                }
                // moveTask 已成功（没抛异常）但栈顶确认慢：不要补 am start（那会重启游戏），
                // 只有 moveTask 被系统挡下时才走 am start 兜底。
                KeyLog.write("resume slow $pkg task=$id (moveTask ok, onTop unconfirmed)")
                return true
            }
            if (SessionGuard.su("am start --activity-reorder-to-front -n $pkg/${host.activity}")) {
                KeyLog.write("resume ok(am) $pkg task=$id")
                return true
            }
        }
        KeyLog.write("resume miss ${host.packages.firstOrNull()} 没有可前置的任务")
        return false
    }

    /** 把指定包名里最近的任务提到前台（不投递新 intent）；Moonlight 长按 HOME 后回弹用。 */
    fun bringPackageToFront(ctx: Context, packages: List<String>): Boolean {
        for (pkg in packages) {
            val id = taskIdOf(pkg) ?: continue
            if (moveTask(ctx, id) && waitOnTop(pkg)) {
                KeyLog.write("resume ok $pkg task=$id")
                return true
            }
        }
        KeyLog.write("resume miss ${packages.firstOrNull()} 没有可前置的任务")
        return false
    }

    /** The id of the most recent task owned by [pkg], read through root. */
    private fun taskIdOf(pkg: String): Int? {
        val out = SessionGuard.suOut("dumpsys activity activities 2>/dev/null | grep -E 'Task\\{'")
            ?: return null
        // `* Task{8f3c2f5 #123 type=standard A=10xxx:com.pkg U=0 ...}`; older builds drop the uid
        // and print `A=com.pkg`, so the uid part is optional.
        val re = Regex("""#(\d+)\b.*?\bA=(?:[^:\s]+:)?([^\s}]+)""")
        for (line in out.lineSequence()) {
            val m = re.find(line) ?: continue
            if (m.groupValues[2].trim() == pkg) return m.groupValues[1].toIntOrNull()
        }
        return null
    }

    /**
     * 前置是异步的，而且失败时不抛异常，所以确认栈顶真的换成了它才算成功——
     * 否则一次「已经成功但还没生效」会被当成失败，接着发 `am start`，反而把游戏重启掉。
     */
    private fun waitOnTop(pkg: String): Boolean {
        repeat(3) {
            if (isOnTop(pkg)) return true
            try { Thread.sleep(200) } catch (e: InterruptedException) {}
        }
        return false
    }

    private fun isOnTop(pkg: String): Boolean {
        val out = SessionGuard.suOut(
            "dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity|mResumedActivity'"
        ) ?: return false
        return out.contains("$pkg/")
    }

    private fun moveTask(ctx: Context, id: Int): Boolean = try {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        am.moveTaskToFront(id, ActivityManager.MOVE_TASK_NO_USER_ACTION)
        // 前置是异步生效的，给它一拍再去看栈顶，免得把成功误判成失败。
        try { Thread.sleep(200) } catch (e: InterruptedException) {}
        true
    } catch (e: Throwable) {
        // No REORDER_TASKS grant, task owned by another profile, or the ROM restricts it.
        KeyLog.write("resume moveTask(#$id) 被挡：${e.javaClass.simpleName} ${e.message}")
        false
    }
}
