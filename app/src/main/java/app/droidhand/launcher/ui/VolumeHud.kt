package app.droidhand.launcher.ui

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings as SysSettings
import android.text.TextPaint
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.effectiveDark
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 媒体音量键统一入口（无障碍全局拦截 + 启动器 Activity 兜底）。
 * 直接调整 STREAM_MUSIC（flags=0，不请求系统音量面板），并显示 DroidHand 自己的音量 HUD。
 *
 * 长按连发：RP6 的音量键（gpio-keys / pmic_resin）本身不发内核 repeat 事件，而系统自带的
 * KeyRepeater 只作用于系统自己接管的按键；音量键被无障碍提前吞掉后系统不会补发 repeat，
 * 因此这里在按下后自行计时连发：首次立即调一次 → [REPEAT_DELAY_MS] 后每 [REPEAT_INTERVAL_MS] 一次，
 * 直到 ACTION_UP / ACTION_CANCEL；忽略系统原生 repeatCount>0（避免双倍步进）；静音键不连发。
 */
object VolumeKeys {
    private const val REPEAT_DELAY_MS = 400L
    private const val REPEAT_INTERVAL_MS = 60L
    private const val MAX_REPEATS = 200

    private val main = Handler(Looper.getMainLooper())
    private var heldKey = 0
    private var heldCtx: Context? = null
    private var repeatCount = 0

    private val repeatRunnable = object : Runnable {
        override fun run() {
            val code = heldKey
            val ctx = heldCtx
            if (code == 0 || ctx == null) return
            val activity = ctx as? Activity
            if (activity != null && (activity.isFinishing || activity.isDestroyed)) {
                cancelRepeat()
                return
            }
            if (repeatCount >= MAX_REPEATS) {
                cancelRepeat()
                return
            }
            repeatCount++
            applyVolume(ctx, code, repeatCount)
            main.postDelayed(this, REPEAT_INTERVAL_MS)
        }
    }

    fun isVolumeKey(code: Int): Boolean =
        code == KeyEvent.KEYCODE_VOLUME_UP ||
            code == KeyEvent.KEYCODE_VOLUME_DOWN ||
            code == KeyEvent.KEYCODE_VOLUME_MUTE

    /** 离开前台 / 销毁时停止可能残留的长按连发。 */
    fun cancelRepeat() {
        main.removeCallbacks(repeatRunnable)
        heldKey = 0
        heldCtx = null
        repeatCount = 0
    }

