package app.droidhand.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ParsersTest {

    private fun tempFile(name: String, bytes: ByteArray): File =
        File(Files.createTempDirectory("droidhand-parser-test").toFile(), name).apply { writeBytes(bytes) }

    private fun u32(v: Int) = byteArrayOf(
        (v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(), ((v ushr 24) and 0xFF).toByte(),
    )

    private fun u64(v: Long) = u32(v.toInt()) + u32((v ushr 32).toInt())

    private fun pfs0(entries: List<Pair<String, ByteArray>>): ByteArray {
        val names = entries.map { it.first }
        val strings = names.joinToString("") { it + "\u0000" }.toByteArray(Charsets.ISO_8859_1)
        val header = "PFS0".toByteArray() + u32(entries.size) + u32(strings.size) + u32(0)
        val tableSize = 24 * entries.size
        var relOff = 0L
        val out = ArrayList<Byte>()
        out.addAll(header.toList())
        var nameOff = 0
        for ((name, data) in entries) {
            out.addAll(u64(relOff).toList())
            out.addAll(u64(data.size.toLong()).toList())
            out.addAll(u32(nameOff).toList())
            out.addAll(u32(0).toList())
            nameOff += name.toByteArray(Charsets.ISO_8859_1).size + 1
            relOff += data.size
        }
        out.addAll(strings.toList())
        for ((_, data) in entries) out.addAll(data.toList())
        return out.toByteArray()
    }

    @Test
    fun sniffPfs0FindsAndDedupesTitleIds() {
        val tid = "0100ABCDEF120000"
        val f = tempFile("a.nsp", pfs0(listOf(
            "$tid.cnmt.nca" to byteArrayOf(1, 2, 3),
            "$tid.tik" to byteArrayOf(4, 5),
            "misc.bin" to byteArrayOf(6),
        )))
        try {
            assertEquals(listOf(tid), Sniff.pfs0TitleIds(f))
        } finally {
            f.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun nspRejectsRetailEncryptedContainer() {
        val fakeNca = ByteArray(0xC00) // 0x200 处不是 NCA3/NCA2/NCA0
        val f = tempFile("retail.nsp", pfs0(listOf("fake.nca" to fakeNca)))
        try {
            assertNull(Nsp.read(f))
            assertEquals("retail", Nsp.lastError)
        } finally {
            f.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun nupRejectsBadMagicAndReportsShortFile() {
        val short = tempFile("short.nup", ByteArray(16))
        val bad = tempFile("bad.nup", ByteArray(0x80).also { it[0] = 'X'.code.toByte() })
        try {
            assertNull(Nup.read(short))
            assertEquals("short", Nup.lastError)
            assertNull(Nup.read(bad))
            assertEquals("no magic", Nup.lastError)
            assertEquals("1.2.3", Nup.dotted(0x00010203))
            assertEquals("0.0.0", Nup.dotted(0))
            assertEquals("1.0.0", Nup.Part(Nup.BASE, 1, 0, 0).versionText)
            assertEquals("1.2.3", Nup.Part(Nup.BASE, 1, 0x10203, 0).versionText)
        } finally {
            short.parentFile?.deleteRecursively()
            bad.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun nxRejectsTruncatedAndBadHeader() {
        val short = tempFile("short.nx", ByteArray(32))
        val zeros = tempFile("zeros.nx", ByteArray(4096 * 2))
        try {
            assertNull(Nx.read(short))
            assertNotNull(Nx.lastError)
            assertNull(Nx.read(zeros))
            assertNotNull(Nx.lastError)
        } finally {
            short.parentFile?.deleteRecursively()
            zeros.parentFile?.deleteRecursively()
        }
    }
}