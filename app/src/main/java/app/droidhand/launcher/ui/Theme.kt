package app.droidhand.launcher.ui

import android.content.Context
import android.graphics.Typeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import app.droidhand.launcher.R
import app.droidhand.launcher.data.Settings
import androidx.compose.runtime.SideEffect
import androidx.core.content.res.ResourcesCompat
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * DroidHand 的视觉主题。所有尺寸按 1920x1080 设计空间书写，
 * measured in; `DroidHandApp` swaps the local Density so 1.dp means one design pixel and the whole home
 * screen scales with the panel instead of falling apart on a different one.
 */
data class DroidHandColors(
    val bg: Color,
    val surface: Color,
    val text: Color,
    val sub: Color,
    val ring: Color,
    val accent: Color,
    val divider: Color,
    /** The floating bar behind the round buttons: a slice of lighter glass over the background. */
    val pill: Color,
    /** Glyph colour of the bar's round buttons. */
    val icon: Color,
    /** The name of the selected game: cyan on the dark theme, plain ink on the light one. */
    val title: Color,
    /** Blue used for the selected game's name and the dock's function caption. */
    val name: Color,
    /** 主题蓝渐变终点（音量 HUD 滑条等）。 */
    val nameEnd: Color,
    /** 语义色：危险操作 / 成功 / 警告。 */
    val danger: Color,
    val success: Color,
    val warning: Color,
    /** 设置页等强分隔线（浅色下比 divider 更深一档）。 */
    val dividerStrong: Color,
    /** 开关关闭轨道。 */
    val controlOff: Color,
    /** 弹层 / 全屏菜单遮罩。 */
    val scrim: Color,
    /** 强调色（name / danger / success 按钮）上的文字色：深色主题蓝底用深墨，浅色主题用白。 */
    val onAccent: Color,
    /** 信息 / 状态蓝（与 name 同源，语义别名）。 */
    val info: Color,
    /** 封面 / 图标占位底色。 */
    val placeholder: Color,
    /** 中性标签 / 胶囊底色。 */
    val chipBg: Color,
    /** 照片 / 视频媒体层上的前景色与遮罩（恒定白 / 半透明黑，不随主题反色）。 */
    val mediaOn: Color,
    val mediaScrim: Color,
    /** 媒体渐变用的纯黑。 */
    val shade: Color,
    /** Which set of bar artwork to use. */
    val dark: Boolean,
    /** AMOLED 纯黑：深色主题下背景 #000000，卡片/药丸保留极暗层次。 */
    val pureBlack: Boolean = false,
)

/** 主题自定义覆盖：0 表示沿用内置默认色（ARGB Int）。 */
data class ThemeSpec(
    val accent: Int? = null,
    val accentEnd: Int? = null,
    val lightBg: Int? = null,
    val lightSurface: Int? = null,
    val lightText: Int? = null,
    val darkBg: Int? = null,
    val darkSurface: Int? = null,
    val darkText: Int? = null,
    val pureBg: Int? = null,
    val pureSurface: Int? = null,
    val pureText: Int? = null,
    val focusStyle: Int = 0,
    val focusSpeed: Int = 18,
    val motionMode: Int = 0,
    val glyphWidth: Int = 32,
    val uiRadius: Int = 22,
    val cardOpacity: Int = 90,
    val glassStrength: Int = 62,
    val glyphRound: Int = 0,
)

fun Settings.toThemeSpec(): ThemeSpec = ThemeSpec(
    accent = accentColor.takeIf { it != 0 },
    accentEnd = accentColorEnd.takeIf { it != 0 },
    lightBg = lightBgColor.takeIf { it != 0 },
    lightSurface = lightSurfaceColor.takeIf { it != 0 },
    lightText = lightTextColor.takeIf { it != 0 },
    darkBg = darkBgColor.takeIf { it != 0 },
    darkSurface = darkSurfaceColor.takeIf { it != 0 },
    darkText = darkTextColor.takeIf { it != 0 },
    pureBg = pureBgColor.takeIf { it != 0 },
    pureSurface = pureSurfaceColor.takeIf { it != 0 },
    pureText = pureTextColor.takeIf { it != 0 },
    focusStyle = focusStyle,
    focusSpeed = focusSpeed.coerceIn(8, 30),
    motionMode = motionMode,
    glyphWidth = glyphWidth.coerceIn(22, 46),
    uiRadius = uiRadius.coerceIn(8, 32),
    cardOpacity = cardOpacity.coerceIn(55, 100),
    glassStrength = glassStrength.coerceIn(0, 100),
    glyphRound = glyphRound,
)