    /** 返回 true 表示事件已消费（调用方直接 return true）；非音量键返回 false。 */
    fun handle(ctx: Context, event: KeyEvent): Boolean {
        if (!isVolumeKey(event.keyCode)) return false
        // 主题设置关闭「接管系统音量面板」：交回系统默认处理。
        if (!Store.state.value.volHudEnabled) return false
        val code = event.keyCode
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                // 系统原生 repeat / 自己连发期间的重复 DOWN 都不再单独处理，统一由计时器驱动。
                if (event.repeatCount > 0) return true
                cancelRepeat()
                applyVolume(ctx, code, 0)
                if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    heldKey = code
                    heldCtx = ctx
                    repeatCount = 0
                    main.postDelayed(repeatRunnable, REPEAT_DELAY_MS)
                }
                return true
            }
            KeyEvent.ACTION_UP -> {
                if (heldKey == code) cancelRepeat()
                return true
            }
            else -> return true
        }
    }

    @Suppress("DEPRECATION")
    private fun applyVolume(ctx: Context, code: Int, repeat: Int) {
        val am = ctx.getSystemService(AudioManager::class.java)
        if (am == null) {
            KeyLog.write("vol no audio manager")
            return
        }
        val wasMuted = runCatching { am.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrDefault(false)
        val dir = when (code) {
            KeyEvent.KEYCODE_VOLUME_UP -> AudioManager.ADJUST_RAISE
            KeyEvent.KEYCODE_VOLUME_DOWN -> AudioManager.ADJUST_LOWER
            else -> if (wasMuted) AudioManager.ADJUST_UNMUTE else AudioManager.ADJUST_MUTE
        }
        runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
            .onFailure { KeyLog.write("vol adjust err=${it.message}") }
        val vol = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0).coerceAtLeast(0)
        val max = runCatching { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(15).coerceAtLeast(1)
        val muted = runCatching { am.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrDefault(false) || vol == 0
        val name = when (code) {
            KeyEvent.KEYCODE_VOLUME_UP -> "up"
            KeyEvent.KEYCODE_VOLUME_DOWN -> "down"
            else -> "mute"
        }
        val src = if (ctx is AccessibilityService) "a11y" else "act"
        val rep = if (repeat > 0) " rep=$repeat" else ""
        KeyLog.write("vol $name $vol/$max muted=$muted src=$src$rep")
        VolumeHud.show(ctx, vol, max, muted)
    }
}

/**
 * DroidHand 风格音量 HUD：顶部居中的圆角胶囊（喇叭图标 + 渐变滑条/圆点 + 百分比/静音）。
 * - 无障碍服务在线：TYPE_ACCESSIBILITY_OVERLAY（无需悬浮窗权限，可盖在游戏 / 任意 App 上）；
 * - 启动器前台兜底：TYPE_APPLICATION_PANEL + Activity token（无障碍关闭时生效）；
 * - 跟随深 / 浅主题与 AMOLED 纯黑；每次调节重置约 1.6s 自动隐藏计时。
 */
object VolumeHud {
    private const val HOLD_MS = 1600L
    private const val DESIGN_W = 544f
    private const val DESIGN_H = 104f
    private const val TOP_MARGIN = 96f

    private val main = Handler(Looper.getMainLooper())
    private var current: VolumeHudView? = null
    private var currentWm: WindowManager? = null
    private var currentOwner: Any? = null
    private var currentType = 0
    private var hideRunnable: Runnable? = null

    fun show(ctx: Context, volume: Int, max: Int, muted: Boolean) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            showOnMain(ctx, volume, max, muted)
        } else {
            main.post { showOnMain(ctx, volume, max, muted) }
        }
    }

    /** Activity 离开前台 / 销毁时收起自己弹出的 HUD（不看别人的）。 */
    fun dismissOwnedBy(owner: Any) {
        val r = Runnable { if (currentOwner === owner) removeCurrent() }
        if (Looper.myLooper() == Looper.getMainLooper()) r.run() else main.post(r)
    }

    private fun showOnMain(ctx: Context, volume: Int, max: Int, muted: Boolean) {
        if (!Store.state.value.volHudEnabled) return
        val app = ctx.applicationContext ?: ctx
        val activity = ctx as? Activity
        val wm = ctx.getSystemService(WindowManager::class.java)
        if (wm == null) {
            KeyLog.write("vol hud no wm")
            return
        }
        val type = when {
            ctx is AccessibilityService -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            activity != null -> WindowManager.LayoutParams.TYPE_APPLICATION_PANEL
            SysSettings.canDrawOverlays(app) -> WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else -> {
                KeyLog.write("vol hud no overlay perm")
                return
            }
        }
        val cur = current
        if (cur != null && currentWm === wm && currentType == type && currentOwner === ctx) {
            cur.update(volume, max, muted)
            scheduleHide()
            return
        }
        removeCurrent()

        val st = Store.state.value
        val bounds = try { wm.currentWindowMetrics.bounds } catch (_: Throwable) { null }
        val screenW = bounds?.width()?.takeIf { it > 100 } ?: 1920
        val screenH = bounds?.height()?.takeIf { it > 100 } ?: 1080
        val byWidth = screenW / 1920f
        val byHeight = screenH / 1080f
        val base = if (byHeight >= byWidth * 0.92f) byWidth else byHeight
        val s = (base * st.uiScale.coerceIn(0.5f, 2f) * (st.volHudScale.coerceIn(80, 120) / 100f)).coerceAtLeast(0.35f)

        val w = (DESIGN_W * s).roundToInt().coerceAtLeast(1)
        val h = (DESIGN_H * s).roundToInt().coerceAtLeast(1)
        val v = VolumeHudView(app, s, st).apply { update(volume, max, muted) }
        val token = activity?.window?.decorView?.windowToken
        val lp = WindowManager.LayoutParams(
            w,
            h,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = when (st.volHudPos) {
                1 -> ((screenH - h) / 2).coerceAtLeast(0)
                2 -> (screenH - h - (120f * s).roundToInt()).coerceAtLeast(0)
                else -> (TOP_MARGIN * s).roundToInt()
            }
            title = "DroidHandVolumeHud"
            if (token != null) this.token = token
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        try {
            wm.addView(v, lp)
            current = v
            currentWm = wm
            currentOwner = ctx
            currentType = type
            scheduleHide()
        } catch (e: Throwable) {
            KeyLog.write("vol hud add fail=${e.message}")
        }
    }

    private fun scheduleHide() {
        hideRunnable?.let { main.removeCallbacks(it) }
        val r = Runnable { removeCurrent() }
        hideRunnable = r
        val holdMs = Store.state.value.volHudHideSec.coerceIn(1, 5) * 1000L
        main.postDelayed(r, holdMs)
    }

    private fun removeCurrent() {
        hideRunnable?.let { main.removeCallbacks(it) }
        hideRunnable = null
        val v = current
        val wm = currentWm
        current = null
        currentWm = null
        currentOwner = null
        currentType = 0
        if (v != null && wm != null) {
            runCatching { wm.removeView(v) }
        }
    }
}

