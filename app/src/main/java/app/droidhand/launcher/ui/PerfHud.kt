package app.droidhand.launcher.ui

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import app.droidhand.launcher.data.SessionGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 性能监控悬浮横条（参考 RP 工具箱）：屏幕顶部一条半透明深色横条，
 * 显示 功耗 / 风扇 / CPU 温度+8核频率柱+最高频 / GPU 温度+占用柱+频率 / RAM / 游戏名 / FPS。
 *
 * 与 [LaunchCover] 同一套机制：TYPE_APPLICATION_OVERLAY 系统悬浮窗（本机 root 已授
 * SYSTEM_ALERT_WINDOW），FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE —— 不抢焦点、不挡触摸，
 * 游戏照常操作。数据每秒采一次，普通 App 读不到的 sysfs 通过 root `su -c` 一次批量读。
 */
object PerfHud {
    private const val TAG = "DroidHandPerfHud"
    private const val DESIGN_W = 1920f
    private const val DESIGN_H = 84f

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var view: PerfHudView? = null
    private var wm: WindowManager? = null
    private var job: Job? = null

    /** 正在游玩的游戏名（由 App 按运行记录更新）；空串 = 没有在玩。 */
    @Volatile
    var gameName: String = ""

    /** 上一次采样到的帧时间戳（System.nanoTime 基准），用于算 FPS。 */
    private var lastFrameTs = 0L
    private var lastFpsLayer = ""

    val isShown: Boolean get() = view != null

