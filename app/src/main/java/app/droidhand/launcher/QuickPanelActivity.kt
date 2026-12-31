package app.droidhand.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.LockGate
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.effectiveDark
import app.droidhand.launcher.data.UiIdle
import app.droidhand.launcher.ui.DroidHandDensity
import app.droidhand.launcher.ui.DroidHandTheme
import app.droidhand.launcher.ui.toThemeSpec
import app.droidhand.launcher.ui.GlobalQuickPanel
import app.droidhand.launcher.ui.VolumeHud
import app.droidhand.launcher.ui.VolumeKeys
import java.io.File

/** 全局面板自己处理的按键范围（Activity 兜底与 GlobalQuickPanel 共用）。 */
fun isPanelKey(code: Int): Boolean =
    code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN ||
        code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT ||
        code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_BUTTON_B ||
        code == KeyEvent.KEYCODE_BUTTON_X || code == KeyEvent.KEYCODE_BUTTON_Y ||
        code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
        code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_SPACE ||
        code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_ESCAPE ||
        code == KeyEvent.KEYCODE_BACK ||
        code == KeyEvent.KEYCODE_BUTTON_START ||
        code == KeyEvent.KEYCODE_BUTTON_L1 || code == KeyEvent.KEYCODE_BUTTON_R1

/**
 * 全局快速设置面板（游戏 / 宿主 / 任意 App 上方，按右背键 M2 = BTN_Z 呼出）。
 *
 * 半透明、抢焦点的独立 Activity（singleInstance，不进最近任务）：
 * - 背景透明，游戏画面仍可见；右侧滑入与启动器内同一套 Compose [app.droidhand.launcher.ui.QuickSettings]。
 * - 抢焦点：方向键 / A / B 直接进面板；代价是游戏/宿主会失焦（关闭后恢复）。
 * - B / BACK / 点面板外侧关闭并 finish，回到原来的游戏。
 */
