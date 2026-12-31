package app.droidhand.launcher.ui

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import app.droidhand.launcher.R
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.effectiveDark
import app.droidhand.launcher.data.UiIdle
import kotlin.math.ceil
import kotlin.math.min

/**
 * DroidHand 的统一轻提示：跟随深 / 浅主题与 AMOLED 纯黑的自适应胶囊（替代系统 Toast / 截图通知）。
 *
 * - 宽度随文案自适应：短文案收紧，长文案变长；最大 1200（设计像素），超过自动换两行不截断。
 * - 位置（方案 B，分场景）：
 *   · 启动器前台（主页 / 资料库 / 设置等有底部按键提示的页面）→ 抬高到距底 78px
 *     （y≈910–1002），刚好在底部按键提示文字上方，不压提示行；
 *   · 游戏 / 其他 App（前面没有底部提示行）→ 保持距底 60px（y≈928–1020）。
 * - 自绘窗口：WindowManager + TYPE_APPLICATION_OVERLAY（与 HUD 同一悬浮窗权限），
 *   NOT_FOCUSABLE | NOT_TOUCHABLE；显示 1.6–4s 自动消失；新提示替换旧提示。
 * - 没有悬浮窗权限时退回系统 Toast（文案不变）。
 *
 * 设计空间 1920×1080：1 设计像素按屏宽缩放，字号再乘设置里的字体缩放。
 */
object CapsuleNotify {
    private val main = Handler(Looper.getMainLooper())
    private var current: android.view.View? = null
    private var currentWm: WindowManager? = null
    private var hideRunnable: Runnable? = null

    private const val DESIGN_W = 1920f
    private const val DESIGN_H = 1080f
    private const val MAX_W = 1200f
    /** 单行：36sp 字号、高 92；两行：32sp 字号、高 108。 */
    private const val HEIGHT_1 = 92f
    private const val HEIGHT_2 = 108f
    /** 游戏 / 其他 App：距底 60（y 928–1020）。 */
    private const val MARGIN_OTHER = 60f
    /** 启动器页面（有底部按键提示）：抬高到距底 78（y 910–1002），避开提示文字。 */
    private const val MARGIN_LAUNCHER = 78f

    fun show(ctx: Context, msg: String) {
        if (msg.isEmpty()) return
        val app = ctx.applicationContext
        main.post { showOnMain(app, msg) }
    }

    private fun showOnMain(app: Context, msg: String) {
        if (!Settings.canDrawOverlays(app)) {
            runCatching { Toast.makeText(app, msg, Toast.LENGTH_SHORT).show() }
            return
        }
        try {
            val wm = app.getSystemService(WindowManager::class.java) ?: return
            removeCurrent()

            val st = Store.state.value
            // 与启动器界面同口径的缩放：窗口实际 bounds 的宽高（1920×1080 → 1.0），不再被可用高 1025 压小。
            val bounds = try { wm.currentWindowMetrics.bounds } catch (_: Throwable) { null }
            val screenW = bounds?.width()?.takeIf { it > 100 } ?: 1920
            val screenH = bounds?.height()?.takeIf { it > 100 } ?: 1080
            val byWidth = screenW / DESIGN_W
            val byHeight = screenH / DESIGN_H
            val s = (if (byHeight >= byWidth * 0.92f) byWidth else byHeight) * st.uiScale
            val pad = 28f * s
            val iconSz = 34f * s
            val gap = 12f * s
            val showIcon = st.capsuleIcon
            val iconLead = if (showIcon) iconSz + gap else 0f
            val maxTextW = MAX_W * s - pad * 2 - iconLead
            val dark = st.effectiveDark(app)
            val dh = droidHandColors(dark, dark && st.pureBlack, st.toThemeSpec())
            val tf = loadDroidHandTypeface(app, st.fontPath, bold = false)
            val paint36 = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 36f * s * st.fontScale
                typeface = tf
            }
            val paint32 = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 32f * s * st.fontScale
                typeface = tf
            }
            val single = !msg.contains('\n') && paint36.measureText(msg) <= maxTextW
            val lines: List<String>
            val paint: TextPaint
            if (single) {
                lines = listOf(msg)
                paint = paint36
            } else {
                lines = wrapLines(paint32, msg, maxTextW)
                paint = paint32
            }
            val lineCount = lines.size.coerceAtLeast(1)
            val multi = lineCount > 1
            val tp = paint.textSize
            val textW = ceil(lines.maxOf { paint.measureText(it) }).coerceAtLeast(1f)
            // 按实际行数计算高度：两行沿用 108，多出来的每行按字体行高递增，不硬截断。
            val lineH = (paint.descent() - paint.ascent() + 2f * s).coerceAtLeast(1f)
            val h = if (multi) maxOf(HEIGHT_2 * s, lineCount * lineH + 16f * s) else HEIGHT_1 * s
            val w = pad * 2 + iconLead + textW
            val radius = if (multi) 30f * s else h / 2f

