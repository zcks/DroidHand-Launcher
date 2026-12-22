package app.droidhand.launcher

import android.app.Service
import android.content.Intent
import android.os.IBinder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 静默更新「拉起」助手：跑在独立进程 `:upd`。
 *
 * 为什么需要它：覆盖安装后主进程必须退出，新进程才会加载新代码。但系统会在主进程
 * 死亡后把它所在的 cgroup（/uid_<uid>/pid_<主进程>）整组杀掉，同 cgroup 里起的
 * root helper 活不到 `am start`（实测 setsid 也逃不掉）。`:upd` 是独立进程、独立
 * cgroup，主进程退出后仍在，由它用 root `am start` 把新版本主界面拉回来。
 */
class UpdateHelperService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val mainPid = intent?.getIntExtra(EXTRA_MAIN_PID, -1) ?: -1
        if (mainPid <= 0) {
            stopSelf()
            return START_NOT_STICKY
        }
        // 通知主进程本助手进程已起来：主进程看到 marker 才会退出自己。
        try {
            File(applicationContext.cacheDir, "upd_helper_ready")
                .writeText(System.currentTimeMillis().toString())
        } catch (_: Exception) {
        }
        Thread {
            try {
                // 等主进程真正退出（/proc/<pid> 消失），最多 30 秒。
                var i = 0
                while (i < 150 && File("/proc/$mainPid").exists()) {
                    Thread.sleep(200)
                    i++
                }
                if (File("/proc/$mainPid").exists()) return@Thread // 主进程没退（异常），不动
                // root 的 am start 不受后台启动 Activity 限制；helper 挂在 :upd 的 cgroup 里，能活到执行完。
                val cmd = "am start -n ${packageName}/${MainActivity::class.java.name}"
                for (bin in arrayOf("su", "/system/bin/su")) {
                    val p = try {
                        Runtime.getRuntime().exec(arrayOf(bin, "-c", cmd))
                    } catch (_: Exception) {
                        continue
                    }
                    p.waitFor(8, TimeUnit.SECONDS)
                    return@Thread
                }
            } catch (e: Exception) {
            } finally {
                stopSelf()
            }
        }.start()
        return START_NOT_STICKY
    }

    companion object {
        const val EXTRA_MAIN_PID = "mainPid"
    }
}