/** 全局焦点扫光（由 DroidHandTheme 按焦点样式/主题色写入，供 sweepBrush/sweepAngle 读取）。 */
@Volatile
var activeFocusSweep: List<Color> = DFocus.sweep

/** 焦点扫光一圈时长（ms），来自主题设置的扫光速度。 */
@Volatile
var activeFocusDurationMs: Int = 1800

/** 动效模式：0 流畅 / 1 快速 / 2 减弱动效。 */
@Volatile
var activeMotionMode: Int = 0

/** 内置 Glyph 线宽缩放（默认 32 → 1.0）。 */
@Volatile
var activeGlyphScale: Float = 1f

/** 图标圆角感：0 圆润 / 1 标准 / 2 硬朗。 */
@Volatile
var activeGlyphRound: Int = 0

private fun mixColor(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * k,
        green = a.green + (b.green - a.green) * k,
        blue = a.blue + (b.blue - a.blue) * k,
        alpha = a.alpha + (b.alpha - a.alpha) * k,
    )
}

private val Light = DroidHandColors(
    bg = Color(0xFFECECEC),
    surface = Color(0xFFFFFFFF),
    text = Color(0xFF1B1B1B),
    sub = Color(0xFF6B6B6B),
    ring = Color(0xFF1B1B1B),
    accent = Color(0xFF1B1B1B),
    divider = Color(0xFFD8D8D8),
    pill = Color(0xFFFBFBFB),
    icon = Color(0xFF4A4A4A),
    title = Color(0xFF1B1B1B),
    name = Color(0xFF1E6FD9),
    nameEnd = Color(0xFF4FB8E8),
    danger = Color(0xFFD9534F),
    success = Color(0xFF2DBE60),
    warning = Color(0xFFD97706),
    dividerStrong = Color(0xFFA2A2A2),
    controlOff = Color(0xFFC0C0C0),
    scrim = Color(0x99000000),
    onAccent = Color.White,
    info = Color(0xFF1E6FD9),
    placeholder = Color(0xFFE0E0E0),
    chipBg = Color(0xFFEFEFEF),
    mediaOn = Color.White,
    mediaScrim = Color(0x99000000),
    shade = Color.Black,
    dark = false,
)

private val Dark = DroidHandColors(
    bg = Color(0xFF1A1A1A),
    surface = Color(0xFF2C2C2C),
    text = Color(0xFFEDEDED),
    sub = Color(0xFF9C9C9C),
    ring = Color(0xFFFFFFFF),
    accent = Color(0xFFE9E9E9),
    divider = Color(0xFF323232),
    pill = Color(0xFF2E2E2E),
    icon = Color(0xFFD6D6D6),
    title = Color(0xFF56C4DE),
    name = Color(0xFF59B4FF),
    nameEnd = Color(0xFF56C4DE),
    danger = Color(0xFFFF5A52),
    success = Color(0xFF30D158),
    warning = Color(0xFFF59E0B),
    dividerStrong = Color(0xFF323232),
    controlOff = Color(0xFF3A3A3A),
    scrim = Color(0x99000000),
    onAccent = Color(0xFF06121F),
    info = Color(0xFF59B4FF),
    placeholder = Color(0xFF3A3A3A),
    chipBg = Color(0xFF383838),
    mediaOn = Color.White,
    mediaScrim = Color(0x99000000),
    shade = Color.Black,
    dark = true,
)

/** AMOLED 纯黑：大面积背景真正 #000000，surface/pill 用极暗灰保留卡片层次。 */
private val PureBlack = DroidHandColors(
    bg = Color(0xFF000000),
    surface = Color(0xFF0D0D0D),
    text = Color(0xFFEDEDED),
    sub = Color(0xFF9C9C9C),
    ring = Color(0xFFFFFFFF),
    accent = Color(0xFFE9E9E9),
    divider = Color(0xFF1E1E1E),
    pill = Color(0xFF101010),
    icon = Color(0xFFD6D6D6),
    title = Color(0xFF56C4DE),
    name = Color(0xFF59B4FF),
    nameEnd = Color(0xFF56C4DE),
    danger = Color(0xFFFF5A52),
    success = Color(0xFF30D158),
    warning = Color(0xFFF59E0B),
    dividerStrong = Color(0xFF1E1E1E),
    controlOff = Color(0xFF2A2A2A),
    scrim = Color(0x99000000),
    onAccent = Color(0xFF06121F),
    info = Color(0xFF59B4FF),
    placeholder = Color(0xFF242424),
    chipBg = Color(0xFF1C1C1C),
    mediaOn = Color.White,
    mediaScrim = Color(0x99000000),
    shade = Color.Black,
    dark = true,
    pureBlack = true,
)

