package app.droidhand.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameGenPresetTest {

    @Test
    fun flowDimsMatchTruncatedScaleForPortraitPanel() {
        // RP6 面板自然方向 1080x1920；C++ 侧用 uint32(extent * scale) 截断取整，必须与预设尺寸一致。
        val expected = listOf(864 to 1536, 720 to 1280, 900 to 1600, 1080 to 1920)
        assertEquals(4, FrameGenManager.presets().size)
        FrameGenManager.presets().forEachIndexed { i, p ->
            assertEquals(1080f * p.scale, p.flowW.toFloat(), 1.0f)
            assertEquals(1920f * p.scale, p.flowH.toFloat(), 1.0f)
            assertEquals(expected[i].first, (1080f * p.scale).toInt())
            assertEquals(expected[i].second, (1920f * p.scale).toInt())
            assertEquals(expected[i].first, p.flowW)
            assertEquals(expected[i].second, p.flowH)
        }
    }

    @Test
    fun resolvePresetPrefersPerGameOverrideAndFallsBackToGlobal() {
        val global = Settings(frameGenPreset = 2)
        assertEquals(2, FrameGenManager.resolvePreset(global, null))
        assertEquals(2, FrameGenManager.resolvePreset(global, "game.nsp"))
        val overridden = global.copy(frameGenPresetByGame = mapOf("game.nsp" to "3", "bad" to "x"))
        assertEquals(3, FrameGenManager.resolvePreset(overridden, "game.nsp"))
        assertEquals(2, FrameGenManager.resolvePreset(overridden, "other.nsp"))
        assertEquals(2, FrameGenManager.resolvePreset(overridden, "bad"))
        assertEquals(3, FrameGenManager.resolvePreset(Settings(frameGenPreset = 9), null))
        assertEquals(0, FrameGenManager.resolvePreset(Settings(frameGenPreset = -1), null))
    }

    @Test
    fun resolveModePrefersPerGameOverrideAndFallsBackToGlobal() {
        val global = Settings(frameGenMode = 2)
        assertEquals(2, FrameGenManager.resolveMode(global, null))
        assertEquals(2, FrameGenManager.resolveMode(global, "game.nsp"))
        val overridden = global.copy(frameGenModeByGame = mapOf("game.nsp" to "0", "bad" to "9"))
        assertEquals(0, FrameGenManager.resolveMode(overridden, "game.nsp"))
        assertEquals(2, FrameGenManager.resolveMode(overridden, "other.nsp"))
        assertEquals(2, FrameGenManager.resolveMode(overridden, "bad"))
        assertEquals(1, FrameGenManager.resolveMode(Settings(frameGenMode = 1), null))
        assertEquals("跟随全局（2x）", FrameGenManager.modeOverrideLabel(global, "game.nsp"))
        assertEquals("关闭", FrameGenManager.modeOverrideLabel(overridden, "game.nsp"))
        assertEquals("补帧到 60", FrameGenManager.modeLabel(1))
    }

    @Test
    fun resolveEnginePrefersPerGameOverrideAndFallsBackToGlobal() {
        val global = Settings(frameGenEngine = FrameGenManager.ENGINE_LSFG4)
        assertEquals(1, FrameGenManager.resolveEngine(global, null))
        assertEquals(1, FrameGenManager.resolveEngine(global, "game.nsp"))
        val overridden = global.copy(frameGenEngineByGame = mapOf("game.nsp" to "0", "bad" to "9"))
        assertEquals(0, FrameGenManager.resolveEngine(overridden, "game.nsp"))
        assertEquals(1, FrameGenManager.resolveEngine(overridden, "other.nsp"))
        assertEquals(1, FrameGenManager.resolveEngine(overridden, "bad"))
        assertEquals(0, FrameGenManager.resolveEngine(Settings(frameGenEngine = -1), null))
        assertEquals(1, FrameGenManager.resolveEngine(Settings(frameGenEngine = 9), null))
        assertEquals("跟随全局（LSFG 3.1（NPU））",
            FrameGenManager.engineOverrideLabel(Settings(frameGenEngine = FrameGenManager.ENGINE_LSFG3), "game.nsp"))
        assertEquals("LSFG 3.1（NPU）", FrameGenManager.engineOverrideLabel(overridden, "game.nsp"))
        assertEquals("LSFG 3.1（NPU）", FrameGenManager.engineLabel(0))
        assertEquals("LSFG 4.0（GPU）", FrameGenManager.engineLabel(1))
    }

    @Test
    fun configWritesModeAndFlowScale() {
        assertEquals("mode=target\ntarget=60\nflow=0.6667\nmodel=3\n",
            FrameGenManager.configFor(1, 1))
        assertEquals("mode=fixed\nmult=2\nflow=0.8000\nmodel=3\n",
            FrameGenManager.configFor(2, 0))
        assertEquals("mode=fixed\nmult=2\nflow=1.0000\nmodel=4\n",
            FrameGenManager.configFor(2, 3, FrameGenManager.ENGINE_LSFG4))
        assertEquals("mode=fixed\nmult=2\nflow=1.0000\nmodel=4\nrefresh=60.00\n",
            FrameGenManager.configFor(2, 3, FrameGenManager.ENGINE_LSFG4, 60f))
    }

    @Test
    fun labelsAndHintsAvoidPercentOrFlowResolution() {
        for (i in 0 until FrameGenManager.PRESET_COUNT) {
            val text = FrameGenManager.presetLabel(i) + " " + FrameGenManager.presetDesc(i)
            assertFalse(text, text.contains("%"))
            assertFalse(text, text.contains("864"))
            assertFalse(text, text.contains("1536"))
            assertTrue(FrameGenManager.presetLabel(i).isNotBlank())
            assertTrue(FrameGenManager.presetDesc(i).isNotBlank())
        }
    }
}
