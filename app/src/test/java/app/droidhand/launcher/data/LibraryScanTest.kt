package app.droidhand.launcher.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LibraryScanTest {

    private fun tempDir(): File = Files.createTempDirectory("droidhand-lib-test").toFile()

    private fun touch(dir: File, name: String, bytes: Int = 128): File =
        File(dir, name).apply { parentFile?.mkdirs(); writeBytes(ByteArray(bytes)) }

    @Test
    fun scanFindsBaseGameSkipsUpdatesAndPrefersPlainOverCompressed() = runBlocking {
        val dir = tempDir()
        try {
            val baseId = "0100ABCDEF120000"
            touch(dir, "$baseId Game.nsp")
            touch(dir, "$baseId Game.nsz") // 同一标题的压缩版，优先级低于 NSP
            touch(dir, "0100ABCDEF120800 Update.nsp") // 更新包（非本体）应跳过
            touch(dir, "readme.zip")
            touch(dir, "bad.nx") // 非 NXAR 魔数应跳过

            val found = Library.scan(listOf(dir.absolutePath), emptyMap(), iconDir = null, assets = null, hosts = emptyList())
            assertEquals(1, found.size)
            val g = found.single()
            assertEquals(baseId, g.titleId)
            assertEquals(DumpFormat.NSP, g.format)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun scanUsesHostFoldersThenEdenFallbackAndManualOverride() = runBlocking {
        val dir = tempDir()
        try {
            val edenFile = touch(File(dir, "Eden"), "0100AAAA00010000 Eden Game.xci")
            val peanutFile = touch(File(dir, "Peanuts"), "0100BBBB00010000 Peanut Game.xci")
            val rootFile = touch(dir, "0100CCCC00010000 Root Game.xci")
            val bananaFile = touch(File(dir, "Banana"), "0100DDDD00010000 Banana Game.nsp")
            val hosts = listOf(Host.PEANUTS, Host.BANANA, Host.EDEN)

            val found = Library.scan(
                roots = listOf(dir.absolutePath),
                overrides = emptyMap(),
                iconDir = null,
                assets = null,
                hosts = hosts,
            )
            assertEquals(Host.EDEN, found.first { it.path == edenFile.absolutePath }.host)
            assertEquals(Host.PEANUTS, found.first { it.path == peanutFile.absolutePath }.host)
            assertEquals(Host.EDEN, found.first { it.path == rootFile.absolutePath }.host)
            assertEquals(Host.BANANA, found.first { it.path == bananaFile.absolutePath }.host)

            val overridden = Library.scan(
                roots = listOf(dir.absolutePath),
                overrides = mapOf(edenFile.absolutePath to "banana"),
                iconDir = null,
                assets = null,
                hosts = hosts,
            )
            assertEquals(Host.BANANA, overridden.first { it.path == edenFile.absolutePath }.host)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun scanAppliesHostOverrideAndSkipsHiddenStyles() = runBlocking {
        val dir = tempDir()
        try {
            val peanutBase = "0100AAAABBBB0000"
            val bananaBase = "0400AAAABBBB0000"
            val f1 = touch(dir, "$peanutBase Peanuts Game.nsp")
            touch(dir, "$bananaBase Banana Game.nsp")
            touch(dir, "0100AAAABBBB1000 DLC.nsp") // DLC（非本体）跳过

            val found = Library.scan(
                roots = listOf(dir.absolutePath),
                overrides = mapOf(f1.absolutePath to "banana"),
                iconDir = null,
                assets = null,
                hosts = emptyList(),
            )
            assertEquals(2, found.size)
            assertEquals(Host.BANANA, found.first { it.path == f1.absolutePath }.host)
            assertTrue(found.any { it.titleId == bananaBase })
            assertTrue(found.none { it.titleId == "0100AAAABBBB1000" })
        } finally {
            dir.deleteRecursively()
        }
    }
}