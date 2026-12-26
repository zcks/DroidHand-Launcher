package app.droidhand.launcher.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 全局前台窗口状态（由无障碍的窗口事件和 MainActivity.onResume 共同维护）。
 *
 * 用途：
 *  - 串流 HUD：Moonlight 的 com.limelight.Game 在前台时自动切到串流监控布局；
 *  - 启动遮罩：等 Moonlight 串流页真正到前台后再撤掉封面遮罩。
 */
object StreamState {
    private val MOONLIGHT_PKGS = setOf("com.limelight", "com.limelight.unofficialA", "com.limelight.qiin")

    private val _foreground = MutableStateFlow<Pair<String?, String?>>(null to null)
    /** Compose 可观察的前台窗口（包名 to 类名）。 */
    val foreground: StateFlow<Pair<String?, String?>> = _foreground

    @Volatile
    var foregroundPkg: String? = null
        private set

    @Volatile
    var foregroundClass: String? = null
        private set

    /** 无障碍服务是否还活着（活着时窗口事件可靠；否则调用方可以走 root 兜底）。 */
    @Volatile
    var accessibilityAlive: Boolean = false

    fun update(pkg: String?, cls: String?) {
        if (pkg.isNullOrBlank()) return
        foregroundPkg = pkg
        foregroundClass = cls
        _foreground.value = pkg to cls
    }

    fun isMoonlightGame(pkg: String?, cls: String?): Boolean {
        val p = pkg ?: return false
        if (p !in MOONLIGHT_PKGS) return false
        val c = cls ?: return false
        return c == "com.limelight.Game" || c.endsWith(".Game")
    }

    fun isMoonlightGame(packages: Collection<String>): Boolean {
        val p = foregroundPkg ?: return false
        return p in packages && isMoonlightGame(p, foregroundClass)
    }

    val isStreaming: Boolean
        get() = isMoonlightGame(foregroundPkg, foregroundClass)
}