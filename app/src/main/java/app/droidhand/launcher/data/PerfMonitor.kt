package app.droidhand.launcher.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/** HUD 一帧的数据，已经是格式化好的字符串（"--" 表示暂未读到/不可用）。 */
data class PerfSnapshot(
    val fps: String = "--",
    /** CPU 占用率百分比。 */
    val cpu: String = "--",
    /** CPU 温度（thermal cpuss-0）。 */
    val temp: String = "--",
    /** GPU 占用率百分比。 */
    val gpu: String = "--",
    /** GPU 温度（kgsl-3d0/temp）。 */
    val gpuTemp: String = "--",
    val mem: String = "--",
    /** 风速百分比（duty/period；state=0 → 0%；duty 不可读时回退 RPM）。 */
    val fan: String = "--",
    /** 功耗（带符号）：充电 +输入功率（如 +5.2W）；离电 -电池输出功率（如 -3.6W）；读不到 0.0W。 */
    val power: String = "--",
    /** 电池电量百分比。 */
    val battery: String = "--",
    /** 时间栏位的动态标签：剩余 / 需充 / 时间。 */
    val remainLabel: String = "时间",
    /** 时间栏位的值：离电 2h17m；充电 1h05m；量不出来 --。 */
    val remain: String = "--",
    /** 当前前台是否是 Moonlight 串流页（com.limelight.Game）。 */
    val streaming: Boolean = false,
    /** 串流码率（Moonlight UID 接收速率），如 "42.5 Mbps"。 */
    val bitrate: String = "--",
    /** 到串流主机的探测 RTT，如 "12ms"。 */
    val latency: String = "--",
)

/**
 * 性能监控采样器：常驻一个 root shell 循环，每秒输出一行原始数据，
 * 这里解析并做差值计算（CPU%、FPS）与电池时间估算。
 *
 * 数据来源：
 * - FPS：`service call SurfaceFlinger 1013` 帧计数器差值（需要 root）
 * - CPU%：/proc/stat 差值
 * - GPU%：/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage
 * - CPU温度：thermal zone type=cpuss-0（RP6 是 thermal_zone31）/ 1000
 * - GPU温度：/sys/class/kgsl/kgsl-3d0/temp / 1000
 * - 内存%：(MemTotal - MemAvailable) / MemTotal
 * - 风速：/sys/class/gpio5_pwm2/state + duty + period → 百分比；duty 不可读才回退 speed(RPM)
 * - 功耗：带符号。充电 +充电器输入功率（usb/wireless current × voltage，平滑后显示）；离电 -电池输出功率（battery current × voltage）
 * - 电池 / 时间：power_supply/battery/capacity、status、current_now、charge_counter、charge_full，
 *   内核 time_to_empty_avg / time_to_full_* 仅作兜底；插电状态来自 ACTION_BATTERY_CHANGED 的 plugged。
 *
 * 时间栏位规则：
 * - 插着电（充电中）→ 标签「需充」；离电 → 标签「剩余」；量不出来时值为 "--"。
 * - 插电但已停充（Full / Not charging，如充到上限）→ 「时间 --」。
 * - 数值优先用 charge_counter ÷ 约 20s 平滑电流（µAh / µA → 秒）每秒重算；
 *   平滑样本不足或电流无效时退回内核 ETA；都无效则 "--"。
 *
 * 采样脚本用 shell 内建 `read VAR < 文件` 代替 `$(cat 文件)`（避免每秒十几次 fork），
 * 仅在 duty/period 缺失时才读 speed 节点（该节点单次读取实测约 100ms）。
 */
object PerfMonitor {
    private const val TAG = "DroidHandPerf"
    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    @Volatile private var listener: ((PerfSnapshot) -> Unit)? = null
    @Volatile private var proc: Process? = null
    @Volatile private var bgPid: Int = 0
    private var worker: Thread? = null
    private var appCtx: Context? = null
    private var battReceiver: BroadcastReceiver? = null

    /** ACTION_BATTERY_CHANGED 的 EXTRA_PLUGGED（0 未插电；1 AC / 2 USB / 4 无线）；-1 未知。 */
    @Volatile private var pluggedExtra: Int = -1

    // 差值状态（只在 worker 线程访问）
    private var haveCpu = false
    private var lastCpuTotal = 0L
    private var lastCpuIdle = 0L
    private var lastFrames = -1L
    private var lastFrameNs = 0L
    private var curFps = "--"

    // 串流 HUD：网卡接收字节速率（root 读 /sys/class/net/*/statistics/rx_bytes，避免普通进程读不到别的 UID 流量）
    private var lastNetRx = -1L
    private var lastNetRxNs = 0L

