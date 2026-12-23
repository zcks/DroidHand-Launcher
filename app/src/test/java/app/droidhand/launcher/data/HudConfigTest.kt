package app.droidhand.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudConfigTest {

    @Test
    fun clampsAlphaAndLayoutRanges() {
        assertEquals(0, HudConfig.clampAlpha(-5))
        assertEquals(80, HudConfig.clampAlpha(999))
        assertEquals(55, HudConfig.clampAlpha(55))
        assertEquals(HudConfig.LAYOUT_AUTO, HudConfig.clampLayout(-1))
        assertEquals(HudConfig.LAYOUT_V, HudConfig.clampLayout(9))
    }

    @Test
    fun emptyMaskFallsBackToAllItems() {
        assertEquals(HudConfig.ITEMS_ALL, HudConfig.effectiveMask(0))
        assertEquals(0b0000_0101, HudConfig.effectiveMask(0b0000_0101))
        assertEquals(HudConfig.ITEMS_ALL, HudConfig.effectiveMask(0x100))
    }

    @Test
    fun displayOrderIsTheDocumentedPermutation() {
        assertEquals(
            listOf(0, 1, 2, 4, 3, 5, 6, 7),
            HudConfig.displayOrder.toList(),
        )
        assertEquals(8, HudConfig.displayOrder.toSet().size)
    }

    @Test
    fun migratesV1Items() {
        val allV1 = (1 shl 0) or (1 shl 1) or (1 shl 2) or (1 shl 3) or (1 shl 4) or (1 shl 5) or (1 shl 6)
        assertEquals(HudConfig.ITEMS_ALL, HudConfig.migrateV1Mask(allV1))

        val mem = HudConfig.migrateV1Mask(1 shl 4)
        assertTrue(HudConfig.hasItem(mem, 3)) // 内存 bit4 -> bit3
        assertTrue(HudConfig.hasItem(mem, 6)) // 电池默认开
        assertTrue(HudConfig.hasItem(mem, 7)) // 时间默认开

        val wind = HudConfig.migrateV1Mask(1 shl 5)
        assertTrue(HudConfig.hasItem(wind, 4)) // 风速 bit5 -> bit4
        assertFalse(HudConfig.hasItem(wind, 5))

        val cpuAndTemp = HudConfig.migrateV1Mask((1 shl 1) or (1 shl 3))
        assertEquals((1 shl 1) or (1 shl 6) or (1 shl 7), cpuAndTemp)
    }

    @Test
    fun migratesV2Items() {
        assertEquals(1 shl 1, HudConfig.migrateV2Mask((1 shl 1) or (1 shl 2)))
        assertEquals(1 shl 3, HudConfig.migrateV2Mask(1 shl 4)) // 内存
        assertEquals(1 shl 4, HudConfig.migrateV2Mask(1 shl 5)) // 风速
        assertEquals(1 shl 5, HudConfig.migrateV2Mask(1 shl 6)) // 功耗
        assertEquals(1 shl 6, HudConfig.migrateV2Mask(1 shl 7)) // 电池
        assertEquals(1 shl 7, HudConfig.migrateV2Mask(1 shl 8)) // 剩余 -> 时间
    }
}