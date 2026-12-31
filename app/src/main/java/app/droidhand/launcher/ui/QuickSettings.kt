package app.droidhand.launcher.ui

import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.HudConfig
import app.droidhand.launcher.data.QuickRowConfig
import app.droidhand.launcher.data.BleDetail
import app.droidhand.launcher.data.WifiDetail

/**
 * 快速设置面板（DroidHand 风格，root 版）。
 *
 * 右侧浮起的圆角玻璃卡片（796×956，距右 64、距上 60），颜色全部跟随 [LocalDroidHand]：
 * 浅色主题 = 白卡 + 淡灰行卡 + #1E6FD9 蓝；深色主题 = 深灰玻璃 + #59B4FF 蓝。
 * 焦点行用主页/设置页同款「4px 旋转渐变环 + 白色细边」；行序与逻辑不变：
 * 8 行 = 亮度 / 音量 / 蓝牙 / Wi-Fi / 性能选项 / 性能监控 / 休眠 / 系统设置（串流中追加「退出串流」共 9 行）。
 *
 * 四个二级视图共用同一张卡片（标题 / 底部提示条随页切换）：
 * - 性能监控：总开关 / 背景透明度（−＋ 与滑条）/ 显示栏位（8 个 chip）/ 栏位布局 / HUD 预览；
 * - 性能选项：性能模式（performance_mode 0/1/2）/ 风扇模式（fan_mode 0..4），写入需 root；
 * - Wi-Fi / 蓝牙：一级只显示连接状态 + ›，开关在二级页顶部；详情来自 root cmd wifi / BluetoothAdapter。
 */
private val PANEL_W = 796.dp
private val PANEL_H = 956.dp
private val PERF_PANEL_H = 700.dp
private val BLE_PANEL_H = 790.dp
private const val WIFI_LIST_MAX = 4

/** Wi-Fi 二级页按已保存网络条数收紧高度（0 条占位 54；每条 54 + 间距 8；上限仍是 956）。 */
private fun wifiPanelHeight(d: WifiDetail): Dp {
    val n = d.saved.size.coerceAtMost(WIFI_LIST_MAX)
    val listH = if (d.saved.isEmpty()) 54.dp else (n * 54 + (n - 1) * 8).dp
    return (720.dp + listH).coerceAtMost(PANEL_H)
}
private val PANEL_END = 64.dp
private val PANEL_TOP = 60.dp
/** 面板底部至少留出的空隙（可用高度收敛用；uiScale 放大时不至于顶出屏幕）。 */
private val PANEL_BOTTOM_MIN = 16.dp
private val PANEL_RADIUS = 32.dp
private val HEADER_H = 70.dp
private val ROW_H = 82.dp
private val ROW_GAP = 10.dp
private val ROW_RADIUS = 20.dp
private val FOOTER_H = 60.dp

enum class QuickRowKind { SLIDER, SUBPAGE, ACTION, TOGGLE, CYCLE }

/** 一行快速设置的定义：id 用于状态/按键匹配，title 用于显示，kind 决定控件样式。 */
data class QuickRow(
    val id: Int,
    val title: String,
    val kind: QuickRowKind,
    val defaultVisible: Boolean = true,
    val onlyStreaming: Boolean = false,
    val needsRoot: Boolean = false,
) {
    val kindLabel: String
        get() = when (kind) {
            QuickRowKind.SLIDER -> "滑条"
            QuickRowKind.SUBPAGE -> "二级页"
            QuickRowKind.ACTION -> "动作"
            QuickRowKind.TOGGLE -> "开关"
            QuickRowKind.CYCLE -> "循环"
        }
}

/** 行定义与可配置顺序。常规可见 8 行 + 可选行（默认隐藏）+ 串流专属行（串联时出现）。 */
object QuickItems {
    const val BRIGHT = QuickRowConfig.BRIGHT
    const val VOLUME = QuickRowConfig.VOLUME
    const val BLUETOOTH = QuickRowConfig.BLUETOOTH
    const val WIFI = QuickRowConfig.WIFI
    const val PERF = QuickRowConfig.PERF
    const val HUD = QuickRowConfig.HUD
    const val SLEEP = QuickRowConfig.SLEEP
    const val ALL = QuickRowConfig.ALL
    const val STREAM_EXIT = QuickRowConfig.STREAM_EXIT
    const val AIRPLANE = QuickRowConfig.AIRPLANE
    const val PERF_MODE = QuickRowConfig.PERF_MODE
    const val FAN_MODE = QuickRowConfig.FAN_MODE
    const val HUD_TOGGLE = QuickRowConfig.HUD_TOGGLE
    const val SCREENSHOT = QuickRowConfig.SCREENSHOT
    const val STEAM_MENU = QuickRowConfig.STEAM_MENU
    const val BACK = QuickRowConfig.BACK
    const val FRAME_GEN_MODE = QuickRowConfig.FRAME_GEN_MODE
    const val FRAME_GEN_ENGINE = QuickRowConfig.FRAME_GEN_ENGINE

    val allRows: List<QuickRow> = listOf(
        QuickRow(BRIGHT, "亮度", QuickRowKind.SLIDER),
        QuickRow(VOLUME, "音量", QuickRowKind.SLIDER),
        QuickRow(BLUETOOTH, "蓝牙", QuickRowKind.SUBPAGE),
        QuickRow(WIFI, "Wi-Fi", QuickRowKind.SUBPAGE),
        QuickRow(PERF, "性能选项", QuickRowKind.SUBPAGE),
        QuickRow(HUD, "性能监控", QuickRowKind.SUBPAGE),
        QuickRow(SLEEP, "休眠", QuickRowKind.ACTION),
        QuickRow(ALL, "系统设置", QuickRowKind.ACTION),
        QuickRow(STREAM_EXIT, "退出串流", QuickRowKind.ACTION, defaultVisible = true, onlyStreaming = true),
        QuickRow(AIRPLANE, "飞行模式", QuickRowKind.TOGGLE, defaultVisible = false, needsRoot = true),
        QuickRow(PERF_MODE, "性能模式", QuickRowKind.CYCLE, defaultVisible = false, needsRoot = true),
        QuickRow(FAN_MODE, "风扇模式", QuickRowKind.CYCLE, defaultVisible = false, needsRoot = true),
        QuickRow(HUD_TOGGLE, "性能监控 HUD", QuickRowKind.TOGGLE, defaultVisible = false, needsRoot = true),
        QuickRow(SCREENSHOT, "截屏", QuickRowKind.ACTION, defaultVisible = false),
        QuickRow(STEAM_MENU, "Steam 菜单键", QuickRowKind.ACTION, defaultVisible = true, onlyStreaming = true),
        QuickRow(BACK, "返回", QuickRowKind.ACTION),
        QuickRow(FRAME_GEN_MODE, "前端插帧模式", QuickRowKind.CYCLE),
        QuickRow(FRAME_GEN_ENGINE, "前端插帧引擎", QuickRowKind.CYCLE),
    )

    private val byId: Map<Int, QuickRow> = allRows.associateBy { it.id }

    val labels: List<String> = allRows.sortedBy { it.id }.map { it.title }

    /** 按配置顺序生成可见行；非串流时过滤串流专属行；隐藏列表保证至少一个非串流行可见。 */
    fun rowsFor(
        streaming: Boolean,
        order: List<Int> = QuickRowConfig.DEFAULT_ORDER,
        hidden: List<Int> = QuickRowConfig.DEFAULT_HIDDEN,
    ): List<QuickRow> {
        val hiddenSet = QuickRowConfig.normalizeHidden(hidden).toSet()
        val normalized = QuickRowConfig.normalizeOrder(order)
        val result = normalized.mapNotNull { id ->
            val row = byId[id] ?: return@mapNotNull null
            if (id in hiddenSet) return@mapNotNull null
            if (row.onlyStreaming && !streaming) return@mapNotNull null
            row
        }
        if (result.isNotEmpty()) return result
        return listOfNotNull(byId[BRIGHT])
    }

    fun configRows(order: List<Int>): List<QuickRow> {
        val normalized = QuickRowConfig.normalizeOrder(order)
        return normalized.mapNotNull { byId[it] }
    }

    fun rowOf(id: Int): QuickRow? = byId[id]
}

/** 「性能监控」二级页的可聚焦行：0 性能监控开关，1 透明度，2..9 八个栏位，10 栏位布局。 */
object QuickHud {
    const val PERF_ROW = 0
    const val ALPHA_ROW = 1
    const val ITEM_BASE = 2
    const val LAYOUT_ROW = ITEM_BASE + HudConfig.ITEM_COUNT
    const val ROW_COUNT = LAYOUT_ROW + 1
    val layoutLabels = listOf("自动吸附", "固定横条", "固定竖条")
    val layoutHints = listOf("顶部横条 / 贴边竖条", "不自动吸附", "不自动吸附")
    val sampleValues = listOf("120", "34%", "12%", "58%", "24%", "-3.6W", "78%", "2h17m")
    val sampleTemps = listOf("", "42°C", "39°C", "", "", "", "", "")
}

/** 「性能选项」二级页：0 性能模式，1 风扇模式；写入系统 settings（需 root）。 */
object QuickPerf {
    const val PERF_ROW = 0
    const val FAN_ROW = 1
    const val ROW_COUNT = 2
    /** performance_mode：0 正常 / 1 性能 / 2 高性能。 */
    val perfLabels = listOf("正常模式", "性能模式", "高性能模式")
    val perfHints = listOf("日常使用", "优先性能", "满频释放")
    /** fan_mode：0 关闭 / 1 安静 / 2 智能 / 3 运动 / 4 自定义。 */
    val fanLabels = listOf("关闭", "安静", "智能", "运动", "自定义")
}

/** 「Wi-Fi」「蓝牙」二级页：0 顶部总开关，1 打开系统设置；已保存网络 / 已配对设备只读不进焦点。 */
object QuickWifi {
    const val SWITCH_ROW = 0
    const val OPEN_ROW = 1
    const val ROW_COUNT = 2
}

object QuickBle {
    const val SWITCH_ROW = 0
    const val OPEN_ROW = 1
    const val ROW_COUNT = 2
}