    // 电池时间估算状态（只在 worker 线程访问）
    private var emaCur = 0.0
    private var emaSamples = 0
    private var lastValidCurNs = 0L
    private var lastBattState = STATE_NONE
    private var lastCurSource = CUR_SRC_NONE
    // 平滑后的充电器输入功率（瓦）：充电时「功耗」栏显示输入功率而不是电池侧功率。
    private var emaInW = 0.0
    private var emaInSamples = 0
    // charge_counter 在 RP6 充电时几乎不更新（实测长时间不变甚至回退），
    // 用「平滑电流 × 时间」在两次 charge_counter 变化之间补齐电量增减。
    private var lastCc: Long? = null
    private var ccDelta = 0.0
    private var lastSampleNs = 0L

    private const val STATE_NONE = 0
    private const val STATE_DISCHARGE = 1
    private const val STATE_CHARGE = 2
    private const val STATE_STOPPED = 3 // 插电但停充（Full / Not charging）

    private const val CUR_SRC_NONE = 0
    private const val CUR_SRC_BATTERY = 1 // battery/current_now（放/充电都可用时）
    private const val CUR_SRC_USB = 2     // usb/current_now × usb/voltage_now ÷ 电池电压
    private const val CUR_SRC_WIRELESS = 3

    /** 低于 50mA 的电流视为无效/停充。 */
    private const val MIN_VALID_CUR = 50_000.0
    /** 30 秒没有有效电流读数则视为测不到。 */
    private const val STALE_NS = 30_000_000_000L
    private const val EMA_WINDOW = 20
    private const val EMA_ALPHA = 1.0 / EMA_WINDOW
    private const val MIN_EMA_SAMPLES = 3
    /** 超过 48h 的估算视为异常。 */
    private const val MAX_ETA_SEC = 48.0 * 3600.0
    /**
     * USB/无线输入功率换算到电池侧电流时的充电转换效率。
     * 2026-12-21 RP6 实机校准（89%→100% 充电，息屏段：电池侧 1.92W / USB 输入 2.38W ≈ 0.81）。
     */
    private const val CHARGE_EFF = 0.81

