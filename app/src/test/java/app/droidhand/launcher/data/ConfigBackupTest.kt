package app.droidhand.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupTest {

    @Test
    fun rebasePathRewritesOnlyInternalFilesPrefixes() {
        val filesDir = "/data/data/app.droidhand.launcher/files/"
        val raw = """{"u0":"/data/data/app.droidhand.launcher/files/avatars/u_0.jpg","font":"/data/user/0/app.droidhand.launcher/files/fonts/a.ttf"}"""
        val out = ConfigBackup.rebasePath(raw, filesDir)
        assertEquals(
            """{"u0":"/data/data/app.droidhand.launcher/files/avatars/u_0.jpg","font":"/data/user/0/app.droidhand.launcher/files/fonts/a.ttf"}"""
                .replace("/data/data/app.droidhand.launcher/files/", "/new/files/")
                .replace("/data/user/0/app.droidhand.launcher/files/", "/new/files/"),
            ConfigBackup.rebasePath(raw, "/new/files/"),
        )
        // 外部目录 / 没有 /files/ 的路径不动
        assertEquals("/storage/emulated/0/DroidHand/a.nsp", ConfigBackup.rebasePath("/storage/emulated/0/DroidHand/a.nsp", filesDir))
        assertEquals("plain", ConfigBackup.rebasePath("plain", filesDir))
    }

    @Test
    fun validEntryNameRejectsTraversalAndSeparators() {
        assertTrue(ConfigBackup.validEntryName("cover.jpg"))
        assertTrue(ConfigBackup.validEntryName("u_0_123.png"))
        assertFalse(ConfigBackup.validEntryName(""))
        assertFalse(ConfigBackup.validEntryName("."))
        assertFalse(ConfigBackup.validEntryName(".."))
        assertFalse(ConfigBackup.validEntryName("../x.png"))
        assertFalse(ConfigBackup.validEntryName("a/b.png"))
        assertFalse(ConfigBackup.validEntryName("a\\b.png"))
        assertFalse(ConfigBackup.validEntryName("a..b"))
    }
}