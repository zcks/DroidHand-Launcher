package app.droidhand.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameShopTest {

    private fun item(
        titleId: String? = "0100ABCDEF120000",
        file: String = "0100ABCDEF120000.nup",
        hostId: String = "peanuts",
    ) = GameShop.Item(
        id = "id",
        titleId = titleId,
        title = "测试游戏",
        publisher = null,
        version = "1.0.0",
        hostId = hostId,
        format = "nup",
        file = file,
        url = "http://192.168.31.15:5012/files/0100ABCDEF120000.nup",
        size = 1024L,
        sha256 = "a".repeat(64),
        cover = null,
        description = null,
    )

    private fun game(path: String, titleId: String?) = GameEntry(
        path = path,
        name = "本地游戏",
        titleId = titleId,
        host = Host.PEANUTS,
        isFolder = false,
        sizeBytes = 1024L,
    )

    @Test
    fun urlAllowedAcceptsHttpsAndPrivateLanHttpOnly() {
        assertTrue(GameShop.urlAllowed("https://droidhand.lifang.asia/store/store.json"))
        assertTrue(GameShop.urlAllowed("http://192.168.31.15:5012/store.json"))
        assertTrue(GameShop.urlAllowed("http://10.0.0.5:5012/store.json"))
        assertTrue(GameShop.urlAllowed("http://172.16.1.2:5012/store.json"))
        assertTrue(GameShop.urlAllowed("http://172.31.0.1/store.json"))
        assertTrue(GameShop.urlAllowed("http://127.0.0.1:5012/store.json"))
        assertTrue(GameShop.urlAllowed("http://nas.local:5012/store.json"))

        assertFalse(GameShop.urlAllowed("http://droidhand.lifang.asia/store.json"))
        assertFalse(GameShop.urlAllowed("http://172.32.0.1/store.json"))
        assertFalse(GameShop.urlAllowed("http://8.8.8.8/store.json"))
        assertFalse(GameShop.urlAllowed("ftp://192.168.31.15/store.json"))
        assertFalse(GameShop.urlAllowed("file:///sdcard/store.json"))
        assertFalse(GameShop.urlAllowed("not a url"))
        assertFalse(GameShop.urlAllowed(""))
    }

    @Test
    fun sanitizeFileNameRejectsTraversalAndNormalizesExtension() {
        assertNull(GameShop.sanitizeFileName("../evil.nup", "nup"))
        assertNull(GameShop.sanitizeFileName("dir/evil.nup", "nup"))
        assertNull(GameShop.sanitizeFileName("dir\\evil.nup", "nup"))
        assertNull(GameShop.sanitizeFileName(".hidden.nup", "nup"))
        assertNull(GameShop.sanitizeFileName("bad:name.nup", "nup"))
        assertNull(GameShop.sanitizeFileName("", "nup"))

        assertEquals("game.nup", GameShop.sanitizeFileName("game", "nup"))
        assertEquals("game.nup", GameShop.sanitizeFileName("game.nup", "nup"))
        assertEquals("GAME.NUP", GameShop.sanitizeFileName("GAME.NUP", "nup"))
        assertEquals("0100ABCDEF120000.nx", GameShop.sanitizeFileName("0100ABCDEF120000", "nx"))
    }

    @Test
    fun isInstalledMatchesTitleIdThenFileName() {
        val local = listOf(game("/storage/emulated/0/DroidHand/Peanuts/0100ABCDEF120000.nup", "0100abcdef120000"))
        assertTrue(GameShop.isInstalled(item(), local))
        assertFalse(GameShop.isInstalled(item(titleId = "0100ABCDEF129999"), local))

        // 没有 titleId 时退回文件名（忽略大小写）。
        val byName = listOf(game("/storage/emulated/0/DroidHand/Peanuts/Some Game.NUP", null))
        assertTrue(GameShop.isInstalled(item(titleId = null, file = "some game.nup"), byName))
        assertFalse(GameShop.isInstalled(item(titleId = null, file = "other.nup"), byName))
    }

    @Test
    fun targetDirMapsSupportedHostsToSharedSubdirs() {
        assertEquals("/storage/emulated/0/DroidHand/Peanuts", GameShop.targetDir("peanuts")?.path)
        assertEquals("/storage/emulated/0/DroidHand/Banana", GameShop.targetDir("banana")?.path)
        assertNull(GameShop.targetDir("droiddeck"))
        assertNull(GameShop.targetDir("unknown"))
    }

    @Test
    fun sizeTextFormatsGbAndMb() {
        assertEquals("5.00 GB", GameShop.sizeText(5L * 1024 * 1024 * 1024))
        assertEquals("1.5 MB", GameShop.sizeText(1536L * 1024))
    }
}