/** 面板要显示的全部状态；开关/滑条值都来自 [app.droidhand.launcher.data.QuickSys] 读到的系统真实值。 */
data class QuickState(
    val clock: String,
    val battery: Int,
    val charging: Boolean,
    val brightness: Int,
    val volume: Int,
    val flight: Boolean,
    val bluetooth: Boolean,
    val wifi: Boolean,
    /** 性能监控悬浮 HUD（本应用设置，不是系统开关）。 */
    val perfHud: Boolean = false,
    /** HUD 背景透明度（0–80）。 */
    val hudAlpha: Int = HudConfig.ALPHA_DEFAULT,
    /** HUD 显示栏位位掩码。 */
    val hudItems: Int = HudConfig.ITEMS_ALL,
    /** HUD 布局（0 自动吸附 / 1 固定横条 / 2 固定竖条）。 */
    val hudLayout: Int = HudConfig.LAYOUT_AUTO,
    /** 性能模式（0 正常 / 1 性能 / 2 高性能；系统 settings performance_mode）。 */
    val perfMode: Int = 0,
    /** 风扇模式（0 关闭 / 1 安静 / 2 智能 / 3 运动 / 4 自定义；系统 settings fan_mode）。 */
    val fanMode: Int = 1,
    /** 前端插帧模式：0 关 / 1 补帧到 60 / 2 2x。 */
    val frameGenMode: Int = 0,
    /** 前端插帧引擎：0 LSFG 3.1 / 1 LSFG 4.0。 */
    val frameGenEngine: Int = 0,
    /** Wi-Fi 二级页 / 一级状态副标题的数据。 */
    val wifiDetail: WifiDetail = WifiDetail(),
    /** 蓝牙二级页 / 一级状态副标题的数据。 */
    val bleDetail: BleDetail = BleDetail(),
)

/** 快速设置全部配色，一次从 [DroidHandColors] 推出，保证浅/深主题一致。 */
private data class QsPalette(
    val dark: Boolean,
    val panelTop: Color,
    val panelBottom: Color,
    val panelBorder: Color,
    val sheen: Color,
    val sheenBottom: Color,
    val title: Color,
    val text: Color,
    val sub: Color,
    val icon: Color,
    val rowBg: Color,
    val rowBorder: Color,
    val focusBg: Color,
    val accent: Color,
    val toggleOn: Color,
    val toggleOff: Color,
    val track: Color,
    val fillStart: Color,
    val fillEnd: Color,
    val keyBg: Color,
    val keyBorder: Color,
    val keyText: Color,
    val footerLine: Color,
    val stepBg: Color,
    val stepBorder: Color,
    val chipOnBg: Color,
    val chipOnBorder: Color,
    val chipOffBg: Color,
    val chipOffBorder: Color,
    val chipOffText: Color,
    val checkOn: Color,
    val optOnBg: Color,
    val optOnBorder: Color,
    val optOffBg: Color,
    val optOffBorder: Color,
    val radioOff: Color,
    val noteBg: Color,
    val noteBorder: Color,
    val previewBackdrop: Color,
    val previewHudBg: Color,
    val dim: Color,
    val shadow: Color,
    val knob: Color,
)

private fun qsPalette(c: DroidHandColors, glass: Int = 75): QsPalette {
    val accent = c.name
    val pure = c.pureBlack
    return if (c.dark) {
        QsPalette(
            dark = true,
            panelTop = if (pure) c.bg.copy(alpha = (glass.coerceIn(30, 100) / 100f).coerceAtLeast(0.45f)) else c.surface.copy(alpha = glass.coerceIn(30, 100) / 100f),
            panelBottom = if (pure) c.bg.copy(alpha = (glass.coerceIn(30, 100) / 100f).coerceAtLeast(0.45f)) else c.bg.copy(alpha = glass.coerceIn(30, 100) / 100f),
            panelBorder = c.text.copy(alpha = if (pure) 0.14f else 0.16f),
            sheen = c.text.copy(alpha = 0.09f),
            sheenBottom = c.shade.copy(alpha = 0.10f),
            title = c.text,
            text = c.text,
            sub = c.sub,
            icon = c.text.copy(alpha = 0.92f),
            rowBg = c.text.copy(alpha = if (pure) 0.04f else 0.055f),
            rowBorder = c.text.copy(alpha = if (pure) 0.08f else 0.07f),
            focusBg = c.surface,
            accent = accent,
            toggleOn = accent,
            toggleOff = c.text.copy(alpha = 0.18f),
            track = c.text.copy(alpha = 0.16f),
            fillStart = c.nameEnd,
            fillEnd = accent,
            keyBg = c.text.copy(alpha = 0.09f),
            keyBorder = c.text.copy(alpha = 0.18f),
            keyText = c.text,
            footerLine = c.text.copy(alpha = 0.08f),
            stepBg = c.text.copy(alpha = 0.06f),
            stepBorder = c.text.copy(alpha = 0.14f),
            chipOnBg = accent.copy(alpha = 0.15f),
            chipOnBorder = accent.copy(alpha = 0.62f),
            chipOffBg = c.text.copy(alpha = 0.05f),
            chipOffBorder = c.text.copy(alpha = 0.09f),
            chipOffText = c.text.copy(alpha = 0.72f),
            checkOn = c.bg,
            optOnBg = accent.copy(alpha = 0.15f),
            optOnBorder = accent.copy(alpha = 0.65f),
            optOffBg = c.text.copy(alpha = 0.04f),
            optOffBorder = c.text.copy(alpha = 0.08f),
            radioOff = c.text.copy(alpha = 0.38f),
            noteBg = if (pure) c.surface else c.text.copy(alpha = 0.04f),
            noteBorder = c.text.copy(alpha = 0.08f),
            previewBackdrop = if (pure) c.surface else DArt.qsPreviewBackdropDark,
            previewHudBg = DArt.qsPreviewHudBg,
            dim = DArt.qsPreviewDimDark,
            shadow = c.shade,
            knob = c.mediaOn,
        )
    } else {
        QsPalette(
            dark = false,
            panelTop = c.surface.copy(alpha = glass.coerceIn(30, 100) / 100f),
            panelBottom = c.bg.copy(alpha = glass.coerceIn(30, 100) / 100f),
            panelBorder = c.text.copy(alpha = 0.08f),
            sheen = c.mediaOn.copy(alpha = 0.5f),
            sheenBottom = c.text.copy(alpha = 0.03f),
            title = c.text,
            text = c.text,
            sub = c.sub,
            icon = c.text.copy(alpha = 0.85f),
            rowBg = c.bg,
            rowBorder = c.text.copy(alpha = 0.06f),
            focusBg = c.surface,
            accent = accent,
            toggleOn = accent,
            toggleOff = c.controlOff,
            track = c.text.copy(alpha = 0.12f),
            fillStart = c.nameEnd,
            fillEnd = accent,
            keyBg = c.text.copy(alpha = 0.04f),
            keyBorder = c.text.copy(alpha = 0.16f),
            keyText = c.text,
            footerLine = c.text.copy(alpha = 0.08f),
            stepBg = c.text.copy(alpha = 0.04f),
            stepBorder = c.text.copy(alpha = 0.14f),
            chipOnBg = accent.copy(alpha = 0.10f),
            chipOnBorder = accent.copy(alpha = 0.55f),
            chipOffBg = c.text.copy(alpha = 0.03f),
            chipOffBorder = c.text.copy(alpha = 0.08f),
            chipOffText = c.sub,
            checkOn = c.onAccent,
            optOnBg = accent.copy(alpha = 0.10f),
            optOnBorder = accent.copy(alpha = 0.60f),
            optOffBg = c.text.copy(alpha = 0.03f),
            optOffBorder = c.text.copy(alpha = 0.07f),
            radioOff = c.text.copy(alpha = 0.30f),
            noteBg = c.text.copy(alpha = 0.025f),
            noteBorder = c.text.copy(alpha = 0.06f),
            previewBackdrop = DArt.qsPreviewBackdropLight,
            previewHudBg = DArt.qsPreviewHudBg,
            dim = DArt.qsPreviewDimLight,
            shadow = c.shade.copy(alpha = 0.40f),
            knob = c.mediaOn,
        )
    }
}

/**
 * 快速设置面板：右侧滑入。按键由 App / GlobalQuickPanel 统一分发（上下移位、左右调滑条、A/B），
 * 触摸点按某一行时通过 [onPick] 交给上层做「移焦点 + 激活」。
 */
