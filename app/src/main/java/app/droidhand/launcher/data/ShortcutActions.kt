package app.droidhand.launcher.data

import android.content.Context
import android.content.Intent
import app.droidhand.launcher.MainActivity
import app.droidhand.launcher.PerfHudService
import app.droidhand.launcher.QuickPanelActivity
import app.droidhand.launcher.ScreenshotAccessibilityService
import app.droidhand.launcher.ui.CapsuleNotify
import app.droidhand.launcher.ui.QuickPerf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 快捷按键槽位（默认全部未绑定；M2 单击固定打开快速设置，不在此列）。 */
object ShortcutSlots {
    const val M1_SHORT = "m1_short"
    const val M1_DOUBLE = "m1_double"
    const val M1_LONG = "m1_long"
    const val M2_DOUBLE = "m2_double"
    const val M2_LONG = "m2_long"
    const val COMBO1 = "combo1"
    const val COMBO2 = "combo2"

    val all: List<String> = listOf(M1_SHORT, M1_DOUBLE, M1_LONG, M2_DOUBLE, M2_LONG, COMBO1, COMBO2)

    /** M1/M2 背键映射弹层里可编辑的槽位（顺序固定）。 */
    val backSlots: List<String> = listOf(M1_SHORT, M1_DOUBLE, M1_LONG, M2_DOUBLE, M2_LONG)

    fun label(slot: String): String = when (slot) {
        M1_SHORT -> "M1 短按"
        M1_DOUBLE -> "M1 双击"
        M1_LONG -> "M1 长按"
        M2_DOUBLE -> "M2 双击"
        M2_LONG -> "M2 长按"
        COMBO1 -> "组合键 1"
        COMBO2 -> "组合键 2"
        else -> slot
    }
}

/** 快捷动作目录：快速设置里的动作和快捷键绑定共用同一份动作表。 */
object ShortcutActions {
    const val NONE = -1
    const val ACTION_QUICK_PANEL = 100

    data class Entry(val id: Int, val label: String, val hint: String = "")

    val entries: List<Entry> = listOf(
        Entry(ACTION_QUICK_PANEL, "快速设置", "打开/关闭快速设置面板"),
        Entry(QuickRowConfig.BACK, "返回", "向当前游戏/应用发送一次返回"),
        Entry(QuickRowConfig.SCREENSHOT, "截屏", "系统截图，保存到相册"),
        Entry(QuickRowConfig.STEAM_MENU, "Steam 菜单键", "仅 Moonlight 串流中生效"),
        Entry(QuickRowConfig.SLEEP, "休眠", "立即熄屏休眠"),
        Entry(QuickRowConfig.HUD_TOGGLE, "性能监控 HUD 开关", "需要开启增强功能"),
        Entry(QuickRowConfig.AIRPLANE, "飞行模式开关", "需要增强功能"),
        Entry(QuickRowConfig.PERF_MODE, "性能模式切换", "正常 / 性能 / 高性能，需要增强功能"),
        Entry(QuickRowConfig.FAN_MODE, "风扇模式切换", "关闭 / 安静 / 智能 / 运动 / 自定义，需要增强功能"),
        Entry(QuickRowConfig.FRAME_GEN_MODE, "前端插帧模式切换", "关闭 / 补帧到 60 / 2x（Peanuts，局内生效）"),
        Entry(QuickRowConfig.FRAME_GEN_ENGINE, "前端插帧引擎切换", "LSFG 3.1 / 4.0（Peanuts，局内切换）"),
        Entry(QuickRowConfig.STREAM_EXIT, "退出串流", "仅 Moonlight 串流中生效"),
        Entry(QuickRowConfig.ALL, "打开启动器设置", "回到启动器并打开设置"),
    )

    fun entry(id: Int): Entry? = entries.firstOrNull { it.id == id }

    /** 动作 id 在选择列表里的下标（0 = 未设置/透传，其余 1..entries.size）。 */
    fun actionIndex(id: Int): Int {
        if (id == NONE) return 0
        val i = entries.indexOfFirst { it.id == id }
        return if (i < 0) 0 else i + 1
    }

    fun label(id: Int): String = entry(id)?.label ?: "未设置"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun toast(ctx: Context, msg: String) {
        CapsuleNotify.show(ctx, msg)
    }

    private fun toggleQuickPanel(ctx: Context) {
        if (QuickPanelActivity.visible) QuickPanelActivity.closeCurrent()
        else QuickPanelActivity.show(ctx)
    }

