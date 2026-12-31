package app.droidhand.launcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.SessionConflict
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.effectiveDark
import app.droidhand.launcher.ui.ConfirmOverlay
import app.droidhand.launcher.ui.DroidHandDensity
import app.droidhand.launcher.ui.DroidHandTheme
import app.droidhand.launcher.ui.toThemeSpec
import app.droidhand.launcher.ui.VolumeHud
import app.droidhand.launcher.ui.VolumeKeys
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.math.min

/**
 * 外部单局冲突提示：用户在另一个模拟器/游戏 App 前台时，DroidHand 检测到还有一局正在游玩，
 * 用这个半透明全屏 Activity 盖在它上面让用户选择「返回原游戏」或「结束并继续」。
 * 默认聚焦「返回原游戏」，B/BACK 也等于返回原游戏，避免误杀未保存进度。
 */
class SessionConflictActivity : ComponentActivity() {
    companion object {
        @Volatile
        var visible: Boolean = false
            private set

        @Volatile
        private var current: SessionConflictActivity? = null

        /** 从无障碍服务拉起提示；已有提示时返回 false。 */
        fun show(ctx: Context, c: SessionConflict.Conflict): Boolean = runCatching {
            if (visible) return false
            val i = Intent(ctx, SessionConflictActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putStringArrayListExtra("oldPkgs", ArrayList(c.oldPkgs))
                .putExtra("oldName", c.oldName)
                .putExtra("newPkg", c.newPkg)
                .putExtra("newName", c.newName)
            ctx.startActivity(i)
            true
        }.getOrElse {
            KeyLog.write("conflict prompt start fail=${it.message}")
            false
        }
    }

    private val sel = mutableStateOf(0)
    private val busy = mutableStateOf(false)
    private val main = Handler(Looper.getMainLooper())

    private var oldPkgs: List<String> = emptyList()
    private var oldName: String = "当前游戏"
    private var newPkg: String = ""
    private var newName: String = "另一个应用"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.ensureInit(applicationContext)
        oldPkgs = intent.getStringArrayListExtra("oldPkgs").orEmpty().filter { it.isNotBlank() }
        oldName = intent.getStringExtra("oldName").orEmpty().ifBlank { "当前游戏" }
        newPkg = intent.getStringExtra("newPkg").orEmpty()
        newName = intent.getStringExtra("newName").orEmpty().ifBlank { "另一个应用" }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        current = this
        visible = true
        KeyLog.write("conflict prompt onCreate: $oldName -> $newName")
        app.droidhand.launcher.ui.FontScaleLinear.install()
        val wm = windowManager
        setContent {
            val settings by Store.state.collectAsState()
            val cfg = LocalConfiguration.current
            val realDensity = LocalDensity.current.density
            val windowSize = rememberWindowSize(wm)
            val widthPx = windowSize?.first ?: (cfg.screenWidthDp * realDensity).takeIf { it > 100f } ?: 1920f
            val heightPx = windowSize?.second ?: (cfg.screenHeightDp * realDensity).takeIf { it > 100f } ?: 1080f
            val byWidth = widthPx / 1920f
            val byHeight = heightPx / 1080f
            val scale = if (widthPx < heightPx) {
                min(1f, widthPx / 860f)
            } else if (byHeight >= byWidth * 0.92f) {
                byWidth
            } else {
                byHeight
            }
            CompositionLocalProvider(
                LocalDensity provides DroidHandDensity(scale * settings.uiScale, settings.fontScale)
            ) {
                val symbols = androidx.compose.runtime.remember(settings.fontPath, settings.uiScale) {
                    val f = File(filesDir, "fonts/symbols.ttf")
                    if (f.isFile) f.absolutePath else null
                }
                val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
                val dark = settings.effectiveDark(systemDark)
                DroidHandTheme(dark, settings.fontPath, symbols, pureBlack = dark && settings.pureBlack, spec = settings.toThemeSpec()) {
                    ConfirmOverlay(
                        title = "同一时间只能游玩一个游戏",
                        message = "正在游玩「$oldName」时打开了「$newName」。同一时间只能运行一个游戏；继续使用「$newName」会结束当前游戏，未保存的进度将丢失。",
                        confirmLabel = if (busy.value) "处理中…" else "结束并继续",
                        cancelLabel = "返回原游戏",
                        danger = true,
                        selected = sel.value,
                        onConfirm = { choose(1) },
                        onCancel = { choose(0) },
                    )
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun rememberWindowSize(wm: android.view.WindowManager): Pair<Float, Float>? {
        val cfg = LocalConfiguration.current
        return androidx.compose.runtime.remember(cfg) {
            try {
                val b = wm.currentWindowMetrics.bounds
                if (b.width() > 100 && b.height() > 100) b.width().toFloat() to b.height().toFloat() else null
            } catch (_: Throwable) {
                null
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (VolumeKeys.isVolumeKey(event.keyCode)) {
            if (VolumeKeys.handle(this, event)) return true
        }
        if (busy.value) return true
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) return true
        val k = event.keyCode
        return when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> {
                sel.value = 0
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> {
                sel.value = 1
                true
            }
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE -> {
                if (event.action == KeyEvent.ACTION_DOWN) choose(sel.value)
                true
            }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (event.action == KeyEvent.ACTION_DOWN) choose(0)
                true
            }
            else -> super.dispatchKeyEvent(event)
        }
    }

    private fun choose(index: Int) {
        if (busy.value || isFinishing || isDestroyed) return
        busy.value = true
        val app = applicationContext
        val chooseSwitch = index == 1
        val old = oldPkgs
        val nextPkg = newPkg
        Thread({
            try {
                if (chooseSwitch) {
                    runBlocking { SessionConflict.confirmSwitch(app, old) }
                } else {
                    runBlocking { SessionConflict.returnToOld(app, old, nextPkg) }
                }
            } catch (t: Throwable) {
                KeyLog.write("conflict action fail=${t.message}")
            } finally {
                main.post { closeNow() }
            }
        }, "dh-session-conflict").start()
    }

    private fun closeNow() {
        if (isFinishing || isDestroyed) return
        window.decorView.postDelayed({ if (!isFinishing && !isDestroyed) finish() }, 16L)
    }

    override fun onStop() {
        VolumeKeys.cancelRepeat()
        VolumeHud.dismissOwnedBy(this)
        super.onStop()
        if (current === this && visible && !busy.value && !isFinishing && !isDestroyed) {
            KeyLog.write("conflict prompt stop -> finish")
            finish()
        }
    }

    override fun onDestroy() {
        if (current === this) {
            current = null
            visible = false
            SessionConflict.onPromptClosed()
            KeyLog.write("conflict prompt destroy")
        }
        super.onDestroy()
    }
}
