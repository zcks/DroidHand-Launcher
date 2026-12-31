package app.droidhand.launcher.ui

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.ui.graphics.toArgb
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.ScanLog
import app.droidhand.launcher.data.FirstFrameProbe
import app.droidhand.launcher.data.PrivilegeKind
import app.droidhand.launcher.data.RootEnhance
import app.droidhand.launcher.data.SessionGuard
import app.droidhand.launcher.data.StreamState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.min

/** 系统级启动遮罩要画的内容（与 ui/LaunchOverlay.kt 的 1920×1080 设计稿同一套尺寸）。 */
data class LaunchCoverSpec(
    val name: String,
    val cover: String?,
    val hostLabel: String,
    val cancelHint: String,
    val dark: Boolean,
    val pureBlack: Boolean = false,
    val uiScale: Float = 1f,
    val fontScale: Float = 1f,
    val themeSpec: ThemeSpec? = null,
    /** 启动遮罩外观（来自主题设置）。 */
    val launchBgMode: Int = 0,
    val launchRadius: Int = 24,
    val launchName: Boolean = true,
    val launchHost: Boolean = true,
    val launchCancel: Boolean = true,
    val launchRing: Boolean = true,
    val launchBlur: Int = 10,
)

/**
 * 系统级启动遮罩：用 TYPE_APPLICATION_OVERLAY 盖在宿主（Peanuts / Banana / Eden）之上，
 * 把宿主自己的启动封面、着色器准备页、黑窗统统盖住，直到游戏首帧或宿主回到需要用户操作的页面。
 *
 * 本应用为 Root 版：首次启动后用 root 给自己授 SYSTEM_ALERT_WINDOW（appops），拿不到权限时
 * [show] 返回 false，调用方回退到原来画在启动器窗口里的 [LaunchOverlay]。
 */

object LaunchCover {
    private const val TAG = "DroidHandLaunchCover"
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var overlayView: LaunchCoverView? = null
    private var overlayWm: WindowManager? = null
    private var watchJob: Job? = null
    @Volatile
    private var rootProc: Process? = null
    @Volatile
    private var bgPid: Int = 0
    private var generation = 0

    /** 首次帧标记与 Peanuts 自己的 StartCover.tail 判据一致（GameActivity.java）。 */
    private const val FIRST_FRAME_RE = "\\[nvn\\] frame |\\[longframe\\]|window frame rate|\\[vk\\] fps: "

    /** 进程启动后异步给自己打开悬浮窗权限（root 可用时）；已授权时不做事。 */
    fun ensurePermission(ctx: Context) {
        val app = ctx.applicationContext
        if (Settings.canDrawOverlays(app)) return
        scope.launch {
            try {
                if (!Settings.canDrawOverlays(app)) {
                    SessionGuard.suOut("appops set ${app.packageName} SYSTEM_ALERT_WINDOW allow")
                }
            } catch (_: Throwable) {
            }
        }
    }

