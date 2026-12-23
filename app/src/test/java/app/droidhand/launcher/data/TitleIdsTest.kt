package app.droidhand.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleIdsTest {

    private val catId = "010000000000000A"
    private val fezId = "010000000000000B"
    private val zeldaId = "010000000000000C"
    private val map = mapOf(
        "cat" to catId,
        "fez" to fezId,
        "zelda breath of the wild" to zeldaId,
    )

    @Test
    fun shortKeysDoNotParticipateInNameResolution() {
        assertNull(TitleIds.resolveIn(map, "Cat"))
        assertNull(TitleIds.resolveIn(map, "fez"))
        assertNull(TitleIds.resolveIn(map, "fez nintendo switch edition"))
    }

    @Test
    fun longNamesResolveAfterNormalizationAndSuffixStripping() {
        assertEquals(
            zeldaId,
            TitleIds.resolveIn(map, "Zelda: Breath of the Wild"),
        )
        assertEquals(
            zeldaId,
            TitleIds.resolveIn(map, "Zelda Breath of the Wild Nintendo Switch 2 Edition"),
        )
    }

    @Test
    fun looksLikeTitleIdAcceptsOnly16HexChars() {
        assertTrue(TitleIds.looksLikeTitleId("0100ABCDEF123456"))
        assertTrue(TitleIds.looksLikeTitleId("  0100abcdef123456  "))
        assertFalse(TitleIds.looksLikeTitleId("0100abcdef12345"))
        assertFalse(TitleIds.looksLikeTitleId("0100abcdef12345Z"))
    }
}