    /** 主线程调用：显示横条。成功返回 true。 */
    fun show(ctx: Context): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { show(ctx) }
            return true
        }
        if (view != null) return true
        val app = ctx.applicationContext
        if (!Settings.canDrawOverlays(app)) {
            // 本机是 root 版：补授一次悬浮窗权限（LaunchCover.ensurePermission 同款路径）。
            runCatching {
                SessionGuard.suOut("appops set ${app.packageName} SYSTEM_ALERT_WINDOW allow")
            }
        }
        if (!Settings.canDrawOverlays(app)) return false
        val w = app.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        val dm = app.resources.displayMetrics
        val base = min(dm.widthPixels / DESIGN_W, dm.heightPixels / 1080f).coerceAtLeast(0.5f)
        val barH = (DESIGN_H * base).roundToInt().coerceAtLeast(24)
        val v = PerfHudView(app)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            barH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            title = "DroidHandPerfHud"
            screenOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        return try {
            w.addView(v, lp)
            view = v
            wm = w
            lastFrameTs = 0L
            lastFpsLayer = ""
            startLoop()
            true
        } catch (e: Exception) {
            android.util.Log.w(TAG, "add overlay failed: ${e.message}")
            false
        }
    }

    fun dismiss() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { dismiss() }
            return
        }
        job?.cancel()
        job = null
        val v = view
        val w = wm
        view = null
        wm = null
        if (v != null && w != null) {
            try { w.removeView(v) } catch (_: Exception) {}
        }
    }

    private fun startLoop() {
        job?.cancel()
        job = scope.launch {
            while (isActive) {
                val m = try {
                    collect()
                } catch (_: Throwable) {
                    null
                }
                if (m != null) {
                    main.post {
                        view?.metrics = m
                        view?.invalidate()
                    }
                }
                delay(1000)
            }
        }
    }

    data class Metrics(
        val powerW: Float? = null,
        val fanRpm: Int? = null,
        val cpuTemp: Float? = null,
        val cpuBars: List<Float> = emptyList(),
        val cpuMaxMhz: Int? = null,
        val gpuTemp: Float? = null,
        val gpuBusy: Float? = null,
        val gpuMhz: Int? = null,
        val ramUsedGb: Float? = null,
        val ramTotalGb: Float? = null,
        val fps: Float? = null,
    )

    private fun sanitize(s: String): String = s.filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }

    /**
     * 一次 root 批量采样。脚本只读，不做任何修改。
     * 输出按 "key=value" 行，最后 "--LAT--" 之后是 `dumpsys SurfaceFlinger --latency` 的原始文本。
     */
    private fun collect(): Metrics? {
        val script = """
            BT=/sys/class/power_supply/battery
            read cur < ${'$'}BT/current_now; echo "cur=${'$'}cur"
            read volt < ${'$'}BT/voltage_now; echo "volt=${'$'}volt"
            read fs < /sys/class/gpio5_pwm2/state; echo "fan_state=${'$'}fs"
            read fsp < /sys/class/gpio5_pwm2/speed; echo "fan_speed=${'$'}fsp"
            read gb < /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage; echo "gpu_busy=${'$'}gb"
            read gc < /sys/class/kgsl/kgsl-3d0/gpuclk; echo "gpu_clk=${'$'}gc"
            for i in 0 1 2 3 4 5 6 7; do
              read c < /sys/devices/system/cpu/cpu${'$'}i/cpufreq/scaling_cur_freq
              read m < /sys/devices/system/cpu/cpu${'$'}i/cpufreq/cpuinfo_max_freq
              echo "cpu${'$'}i=${'$'}c:${'$'}m"
            done
            for z in /sys/class/thermal/thermal_zone*; do
              read t < ${'$'}z/type 2>/dev/null
              read v < ${'$'}z/temp 2>/dev/null
              case "${'$'}t" in gpuss*|cpuss*|cpu-*) echo "tz=${'$'}t:${'$'}v" ;; esac
            done
            echo "mt=${'$'}(grep '^MemTotal:' /proc/meminfo | tr -dc '0-9')"
            echo "ma=${'$'}(grep '^MemAvailable:' /proc/meminfo | tr -dc '0-9')"
            PKG=${'$'}(dumpsys window 2>/dev/null | grep -m1 mCurrentFocus | sed 's/.* \([A-Za-z0-9_.]*\)\/.*/\1/')
            if [ -z "${'$'}PKG" ]; then
              PKG=${'$'}(dumpsys activity activities 2>/dev/null | grep -m1 topResumedActivity | sed 's/.* \([A-Za-z0-9_.]*\)\/.*/\1/')
            fi
            echo "pkg=${'$'}PKG"
            L=${'$'}(dumpsys SurfaceFlinger --list 2>/dev/null | grep "${'$'}PKG" | grep -v ActivityRecord | grep -v InputSink | grep -v 'Dim layer' | grep -v 'Surface(name=' | head -1)
            echo "layer=${'$'}L"
            echo "--LAT--"
            if [ -n "${'$'}L" ]; then dumpsys SurfaceFlinger --latency "${'$'}L" 2>/dev/null | head -130; fi
        """.trimIndent()
        val out = SessionGuard.suOut(script, 4_000L) ?: return null
        val lines = out.lines()
        val map = HashMap<String, String>()
        val cpuPairs = ArrayList<Pair<Int, Int>>()
        var cpuTemps = ArrayList<Float>()
        var gpuTemps = ArrayList<Float>()
        val latLines = ArrayList<String>()
        var inLat = false
        for (raw in lines) {
            val line = raw.trim()
            if (inLat) { latLines.add(line); continue }
            if (line == "--LAT--") { inLat = true; continue }
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val k = line.substring(0, eq)
            val v = line.substring(eq + 1).trim()
            if (k.startsWith("cpu") && k.length == 4 && k[3].isDigit()) {
                val parts = v.split(':')
                val cur = parts.getOrNull(0)?.toIntOrNull() ?: 0
                val max = parts.getOrNull(1)?.toIntOrNull() ?: 0
                if (cur > 0) cpuPairs.add(cur to max)
                continue
            }
            if (k == "tz") {
                val c = v.lastIndexOf(':')
                if (c > 0) {
                    val type = v.substring(0, c)
                    val temp = v.substring(c + 1).toFloatOrNull()?.let { if (it > 1000f) it / 1000f else it }
                    if (temp != null && temp in 1f..120f) {
                        if (type.startsWith("gpuss")) gpuTemps.add(temp)
                        else cpuTemps.add(temp)
                    }
                }
                continue
            }
            map[k] = v
        }

        val cur = map["cur"]?.toLongOrNull()
        val volt = map["volt"]?.toLongOrNull()
        val powerW = if (cur != null && volt != null && volt > 0) {
            (kotlin.math.abs(cur) * volt / 1e12).toFloat()
        } else null

        val fanState = map["fan_state"]?.trim()
        val fanSpeed = map["fan_speed"]?.toIntOrNull()
        val fanRpm = when {
            fanSpeed == null -> null
            fanState == "1" -> fanSpeed
            else -> 0
        }

        val cpuBars = cpuPairs.map { (c, m) ->
            if (m > 0) (c.toFloat() / m.toFloat()).coerceIn(0f, 1f) else 0f
        }
        val cpuMaxMhz = cpuPairs.maxOfOrNull { it.first }?.let { (it + 500) / 1000 }
        val gpuBusy = map["gpu_busy"]?.trim()?.removeSuffix("%")?.trim()?.toFloatOrNull()
        val gpuMhz = map["gpu_clk"]?.toLongOrNull()?.let { (it / 1_000_000).toInt() }

        val mt = map["mt"]?.toLongOrNull()
        val ma = map["ma"]?.toLongOrNull()
        val ramTotal = mt?.let { it / 1048576f }
        val ramUsed = if (mt != null && ma != null) (mt - ma) / 1048576f else null

        val fps = parseFps(map["layer"] ?: "", latLines)

        return Metrics(
            powerW = powerW,
            fanRpm = fanRpm,
            cpuTemp = cpuTemps.maxOrNull(),
            cpuBars = cpuBars,
            cpuMaxMhz = cpuMaxMhz,
            gpuTemp = gpuTemps.maxOrNull(),
            gpuBusy = gpuBusy,
            gpuMhz = gpuMhz,
            ramUsedGb = ramUsed,
            ramTotalGb = ramTotal,
            fps = fps,
        )
    }

    /**
     * 解析 `dumpsys SurfaceFlinger --latency <layer>`：首行是刷新周期 ns，其后每行
     * "desired actual present"（ns）。统计自上次采样以来新出现的 actual 时间戳数量 / 时间差 = FPS。
     * 只接受真实的纳秒时间戳（排除 0 与 Long.MAX_VALUE 哨兵）。
     */
    private fun parseFps(layer: String, latLines: List<String>): Float? {
        if (layer.isBlank() || latLines.size < 2) return null
        val ts = ArrayList<Long>()
        for (i in 1 until latLines.size) {
            val parts = latLines[i].split(Regex("\\s+"))
            if (parts.size < 3) continue
            val actual = parts[1].toLongOrNull() ?: continue
            if (actual <= 0L || actual == Long.MAX_VALUE) continue
            ts.add(actual)
        }
        if (ts.isEmpty()) return null
        val newest = ts.max()
        if (layer != lastFpsLayer) {
            lastFpsLayer = layer
            lastFrameTs = newest
            return null
        }
        val prev = lastFrameTs
        if (prev <= 0L || newest <= prev) {
            lastFrameTs = newest
            return 0f
        }
        val n = ts.count { it > prev }
        val dtSec = (newest - prev) / 1e9f
        lastFrameTs = newest
        if (dtSec <= 0f) return null
        return (n / dtSec).coerceIn(0f, 240f)
    }
}