@Composable
fun QuickSettings(
    index: Int,
    st: QuickState,
    onPick: (Int) -> Unit,
    /** 触摸拖滑条：(行, 0..100)。鼠标/手指拖动和顶部点按都走这里。 */
    onSlide: (Int, Int) -> Unit,
    /** 点面板外侧空白处关闭（B / HOME / 点外侧三种关闭方式之一）。 */
    onClose: () -> Unit,
    hudSubOpen: Boolean = false,
    hudSubIndex: Int = 0,
    onHudSubPick: (Int) -> Unit = {},
    onHudSubClose: () -> Unit = {},
    onHudAlpha: (Int) -> Unit = {},
    onHudPerf: (Boolean) -> Unit = {},
    onHudItem: (Int, Boolean) -> Unit = { _, _ -> },
    onHudLayout: (Int) -> Unit = {},
    perfSubOpen: Boolean = false,
    perfSubIndex: Int = 0,
    onPerfSubPick: (Int) -> Unit = {},
    onPerfSubClose: () -> Unit = {},
    onPerfMode: (Int) -> Unit = {},
    onFanMode: (Int) -> Unit = {},
    wifiSubOpen: Boolean = false,
    wifiSubIndex: Int = 0,
    onWifiSubPick: (Int) -> Unit = {},
    onWifiSubClose: () -> Unit = {},
    onWifiToggle: (Boolean) -> Unit = {},
    onOpenWifiSettings: () -> Unit = {},
    onWifiRefresh: () -> Unit = {},
    bleSubOpen: Boolean = false,
    bleSubIndex: Int = 0,
    onBleSubPick: (Int) -> Unit = {},
    onBleSubClose: () -> Unit = {},
    onBleToggle: (Boolean) -> Unit = {},
    onOpenBleSettings: () -> Unit = {},
    /** Moonlight 串流中：一级面板追加串流专属行。 */
    streaming: Boolean = false,
    /** 快速设置行顺序 / 隐藏列表（来自设置页「快速设置项目」）。 */
    rowOrder: List<Int> = QuickRowConfig.DEFAULT_ORDER,
    rowHidden: List<Int> = QuickRowConfig.DEFAULT_HIDDEN,
    /** 主题设置：面板玻璃透明度 / 宽度 0 标准 1 宽 2 全屏 / 滑出侧 0 右 1 左 / 是否显示图标。 */
    panelGlass: Int = 75,
    panelWidth: Int = 0,
    panelSide: Int = 0,
    showIcons: Boolean = true,
) {
    val c = LocalDroidHand.current
    val pal = remember(c, panelGlass) { qsPalette(c, panelGlass) }
    val panelW = when (panelWidth.coerceIn(0, 2)) { 1 -> 920.dp; 2 -> 1240.dp; else -> PANEL_W }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val slide by animateDpAsState(
        targetValue = if (shown) 0.dp else if (panelSide == 1) -(panelW + PANEL_END) else panelW + PANEL_END,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "qsSlide"
    )
    val fade by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(160),
        label = "qsFade"
    )
    val angle = sweepAngle()
    val shape = RoundedCornerShape(PANEL_RADIUS)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 可用高度收敛：uiScale 放大时固定 956dp 面板可能顶出屏幕，限制在可视高度内；
        // 内容区仍保持原几何，放不下时由各二级/一级 Body 自己 verticalScroll。
        val maxPanelH = (maxHeight - PANEL_TOP - PANEL_BOTTOM_MIN).coerceAtLeast(160.dp)
        // 二级页按内容收紧高度（性能选项 / Wi-Fi 列表条数 / 蓝牙固定高度），主页面保持 956。
        val targetPanelH = when {
            perfSubOpen -> PERF_PANEL_H
            wifiSubOpen -> wifiPanelHeight(st.wifiDetail)
            bleSubOpen -> BLE_PANEL_H
            else -> PANEL_H
        }.coerceAtMost(maxPanelH)
        val panelH by animateDpAsState(
            targetValue = targetPanelH,
            animationSpec = tween(200, easing = FastOutSlowInEasing),
            label = "qsPanelH"
        )

        Box(
            Modifier
                .fillMaxSize()
                .background(pal.dim.copy(alpha = pal.dim.alpha * fade))
                .blockTouches()
                // 点面板之外：二级页返回一级；一级关闭面板。
                .pointerInput(hudSubOpen, perfSubOpen, wifiSubOpen, bleSubOpen, targetPanelH) {
                    detectTapGestures { off ->
                        val right: Float
                        val left: Float
                        if (panelSide == 1) {
                            left = PANEL_END.toPx()
                            right = left + panelW.toPx()
                        } else {
                            right = size.width - PANEL_END.toPx()
                            left = right - panelW.toPx()
                        }
                        val top = PANEL_TOP.toPx()
                        val bottom = top + targetPanelH.toPx()
                        val inside = off.x >= left && off.x <= right && off.y >= top && off.y <= bottom
                        if (!inside) {
                            when {
                                hudSubOpen -> onHudSubClose()
                                perfSubOpen -> onPerfSubClose()
                                wifiSubOpen -> onWifiSubClose()
                                bleSubOpen -> onBleSubClose()
                                else -> onClose()
                            }
                        }
                    }
                }
        ) {
            Column(
                Modifier
                    .align(if (panelSide == 1) Alignment.TopStart else Alignment.TopEnd)
                    .padding(top = PANEL_TOP, start = if (panelSide == 1) PANEL_END else 0.dp, end = if (panelSide == 1) 0.dp else PANEL_END)
                    .offset(x = slide)
                    .width(panelW)
                    .height(panelH)
                    .shadow(
                        elevation = 24.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = pal.shadow.copy(alpha = 0.30f),
                        spotColor = pal.shadow.copy(alpha = 0.50f),
                    )
                    .clip(shape)
                    .drawBehind {
                        val r = CornerRadius(PANEL_RADIUS.toPx())
                        drawRoundRect(
                            brush = Brush.verticalGradient(listOf(pal.panelTop, pal.panelBottom)),
                            cornerRadius = r
                        )
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                0f to pal.sheen,
                                0.36f to Color.Transparent,
                                0.70f to Color.Transparent,
                                1f to pal.sheenBottom,
                            ),
                            cornerRadius = r
                        )
                        drawRoundRect(
                            color = pal.panelBorder,
                            cornerRadius = r,
                            style = Stroke(1.5.dp.toPx())
                        )
                    }
                    .padding(start = 36.dp, end = 36.dp, top = 30.dp, bottom = 24.dp)
            ) {
                val title = when {
                    hudSubOpen -> "性能监控"
                    perfSubOpen -> "性能选项"
                    wifiSubOpen -> "Wi-Fi"
                    bleSubOpen -> "蓝牙"
                    else -> "快速设置"
                }
                HeaderBar(title, st, pal, c)
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when {
                        hudSubOpen -> HudBody(
                            st = st,
                            index = hudSubIndex,
                            pal = pal,
                            angle = angle,
                            onPick = onHudSubPick,
                            onHudAlpha = onHudAlpha,
                            onHudPerf = onHudPerf,
                            onHudItem = onHudItem,
                            onHudLayout = onHudLayout,
                        )
                        perfSubOpen -> PerfBody(
                            st = st,
                            index = perfSubIndex,
                            pal = pal,
                            angle = angle,
                            onPick = onPerfSubPick,
                            onPerfMode = onPerfMode,
                            onFanMode = onFanMode,
                        )
                        wifiSubOpen -> WifiBody(
                            st = st,
                            index = wifiSubIndex,
                            pal = pal,
                            angle = angle,
                            onPick = onWifiSubPick,
                            onToggle = onWifiToggle,
                            onOpenSettings = onOpenWifiSettings,
                            onRefresh = onWifiRefresh,
                        )
                        bleSubOpen -> BleBody(
                            st = st,
                            index = bleSubIndex,
                            pal = pal,
                            angle = angle,
                            onPick = onBleSubPick,
                            onToggle = onBleToggle,
                            onOpenSettings = onOpenBleSettings,
                        )
                        else -> MainBody(
                            st = st,
                            index = index,
                            pal = pal,
                            angle = angle,
                            onPick = onPick,
                            onSlide = onSlide,
                            streaming = streaming,
                            rowOrder = rowOrder,
                            rowHidden = rowHidden,
                            showIcons = showIcons,
                        )
                    }
                }
                Footer(
                    pal = pal,
                    mode = when {
                        hudSubOpen -> 1
                        perfSubOpen -> 2
                        wifiSubOpen || bleSubOpen -> 3
                        else -> 0
                    },
                    mainId = index,
                    streaming = streaming,
                    rowOrder = rowOrder,
                    rowHidden = rowHidden,
                )
            }
        }
    }
}

// ── 卡片骨架 ───────────────────────────────────────────────────────────

/** 顶栏：标题 + 右侧状态（时间 / Wi-Fi 或飞行模式 / 电池 + 百分比 + 充电闪电）。 */
@Composable
private fun HeaderBar(title: String, st: QuickState, pal: QsPalette, c: DroidHandColors) {
    Row(
        Modifier.fillMaxWidth().height(HEADER_H).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            color = pal.title,
            fontSize = 36.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp
        )
        Spacer(Modifier.weight(1f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                st.clock,
                color = pal.title,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.4.sp
            )
            if (st.flight) {
                AirplaneGlyph(pal.title, 34.dp)
            } else {
                // 与主页顶栏同口径：蓝牙 / Wi-Fi 开着才显示，关掉就隐藏，不画假状态图标。
                if (st.bluetooth) Glyph(Glyph.BLUETOOTH, pal.title, 34.dp, strokeWidth = 3.dp)
                if (st.wifi) Glyph(Glyph.WIFI, pal.title, 44.dp, strokeWidth = 3.2.dp)
            }
            BatteryGlyph(st.battery, pal.title, 50.dp, strokeWidth = 3.4.dp)
            Text(
                "${st.battery}%",
                color = pal.title,
                fontSize = DType.body,
                fontWeight = FontWeight.Medium
            )
            if (st.charging) ChargeBoltGlyph(chargeGreen(c.bg), 24.dp)
        }
    }
}

/** 底部按键提示条：线 + 右对齐的「徽标 + 文案」。mode 0 一级 / 1 性能监控 / 2 性能选项 / 3 Wi-Fi·蓝牙。 */
@Composable
private fun Footer(
    pal: QsPalette,
    mode: Int,
    mainId: Int = 0,
    streaming: Boolean = false,
    rowOrder: List<Int> = QuickRowConfig.DEFAULT_ORDER,
    rowHidden: List<Int> = QuickRowConfig.DEFAULT_HIDDEN,
) {
    val hints = when (mode) {
        1 -> listOf(QsHint(2, "选行"), QsHint(3, "调节"), QsHint(0, "切换"), QsHint(1, "返回"))
        2 -> listOf(QsHint(2, "选行"), QsHint(3, "调节"), QsHint(0, "切换档位"), QsHint(1, "返回"))
        3 -> listOf(QsHint(2, "选行"), QsHint(0, "切换/打开"), QsHint(1, "返回"))
        else -> when (QuickItems.rowsFor(streaming, rowOrder, rowHidden).firstOrNull { it.id == mainId }?.kind) {
            QuickRowKind.SLIDER -> listOf(QsHint(2, "选行"), QsHint(3, "调节"), QsHint(1, "返回"))
            QuickRowKind.TOGGLE -> listOf(QsHint(2, "选行"), QsHint(0, "切换"), QsHint(1, "返回"))
            QuickRowKind.CYCLE -> listOf(QsHint(2, "选行"), QsHint(3, "切换档位"), QsHint(0, "切换"), QsHint(1, "返回"))
            else -> listOf(QsHint(2, "选行"), QsHint(0, "打开"), QsHint(1, "返回"))
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(pal.footerLine))
        Row(
            Modifier.fillMaxWidth().height(FOOTER_H - 1.dp).padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(26.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            hints.forEach { h ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    KeyBadge(h.badge, pal)
                    Text(h.label, color = pal.sub, fontSize = DType.bodySm, fontWeight = FontWeight.Normal)
                }
            }
        }
    }
}

private data class QsHint(val badge: Int, val label: String)

