package app.droidhand.launcher.ui

import androidx.compose.ui.graphics.Color
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.ThemeMode
import app.droidhand.launcher.data.Wallpaper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSpecTest {

    @Test
    fun accentOverrideDerivesNameTitleInfoAndEnd() {
        val spec = Settings(accentColor = 0xFF7C5CE6.toInt()).toThemeSpec()
        val light = droidHandColors(dark = false, spec = spec)
        val dark = droidHandColors(dark = true, spec = spec)
        assertEquals(Color(0xFF7C5CE6.toInt()), light.name)
        assertEquals(Color(0xFF7C5CE6.toInt()), light.info)
        assertEquals(Color(0xFF7C5CE6.toInt()), light.title)
        assertEquals(Color(0xFF7C5CE6.toInt()), dark.name)
        assertNotEquals(Color(0xFF59B4FF.toInt()), dark.name)
    }

    @Test
    fun baseColorOverrideRecomputesSurfaceTokens() {
        val spec = Settings(darkBgColor = 0xFF101418.toInt(), darkSurfaceColor = 0xFF1E242B.toInt(), darkTextColor = 0xFFF0F0F0.toInt()).toThemeSpec()
        val c = droidHandColors(dark = true, spec = spec)
        assertEquals(Color(0xFF101418.toInt()), c.bg)
        assertEquals(Color(0xFF1E242B.toInt()), c.surface)
        assertEquals(Color(0xFFF0F0F0.toInt()), c.text)
        assertNotEquals(c.bg, c.surface)
        assertNotEquals(c.text, c.sub)
    }

    @Test
    fun presetApplicationsSetExpectedTheme() {
        val light = THEME_PRESETS.first { it.id == "light" }.apply(Settings(themeMode = ThemeMode.DARK, pureBlack = true, dark = true))
        assertEquals(ThemeMode.LIGHT, light.themeMode)
        assertEquals(false, light.pureBlack)
        assertEquals(1, light.wallpaperKind)
        val neon = THEME_PRESETS.first { it.id == "neon" }.apply(Settings())
        assertEquals(ThemeMode.DARK, neon.themeMode)
        assertEquals(0xFF7C5CE6.toInt(), neon.accentColor)
        assertEquals("dusk", neon.wallpaperId)
        assertTrue(neon.dockIconScheme == 2)
    }

    @Test
    fun colorPickerAdjustClampsChannels() {
        val start = 0xFF102030.toInt()
        assertEquals(0xFF182030.toInt(), colorPickerAdjust(start, 0, 8))
        assertEquals(0xFF10FF30.toInt(), colorPickerAdjust(start, 1, 500))
        assertEquals(0xFF102000.toInt(), colorPickerAdjust(start, 2, -100))
    }

    @Test
    fun wallpaperFallbackUsesSharedWhenOverrideUnset() {
        val s = Settings(wallpaperKind = Wallpaper.KIND_BUILTIN, wallpaperId = "night", wallpaperDarkKind = -1)
        val dark = Wallpaper.forTheme(s, dark = true)
        assertEquals("night", dark.id)
        val over = Settings(wallpaperKind = Wallpaper.KIND_BUILTIN, wallpaperId = "night", wallpaperDarkKind = Wallpaper.KIND_BUILTIN, wallpaperDarkId = "dusk")
        assertEquals("dusk", Wallpaper.forTheme(over, dark = true).id)
    }
}
