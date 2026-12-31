package app.droidhand.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.text.TextPaint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import app.droidhand.launcher.ui.loadDroidHandTypeface
import app.droidhand.launcher.data.FrameGenManager
import app.droidhand.launcher.data.HudConfig
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.PerfMonitor
import app.droidhand.launcher.data.PerfSnapshot
import app.droidhand.launcher.data.RootEnhance
import app.droidhand.launcher.data.SessionGuard
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.effectiveDark
import app.droidhand.launcher.ui.ThemeSpec
import app.droidhand.launcher.ui.droidHandColors
import androidx.compose.ui.graphics.toArgb
import app.droidhand.launcher.ui.toThemeSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.min

/**
 * 性能监控悬浮 HUD（全局）：前台服务持有 TYPE_APPLICATION_OVERLAY 悬浮窗。
 *
 * 样式：极简灰白透明胶囊横条（8 项：FPS / CPU / GPU / 内存 / 风速 / 功耗 / 电池 / 时间）。
 * CPU / GPU 栏位值为「占用率 温度」，如 CPU 67% 45°C；时间栏位离电显示「剩余」、
 * 充电显示「需充」（量不出来时值为 --），插电停充/状态未知显示「时间 --」。
 * 交互：按住任意位置拖动；靠近左/右边缘松手自动吸附成贴边竖条；竖条拖回中间恢复横条。
 * 位置与吸附状态保存在 Store（perfHudX / perfHudY / perfHudSide）。
 */