/** badge: 0 = A, 1 = B, 2 = ▲▼, 3 = ◀▶ */
@Composable
private fun KeyBadge(badge: Int, pal: QsPalette) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        Modifier
            .height(32.dp)
            .widthIn(min = 36.dp)
            .clip(shape)
            .background(pal.keyBg)
            .border(1.5.dp, pal.keyBorder, shape)
            .padding(horizontal = if (badge == 2 || badge == 3) 8.dp else 10.dp),
        contentAlignment = Alignment.Center
    ) {
        when (badge) {
            2 -> Canvas(Modifier.size(26.dp, 20.dp)) {
                val w = size.width
                val h = size.height
                drawPath(Path().apply {
                    moveTo(w * 0.27f, h * 0.15f); lineTo(w * 0.46f, h * 0.55f); lineTo(w * 0.08f, h * 0.55f); close()
                }, pal.keyText)
                drawPath(Path().apply {
                    moveTo(w * 0.73f, h * 0.85f); lineTo(w * 0.54f, h * 0.45f); lineTo(w * 0.92f, h * 0.45f); close()
                }, pal.keyText)
            }
            3 -> Canvas(Modifier.size(26.dp, 20.dp)) {
                val w = size.width
                val h = size.height
                drawPath(Path().apply {
                    moveTo(w * 0.08f, h * 0.5f); lineTo(w * 0.35f, h * 0.2f); lineTo(w * 0.35f, h * 0.8f); close()
                }, pal.keyText)
                drawPath(Path().apply {
                    moveTo(w * 0.92f, h * 0.5f); lineTo(w * 0.65f, h * 0.2f); lineTo(w * 0.65f, h * 0.8f); close()
                }, pal.keyText)
            }
            else -> Text(
                if (badge == 0) "A" else "B",
                color = pal.keyText,
                fontSize = DType.caption,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/** 一级 / 二级通用行卡片：普通行 = rowBg + 1px 细边；焦点行 = focusBg + 4px 旋转渐变环。 */
@Composable
private fun RowCard(
    focused: Boolean,
    pal: QsPalette,
    angle: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = ROW_H,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(ROW_RADIUS)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .then(
                if (focused) Modifier.shadow(
                    10.dp,
                    shape,
                    clip = false,
                    ambientColor = pal.shadow.copy(alpha = 0.22f),
                    spotColor = pal.shadow.copy(alpha = 0.32f),
                ) else Modifier
            )
            .clip(shape)
            .drawBehind {
                if (focused) {
                    drawRoundRect(color = pal.focusBg, cornerRadius = CornerRadius(ROW_RADIUS.toPx()))
                    val inset = 2.dp.toPx()
                    drawRoundRect(
                        brush = sweepBrush(size.width, size.height, angle),
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - inset * 2, size.height - inset * 2),
                        cornerRadius = CornerRadius((ROW_RADIUS - 2.dp).toPx()),
                        style = Stroke(4.dp.toPx())
                    )
                } else {
                    drawRoundRect(color = pal.rowBg, cornerRadius = CornerRadius(ROW_RADIUS.toPx()))
                    drawRoundRect(
                        color = pal.rowBorder,
                        cornerRadius = CornerRadius(ROW_RADIUS.toPx()),
                        style = Stroke(1.dp.toPx())
                    )
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.CenterStart,
        content = content
    )
}

/** 一级面板：9 行（亮度 / 音量 / 飞行 / 蓝牙 / Wi-Fi / 性能选项 / 性能监控 / 休眠 / 系统设置；串流中多「退出串流」共 10 行）。 */
@Composable
private fun MainBody(
    st: QuickState,
    index: Int,
    pal: QsPalette,
    angle: Float,
    onPick: (Int) -> Unit,
    onSlide: (Int, Int) -> Unit,
    streaming: Boolean = false,
    rowOrder: List<Int> = QuickRowConfig.DEFAULT_ORDER,
    rowHidden: List<Int> = QuickRowConfig.DEFAULT_HIDDEN,
    showIcons: Boolean = true,
) {
    val rows = QuickItems.rowsFor(streaming, rowOrder, rowHidden)
    val rowH = if (streaming) 74.dp else ROW_H
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 8/9 行超过面板内容区高度时靠滚动；保证当前焦点行始终整行可见。
        val viewH = with(density) { maxHeight.toPx() }
        val stepPx = with(density) { (rowH + ROW_GAP).toPx() }
        val rowPx = with(density) { rowH.toPx() }
        LaunchedEffect(rows.size, index, scroll.maxValue) {
            val pos = rows.indexOfFirst { it.id == index }
            if (pos < 0) return@LaunchedEffect
            val top = stepPx * pos
            val bottom = top + rowPx
            val delta = when {
                top < scroll.value -> top - scroll.value
                bottom > scroll.value + viewH -> bottom - (scroll.value + viewH)
                else -> 0f
            }
            if (delta != 0f) {
                scroll.animateScrollTo((scroll.value + delta).toInt().coerceIn(0, scroll.maxValue))
            }
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP)
        ) {
            rows.forEach { row ->
                val focused = index == row.id
                val value = when (row.id) {
                    QuickItems.BRIGHT -> st.brightness
                    QuickItems.VOLUME -> st.volume
                    else -> 0
                }
                val subHint = when (row.id) {
                    QuickItems.PERF -> {
                        val p = QuickPerf.perfLabels.getOrElse(st.perfMode.coerceIn(0, 2)) { "--" }
                        val f = QuickPerf.fanLabels.getOrElse(st.fanMode.coerceIn(0, 4)) { "--" }
                        "$p · $f"
                    }
                    QuickItems.HUD -> if (st.perfHud) "已开启" else "关闭"
                    QuickItems.WIFI -> wifiStatusText(st.wifi, st.wifiDetail)
                    QuickItems.BLUETOOTH -> bleStatusText(st.bluetooth, st.bleDetail)
                    QuickItems.STREAM_EXIT -> "取消 PC 会话"
                    QuickItems.PERF_MODE -> QuickPerf.perfLabels.getOrElse(st.perfMode.coerceIn(0, 2)) { "--" }
                    QuickItems.FAN_MODE -> QuickPerf.fanLabels.getOrElse(st.fanMode.coerceIn(0, 4)) { "--" }
                    QuickItems.BACK -> "发送返回"
                    QuickItems.FRAME_GEN_MODE -> app.droidhand.launcher.data.FrameGenManager.modeLabel(st.frameGenMode)
                    QuickItems.FRAME_GEN_ENGINE -> app.droidhand.launcher.data.FrameGenManager.engineLabel(st.frameGenEngine)
                    else -> null
                }
                val iconDim = when (row.id) {
                    QuickItems.BLUETOOTH -> !st.bluetooth
                    QuickItems.WIFI -> !st.wifi
                    else -> false
                }
                RowCard(focused, pal, angle, onClick = { onPick(row.id) }, height = rowH) {
                    Row(
                        Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (showIcons) QuickRowIcon(row.id, pal.icon.copy(alpha = if (iconDim) 0.45f else 1f))
                        Text(
                            row.title,
                            color = pal.text,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1
                        )
                        when (row.kind) {
                            QuickRowKind.SLIDER -> {
                                SliderControl(
                                    value = value,
                                    pal = pal,
                                    modifier = Modifier.weight(1f).height(64.dp),
                                    label = row.title,
                                ) { onSlide(row.id, it) }
                                Text(
                                    "$value%",
                                    color = pal.accent,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(62.dp)
                                )
                            }
                            QuickRowKind.TOGGLE -> {
                                Spacer(Modifier.weight(1f))
                                val on = when (row.id) {
                                    QuickItems.AIRPLANE -> st.flight
                                    QuickItems.HUD_TOGGLE -> st.perfHud
                                    else -> false
                                }
                                QuickSwitch(on, pal)
                            }
                            QuickRowKind.CYCLE -> {
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "‹ ${subHint ?: "--"} ›",
                                    color = pal.accent,
                                    fontSize = DType.body,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                            QuickRowKind.SUBPAGE, QuickRowKind.ACTION -> {
                                if (subHint != null) {
                                    Text(
                                        subHint,
                                        color = pal.sub,
                                        fontSize = DType.body,
                                        fontWeight = FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.weight(1f)
                                    )
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                                ChevronGlyph(pal.sub, 26.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun QuickRowIcon(id: Int, tint: Color) {
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        when (id) {
            QuickItems.BRIGHT -> SunGlyph(tint, 36.dp)
            QuickItems.VOLUME -> SpeakerGlyph(tint, 34.dp)
            QuickItems.BLUETOOTH -> Glyph(Glyph.BLUETOOTH, tint, 36.dp, strokeWidth = 3.dp)
            QuickItems.WIFI -> Glyph(Glyph.WIFI, tint, 40.dp, strokeWidth = 3.2.dp)
            QuickItems.PERF -> GaugeGlyph(tint, 36.dp)
            QuickItems.HUD -> MonitorGlyph(tint, 36.dp)
            QuickItems.SLEEP -> SleepGlyph(tint, 36.dp)
            QuickItems.STREAM_EXIT -> Glyph(Glyph.POWER, tint, 36.dp, strokeWidth = 3.dp)
            QuickItems.AIRPLANE -> AirplaneGlyph(tint, 36.dp)
            QuickItems.PERF_MODE -> GaugeGlyph(tint, 36.dp)
            QuickItems.FAN_MODE -> FanGlyph(tint, 36.dp)
            QuickItems.HUD_TOGGLE -> MonitorGlyph(tint, 36.dp)
            QuickItems.SCREENSHOT -> Glyph(Glyph.ALBUM, tint, 34.dp, strokeWidth = 3.dp)
            QuickItems.STEAM_MENU -> Glyph(Glyph.CONTROLLER, tint, 34.dp, strokeWidth = 3.dp)
            QuickItems.BACK -> Glyph(Glyph.PAD_LEFT, tint, 34.dp, strokeWidth = 3.dp)
            QuickItems.FRAME_GEN_MODE -> GaugeGlyph(tint, 36.dp)
            QuickItems.FRAME_GEN_ENGINE -> MonitorGlyph(tint, 36.dp)
            else -> GridGlyph(tint, 34.dp)
        }
    }
}

@Composable
private fun FanGlyph(tint: Color, dim: Dp) {
    Canvas(Modifier.size(dim)) {
        val s = size.minDimension
        val c = Offset(s / 2f, s / 2f)
        val lw = s * 0.07f
        drawCircle(tint, s * 0.10f, c)
        for (i in 0..3) {
            val a = Math.toRadians(i * 90.0 + 20.0)
            val p = Path().apply {
                val x1 = c.x + kotlin.math.cos(a).toFloat() * s * 0.16f
                val y1 = c.y + kotlin.math.sin(a).toFloat() * s * 0.16f
                val x2 = c.x + kotlin.math.cos(a).toFloat() * s * 0.44f
                val y2 = c.y + kotlin.math.sin(a).toFloat() * s * 0.44f
                moveTo(x1, y1)
                lineTo(x2, y2)
            }
            drawPath(p, tint, style = Stroke(lw, cap = StrokeCap.Round))
            val tip = Path().apply {
                val x = c.x + kotlin.math.cos(a).toFloat() * s * 0.44f
                val y = c.y + kotlin.math.sin(a).toFloat() * s * 0.44f
                val na = a + Math.PI / 2.6
                val nb = a - Math.PI / 2.6
                moveTo(x + kotlin.math.cos(a).toFloat() * s * 0.12f, y + kotlin.math.sin(a).toFloat() * s * 0.12f)
                lineTo(x + kotlin.math.cos(na).toFloat() * s * 0.10f, y + kotlin.math.sin(na).toFloat() * s * 0.10f)
                lineTo(x + kotlin.math.cos(nb).toFloat() * s * 0.10f, y + kotlin.math.sin(nb).toFloat() * s * 0.10f)
                close()
            }
            drawPath(tip, tint)
        }
    }
}

/** 一级 / 二级共用的连接状态文案：已连接 · SSID / 已开启 · 未连接 / 关闭。 */
private fun wifiStatusText(enabled: Boolean, d: WifiDetail): String =
    if (!enabled) "关闭"
    else if (d.connected && !d.ssid.isNullOrBlank()) "已连接 · ${d.ssid}"
    else "已开启 · 未连接"

private fun bleStatusText(enabled: Boolean, d: BleDetail): String =
    if (!enabled) "关闭"
    else d.connected.firstOrNull()?.name?.takeIf { it.isNotBlank() }?.let { "已连接 · $it" }
        ?: "已开启 · 未连接设备"

private fun signalLabel(rssi: Int): String = when {
    rssi >= -55 -> "强"
    rssi >= -70 -> "中"
    else -> "弱"
}

private fun bandLabel(mhz: Int): String = when {
    mhz >= 5900 -> "6 GHz"
    mhz >= 4900 -> "5 GHz"
    mhz > 0 -> "2.4 GHz"
    else -> "--"
}

// ── 二级页：性能监控 ───────────────────────────────────────────────────

private fun previewLines(mask: Int): List<String> {
    val parts = ArrayList<String>()
    for (i in HudConfig.displayOrder) {
        if (HudConfig.hasItem(mask, i)) {
            if (i == 7) {
                parts.add("${HudConfig.TIME_LABEL_DISCHARGE} ${QuickHud.sampleValues[i]}")
            } else {
                val t = QuickHud.sampleTemps[i]
                val v = if (t.isEmpty()) QuickHud.sampleValues[i] else "${QuickHud.sampleValues[i]} $t"
                parts.add("${HudConfig.itemLabels[i]} $v")
            }
        }
    }
    if (parts.isEmpty()) return listOf("")
    if (parts.size <= 4) return listOf(parts.joinToString(" | "))
    val half = (parts.size + 1) / 2
    return listOf(
        parts.take(half).joinToString(" | "),
        parts.drop(half).joinToString(" | "),
    )
}

@Composable
private fun HudBody(
    st: QuickState,
    index: Int,
    pal: QsPalette,
    angle: Float,
    onPick: (Int) -> Unit,
    onHudAlpha: (Int) -> Unit,
    onHudPerf: (Boolean) -> Unit,
    onHudItem: (Int, Boolean) -> Unit,
    onHudLayout: (Int) -> Unit,
) {
    val alpha = HudConfig.clampAlpha(st.hudAlpha)
    val mask = HudConfig.effectiveMask(st.hudItems)
    val layout = HudConfig.clampLayout(st.hudLayout)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        // 性能监控总开关
        RowCard(
            focused = index == QuickHud.PERF_ROW,
            pal = pal,
            angle = angle,
            onClick = {
                onPick(QuickHud.PERF_ROW)
                onHudPerf(!st.perfHud)
            }
        ) {
            Row(
                Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    MonitorGlyph(pal.icon, 36.dp)
                }
                Text("性能监控", color = pal.text, fontSize = 30.sp, fontWeight = FontWeight.Normal)
                Spacer(Modifier.weight(1f))
                QuickSwitch(st.perfHud, pal)
            }
        }

        Spacer(Modifier.height(14.dp))

        // 背景透明度卡片
        AlphaCard(
            focused = index == QuickHud.ALPHA_ROW,
            pal = pal,
            angle = angle,
            alpha = alpha,
            onFocus = { onPick(QuickHud.ALPHA_ROW) },
            onAlpha = onHudAlpha,
        )

        Spacer(Modifier.height(18.dp))
        SectionHeader("显示栏位", "至少保留 1 项 · 取消后立即重排", pal)
        Spacer(Modifier.height(10.dp))

        // 显示栏位：4 列 × 2 行
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val cols = 4
            val rows = (HudConfig.ITEM_COUNT + cols - 1) / cols
            for (r in 0 until rows) {
                Row(
                    Modifier.fillMaxWidth().height(60.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    for (col in 0 until cols) {
                        val pos = r * cols + col
                        val id = if (pos < HudConfig.displayOrder.size) HudConfig.displayOrder[pos] else -1
                        if (id >= 0) {
                            val rowIdx = QuickHud.ITEM_BASE + pos
                            val on = HudConfig.hasItem(mask, id)
                            HudChip(
                                label = HudConfig.itemLabels[id],
                                on = on,
                                focused = index == rowIdx,
                                pal = pal,
                                angle = angle,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onClick = {
                                    onPick(rowIdx)
                                    onHudItem(id, !on)
                                }
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("栏位布局", null, pal)
        Spacer(Modifier.height(10.dp))

        Row(
            Modifier.fillMaxWidth().height(76.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            for (i in 0 until 3) {
                val selected = layout == i
                OptCard(
                    selected = selected,
                    focused = index == QuickHud.LAYOUT_ROW && selected,
                    pal = pal,
                    angle = angle,
                    label = QuickHud.layoutLabels[i],
                    hint = QuickHud.layoutHints[i],
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = {
                        onPick(QuickHud.LAYOUT_ROW)
                        onHudLayout(i)
                    }
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("HUD 预览", null, pal)
        Spacer(Modifier.height(10.dp))

        val previewLines = previewLines(mask)
        val twoLine = previewLines.size > 1
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (twoLine) 96.dp else 66.dp)
                .clip(RoundedCornerShape(if (twoLine) 28.dp else 33.dp))
                .background(pal.previewBackdrop),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(pal.previewHudBg.copy(alpha = alpha / 100f))
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                previewLines.forEach { line ->
                    Text(
                        line,
                        color = pal.knob,
                        fontSize = if (twoLine) 17.sp else 20.sp,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, note: String?, pal: QsPalette) {
    // 标题 27sp 的行高大于 28dp：用最小高度让 Row 按文字自然撑开，避免上下裁字。
    Row(
        Modifier.fillMaxWidth().heightIn(min = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier
                .width(5.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(2.5.dp))
                .background(pal.accent)
        )
        Text(title, color = pal.text, fontSize = 27.sp, fontWeight = FontWeight.Medium)
        if (note != null) {
            Spacer(Modifier.weight(1f))
            Text(
                note,
                color = pal.sub,
                fontSize = 21.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AlphaCard(
    focused: Boolean,
    pal: QsPalette,
    angle: Float,
    alpha: Int,
    onFocus: () -> Unit,
    onAlpha: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(ROW_RADIUS)
    // 字体缩放拉大时内容会变高，按字号倍率补足卡片高度，避免底部 0%/80% 标签被裁。
    val fs = LocalDensity.current.fontScale
    val cardH = 136.dp + ((fs - 1f).coerceAtLeast(0f) * 64f).dp
    val base = if (focused) Modifier.shadow(
        10.dp,
        shape,
        clip = false,
        ambientColor = pal.shadow.copy(alpha = 0.22f),
        spotColor = pal.shadow.copy(alpha = 0.32f),
    ) else Modifier
    Box(
        Modifier
            .fillMaxWidth()
            .height(cardH)
            .then(base)
            .clip(shape)
            .drawBehind {
                if (focused) {
                    drawRoundRect(color = pal.focusBg, cornerRadius = CornerRadius(ROW_RADIUS.toPx()))
                    val inset = 2.dp.toPx()
                    drawRoundRect(
                        brush = sweepBrush(size.width, size.height, angle),
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - inset * 2, size.height - inset * 2),
                        cornerRadius = CornerRadius((ROW_RADIUS - 2.dp).toPx()),
                        style = Stroke(4.dp.toPx())
                    )
                } else {
                    drawRoundRect(color = pal.rowBg, cornerRadius = CornerRadius(ROW_RADIUS.toPx()))
                    drawRoundRect(
                        color = pal.rowBorder,
                        cornerRadius = CornerRadius(ROW_RADIUS.toPx()),
                        style = Stroke(1.dp.toPx())
                    )
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFocus
            )
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("背景透明度", color = pal.text, fontSize = DType.titleSm, fontWeight = FontWeight.Normal)
                Spacer(Modifier.weight(1f))
                Text("$alpha%", color = pal.accent, fontSize = 30.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                StepButton("−", pal) {
                    onFocus()
                    val next = HudConfig.clampAlpha(alpha - HudConfig.ALPHA_STEP)
                    if (next != alpha) onAlpha(next)
                }
                HudAlphaSlider(
                    alpha = alpha,
                    pal = pal,
                    modifier = Modifier.weight(1f).height(32.dp),
                    onStart = onFocus,
                    onAlpha = onAlpha,
                )
                StepButton("+", pal) {
                    onFocus()
                    val next = HudConfig.clampAlpha(alpha + HudConfig.ALPHA_STEP)
                    if (next != alpha) onAlpha(next)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 72.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${HudConfig.ALPHA_MIN}%", color = pal.sub.copy(alpha = 0.85f), fontSize = DType.caption)
                Text("${HudConfig.ALPHA_MAX}%", color = pal.sub.copy(alpha = 0.85f), fontSize = DType.caption)
            }
        }
    }
}

@Composable
private fun StepButton(text: String, pal: QsPalette, onClick: () -> Unit) {
    val shape = RoundedCornerShape(DRadius.m)
    Box(
        Modifier
            .size(56.dp, 44.dp)
            .clip(shape)
            .background(pal.stepBg)
            .border(1.5.dp, pal.stepBorder, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = pal.text, fontSize = DType.titleSm, fontWeight = FontWeight.Normal)
    }
}

@Composable
private fun HudAlphaSlider(
    alpha: Int,
    pal: QsPalette,
    modifier: Modifier = Modifier,
    onStart: () -> Unit = {},
    onAlpha: (Int) -> Unit,
) {
    val cb by rememberUpdatedState(onAlpha)
    val start by rememberUpdatedState(onStart)
    val currentAlpha by rememberUpdatedState(alpha)
    val range = (HudConfig.ALPHA_MAX - HudConfig.ALPHA_MIN).toFloat()
    Box(
        modifier
            .semantics {
                contentDescription = "HUD 透明度"
                progressBarRangeInfo = ProgressBarRangeInfo(
                    (alpha - HudConfig.ALPHA_MIN).toFloat() / range,
                    0f..1f,
                )
                setProgress { target ->
                    cb(HudConfig.ALPHA_MIN + Math.round(target.coerceIn(0f, 1f) * range))
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var lastValue = currentAlpha
                    var lastAt = 0L
                    fun valueAt(x: Float): Int {
                        val p = (x / size.width).coerceIn(0f, 1f)
                        return HudConfig.ALPHA_MIN + Math.round(p * range)
                    }
                    // 相同值不回调；拖动中按 33ms 节流（约 30 次/秒），松手时补发最终值，
                    // 避免每个 pointer 事件都写整份设置。
                    fun emit(v: Int, force: Boolean) {
                        if (v == lastValue) return
                        val now = SystemClock.uptimeMillis()
                        if (!force && lastAt != 0L && now - lastAt < 33L) return
                        lastValue = v
                        lastAt = now
                        cb(v)
                    }
                    start()
                    emit(valueAt(down.position.x), force = true)
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) {
                            emit(valueAt(ch.position.x), force = true)
                            break
                        }
                        emit(valueAt(ch.position.x), force = false)
                        ch.consume()
                    }
                }
            }
            .drawBehind {
                val cy = size.height / 2f
                val th = 8.dp.toPx()
                drawRoundRect(
                    color = pal.track,
                    topLeft = Offset(0f, cy - th / 2f),
                    size = Size(size.width, th),
                    cornerRadius = CornerRadius(th / 2f)
                )
                val knob = 28.dp.toPx()
                val frac = ((alpha - HudConfig.ALPHA_MIN).toFloat() / range).coerceIn(0f, 1f)
                val kx = knob / 2f + (size.width - knob) * frac
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(pal.fillStart, pal.fillEnd),
                        startX = 0f,
                        endX = size.width
                    ),
                    topLeft = Offset(0f, cy - th / 2f),
                    size = Size(kx, th),
                    cornerRadius = CornerRadius(th / 2f)
                )
                drawCircle(pal.shadow.copy(alpha = 0.22f), knob / 2f + 1.5.dp.toPx(), Offset(kx, cy + 2.dp.toPx()))
                drawCircle(pal.knob, knob / 2f, Offset(kx, cy))
            }
    )
}

/** 栏位 chip：选中 = 蓝底蓝边 + 勾；未选 = 淡底灰边；焦点再加 3px 渐变环。 */
@Composable
private fun HudChip(
    label: String,
    on: Boolean,
    focused: Boolean,
    pal: QsPalette,
    angle: Float,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(DRadius.l)
    Box(
        modifier
            .clip(shape)
            .drawBehind {
                drawRoundRect(
                    color = if (on) pal.chipOnBg else pal.chipOffBg,
                    cornerRadius = CornerRadius(16.dp.toPx())
                )
                if (focused) {
                    val inset = 1.5.dp.toPx()
                    drawRoundRect(
                        brush = sweepBrush(size.width, size.height, angle),
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - inset * 2, size.height - inset * 2),
                        cornerRadius = CornerRadius(14.5.dp.toPx()),
                        style = Stroke(3.dp.toPx())
                    )
                } else {
                    drawRoundRect(
                        color = if (on) pal.chipOnBorder else pal.chipOffBorder,
                        cornerRadius = CornerRadius(16.dp.toPx()),
                        style = Stroke(1.5.dp.toPx())
                    )
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CheckBoxIcon(on, pal)
            Text(
                label,
                color = if (on) pal.text else pal.chipOffText,
                fontSize = DType.body,
                fontWeight = FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CheckBoxIcon(on: Boolean, pal: QsPalette) {
    Canvas(Modifier.size(24.dp)) {
        val s = size.minDimension
        val r = CornerRadius(s * 0.29f)
        if (on) {
            drawRoundRect(color = pal.accent, cornerRadius = r)
            drawPath(
                Path().apply {
                    moveTo(size.width * 0.22f, size.height * 0.52f)
                    lineTo(size.width * 0.42f, size.height * 0.72f)
                    lineTo(size.width * 0.80f, size.height * 0.28f)
                },
                pal.checkOn,
                style = Stroke(s * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        } else {
            drawRoundRect(color = pal.radioOff, cornerRadius = r, style = Stroke(s * 0.09f))
        }
    }
}

// ── 二级页：Wi-Fi ─────────────────────────────────────────────────────

@Composable
private fun WifiBody(
    st: QuickState,
    index: Int,
    pal: QsPalette,
    angle: Float,
    onPick: (Int) -> Unit,
    onToggle: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    val d = st.wifiDetail
    val enabled = st.wifi
    val status = wifiStatusText(enabled, d)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        RowCard(
            focused = index == QuickWifi.SWITCH_ROW,
            pal = pal,
            angle = angle,
            onClick = {
                onPick(QuickWifi.SWITCH_ROW)
                onToggle(!enabled)
            }
        ) {
            Row(
                Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Glyph(
                        Glyph.WIFI,
                        if (enabled) pal.icon else pal.icon.copy(alpha = 0.45f),
                        40.dp,
                        strokeWidth = 3.2.dp
                    )
                }
                Text("Wi-Fi", color = pal.text, fontSize = 30.sp, fontWeight = FontWeight.Normal)
                Spacer(Modifier.weight(1f))
                Text(
                    status,
                    color = pal.sub,
                    fontSize = DType.body,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 290.dp)
                )
                QuickSwitch(enabled, pal)
            }
        }
        Spacer(Modifier.height(10.dp))
        WifiInfoCard(enabled, d, pal, onRefresh)
        Spacer(Modifier.height(12.dp))
        val savedNote = when {
            d.saved.isEmpty() -> "0 个 · 只读"
            d.saved.size > WIFI_LIST_MAX -> "${d.saved.size} 个 · 最多显示 $WIFI_LIST_MAX 个"
            else -> "${d.saved.size} 个 · 只读"
        }
        SectionHeader("已保存网络", savedNote, pal)
        Spacer(Modifier.height(6.dp))
        if (d.saved.isEmpty()) {
            val shape = RoundedCornerShape(DRadius.l)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(shape)
                    .background(pal.rowBg)
                    .border(1.dp, pal.rowBorder, shape)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    if (enabled) "没有已保存网络" else "Wi-Fi 已关闭",
                    color = pal.chipOffText,
                    fontSize = DType.bodySm,
                    fontWeight = FontWeight.Normal
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                d.saved.take(WIFI_LIST_MAX).forEach { net ->
                    val current = d.connected && net.ssid == d.ssid
                    SavedNetworkRow(net.ssid, net.security, current, pal, onOpenSettings)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        RowCard(
            focused = index == QuickWifi.OPEN_ROW,
            pal = pal,
            angle = angle,
            onClick = {
                onPick(QuickWifi.OPEN_ROW)
                onOpenSettings()
            }
        ) {
            Row(
                Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    GridGlyph(pal.icon, 34.dp)
                }
                Text(
                    "打开系统 Wi-Fi 设置",
                    color = pal.text,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1
                )
                Spacer(Modifier.weight(1f))
                ChevronGlyph(pal.sub, 26.dp)
            }
        }
    }
}

@Composable
private fun WifiInfoCard(enabled: Boolean, d: WifiDetail, pal: QsPalette, onRefresh: () -> Unit) {
    val shape = RoundedCornerShape(ROW_RADIUS)
    Box(
        Modifier
            .fillMaxWidth()
            .height(268.dp)
            .clip(shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onRefresh
            )
            .drawBehind {
                drawRoundRect(color = pal.rowBg, cornerRadius = CornerRadius(ROW_RADIUS.toPx()))
                drawRoundRect(
                    color = pal.rowBorder,
                    cornerRadius = CornerRadius(ROW_RADIUS.toPx()),
                    style = Stroke(1.dp.toPx())
                )
            }
            .padding(horizontal = 24.dp, vertical = 10.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("当前连接", color = pal.text, fontSize = DType.body, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text(
                    if (enabled) "点按刷新 · 每 2 秒自动" else "",
                    color = pal.sub,
                    fontSize = DType.caption,
                    fontWeight = FontWeight.Normal
                )
            }
            Spacer(Modifier.height(5.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(pal.footerLine))
            Spacer(Modifier.height(6.dp))
            when {
                !enabled -> InfoPlaceholder("Wi-Fi 已关闭", pal)
                d.connected && !d.ssid.isNullOrBlank() -> {
                    val rssiTxt = d.rssi?.let { "$it dBm · ${signalLabel(it)}" } ?: "--"
                    val freqTxt = d.freqMhz?.let { bandLabel(it) } ?: "--"
                    val speedTxt = d.linkSpeed?.let { "$it Mbps" } ?: "--"
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            KvCell("网络 (SSID)", d.ssid, pal, Modifier.weight(1f))
                            KvCell("IP 地址", d.ip ?: "--", pal, Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            KvCell("信号", rssiTxt, pal, Modifier.weight(1f))
                            KvCell("频段", freqTxt, pal, Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            KvCell("速率", speedTxt, pal, Modifier.weight(1f))
                            KvCell("安全", d.security ?: "--", pal, Modifier.weight(1f))
                        }
                    }
                }
                else -> InfoPlaceholder(d.error ?: "未连接 Wi-Fi", pal)
            }
        }
    }
}

@Composable
private fun KvCell(label: String, value: String, pal: QsPalette, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, color = pal.sub, fontSize = DType.caption, fontWeight = FontWeight.Normal, maxLines = 1)
        Text(
            value,
            color = pal.text,
            fontSize = 23.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}

@Composable
private fun InfoPlaceholder(text: String, pal: QsPalette) {
    Box(Modifier.fillMaxWidth().height(196.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            color = pal.sub,
            fontSize = DType.body,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SavedNetworkRow(
    ssid: String,
    security: String,
    current: Boolean,
    pal: QsPalette,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(DRadius.l)
    Row(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .drawBehind {
                drawRoundRect(
                    color = if (current) pal.chipOnBg else pal.rowBg,
                    cornerRadius = CornerRadius(16.dp.toPx())
                )
                drawRoundRect(
                    color = if (current) pal.chipOnBorder else pal.rowBorder,
                    cornerRadius = CornerRadius(16.dp.toPx()),
                    style = Stroke(if (current) 1.5.dp.toPx() else 1.dp.toPx())
                )
            }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            ssid,
            color = pal.text,
            fontSize = DType.body,
            fontWeight = if (current) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (security.isNotBlank()) {
            Text(security, color = pal.sub, fontSize = 19.sp, fontWeight = FontWeight.Normal, maxLines = 1)
        }
        if (current) StatusBadge("已连接", pal)
    }
}

@Composable
private fun StatusBadge(text: String, pal: QsPalette) {
    val shape = RoundedCornerShape(DRadius.l)
    Box(
        Modifier
            .height(32.dp)
            .clip(shape)
            .background(pal.chipOnBg)
            .border(1.5.dp, pal.accent, shape)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = pal.accent,
            fontSize = 19.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

// ── 二级页：蓝牙 ───────────────────────────────────────────────────────

@Composable
private fun BleBody(
    st: QuickState,
    index: Int,
    pal: QsPalette,
    angle: Float,
    onPick: (Int) -> Unit,
    onToggle: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val d = st.bleDetail
    val enabled = st.bluetooth
    val status = bleStatusText(enabled, d)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        RowCard(
            focused = index == QuickBle.SWITCH_ROW,
            pal = pal,
            angle = angle,
            onClick = {
                onPick(QuickBle.SWITCH_ROW)
                onToggle(!enabled)
            }
        ) {
            Row(
                Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Glyph(
                        Glyph.BLUETOOTH,
                        if (enabled) pal.icon else pal.icon.copy(alpha = 0.45f),
                        36.dp,
                        strokeWidth = 3.dp
                    )
                }
                Text("蓝牙", color = pal.text, fontSize = 30.sp, fontWeight = FontWeight.Normal)
                Spacer(Modifier.weight(1f))
                Text(
                    status,
                    color = pal.sub,
                    fontSize = DType.body,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 260.dp)
                )
                QuickSwitch(enabled, pal)
            }
        }
        Spacer(Modifier.height(16.dp))
        val bondedNote = if (d.bonded.size > WIFI_LIST_MAX) "${d.bonded.size} 个 · 最多显示 $WIFI_LIST_MAX 个" else "${d.bonded.size} 个"
        SectionHeader("已配对设备", bondedNote, pal)
        Spacer(Modifier.height(10.dp))
        when {
            !d.permissionOk -> BleEmptyState(
                pal,
                "需要蓝牙权限",
                "在系统设置 → 应用 → DroidHand 授予「附近的设备」权限，或点下方打开应用权限设置"
            )
            !enabled -> BleEmptyState(
                pal,
                "蓝牙已关闭",
                "打开蓝牙后显示已配对设备"
            )
            d.bonded.isEmpty() -> BleEmptyState(
                pal,
                "还没有配对设备",
                "在系统蓝牙设置里配对后会显示在这里（名称 · 类型 · 连接状态）"
            )
            else -> {
                val connectedAddrs = d.connected.map { it.address }.toSet()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    d.bonded.take(WIFI_LIST_MAX).forEach { dev ->
                        val isConn = dev.address.isNotEmpty() && dev.address in connectedAddrs
                        BondedDeviceRow(dev.name, dev.kind, isConn, pal)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        // 本机名称（只读信息行）
        val shape = RoundedCornerShape(ROW_RADIUS)
        Row(
            Modifier
                .fillMaxWidth()
                .height(ROW_H)
                .clip(shape)
                .drawBehind {
                    drawRoundRect(color = pal.rowBg, cornerRadius = CornerRadius(ROW_RADIUS.toPx()))
                    drawRoundRect(
                        color = pal.rowBorder,
                        cornerRadius = CornerRadius(ROW_RADIUS.toPx()),
                        style = Stroke(1.dp.toPx())
                    )
                }
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Glyph(Glyph.BLUETOOTH, pal.icon, 36.dp, strokeWidth = 3.dp)
            }
            Text("本机名称", color = pal.text, fontSize = 30.sp, fontWeight = FontWeight.Normal)
            Spacer(Modifier.weight(1f))
            Text(
                d.deviceName ?: "—",
                color = pal.sub,
                fontSize = DType.body,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 260.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        RowCard(
            focused = index == QuickBle.OPEN_ROW,
            pal = pal,
            angle = angle,
            onClick = {
                onPick(QuickBle.OPEN_ROW)
                onOpenSettings()
            }
        ) {
            Row(
                Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    GridGlyph(pal.icon, 34.dp)
                }
                Text(
                    if (d.permissionOk) "打开系统蓝牙设置" else "打开应用权限设置",
                    color = pal.text,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1
                )
                Spacer(Modifier.weight(1f))
                ChevronGlyph(pal.sub, 26.dp)
            }
        }
    }
}

@Composable
private fun BleEmptyState(pal: QsPalette, title: String, subtitle: String) {
    val shape = RoundedCornerShape(ROW_RADIUS)
    Box(
        Modifier
            .fillMaxWidth()
            .height(216.dp)
            .clip(shape)
            .drawBehind {
                drawRoundRect(color = pal.rowBg, cornerRadius = CornerRadius(ROW_RADIUS.toPx()))
                drawRoundRect(
                    color = pal.rowBorder,
                    cornerRadius = CornerRadius(ROW_RADIUS.toPx()),
                    style = Stroke(1.dp.toPx())
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 56.dp)
        ) {
            Box(
                Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(36.dp))
                    .background(pal.rowBg)
                    .border(1.5.dp, pal.rowBorder, RoundedCornerShape(36.dp)),
                contentAlignment = Alignment.Center
            ) {
                Glyph(Glyph.BLUETOOTH, pal.icon.copy(alpha = 0.6f), 36.dp, strokeWidth = 3.dp)
            }
            Text(title, color = pal.text, fontSize = 27.sp, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                color = pal.sub,
                fontSize = 21.sp,
                fontWeight = FontWeight.Normal,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun BondedDeviceRow(name: String, kind: String, connected: Boolean, pal: QsPalette) {
    val shape = RoundedCornerShape(DRadius.l)
    Row(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .drawBehind {
                drawRoundRect(
                    color = if (connected) pal.chipOnBg else pal.rowBg,
                    cornerRadius = CornerRadius(16.dp.toPx())
                )
                drawRoundRect(
                    color = if (connected) pal.chipOnBorder else pal.rowBorder,
                    cornerRadius = CornerRadius(16.dp.toPx()),
                    style = Stroke(if (connected) 1.5.dp.toPx() else 1.dp.toPx())
                )
            }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            name,
            color = pal.text,
            fontSize = DType.body,
            fontWeight = if (connected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (kind.isNotBlank()) {
            Text(kind, color = pal.sub, fontSize = 19.sp, fontWeight = FontWeight.Normal, maxLines = 1)
        }
        if (connected) StatusBadge("已连接", pal)
    }
}

// ── 二级页：性能选项 ───────────────────────────────────────────────────

@Composable
private fun PerfBody(
    st: QuickState,
    index: Int,
    pal: QsPalette,
    angle: Float,
    onPick: (Int) -> Unit,
    onPerfMode: (Int) -> Unit,
    onFanMode: (Int) -> Unit,
) {
    val perfNow = st.perfMode.coerceIn(0, 2)
    val fanNow = st.fanMode.coerceIn(0, 4)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        SectionHeader(
            "性能模式",
            "当前：${QuickPerf.perfLabels.getOrElse(perfNow) { "--" }}",
            pal
        )
        Spacer(Modifier.height(10.dp))
        OptGroup(focused = index == QuickPerf.PERF_ROW, pal = pal, angle = angle) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (i in QuickPerf.perfLabels.indices) {
                    val selected = perfNow == i
                    OptCard(
                        selected = selected,
                        focused = false,
                        pal = pal,
                        angle = angle,
                        label = QuickPerf.perfLabels[i],
                        hint = QuickPerf.perfHints.getOrNull(i),
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = {
                            onPick(QuickPerf.PERF_ROW)
                            onPerfMode(i)
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader(
            "风扇模式",
            "当前：${QuickPerf.fanLabels.getOrElse(fanNow) { "--" }}",
            pal
        )
        Spacer(Modifier.height(10.dp))
        OptGroup(focused = index == QuickPerf.FAN_ROW, pal = pal, angle = angle, paddingH = 8.dp) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (i in QuickPerf.fanLabels.indices) {
                    val selected = fanNow == i
                    OptCard(
                        selected = selected,
                        focused = false,
                        pal = pal,
                        angle = angle,
                        label = QuickPerf.fanLabels[i],
                        hint = null,
                        compact = true,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = {
                            onPick(QuickPerf.FAN_ROW)
                            onFanMode(i)
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(DRadius.l))
                .background(pal.noteBg)
                .border(1.dp, pal.noteBorder, RoundedCornerShape(DRadius.l))
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("性能模式", color = pal.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                Text(
                    "正常 / 性能 / 高性能（performance_mode 0/1/2）",
                    color = pal.sub,
                    fontSize = 20.sp,
                    lineHeight = 29.sp
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("风扇模式", color = pal.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                Text(
                    "关闭 / 安静 / 智能 / 运动 / 自定义（fan_mode 0–4）",
                    color = pal.sub,
                    fontSize = 20.sp,
                    lineHeight = 29.sp
                )
            }
            Text(
                "写入后回读系统真实值；需要开启并授权增强功能才能切换。",
                color = pal.sub,
                fontSize = 20.sp,
                lineHeight = 29.sp
            )
        }
    }
}

/** 一组选项卡片：普通 = 细边容器；焦点 = 4px 旋转渐变环容器（与一级行焦点同款）。 */
@Composable
private fun OptGroup(
    focused: Boolean,
    pal: QsPalette,
    angle: Float,
    paddingH: Dp = 8.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(ROW_RADIUS)
    Box(
        Modifier
            .fillMaxWidth()
            .height(112.dp)
            .then(
                if (focused) Modifier.shadow(
                    10.dp,
                    shape,
                    clip = false,
                    ambientColor = pal.shadow.copy(alpha = 0.22f),
                    spotColor = pal.shadow.copy(alpha = 0.32f),
                ) else Modifier
            )
            .clip(shape)
            .drawBehind {
                if (focused) {
                    drawRoundRect(color = pal.focusBg, cornerRadius = CornerRadius(ROW_RADIUS.toPx()))
                    val inset = 2.dp.toPx()
                    drawRoundRect(
                        brush = sweepBrush(size.width, size.height, angle),
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - inset * 2, size.height - inset * 2),
                        cornerRadius = CornerRadius((ROW_RADIUS - 2.dp).toPx()),
                        style = Stroke(4.dp.toPx())
                    )
                } else {
                    drawRoundRect(color = pal.rowBg, cornerRadius = CornerRadius(ROW_RADIUS.toPx()))
                    drawRoundRect(
                        color = pal.rowBorder,
                        cornerRadius = CornerRadius(ROW_RADIUS.toPx()),
                        style = Stroke(1.dp.toPx())
                    )
                }
            }
            .padding(horizontal = paddingH, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart,
        content = content
    )
}

/** 选项卡片：选中 = 蓝底蓝边 + 实心单选点；未选 = 淡底细边。focused 时画渐变焦点环。 */
@Composable
private fun OptCard(
    selected: Boolean,
    focused: Boolean,
    pal: QsPalette,
    angle: Float,
    label: String,
    hint: String?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .clip(shape)
            .drawBehind {
                drawRoundRect(
                    color = if (selected) pal.optOnBg else pal.optOffBg,
                    cornerRadius = CornerRadius(14.dp.toPx())
                )
                if (focused) {
                    val inset = 1.5.dp.toPx()
                    drawRoundRect(
                        brush = sweepBrush(size.width, size.height, angle),
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - inset * 2, size.height - inset * 2),
                        cornerRadius = CornerRadius(12.5.dp.toPx()),
                        style = Stroke(3.dp.toPx())
                    )
                } else {
                    drawRoundRect(
                        color = if (selected) pal.optOnBorder else pal.optOffBorder,
                        cornerRadius = CornerRadius(14.dp.toPx()),
                        style = Stroke(if (selected) 2.dp.toPx() else 1.5.dp.toPx())
                    )
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = if (compact) 8.dp else 12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp)
        ) {
            RadioIcon(selected, pal, if (compact) 20.dp else 22.dp)
            Column {
                Text(
                    label,
                    color = pal.text,
                    fontSize = if (compact) 22.sp else 23.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1
                )
                if (hint != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        hint,
                        color = pal.sub,
                        fontSize = DType.hint,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun RadioIcon(on: Boolean, pal: QsPalette, size: Dp = 24.dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        drawCircle(
            color = if (on) pal.accent else pal.radioOff,
            radius = s * 0.42f,
            style = Stroke(s * 0.09f)
        )
        if (on) drawCircle(color = pal.accent, radius = s * 0.22f)
    }
}

// ── 控件 ──────────────────────────────────────────────────────────────

/** 开关：74×41 通道 + 33dp 白色圆钮；开态主题蓝、关态灰。 */
@Composable
private fun QuickSwitch(on: Boolean, pal: QsPalette) {
    DhSwitch(
        on = on,
        onColor = pal.toggleOn,
        offColor = pal.toggleOff,
        knobColor = pal.knob,
    )
}

/** 亮度 / 音量滑条：8dp 细轨 + 主题蓝渐变填充 + 28dp 白色圆钮。 */
@Composable
private fun SliderControl(
    value: Int,
    pal: QsPalette,
    modifier: Modifier = Modifier,
    label: String = "滑条",
    onSlide: (Int) -> Unit,
) {
    val slide by rememberUpdatedState(onSlide)
    Box(
        modifier.semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0, 100) / 100f, 0f..1f)
            setProgress { target ->
                slide((target.coerceIn(0f, 1f) * 100f).toInt().coerceIn(0, 100))
                true
            }
        }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                fun pct(x: Float): Int = ((x / size.width) * 100f).toInt().coerceIn(0, 100)
                slide(pct(down.position.x))
                down.consume()
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    slide(pct(ch.position.x))
                    ch.consume()
                }
            }
        }.drawBehind {
            val cy = size.height / 2f
            val th = 8.dp.toPx()
            drawRoundRect(
                color = pal.track,
                topLeft = Offset(0f, cy - th / 2f),
                size = Size(size.width, th),
                cornerRadius = CornerRadius(th / 2f)
            )
            val knob = 28.dp.toPx()
            val kx = knob / 2f + (size.width - knob) * (value.coerceIn(0, 100) / 100f)
            if (kx > 0.5f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(pal.fillStart, pal.fillEnd),
                        startX = 0f,
                        endX = size.width
                    ),
                    topLeft = Offset(0f, cy - th / 2f),
                    size = Size(kx, th),
                    cornerRadius = CornerRadius(th / 2f)
                )
            }
            drawCircle(pal.shadow.copy(alpha = 0.22f), knob / 2f + 1.5.dp.toPx(), Offset(kx, cy + 2.dp.toPx()))
            drawCircle(pal.knob, knob / 2f, Offset(kx, cy))
        }
    )
}

// ── 图标 ──────────────────────────────────────────────────────────────

@Composable
private fun SunGlyph(tint: Color, dim: Dp) {
    Canvas(Modifier.size(dim)) {
        val s = this.size.minDimension
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val stroke = s * 0.075f
        val r = s * 0.19f
        drawCircle(tint, r, Offset(cx, cy), style = Stroke(stroke))
        val inner = r + s * 0.12f
        val outer = s * 0.44f
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            val dx = Math.cos(a).toFloat()
            val dy = Math.sin(a).toFloat()
            drawLine(
                color = tint,
                start = Offset(cx + dx * inner, cy + dy * inner),
                end = Offset(cx + dx * outer, cy + dy * outer),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun SpeakerGlyph(tint: Color, dim: Dp) {
    Canvas(Modifier.size(dim)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.08f, h * 0.36f)
            lineTo(w * 0.26f, h * 0.36f)
            lineTo(w * 0.48f, h * 0.14f)
            lineTo(w * 0.48f, h * 0.86f)
            lineTo(w * 0.26f, h * 0.64f)
            lineTo(w * 0.08f, h * 0.64f)
            close()
        }
        drawPath(path, tint)
        val sx = w * 0.60f
        for (k in 1..2) {
            val rr = w * (0.10f + 0.11f * k)
            drawArc(
                color = tint,
                startAngle = -55f,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(sx - rr, h / 2f - rr),
                size = Size(rr * 2f, rr * 2f),
                style = Stroke(w * 0.065f, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun AirplaneGlyph(tint: Color, dim: Dp) {
    Canvas(Modifier.size(dim)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.46f, h * 0.03f)
            lineTo(w * 0.58f, h * 0.03f)
            lineTo(w * 0.68f, h * 0.42f)
            lineTo(w * 0.96f, h * 0.60f)
            lineTo(w * 0.96f, h * 0.70f)
            lineTo(w * 0.58f, h * 0.58f)
            lineTo(w * 0.54f, h * 0.84f)
            lineTo(w * 0.66f, h * 0.96f)
            lineTo(w * 0.62f, h * 0.97f)
            lineTo(w * 0.46f, h * 0.89f)
            lineTo(w * 0.30f, h * 0.97f)
            lineTo(w * 0.26f, h * 0.96f)
            lineTo(w * 0.38f, h * 0.84f)
            lineTo(w * 0.34f, h * 0.58f)
            lineTo(w * 0.02f, h * 0.70f)
            lineTo(w * 0.02f, h * 0.60f)
            lineTo(w * 0.28f, h * 0.42f)
            close()
        }
        drawPath(path, tint)
    }
}

@Composable
private fun GaugeGlyph(tint: Color, dim: Dp) {
    Canvas(Modifier.size(dim)) {
        val s = this.size.minDimension
        val c = Offset(this.size.width / 2f, this.size.height / 2f + s * 0.04f)
        val r = s * 0.34f
        val sw = s * 0.085f
        drawArc(
            color = tint,
            startAngle = 140f,
            sweepAngle = 260f,
            useCenter = false,
            topLeft = Offset(c.x - r, c.y - r),
            size = Size(r * 2, r * 2),
            style = Stroke(sw, cap = StrokeCap.Round)
        )
        drawLine(tint, c, Offset(c.x + s * 0.20f, c.y - s * 0.20f), sw, StrokeCap.Round)
        drawCircle(tint, s * 0.075f, c)
    }
}

@Composable
private fun MonitorGlyph(tint: Color, dim: Dp) {
    Canvas(Modifier.size(dim)) {
        val s = this.size.minDimension
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val bw = s * 0.78f
        val bh = s * 0.56f
        val tl = Offset(cx - bw / 2f, cy - bh / 2f)
        val sw = s * 0.08f
        drawRoundRect(
            color = tint,
            topLeft = tl,
            size = Size(bw, bh),
            cornerRadius = CornerRadius(s * 0.14f),
            style = Stroke(sw)
        )
        val baseY = tl.y + bh * 0.76f
        drawLine(tint, Offset(tl.x + bw * 0.28f, baseY), Offset(tl.x + bw * 0.28f, baseY - bh * 0.26f), sw, StrokeCap.Round)
        drawLine(tint, Offset(tl.x + bw * 0.50f, baseY), Offset(tl.x + bw * 0.50f, baseY - bh * 0.48f), sw, StrokeCap.Round)
        drawLine(tint, Offset(tl.x + bw * 0.72f, baseY), Offset(tl.x + bw * 0.72f, baseY - bh * 0.36f), sw, StrokeCap.Round)
    }
}

@Composable
private fun SleepGlyph(tint: Color, dim: Dp) {
    Canvas(Modifier.size(dim)) {
        val s = this.size.minDimension
        val outerR = s * 0.42f
        val r = s * 0.17f
        val outer = Path().apply {
            addOval(Rect(Offset((size.width - outerR * 2f) / 2f, (size.height - outerR * 2f) / 2f), Size(outerR * 2f, outerR * 2f)))
        }
        val inner = Path().apply {
            val cx = size.width / 2f + s * 0.20f
            val cy = size.height / 2f - s * 0.10f
            addOval(Rect(Offset(cx - r, cy - r), Size(r * 2f, r * 2f)))
        }
        val crescent = Path().apply {
            fillType = PathFillType.EvenOdd
            addPath(outer)
            addPath(inner)
        }
        drawPath(crescent, tint)
    }
}

@Composable
private fun GridGlyph(tint: Color, dim: Dp) {
    Canvas(Modifier.size(dim)) {
        val s = this.size.minDimension
        val cell = s * 0.26f
        val gap = s * 0.12f
        val sw = s * 0.085f
        val total = cell * 2 + gap
        val start = (s - total) / 2f
        for (r in 0 until 2) for (col in 0 until 2) {
            drawRoundRect(
                color = tint,
                topLeft = Offset(start + col * (cell + gap), start + r * (cell + gap)),
                size = Size(cell, cell),
                cornerRadius = CornerRadius(cell * 0.26f),
                style = Stroke(sw)
            )
        }
    }
}

@Composable
private fun ChevronGlyph(tint: Color, dim: Dp) {
    Canvas(Modifier.size(dim)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.15f
        drawLine(
            color = tint,
            start = Offset(w * 0.32f, h * 0.24f),
            end = Offset(w * 0.62f, h * 0.5f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.62f, h * 0.5f),
            end = Offset(w * 0.32f, h * 0.76f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}