    // 注意：普通字符串里 shell 变量要写成 \$；不要改成 raw string。
    // 省电：每秒只读 CPU/GPU/内存/电池电流电压这些快变量；FPS 的 `service call SurfaceFlinger`
    // 降为每 2 秒一次（空值时上层保持上次 FPS 不变）；温度、风扇、电量/时间/充放电等慢变量每 3 秒一次。
    private val SCRIPT: String = buildString {
        append("Z=\$(for z in /sys/class/thermal/thermal_zone*; do ")
        append("t=\$(cat \"\$z/type\" 2>/dev/null); ")
        append("case \"\$t\" in cpuss-0|cpu-0-0|cpu-0) echo \"\$z/temp\"; break;; esac; done)\n")
        append("[ -n \"\$Z\" ] || Z=/sys/class/thermal/thermal_zone31/temp\n")
        append("GT=; T=; FS=; FD=; FP=; FSP=; CAP=; TTE=; TTF=; TTFN=; BST=; CC=; CF=; UON=; UC=; UV=; WON=; WC=; WV=; FR=; RX=\n")
        append("N=0\n")
        // 游戏期间保护启动器/HUD 进程不被 LMK 顺手杀掉：由 PerfHudService 放/删标记文件。
        // 伴随子循环在脚本一启动就常驻（不依赖主循环，主循环里的 service call 在重载时可能卡住）；
        // 标记存在时每 150ms 压一次 oom_score_adj，顶住 AMS 切后台时的 50/100 回写；标记删掉后每秒等一次。
        // 用 FIFO 的 read -t 做 10ms 级等待（比反复 fork sleep 便宜），抢在 AMS 因别的进程死亡
        // 重写 oom_score_adj=50 后、LMK 下一轮扫描前把 -500 写回去。
        append("S=\$\$; G=/data/user/0/app.droidhand.launcher/files/hud_oom; F=/data/local/tmp/dh_oom_f.\$\$\n")
        append("rm -f \"\$F\"; mkfifo \"\$F\" 2>/dev/null; exec 9<>\"\$F\" 2>/dev/null\n")
        append("(while kill -0 \$S 2>/dev/null; do HP=; IFS= read -r HP 2>/dev/null < \"\$G\"; if [ -n \"\$HP\" ]; then echo -500 > /proc/\$HP/oom_score_adj 2>/dev/null; read -t 0.01 _x <&9; else sleep 1; fi; done; rm -f \"\$F\") &\n")
        append("while true; do\n")
        append("  IFS= read -r ST 2>/dev/null < /proc/stat\n")
        append("  GPU=; read GPU 2>/dev/null < /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage\n")
        append("  MT=; MA=\n")
        append("  exec 3< /proc/meminfo 2>/dev/null\n")
        append("  IFS= read -r MT <&3 2>/dev/null\n")
        append("  IFS= read -r _ <&3 2>/dev/null\n")
        append("  IFS= read -r MA <&3 2>/dev/null\n")
        append("  exec 3<&-\n")
        append("  MEM=\"\$MT \$MA\"\n")
        append("  CUR=; read CUR 2>/dev/null < /sys/class/power_supply/battery/current_now\n")
        append("  RX=; read RX 2>/dev/null < /sys/class/net/wlan0/statistics/rx_bytes || read RX 2>/dev/null < /sys/class/net/eth0/statistics/rx_bytes\n")
        append("  VOL=; read VOL 2>/dev/null < /sys/class/power_supply/battery/voltage_now\n")
        append("  if [ \$((N % 2)) -eq 0 ]; then\n")
        append("    FR=\$(service call SurfaceFlinger 1013 2>/dev/null | tr '\\n' ' ')\n")
        append("  else\n")
        append("    FR=\n")
        append("  fi\n")
        append("  if [ \$((N % 3)) -eq 0 ]; then\n")
        append("    GT=; read GT 2>/dev/null < /sys/class/kgsl/kgsl-3d0/temp\n")
        append("    T=; read T 2>/dev/null < \"\$Z\"\n")
        append("    FS=; read FS 2>/dev/null < /sys/class/gpio5_pwm2/state\n")
        append("    FD=; read FD 2>/dev/null < /sys/class/gpio5_pwm2/duty\n")
        append("    FP=; read FP 2>/dev/null < /sys/class/gpio5_pwm2/period\n")
        append("    FSP=\n")
        append("    if [ -z \"\$FD\" ] || [ -z \"\$FP\" ]; then FSP=; read FSP 2>/dev/null < /sys/class/gpio5_pwm2/speed; fi\n")
        append("    CAP=; read CAP 2>/dev/null < /sys/class/power_supply/battery/capacity\n")
        append("    TTE=; read TTE 2>/dev/null < /sys/class/power_supply/battery/time_to_empty_avg\n")
        append("    TTF=; read TTF 2>/dev/null < /sys/class/power_supply/battery/time_to_full_avg\n")
        append("    TTFN=; read TTFN 2>/dev/null < /sys/class/power_supply/battery/time_to_full_now\n")
        append("    BST=; read BST 2>/dev/null < /sys/class/power_supply/battery/status\n")
        append("    CC=; read CC 2>/dev/null < /sys/class/power_supply/battery/charge_counter\n")
        append("    CF=; read CF 2>/dev/null < /sys/class/power_supply/battery/charge_full\n")
        append("    UON=; read UON 2>/dev/null < /sys/class/power_supply/usb/online\n")
        append("    UC=; read UC 2>/dev/null < /sys/class/power_supply/usb/current_now\n")
        append("    UV=; read UV 2>/dev/null < /sys/class/power_supply/usb/voltage_now\n")
        append("    WON=; read WON 2>/dev/null < /sys/class/power_supply/wireless/online\n")
        append("    WC=; read WC 2>/dev/null < /sys/class/power_supply/wireless/current_now\n")
        append("    WV=; read WV 2>/dev/null < /sys/class/power_supply/wireless/voltage_now\n")
        append("  fi\n")
        append("  printf 'DH|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s\\n' ")
        append("\"\$ST\" \"\$GPU\" \"\$GT\" \"\$T\" \"\$MEM\" \"\$FS\" \"\$FD\" \"\$FP\" \"\$FSP\" ")
        append("\"\$CUR\" \"\$VOL\" \"\$FR\" \"\$CAP\" \"\$TTE\" \"\$TTF\" \"\$TTFN\" \"\$BST\" \"\$CC\" \"\$CF\" ")
        append("\"\$UON\" \"\$UC\" \"\$UV\" \"\$WON\" \"\$WC\" \"\$WV\" \"\$RX\"\n")
        append("  N=\$((N + 1))\n")
        append("  sleep 1\n")
        append("done\n")
    }

