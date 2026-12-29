package app.droidhand.launcher.ui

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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import app.droidhand.launcher.R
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
    /** Which set of bar artwork to use. */
    val dark: Boolean,
    /** AMOLED 纯黑：深色主题下背景 #000000，卡片/药丸保留极暗层次。 */
    val pureBlack: Boolean = false,
)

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
    dark = true,
    pureBlack = true,
)

val LocalDroidHand = staticCompositionLocalOf { Light }

/**
 * 可选的符号字体（U+E0E0 Ⓐ, U+E0E1 Ⓑ, U+E0EF ⊕ …），用户把字体文件放到
 * `files/fonts/symbols.ttf`; null means the key hints draw their own circles.
 */
val LocalSymFont = staticCompositionLocalOf<FontFamily?> { null }

/** Dock 玻璃效果总开关（设置 → 显示与主题）。关掉后 Dock 药丸回到实色。 */
val LocalGlassOn = androidx.compose.runtime.staticCompositionLocalOf { true }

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
    content: @Composable () -> Unit,
) {
    val colors = if (pureBlack) PureBlack else if (dark) Dark else Light
    val scheme = if (pureBlack) schemePureBlack else if (dark) schemeDark else schemeLight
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
        LocalSymFont provides symbols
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