class PerfHudService : Service() {
    companion object {
        const val ACTION_START = "app.droidhand.launcher.PERF_HUD_START"
        const val ACTION_STOP = "app.droidhand.launcher.PERF_HUD_STOP"
        private const val CHANNEL_ID = "droidhand_perf_hud"
        private const val NOTIFY_ID = 0x0D11

        @Volatile
        var running: Boolean = false
            private set

        fun start(ctx: Context) {
            val i = Intent(ctx, PerfHudService::class.java).setAction(ACTION_START)
            try {
                ctx.startForegroundService(i)
            } catch (_: Throwable) {
                try { ctx.startService(i) } catch (_: Throwable) {}
            }
        }

        fun stop(ctx: Context) {
            try {
                ctx.stopService(Intent(ctx, PerfHudService::class.java))
            } catch (_: Throwable) {
            }
        }

        /**
         * 按持久化设置同步 HUD 服务（不依赖 Compose/Activity 是否在前台）。
         * 增强探测尚未完成（UNKNOWN）时也保持启动：否则冷启动后被系统重建的进程在
         * 游戏前台期间不会再组合，HUD 会一直不回来；探测确认不可用（DENIED）后再停。
         */
        fun sync(ctx: Context) {
            val s = Store.state.value
            val status = RootEnhance.status.value
            val enhanceOk = s.rootEnhance && status != RootEnhance.Status.DENIED &&
                status != RootEnhance.Status.DISABLED
            if (s.perfHud && enhanceOk) start(ctx) else stop(ctx)
        }

        /**
         * 离开启动器（进入游戏等）时，把本进程的 oom_score_adj 调低，避免重游戏加载触发 LMK
         * 把启动器连同同进程的 HUD 一起杀掉；否则系统会把 PerfHudService 当崩溃服务延迟数分钟重启，
         * 游戏期间 HUD 就完全不显示。
         *
         * 从 onPause / 启动前就开始反复写，覆盖 ActivityManager 在切后台、onStop 时把 adj
         * 改回 50 的动作（重游戏加载时 LMK 往往在 onStop 完成前就动手，晚一次写入就没了）。
         */
        private val protectScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private const val HUD_OOM_ADJ = -500
        private const val OOM_FLAG = "hud_oom"
        private val protectLock = Any()
        private val oomWriteLock = Any()
        @Volatile private var protectActive = false
        @Volatile private var protectJob: Job? = null
        @Volatile private var protectedOnce = false

        fun protectForGame(ctx: Context) {
            val s = Store.state.value
            if (!s.perfHud || !s.rootEnhance || !running) return
            synchronized(protectLock) {
                if (protectActive) return
                protectActive = true
            }
            val app = ctx.applicationContext
            val pid = Process.myPid()
            // 标记文件让常驻的 PerfMonitor root 脚本每秒补写一次 oom_score_adj，
            // 覆盖 AMS 在之后任意一次状态更新里把 -500 回写成 50/100。
            var flagErr: String? = null
            try {
                val f = File(app.filesDir, OOM_FLAG)
                f.writeText(pid.toString())
                f.setReadable(true, false)
            } catch (e: Throwable) {
                flagErr = e.message
            }
            KeyLog.write("hud oom protect start pid=$pid running=$running flagErr=$flagErr")
            protectJob = protectScope.launch {
                // 游戏加载的最初几秒 AMS 会把切后台后的 adj 写成 50/100，LMK 紧跟其后；
                // 前 ~5 秒每 150ms 写一次，之后每秒一次，持续约 18 秒（之后交给 PerfMonitor 的伴随循环）。
                val gaps = ArrayList<Long>(44).apply {
                    repeat(30) { add(150L) }
                    repeat(12) { add(1000L) }
                }
                var ok = 0
                try {
                    val first = writeOomAdj(pid, HUD_OOM_ADJ)
                    if (first) ok++
                    KeyLog.write("hud oom protect first=$first")
                    for (g in gaps) {
                        delay(g)
                        if (writeOomAdj(pid, HUD_OOM_ADJ)) ok++
                    }
                    KeyLog.write("hud oom protect adj=$HUD_OOM_ADJ ok=$ok/${gaps.size + 1}")
                } finally {
                    synchronized(protectLock) {
                        protectActive = false
                        protectJob = null
                    }
                }
            }
        }

        /** 回到启动器前台：停止保护，并把之前调低的 adj 恢复成前台默认值。 */
        fun unprotect(ctx: Context) {
            val job: Job?
            synchronized(protectLock) {
                job = protectJob
                protectJob = null
                protectActive = false
            }
            job?.cancel()
            try {
                File(ctx.applicationContext.filesDir, OOM_FLAG).delete()
            } catch (_: Throwable) {
            }
            if (protectedOnce) {
                protectedOnce = false
                val pid = Process.myPid()
                protectScope.launch {
                    if (RootEnhance.activeCached()) writeOomAdj(pid, 0)
                }
            }
        }

        private fun writeOomAdj(pid: Int, adj: Int): Boolean = try {
            synchronized(oomWriteLock) {
                val out = RootEnhance.suOut(
                    "echo $adj > /proc/$pid/oom_score_adj; cat /proc/$pid/oom_score_adj",
                    2_000L,
                ) ?: return false
                val ok = out.lineSequence().map { it.trim() }.any { it.toIntOrNull() == adj }
                if (ok && adj < 0) protectedOnce = true
                ok
            }
        } catch (_: Throwable) {
            false
        }
    }

