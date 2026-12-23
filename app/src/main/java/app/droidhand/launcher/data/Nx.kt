package app.droidhand.launcher.data

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale

/**
 * `.nx` 容器（NXFormat）读取器。文件由三部分组成：两份 256 字节的文件头（各占一页，
 * 偏移 0 和 4096，内容互为备份）、一段 Catalog 元数据表、一个 Media 数据区。这里只读
 * 文件头、Catalog 和 Media 的记录表，游戏本体字节一律不碰——几个 KiB 的读取就能拿到
 * 标题、图标、版本和包清单。
 *
 * 类型判断只看内容不看文件名：任何 `.nx` 先做魔数嗅探，两页头部都不是 NXAR 的直接放弃，
 * 所以别的程序恰好用 `.nx` 命名的文件不会被误列成游戏。
 */
object Nx {

    /** 包类型，与 [Nup] 的常量对齐。 */
    const val BASE = 0
    const val UPDATE = 1
    const val ADDON = 2

    private const val MAX_CATALOG = 16L shl 20   // Catalog 规格自限 16 MiB
    private const val MAX_ICON = 16L shl 20
    private const val MAX_TEXT = 4096
    private const val MAX_MEDIA_BLOB = 64L shl 20
    private const val MAX_NACP = 0x3070         // 标题/版本落在 NACP 前 0x3070 字节内

    /** 为什么上一次 [read] 一无所获，供扫描日志用。 */
    var lastError: String? = null

    /** 容器里的一个包：本体、最新更新或一个 DLC。 */
    class Part(
        /** [BASE]、[UPDATE] 或 [ADDON]。 */
        val kind: Int,
        /** DLC 自带的内容 ID（快照声明了才有）；本体与更新跟游戏同 ID。 */
        val contentId: Long?,
        val version: Long,
        /** 快照自带的展示版本（"1.1.1"），没有则为 null。 */
        val versionText: String?,
        /** 更新能否独立启动（其程序不是主程序）：决定无本体时能不能列为游戏。 */
        val standalone: Boolean,
    ) {
        val versionLabel: String get() = versionText ?: dotted(version)
    }

    /** 一个 `.nx` 对它所装游戏的描述。`icon` 是 JPEG 或 PNG 的原始字节。 */
    class Info(
        /** 游戏标题 ID（大写 16 位十六进制）。 */
        override val titleId: String,
        /** 装了本体或更新包才算游戏；纯 DLC 文件不单独成卡。 */
        override val game: Boolean,
        /** 展示版本的 NCM 数值（快照 0 为本体 1.0.0）。 */
        val version: Long,
        /** 容器自己标注的展示版本，优先于从数值推导。 */
        override val versionText: String?,
        override val name: String?,
        override val publisher: String?,
        override val icon: ByteArray?,
        /** 目标平台原始值（规格 1/2 有定义，未知为 0）；UI 以标题 ID 前缀为准。 */
        val platform: Int,
        val parts: List<Part> = emptyList(),
    ) : PackedDump {
        override val iconExt: String
            get() = if (icon != null && icon.size > 1 && icon[0] == 0xFF.toByte()) "jpg" else "png"

        override val addonCount: Int get() = parts.count { it.kind == ADDON }
    }

    private class Bad(val code: String) : Exception(code)

    private fun fail(code: String): Nothing = throw Bad(code)

    /** 定位读取：所有越界一律按坏文件处理，绝不把部分读到的字节当真。 */
    private class Src(val raf: RandomAccessFile, val size: Long) {
        fun has(off: Long, len: Long): Boolean = off >= 0 && len >= 0 && off <= size && len <= size - off

        fun bytes(off: Long, len: Int): ByteArray {
            if (len < 0 || !has(off, len.toLong())) fail("truncated")
            val out = ByteArray(len)
            raf.seek(off)
            raf.readFully(out)
            return out
        }

        /** 带上限的读取：字段声称的长度超过上限就不是我们认识的文件。 */
        fun bytesCapped(off: Long, len: Long, cap: Long): ByteArray {
            if (len > cap) fail("oversized")
            return bytes(off, len.toInt())
        }
    }

