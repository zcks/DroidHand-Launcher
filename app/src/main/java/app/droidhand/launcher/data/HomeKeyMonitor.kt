package app.droidhand.launcher.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.RandomAccessFile

/**
 * 短按 HOME 关闭快速设置面板的「旁路」实现（getevent）。
 *
 * 为什么不用 KeyEvent：HOME 是系统键，按下后系统直接回主页，事件通常到不了 Activity。
 * 仅在用户主动触发过 root 功能、已有授权缓存时才起 `su -c "getevent -t"` 子进程读取输入事件；
 * 松手时量按住时长——<500ms 判为短按，回调前端关闭面板。
 *
 * 现在长按 HOME 不再呼出快速设置（已改为右背键 M2）；这里只负责 HOME 松手时关闭快速设置 / 回前端主页。
 *
 * 1.0.233 修复：`getevent -t` 的输出每行带时间戳前缀（`[  1234.567890] /dev/input/...`），
 * 1.0.231 的正则锚定了行首 `/dev/input`，所以一条都匹配不上（诊断页「已解析按键事件 0 次」）。
 * 现在改成不锚行首的搜索式匹配。
 */
object HomeKeyMonitor {
    /** 视为 HOME 的 EV_KEY 键码：KEY_HOME / KEY_HOMEPAGE(0xAC) / BTN_MODE(0x13C，掌机常把 Mode 映射成 HOME)。 */
    private val HOME_CODES = setOf(0x0066, 0x00AC, 0x013C)

    private val main = Handler(Looper.getMainLooper())

    /** 不锚行首：兼容 getevent 加不加 -t（带时间戳前缀）两种输出。 */
    private val eventRe = Regex("""/dev/input/\S*:\s+([0-9a-f]{4})\s+([0-9a-f]{4})\s+([0-9a-f]{8})""")

    private val lock = Any()
    @Volatile private var running = false
    /** 每次 start/stop 自增；旧监听线程发现自己代号过期就退出，避免 stop 后立刻 start 出现双线程。 */
    private var generation = 0
    private var worker: Thread? = null
    @Volatile private var proc: Process? = null
    @Volatile private var bgPid: Int = 0
    @Volatile private var appCtx: Context? = null
    @Volatile private var onShort: (() -> Unit)? = null

    @Volatile var started = false
        private set

    /**
     * 幂等：已在运行只更新回调；线程意外死掉或已 stop 时重新拉起。
     * 1.0.283：MainActivity 在 onResume 也会调它，任何回到前台都能把失联的监听救回来。
     */
    fun start(ctx: Context, onShortPress: () -> Unit) {
        onShort = onShortPress
        appCtx = ctx.applicationContext
        // 关闭 Root 增强或已确认未授权时不要起监听线程（避免无意义地反复等待 su）。
        if (!RootEnhance.enabled || QuickSys.hasRootCached() == false) {
            stop()
            return
        }
        synchronized(lock) {
            if (running && worker?.isAlive == true) return
            running = true
            val gen = ++generation
            val t = Thread({ loop(gen) }, "droidhand-home-key")
            t.isDaemon = true
            worker = t
            t.start()
        }
    }

    fun stop() {
        synchronized(lock) {
            running = false
            generation++
            worker = null
            runCatching { proc?.destroy() }
            proc = null
            val pid = bgPid
            bgPid = 0
            if (pid > 0) {
                Thread({ RootEnhance.killBackground(pid) }, "droidhand-home-kill").apply { isDaemon = true }.start()
            }
        }
    }

    private fun loop(gen: Int) {
        var backoff = 1500L
        while (running && gen == generation) {
            if (RootEnhance.backendNow() == PrivilegeKind.PSERVER) {
                loopPserver(gen)
                return
            }
            if (RootEnhance.enabled && RootEnhance.cached() == null) {
                try { Thread.sleep(200) } catch (_: InterruptedException) { break }
                continue
            }
            // 只复用此前用户主动触发 root 功能时得到的缓存，不在启动时主动请求授权。
            if (RootEnhance.activeCached()) {
                var p: Process? = null
                try {
                    val np = RootEnhance.spawn("getevent -t") ?: throw IllegalStateException("spawn failed")
                    p = np
                    synchronized(lock) {
                        if (!running || gen != generation) {
                            runCatching { np.destroy() }
                            return
                        }
                        proc = np
                    }
                    started = true
                    // 启动成功后退避清零：进程被系统误杀时下一次重试仍然很快。
                    backoff = 1500L
                    KeyLog.write("home monitor: getevent started")
                    BufferedReader(InputStreamReader(np.inputStream)).use { r ->
                        while (running && gen == generation) {
                            val line = r.readLine() ?: break
                            parse(line)
                        }
                    }
                    if (running && gen == generation) KeyLog.write("home monitor: getevent exited")
                } catch (e: Exception) {
                    // 主动 stop 时 destroy 进程会让 readLine 抛 read interrupted，不当作错误刷日志。
                    if (running && gen == generation) KeyLog.write("home monitor: error ${e.message}")
                } finally {
                    runCatching { p?.destroy() }
                    synchronized(lock) { if (proc === p) proc = null }
                }
            }
            if (running && gen == generation) {
                runCatching { Thread.sleep(backoff) }
                backoff = (backoff * 2).coerceAtMost(15_000L)
            }
        }
    }