    private var view: HudView? = null
    private var wm: WindowManager? = null
    private lateinit var lp: WindowManager.LayoutParams
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile
    private var permChecking = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // 服务可能被系统按 START_STICKY 在全新进程里拉起：先初始化 Store，避免 Store.update 崩溃。
        Store.ensureInit(applicationContext)
        KeyLog.init(applicationContext)
        if (!Store.state.value.perfHud || !Store.state.value.rootEnhance) {
            stopSelf()
            return
        }
        running = true
        createChannel()
        try {
            val notif = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFY_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFY_ID, notif)
            }
        } catch (e: Throwable) {
            KeyLog.write("hud foreground fail=${e.message}")
        }
        // 进程若是在游戏运行期间被系统重建的（Activity 不在前台），重新保护本进程，
        // 避免紧接着的 LMK 再把它带走、HUD 又延迟数分钟才回来。
        if (!SessionGuard.launcherResumed && Store.runningOrNull() != null) {
            protectForGame(applicationContext)
        }
        ensureOverlayPermission()
        PerfMonitor.start(applicationContext) { snap ->
            view?.update(FrameGenManager.decorateHud(applicationContext, snap))
        }
        // 二级页里调透明度 / 栏位 / 布局时，HUD 实时跟随（Store.state 是 StateFlow）。
        scope.launch {
            Store.state.collect { s ->
                val dNow = s.effectiveDark(applicationContext)
                view?.applyTheme(dNow, s.pureBlack && dNow, s.fontPath, s.uiScale, s.fontScale, s.perfHudFollowTheme, s.toThemeSpec())
                view?.applySettings(s.perfHudAlpha, s.perfHudItems, s.perfHudLayout)
            }
        }
        // 用户明确关闭增强功能时停掉 HUD（即使 Activity 已退到后台没有重新组合）。
        // 探测瞬时失败（DENIED）不在这里停，避免进程中重建时探测超时把 HUD 撤掉。
        scope.launch {
            RootEnhance.status.collect { st ->
                if (st == RootEnhance.Status.DISABLED) stopSelf()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        // 进程被系统回收后按 START_STICKY 重建（intent 为 null）：设置已关闭就不要再挂。
        if (!Store.state.value.perfHud || !Store.state.value.rootEnhance) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (view == null) ensureOverlayPermission()
        return START_STICKY
    }

    /** 屏幕旋转（如打开竖屏 App）时通知 HUD 重新适配屏幕尺寸。 */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshScreenBounds()
    }

    private fun refreshScreenBounds() {
        val w = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val b = try { w.currentWindowMetrics.bounds } catch (_: Throwable) { null } ?: return
        val sw = b.width()
        val sh = b.height()
        if (sw > 0 && sh > 0) view?.updateScreenSize(sw, sh)
    }

    override fun onDestroy() {
        running = false
        unprotect(applicationContext)
        PerfMonitor.stop()
        scope.cancel()
        main.removeCallbacksAndMessages(null)
        val v = view
        view = null
        if (v != null) {
            try { wm?.removeView(v) } catch (_: Throwable) {}
        }
        super.onDestroy()
    }

    private fun createChannel() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(CHANNEL_ID, "性能监控悬浮窗", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        } catch (_: Throwable) {
        }
    }

    private fun buildNotification(): Notification {
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return b.setSmallIcon(R.drawable.ic_stat_hud)
            .setContentTitle("DroidHand 性能监控")
            .setContentText("悬浮 HUD 正在运行")
            .setOngoing(true)
            .build()
    }

    private fun ensureOverlayPermission() {
        val app = applicationContext
        if (Settings.canDrawOverlays(app)) {
            addOverlayIfNeeded()
            return
        }
        if (permChecking) return
        permChecking = true
        Thread({
            try {
                if (!Settings.canDrawOverlays(app)) {
                    SessionGuard.suOut("appops set ${app.packageName} SYSTEM_ALERT_WINDOW allow")
                }
            } catch (_: Throwable) {
            }
            main.post {
                permChecking = false
                addOverlayIfNeeded()
            }
        }, "droidhand-hud-perm").apply { isDaemon = true }.start()
    }

    private fun addOverlayIfNeeded() {
        if (view != null || !running) return
        val app = applicationContext
        if (!Settings.canDrawOverlays(app)) {
            KeyLog.write("hud overlay permission missing; stop service")
            Store.update { if (it.perfHud) it.copy(perfHud = false) else it }
            stopSelf()
            return
        }
        val w = app.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val metrics = try { w.currentWindowMetrics.bounds } catch (_: Throwable) { null }
        val sw = metrics?.width()?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val sh = metrics?.height()?.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val v = HudView(app, sw, sh) { x, y, side ->
            Store.update { it.copy(perfHudX = x, perfHudY = y, perfHudSide = side) }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "DroidHandPerfHud"
            // 不要在这里指定 screenOrientation：HUD 是全局 TYPE_APPLICATION_OVERLAY 悬浮窗，
            // 设了 SENSOR_LANDSCAPE 会把整个屏幕强制横屏（竖屏 App 会被转横、点击错位）。
            // 不设则跟随当前屏幕方向，HUD 按当前窗口尺寸绘制。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        val s = Store.state.value
        val layout = HudConfig.clampLayout(s.perfHudLayout)
        v.side = when (layout) {
            HudConfig.LAYOUT_H -> 0
            HudConfig.LAYOUT_V -> if (s.perfHudSide == 2) 2 else 1
            else -> s.perfHudSide.coerceIn(0, 2)
        }
        v.configure(s.perfHudAlpha, s.perfHudItems, s.perfHudLayout)
        v.attachWindow(w, params)
        try {
            w.addView(v, params)
            this.wm = w
            this.lp = params
            view = v
            v.restorePosition(s.perfHudX, s.perfHudY)
            KeyLog.write("hud shown side=${v.side} x=${params.x} y=${params.y}")
        } catch (e: Throwable) {
            android.util.Log.w("DroidHandPerfHud", "add overlay failed: ${e.message}")
            KeyLog.write("hud add fail=${e.message}")
            Store.update { if (it.perfHud) it.copy(perfHud = false) else it }
            stopSelf()
        }
    }
}