    fun start(ctx: Context, onUpdate: (PerfSnapshot) -> Unit) {
        listener = onUpdate
        if (!running.compareAndSet(false, true)) return
        haveCpu = false
        lastCpuTotal = 0L
        lastCpuIdle = 0L
        lastFrames = -1L
        lastFrameNs = 0L
        curFps = "--"
        lastNetRx = -1L
        lastNetRxNs = 0L
        emaCur = 0.0
        emaSamples = 0
        lastValidCurNs = 0L
        lastBattState = STATE_NONE
        lastCurSource = CUR_SRC_NONE
        lastCc = null
        ccDelta = 0.0
        lastSampleNs = 0L
        pluggedExtra = -1
        val app = ctx.applicationContext
        appCtx = app
        // 插拔电源时系统会推粘性广播：这里只记 plugged（RP6 上广播 status 不可靠）。
        try {
            val sticky = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            pluggedExtra = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: -1
            val recv = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    val i = intent ?: return
                    pluggedExtra = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                }
            }
            // 同 App.kt：ACTION_BATTERY_CHANGED 是系统保护广播，本机 NOT_EXPORTED 会收不到。
            ContextCompat.registerReceiver(
                app, recv, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
            battReceiver = recv
        } catch (e: Throwable) {
            Log.w(TAG, "battery receiver: ${e.message}")
        }
        val gen = generation.incrementAndGet()
        val t = Thread({ loop(app, gen) }, "droidhand-perf")
        t.isDaemon = true
        worker = t
        t.start()
    }

    fun stop() {
        listener = null
        running.set(false)
        generation.incrementAndGet()
        val p = proc
        proc = null
        try { p?.destroy() } catch (_: Throwable) {}
        val pid = bgPid
        bgPid = 0
        if (pid > 0) {
            Thread({ RootEnhance.killBackground(pid) }, "droidhand-perf-kill").apply { isDaemon = true }.start()
        }
        val r = battReceiver
        battReceiver = null
        val c = appCtx
        appCtx = null
        if (r != null && c != null) {
            try { c.unregisterReceiver(r) } catch (_: Throwable) {}
        }
        worker = null
    }

    private fun loop(ctx: Context, gen: Int) {
        while (running.get() && gen == generation.get()) {
            // 服务进程被系统按 START_STICKY 重新拉起时（例如重游戏内存压力把应用进程杀掉后），
            // AppEffects 不会运行，RootEnhance 还没探测过：这里自己探测一次，否则会永远卡在 "--"。
            if (RootEnhance.enabled && RootEnhance.cached() == null) {
                try { RootEnhance.available() } catch (_: Throwable) {}
                if (gen != generation.get() || !running.get()) break
            }
            if (RootEnhance.backendNow() == PrivilegeKind.PSERVER) {
                loopPserver(ctx, gen)
                return
            }
            var p: Process? = null
            try {
                p = execSu(SCRIPT)
                if (p == null) {
                    try { Thread.sleep(2000) } catch (_: InterruptedException) { break }
                    continue
                }
                if (gen != generation.get()) break
                proc = p
                BufferedReader(InputStreamReader(p.inputStream)).use { r ->
                    while (running.get() && gen == generation.get()) {
                        val line = r.readLine() ?: break
                        if (line.startsWith("DH|")) {
                            try { handleLine(line) } catch (e: Throwable) { Log.w(TAG, "parse: ${e.message}") }
                        }
                    }
                }
                Log.i(TAG, "perf script ended")
            } catch (e: Throwable) {
                if (running.get() && gen == generation.get()) Log.w(TAG, "perf loop: ${e.message}")
            } finally {
                try { p?.destroy() } catch (_: Throwable) {}
                if (proc === p) proc = null
            }
            if (running.get() && gen == generation.get()) {
                try { Thread.sleep(1000) } catch (_: InterruptedException) { break }
            }
        }
    }

    private fun execSu(script: String): Process? = RootEnhance.spawn(script)

    /**
     * PServer 后端不支持长驻进程直接读流：让 pservice 在后台跑 SCRIPT 并把 DH| 行写进
     * app 外部文件目录的日志，这里按追加方式 tail 同一份脚本输出。
     */
    private fun loopPserver(ctx: Context, gen: Int) {
        val dir = ctx.filesDir.also { runCatching { it.mkdirs() } }
        val scriptFile = File(dir, "perf_${gen}.sh")
        val outFile = File(dir, "perf_${gen}.out")
        while (running.get() && gen == generation.get()) {
            var pid = 0
            try {
                pid = RootEnhance.launchBackground(SCRIPT, scriptFile, outFile, 5_000L) ?: 0
                if (pid <= 0) {
                    try { Thread.sleep(2000) } catch (_: InterruptedException) { break }
                    continue
                }
                bgPid = pid
                if (gen != generation.get()) break
                RandomAccessFile(outFile, "r").use { raf ->
                    var pos = 0L
                    var partial = ""
                    var lastDataNs = SystemClock.elapsedRealtime()
                    while (running.get() && gen == generation.get()) {
                        val len = raf.length()
                        if (len > pos) {
                            raf.seek(pos)
                            val n = (len - pos).coerceAtMost(64 * 1024L).toInt()
                            val buf = ByteArray(n)
                            raf.readFully(buf)
                            pos += n
                            lastDataNs = SystemClock.elapsedRealtime()
                            partial += String(buf, Charsets.UTF_8)
                            while (true) {
                                val nl = partial.indexOf('\n')
                                if (nl < 0) break
                                val line = partial.substring(0, nl)
                                partial = partial.substring(nl + 1)
                                if (line.startsWith("DH|")) {
                                    try { handleLine(line) } catch (e: Throwable) {
                                        Log.w(TAG, "parse: ${e.message}")
                                    }
                                }
                            }
                        } else if (len < pos) {
                            pos = 0L
                            partial = ""
                            lastDataNs = SystemClock.elapsedRealtime()
                        } else if (SystemClock.elapsedRealtime() - lastDataNs > 6_000L) {
                            // 采样脚本可能被 pservice 回收/异常退出；输出长时间不动时重启脚本，
                            // 否则 HUD 会一直停在 "--"（重启启动器前不会自己恢复）。
                            Log.w(TAG, "perf pserver output stalled; restarting script")
                            break
                        }
                        try { Thread.sleep(160) } catch (_: InterruptedException) { break }
                    }
                }
                Log.i(TAG, "perf pserver script ended")
            } catch (e: Throwable) {
                if (running.get() && gen == generation.get()) Log.w(TAG, "perf pserver loop: ${e.message}")
            } finally {
                if (pid > 0) {
                    RootEnhance.killBackground(pid)
                    if (bgPid == pid) bgPid = 0
                }
                runCatching { scriptFile.delete() }
                runCatching { outFile.delete() }
            }
            if (running.get() && gen == generation.get()) {
                try { Thread.sleep(1000) } catch (_: InterruptedException) { break }
            }
        }
    }

    private fun handleLine(line: String) {
        val parts = line.split('|', limit = 27)
        if (parts.size < 27) return
        val st = parts[1]
        val gpuRaw = parts[2]
        val gtRaw = parts[3]
        val tRaw = parts[4]
        val mem = parts[5]
        val fState = parts[6].trim()
        val fDuty = parts[7].trim().toLongOrNull()
        val fPeriod = parts[8].trim().toLongOrNull()
        val fSpeed = parts[9].trim().toLongOrNull()
        val curRaw = parts[10]
        val volRaw = parts[11]
        val frRaw = parts[12]
        val capRaw = parts[13]
        val tteRaw = parts[14].trim().toLongOrNull()
        val ttfRaw = parts[15].trim().toLongOrNull()
        val ttfnRaw = parts[16].trim().toLongOrNull()
        val statusSys = parts[17].trim()
        val ccRaw = parts[18].trim().toLongOrNull()
        val cfRaw = parts[19].trim().toLongOrNull()
        val usbOnline = parts[20].trim() == "1"
        val usbCur = parts[21].trim().toDoubleOrNull()
        val usbVol = parts[22].trim().toDoubleOrNull()
        val wlOnline = parts[23].trim() == "1"
        val wlCur = parts[24].trim().toDoubleOrNull()
        val wlVol = parts[25].trim().toDoubleOrNull()
        val netRx = parts[26].trim().toLongOrNull()

        // CPU%：/proc/stat 第一行差值
        var cpuStr = "--"
        val tok = st.trim().split(Regex("\\s+"))
        if (tok.size >= 5 && tok[0] == "cpu") {
            var total = 0L
            var idle = 0L
            for (i in 1 until tok.size.coerceAtMost(11)) {
                val v = tok[i].toLongOrNull() ?: 0L
                total += v
                if (i == 4 || i == 5) idle += v // idle + iowait
            }
            if (haveCpu) {
                val dt = total - lastCpuTotal
                val di = idle - lastCpuIdle
                if (dt > 0) {
                    val pct = ((dt - di).coerceAtLeast(0L) * 100L / dt).coerceIn(0L, 100L)
                    cpuStr = "$pct%"
                }
            }
            lastCpuTotal = total
            lastCpuIdle = idle
            haveCpu = true
        }

        val gpuStr = Regex("\\d+").find(gpuRaw)?.value?.let { "${it}%" } ?: "--"
        val tempStr = tRaw.trim().toLongOrNull()?.let { "${it / 1000}°C" } ?: "--"
        val gpuTempStr = gtRaw.trim().toLongOrNull()?.let { "${it / 1000}°C" } ?: "--"
        val memTotal = Regex("MemTotal:\\s*(\\d+)").find(mem)?.groupValues?.get(1)?.toLongOrNull()
        val memAvail = Regex("MemAvailable:\\s*(\\d+)").find(mem)?.groupValues?.get(1)?.toLongOrNull()
        val memStr = if (memTotal != null && memAvail != null && memTotal > 0) {
            "${((memTotal - memAvail) * 100L / memTotal).coerceIn(0L, 100L)}%"
        } else "--"
        val fanStr = when {
            fState == "0" -> "0%"
            fState == "1" && fDuty != null && fPeriod != null && fPeriod > 0 ->
                "${((fDuty * 100L + fPeriod / 2L) / fPeriod).coerceIn(0L, 100L)}%"
            fDuty != null && fPeriod != null && fPeriod > 0 ->
                "${((fDuty * 100L + fPeriod / 2L) / fPeriod).coerceIn(0L, 100L)}%"
            fSpeed != null -> fSpeed.toString()
            else -> "--"
        }
        val batteryStr = capRaw.trim().toLongOrNull()?.takeIf { it in 0L..100L }?.let { "$it%" } ?: "--"

        // ---- 时间栏位：标签看充电状态，数值来自 平滑电流估算（兜底内核 ETA） ----
        val cur = curRaw.trim().toDoubleOrNull()
        val battVol = volRaw.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
        val cap = capRaw.trim().toLongOrNull()?.takeIf { it in 0L..100L }
        val cc = ccRaw?.takeIf { it > 0L }
        val cf = cfRaw?.takeIf { it > 0L }
        val plugged = when {
            pluggedExtra >= 0 -> pluggedExtra != 0
            statusSys == "Discharging" -> false
            statusSys == "Charging" || statusSys == "Full" || statusSys == "Not charging" -> true
            else -> false
        }
        // 满电：RP6 充到 100% 后内核仍可能报 status=Charging 并维持几百 mA 涓流，
        // 此时应视为「满电/停充」→ 时间栏显示「时间 --」，而不是「需充 --」。
        val pluggedFull = plugged && (
            statusSys == "Full" ||
                (cap != null && cap >= 100L) ||
                (cc != null && cf != null && cf > 0L && cc >= cf)
            )
        val battState = when {
            pluggedFull -> STATE_STOPPED
            cur != null && cur > MIN_VALID_CUR && plugged -> STATE_CHARGE
            cur != null && cur < -MIN_VALID_CUR -> STATE_DISCHARGE
            !plugged -> STATE_DISCHARGE
            statusSys == "Charging" -> STATE_CHARGE
            else -> STATE_STOPPED // 插电但已停充（Full / Not charging / 电流近似 0）
        }
        val nowNs = SystemClock.elapsedRealtimeNanos()
        if (battState != lastBattState) {
            emaCur = 0.0
            emaSamples = 0
            lastValidCurNs = 0L
            lastBattState = battState
            lastCurSource = CUR_SRC_NONE
            lastCc = null
            ccDelta = 0.0
            lastSampleNs = 0L
            emaInW = 0.0
            emaInSamples = 0
        }
        // 有效电流：优先 battery/current_now；RP6 充电时该节点恒为 0（实测），
        // 改用输入功率（usb / wireless 的 current × voltage）× 效率 ÷ 电池电压。
        var curMag: Double? = null
        var curSrc = CUR_SRC_NONE
        when (battState) {
            STATE_CHARGE -> {
                if (cur != null && cur > MIN_VALID_CUR) {
                    curMag = cur
                    curSrc = CUR_SRC_BATTERY
                } else {
                    val inPower = when {
                        usbOnline && usbCur != null && usbVol != null && usbCur > 0.0 && usbVol > 0.0 -> {
                            curSrc = CUR_SRC_USB
                            usbCur * usbVol
                        }
                        wlOnline && wlCur != null && wlVol != null && wlCur > 0.0 && wlVol > 0.0 -> {
                            curSrc = CUR_SRC_WIRELESS
                            wlCur * wlVol
                        }
                        else -> 0.0
                    }
                    if (inPower > 0.0 && battVol != null) {
                        val ibat = inPower * CHARGE_EFF / battVol
                        if (ibat > MIN_VALID_CUR) curMag = ibat else curSrc = CUR_SRC_NONE
                    } else {
                        curSrc = CUR_SRC_NONE
                    }
                }
            }
            STATE_DISCHARGE -> {
                if (cur != null && cur < -MIN_VALID_CUR) {
                    curMag = abs(cur)
                    curSrc = CUR_SRC_BATTERY
                }
            }
        }
        if (curSrc != CUR_SRC_NONE && curSrc != lastCurSource) {
            emaCur = 0.0
            emaSamples = 0
            lastValidCurNs = 0L
            lastCurSource = curSrc
        }
        if (curMag != null) {
            val mag = curMag!!
            emaCur = when {
                emaSamples == 0 -> mag
                emaSamples < EMA_WINDOW -> (emaCur * emaSamples + mag) / (emaSamples + 1)
                else -> emaCur * (1.0 - EMA_ALPHA) + mag * EMA_ALPHA
            }
            if (emaSamples < EMA_WINDOW) emaSamples++
            lastValidCurNs = nowNs
        }
        val emaFresh = emaSamples >= MIN_EMA_SAMPLES && lastValidCurNs > 0L &&
            (nowNs - lastValidCurNs) <= STALE_NS
        // charge_counter 在 RP6 充电时几乎不更新：两次变化之间按平滑电流积分补齐电量。
        val dtSec = if (lastSampleNs > 0L && nowNs > lastSampleNs) {
            ((nowNs - lastSampleNs) / 1_000_000_000.0).coerceAtMost(5.0)
        } else 0.0
        lastSampleNs = nowNs
        if (battState != STATE_CHARGE && battState != STATE_DISCHARGE) {
            lastCc = null
            ccDelta = 0.0
        } else if (cc != null) {
            if (lastCc == null || cc != lastCc) {
                lastCc = cc
                ccDelta = 0.0
            } else if (curMag != null && dtSec > 0.0 && emaSamples > 0) {
                val dUah = emaCur * dtSec / 3600.0
                ccDelta += if (battState == STATE_CHARGE) dUah else -dUah
            }
        }
        val adjCc: Long? = when {
            cc != null -> (cc + ccDelta).toLong().coerceAtLeast(0L)
            cap != null && cf != null -> cap * cf / 100L
            else -> null
        }
        val computedEta: Double? = when (battState) {
            STATE_CHARGE -> if (emaFresh && adjCc != null && cf != null && emaCur > 0.0) {
                (cf - adjCc).coerceAtLeast(0L) * 3600.0 / emaCur
            } else null
            STATE_DISCHARGE -> if (emaFresh && adjCc != null && emaCur > 0.0) {
                adjCc * 3600.0 / emaCur
            } else null
            else -> null
        }
        val kernelEta: Long? = when (battState) {
            STATE_CHARGE -> listOfNotNull(ttfnRaw?.takeIf { it > 0L }, ttfRaw?.takeIf { it > 0L }).firstOrNull()
            STATE_DISCHARGE -> tteRaw?.takeIf { it > 0L }
            else -> null
        }
        val etaSec: Double? = computedEta?.takeIf { it > 0.0 && it <= MAX_ETA_SEC }
            ?: kernelEta?.toDouble()?.takeIf { it > 0.0 && it <= MAX_ETA_SEC }
        val remainLabel = when (battState) {
            STATE_CHARGE -> HudConfig.TIME_LABEL_CHARGE
            STATE_DISCHARGE -> HudConfig.TIME_LABEL_DISCHARGE
            else -> HudConfig.TIME_LABEL_NONE
        }
        val remainStr = formatRemain(etaSec)

        // ---- 功耗：带符号，站在电池视角（+ 外部输入进设备 / - 电池输出供整机） ----
        // 充电中：优先用平滑后的充电功率换算回充电器输入功率（RP6 的 battery/current_now 充电时为 0，
        // emaCur 来自 USB/无线输入功率）；校准样本不足时退回瞬时输入功率。
        // 离电：battery/current_now（负）× 电压，即电池输出功率（约等于整机消耗）。
        // 插电停充（Full / Not charging）：充电器仍在供电则显示 +输入功率，否则 0.0W。
        // 充电器输入功率（USB 优先，其次无线）与平滑值：充电中「功耗」统一显示 +输入功率。
        val inW = inputPowerW(usbOnline, usbCur, usbVol, wlOnline, wlCur, wlVol)
        if (inW > 0.0) {
            emaInW = when {
                emaInSamples == 0 -> inW
                emaInSamples < EMA_WINDOW -> (emaInW * emaInSamples + inW) / (emaInSamples + 1)
                else -> emaInW * (1.0 - EMA_ALPHA) + inW * EMA_ALPHA
            }
            if (emaInSamples < EMA_WINDOW) emaInSamples++
        }
        val smoothInW = if (emaInSamples >= 1 && emaInW > 0.0) emaInW else inW
        val powerStr = run {
            val watts: Double = when (battState) {
                STATE_CHARGE -> when {
                    smoothInW > 0.0 -> smoothInW
                    emaSamples >= 1 && emaCur > 0.0 && battVol != null -> emaCur * battVol / 1e12
                    else -> 0.0
                }
                STATE_DISCHARGE -> {
                    if (cur != null && battVol != null) cur * battVol / 1e12 else 0.0
                }
                else -> smoothInW
            }
            if (abs(watts) < 0.05) "0.0W" else String.format(Locale.US, "%+.1fW", watts)
        }

        // FPS：SurfaceFlinger 1013 返回 Parcel(XXXXXXXX ...)，取第一个 8 位十六进制帧计数
        val frHex = Regex("(?i)Parcel\\(\\s*([0-9a-f]{8})\\b").find(frRaw)?.groupValues?.get(1)
        if (frHex != null) {
            val curF = frHex.toLong(16) and 0xffffffffL
            val now = SystemClock.elapsedRealtimeNanos()
            if (lastFrames >= 0L && now > lastFrameNs) {
                val dt = now - lastFrameNs
                if (dt in 1L..5_000_000_000L) {
                    val diff = (curF - lastFrames) and 0xffffffffL
                    val fps = diff.toDouble() * 1e9 / dt.toDouble()
                    if (fps >= 0.0 && fps <= 500.0) {
                        curFps = String.format(Locale.US, "%.0f", fps)
                    }
                }
            }
            lastFrames = curF
            lastFrameNs = now
        }

        val streaming = StreamState.isStreaming
        if (streaming) MoonlightList.refreshLatencyIfDue()
        val bitrateStr = if (streaming) {
            streamBitrate(netRx)
        } else {
            // 离开串流时重置基线，下次进串流首帧不会拿很久以前的网卡计数算码率。
            lastNetRx = -1L
            lastNetRxNs = 0L
            "--"
        }
        val latencyStr = if (streaming) {
            MoonlightList.currentLatencyMs()?.let { "${it}ms" } ?: "--"
        } else "--"
        val snap = PerfSnapshot(
            fps = curFps,
            cpu = cpuStr,
            temp = tempStr,
            gpu = gpuStr,
            gpuTemp = gpuTempStr,
            mem = memStr,
            fan = fanStr,
            power = powerStr,
            battery = batteryStr,
            remainLabel = remainLabel,
            remain = remainStr,
            streaming = streaming,
            bitrate = bitrateStr,
            latency = latencyStr,
        )
        val cb = listener ?: return
        main.post { if (running.get()) listener?.let { it(snap) } }
    }


    /** 串流码率：网卡每秒接收字节差 × 8 → Mbps（root 脚本已读到 RX 字节数，读不到返回 "--"）。 */
    private fun streamBitrate(rxBytes: Long?): String {
        if (rxBytes == null || rxBytes < 0L) return "--"
        val now = SystemClock.elapsedRealtimeNanos()
        val out = if (lastNetRx >= 0L && now > lastNetRxNs) {
            val dt = (now - lastNetRxNs) / 1_000_000_000.0
            if (dt > 0.2) {
                val mbps = (rxBytes - lastNetRx).coerceAtLeast(0L) * 8.0 / dt / 1_000_000.0
                String.format(Locale.US, "%.1f Mbps", mbps)
            } else "--"
        } else "--"
        lastNetRx = rxBytes
        lastNetRxNs = now
        return out
    }

    /** 充电器输入功率（瓦）：USB 优先，其次无线；无有效读数返回 0.0。 */
    private fun inputPowerW(
        usbOnline: Boolean, usbCur: Double?, usbVol: Double?,
        wlOnline: Boolean, wlCur: Double?, wlVol: Double?,
    ): Double = when {
        usbOnline && usbCur != null && usbVol != null && usbCur > 0.0 && usbVol > 0.0 ->
            usbCur * usbVol / 1e12
        wlOnline && wlCur != null && wlVol != null && wlCur > 0.0 && wlVol > 0.0 ->
            wlCur * wlVol / 1e12
        else -> 0.0
    }

    /**
     * 时长格式：≥1h 一律 XhMMm（如 12h05m）；<1h 显示 MMm（如 42m）；无效返回 --。
     */
    private fun formatRemain(sec: Double?): String {
        if (sec == null || sec <= 0.0 || sec > MAX_ETA_SEC) return "--"
        val totalMin = ((sec + 30.0) / 60.0).toLong()
        if (totalMin <= 0L) return "1m"
        val h = totalMin / 60L
        val m = totalMin % 60L
        return if (h >= 1L) String.format(Locale.US, "%dh%02dm", h, m) else "${m}m"
    }
}