    /** PServer 后端：后台跑 getevent 写 app 文件，这里 tail 追加内容；不占长驻 shell 流。 */
    private fun loopPserver(gen: Int) {
        val ctx = appCtx ?: return
        val dir = ctx.filesDir.also { runCatching { it.mkdirs() } }
        val scriptFile = File(dir, "home_${gen}.sh")
        val outFile = File(dir, "home_${gen}.out")
        var backoff = 1500L
        while (running && gen == generation) {
            if (RootEnhance.activeCached()) {
                var pid = 0
                try {
                    pid = RootEnhance.launchBackground("exec getevent -t", scriptFile, outFile, 5_000L) ?: 0
                    if (pid <= 0) throw IllegalStateException("pserver background failed")
                    bgPid = pid
                    started = true
                    backoff = 1500L
                    KeyLog.write("home monitor: getevent started (pserver)")
                    RandomAccessFile(outFile, "r").use { raf ->
                        var pos = 0L
                        var partial = ""
                        while (running && gen == generation) {
                            val len = raf.length()
                            if (len > pos) {
                                raf.seek(pos)
                                val n = (len - pos).coerceAtMost(64 * 1024L).toInt()
                                val buf = ByteArray(n)
                                raf.readFully(buf)
                                pos += n
                                partial += String(buf, Charsets.UTF_8)
                                while (true) {
                                    val nl = partial.indexOf('\n')
                                    if (nl < 0) break
                                    val line = partial.substring(0, nl)
                                    partial = partial.substring(nl + 1)
                                    parse(line)
                                }
                            } else if (len < pos) {
                                pos = 0L
                                partial = ""
                            }
                            try { Thread.sleep(120) } catch (_: InterruptedException) { break }
                        }
                    }
                    if (running && gen == generation) KeyLog.write("home monitor: getevent exited")
                } catch (e: Exception) {
                    if (running && gen == generation) KeyLog.write("home monitor: error ${e.message}")
                } finally {
                    if (pid > 0) {
                        RootEnhance.killBackground(pid)
                        if (bgPid == pid) bgPid = 0
                    }
                    runCatching { scriptFile.delete() }
                    runCatching { outFile.delete() }
                }
            }
            if (running && gen == generation) {
                runCatching { Thread.sleep(backoff) }
                backoff = (backoff * 2).coerceAtMost(15_000L)
            }
        }
    }

    private fun parse(line: String) {
        val m = eventRe.find(line) ?: return
        if (m.groupValues[1] != "0001") return            // 只看 EV_KEY
        val code = m.groupValues[2].toInt(16)
        val value = m.groupValues[3].toInt(16)
        if (code !in HOME_CODES) return
        // SteamGuide 注入的 BTN_MODE 不是用户按 HOME，不要让长按逻辑再触发一次。
        if (code == 0x013c && SystemClock.uptimeMillis() < SteamGuide.injectingUntil) return

        // 长按 HOME 不再呼出快速设置；只有 <500ms 的短按松手才关闭快速设置 / 回前端主页。
        if (value == 1) {
            downCode = code
            downAt = SystemClock.uptimeMillis()
            KeyLog.write("home monitor: DOWN 0x%04x".format(code))
        } else if (value == 0) {
            val dt = SystemClock.uptimeMillis() - downAt
            val same = downCode == code
            downCode = -1
            downAt = 0L
            if (same && dt in 0..500) {
                KeyLog.write("home monitor: HOME short(${dt}ms) -> home/close quick")
                main.post { onShort?.invoke() }
            } else {
                KeyLog.write("home monitor: HOME release ignored (${dt}ms)")
            }
        }
    }

    private var downCode = -1
    private var downAt = 0L
}