/** HUD 自绘 View：胶囊横条 / 贴边竖条两种布局，可拖动；支持自动吸附 / 固定横条 / 固定竖条。 */
private class HudView(
    ctx: Context,
    sw: Int,
    sh: Int,
    private val onPositionSaved: (x: Int, y: Int, side: Int) -> Unit,
) : View(ctx) {
    private data class Entry(val id: Int, val label: String, val value: String, val template: String)

    private val density = resources.displayMetrics.density
    /** 竖屏时系统状态栏高度：横条/竖条都要避开状态栏图标。 */
    private val statusBarH: Int = run {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        if (id > 0) resources.getDimensionPixelSize(id) else 0
    }
    private var screenW: Int = sw
    private var screenH: Int = sh
    // 设计稿按 1920×1080 给出；横屏按比例缩放，竖屏按屏宽缩放并保证横条不超出屏幕。
    private var scale: Float = 1f

    // 0.7.0 高对比深色玻璃胶囊：标签亮灰 / 数值近白，任何背景（浅色页面、亮游戏画面）上都清楚。
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Color.argb(235, 196, 202, 210)
    }
    private val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Color.argb(255, 242, 244, 247)
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 12, 14, 18)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(36, 255, 255, 255)
        style = Paint.Style.STROKE
    }
    private val sepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(40, 255, 255, 255)
    }
    private val rowLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(24, 255, 255, 255)
    }
    private var themeReady = false
    private var themeFont: String? = null
    private var uiScale: Float = 1f
    private var fontScale: Float = 1f
    private var followTheme: Boolean = false
    private var bgR = 12
    private var bgG = 14
    private var bgB = 18

    /**
     * HUD 是常驻悬浮层，固定用深色高对比玻璃胶囊（0.7.0 观感）：不随浅色主题变白，
     * 否则在浅色页面/亮画面上字发灰、不直观。字体跟随用户自定义字体，整体等比跟随界面/字体缩放。
     */
    fun applyTheme(
        dark: Boolean, pureBlack: Boolean, fontPath: String?, ui: Float = 1f, fs: Float = 1f,
        followTheme: Boolean = false, spec: ThemeSpec? = null,
    ) {
        val uiNow = ui.coerceIn(0.5f, 2f)
        val fsNow = fs.coerceIn(0.5f, 2f)
        if (themeReady && themeFont == fontPath && uiScale == uiNow && fontScale == fsNow && this.followTheme == followTheme && (!followTheme || true)) {
            // 颜色仍可能随主题色变化：继续更新颜色后返回缩放重排
            applyFollowColors(dark, pureBlack, followTheme, spec)
            invalidate()
            return
        }
        themeReady = true
        themeFont = fontPath
        uiScale = uiNow
        fontScale = fsNow
        this.followTheme = followTheme
        applyScale(computeFitScale() * uiScale * fontScale)
        labelPaint.typeface = loadDroidHandTypeface(context, fontPath, bold = false)
        valuePaint.typeface = loadDroidHandTypeface(context, fontPath, bold = true)
        applyFollowColors(dark, pureBlack, followTheme, spec)
        applyBgColor()
        invalidate()
    }

    private fun applyFollowColors(dark: Boolean, pureBlack: Boolean, follow: Boolean, spec: ThemeSpec?) {
        if (!follow) {
            labelPaint.color = Color.argb(235, 196, 202, 210)
            valuePaint.color = Color.argb(255, 242, 244, 247)
            borderPaint.color = Color.argb(36, 255, 255, 255)
            sepPaint.color = Color.argb(40, 255, 255, 255)
            rowLinePaint.color = Color.argb(24, 255, 255, 255)
            bgR = 12; bgG = 14; bgB = 18
        } else {
            val dh = droidHandColors(dark, pureBlack, spec)
            labelPaint.color = dh.sub.toArgb()
            valuePaint.color = dh.text.toArgb()
            borderPaint.color = dh.divider.toArgb()
            sepPaint.color = dh.divider.toArgb()
            rowLinePaint.color = dh.divider.toArgb()
            bgR = (dh.surface.red * 255).toInt(); bgG = (dh.surface.green * 255).toInt(); bgB = (dh.surface.blue * 255).toInt()
        }
        applyBgColor()
    }
    private val bgRect = RectF()
    private val borderRect = RectF()

    private fun applyScale(s: Float) {
        scale = s
        labelPaint.textSize = 21f * s
        valuePaint.textSize = 25f * s
        borderPaint.strokeWidth = 1f * s
        sepPaint.strokeWidth = 1.5f * s
        rowLinePaint.strokeWidth = 1f * s
    }

    /** 计算当前屏幕方向下合适的缩放：横屏沿用 1920×1080 比例；竖屏按屏宽放大后再收缩到横条能放下的尺寸。 */
    private fun computeFitScale(): Float {
        val base = if (screenW >= screenH) {
            val bw = screenW / 1920f
            val bh = screenH / 1080f
            (if (bh >= bw * 0.92f) bw else bh).coerceIn(0.5f, 2.0f)
        } else {
            (screenW / 1080f).coerceIn(0.5f, 2.0f)
        }
        if (screenW < screenH) {
            val old = scale
            applyScale(base)
            val m = if (side == 0) hMetrics() else vMetrics()
            val maxW = (screenW - 16f).coerceAtLeast(1f)
            if (m[0] > maxW) {
                val fit = base * maxW / m[0].toFloat()
                applyScale(fit)
                return fit
            }
            applyScale(old)
        }
        return base
    }

    /** 屏幕旋转后（竖屏 / 横屏切换）重新适配尺寸并重定位。 */
    fun updateScreenSize(sw: Int, sh: Int) {
        if (sw == screenW && sh == screenH) return
        screenW = sw
        screenH = sh
        applyScale(computeFitScale() * uiScale * fontScale)
        items = rebuildItems()
        requestLayout()
        post { applySavedPosition() }
    }

    private var snap: PerfSnapshot = PerfSnapshot()
    private var alphaPct: Int = HudConfig.ALPHA_DEFAULT
    private var itemMask: Int = HudConfig.ITEMS_ALL
    private var layoutMode: Int = HudConfig.LAYOUT_AUTO
    private var items: List<Entry> = rebuildItems()

    /** 0 横条；1 贴左竖条；2 贴右竖条。 */
    var side: Int = 0
    private var win: WindowManager? = null
    private var wlp: WindowManager.LayoutParams? = null

    private var measuredW = 0
    private var measuredH = 0

    // 拖动状态
    private var dragging = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0

    init {
        val s = Store.state.value
        val dNow = s.effectiveDark(context)
        applyTheme(dNow, s.pureBlack && dNow, s.fontPath, s.uiScale, s.fontScale, s.perfHudFollowTheme, s.toThemeSpec())
    }

    fun attachWindow(w: WindowManager, p: WindowManager.LayoutParams) {
        win = w
        wlp = p
    }

    /** 首次挂窗前的配置（不触发重排）。 */
    fun configure(alpha: Int, mask: Int, layout: Int) {
        alphaPct = HudConfig.clampAlpha(alpha)
        itemMask = HudConfig.effectiveMask(mask)
        layoutMode = HudConfig.clampLayout(layout)
        applyBgColor()
        items = rebuildItems()
    }

    /** 二级页实时修改透明度 / 栏位 / 布局。 */
    fun applySettings(alpha: Int, mask: Int, layout: Int) {
        val na = HudConfig.clampAlpha(alpha)
        val nm = HudConfig.effectiveMask(mask)
        val nl = HudConfig.clampLayout(layout)
        val oldSide = side
        if (nl == HudConfig.LAYOUT_H) side = 0
        else if (nl == HudConfig.LAYOUT_V && side == 0) side = 1
        val layoutChanged = nl != layoutMode || side != oldSide
        val maskChanged = nm != itemMask
        val alphaChanged = na != alphaPct
        if (!layoutChanged && !maskChanged && !alphaChanged) return
        alphaPct = na
        itemMask = nm
        layoutMode = nl
        applyBgColor()
        if (layoutChanged || maskChanged) {
            items = rebuildItems()
            // 竖屏下增减栏位 / 切换横竖条后重新计算缩放，避免横条超出屏幕。
            applyScale(computeFitScale() * uiScale * fontScale)
            items = rebuildItems()
            requestLayout()
            post { repositionAfterResize() }
        }
        invalidate()
    }

    private fun applyBgColor() {
        bgPaint.color = Color.argb(Math.round(alphaPct * 255f / 100f), bgR, bgG, bgB)
    }

    fun update(s: PerfSnapshot) {
        if (s == snap) return
        snap = s
        items = rebuildItems()
        // 数值从 "--" 变成实际读数后文字会变宽；WRAP_CONTENT 窗口需要重新测量才会撑开，
        // 否则最后一项（时间）会被裁在窗口外。
        val m = if (side == 0) hMetrics() else vMetrics()
        if (m[0] != measuredW || m[1] != measuredH) requestLayout()
        invalidate()
    }

    /** CPU / GPU 把占用率与温度合成一个值，如 "67% 45°C"；任一项不可用时只显示可用的部分。 */
    private fun joinValue(main: String, temp: String): String = when {
        temp == "--" -> main
        main == "--" -> temp
        else -> "$main $temp"
    }

    private fun rebuildItems(): List<Entry> {
        // 串流模式：只显示串流相关 6 项，位置/透明度/横竖条沿用现有 HUD 设置。
        if (snap.streaming) {
            val labels = arrayListOf("FPS", "码率", "延迟", "功耗", "电池", snap.remainLabel)
            val values = listOf(snap.fps, snap.bitrate, snap.latency, snap.power, snap.battery, snap.remain)
            val fpsTemplate = if (snap.fps.contains("→")) "120→240" else "120"
            val templates = listOf(fpsTemplate, "999.9 Mbps", "9999ms", "-99.9W", "100%", "12h34m")
            return labels.indices.map { i -> Entry(100 + i, labels[i], values[i], templates[i]) }
        }
        val values = listOf(
            snap.fps,
            joinValue(snap.cpu, snap.temp),
            joinValue(snap.gpu, snap.gpuTemp),
            snap.mem,
            snap.fan,
            snap.power,
            snap.battery,
            snap.remain,
        )
        val out = ArrayList<Entry>(HudConfig.ITEM_COUNT)
        for (i in HudConfig.displayOrder) {
            if (HudConfig.hasItem(itemMask, i)) {
                val label = if (i == 7) snap.remainLabel else HudConfig.itemLabels[i]
                val template = if (i == 0 && snap.fps.contains("→")) "120→240"
                else HudConfig.itemTemplates.getOrElse(i) { values[i] }
                out.add(Entry(i, label, values[i], template))
            }
        }
        return out
    }

    private fun hPad() = 28f * scale
    private fun vPadX() = 18f * scale
    private fun vPadY() = 12f * scale
    private fun kvGap() = 9f * scale
    private fun itemGap() = 12f * scale
    private fun sepGap() = 6f * scale
    private fun barH() = 58f * scale
    private fun vRowH() = 40f * scale

    /** 固定按最宽值估算宽度，避免读数每秒变化导致 HUD 宽度抖动；模板已存进 Entry。 */
    private fun itemTextWidth(e: Entry): Float {
        val lw = labelPaint.measureText(e.label)
        val vw = maxOf(valuePaint.measureText(e.value), valuePaint.measureText(e.template))
        return lw + kvGap() + vw
    }

    private fun hMetrics(): IntArray {
        var total = hPad() * 2f
        items.forEach { e ->
            total += itemTextWidth(e)
        }
        val n = items.size
        total += (itemGap() + sepGap() * 2f) * (n - 1).coerceAtLeast(0)
        return intArrayOf(Math.ceil(total.toDouble()).toInt(), Math.ceil(barH().toDouble()).toInt())
    }

    private fun vMetrics(): IntArray {
        var maxw = 0f
        items.forEach { e ->
            val w = itemTextWidth(e)
            if (w > maxw) maxw = w
        }
        val w = Math.ceil((maxw + vPadX() * 2f + 26f * scale).toDouble()).toInt()
        val h = Math.ceil((vRowH() * items.size + vPadY() * 2f).toDouble()).toInt()
        return intArrayOf(w, h)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val m = if (side == 0) hMetrics() else vMetrics()
        measuredW = m[0]
        measuredH = m[1]
        setMeasuredDimension(measuredW, measuredH)
    }

    private var savedX = -1
    private var savedY = -1

    fun restorePosition(sx: Int, sy: Int) {
        savedX = sx
        savedY = sy
        applySavedPosition()
    }

    /** 按保存的位置摆放到当前屏幕；竖屏时横条改为水平居中贴顶，避免被屏幕右边裁掉。 */
    private fun applySavedPosition() {
        val m = if (side == 0) hMetrics() else vMetrics()
        val w = m[0]
        val h = m[1]
        val portrait = screenW < screenH
        var x = savedX
        var y = savedY
        if (portrait && side == 0) {
            x = (screenW - w) / 2
            y = statusBarH + (10f * scale).toInt()
        } else {
            if (x < 0 && y < 0) {
                x = (screenW - w) / 2
                y = (24f * scale).toInt()
            }
            // 自动吸附模式下竖条贴边；固定布局允许任意位置。
            if (layoutMode == HudConfig.LAYOUT_AUTO) {
                when (side) {
                    1 -> x = 0
                    2 -> x = screenW - w
                }
            }
        }
        x = x.coerceIn(0, (screenW - w).coerceAtLeast(0))
        val minY = if (portrait) statusBarH else 0
        y = y.coerceIn(minY, (screenH - h).coerceAtLeast(minY))
        val p = wlp ?: return
        p.x = x
        p.y = y
        win?.let { try { it.updateViewLayout(this, p) } catch (_: Throwable) {} }
        requestLayout()
        invalidate()
    }

    private fun repositionAfterResize() {
        val p = wlp ?: return
        val m = if (side == 0) hMetrics() else vMetrics()
        val nw = m[0]
        val nh = m[1]
        if (layoutMode == HudConfig.LAYOUT_AUTO) {
            when (side) {
                1 -> p.x = 0
                2 -> p.x = screenW - nw
                else -> p.x = p.x.coerceIn(0, (screenW - nw).coerceAtLeast(0))
            }
        } else {
            p.x = p.x.coerceIn(0, (screenW - nw).coerceAtLeast(0))
        }
        p.y = p.y.coerceIn(0, (screenH - nh).coerceAtLeast(0))
        win?.let { try { it.updateViewLayout(this, p) } catch (_: Throwable) {} }
        // 切换布局/栏位后朝向和贴边位置可能变了；写回 Store，重启后仍能还原。
        onPositionSaved(p.x, p.y, side)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        bgRect.set(0f, 0f, w, h)
        borderRect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f)
        if (side == 0) {
            val r = h / 2f
            canvas.drawRoundRect(bgRect, r, r, bgPaint)
            canvas.drawRoundRect(borderRect, r, r, borderPaint)
            val cy = h / 2f
            var cx = hPad()
            val n = items.size
            items.forEachIndexed { i, e ->
                val slotW = itemTextWidth(e)
                val lw = maxOf(
                    labelPaint.measureText(e.label),
                    labelPaint.measureText(
                        if (e.id == 7) HudConfig.TIME_LABEL_NONE else HudConfig.itemLabels.getOrElse(e.id) { e.label }
                    ),
                )
                val base = cy - (labelPaint.descent() + labelPaint.ascent()) / 2f
                canvas.drawText(e.label, cx, base, labelPaint)
                val vbase = cy - (valuePaint.descent() + valuePaint.ascent()) / 2f
                canvas.drawText(e.value, cx + lw + kvGap(), vbase, valuePaint)
                // 按预留宽度推进（与 hMetrics 同一口径），避免余量全堆到最右端。
                cx += slotW
                if (i < n - 1) {
                    val lx = cx + itemGap() + sepGap()
                    canvas.drawLine(lx, cy - 11f * scale, lx, cy + 11f * scale, sepPaint)
                    cx += itemGap() + sepGap() * 2f
                }
            }
        } else {
            val r = 16f * scale
            canvas.drawRoundRect(bgRect, r, r, bgPaint)
            canvas.drawRoundRect(borderRect, r, r, borderPaint)
            val n = items.size
            items.forEachIndexed { i, e ->
                val cy = vPadY() + vRowH() * i + vRowH() / 2f
                if (i > 0) {
                    val yy = vPadY() + vRowH() * i
                    canvas.drawLine(vPadX(), yy, w - vPadX(), yy, rowLinePaint)
                }
                val lbase = cy - (labelPaint.descent() + labelPaint.ascent()) / 2f
                canvas.drawText(e.label, vPadX(), lbase, labelPaint)
                val vbase = cy - (valuePaint.descent() + valuePaint.ascent()) / 2f
                canvas.drawText(e.value, w - vPadX() - valuePaint.measureText(e.value), vbase, valuePaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                downRawX = event.rawX
                downRawY = event.rawY
                startX = wlp?.x ?: 0
                startY = wlp?.y ?: 0
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return true
                val p = wlp ?: return true
                val dx = (event.rawX - downRawX).toInt()
                val dy = (event.rawY - downRawY).toInt()
                val w = measuredW
                val h = measuredH
                p.x = (startX + dx).coerceIn(-w / 2, screenW - w / 2)
                p.y = (startY + dy).coerceIn(0, (screenH - h).coerceAtLeast(0))
                win?.let { try { it.updateViewLayout(this, p) } catch (_: Throwable) {} }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return true
                dragging = false
                finishDrag()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun finishDrag() {
        val p = wlp ?: return
        val w = measuredW
        val h = measuredH
        val edge = (64f * scale)
        val cx = p.x + w / 2f
        val nearLeft = p.x <= edge
        val nearRight = screenW - (p.x + w) <= edge
        var newSide = side
        if (layoutMode == HudConfig.LAYOUT_AUTO) {
            if (side == 0) {
                if (nearLeft && !nearRight) newSide = 1
                else if (nearRight && !nearLeft) newSide = 2
                else if (cx <= edge) newSide = 1
                else if (screenW - cx <= edge) newSide = 2
            } else {
                // 朝屏幕中间拖走 → 恢复横条
                val sideEdgeDist = if (side == 1) p.x else screenW - (p.x + w)
                if (sideEdgeDist > edge * 2f) newSide = 0
            }
        }
        if (newSide != side) {
            side = newSide
            requestLayout()
            post {
                val m = if (side == 0) hMetrics() else vMetrics()
                val nw = m[0]
                val nh = m[1]
                when (side) {
                    1 -> { p.x = 0; p.y = p.y.coerceIn(0, (screenH - nh).coerceAtLeast(0)) }
                    2 -> { p.x = screenW - nw; p.y = p.y.coerceIn(0, (screenH - nh).coerceAtLeast(0)) }
                    else -> {
                        p.x = (p.x).coerceIn(0, (screenW - nw).coerceAtLeast(0))
                        p.y = p.y.coerceIn(0, (screenH - nh).coerceAtLeast(0))
                    }
                }
                win?.let { try { it.updateViewLayout(this, p) } catch (_: Throwable) {} }
                savedX = p.x; savedY = p.y
                onPositionSaved(p.x, p.y, side)
                invalidate()
            }
        } else {
            val wNow = measuredW
            val hNow = measuredH
            if (layoutMode == HudConfig.LAYOUT_AUTO) {
                when (side) {
                    1 -> p.x = 0
                    2 -> p.x = screenW - wNow
                    else -> p.x = p.x.coerceIn(0, (screenW - wNow).coerceAtLeast(0))
                }
            } else {
                // 固定布局：不自动吸附，只夹回屏幕内
                p.x = p.x.coerceIn(0, (screenW - wNow).coerceAtLeast(0))
            }
            p.y = p.y.coerceIn(0, (screenH - hNow).coerceAtLeast(0))
            win?.let { try { it.updateViewLayout(this, p) } catch (_: Throwable) {} }
            savedX = p.x; savedY = p.y
            onPositionSaved(p.x, p.y, side)
        }
    }
}
