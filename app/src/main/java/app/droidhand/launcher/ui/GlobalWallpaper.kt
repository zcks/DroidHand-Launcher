package app.droidhand.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Wallpaper
import coil.compose.AsyncImage
import java.io.File

/** 全局壁纸背景（设置里「显示范围 = 全局」时铺在所有页面最底层；页面自身保持透明）。 */
@Composable
internal fun GlobalWallpaperBackground(settings: Settings, colors: DroidHandColors, modifier: Modifier = Modifier) {
    val wall = Wallpaper.forTheme(settings, colors.dark)
    if (wall.kind == Wallpaper.KIND_NONE) return
    if (colors.pureBlack && !settings.pureBlackWallpaper) return
    Box(modifier.fillMaxSize().background(colors.bg)) {
        val wpMod = Modifier.matchParentSize()
            .then(if (settings.wallpaperBlur > 0) Modifier.blur(settings.wallpaperBlur.dp) else Modifier)
        val fit = if (settings.wallpaperFit == 1) ContentScale.Fit else ContentScale.Crop
        val align = BiasAlignment(
            (settings.wallpaperCropX.coerceIn(0, 100) / 50f) - 1f,
            (settings.wallpaperCropY.coerceIn(0, 100) / 50f) - 1f,
        )
        when (wall.kind) {
            Wallpaper.KIND_BUILTIN -> Wallpaper.builtin(wall.id)?.let { w ->
                Image(painterResource(w.res), null, contentScale = fit, alignment = align, modifier = wpMod)
            }
            Wallpaper.KIND_CUSTOM -> wall.path?.let { p ->
                val f = File(p)
                if (f.isFile) AsyncImage(model = f, contentDescription = null, contentScale = fit, alignment = align, modifier = wpMod)
            }
        }
        if (settings.wallpaperBright < 100) {
            Box(Modifier.matchParentSize().background(colors.shade.copy(alpha = ((100 - settings.wallpaperBright) / 100f) * 0.55f)))
        } else if (settings.wallpaperBright > 100) {
            Box(Modifier.matchParentSize().background(colors.mediaOn.copy(alpha = ((settings.wallpaperBright - 100) / 20f).coerceIn(0f, 1f) * 0.18f)))
        }
        if (colors.dark) {
            val base = settings.wallpaperMaskDark.coerceIn(0, 100) / 100f
            val mcol = if (settings.wallpaperMaskDarkColor == 0) colors.shade else Color(settings.wallpaperMaskDarkColor)
            if (settings.wallpaperMaskDarkUniform) {
                Box(Modifier.matchParentSize().background(mcol.copy(alpha = base)))
            } else {
                val g = settings.wallpaperMaskGradient.coerceIn(0, 100) / 100f
                val topA = (base * (1f + 0.55f * g)).coerceIn(0f, 0.95f)
                val midA = (base * (1f - 0.35f * g)).coerceIn(0f, 0.8f)
                val botA = (base * (1f + 0.25f * g)).coerceIn(0f, 0.95f)
                Box(
                    Modifier.matchParentSize().background(
                        Brush.verticalGradient(
                            0f to mcol.copy(alpha = topA),
                            0.28f to mcol.copy(alpha = midA),
                            0.68f to mcol.copy(alpha = midA),
                            1f to mcol.copy(alpha = botA),
                        )
                    )
                )
            }
        } else {
            val mcol = if (settings.wallpaperMaskLightColor == 0 || settings.wallpaperMaskLightColor == -1) colors.mediaOn else Color(settings.wallpaperMaskLightColor)
            Box(Modifier.matchParentSize().background(mcol.copy(alpha = settings.wallpaperMaskLight.coerceIn(0, 100) / 100f)))
        }
    }
}