private class VolumeHudView(
    ctx: Context,
    private val s: Float,
    st: Settings,
) : View(ctx) {
    private var volume = 0
    private var max = 15
    private var muted = true

    private val bgColor: Int
    private val strokeColor: Int
    private val textColor: Int
    private val subColor: Int
    private val trackColor: Int
    private val accentStart: Int
    private val accentEnd: Int
    private val shape: Int = st.volHudShape.coerceIn(0, 2)
    private val showPct: Boolean = st.volHudPct
    private val showIcon: Boolean = st.volHudIcon
    private val showTicks: Boolean = st.volHudTicks

    init {
        val dark = st.effectiveDark(ctx)
        val dh = droidHandColors(dark, dark && st.pureBlack, st.toThemeSpec())
        val alpha = st.volHudAlpha.coerceIn(30, 100) / 100f
        val baseBg = if (st.volHudBgColor != 0) Color(st.volHudBgColor) else dh.surface
        bgColor = baseBg.copy(alpha = alpha).toArgb()
        strokeColor = if (dark) dh.text.copy(alpha = 0.19f).toArgb() else dh.divider.toArgb()
        textColor = dh.text.toArgb()
        subColor = dh.sub.toArgb()
        trackColor = if (dark) dh.text.copy(alpha = 0.24f).toArgb() else dh.divider.toArgb()
        val acc = if (st.volHudAccentColor != 0) Color(st.volHudAccentColor) else dh.name
        val accEnd = if (st.volHudAccentColor != 0) Color(st.volHudAccentColor) else dh.nameEnd
        accentStart = acc.toArgb()
        accentEnd = accEnd.toArgb()
    }

    private val boldTf = loadDroidHandTypeface(ctx, st.fontPath, bold = true)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = bgColor
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = strokeColor
        strokeWidth = 1.5f * s
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = trackColor
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        pathEffect = CornerPathEffect(2.5f * s)
    }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * s
        strokeCap = Paint.Cap.ROUND
    }
    private val knobRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = bgColor
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = accentStart
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = boldTf
        textSize = 30f * s * st.fontScale.coerceIn(0.85f, 1.15f)
        textAlign = Paint.Align.RIGHT
    }
    private val capsuleRect = RectF()
    private val barRect = RectF()
    private val arcRect = RectF()

    fun update(vol: Int, mx: Int, isMuted: Boolean) {
        volume = vol
        max = mx.coerceAtLeast(1)
        muted = isMuted
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cy = h / 2f
        val radius = when (shape) { 1 -> 18f * s; 2 -> 2f * s; else -> h / 2f }
        val inset = 0.75f * s
        capsuleRect.set(inset, inset, w - inset, h - inset)
        canvas.drawRoundRect(capsuleRect, radius, radius, bgPaint)
        canvas.drawRoundRect(capsuleRect, radius, radius, strokePaint)

        val padH = 34f * s
        val iconBox = 54f * s
        val gap = 18f * s
        val barW = 280f * s
        val barH = 14f * s
        val textW = 104f * s

        val progress = if (muted) 0f else (volume.toFloat() / max).coerceIn(0f, 1f)

        var x = padH
        if (showIcon) {
            drawSpeaker(canvas, x + iconBox / 2f, cy, progress)
            x += iconBox + gap
        }

        val barTop = cy - barH / 2f
        val barBottom = cy + barH / 2f
        barRect.set(x, barTop, x + barW, barBottom)
        canvas.drawRoundRect(barRect, barH / 2f, barH / 2f, trackPaint)
        if (progress > 0f) {
            val fillW = (barW * progress).coerceAtLeast(barH * 0.5f)
            val fillR = min(barH / 2f, fillW / 2f)
            fillPaint.shader = LinearGradient(
                x, cy, x + barW, cy, accentStart, accentEnd, Shader.TileMode.CLAMP,
            )
            barRect.set(x, barTop, x + fillW, barBottom)
            canvas.drawRoundRect(barRect, fillR, fillR, fillPaint)
            val knobR = 10f * s
            val kx = (x + fillW).coerceIn(x + knobR, x + barW - knobR)
            canvas.drawCircle(kx, cy, knobR + 2.5f * s, knobRingPaint)
            canvas.drawCircle(kx, cy, knobR, knobPaint)
        }
        x += barW + gap

        if (showTicks) {
            val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = trackColor }
            for (k in 1 until 10) {
                val tx = x + barW * k / 10f
                canvas.drawRect(tx - 1f * s, barTop - 4f * s, tx + 1f * s, barBottom + 4f * s, tickPaint)
            }
        }
        if (showPct) {
            val pct = ((volume.toFloat() * 100f / max).roundToInt()).coerceIn(0, 100)
            val label = if (muted) "静音" else "$pct%"
            textPaint.color = if (muted) subColor else textColor
            val baseY = cy - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(label, x + textW, baseY, textPaint)
        }
    }

    private fun drawSpeaker(canvas: Canvas, cx: Float, cy: Float, progress: Float) {
        iconPaint.color = if (muted) subColor else textColor
        val path = Path().apply {
            moveTo(cx - 21f * s, cy - 8f * s)
            lineTo(cx - 10f * s, cy - 8f * s)
            lineTo(cx + 1f * s, cy - 18f * s)
            lineTo(cx + 1f * s, cy + 18f * s)
            lineTo(cx - 10f * s, cy + 8f * s)
            lineTo(cx - 21f * s, cy + 8f * s)
            close()
        }
        canvas.drawPath(path, iconPaint)
        if (muted) {
            wavePaint.color = subColor
            canvas.drawLine(cx + 7f * s, cy - 10f * s, cx + 20f * s, cy + 10f * s, wavePaint)
            canvas.drawLine(cx + 20f * s, cy - 10f * s, cx + 7f * s, cy + 10f * s, wavePaint)
        } else if (progress > 0f) {
            wavePaint.color = textColor
            val arcCx = cx + 3f * s
            val r1 = 11f * s
            arcRect.set(arcCx - r1, cy - r1, arcCx + r1, cy + r1)
            canvas.drawArc(arcRect, -44f, 88f, false, wavePaint)
            if (progress > 0.5f) {
                val r2 = 19f * s
                arcRect.set(arcCx - r2, cy - r2, arcCx + r2, cy + r2)
                canvas.drawArc(arcRect, -44f, 88f, false, wavePaint)
            }
        }
    }
}
