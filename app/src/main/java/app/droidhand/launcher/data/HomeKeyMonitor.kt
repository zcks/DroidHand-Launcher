package app.droidhand.launcher.data

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 短按 HOME 关闭快速设置面板的「旁路」实现（getevent）。
 *
 * 为什么不用 KeyEvent：HOME 是系统键，按下后系统直接回主页，事件通常到不了 Activity。
 * 仅在用户主动触发过 root 功能、已有授权缓存时才起 `su -c "getevent -t"` 子进程读取输入事件；
 * 松手时量按住时长——<500ms 判为短按，回调前端关闭面板。
 *
 * 1.0.282 起快速设置只保留「长按 HOME」这一个入口（0 键与长按空白处已移除）。
 *
 * 1.0.233 修复：`getevent -t` 的输出每行带时间戳前缀（`[  1234.567890] /dev/input/...`），
 * 1.0.231 的正则锚定了行首 `/dev/input`，所以一条都匹配不上（诊断页「已解析按键事件 0 次」）。
 * 现在改成不锚行首的搜索式匹配。
 *
 * 诊断页「按键监听诊断」会显示读到的原始行数、按键事件数、最近几个按键码。
 */
object HomeKeyMonitor {
    private const val HOLD_MS = 500L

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
    @Volatile private var onShort: (() -> Unit)? = null
    @Volatile private var onLong: (() -> Unit)? = null
    @Volatile private var downAt = 0L
    @Volatile private var longFired = false

    /** 按住满 HOLD_MS 时在主线程触发（不用等松手）。只在前端前台时触发（1.0.286）。 */
    private val longRunnable = Runnable {
        val d = downAt
        if (d > 0L && !longFired) {
            if (!UiIdle.foreground) {
                // 其他 App/游戏在前台：不呼出快速设置，也不记 lastHomeLongAt，
                // 松手后系统 HOME intent 正常回前端（不会顺手弹出快速设置）。
                KeyLog.write("home monitor: HOME held ${SystemClock.elapsedRealtime() - d}ms ignored (background)")
                return@Runnable
            }
            longFired = true
            KeyRouter.lastHomeLongAt = SystemClock.uptimeMillis()
            KeyLog.write("home monitor: HOME held ${SystemClock.elapsedRealtime() - d}ms -> open quick")
            onLong?.invoke()
        }
    }

    @Volatile var started = false
        private set

    /** 读到的原始行数（诊断用：>0 说明监听进程活着且有输出）。 */
    @Volatile var rawLines = 0
        private set

    /** 解析成功的 EV_KEY 事件数。 */
    @Volatile var keyCount = 0
        private set

    /** 最近一次原始输出（截断，诊断页展示用）。 */
    @Volatile var lastRaw = "—"
        private set

    /** 最近看到的按键码 → 次数（按出现顺序保留最近 8 个，诊断用）。 */
    private val recent = LinkedHashMap<Int, Int>()

    /**
     * 幂等：已在运行只更新回调；线程意外死掉或已 stop 时重新拉起。
     * 1.0.283：MainActivity 在 onResume 也会调它，任何回到前台都能把失联的监听救回来。
     */
    fun start(onLongPress: () -> Unit, onShortPress: () -> Unit) {
        onLong = onLongPress
        onShort = onShortPress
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
        }
    }

    fun diagnose(): String = buildString {
        appendLine("HOME 长按/短按的旁路监听（getevent）")
        appendLine()
        appendLine("状态：${if (running) "运行中" else if (started) "已停止/重启中" else "未启动"}")
        appendLine("原始输出行：$rawLines")
        appendLine("按键事件：$keyCount")
        appendLine("最近按键码：" + synchronized(recent) {
            if (recent.isEmpty()) "—"
            else recent.entries.toList().takeLast(8).joinToString("  ") { "0x%04x×%d".format(it.key, it.value) }
        })
        appendLine("最近原始行：$lastRaw")
        appendLine()
        appendLine()
        append("短按 HOME/HOMEPAGE/MODE（<${HOLD_MS}ms）= 回前端主页/关闭快速设置；按住满 ${HOLD_MS}ms 立即呼出快速设置（不等松手）。")
        append("如果「原始输出行」一直 0：系统没有提供输入事件，这条路不行；")
        append("如果有行但没有 0x0066/0x00ac/0x013c：说明你的「回前端」键码是别的（看上表），告诉我数字我改。")
    }

    private fun loop(gen: Int) {
        var backoff = 1500L
        while (running && gen == generation) {
            // 只复用此前用户主动触发 root 功能时得到的缓存，不在启动时主动请求授权。
            if (QuickSys.hasRootCached() == true) {
                var p: Process? = null
                try {
                    val np = ProcessBuilder("su", "-c", "getevent -t").redirectErrorStream(true).start()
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

    private fun parse(line: String) {
        rawLines++
        if (line.length < 160) lastRaw = line.trim() else lastRaw = line.trim().take(160) + "…"
        val m = eventRe.find(line) ?: return
        if (m.groupValues[1] != "0001") return            // 只看 EV_KEY
        val code = m.groupValues[2].toInt(16)
        val value = m.groupValues[3].toInt(16)
        keyCount++
        synchronized(recent) {
            recent[code] = (recent[code] ?: 0) + 1
            while (recent.size > 8) recent.remove(recent.keys.first())
        }
        if (code !in HOME_CODES) return

        val now = SystemClock.elapsedRealtime()
        if (value == 1) {
            if (downAt == 0L) {
                downAt = now
                longFired = false
                main.removeCallbacks(longRunnable)
                main.postDelayed(longRunnable, HOLD_MS)
                KeyLog.write("home monitor: DOWN 0x%04x".format(code))
            }
        } else if (value == 0 && downAt > 0L) {
            main.removeCallbacks(longRunnable)
            val held = now - downAt
            if (longFired) {
                // 松手时系统会补发 HOME intent：刷新时间戳，让 onNewIntent 跳过 reset，快速设置保持打开。
                KeyRouter.lastHomeLongAt = SystemClock.uptimeMillis()
                KeyLog.write("home monitor: HOME released after long ${held}ms")
            } else if (held >= HOLD_MS) {
                // 前台判断在 longRunnable 里已经按后台忽略；这里不再当短按去调 onShort。
                KeyLog.write("home monitor: HOME released after ignored long ${held}ms")
            } else {
                KeyLog.write("home monitor: HOME tapped ${held}ms -> home/close quick")
                main.post { onShort?.invoke() }
            }
            downAt = 0L
            longFired = false
        }
    }
}
