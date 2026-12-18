package app.droidhand.launcher.ui

import android.graphics.Typeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import app.droidhand.launcher.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The console's look. Every length in this app is written in the 1920x1080 space the design was
 * measured in; `Ns2App` swaps the local Density so 1.dp means one design pixel and the whole home
 * screen scales with the panel instead of falling apart on a different one.
 */
data class Ns2Colors(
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
    /** Which set of bar artwork to use. */
    val dark: Boolean,
)

private val Light = Ns2Colors(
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
    dark = false,
)

private val Dark = Ns2Colors(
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
    dark = true,
)

val LocalNs2 = staticCompositionLocalOf { Light }

/**
 * 全界面粗体开关（设置 → 显示与主题 → 粗体）。
 * 根层把默认文字样式设成 Bold，显式写了 Medium 的地方用 nsW() 跟着变粗。
 */
val LocalBold = staticCompositionLocalOf { false }

/** 字体粗细：开了粗体就是 Bold，否则用传进来的原值。只能在 @Composable 里用。 */
@androidx.compose.runtime.Composable
fun nsW(base: FontWeight): FontWeight = if (LocalBold.current) FontWeight.Bold else base

/**
 * The console's symbol font (U+E0E0 Ⓐ, U+E0E1 Ⓑ, U+E0EF ⊕ …) when the user has put one in
 * `files/fonts/symbols.ttf`; null means the key hints draw their own circles.
 */
val LocalSymFont = staticCompositionLocalOf<FontFamily?> { null }

/** 界面玻璃效果总开关（设置 → 显示与主题）。关掉后 dock / 设置选中行回到实色。 */
val LocalGlassOn = androidx.compose.runtime.staticCompositionLocalOf { true }

/** 当前静态壁纸的路径（null = 没设）。dock 的液态玻璃要拿它做"背后模糊"。 */
val LocalWallpaperPath = androidx.compose.runtime.staticCompositionLocalOf<String?> { null }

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
    /** 卡片之间的间距 = 20dp（卡 386 + 20 = 节距 406）。 */
    val tileGapNormal = 20.dp
    /** 「经典」动效下同样按 20dp 间距（旧版 10dp 单侧留白已被实测值取代）。 */
    val tileGapClassic = 15.dp
    /** 选中卡不再放大（选中卡尺寸与普通卡一致），所以两侧不需要额外让位。 */
    val tileGapSelected = 20.dp
    /** 选中卡片的放大上限。卡片按这个倍数预留盒子，放大到上限时正好填满，
     *  多出来的部分落在两卡之间的空隙里，不会推挤也不会盖住邻居。 */
    /** 选中/取消选中的过渡时长：卡片缩放、焦点环淡入淡出、间距收放共用同一条，
     *  这样"旧卡缩小 + 新卡放大"是同一个动作，而不是几段各走各的。 */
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

private val TILE_COLORS = listOf(
    Color(0xFF2F5D8A), Color(0xFF8A3A3A), Color(0xFF3A6B4F), Color(0xFF6B4A8A),
    Color(0xFF8A6A2F), Color(0xFF2F6B7A), Color(0xFF7A3A5E), Color(0xFF454F8A),
)

fun tileColorFor(name: String): Color {
    var h = 0
    for (c in name) h = h * 31 + c.code
    return TILE_COLORS[Math.floorMod(h, TILE_COLORS.size)]
}

private val schemeLight = lightColorScheme(
    primary = Color(0xFFE60012),
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF4F4F4),
    onBackground = Color(0xFF101010),
    onSurface = Color(0xFF101010),
)

private val schemeDark = darkColorScheme(
    primary = Color(0xFFFF3B30),
    background = Color(0xFF161616),
    surface = Color(0xFF232323),
    onBackground = Color(0xFFF7F7F7),
    onSurface = Color(0xFFF7F7F7),
)

/**
 * 内置 MiSans 静态字体（res/font/misans_{regular,medium,bold}.ttf，原件未修改）。
 * 之前用 MiSans 可变字体（MiSansVF）在 1080p 小字号下发虚：可变字体没有 TrueType hinting
 * （缺 prep/gasp 指令），改用小米提供的静态 TTF（带 hinting），小字更清晰。
 */
private fun bundledMiSans(bold: Boolean): FontFamily {
    // MiSans 的 Regular 在 1080p 小字号下偏细、发虚；界面正文改用 Medium，强调用 Demibold。
    val regular = Font(R.font.misans_medium, FontWeight.Normal)
    val medium = Font(R.font.misans_demibold, FontWeight.Medium)
    val boldFont = Font(R.font.misans_bold, FontWeight.Bold)
    return if (bold) FontFamily(medium, boldFont) else FontFamily(regular, medium, boldFont)
}

@Composable
fun Ns2Theme(
    dark: Boolean,
    fontPath: String? = null,
    symbolPath: String? = null,
    bold: Boolean = false,
    content: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val colors = if (dark) Dark else Light
    // A font the user handed us (any .ttf/.otf) replaces the system one for every string on
    // screen; without one the theme uses the bundled MiSans.
    val family = remember(fontPath, bold) {
        // 默认内置 MiSans（小米字体，免费商用，可变字重）：
        // 普通文字 400、显式 Medium 500、粗体开关 / 标题 700 都走同一份可变字体的 wght 轴，
        // 不再依赖设备自带字体；用户在设置里自选了字体文件时以用户字体为准。
        val path = fontPath?.takeIf { java.io.File(it).isFile }
        if (path != null) {
            try {
                val base = Typeface.createFromFile(path)
                FontFamily(if (bold) Typeface.create(base, Typeface.BOLD) else base)
            } catch (e: Exception) {
                bundledMiSans(bold)
            }
        } else {
            bundledMiSans(bold)
        }
    }
    val symbols = remember(symbolPath) {
        symbolPath?.let { path ->
            try {
                FontFamily(Typeface.createFromFile(path))
            } catch (e: Exception) {
                null
            }
        }
    }
    CompositionLocalProvider(
        LocalNs2 provides colors,
        LocalSymFont provides symbols,
        LocalBold provides bold
    ) {
        MaterialTheme(
            colorScheme = if (dark) schemeDark else schemeLight,
            typography = MaterialTheme.typography.copy(
                titleLarge = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium, fontSize = 30.sp),
                bodyLarge = MaterialTheme.typography.bodyLarge.copy(fontSize = 22.sp),
                bodyMedium = MaterialTheme.typography.bodyMedium.copy(fontSize = 20.sp),
            ),
            content = {
                // 开了粗体：默认文字样式直接给 Bold（没显式写 fontSynthesis 的地方靠合成加粗，
                // 自带粗体字的字体直接用真字形），显式写了 Medium 的由 nsW() 处理。
                ProvideTextStyle(
                    TextStyle(
                        fontFamily = family ?: FontFamily.Default,
                        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                        fontSynthesis = FontSynthesis.All,
                    )
                ) {
                    content()
                }
            },
        )
    }
}
