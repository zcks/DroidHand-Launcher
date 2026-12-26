package app.droidhand.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelCapsTest {

    @Test
    fun dumpFormatDetectsExtensionAndFolder() {
        assertEquals(DumpFormat.NSP, DumpFormat.of("Game.nsp", false))
        assertEquals(DumpFormat.XCI, DumpFormat.of("game.XCI", false))
        assertEquals(DumpFormat.NSZ, DumpFormat.of("game.nsz", false))
        assertEquals(DumpFormat.XCZ, DumpFormat.of("game.xcz", false))
        assertEquals(DumpFormat.NUP, DumpFormat.of("game.nup", false))
        assertEquals(DumpFormat.NX, DumpFormat.of("game.nx", false))
        assertEquals(DumpFormat.NSP, DumpFormat.of("game.unknown", false))
        assertEquals(DumpFormat.FOLDER, DumpFormat.of("folder", true))
    }

    @Test
    fun hostGuessMapsTitleIdFamilies() {
        assertEquals(Host.BANANA, Host.guess("0400000000000001"))
        assertEquals(Host.BANANA, Host.guess("04abcdef01234567"))
        assertEquals(Host.PEANUTS, Host.guess("0100000000000001"))
        assertEquals(Host.PEANUTS, Host.guess("01abcdef01234567"))
        assertNull(Host.guess("0200000000000001"))
        assertNull(Host.guess(null))
    }

    @Test
    fun hostLookupIsCaseInsensitiveAndFallsBackToBanana() {
        assertEquals(Host.PEANUTS, Host.ofOrNull("peanuts"))
        assertEquals(Host.PEANUTS, Host.ofOrNull("PEANUTS NATIVE"))
        assertEquals(Host.BANANA, Host.ofOrNull("banana native"))
        assertNull(Host.ofOrNull("missing"))
        assertEquals(Host.BANANA, Host.of(null))
        assertEquals(Host.PEANUTS, Host.byPackage("dev.nxnative.android.peanuts"))
        assertEquals(Host.EDEN, Host.byPackage("dev.eden.eden_emulator"))
        assertEquals(Host.EDEN, Host.byPackage("dev.eden.eden_emulator.nightly"))
        assertEquals(Host.EDEN, Host.byPackage("dev.legacy.eden_emulator"))
        assertEquals(Host.EDEN, Host.ofOrNull("eden"))
        assertNull(Host.byPackage("com.example.none"))
    }

    @Test
    fun capsAllowPlainFormatsAndLeaveCompressedUnknown() {
        assertEquals(Support.YES, Caps.support(Host.PEANUTS, DumpFormat.NSP))
        assertEquals(Support.YES, Caps.support(Host.BANANA, DumpFormat.XCI))
        assertEquals(Support.YES, Caps.support(Host.PEANUTS, DumpFormat.FOLDER))
        assertEquals(Support.YES, Caps.support(Host.PEANUTS, DumpFormat.NUP))
        assertEquals(Support.UNKNOWN, Caps.support(Host.PEANUTS, DumpFormat.NSZ))
        assertEquals(Support.UNKNOWN, Caps.support(Host.BANANA, DumpFormat.XCZ))
        assertEquals(Support.UNKNOWN, Caps.support(Host.BANANA, DumpFormat.NX))
    }

    @Test
    fun capsForEdenAreFileBasedAndAcceptXcz() {
        assertEquals(Support.YES, Caps.support(Host.EDEN, DumpFormat.NSP))
        assertEquals(Support.YES, Caps.support(Host.EDEN, DumpFormat.XCI))
        assertEquals(Support.YES, Caps.support(Host.EDEN, DumpFormat.XCZ))
        assertEquals(Support.UNKNOWN, Caps.support(Host.EDEN, DumpFormat.NSZ))
        assertEquals(Support.NO, Caps.support(Host.EDEN, DumpFormat.NUP))
        assertEquals(Support.NO, Caps.support(Host.EDEN, DumpFormat.FOLDER))
        assertEquals(Support.UNKNOWN, Caps.support(Host.EDEN, DumpFormat.NX))
    }

    @Test
    fun defaultHostUsesFolderThenFormatThenTitleId() {
        val both = listOf(Host.PEANUTS, Host.BANANA, Host.EDEN)
        assertEquals(Host.EDEN, Host.forFolder("Eden"))
        assertEquals(Host.PEANUTS, Host.forFolder("Peanut"))
        assertEquals(Host.BANANA, Host.forFolder("banana"))
        assertEquals(Host.EDEN, Host.forPath("/storage/emulated/0/DroidHand/EDEN/Sub/Game/game.xci"))
        assertEquals(Host.PEANUTS, Host.defaultFor("/storage/emulated/0/DroidHand/Peanuts/game.xci", "010015100B514000", DumpFormat.XCI, both))
        assertEquals(Host.BANANA, Host.defaultFor("/storage/emulated/0/DroidHand/Banana/game.nsp", "010015100B514000", DumpFormat.NSP, both))
        assertEquals(Host.EDEN, Host.defaultFor("/storage/emulated/0/DroidHand/random/game.xci", "010015100B514000", DumpFormat.XCI, both))
        assertEquals(Host.EDEN, Host.defaultFor("/storage/emulated/0/DroidHand/random/game.nsz", "010015100B514000", DumpFormat.NSZ, both))
        assertEquals(Host.PEANUTS, Host.defaultFor("/storage/emulated/0/DroidHand/random/game.xci", "010015100B514000", DumpFormat.XCI, listOf(Host.PEANUTS)))
        assertEquals(Host.PEANUTS, Host.defaultFor("/storage/emulated/0/DroidHand/random/game.nup", "010015100B514000", DumpFormat.NUP, both))
        assertEquals(Host.BANANA, Host.defaultFor("/storage/emulated/0/DroidHand/random/game.nup", "0400000000000000", DumpFormat.NUP, both))
    }

    @Test
    fun hostMetadataAndConflictPackageCoverage() {
        assertEquals(FirstFrameProbe.SURFACE, Host.EDEN.firstFrameProbe)
        assertEquals(FirstFrameProbe.LOG, Host.PEANUTS.firstFrameProbe)
    }

    @Test
    fun sniffClassifiesBaseUpdateAndAddon() {
        val base = "0100000000000000"
        assertEquals(Nup.BASE, Sniff.classify("0100000000000000", base))
        assertEquals(Nup.UPDATE, Sniff.classify("0100000000000800", base))
        assertEquals(Nup.ADDON, Sniff.classify("0100000000001000", base))
        assertEquals(Nup.ADDON, Sniff.classify("0100000000001FFF", base))
        assertNull(Sniff.classify("0100000000002000", base))
        assertNull(Sniff.classify("0200000000001000", base))
        assertNull(Sniff.classify("not-a-title-id", base))

        val mhBase = "0100B04011742000"
        assertEquals(Nup.ADDON, Sniff.classify("0100B0401174300C", mhBase))
        assertNull(Sniff.classify("0100B04011744000", mhBase))
    }
}