/** 横条视图：纯 Canvas 自绘（和 LaunchCoverView 一样不依赖 Compose）。 */
private class PerfHudView(ctx: Context) : View(ctx) {
    var metrics: PerfHud.Metrics? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 16, 16, 18) }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val bold = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val cLabel = Color.rgb(170, 174, 182)
    private val cValue = Color.rgb(240, 240, 240)
    private val cSub = Color.rgb(205, 208, 214)
    private val cTemp = Color.rgb(255, 170, 90)
    private val cCpuBar = Color.rgb(90, 200, 255)
    private val cGpuBar = Color.rgb(120, 230, 140)
    private val cGame = Color.rgb(255, 214, 90)
    private val cFps = Color.rgb(255, 70, 70)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val s = w / 1920f
        val cy = h / 2f

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val m = metrics
        fun size(px: Float) = px * s
        var x = 28f * s

        fun baseline(centerY: Float, p: Paint): Float {
            val fm = p.fontMetrics
            return centerY - (fm.ascent + fm.descent) / 2f
        }
        fun label(t: String) {
            text.color = cLabel
            text.textSize = size(26f)
            canvas.drawText(t, x, baseline(cy, text), text)
            x += text.measureText(t)
        }
        fun value(t: String, paint: TextPaint = bold, color: Int = cValue, px: Float = 26f, gap: Float = 34f) {
            paint.color = color
            paint.textSize = size(px)
            canvas.drawText(t, x, baseline(cy, paint), paint)
            x += paint.measureText(t) + gap * s
        }
        fun fmt(v: Float?, pattern: String, fallback: String = "--"): String =
            if (v == null) fallback else String.format(java.util.Locale.US, pattern, v)

        // 功耗
        label("功耗 ")
        value(m?.powerW?.let { String.format(java.util.Locale.US, "%.1fW", it) } ?: "--")
        // 风扇
        label("风扇 ")
        value(m?.fanRpm?.let { "$it RPM" } ?: "--")
        // CPU
        label("CPU ")
        value(m?.cpuTemp?.let { String.format(java.util.Locale.US, "%.0f℃", it) } ?: "--℃", bold, cTemp, gap = 12f)
        val bars = m?.cpuBars ?: emptyList()
        val barW = 7f * s
        val barGap = 3f * s
        val barBase = cy + 14f * s
        val maxBarH = 28f * s
        barPaint.color = cCpuBar
        if (bars.isEmpty()) {
            for (i in 0 until 8) {
                canvas.drawRoundRect(x, barBase - 6f * s, x + barW, barBase, 2f * s, 2f * s, barPaint)
                x += barW + barGap
            }
        } else {
            for (v in bars) {
                val bh = (6f * s) + maxBarH * v.coerceIn(0f, 1f)
                canvas.drawRoundRect(x, barBase - bh, x + barW, barBase, 2f * s, 2f * s, barPaint)
                x += barW + barGap
            }
        }
        x += 10f * s
        value(m?.cpuMaxMhz?.let { "$it MHz" } ?: "-- MHz", text, cSub)
        // GPU
        label("GPU ")
        value(m?.gpuTemp?.let { String.format(java.util.Locale.US, "%.0f℃", it) } ?: "--℃", bold, cTemp, gap = 12f)
        barPaint.color = cGpuBar
        val busy = (m?.gpuBusy ?: 0f).coerceIn(0f, 100f) / 100f
        val gh = 6f * s + maxBarH * busy
        canvas.drawRoundRect(x, barBase - gh, x + 8f * s, barBase, 2f * s, 2f * s, barPaint)
        x += 16f * s
        value(m?.gpuMhz?.let { "$it MHz" } ?: "-- MHz", text, cSub)
        // RAM
        label("RAM ")
        value(
            if (m?.ramUsedGb != null && m.ramTotalGb != null) {
                String.format(java.util.Locale.US, "%.1fG/%.1fG", m.ramUsedGb, m.ramTotalGb)
            } else "--"
        )

        // 右侧：游戏名（黄）+ FPS（红）
        val fpsStr = m?.fps?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "--"
        bold.textSize = size(28f)
        val fpsW = bold.measureText(fpsStr)
        val fpsLabel = "FPS "
        bold.color = cValue
        val fpsLabelW = bold.measureText(fpsLabel)
        val right = w - 28f * s
        bold.color = cFps
        canvas.drawText(fpsStr, right - fpsW, baseline(cy, bold), bold)
        bold.color = cValue
        canvas.drawText(fpsLabel, right - fpsW - fpsLabelW, baseline(cy, bold), bold)
        val name = PerfHud.gameName
        if (name.isNotBlank()) {
            bold.color = cGame
            val avail = right - fpsW - fpsLabelW - 36f * s - x
            if (avail > 40f * s) {
                val clipped = android.text.TextUtils.ellipsize(name, bold, avail, android.text.TextUtils.TruncateAt.END).toString()
                canvas.drawText(clipped, right - fpsW - fpsLabelW - 36f * s - bold.measureText(clipped), baseline(cy, bold), bold)
            }
        }
    }
}
