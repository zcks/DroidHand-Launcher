package app.droidhand.launcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.ui.DroidHandDensity
import app.droidhand.launcher.ui.DroidHandTheme
import app.droidhand.launcher.ui.GlobalQuickPanel
import java.io.File

/**
 * 全局快速设置面板（游戏 / 宿主 / 任意 App 上方，无障碍服务里长按 HOME ≥500ms 呼出）。
 *
 * 半透明、抢焦点的独立 Activity（singleInstance，不进最近任务）：
 * - 背景透明，游戏画面仍可见；右侧滑入与启动器内同一套 Compose [app.droidhand.launcher.ui.QuickSettings]。
 * - 抢焦点：方向键 / A / B 直接进面板；代价是游戏/宿主会失焦（关闭后恢复）。
 * - B / 点面板外侧 / 短按 HOME 关闭并 finish，回到原来的游戏。
 */
class QuickPanelActivity : ComponentActivity() {
    companion object {
        /** 由 GlobalQuickPanel 安装的按键处理（KeyEvent，返回 true 表示已消费）。 */
        @Volatile
        var keyHandler: ((KeyEvent) -> Boolean)? = null

        /** 面板当前是否显示（无障碍服务据此处理 HOME）。 */
        @Volatile
        var visible: Boolean = false
            private set

        /** 从无障碍服务拉起面板；失败只记日志不抛。 */
        fun show(ctx: Context): Boolean = runCatching {
            val i = Intent(ctx, QuickPanelActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            ctx.startActivity(i)
            true
        }.getOrElse {
            KeyLog.write("global panel start fail=${it.message}")
            false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.ensureInit(applicationContext)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        visible = true
        KeyLog.write("global panel onCreate")
        val wm = windowManager
        setContent {
            val settings by Store.state.collectAsState()
            val cfg = LocalConfiguration.current
            val realDensity = LocalDensity.current.density
            val windowSize = remember(cfg) {
                try {
                    val b = wm.currentWindowMetrics.bounds
                    if (b.width() > 100 && b.height() > 100) b.width().toFloat() to b.height().toFloat() else null
                } catch (_: Throwable) {
                    null
                }
            }
            val widthPx = windowSize?.first
                ?: (cfg.screenWidthDp * realDensity).takeIf { it > 100f } ?: 1920f
            val heightPx = windowSize?.second
                ?: (cfg.screenHeightDp * realDensity).takeIf { it > 100f } ?: 1080f
            val byWidth = widthPx / 1920f
            val byHeight = heightPx / 1080f
            // 横屏：按 1920×1080 设计稿等比缩放；竖屏（如皎月连之类竖屏 App 上方）：
            // 面板是 796 宽设计空间，按 1:1 像素显示（窄屏再按宽度缩放），避免缩成小小一块。
            val scale = if (widthPx < heightPx) {
                minOf(1f, widthPx / 860f)
            } else if (byHeight >= byWidth * 0.92f) {
                byWidth
            } else {
                byHeight
            }
            CompositionLocalProvider(
                LocalDensity provides DroidHandDensity(scale * settings.uiScale, settings.fontScale)
            ) {
                val symbols = remember(settings.fontPath, settings.uiScale) {
                    val f = File(filesDir, "fonts/symbols.ttf")
                    if (f.isFile) f.absolutePath else null
                }
                DroidHandTheme(settings.dark, settings.fontPath, symbols) {
                    GlobalQuickPanel(this@QuickPanelActivity)
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val h = keyHandler
        if (h != null && h(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** 关闭面板并回到原界面（无动画）。 */
    fun closePanel() {
        visible = false
        KeyLog.write("global panel close")
        if (!isFinishing) finish()
        overridePendingTransition(0, 0)
    }

    override fun onStop() {
        super.onStop()
        // 被别的窗口盖住 / 回主页 / 切走：面板不再显示，直接结束，下次长按重新打开。
        if (visible) {
            visible = false
            KeyLog.write("global panel stop -> finish")
            if (!isFinishing) finish()
        }
    }

    override fun onDestroy() {
        visible = false
        keyHandler = null
        KeyLog.write("global panel onDestroy")
        super.onDestroy()
    }
}
