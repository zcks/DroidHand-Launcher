package app.droidhand.launcher.data

import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * 合成最小合法容器夹具：NUP / NX / NSP（含明文 NCA、NACP、CNMT、PFS0/HFS0、RomFS 之外的常用路径），
 * 供解析器单元测试离线验证成功路径与边界。不包含任何真实游戏数据或密钥。
 */
internal object ContainerFixtures {

    // ---- 基础字节工具 -------------------------------------------------------

    fun put16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    fun put32(b: ByteArray, o: Int, v: Long) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
        b[o + 2] = ((v ushr 16) and 0xFF).toByte()
        b[o + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    fun put64(b: ByteArray, o: Int, v: Long) {
        put32(b, o, v)
        put32(b, o + 4, v ushr 32)
    }

    fun writeAscii(b: ByteArray, o: Int, s: String) {
        val bytes = s.toByteArray(Charsets.ISO_8859_1)
        System.arraycopy(bytes, 0, b, o, bytes.size)
    }

    fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in parts) out.write(p)
        return out.toByteArray()
    }

    fun u16(v: Int): ByteArray = ByteArray(2).also { put16(it, 0, v) }
    fun u32(v: Long): ByteArray = ByteArray(4).also { put32(it, 0, v) }
    fun u64(v: Long): ByteArray = ByteArray(8).also { put64(it, 0, v) }

    fun align16(n: Int): Int = (n + 0xF) and -0x10

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private val CRC32C_TABLE = IntArray(256) { i ->
        var c = i
        repeat(8) { c = if ((c and 1) != 0) (c ushr 1) xor 0x82F63B78.toInt() else c ushr 1 }
        c
    }

    fun crc32c(data: ByteArray, len: Int = data.size): Long {
        var c = -1
        val n = minOf(len, data.size)
        for (i in 0 until n) {
            c = CRC32C_TABLE[(c xor data[i].toInt()) and 0xFF] xor (c ushr 8)
        }
        return c.inv().toLong() and 0xFFFFFFFFL
    }

    val PNG: ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    )

    val JPEG: ByteArray = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
    )

    // ---- 通用 PFS0 / HFS0 ---------------------------------------------------

    fun pfs0(entries: List<Pair<String, ByteArray>>): ByteArray = fsTable("PFS0", 0x18, entries)

    fun hfs0(entries: List<Pair<String, ByteArray>>): ByteArray = fsTable("HFS0", 0x40, entries)

    private fun fsTable(magic: String, entrySize: Int, entries: List<Pair<String, ByteArray>>): ByteArray {
        val strings = ByteArrayOutputStream()
        val nameOffs = IntArray(entries.size)
        for ((i, e) in entries.withIndex()) {
            nameOffs[i] = strings.size()
            strings.write(e.first.toByteArray(Charsets.UTF_8))
            strings.write(0)
        }
        val strSize = strings.size()
        val tableLen = 0x10 + entrySize * entries.size + strSize
        val dataSize = entries.sumOf { it.second.size }
        val out = ByteArray(tableLen + dataSize)
        writeAscii(out, 0, magic)
        put32(out, 4, entries.size.toLong())
        put32(out, 8, strSize.toLong())
        put32(out, 12, 0)
        var relOff = 0L
        for ((i, e) in entries.withIndex()) {
            val o = 0x10 + entrySize * i
            put64(out, o, relOff)
            put64(out, o + 8, e.second.size.toLong())
            put32(out, o + 16, nameOffs[i].toLong())
            put32(out, o + 20, 0)
            relOff += e.second.size
        }
        val strBytes = strings.toByteArray()
        System.arraycopy(strBytes, 0, out, 0x10 + entrySize * entries.size, strBytes.size)
        var pos = tableLen
        for ((_, data) in entries) {
            System.arraycopy(data, 0, out, pos, data.size)
            pos += data.size
        }
        return out
    }

    // ---- NUP ---------------------------------------------------------------

    data class NupPkgSpec(
        val kind: Int,
        val titleId: Long,
        val version: Long = 0L,
        val meta: ByteArray,
    )

    fun nupRecord(type: Int, data: ByteArray): ByteArray = concat(u16(type), u16(0), u32(data.size.toLong()), data)

    fun nupMeta(vararg records: Pair<Int, ByteArray>): ByteArray =
        concat(*records.map { nupRecord(it.first, it.second) }.toTypedArray())

    fun nup(packages: List<NupPkgSpec>): ByteArray {
        require(packages.isNotEmpty())
        val count = packages.size
        val tocOff = 0x80
        val tocSize = 0x30 + 0x40 * count
        var cursor = align16(tocOff + tocSize)
        val metaOffs = IntArray(count)
        for (i in packages.indices) {
            metaOffs[i] = cursor
            cursor += align16(packages[i].meta.size)
        }
        val out = ByteArray(cursor)
        writeAscii(out, 0, "NUP")
        put64(out, 8, tocOff.toLong())
        put64(out, 0x10, tocSize.toLong())
        put32(out, 0x48, count.toLong())
        for ((i, p) in packages.withIndex()) {
            val o = tocOff + 0x30 + 0x40 * i
            put64(out, o, p.titleId)
            put32(out, o + 0x14, p.version)
            out[o + 0x18] = p.kind.toByte()
            put64(out, o + 0x20, metaOffs[i].toLong())
            put32(out, o + 0x28, p.meta.size.toLong())
            System.arraycopy(p.meta, 0, out, metaOffs[i], p.meta.size)
        }
        return out
    }

    /** NACP 16 语言表（每槽 0x300：标题 0x200 + 发行商 0x100），所有槽写同一内容保证与系统语言无关。 */
    fun nacp16(title: String, publisher: String, displayVersion: String? = null): ByteArray {
        val out = ByteArray(0x3070)
        val titleBytes = title.toByteArray(Charsets.UTF_8)
        val pubBytes = publisher.toByteArray(Charsets.UTF_8)
        require(titleBytes.size < 0x200 && pubBytes.size < 0x100)
        for (slot in 0 until 16) {
            val base = slot * 0x300
            System.arraycopy(titleBytes, 0, out, base, titleBytes.size)
            System.arraycopy(pubBytes, 0, out, base + 0x200, pubBytes.size)
        }
        if (displayVersion != null) {
            val v = displayVersion.toByteArray(Charsets.UTF_8)
            require(v.size < 0x10)
            System.arraycopy(v, 0, out, 0x3060, v.size)
        }
        return out
    }

    // ---- NSP / XCI（明文 NCA）-----------------------------------------------

    fun nsp(entries: List<Pair<String, ByteArray>>): ByteArray = pfs0(entries)

    /**
     * 最小 RomFS：根目录平铺 [entries]，0x50 头 + 目录元数据 + 文件元数据 + 数据区。
     * 对应 Nsp.romfsFiles 的明文解析路径。
     */
    fun romfs(entries: List<Pair<String, ByteArray>>): ByteArray {
        require(entries.isNotEmpty())
        val dirMetaOff = 0x50
        val dirMetaSize = 0x18
        val fileMetaOff = align16(dirMetaOff + dirMetaSize)
        val metas = entries.map { (name, data) ->
            val nameBytes = name.toByteArray(Charsets.UTF_8)
            nameBytes to data
        }
        val fileMetaSize = metas.sumOf { 0x20 + it.first.size }
        val dataOff = align16(fileMetaOff + fileMetaSize)
        val dataTotal = entries.sumOf { it.second.size }
        val out = ByteArray(dataOff + dataTotal)
        put64(out, 0, 0x50)
        put64(out, 0x18, dirMetaOff.toLong())
        put64(out, 0x20, dirMetaSize.toLong())
        put64(out, 0x38, fileMetaOff.toLong())
        put64(out, 0x40, fileMetaSize.toLong())
        put64(out, 0x48, dataOff.toLong())
        // 根目录头：无子目录（0xFFFFFFFF），第一个文件位于 fmeta 偏移 0。
        put32(out, dirMetaOff + 8, 0xFFFFFFFFL)
        put32(out, dirMetaOff + 12, 0L)
        var fpos = 0
        var dataRel = 0L
        for ((i, meta) in metas.withIndex()) {
            val (nameBytes, data) = meta
            val entryLen = 0x20 + nameBytes.size
            val at = fileMetaOff + fpos
            val next = if (i + 1 < metas.size) (fpos + entryLen).toLong() else 0xFFFFFFFFL
            put32(out, at + 4, next)
            put64(out, at + 8, dataRel)
            put64(out, at + 16, data.size.toLong())
            put32(out, at + 28, nameBytes.size.toLong())
            System.arraycopy(nameBytes, 0, out, at + 32, nameBytes.size)
            System.arraycopy(data, 0, out, dataOff + dataRel.toInt(), data.size)
            fpos += entryLen
            dataRel += data.size
        }
        return out
    }

    /**
     * 最小 RomFS 目录链：root → 子目录 … 共 [depth] 层子目录，文件挂在最深目录；
     * [cycle] 为 true 时最深目录的 child 指回 root（验证 visited 防环）。
     */
    fun romfsNested(depth: Int, cycle: Boolean, entries: List<Pair<String, ByteArray>>): ByteArray {
        require(entries.isNotEmpty())
        val dirCount = depth + 1
        val dirMetaOff = 0x50
        val dirMetaSize = 0x18 * dirCount
        val fileMetaOff = align16(dirMetaOff + dirMetaSize)
        val metas = entries.map { (name, data) -> name.toByteArray(Charsets.UTF_8) to data }
        val fileMetaSize = metas.sumOf { 0x20 + it.first.size }
        val dataOff = align16(fileMetaOff + fileMetaSize)
        val dataTotal = entries.sumOf { it.second.size }
        val out = ByteArray(dataOff + dataTotal)
        put64(out, 0, 0x50)
        put64(out, 0x18, dirMetaOff.toLong())
        put64(out, 0x20, dirMetaSize.toLong())
        put64(out, 0x38, fileMetaOff.toLong())
        put64(out, 0x40, fileMetaSize.toLong())
        put64(out, 0x48, dataOff.toLong())
        for (i in 0 until dirCount) {
            val at = dirMetaOff + i * 0x18
            val child = when {
                i < depth -> ((i + 1) * 0x18).toLong()
                cycle -> 0L
                else -> 0xFFFFFFFFL
            }
            put32(out, at + 8, child)
            put32(out, at + 12, if (i == depth) 0L else 0xFFFFFFFFL)
        }
        var fpos = 0
        var dataRel = 0L
        for ((i, meta) in metas.withIndex()) {
            val (nameBytes, data) = meta
            val entryLen = 0x20 + nameBytes.size
            val at = fileMetaOff + fpos
            val next = if (i + 1 < metas.size) (fpos + entryLen).toLong() else 0xFFFFFFFFL
            put32(out, at + 4, next)
            put64(out, at + 8, dataRel)
            put64(out, at + 16, data.size.toLong())
            put32(out, at + 28, nameBytes.size.toLong())
            System.arraycopy(nameBytes, 0, out, at + 32, nameBytes.size)
            System.arraycopy(data, 0, out, dataOff + dataRel.toInt(), data.size)
            fpos += entryLen
            dataRel += data.size
        }
        return out
    }

    /** 直接用给定 section 字节拼一个明文 NCA（用于自定义文件系统布局）。 */
    fun ncaWithSection(
        contentType: Int,
        programId: Long,
        section: ByteArray,
        magic: String = "NCA3",
    ): ByteArray {
        val header = ByteArray(0xC00)
        writeAscii(header, 0x200, magic)
        header[0x205] = contentType.toByte()
        put64(header, 0x210, programId)
        val startBlk = 6 // 0xC00
        val endBlk = startBlk + (section.size + 0x1FF) / 0x200
        put32(header, 0x240, startBlk.toLong())
        put32(header, 0x244, endBlk.toLong())
        return header + section
    }

    /**
     * 明文 NCA：0xC00 头 + 单个 section（默认 section 起点直接是 PFS0；
     * layered=true 时走 HierarchicalSha256Data 的 layer 偏移路径；
     * romfs=true 改用 RomFS，ivfc=true 时再包一层 IVFC hashData 偏移）。
     */
    fun nca(
        contentType: Int,
        programId: Long,
        files: List<Pair<String, ByteArray>>,
        layered: Boolean = false,
        romfs: Boolean = false,
        ivfc: Boolean = false,
        magic: String = "NCA3",
    ): ByteArray {
        val fs = if (romfs) romfs(files) else pfs0(files)
        val section: ByteArray
        val header = ByteArray(0xC00)
        writeAscii(header, 0x200, magic)
        header[0x205] = contentType.toByte()
        put64(header, 0x210, programId)
        if (layered) {
            val off = 0x200
            section = ByteArray(off + fs.size)
            System.arraycopy(fs, 0, section, off, fs.size)
            // hashData 位于 section 文件头 0x400 + 0x08；layers 在 hashData[0x24]。
            put32(header, 0x408 + 0x24, 1)
            put64(header, 0x408 + 0x28, off.toLong())
            put64(header, 0x408 + 0x30, fs.size.toLong())
        } else if (ivfc) {
            val off = 0x200
            section = ByteArray(off + fs.size)
            System.arraycopy(fs, 0, section, off, fs.size)
            // IVFC 头：magic 在 hashData[0]，maxLayers 在 [0x0C]，data level 偏移/大小在 [0x10]。
            writeAscii(header, 0x408, "IVFC")
            put32(header, 0x408 + 0x0C, 2)
            put64(header, 0x408 + 0x10, off.toLong())
            put64(header, 0x408 + 0x18, fs.size.toLong())
        } else {
            section = fs
        }
        val startBlk = 6 // 0xC00
        val endBlk = startBlk + (section.size + 0x1FF) / 0x200
        put32(header, 0x240, startBlk.toLong())
        put32(header, 0x244, endBlk.toLong())
        return header + section
    }

    fun cnmt(
        id: Long,
        version: Long,
        metaType: Int,
        related: Long? = null,
    ): ByteArray {
        val hasRelated = related != null && (metaType == 0x81 || metaType == 0x82 || metaType == 0x83)
        val out = ByteArray(if (hasRelated) 0x28 else 0x20)
        put64(out, 0, id)
        put32(out, 8, version)
        out[12] = metaType.toByte()
        put16(out, 14, if (hasRelated) 8 else 0)
        if (hasRelated) put64(out, 0x20, related!!)
        return out
    }

    fun ncaMeta(
        cnmt: ByteArray,
        name: String = "meta.cnmt",
        layered: Boolean = false,
        magic: String = "NCA3",
    ): ByteArray = nca(1, 0L, listOf(name to cnmt), layered, magic = magic)

    fun ncaControl(
        programId: Long,
        nacp: ByteArray,
        icon: ByteArray = PNG,
        iconName: String = "icon_AmericanEnglish.dat",
        layered: Boolean = false,
    ): ByteArray = nca(
        2, programId,
        listOf("control.nacp" to nacp, iconName to icon),
        layered,
    )

    fun xci(ncaFiles: List<Pair<String, ByteArray>>): ByteArray {
        val secure = hfs0(ncaFiles)
        val root = hfs0(listOf("secure" to secure))
        val hfs0Off = 0x1000
        val out = ByteArray(hfs0Off + root.size)
        writeAscii(out, 0x100, "HEAD")
        put64(out, 0x130, hfs0Off.toLong())
        put64(out, 0x138, root.size.toLong())
        System.arraycopy(root, 0, out, hfs0Off, root.size)
        return out
    }

    // ---- NX ----------------------------------------------------------------

    data class NxMediaSpec(val type: Int, val payload: ByteArray)

    data class NxSnapSpec(
        /** 0 本体 / 2 DLC / 其他=更新（3 为可独立启动更新）。 */
        val type: Int,
        val version: Long = 0L,
        val display: String? = null,
        val contentId: Long? = null,
        val addonContentIdFlag: Boolean = false,
    )

    data class NxLocSpec(val title: String? = null, val iconRecord: Int? = null)

    data class NxAppSpec(
        val appId: Long,
        val platform: Int = 1,
        val baseFlag: Boolean = true,
        val name: String? = null,
        val publisher: String? = null,
        val snaps: List<NxSnapSpec>,
        /** 绝对快照下标（单应用时等于相对下标）。 */
        val shownIndex: Int? = null,
        val appIconRecord: Int? = null,
        val nacpRecord: Int? = null,
        val localized: List<NxLocSpec> = emptyList(),
    )

    private class StringPool {
        private val out = ByteArrayOutputStream()
        fun add(s: String?): Pair<Int, Int>? {
            if (s == null) return null
            val b = s.toByteArray(Charsets.UTF_8)
            val off = out.size()
            out.write(b)
            return off to b.size
        }
        fun size(): Int = out.size()
        fun bytes(): ByteArray = out.toByteArray()
    }

    private fun writeRef(buf: ByteArray, at: Int, pool: StringPool, s: String?) {
        val r = pool.add(s)
        if (r == null) {
            put32(buf, at, 0xFFFFFFFFL)
            put32(buf, at + 4, 0L)
        } else {
            put32(buf, at, r.first.toLong())
            put32(buf, at + 4, r.second.toLong())
        }
    }

    private fun nxCatalog(apps: List<NxAppSpec>): ByteArray {
        require(apps.isNotEmpty())
        val snapsTotal = apps.sumOf { it.snaps.size }
        val locsTotal = apps.sumOf { it.localized.size }
        val appT = 128
        val snapT = appT + 80 * apps.size
        val locT = snapT + 120 * snapsTotal
        val poolOff = locT + 24 * locsTotal
        val tables = ByteArray(poolOff)
        val pool = StringPool()

        writeAscii(tables, 0, "NXCT")
        put16(tables, 4, 1)
        put16(tables, 6, 128)
        put32(tables, 20, apps.size.toLong())
        put32(tables, 24, 0)
        put32(tables, 28, snapsTotal.toLong())
        put32(tables, 32, locsTotal.toLong())
        put64(tables, 48, appT.toLong())
        put64(tables, 64, snapT.toLong())
        put64(tables, 72, locT.toLong())

        var snapCursor = 0
        var locCursor = 0
        for ((ai, app) in apps.withIndex()) {
            val row = appT + ai * 80
            val firstSnap = snapCursor
            val locStart = locCursor
            put64(tables, row, app.appId)
            tables[row + 8] = app.platform.toByte()
            tables[row + 9] = if (app.baseFlag) 1 else 0
            put32(tables, row + 20, firstSnap.toLong())
            put32(tables, row + 24, app.snaps.size.toLong())
            writeRef(tables, row + 28, pool, app.name)
            writeRef(tables, row + 36, pool, app.publisher)
            put32(tables, row + 44, (app.appIconRecord ?: 0xFFFFFFFF).toLong())
            put32(tables, row + 48, locStart.toLong())
            put32(tables, row + 52, app.localized.size.toLong())
            put32(tables, row + 56, (app.nacpRecord ?: 0xFFFFFFFF).toLong())
            put32(tables, row + 68, (app.shownIndex ?: 0xFFFFFFFF).toLong())

            for (snap in app.snaps) {
                val sr = snapT + snapCursor * 120
                tables[sr + 4] = snap.type.toByte()
                tables[sr + 5] = if (snap.addonContentIdFlag) 2 else 0
                put32(tables, sr + 8, snap.version)
                writeRef(tables, sr + 24, pool, snap.display)
                if (snap.contentId != null) put64(tables, sr + 32, snap.contentId)
                snapCursor++
            }
            for (loc in app.localized) {
                val lr = locT + locCursor * 24
                writeRef(tables, lr + 8, pool, loc.title)
                put32(tables, lr + 16, (loc.iconRecord ?: 0xFFFFFFFF).toLong())
                locCursor++
            }
        }
        val poolBytes = pool.bytes()
        put64(tables, 96, poolOff.toLong())
        put64(tables, 104, poolBytes.size.toLong())
        val cat = tables + poolBytes
        put64(cat, 8, cat.size.toLong())
        return cat
    }

    private fun nxMedia(media: List<NxMediaSpec>): ByteArray {
        val count = media.size
        val headerLen = 32 + count * 64
        val total = headerLen + media.sumOf { it.payload.size }
        val out = ByteArray(total)
        writeAscii(out, 0, "NXMD")
        put16(out, 4, 1)
        put16(out, 6, 32)
        put64(out, 8, total.toLong())
        put32(out, 16, count.toLong())
        put16(out, 20, 64)
        put32(out, 24, 32)
        var payloadOff = headerLen
        for ((i, m) in media.withIndex()) {
            val rec = 32 + i * 64
            put16(out, rec, m.type)
            out[rec + 2] = 0
            val size = m.payload.size.toLong()
            put64(out, rec + 4, size)
            put64(out, rec + 12, size)
            put64(out, rec + 20, payloadOff.toLong())
            val digest = sha256(m.payload)
            System.arraycopy(digest, 0, out, rec + 28, 32)
            System.arraycopy(m.payload, 0, out, payloadOff, m.payload.size)
            payloadOff += m.payload.size
        }
        return out
    }

    fun nx(apps: List<NxAppSpec>, media: List<NxMediaSpec> = emptyList()): ByteArray {
        val catalog = nxCatalog(apps)
        val mediaBytes = if (media.isEmpty()) null else nxMedia(media)
        val catOff = 8192L
        val mediaOff = if (mediaBytes != null) align16((catOff + catalog.size).toInt()).toLong() else 0L
        val archive = if (mediaBytes != null) mediaOff + mediaBytes.size else catOff + catalog.size
        val header = ByteArray(256)
        writeAscii(header, 0, "NXAR")
        put16(header, 4, 0)
        put16(header, 6, 2)
        put32(header, 8, 256)
        put64(header, 16, archive)
        put64(header, 24, catOff)
        put64(header, 32, catalog.size.toLong())
        put64(header, 40, mediaOff)
        put64(header, 48, (mediaBytes?.size ?: 0).toLong())
        put64(header, 216, 1)
        val digest = sha256(catalog)
        System.arraycopy(digest, 0, header, 120, 32)
        put32(header, 252, crc32c(header, 252))
        val out = ByteArray(archive.toInt())
        System.arraycopy(header, 0, out, 0, 256)
        System.arraycopy(header, 0, out, 4096, 256)
        System.arraycopy(catalog, 0, out, catOff.toInt(), catalog.size)
        if (mediaBytes != null) System.arraycopy(mediaBytes, 0, out, mediaOff.toInt(), mediaBytes.size)
        return out
    }

    /** 重新计算指定页头（0 或 4096）的 CRC32C（改过头部字段的测试用）。 */
    fun refreshHeaderCrc(bytes: ByteArray, headerOff: Int) {
        val slice = bytes.copyOfRange(headerOff, headerOff + 256)
        put32(bytes, headerOff + 252, crc32c(slice, 252))
    }
}