class QuickPanelActivity : ComponentActivity() {
    companion object {
        /** 由 GlobalQuickPanel 安装的按键处理（KeyEvent，返回 true 表示已消费）。 */
        @Volatile
        var keyHandler: ((KeyEvent) -> Boolean)? = null

        /** 面板当前是否显示（无障碍服务据此处理 BACK）。 */
        @Volatile
        var visible: Boolean = false
            private set

        /** 当前存活的实例：旧实例延迟销毁时不能把新实例的 visible / keyHandler 清掉。 */
        @Volatile
        private var current: QuickPanelActivity? = null

        /** 只清掉自己装的 handler，避免旧组合的 onDispose 清掉新面板的处理。 */
        fun clearKeyHandler(handler: (KeyEvent) -> Boolean) {
            if (keyHandler === handler) keyHandler = null
        }

        /** 由无障碍服务 / 右背键关闭当前面板（没有面板时返回 false）。 */
        fun closeCurrent(): Boolean {
            val cur = current ?: return false
            cur.window.decorView.post { cur.closePanel() }
            return true
        }

        /** 从无障碍服务拉起面板；失败只记日志不抛。 */
        fun show(ctx: Context, openHud: Boolean = false): Boolean = runCatching {
            val i = Intent(ctx, QuickPanelActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            if (openHud) i.putExtra(EXTRA_OPEN_HUD, true)
            ctx.startActivity(i)
            true
        }.getOrElse {
            KeyLog.write("global panel start fail=${it.message}")
            false
        }

        /** 从设置 → 增强与设备 → 性能监控 HUD 打开：直接进入「性能监控」二级页。 */
        fun showHud(ctx: Context): Boolean = show(ctx, openHud = true)

        const val EXTRA_OPEN_HUD = "open_hud"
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
        current = this
        visible = true
        LockGate.init(applicationContext)
        LockGate.setQuickPanelVisible(true)
        KeyLog.write("global panel onCreate")
        app.droidhand.launcher.ui.FontScaleLinear.install()
        val lockReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> LockGate.onScreenOff()
                    Intent.ACTION_SCREEN_ON -> {
                        UiIdle.clearAutoSleep()
                        // 快速设置面板盖在启动器上时亮屏：收起面板，让主界面的三调解锁屏露出来。
                        if (LockGate.isPending() && Store.state.value.lockOnWake) {
                            KeyLog.write("global panel screen on pending -> close for lock")
                            closePanel()
                        }
                    }
                }
            }
        }
        screenReceiver = lockReceiver
        try {
            ContextCompat.registerReceiver(
                this,
                lockReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                },
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (e: Exception) {
            KeyLog.write("global panel screen receiver fail=${e.message}")
        }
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
                val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
                val dark = settings.effectiveDark(systemDark)
                DroidHandTheme(dark, settings.fontPath, symbols, pureBlack = dark && settings.pureBlack, spec = settings.toThemeSpec()) {
                    GlobalQuickPanel(
                        this@QuickPanelActivity,
                        openHud = intent?.getBooleanExtra(EXTRA_OPEN_HUD, false) == true,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        UiIdle.setQuickPanelVisible(true)
        UiIdle.poke()
    }

    override fun onPause() {
        VolumeKeys.cancelRepeat()
        UiIdle.setQuickPanelVisible(false)
        super.onPause()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        UiIdle.poke()
        if (VolumeKeys.isVolumeKey(event.keyCode)) {
            if (VolumeKeys.handle(this, event)) return true
        }
        // 背键呼出面板时按键还按着，系统随后生成的重复 DOWN 不能当成新的按键：
        // 否则面板刚 onCreate 就被重复的 BACK 关掉（表现为「呼出闪退」）。
        // 方向键若初次 DOWN 落在面板获得焦点之前（只收到 repeat），补发一次初次按下启动长按 ticker。
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount > 0 && isPanelKey(event.keyCode)) {
                val nav = event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                if (nav && heldPanelKeys.add(event.keyCode)) {
                    val synth = KeyEvent(
                        event.downTime, event.eventTime, KeyEvent.ACTION_DOWN, event.keyCode, 0
                    )
                    keyHandler?.invoke(synth)
                }
                return true
            }
            heldPanelKeys.add(event.keyCode)
        } else if (event.action == KeyEvent.ACTION_UP) {
            heldPanelKeys.remove(event.keyCode)
        }
        val h = keyHandler
        if (h != null && h(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private var screenReceiver: BroadcastReceiver? = null
    /** 面板当前按住的键：系统重复事件到达但没见过初次按下时（面板刚获得焦点）补发一次初次按下。 */
    private val heldPanelKeys = mutableSetOf<Int>()

    /** 关闭面板并回到原界面（无动画）。 */
    private var closing = false
    fun closePanel() {
        if (closing || isFinishing || isDestroyed) return
        closing = true
        if (current === this) visible = false
        KeyLog.write("global panel close")
        // 透明 Activity 跨任务（singleInstance）的转场在 Android 11+ 不受 overridePendingTransition 控制，
        // 系统会播默认退场（面板带遮罩往下滑出，顶端留一条边线）。先把内容隐藏并等一帧落到 Surface，
        // 再 finish，系统就算播转场也看不到面板了。
        window.decorView.visibility = View.GONE
        window.decorView.postDelayed({ if (!isFinishing && !isDestroyed) finish() }, 32L)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE) {
            UiIdle.poke()
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onStop() {
        UiIdle.setQuickPanelVisible(false)
        super.onStop()
        // 被别的窗口盖住 / 回主页 / 切走：面板不再显示，直接结束，下次长按重新打开。
        if (current === this && visible) {
            visible = false
            KeyLog.write("global panel stop -> finish")
            if (!isFinishing) finish()
        }
    }

    override fun onDestroy() {
        VolumeKeys.cancelRepeat()
        VolumeHud.dismissOwnedBy(this)
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
        UiIdle.setQuickPanelVisible(false)
        LockGate.setQuickPanelVisible(false)
        heldPanelKeys.clear()
        if (current === this) {
            current = null
            visible = false
            keyHandler = null
        }
        KeyLog.write("global panel onDestroy")
        super.onDestroy()
    }
}