/** 非 Compose 自绘层（悬浮窗 / 无障碍 HUD）与 Compose 共用的唯一取色入口。 */
fun droidHandColors(dark: Boolean, pureBlack: Boolean = false, spec: ThemeSpec? = null): DroidHandColors {
    val base = if (pureBlack) PureBlack else if (dark) Dark else Light
    if (spec == null) return base
    var c = base
    val ovBg = when { pureBlack -> spec.pureBg; dark -> spec.darkBg; else -> spec.lightBg }
    val ovSurface = when { pureBlack -> spec.pureSurface; dark -> spec.darkSurface; else -> spec.lightSurface }
    val ovText = when { pureBlack -> spec.pureText; dark -> spec.darkText; else -> spec.lightText }
    if (ovBg != null || ovSurface != null || ovText != null) {
        val bg = ovBg?.let { Color(it) } ?: base.bg
        val surface = ovSurface?.let { Color(it) } ?: base.surface
        val text = ovText?.let { Color(it) } ?: base.text
        c = c.copy(
            bg = bg,
            surface = surface,
            text = text,
            sub = mixColor(text, bg, 0.36f),
            icon = mixColor(text, bg, 0.22f),
            ring = text,
            divider = mixColor(bg, text, if (base.dark) 0.10f else 0.11f),
            dividerStrong = mixColor(bg, text, if (base.dark) 0.13f else 0.52f),
            pill = mixColor(surface, bg, if (base.dark) 0.08f else 0.02f),
            chipBg = mixColor(surface, text, if (base.dark) 0.09f else 0.06f),
            placeholder = mixColor(surface, text, 0.12f),
            controlOff = mixColor(surface, text, 0.20f),
        )
    }
    val accRaw = spec.accent
    if (accRaw != null && accRaw != 0) {
        val acc = Color(accRaw)
        val end = spec.accentEnd?.takeIf { it != 0 }?.let { Color(it) }
            ?: mixColor(acc, Color.White, 0.32f)
        val onAcc = if (acc.luminance() > 0.55f) Color(0xFF06121F) else Color.White
        c = c.copy(
            name = acc,
            nameEnd = end,
            title = if (base.dark) end else acc,
            info = acc,
            onAccent = onAcc,
        )
    }
    return c
}

/** 焦点环扫光渐变（蓝 → 紫）。全应用唯一焦点色，Settings/Avatar/Power/Info 等都复用它。 */
object DFocus {
    val sweep = listOf(Color(0xFF0266D8), Color(0xFF6A7BF0), Color(0xFFAA8CFE))
}

/** 选中行 / 选中项的统一底色（主题蓝 12%~16%）。 */
val DroidHandColors.selectFill: Color
    get() = name.copy(alpha = if (dark) 0.16f else 0.10f)

/** 当前行/卡片的统一描边焦点色（静态蓝，用于轻量焦点）。 */
val DroidHandColors.focusLine: Color
    get() = name

/**
 * 自绘 View / Canvas 的统一字体入口：跟随用户的本地自定义字体；没设置或加载失败时回退
 * 内置 MiSans 静态字重（原件未修改）。
 */
fun loadDroidHandTypeface(ctx: Context, fontPath: String?, bold: Boolean = false): Typeface {
    val path = fontPath?.takeIf { java.io.File(it).isFile }
    if (path != null) {
        runCatching { Typeface.createFromFile(path) }.getOrNull()?.let { return it }
    }
    val res = if (bold) R.font.misans_bold else R.font.misans_medium
    return runCatching { ResourcesCompat.getFont(ctx, res) }.getOrNull()
        ?: Typeface.create("sans-serif-medium", if (bold) Typeface.BOLD else Typeface.NORMAL)
}

val LocalDroidHand = staticCompositionLocalOf { Light }

/**
 * 可选的符号字体（U+E0E0 Ⓐ, U+E0E1 Ⓑ, U+E0EF ⊕ …），用户把字体文件放到
 * `files/fonts/symbols.ttf`; null means the key hints draw their own circles.
 */
val LocalSymFont = staticCompositionLocalOf<FontFamily?> { null }

/** Dock 玻璃效果总开关（设置 → 显示与主题）。关掉后 Dock 药丸回到实色。 */
val LocalGlassOn = androidx.compose.runtime.staticCompositionLocalOf { true }

/** 全局材质 / 圆角（来自主题中心「材质与动效」）。 */
val LocalUiRadius = androidx.compose.runtime.staticCompositionLocalOf { 22 }
val LocalCardOpacity = androidx.compose.runtime.staticCompositionLocalOf { 90 }
val LocalGlassStrength = androidx.compose.runtime.staticCompositionLocalOf { 62 }