    fun run(ctx: Context, actionId: Int) {
        if (actionId == NONE) return
        val app = ctx.applicationContext
        when (actionId) {
            ACTION_QUICK_PANEL -> toggleQuickPanel(app)
            QuickRowConfig.BACK -> {
                if (!ScreenshotAccessibilityService.performBack()) toast(app, "返回失败：请开启无障碍服务")
            }
            QuickRowConfig.SCREENSHOT -> ScreenShot.capture(app, "shortcut")
            QuickRowConfig.STEAM_MENU -> {
                if (StreamState.isStreaming) SteamGuide.sendSteamMenuKey()
                else toast(app, "仅在 Moonlight 串流中可用")
            }
            QuickRowConfig.SLEEP -> scope.launch {
                val r = PowerCtl.sleep(app)
                if (r.isFailure) toast(app, r.exceptionOrNull()?.message ?: "休眠失败")
            }
            QuickRowConfig.HUD_TOGGLE -> toggleHud(app)
            QuickRowConfig.AIRPLANE -> scope.launch {
                val cur = withContext(Dispatchers.IO) { QuickSys.read(app) }
                val want = !cur.flight
                val ok = withContext(Dispatchers.IO) { QuickSys.setFlight(app, want) }
                toast(app, if (ok) "飞行模式：${if (want) "已开启" else "已关闭"}" else "飞行模式：没能切换（${RootCapability.requirement()}）")
            }
            QuickRowConfig.PERF_MODE -> scope.launch {
                val cur = withContext(Dispatchers.IO) { QuickSys.read(app) }
                val next = ((cur.perfMode + 1) % 3 + 3) % 3
                val ok = withContext(Dispatchers.IO) { QuickSys.setPerfMode(app, next) }
                val label = QuickPerf.perfLabels.getOrElse(next) { "--" }
                toast(app, if (ok) "性能模式：$label" else "性能模式：没能切换（${RootCapability.requirement()}）")
            }
            QuickRowConfig.FAN_MODE -> scope.launch {
                val cur = withContext(Dispatchers.IO) { QuickSys.read(app) }
                val next = ((cur.fanMode + 1) % 5 + 5) % 5
                val ok = withContext(Dispatchers.IO) { QuickSys.setFanMode(app, next) }
                val label = QuickPerf.fanLabels.getOrElse(next) { "--" }
                toast(app, if (ok) "风扇模式：$label" else "风扇模式：没能切换（${RootCapability.requirement()}）")
            }
            QuickRowConfig.FRAME_GEN_MODE -> cycleFrameGenMode(app)
            QuickRowConfig.FRAME_GEN_ENGINE -> cycleFrameGenEngine(app)
            QuickRowConfig.STREAM_EXIT -> {
                if (!StreamState.isStreaming) {
                    toast(app, "仅在 Moonlight 串流中可用")
                } else {
                    MoonlightList.exitStreamAndReturn(app) { qr ->
                        val msg = if (qr.ok) {
                            if (qr.skipped) (qr.message ?: "已返回 DroidHand 主页") else "已退出串流"
                        } else qr.message ?: "退出串流失败"
                        toast(app, msg)
                    }
                }
            }
            QuickRowConfig.ALL -> {
                runCatching {
                    app.startActivity(
                        Intent(app, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                            .putExtra("open_settings", true)
                    )
                }
            }
        }
    }

    private fun toggleHud(ctx: Context) {
        val want = !Store.state.value.perfHud
        if (!want) {
            Store.update { it.copy(perfHud = false) }
            PerfHudService.stop(ctx)
            toast(ctx, "性能监控：已关闭")
            return
        }
        if (!RootEnhance.enabled) {
            toast(ctx, "性能 HUD：${RootCapability.requirement()}")
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { RootEnhance.active() }
            if (!ok) {
                toast(ctx, "性能 HUD：${RootCapability.requirement()}")
                return@launch
            }
            Store.update { it.copy(perfHud = true) }
            PerfHudService.start(ctx)
            toast(ctx, "性能监控：已开启")
        }
    }

    fun cycleFrameGenMode(ctx: Context, dir: Int = 1) {
        val app = ctx.applicationContext
        val s = Store.state.value
        val key = FrameGenManager.activeGameKey(app)
        val cur = FrameGenManager.resolveMode(s, key)
        val next = ((cur + dir) % 3 + 3) % 3
        // 游戏内：写入当前游戏的单独设置（与游戏管理同一份 frameGenModeByGame），不动全局默认；
        // 游戏外（无活跃游戏）：修改全局默认值。
        Store.update { st ->
            if (key != null) st.copy(frameGenModeByGame = st.frameGenModeByGame + (key to next.toString()))
            else st.copy(frameGenMode = next)
        }
        val live = FrameGenManager.canLiveUpdate(app)
        val suffix = when {
            key == null -> "（下次启动游戏生效）"
            live -> "（局内立即生效）"
            else -> "（下次启动生效）"
        }
        toast(app, (if (key != null) "本游戏前端插帧：" else "全局前端插帧：") + FrameGenManager.modeLabel(next) + suffix)
        if (live) scope.launch(Dispatchers.IO) { FrameGenManager.applyLiveConfig(app) }
    }

    fun cycleFrameGenEngine(ctx: Context, dir: Int = 1) {
        val app = ctx.applicationContext
        val s = Store.state.value
        val key = FrameGenManager.activeGameKey(app)
        val cur = FrameGenManager.resolveEngine(s, key).coerceIn(0, FrameGenManager.ENGINE_COUNT - 1)
        val next = ((cur + dir) % FrameGenManager.ENGINE_COUNT + FrameGenManager.ENGINE_COUNT) % FrameGenManager.ENGINE_COUNT
        // 游戏内：写入当前游戏的单独设置（与游戏管理同一份 frameGenEngineByGame），不动全局默认；
        // 游戏外（无活跃游戏）：修改全局默认值。
        Store.update { st ->
            if (key != null) st.copy(frameGenEngineByGame = st.frameGenEngineByGame + (key to next.toString()))
            else st.copy(frameGenEngine = next)
        }
        val live = FrameGenManager.canLiveUpdate(app)
        val suffix = when {
            key == null -> "（下次启动游戏生效）"
            live -> "（局内立即生效）"
            else -> "（下次启动生效）"
        }
        toast(app, (if (key != null) "本游戏插帧引擎：" else "全局插帧引擎：") + FrameGenManager.engineLabel(next) + suffix)
        if (live) scope.launch(Dispatchers.IO) { FrameGenManager.applyLiveConfig(app) }
    }
}