    /** 增加系统级遮罩。必须主线程调用；没有悬浮窗权限/添加失败返回 false。 */
    fun show(ctx: Context, spec: LaunchCoverSpec, onCancel: () -> Unit): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) return false
        val app = ctx.applicationContext
        if (!Settings.canDrawOverlays(app)) return false
        dismissInternal()
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        val view = LaunchCoverView(app, spec, onCancel)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_FULLSCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "DroidHandLaunchCover"
            // 宿主和本启动器都是 sensorLandscape；不显式指定的话 overlay 窗口在竖屏设备上
            // 会把整个显示转成竖屏（实测 redroid 就是这样）。跟随传感器横向。
            screenOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        return try {
            wm.addView(view, lp)
            generation += 1
            overlayWm = wm
            overlayView = view
            view.post { if (overlayView === view) { view.requestFocus() } }
            log(app, "cover 系统悬浮遮罩已显示：${spec.name} -> ${spec.hostLabel}")
            true
        } catch (e: Exception) {
            android.util.Log.w(TAG, "add overlay failed: ${e.message}")
            log(app, "cover 系统悬浮遮罩添加失败：${e.message}")
            false
        }
    }

    /**
     * 等游戏第一帧，然后撤掉遮罩。
     * - LOG（Peanuts / Banana）：轮询宿主游戏日志里的首帧标记与顶层 Activity；
     * - SURFACE（Eden 等模拟器）：轮询 SurfaceFlinger 的 EmulationActivity SurfaceView(BLAST) 图层，
     *   有非 0 帧时间即视为游戏已出帧；
     * - 顶层变成宿主自己的主页 / 谁在玩（需要用户操作）时立刻撤，别把人挡在外面；
     * - 超时还没首帧也撤，让宿主自己的界面/错误提示露出来。
     */
    fun watch(
        ctx: Context,
        packages: List<String>,
        titleId: String?,
        probe: FirstFrameProbe = FirstFrameProbe.LOG,
    ) {
        val gen = generation
        val pkg = packages.firstOrNull()
        if (pkg == null) {
            // 没有可监测的包名：别让遮罩永久盖着，主线程兜底撤掉（generation 变了说明已被新遮罩顶替）。
            main.post { if (generation == gen) dismissInternal() }
            return
        }
        watchJob?.cancel()
        try { rootProc?.destroy() } catch (_: Exception) {}
        rootProc = null
        killBackground()
        val timeoutMs = if (probe == FirstFrameProbe.SURFACE) 25_000L else 15_000L
        val timeoutSec = timeoutMs / 1000L
        val startSec = System.currentTimeMillis() / 1000
        val script = buildWatchScript(pkg, titleId, startSec, probe, timeoutMs)
        watchJob = scope.launch {
            var proc: Process? = null
            var sawProc = false
            var pid = 0
            var scriptFile: File? = null
            var outFile: File? = null
            try {
                if (RootEnhance.backendNow() == PrivilegeKind.PSERVER) {
                    val dir = ctx.filesDir.also { runCatching { it.mkdirs() } }
                    scriptFile = File(dir, "cover_${gen}.sh")
                    outFile = File(dir, "cover_${gen}.out")
                    pid = RootEnhance.launchBackground(script, scriptFile, outFile, 5_000L) ?: 0
                    if (pid <= 0) {
                        log(ctx, "cover 无可用特权后端，${timeoutSec}s 后兜底撤遮罩")
                        kotlinx.coroutines.delay(timeoutMs)
                        main.post { if (generation == gen) dismissInternal() }
                        return@launch
                    }
                    bgPid = pid
                    sawProc = true
                    log(ctx, "cover 开始等首帧 pkg=$pkg tid=${titleId ?: "-"}")
                    RandomAccessFile(outFile, "r").use { raf ->
                        var pos = 0L
                        var partial = ""
                        while (isActive) {
                            val len = raf.length()
                            if (len > pos) {
                                raf.seek(pos)
                                val n = (len - pos).coerceAtMost(64 * 1024L).toInt()
                                val buf = ByteArray(n)
                                raf.readFully(buf)
                                pos += n
                                partial += String(buf, Charsets.UTF_8)
                                var done = false
                                while (true) {
                                    val nl = partial.indexOf('\n')
                                    if (nl < 0) break
                                    val line = partial.substring(0, nl).trimEnd('\r')
                                    partial = partial.substring(nl + 1)
                                    when {
                                        line == "FRAME" || line == "TIMEOUT" -> {
                                            log(ctx, if (line == "FRAME") "cover 首帧到达，撤遮罩" else "cover ${timeoutSec}s 未等到首帧，撤遮罩")
                                            main.post { if (generation == gen) dismissInternal() }
                                            done = true
                                        }
                                        line.startsWith("TOP:") -> {
                                            val comp = parseComponent(line.removePrefix("TOP:"))
                                            if (comp != null) {
                                                val (p, act) = comp
                                                if (p == pkg && isFallbackActivity(act)) {
                                                    log(ctx, "cover 宿主回到 $act，撤遮罩让用户操作")
                                                    main.post { if (generation == gen) dismissInternal() }
                                                    done = true
                                                }
                                            }
                                        }
                                    }
                                    if (done) break
                                }
                                if (done) break
                            }
                            kotlinx.coroutines.delay(160)
                        }
                    }
                } else {
                    proc = execSu(script)
                    if (proc == null) {
                        log(ctx, "cover 无 root shell，${timeoutSec}s 后兜底撤遮罩")
                        kotlinx.coroutines.delay(timeoutMs)
                        main.post { if (generation == gen) dismissInternal() }
                        return@launch
                    }
                    log(ctx, "cover 开始等首帧 pkg=$pkg tid=${titleId ?: "-"}")
                    sawProc = true
                    rootProc = proc
                    proc.inputStream.bufferedReader().use { reader ->
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            when {
                                line == "FRAME" || line == "TIMEOUT" -> {
                                    log(ctx, if (line == "FRAME") "cover 首帧到达，撤遮罩" else "cover ${timeoutSec}s 未等到首帧，撤遮罩")
                                    main.post { if (generation == gen) dismissInternal() }
                                    break
                                }
                                line.startsWith("TOP:") -> {
                                    val comp = parseComponent(line.removePrefix("TOP:")) ?: continue
                                    val (p, act) = comp
                                    if (p == pkg) {
                                        // 宿主回到自己的主页/选人页（需要用户操作）→ 让路；
                                        // GameActivity（含它自己的 StartCover / PrepareCover）继续盖到首帧。
                                        if (isFallbackActivity(act)) {
                                            log(ctx, "cover 宿主回到 $act，撤遮罩让用户操作")
                                            main.post { if (generation == gen) dismissInternal() }
                                            break
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                if (!sawProc) {
                    try {
                        log(ctx, "cover 轮询异常，${timeoutSec}s 后兜底撤遮罩")
                        kotlinx.coroutines.delay(timeoutMs)
                        main.post { if (generation == gen) dismissInternal() }
                    } catch (_: Throwable) {
                    }
                }
            } finally {
                try { proc?.destroy() } catch (_: Exception) {}
                if (rootProc === proc) rootProc = null
                if (pid > 0) {
                    RootEnhance.killBackground(pid)
                    if (bgPid == pid) bgPid = 0
                }
                scriptFile?.let { runCatching { it.delete() } }
                outFile?.let { runCatching { it.delete() } }
            }
            // proc 启动后若直接 EOF 或异常退出（没读到 FRAME/TIMEOUT/宿主主页），也要兜底撤遮罩；
            // 被新遮罩/取消而结束的协程 isActive=false，不误撤新遮罩。
            if (isActive) main.post { if (generation == gen) dismissInternal() }
        }
    }

    /**
     * Moonlight 串流启动：等 com.limelight.Game 到前台后撤遮罩。
     * 优先用无障碍窗口状态；无障碍没连接时退回 root dumpsys 轮询；超时也撤，免得挡住用户。
     */
    fun watchStream(ctx: Context, packages: List<String>, timeoutMs: Long = 15_000L) {
        val gen = generation
        // 空列表没有可等的前台包：先于取消旧任务处理，主线程兜底撤掉本次遮罩。
        if (packages.isEmpty()) {
            main.post { if (generation == gen) dismissInternal() }
            return
        }
        watchJob?.cancel()
        try { rootProc?.destroy() } catch (_: Exception) {}
        rootProc = null
        killBackground()
        watchJob = scope.launch {
            val deadline = System.currentTimeMillis() + timeoutMs
            var trampolineSince = 0L
            while (isActive && System.currentTimeMillis() < deadline) {
                val pkg = StreamState.foregroundPkg
                val cls = StreamState.foregroundClass
                val top = if (StreamState.accessibilityAlive) {
                    StreamState.isMoonlightGame(packages)
                } else {
                    val out = SessionGuard.suOut(
                        "dumpsys window 2>/dev/null | grep -m2 -E 'mCurrentFocus|mFocusedApp'", 1_500L
                    ).orEmpty()
                    packages.any { out.contains("$it/") } && out.contains("com.limelight.Game")
                }
                if (top) {
                    // 让 Moonlight 自己的连接/首帧画面先出来一点，再撤封面。
                    delay(450)
                    main.post { if (generation == gen) dismissInternal() }
                    return@launch
                }
                // Moonlight 弹出确认框 / 停在 ShortcutTrampoline 超过 1.2 秒：撤遮罩，别挡住它的提示。
                val onTrampoline = if (StreamState.accessibilityAlive) {
                    pkg in packages && cls?.contains("ShortcutTrampoline") == true
                } else {
                    false
                }
                if (onTrampoline) {
                    if (trampolineSince == 0L) trampolineSince = System.currentTimeMillis()
                    else if (System.currentTimeMillis() - trampolineSince > 1_200L) {
                        main.post { if (generation == gen) dismissInternal() }
                        return@launch
                    }
                } else {
                    trampolineSince = 0L
                }
                delay(if (StreamState.accessibilityAlive) 120 else 400)
            }
            main.post { if (generation == gen) dismissInternal() }
        }
    }

    /** 收掉遮罩（主线程；可从任意线程调用）。 */
    fun dismiss() {
        if (Looper.myLooper() == Looper.getMainLooper()) dismissInternal()
        else main.post { dismissInternal() }
    }

    private fun dismissInternal() {
        generation += 1
        watchJob?.cancel()
        watchJob = null
        try { rootProc?.destroy() } catch (_: Exception) {}
        rootProc = null
        killBackground()
        val v = overlayView
        val wm = overlayWm
        overlayView = null
        overlayWm = null
        if (v != null && wm != null) {
            try { wm.removeView(v) } catch (_: Exception) {}
        }
    }

    private fun execSu(script: String): Process? = RootEnhance.spawn(script)

    private fun killBackground() {
        val pid = bgPid
        bgPid = 0
        if (pid > 0) {
            Thread({ RootEnhance.killBackground(pid) }, "droidhand-cover-kill").apply { isDaemon = true }.start()
        }
    }

    private val COMPONENT_RE = Regex("""([A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+)/([A-Za-z0-9_.$]+)""")

    private fun parseComponent(line: String): Pair<String, String>? {
        val m = COMPONENT_RE.find(line) ?: return null
        val p = m.groupValues[1]
        var act = m.groupValues[2]
        if (act.startsWith(".")) act = p + act
        return p to act
    }

    /** 宿主要用户自己操作页面（主页 Prepare / Who's playing?）时不能再盖着。 */
    private fun isFallbackActivity(act: String): Boolean =
        act.endsWith(".MainActivity") || act.endsWith("MainActivity") ||
            act.contains("WhoPlaysActivity")

    private fun log(ctx: Context, msg: String) {
        try {
            ScanLog.write(ctx.applicationContext, "cover", msg)
        } catch (_: Throwable) {
        }
    }

    private fun buildWatchScript(
        pkg: String,
        titleId: String?,
        startSec: Long,
        probe: FirstFrameProbe,
        timeoutMs: Long,
    ): String {
        val safePkg = pkg.filter { it.isLetterOrDigit() || it == '.' || it == '_' }
        val safeTid = titleId?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotEmpty() } ?: ""
        val from = startSec - 2
        val maxIters = (timeoutMs / 200L).coerceAtLeast(20L)
        val mode = if (probe == FirstFrameProbe.SURFACE) "surface" else "log"
        // Kotlin 普通字符串里用 \$ 输出字面的 shell $；不要改成 raw string（会直接插值）。
        return "PKG='$safePkg'\n" +
            "TID='$safeTid'\n" +
            "PROBE='$mode'\n" +
            "MAX=$maxIters\n" +
            "LOGDIR=\"/storage/emulated/0/Android/data/\$PKG/files/logs\"\n" +
            "[ -d \"\$LOGDIR\" ] || LOGDIR=\"/sdcard/Android/data/\$PKG/files/logs\"\n" +
            "START=$from\n" +
            "i=0\n" +
            "while [ \$i -lt \$MAX ]; do\n" +
            "  if [ \"\$PROBE\" = \"surface\" ]; then\n" +
            "    L=\$(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F 'SurfaceView[' | grep -F \"\$PKG\" | grep -F '(BLAST)' | head -n 1)\n" +
            "    if [ -n \"\$L\" ] && dumpsys SurfaceFlinger --latency \"\$L\" 2>/dev/null | tail -n +2 | grep -qE '^[1-9]'; then\n" +
            "      echo FRAME; exit 0\n" +
            "    fi\n" +
            "  else\n" +
            "    f=\"\"\n" +
            "    if [ -n \"\$TID\" ]; then\n" +
            "      for g in \$(ls -t \"\$LOGDIR/\$TID\"-*.log \"\$LOGDIR/\$(echo \"\$TID\" | tr A-Z a-z)\"-*.log \"\$LOGDIR/\$(echo \"\$TID\" | tr a-z A-Z)\"-*.log 2>/dev/null | head -n 8); do\n" +
            "        ts=\$(stat -c %Y \"\$g\" 2>/dev/null)\n" +
            "        [ \"\${ts:-0}\" -ge \"\$START\" ] && { f=\"\$g\"; break; }\n" +
            "      done\n" +
            "    else\n" +
            "      for g in \$(ls -t \"\$LOGDIR\"/*.log 2>/dev/null | head -n 8); do\n" +
            "        ts=\$(stat -c %Y \"\$g\" 2>/dev/null)\n" +
            "        [ \"\${ts:-0}\" -ge \"\$START\" ] && { f=\"\$g\"; break; }\n" +
            "      done\n" +
            "    fi\n" +
            "    if [ -n \"\$f\" ] && tail -c 262144 \"\$f\" 2>/dev/null | grep -qE '$FIRST_FRAME_RE'; then\n" +
            "      echo FRAME; exit 0\n" +
            "    fi\n" +
            "  fi\n" +
            "  if [ \$((i % 3)) -eq 0 ]; then\n" +
            "    t=\$(dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity=|mResumedActivity:' | tr -d '\\r')\n" +
            "    [ -n \"\$t\" ] && echo \"TOP:\$t\"\n" +
            "  fi\n" +
            "  i=\$((i+1))\n" +
            "  sleep 0.2\n" +
            "done\n" +
            "echo TIMEOUT\n"
    }
}

/** 系统遮罩自己画的界面；尺寸全按 1920×1080 设计稿缩放，和 [LaunchOverlay] 保持一致。 */
private class LaunchCoverView(
    ctx: Context,
    private val spec: LaunchCoverSpec,
    private val onCancel: () -> Unit,
) : View(ctx) {
    private val dhColors = droidHandColors(spec.dark, spec.pureBlack, spec.themeSpec)
    private val bgColor = dhColors.bg.toArgb()
    private val surfaceColor = dhColors.surface.toArgb()
    private val textColor = dhColors.text.toArgb()
    private val subColor = dhColors.sub.toArgb()
    private val titleColor = dhColors.title.toArgb()
    private val fontPath: String? = Store.state.value.fontPath

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mediumTypeface = loadDroidHandTypeface(ctx, fontPath, bold = false)
    private val demiboldTypeface = loadDroidHandTypeface(ctx, fontPath, bold = true)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = mediumTypeface
    }
    private val hintRect = RectF()
    private val coverRect = RectF()
    private val barRect = RectF()
    private val srcRect = Rect()
    private val coverClipPath = Path()
    private val barClipPath = Path()
    private var barShader: LinearGradient? = null
    private var barShaderSeg = -1f
    private val barMatrix = android.graphics.Matrix()
    private var coverBitmap: Bitmap? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(Color.TRANSPARENT)
        val src = spec.cover
        if (!src.isNullOrBlank()) {
            Thread {
                val bmp = loadCover(context, src)
                if (bmp != null) post {
                    coverBitmap = bmp
                    invalidate()
                }
            }.start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // overlay 不属于 Activity，宿主全屏时系统栏不会自动藏；自己隐藏状态栏/导航栏。
        @Suppress("DEPRECATION")
        systemUiVisibility = SYSTEM_UI_FLAG_LAYOUT_STABLE or
            SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            SYSTEM_UI_FLAG_FULLSCREEN or
            SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowInsetsController?.apply {
                hide(WindowInsets.Type.systemBars())
                systemBarsBehavior =
                    android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        requestFocus()
        invalidate()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_B, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_ESCAPE -> onCancel()
            }
        }
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean = true

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN && hintRect.contains(event.x, event.y)) {
            onCancel()
        }
        return true
    }

    private fun loadCover(ctx: Context, src: String): Bitmap? {
        return try {
            if (src.startsWith("/") || src.startsWith("file://")) {
                val f = if (src.startsWith("file://")) File(Uri.parse(src).path ?: src) else File(src)
                if (!f.isFile) return null
                val o = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(f.absolutePath, o)
            } else if (src.startsWith("content://")) {
                ctx.contentResolver.openInputStream(Uri.parse(src))?.use {
                    BitmapFactory.decodeStream(it)
                }
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // 与主界面同一套 1920×1080 缩放口径：16:9 附近按宽度，避免 1025 高窗口被缩成 0.949；
        val byWidth = w / 1920f
        val byHeight = h / 1080f
        val base = if (byHeight >= byWidth * 0.92f) byWidth else byHeight
        val s = base * spec.uiScale
        val fs = s * spec.fontScale

        // 启动遮罩背景：封面模糊 / 深色玻璃 / 跟随主题 / 纯色
        canvas.drawColor(when (spec.launchBgMode) {
            1 -> surfaceColor
            else -> bgColor
        })
        if (spec.launchBgMode == 0) {
            val bmpBg = coverBitmap
            if (bmpBg != null) {
                val sc = maxOf(w / bmpBg.width.toFloat(), h / bmpBg.height.toFloat())
                val dw = bmpBg.width * sc
                val dh = bmpBg.height * sc
                paint.alpha = 120
                paint.colorFilter = null
                canvas.drawBitmap(bmpBg, (w - dw) / 2f, (h - dh) / 2f, null)
                paint.alpha = 255
            }
            paint.color = Color.argb(if (spec.launchBgMode == 0) 140 else 0, 0, 0, 0)
            canvas.drawRect(0f, 0f, w, h, paint)
        }

        val coverSide = 260f * s
        val radius = spec.launchRadius.coerceIn(0, 40) * s
        val nameSize = 40f * fs
        val hostSize = 22f * fs
        val hintSize = 19f * fs
        val barW = 720f * s
        val barH = 12f * s

        fun heightOf(size: Float): Float {
            textPaint.textSize = size
            val fm = textPaint.fontMetrics
            return fm.descent - fm.ascent
        }

        val nameBlock = if (spec.launchName) heightOf(nameSize) + 14f * s else 0f
        val hostBlock = if (spec.launchHost) heightOf(hostSize) + 34f * s else 0f
        val ringBlock = if (spec.launchRing) (24f * s + barH + 28f * s) else 0f
        val hintBlock = if (spec.launchCancel) heightOf(hintSize) else 0f
        val total = coverSide + 40f * s + nameBlock + hostBlock + ringBlock + hintBlock
        var y = (h - total) / 2f

        // 封面（无图时画前两个字符）
        val left = (w - coverSide) / 2f
        coverRect.set(left, y, left + coverSide, y + coverSide)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = surfaceColor
        canvas.drawRoundRect(coverRect, radius, radius, paint)
        val bmp = coverBitmap
        if (bmp != null) {
            coverClipPath.reset()
            coverClipPath.addRoundRect(coverRect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(coverClipPath)
            val bw = bmp.width.toFloat()
            val bh = bmp.height.toFloat()
            val scale = maxOf(coverSide / bw, coverSide / bh)
            val sw = coverSide / scale
            val sh = coverSide / scale
            srcRect.set(
                ((bw - sw) / 2f).toInt(), ((bh - sh) / 2f).toInt(),
                ((bw + sw) / 2f).toInt(), ((bh + sh) / 2f).toInt(),
            )
            canvas.drawBitmap(bmp, srcRect, coverRect, paint)
            canvas.restore()
        } else {
            val label = coverLabel(spec.name)
            textPaint.typeface = demiboldTypeface
            textPaint.textSize = 92f * fs
            textPaint.color = textColor
            textPaint.textAlign = Paint.Align.CENTER
            val fm = textPaint.fontMetrics
            val cy = coverRect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, coverRect.centerX(), cy, textPaint)
        }
        y += coverSide + 40f * s

        // 标题
        textPaint.typeface = demiboldTypeface
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = nameSize
        textPaint.color = textColor
        var fm = textPaint.fontMetrics
        if (spec.launchName) {
            val name = TextUtils.ellipsize(
                spec.name, textPaint, w * 0.86f, TextUtils.TruncateAt.END,
            ).toString()
            canvas.drawText(name, w / 2f, y - fm.ascent, textPaint)
            y += (fm.descent - fm.ascent) + 14f * s
        }

        // 正在启动 · 宿主
        textPaint.typeface = mediumTypeface
        textPaint.textSize = hostSize
        textPaint.color = subColor
        fm = textPaint.fontMetrics
        if (spec.launchHost) {
            canvas.drawText("正在启动 · ${spec.hostLabel}", w / 2f, y - fm.ascent, textPaint)
            y += (fm.descent - fm.ascent) + 34f * s
        }

        // 扫动条（与 LaunchOverlay.SweepBar 同款 1.4s 周期）
        if (spec.launchRing) {
            y += 24f * s
            val barLeft = (w - barW) / 2f
            val barTop = y
            barRect.set(barLeft, barTop, barLeft + barW, barTop + barH)
            val r = barH / 2f
            paint.color = Color.argb(46, Color.red(titleColor), Color.green(titleColor), Color.blue(titleColor))
            canvas.drawRoundRect(barRect, r, r, paint)
            val seg = barW * 0.38f
            val t = (SystemClock.uptimeMillis() % 1400L) / 1400f
            val x = (barW + seg) * t - seg
            barClipPath.reset()
            barClipPath.addRoundRect(barRect, r, r, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(barClipPath)
            if (barShader == null || barShaderSeg != seg) {
                barShaderSeg = seg
                barShader = LinearGradient(
                    0f, 0f, seg, 0f,
                    intArrayOf(Color.TRANSPARENT, titleColor, Color.TRANSPARENT),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
                )
            }
            barMatrix.setTranslate(barLeft + x, 0f)
            barShader?.setLocalMatrix(barMatrix)
            paint.shader = barShader
            canvas.drawRect(barLeft + x, barTop, barLeft + x + seg, barTop + barH, paint)
            paint.shader = null
            canvas.restore()
            y += barH + 28f * s
        }

        // 取消/关闭提示
        if (spec.launchCancel) {
            textPaint.typeface = mediumTypeface
            textPaint.textSize = hintSize
            textPaint.color = subColor
            fm = textPaint.fontMetrics
            val hint = spec.cancelHint
            canvas.drawText(hint, w / 2f, y - fm.ascent, textPaint)
            val hintW = textPaint.measureText(hint)
            val hintH = fm.descent - fm.ascent
            hintRect.set(
                w / 2f - hintW / 2f - 24f * s, y - 12f * s,
                w / 2f + hintW / 2f + 24f * s, y + hintH + 12f * s,
            )
        }

        if (isAttachedToWindow) postInvalidateOnAnimation()
    }

    private fun coverLabel(name: String): String {
        val s = name.substringBefore('[').substringBefore('(').trim().trim('-', '·', ':', '_')
        val t = s.ifEmpty { name.trim() }.ifEmpty { "?" }
        return t.take(2)
    }
}