/**
 * 页面设计宽度（dp）。1920 设计稿下等于 1920；超宽屏（如 2400×1080）时
 * 内容铺满全屏，这里就是实际可用的设计宽，页面用它按比例放大左右边距。
 */
val LocalPageWidth = androidx.compose.runtime.staticCompositionLocalOf { 1920.dp }

object D {
    val avatar = 90.dp
    // Everything below is the reference screenshot (1280x720) times 1.5, which lands on exactly
    // this design's 1920x1080: 257 px tiles, 13.5 px apart, 106 px in, 92 px tall dock.
    val tileSlot = 412.dp
    val tile = 386.dp
    val tileRadius = 28.dp
    val tileGap = 20.dp
    /** 卡片之间的间距 = 20dp（卡 386 + 20，节距另有焦点环预留）。 */
    val tileGapNormal = 20.dp
    /** 「经典」动效布局间距。 */
    val tileGapClassic = 15.dp
    /** 选中卡不再放大，两侧无需额外让位。 */
    val tileGapSelected = 20.dp
    /** 选中/取消选中的过渡时长：卡片缩放、焦点环淡入淡出等共用同一条。 */
    const val tileAnimMs = 340
    /** 选中卡不放大：只靠外侧焦点环标识选中，邻居位置完全不动。 */
    val tileFocusMax = 1.0f
    /** 焦点环画在卡片外侧的距离。数值越大环离卡片越远、越显眼，
     *  但会同步吃掉邻居之间的空隙（间距不够就会压到邻卡）。 */
    val tileRingGrow = 12.dp
    val rowInset = 159.dp
    val rowTop = 287.dp
    // 1920 设计空间：药丸 140 高、按钮 94、节距 122、端距 16；按钮数决定药丸总宽。
    val barHeight = 140.dp
    val barButton = 94.dp
    val barSlot = 122.dp
    val barEndPad = 16.dp
    val radiusL = 20.dp
    val radiusM = 12.dp
}

/** 统一间距：4dp 网格。新组件与迁移后的页面优先使用这些 token。 */
object DSpace {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** 统一圆角：S / M / L / XL / Pill。 */
object DRadius {
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 22.dp
    val pill = 999.dp
}

/** 统一字号阶梯；迁移页面与新建组件使用（不改既有页面的 1920 坐标布局）。 */
object DType {
    val display = 40.sp
    val title = 32.sp
    val titleSm = 28.sp
    val body = 24.sp
    val bodySm = 22.sp
    val caption = 18.sp
    val hint = 15.sp
    val micro = 13.sp
}

/** 统一动效时长（毫秒）：fast / base / slow / exit。 */
object DMotion {
    const val fastMs = 100
    const val baseMs = 180
    const val slowMs = 340
    const val exitMs = 450
}

/** 统一弹层宽度档位。 */
object DWidth {
    val dialog = 980.dp
    val sheet = 1240.dp
    val picker = 1380.dp
}

private val TILE_COLORS = listOf(
    Color(0xFF2F5D8A), Color(0xFF8A3A3A), Color(0xFF3A6B4F), Color(0xFF6B4A8A),
    Color(0xFF8A6A2F), Color(0xFF2F6B7A), Color(0xFF7A3A5E), Color(0xFF454F8A),
)

/**
 * 画作 / 预览专用配色（不随主题反色，见 CLAUDE.md 例外清单）。
 * 全部集中在这里，业务文件不得再手写颜色字面量（tools/check_styles.py 检查）。
 */
object DArt {
    /** 「正在游玩」徽标粉底与字色。 */
    val badgeFace = Color(0xFFEDB3C4)
    val badgeInk = Color(0xFF6B4550)
    /** ONLINE 占位徽标红底。 */
    val onlineBadge = Color(0xFFD40318)
    /** APP_GRID 占位图标蓝。 */
    val appGridBlue = Color(0xFF3189E8)
    /** 快速设置 HUD 预览背景 / 压暗与暗色预览底。 */
    val qsPreviewBackdropDark = Color(0xFF7A8088)
    val qsPreviewBackdropLight = Color(0xFF8A9099)
    val qsPreviewDimDark = Color(0x6108080A)
    val qsPreviewDimLight = Color(0x4D0F0F12)
    val qsPreviewHudBg = Color(0xFF0C0E12)
}

fun tileColorFor(name: String): Color {
    var h = 0
    for (c in name) h = h * 31 + c.code
    return TILE_COLORS[Math.floorMod(h, TILE_COLORS.size)]
}

private val schemeLight = lightColorScheme(
    primary = Color(0xFF1E6FD9),
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF4F4F4),
    onBackground = Color(0xFF101010),
    onSurface = Color(0xFF101010),
)