    // ---- 基础工具 ----------------------------------------------------------

    private fun u16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun u32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
                ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)

    private fun u64(b: ByteArray, o: Int): Long = u32(b, o) or (u32(b, o + 4) shl 32)

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    /**
     * 头部自校验用的是 CRC32C（反射 Castagnoli 多项式 0x82F63B78）。
     * minSdk 31 而 java.util.zip.CRC32C 是 API 34 才有的类，所以这里用查表实现。
     */
    private val CRC32C_TABLE = IntArray(256) { i ->
        var c = i
        repeat(8) { c = if ((c and 1) != 0) (c ushr 1) xor 0x82F63B78.toInt() else c ushr 1 }
        c
    }

    private fun crc32c(data: ByteArray, len: Int): Long {
        var c = -1
        val n = minOf(len, data.size)
        for (i in 0 until n) {
            c = CRC32C_TABLE[(c xor data[i].toInt()) and 0xFF] xor (c ushr 8)
        }
        return c.inv().toLong() and 0xFFFFFFFFL
    }

    private fun dotted(v: Long): String =
        if (v <= 0) "1.0.0" else "${v shr 16}.${(v shr 8) and 0xFF}.${v and 0xFF}"

    private fun text(b: ByteArray, off: Int, len: Int): String? {
        if (off < 0 || len <= 0 || off + len > b.size) return null
        var end = off
        val stop = off + len
        while (end < stop && b[end] != 0.toByte()) end++
        val s = String(b, off, end - off, Charsets.UTF_8).trim()
        return s.ifEmpty { null }
    }

    private fun looksLikeImage(d: ByteArray): Boolean =
        d.size > 8 && ((d[0] == 0xFF.toByte() && d[1] == 0xD8.toByte()) ||
                (d[0] == 0x89.toByte() && d[1] == 'P'.code.toByte() && d[2] == 'N'.code.toByte() && d[3] == 'G'.code.toByte()))

    // ---- 文件头（§3）：两份互为备份，各占一页 -------------------------------

    private class Slot(val raw: ByteArray) {
        // 兜底构造（空数组）也不会越界：字段读取统一走带长度检查的包装。
        private fun g16(o: Int): Int = if (raw.size >= o + 2) u16(raw, o) else 0
        private fun g32(o: Int): Long = if (raw.size >= o + 4) u32(raw, o) else 0L
        private fun g64(o: Int): Long = if (raw.size >= o + 8) u64(raw, o) else 0L

        val magicOk = raw.size == 256 && String(raw, 0, 4, Charsets.ISO_8859_1) == "NXAR"
        val crcOk = magicOk && crc32c(raw, 252) == g32(252)
        val versionOk = magicOk && g16(4) == 0 && (g16(6) == 2 || g16(6) == 3)
        val shapeOk = magicOk && g32(8) == 256L
        val unsupported = magicOk && crcOk && !versionOk

        val generation = g64(216)
        val archive = g64(16)
        val catOff = g64(24)
        val catSize = g64(32)
        val mediaOff = g64(40)
        val mediaSize = g64(48)

        /** 除校验和与字段约束外，保留区（228..252）必须为零。 */
        val reservedOk = magicOk && (228 until 252).all { raw[it] == 0.toByte() }

        fun validAgainst(size: Long): Boolean {
            if (!magicOk || !crcOk || !versionOk || !shapeOk || !reservedOk) return false
            if (archive > size) return false
            fun inside(at: Long, len: Long) = at <= archive && len <= archive - at
            if (catOff % 16 != 0L || catSize < 128 || catSize > MAX_CATALOG || !inside(catOff, catSize)) return false
            if ((mediaOff == 0L) != (mediaSize == 0L)) return false
            if (mediaSize != 0L && (mediaOff % 16 != 0L || mediaSize < 32 || !inside(mediaOff, mediaSize))) return false
            return true
        }
    }

    private fun slot(s: Src, off: Long): Slot? {
        if (!s.has(off, 256)) return null
        return Slot(s.bytes(off, 256))
    }

    // ---- Media 区（§5）：32 字节头 + 64 字节记录 + 载荷 ---------------------

    private class Media(val off: Long, val size: Long, val count: Int) {
        fun valid(sizeLimit: Long): Boolean = count in 1..65535 && 32 + count * 64L <= size && size <= sizeLimit
    }

    private class Record(val off: Long, val size: Long, val sha: ByteArray)

    private fun openMedia(s: Src, h: Slot): Media? {
        if (h.mediaSize == 0L) return null
        if (!s.has(h.mediaOff, 32)) return null
        val head = s.bytes(h.mediaOff, 32)
        if (String(head, 0, 4, Charsets.ISO_8859_1) != "NXMD") return null
        if (u16(head, 4) != 1 || u16(head, 6) != 32 || u64(head, 8) != h.mediaSize) return null
        val count = u32(head, 16).toInt()
        if (u16(head, 20) != 64 || u32(head, 24) != 32L) return null
        val m = Media(h.mediaOff, h.mediaSize, count)
        return if (m.valid(h.archive)) m else null
    }

    /** 第 [index] 条记录，类型为 [typeA] 或 [typeB] 之一（0 表示不限），按明文存放。 */
    private fun mediaRecord(s: Src, m: Media, index: Long, typeA: Int, typeB: Int): Record? {
        if (index < 0 || index >= m.count) return null
        val at = m.off + 32 + index * 64
        if (!s.has(at, 64)) return null
        val r = s.bytes(at, 64)
        val type = u16(r, 0)
        if (type != typeA && type != typeB) return null
        if (r[2] != 0.toByte()) return null
        val stored = u64(r, 4)
        val dup = u64(r, 12)
        if (stored < 1 || stored > MAX_MEDIA_BLOB || dup != stored) return null
        val payload = u64(r, 20)
        if (payload < 32 + m.count * 64L || payload > m.size || stored > m.size - payload) return null
        return Record(m.off + payload, stored, r.copyOfRange(28, 60))
    }

    private fun loadBlob(s: Src, rec: Record?): ByteArray? {
        if (rec == null) return null
        val data = try {
            s.bytesCapped(rec.off, rec.size, MAX_ICON)
        } catch (e: Bad) {
            return null
        }
        if (rec.sha.size == 32 && !sha256(data).contentEquals(rec.sha)) return null
        return if (looksLikeImage(data)) data else null
    }

    // ---- 入口 --------------------------------------------------------------

    fun read(f: File): Info? {
        lastError = null
        return try {
            RandomAccessFile(f, "r").use { raf ->
                parse(Src(raf, raf.length()))
            }
        } catch (e: Bad) {
            lastError = e.code
            null
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message}"
            null
        }
    }

    private fun parse(s: Src): Info? {
        if (s.size < 4096 + 256) {
            lastError = "short"
            return null
        }
        val a = slot(s, 0) ?: Slot(ByteArray(0))
        val b = slot(s, 4096) ?: Slot(ByteArray(0))
        if (!a.magicOk && !b.magicOk) {
            lastError = "no magic"
            return null
        }
        val va = a.validAgainst(s.size)
        val vb = b.validAgainst(s.size)
        if (!va && !vb) {
            lastError = if (a.unsupported || b.unsupported) "unsupported version" else "header invalid"
            return null
        }
        // 先试代数更高的那份；它的 Catalog 校验不过就退回旧的那份。
        var h: Slot? = null
        var cat: ByteArray? = null
        val order = buildList {
            if (va && vb && a.generation == b.generation) {
                // 同代数的两份必须逐字节相同，否则按坏文件处理。
                if (a.raw.contentEquals(b.raw)) add(a) else lastError = "header copies differ"
            } else {
                val (first, second) = when {
                    va && vb -> if (a.generation > b.generation) a to b else b to a
                    va -> a to b
                    else -> b to a
                }
                add(first)
                add(second)
            }
        }
        for (candidate in order) {
            if (!candidate.validAgainst(s.size)) continue
            val bytes = try {
                s.bytesCapped(candidate.catOff, candidate.catSize, MAX_CATALOG)
            } catch (e: Bad) {
                continue
            }
            if (sha256(bytes).contentEquals(candidate.raw.copyOfRange(120, 152))) {
                h = candidate
                cat = bytes
                break
            }
        }
        if (h == null || cat == null) {
            if (lastError == null) lastError = "catalog hash mismatch"
            return null
        }
        return readCatalog(s, h, cat)
    }

    private fun readCatalog(s: Src, h: Slot, cat: ByteArray): Info? {
        if (cat.size < 128 || String(cat, 0, 4, Charsets.ISO_8859_1) != "NXCT") {
            lastError = "bad catalog"
            return null
        }
        if (u16(cat, 4) != 1 || u16(cat, 6) != 128 || u64(cat, 8) != cat.size.toLong()) {
            lastError = "bad catalog header"
            return null
        }
        val apps = u32(cat, 20).toInt()
        val progs = u32(cat, 24).toInt()
        val snaps = u32(cat, 28).toInt()
        val locs = u32(cat, 32).toInt()
        if (apps !in 1..4096 || snaps !in 1..65536 || locs !in 0..16384 || progs !in 0..16384) {
            lastError = "catalog counts"
            return null
        }
        fun table(field: Int, rows: Int, rowSize: Int): Pair<Int, Int> {
            if (rows == 0) return 0 to 0
            val atL = u64(cat, field)
            if (atL < 128 || atL > cat.size.toLong()) fail("catalog table")
            val at = atL.toInt()
            if (rows.toLong() * rowSize > cat.size - at) fail("catalog table")
            return at to rows
        }
        val (appT, appN) = table(48, apps, 80)
        val (progT, progN) = table(56, progs, 64)
        val (snapT, snapN) = table(64, snaps, 120)
        val (locT, locN) = table(72, locs, 24)
        val poolOffL = u64(cat, 96)
        val poolSizeL = u64(cat, 104)
        if (poolOffL < 0 || poolSizeL < 0 || poolOffL > cat.size.toLong() ||
            poolSizeL > cat.size.toLong() - poolOffL
        ) {
            lastError = "catalog pool"
            return null
        }
        val poolOff = poolOffL.toInt()
        val poolSize = poolSizeL.toInt()
        fun str(refOff: Int, max: Int): String? {
            val off = u32(cat, refOff)
            val len = u32(cat, refOff + 4)
            // 规格的缺省字符串是 0xffffffff / 0。
            if (off == 0xFFFFFFFFL || len == 0L) return null
            if (len > max.toLong() || off > poolSize || len > poolSize - off) fail("catalog string")
            return text(cat, poolOff + off.toInt(), len.toInt())
        }

        // 展示的应用：第一个带本体的，否则第一个。
        var appRow = appT
        for (i in 0 until appN) {
            if (cat[appT + i * 80 + 9].toInt() and 1 != 0) {
                appRow = appT + i * 80
                break
            }
        }
        val appId = u64(cat, appRow)
        if (appId == 0L) {
            lastError = "no app id"
            return null
        }
        val platform = u8(cat, appRow + 8).let { if (it == 1 || it == 2) it else 0 }
        val appFlags = u8(cat, appRow + 9)
        val name = str(appRow + 28, MAX_TEXT)
        val publisher = str(appRow + 36, MAX_TEXT)
        // 规范：应用行 48/52 给出本应用的本地化条目范围；越界时退回整张 localised 表。
        val locRangeStartL = u32(cat, appRow + 48)
        val locRangeCountL = u32(cat, appRow + 52)
        val useAppLoc = locRangeStartL <= locN.toLong() &&
            locRangeCountL <= locN.toLong() - locRangeStartL && locRangeCountL > 0L
        val locStart = if (useAppLoc) locRangeStartL.toInt() else 0
        val locCount = if (useAppLoc) locRangeCountL.toInt() else locN

        // 快照：每个都是游戏的一个完整版本，或一个 DLC。
        val firstSnapL = u32(cat, appRow + 20)
        val snapCountL = u32(cat, appRow + 24)
        if (firstSnapL > snapN.toLong() || snapCountL > snapN.toLong() - firstSnapL) {
            lastError = "snapshot range"
            return null
        }
        val firstSnap = firstSnapL.toInt()
        val snapCount = snapCountL.toInt()
        // 0xffffffff 表示"未指名"；保持 Long 不做 toInt，避免哨兵值被折成 -1。
        val shown = u32(cat, appRow + 68)
        var game = appFlags and 1 != 0
        val parts = ArrayList<Part>(snapCount.coerceAtMost(256))
        var newestDisplay: String? = null
        var newestDisplayVersion = -1L
        var newestVersion = 0L
        for (i in firstSnap until firstSnap + snapCount) {
            val sn = snapT + i * 120
            val type = u8(cat, sn + 4)
            if (type > 4) continue
            val kind = when (type) {
                0 -> BASE
                2 -> ADDON
                else -> UPDATE
            }
            val version = u32(cat, sn + 8)
            val display = str(sn + 24, 256)
            val contentId = if (kind == ADDON && u8(cat, sn + 5) and 2 != 0) u64(cat, sn + 32) else null
            // 规范 snapshot_type == 3 才是可独立启动的更新（standalone update）。
            val standalone = kind == UPDATE && type == 3
            if (kind == BASE) game = true
            if (kind != ADDON) {
                if (version > newestVersion) newestVersion = version
                if (display != null && (newestDisplay == null || version >= newestDisplayVersion)) {
                    newestDisplay = display
                    newestDisplayVersion = version
                }
            }
            parts.add(Part(kind, contentId, version, display, standalone))
        }
        val hasStandaloneUpdate = parts.any { it.kind == UPDATE && it.standalone }
        // 展示版本：文件自己指名的快照优先，其次是最新的带版本快照；NACP 兜底还可能补上。
        var versionText = (if (shown != 0xFFFFFFFFL && shown >= firstSnapL && shown < firstSnapL + snapCountL) {
            str(snapT + shown.toInt() * 120 + 24, 256)
        } else {
            null
        }) ?: newestDisplay
        val version = newestVersion

        // 图标：应用行指名的默认记录优先；没有再用第一个语言条目的图标。
        val media = openMedia(s, h)
        var icon: ByteArray? = null
        if (media != null) {
            icon = loadBlob(s, mediaRecord(s, media, u32(cat, appRow + 44), 1, 2))
            if (icon == null) {
                for (i in locStart until locStart + locCount) {
                    icon = loadBlob(s, mediaRecord(s, media, u32(cat, locT + i * 24 + 16), 1, 2))
                    if (icon != null) break
                }
            }
        }
        // 名称兜底：应用行没给就用第一个语言条目的标题。
        var finalName = name
        if (finalName == null) {
            for (i in locStart until locStart + locCount) {
                val title = str(locT + i * 24 + 8, MAX_TEXT)
                if (title != null) {
                    finalName = title
                    break
                }
            }
        }
        // NACP 兜底：Catalog 没给版本时读控制块里的（0x3060 处，0x10 字节）。
        if (media != null && versionText == null) {
            val nacpRec = mediaRecord(s, media, u32(cat, appRow + 56).toLong(), 4, 4)
            if (nacpRec != null) {
                try {
                    val nacp = s.bytesCapped(nacpRec.off, minOf(nacpRec.size, MAX_NACP.toLong()), MAX_NACP.toLong())
                    if (nacp.size >= 0x3070) versionText = text(nacp, 0x3060, 0x10)
                } catch (e: Bad) {
                }
            }
        }
        if (versionText == null && version > 0) versionText = dotted(version)

        return Info(
            titleId = String.format(Locale.ROOT, "%016X", appId),
            game = game || hasStandaloneUpdate,
            version = version,
            versionText = versionText,
            name = finalName,
            publisher = publisher,
            icon = icon,
            platform = platform,
            parts = parts,
        )
    }

    private fun u8(b: ByteArray, o: Int): Int = b[o].toInt() and 0xFF
}
