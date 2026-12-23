package app.droidhand.launcher.data

import java.io.File
import java.io.RandomAccessFile

/**
 * 游戏详情页的一行：容器里的一个包，或文件夹里发现的零散更新/DLC 文件。
 * [NUP]、[NX] 的包表和零散文件都归一到这里，详情页不再关心来源差异。
 */
data class DetailPart(
    /** [Nup.BASE] / [Nup.UPDATE] / [Nup.ADDON]。 */
    val kind: Int,
    /** 16 位十六进制标题 ID；容器没给（NX 的 DLC 没写内容 ID）时为 null。 */
    val titleId: String?,
    /** "1.1.1" 风格的版本字；读不出来为 null。 */
    val versionText: String?,
    /** 包/文件大小。 */
    val size: Long,
    /** 零散文件的完整路径；容器内的包为 null。 */
    val path: String? = null,
    /** NX 的更新是否标了可独立启动。 */
    val standalone: Boolean = false,
)

/**
 * 零散更新/DLC 的发现器（规则参考公开的标题 ID 约定，独立实现）：
 *
 * 标题 ID 的分类规则：
 * - 本体：低 12 位为 0x000；
 * - 更新：本体 + 0x800；
 * - 追加内容（DLC）：本体 + 0x1000 起的 0x1000 区块（低 12 位为 DLC 编号）。
 *
 * 一个文件的标题 ID 从哪里来：
 * - `.nsp`/`.nsz`：读 PFS0 文件表（明文区，不需要密钥），取 `<tid>.cnmt.nca` 与
 *   `<tid>.tik` 的名字——不需要完整密钥也能认出更新/DLC；
 * - `.xci`/`.xcz` 及一切别的：退回文件名里的 16 位十六进制猜（不一定准，但够用）。
 */
object Sniff {

    /** 一份零散文件带分类的结果。 */
    data class Loose(
        val kind: Int,
        val titleId: String,
        val path: String,
        val size: Long,
        val format: DumpFormat,
    )

    private val TITLE_ID = Regex("[0-9a-fA-F]{16}")

    /** 本体 ID：把低 12 位清零。 */
    private fun baseOf(tid: Long): Long = tid and 0xFFFFFFFFFFFFF000UL.toLong()

    /** 这个标题 ID 是本体的什么部件？不属于（不同游戏）则 null。 */
    fun classify(tid: String, baseTid: String): Int? {
        val t = tid.toLongOrNull(16) ?: return null
        val b = baseTid.toLongOrNull(16) ?: return null
        val base = baseOf(b)
        return when (t - base) {
            0L -> Nup.BASE
            0x800L -> Nup.UPDATE
            // DLC 占用本体 +0x1000 起的一个 0x1000 区块；+0x2000 已是下一款本体，不能算 DLC。
            in 0x1000L..0x1FFFL -> Nup.ADDON
            else -> null
        }
    }

    /** 从 PFS0 文件表里捞标题 ID（`.cnmt.nca` 与 `.tik` 的文件名）。失败返回空表。 */
    fun pfs0TitleIds(f: File): List<String> {
        val tids = LinkedHashSet<String>()
        try {
            RandomAccessFile(f, "r").use { raf ->
                val head = ByteArray(16)
                if (raf.read(head) != 16) return emptyList()
                if (String(head, 0, 4, Charsets.ISO_8859_1) != "PFS0") return emptyList()
                val count = readU32(head, 4)
                val strSize = readU32(head, 8)
                if (count <= 0 || count > 4096 || strSize <= 0 || strSize > 1 shl 20) return emptyList()
                val entryBytes = 24L * count
                val table = ByteArray(strSize)
                raf.seek(16 + entryBytes)
                if (raf.read(table) != strSize) return emptyList()
                // 条目：u64 偏移、u64 大小、u32 名字偏移、u32 保留。名字在字符串表里以 \0 结尾。
                val entry = ByteArray(24)
                raf.seek(16)
                for (i in 0 until count) {
                    if (raf.read(entry) != 24) break
                    val nameOff = readU32(entry, 16)
                    if (nameOff >= strSize) continue
                    var end = nameOff
                    while (end < strSize && table[end] != 0.toByte()) end++
                    val name = String(table, nameOff, end - nameOff, Charsets.ISO_8859_1)
                    TITLE_ID.find(name)?.value?.let { tids.add(it.uppercase()) }
                }
            }
        } catch (e: Exception) {
            // 读不动就当没有：详情页只是少几行，不影响游戏本身。
        }
        return tids.toList()
    }

    private fun readU32(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or
            ((b[at + 2].toInt() and 0xFF) shl 16) or ((b[at + 3].toInt() and 0xFF) shl 24)

    /**
     * 在 [dir]（含一级子文件夹）里找属于 [baseTid] 的零散更新/DLC 文件。
     * [skip] 是游戏自己的文件路径——别把本体列成"零散文件"。
     */
    fun looseFor(baseTid: String, dir: File, skip: String): List<Loose> {
        val out = mutableListOf<Loose>()
        val roots = listOf(dir) + (dir.listFiles { f -> f.isDirectory }?.take(64) ?: emptyList())
        var seen = 0
        for (root in roots) {
            val files = root.listFiles { f -> f.isFile } ?: continue
            for (f in files) {
                if (++seen > 500) return out
                if (f.absolutePath == skip) continue
                val ext = f.extension.lowercase()
                if (ext !in setOf("nup", "nsp", "xci", "nsz", "xcz", "nx")) continue
                val format = DumpFormat.of(f.name, false)
                if (format == DumpFormat.FOLDER) continue
                // 标题 ID：明文容器读文件表（最准），其余从文件名猜。
                val tids = if (format == DumpFormat.NSP || format == DumpFormat.NSZ) {
                    pfs0TitleIds(f)
                } else {
                    emptyList()
                }
                val candidates = tids.ifEmpty { TITLE_ID.find(f.name)?.value?.let { listOf(it) } ?: emptyList() }
                val ranked = candidates.mapNotNull { tid ->
                    classify(tid, baseTid)?.let { tid to it }
                }
                val pick = ranked.minByOrNull {
                    // 一个文件同时带几个 cnmt 名时（更新包常连本体的 cnmt 一起写），按更具体的归：
                    // DLC > 更新 > 本体。
                    when (it.second) {
                        Nup.ADDON -> 0
                        Nup.UPDATE -> 1
                        else -> 2
                    }
                }
                if (pick != null) {
                    out += Loose(pick.second, pick.first, f.absolutePath, f.length(), format)
                }
            }
        }
        return out
    }
}