private val schemeDark = darkColorScheme(
    primary = Color(0xFF59B4FF),
    background = Color(0xFF161616),
    surface = Color(0xFF232323),
    onBackground = Color(0xFFF7F7F7),
    onSurface = Color(0xFFF7F7F7),
)

private val schemePureBlack = darkColorScheme(
    primary = Color(0xFF59B4FF),
    background = Color(0xFF000000),
    surface = Color(0xFF0D0D0D),
    onBackground = Color(0xFFF7F7F7),
    onSurface = Color(0xFFF7F7F7),
)

/**
 * 内置 MiSans 静态字体（res/font/misans_{medium,demibold,bold}.ttf，原件未修改）。
 */
private fun bundledMiSans(): FontFamily {
    // MiSans 的 Regular 在 1080p 小字号下偏细、发虚；界面正文改用 Medium，强调用 Demibold。
    // SemiBold(600) 直接映射到 Demibold 文件，避免 Compose 找不到精确字重时做近似/合成而发虚。
    val regular = Font(R.font.misans_medium, FontWeight.Normal)
    val medium = Font(R.font.misans_demibold, FontWeight.Medium)
    val semibold = Font(R.font.misans_demibold, FontWeight.SemiBold)
    val boldFont = Font(R.font.misans_bold, FontWeight.Bold)
    return FontFamily(regular, medium, semibold, boldFont)
}

@Composable
fun DroidHandTheme(
    dark: Boolean,
    fontPath: String? = null,
    symbolPath: String? = null,
    pureBlack: Boolean = false,
    spec: ThemeSpec? = null,
    content: @Composable () -> Unit,
) {
    val colors = droidHandColors(dark, pureBlack, spec)
    val scheme = if (pureBlack) schemePureBlack else if (dark) schemeDark else schemeLight
    val sweep = when (spec?.focusStyle ?: 0) {
        1 -> listOf(colors.name, colors.nameEnd, colors.name)
        2 -> listOf(colors.name, colors.name, colors.name)
        3 -> listOf(Color.Transparent, Color.Transparent, Color.Transparent)
        else -> DFocus.sweep
    }
    SideEffect {
        activeFocusSweep = sweep
        activeFocusDurationMs = ((spec?.focusSpeed ?: 18) * 100).coerceIn(800, 3000)
        activeMotionMode = spec?.motionMode ?: 0
        activeGlyphScale = ((spec?.glyphWidth ?: 32) / 32f).coerceIn(0.6f, 1.5f)
        activeGlyphRound = spec?.glyphRound ?: 0
    }
    // 默认使用内置 MiSans 静态字体；用户字体文件在 IO 线程加载，避免主线程组合时读字体卡顿。
    val bundled = remember { bundledMiSans() }
    val customFamily by produceState<FontFamily?>(initialValue = null, fontPath) {
        val path = fontPath?.takeIf { java.io.File(it).isFile }
        value = if (path == null) null else withContext(Dispatchers.IO) {
            try {
                FontFamily(Typeface.createFromFile(path))
            } catch (e: Exception) {
                null
            }
        }
    }
    val family = customFamily ?: bundled
    val symbols by produceState<FontFamily?>(initialValue = null, symbolPath) {
        val path = symbolPath?.takeIf { java.io.File(it).isFile }
        value = if (path == null) null else withContext(Dispatchers.IO) {
            try {
                FontFamily(Typeface.createFromFile(path))
            } catch (e: Exception) {
                null
            }
        }
    }
    CompositionLocalProvider(
        LocalDroidHand provides colors,
        LocalSymFont provides symbols,
        LocalUiRadius provides (spec?.uiRadius ?: 22),
        LocalCardOpacity provides (spec?.cardOpacity ?: 90),
        LocalGlassStrength provides (spec?.glassStrength ?: 62),
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = MaterialTheme.typography.copy(
                titleLarge = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium, fontSize = 30.sp),
                bodyLarge = MaterialTheme.typography.bodyLarge.copy(fontSize = 22.sp),
                bodyMedium = MaterialTheme.typography.bodyMedium.copy(fontSize = 20.sp),
            ),
            content = {
                ProvideTextStyle(
                    TextStyle(
                        fontFamily = family ?: FontFamily.Default,
                        fontWeight = FontWeight.Normal,
                        fontSynthesis = FontSynthesis.All,
                    )
                ) {
                    content()
                }
            },
        )
    }
}