            val row = LinearLayout(app).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(pad.toInt(), 0, pad.toInt(), 0)
                background = GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(dh.surface.copy(alpha = st.capsuleAlpha.coerceIn(40, 100) / 100f).toArgb())
                    setStroke((1.5f * s).toInt().coerceAtLeast(1), dh.divider.toArgb())
                }
                elevation = 8f * s
            }
            val icon = ImageView(app).apply {
                setImageResource(R.drawable.ic_app)
                layoutParams = LinearLayout.LayoutParams(iconSz.toInt(), iconSz.toInt())
            }
            val tv = TextView(app).apply {
                text = lines.joinToString("\n")
                setTextSize(TypedValue.COMPLEX_UNIT_PX, tp)
                setTextColor(dh.text.toArgb())
                typeface = tf
                includeFontPadding = false
                maxLines = lineCount
                ellipsize = null
                setLineSpacing(2f * s, 1.0f)
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                layoutParams = LinearLayout.LayoutParams(textW.toInt() + 2, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = gap.toInt()
                }
            }
            if (showIcon) row.addView(icon)
            row.addView(tv)
            row.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE

            val lp = WindowManager.LayoutParams(
                w.toInt().coerceAtLeast(1),
                h.toInt().coerceAtLeast(1),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = ((screenW - w) / 2f).toInt()
                val margin = if (UiIdle.foreground) MARGIN_LAUNCHER else MARGIN_OTHER
                y = if (st.capsulePos == 0) (92f * s).toInt() else (screenH - margin * s - h).toInt()
            }
            wm.addView(row, lp)
            current = row
            currentWm = wm
            // 自绘悬浮窗不进系统 Toast 的无障碍播报，显示时主动 announce（多行用空格连读）。
            val spoken = lines.joinToString(" ")
            row.post { runCatching { row.announceForAccessibility(spoken) } }

            val extra = ((msg.length - 8).coerceAtLeast(0) / 10) * 300L +
                (if (multi) 600L else 0L) +
                (lineCount - 2).coerceAtLeast(0) * 500L
            val dur = (st.capsuleDurationMs.coerceIn(1500, 4000) + extra / 2).coerceAtMost(4500L)
            val r = Runnable { removeCurrent() }
            hideRunnable = r
            main.postDelayed(r, dur)
        } catch (e: Throwable) {
            removeCurrent()
            runCatching { Toast.makeText(app, msg, Toast.LENGTH_SHORT).show() }
        }
    }

    private fun removeCurrent() {
        hideRunnable?.let { main.removeCallbacks(it) }
        hideRunnable = null
        val v = current
        val wm = currentWm
        current = null
        currentWm = null
        if (v != null && wm != null) {
            runCatching { wm.removeView(v) }
        }
    }

    /** 单行放得下就一行；放不下尽量均分成两行（每行不超过 maxW），实在超出的行用省略号收尾。 */
    private fun wrapLines(paint: TextPaint, msg: String, maxW: Float): List<String> {
        if (msg.contains('\n')) {
            // 显式换行按实际行数全部拆开（每行超宽只对该行做省略号收敛），不再 limit=2 截掉后续行。
            return msg.split('\n').map { fit(paint, it, maxW) }
        }
        if (paint.measureText(msg) <= maxW) return listOf(msg)
        var bestSplit = -1
        var bestMax = Float.MAX_VALUE
        for (i in 1 until msg.length) {
            val a = msg.substring(0, i).trimEnd()
            val b = msg.substring(i).trimStart()
            if (a.isEmpty() || b.isEmpty()) continue
            val w1 = paint.measureText(a)
            val w2 = paint.measureText(b)
            if (w1 <= maxW && w2 <= maxW) {
                val m = maxOf(w1, w2)
                if (m < bestMax) {
                    bestMax = m
                    bestSplit = i
                }
            }
        }
        if (bestSplit > 0) {
            return listOf(
                msg.substring(0, bestSplit).trimEnd(),
                msg.substring(bestSplit).trimStart()
            )
        }
        // 两行也放不下（极少见）：均分后各自省略号截断
        val mid = msg.length / 2
        return listOf(
            fit(paint, msg.substring(0, mid), maxW),
            fit(paint, msg.substring(mid), maxW)
        )
    }

    private fun fit(paint: TextPaint, s: String, maxW: Float): String {
        if (paint.measureText(s) <= maxW) return s
        return TextUtils.ellipsize(s, paint, maxW, TextUtils.TruncateAt.END).toString()
    }
}
