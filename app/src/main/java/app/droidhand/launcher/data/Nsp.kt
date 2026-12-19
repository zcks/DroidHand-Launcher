package app.droidhand.launcher.data

import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/**
 * 明文 NSP / XCI 元数据读取器（免密钥、免固件）。
 *
 * Peanuts / Banana 只接受「明文」转储——也就是用户用工具事先解密过的包：容器里的 NCA 头
 * 仍是明文 `NCA3`（零售加密包的 NCA 头是密文，看不到这个魔数，本读取器直接放弃、返回 null，
 * 调用方照旧走文件名/标题 ID + 在线封面的兜底）。
 *
 * 读取路径（全部只读很小的片段，不碰游戏本体）：
 * 1. `.nsp` = PFS0 文件表（明文）→ 列出 `.nca` 成员；
 * 2. `.xci` = HEAD 头 → 根 HFS0 → secure 分区 HFS0 → 列出 `.nca` 成员；
 * 3. 每个 NCA 只读前 0xC00 字节（头 + 4 个 section 头）：`0x200` 处校验 `NCA3/NCA2/NCA0`，
 *    `0x205` 是内容类型（1 = Meta，2 = Control）；
 * 4. Control NCA 的 section（PFS0 或 RomFS）里取 `control.nacp`（16 语言标题/发行商/版本）
 *    和 `icon_*.dat`（256×256 JPEG/PNG）；
 * 5. Meta NCA 的 PFS0 里取 `.cnmt`：标题 ID、版本、类型（本体 / 更新 / DLC）→ 包清单。
 *
 * 只读明文；不尝试解密任何东西。
 */
object Nsp {

    /** 容器里的一个包（本体 / 更新 / DLC），和 [Nup.Part] 的 kind 常量一致。 */
    class Part(
        val kind: Int,
        val titleId: String?,
        val versionText: String?,
        val size: Long,
    )

    class Info(
        override val titleId: String,
        override val game: Boolean,
        override val versionText: String?,
        override val name: String?,
        override val publisher: String?,
        override val icon: ByteArray?,
        val parts: List<Part> = emptyList(),
    ) : PackedDump {
        override val addonCount: Int get() = parts.count { it.kind == Nup.ADDON }
        override val iconExt: String
            get() = if (icon != null && icon.size > 2 && icon[0] == 0xFF.toByte() && icon[1] == 0xD8.toByte()) "jpg" else "png"
    }

    /** 为什么上一次 [read] 一无所获（"retail" = 加密包，属正常跳过）。 */
    @Volatile
    var lastError: String? = null

    private const val MAX_ENTRIES = 4096
    private const val MAX_TABLE = 1 shl 20
    private const val MAX_NACP = 0x4000
    private const val MAX_ICON = 1 shl 20
    private const val MAX_CNMT = 0x10000

    private class Entry(val name: String, val offset: Long, val size: Long)

    private class Sec(
        val index: Int,
        val start: Long,
        val end: Long,
        val fsType: Int,
        val hashType: Int,
        val hashData: ByteArray,
    ) {
        val size: Long get() = end - start
    }

    private class Nca(
        val base: Long,
        val size: Long,
        val contentType: Int,
        val programId: Long,
        val sections: List<Sec>,
    )

    private class Meta(
        val id: Long,
        val version: Long,
        val metaType: Int,
        val related: Long?,
        val size: Long,
    )

    private class Control(
        val programId: Long,
        val nacp: ByteArray?,
        val icon: ByteArray?,
    )

    /** 读取 .nsp / .xci 的元数据；零售加密包或读不出返回 null。 */
    fun read(f: File): Info? {
        lastError = null
        return try {
            RandomAccessFile(f, "r").use { raf ->
                val src = Src(raf, raf.length())
                val ext = f.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val entries = when (ext) {
                    "xci" -> xciEntries(src)
                    "nsp" -> table(src, 0L, src.len, hfs0 = false)
                    else -> null
                }
                if (entries == null) {
                    lastError = "no container table"
                    return null
                }
                readContainer(src, entries)
            }
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            null
        }
    }

    private fun readContainer(src: Src, entries: List<Entry>): Info? {
        val ncaEntries = entries.filter { it.name.endsWith(".nca", ignoreCase = true) }.take(256)
        if (ncaEntries.isEmpty()) {
            lastError = "no nca"
            return null
        }
        val ncas = ArrayList<Nca>(ncaEntries.size)
        for (e in ncaEntries) {
            if (e.size < 0xC00 || !src.has(e.offset, 0xC00)) continue
            val h = src.bytes(e.offset, 0xC00) ?: continue
            val magic = String(h, 0x200, 4, Charsets.ISO_8859_1)
            if (magic != "NCA3" && magic != "NCA2" && magic != "NCA0") {
                // 零售加密包的 NCA 头是密文：没有明文魔数，直接放弃。
                lastError = "retail"
                return null
            }
            val sections = ArrayList<Sec>(4)
            for (i in 0 until 4) {
                val eo = 0x240 + i * 0x10
                val startBlk = u32(h, eo)
                val endBlk = u32(h, eo + 4)
                if (startBlk == 0L && endBlk == 0L) continue
                if (endBlk <= startBlk) continue
                val start = startBlk * 0x200L
                val end = minOf(endBlk * 0x200L, e.size)
                if (start >= end) continue
                val fo = 0x400 + i * 0x200
                val fh = h.copyOfRange(fo, fo + 0x200)
                sections.add(
                    Sec(
                        index = i,
                        start = start,
                        end = end,
                        fsType = fh[2].toInt() and 0xFF,
                        hashType = fh[3].toInt() and 0xFF,
                        hashData = fh.copyOfRange(0x08, 0x100),
                    )
                )
            }
            ncas.add(
                Nca(
                    base = e.offset,
                    size = e.size,
                    contentType = h[0x205].toInt() and 0xFF,
                    programId = u64(h, 0x210),
                    sections = sections,
                )
            )
        }
        if (ncas.isEmpty()) {
            lastError = "no plain nca"
            return null
        }

        val metas = ArrayList<Meta>()
        val controls = ArrayList<Control>()
        for (nca in ncas) {
            when (nca.contentType) {
                1 -> readMeta(src, nca)?.let { metas.add(it) }
                2 -> readControl(src, nca)?.let { controls.add(it) }
            }
        }
        val appMeta = metas.firstOrNull { it.metaType == 0x80 }
        val patchMeta = metas.firstOrNull { it.metaType == 0x81 }
        val primary = appMeta ?: patchMeta ?: metas.firstOrNull()
        val game = appMeta != null || patchMeta != null
        val baseId: Long = when {
            appMeta != null -> appMeta.id
            patchMeta != null -> patchMeta.related ?: (patchMeta.id and -0x1000L)
            primary != null -> primary.related ?: ((primary.id and -0x1000L) - 0x1000L)
            controls.isNotEmpty() -> controls.first().programId
            else -> 0L
        }
        if (baseId == 0L && controls.isEmpty()) {
            lastError = "no meta/control"
            return null
        }

        // 优先取与主包同 programId 的 Control NCA（更新包里的 Control NCA 带新版标题/版本）。
        val ctrl = controls.firstOrNull { primary != null && it.programId == primary.id }
            ?: controls.firstOrNull { it.programId == baseId }
            ?: controls.firstOrNull()
        val nacp = ctrl?.nacp
        val name = nacp?.let { Nup.nacpLocalized(it, isPublisher = false) }
        val publisher = nacp?.let { Nup.nacpLocalized(it, isPublisher = true) }
        val nacpVersion = nacp?.let { displayVersion(it) }
        val metaVersion = primary?.let { if (it.version == 0L) "1.0.0" else Nup.dotted(it.version) }
        val parts = metas.mapNotNull { m ->
            val kind = when (m.metaType) {
                0x80 -> Nup.BASE
                0x81 -> Nup.UPDATE
                0x82 -> Nup.ADDON
                else -> return@mapNotNull null
            }
            Part(
                kind = kind,
                titleId = String.format(Locale.ROOT, "%016X", m.id),
                versionText = if (m.version == 0L) "1.0.0" else Nup.dotted(m.version),
                size = m.size,
            )
        }
        return Info(
            titleId = String.format(Locale.ROOT, "%016X", baseId),
            game = game,
            versionText = nacpVersion ?: metaVersion,
            name = name,
            publisher = publisher,
            icon = ctrl?.icon,
            parts = parts,
        )
    }

    // ── Control NCA：control.nacp + icon_*.dat ─────────────────────────────

    private fun readControl(src: Src, nca: Nca): Control? {
        for (sec in nca.sections) {
            val files = sectionFiles(src, nca, sec) ?: continue
            val nacpEntry = files.firstOrNull { it.name.equals("control.nacp", ignoreCase = true) }
            if (nacpEntry == null) continue
            val nacp = src.bytes(nacpEntry.offset, minOf(nacpEntry.size, MAX_NACP.toLong()).toInt())
            val iconEntry = pickIcon(files)
            val icon = iconEntry?.let { src.bytes(it.offset, minOf(it.size, MAX_ICON.toLong()).toInt()) }
                ?.takeIf { looksLikeImage(it) }
            return Control(nca.programId, nacp, icon)
        }
        return null
    }

    /** 图标语言文件名顺序，与 NACP 语言槽 0..15 一一对应（见 [Nup.localeSlots]）。 */
    private val ICON_LANGS = listOf(
        "AmericanEnglish", "BritishEnglish", "Japanese", "French", "German",
        "LatinAmericanSpanish", "Spanish", "Italian", "Dutch", "CanadianFrench",
        "Portuguese", "Russian", "Korean", "TraditionalChinese", "SimplifiedChinese",
        "BrazilianPortuguese", "Polish", "Thai",
    )

    private fun pickIcon(files: List<Entry>): Entry? {
        val icons = files.filter {
            it.name.startsWith("icon_", ignoreCase = true) && it.name.endsWith(".dat", ignoreCase = true)
        }
        if (icons.isEmpty()) return null
        for (slot in Nup.localeSlots()) {
            val lang = ICON_LANGS.getOrNull(slot) ?: continue
            icons.firstOrNull { it.name.equals("icon_$lang.dat", ignoreCase = true) }?.let { return it }
        }
        return icons.firstOrNull { it.name.equals("icon_AmericanEnglish.dat", ignoreCase = true) }
            ?: icons.first()
    }

    private fun looksLikeImage(b: ByteArray): Boolean {
        if (b.size < 4) return false
        val jpeg = b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()
        val png = b[0] == 0x89.toByte() && b[1] == 0x50.toByte() && b[2] == 0x4E.toByte() && b[3] == 0x47.toByte()
        return jpeg || png
    }

    private fun displayVersion(nacp: ByteArray): String? {
        if (nacp.size < 0x3070) return null
        var end = 0x3060
        val limit = 0x3070
        while (end < limit && nacp[end] != 0.toByte()) end++
        if (end <= 0x3060) return null
        val s = String(nacp, 0x3060, end - 0x3060, Charsets.UTF_8).trim()
        return if (Regex("""^\d{1,3}(\.\d{1,3}){0,3}$""").matches(s)) s else null
    }

    // ── Meta NCA：.cnmt ────────────────────────────────────────────────────

    private fun readMeta(src: Src, nca: Nca): Meta? {
        for (sec in nca.sections) {
            val files = sectionFiles(src, nca, sec) ?: continue
            val cnmtEntry = files.firstOrNull { it.name.endsWith(".cnmt", ignoreCase = true) } ?: continue
            val b = src.bytes(cnmtEntry.offset, minOf(cnmtEntry.size, MAX_CNMT.toLong()).toInt()) ?: continue
            if (b.size < 0x20) continue
            val id = u64(b, 0)
            val version = u32(b, 8)
            val metaType = b[12].toInt() and 0xFF
            val extSize = u16(b, 14)
            val related: Long? = if (extSize >= 8 && b.size >= 0x28) {
                when (metaType) {
                    0x81, 0x82, 0x83, 0x84 -> u64(b, 0x20)
                    else -> null
                }
            } else null
            if (id == 0L) continue
            return Meta(id, version, metaType, related, nca.size)
        }
        return null
    }

    // ── NCA section 文件系统（PFS0 或 RomFS）──────────────────────────────

    private fun sectionFiles(src: Src, nca: Nca, sec: Sec): List<Entry>? {
        val secAbs = nca.base + sec.start
        // 1) PFS0：HierarchicalSha256Data 的最后一个 layer region 指向 PFS0。
        val hd = sec.hashData
        if (hd.size >= 0x28) {
            val layers = u32(hd, 0x24).toInt()
            if (layers in 1..5) {
                val ro = 0x28 + (layers - 1) * 0x10
                if (ro + 0x10 <= hd.size) {
                    val off = u64(hd, ro)
                    val size = u64(hd, ro + 8)
                    if (off >= 0 && size > 0 && off + size <= sec.size) {
                        table(src, secAbs + off, size, hfs0 = false)?.let { return it }
                    }
                }
            }
        }
        // 2) 直接位于 section 起点的 PFS0（部分重打包工具会去掉哈希表）。
        table(src, secAbs, sec.size, hfs0 = false)?.let { return it }
        // 3) 在 section 开头扫 PFS0 魔数（最多 0x20000 字节，按 0x10 对齐）。
        val scanLen = minOf(sec.size, 0x20000L).toInt()
        val head = src.bytes(secAbs, scanLen)
        if (head != null) {
            var pos = 0
            while (pos + 16 <= head.size) {
                if (head[pos] == 'P'.code.toByte() && head[pos + 1] == 'F'.code.toByte() &&
                    head[pos + 2] == 'S'.code.toByte() && head[pos + 3] == '0'.code.toByte()
                ) {
                    table(src, secAbs + pos, sec.size - pos, hfs0 = false)?.let { return it }
                }
                pos += 0x10
            }
        }
        // 4) RomFS（IVFC data level，或 section 起点直接是 RomFS）。
        if (hd.size >= 0x10 && String(hd, 0, 4, Charsets.ISO_8859_1) == "IVFC") {
            val maxLayers = u32(hd, 0x0C).toInt()
            if (maxLayers in 2..7) {
                val ro = 0x10 + (maxLayers - 2) * 0x18
                if (ro + 0x10 <= hd.size) {
                    val off = u64(hd, ro)
                    val size = u64(hd, ro + 8)
                    if (off >= 0 && size > 0 && off + size <= sec.size) {
                        romfsFiles(src, secAbs + off, size)?.let { return it }
                    }
                }
            }
        }
        romfsFiles(src, secAbs, sec.size)?.let { return it }
        return null
    }

    // ── 容器 / 文件系统表 ─────────────────────────────────────────────────

    /** 读 PFS0 / HFS0 文件表。`base` 是表头绝对偏移，`total` 是这个文件系统可用的总字节数。 */
    private fun table(src: Src, base: Long, total: Long, hfs0: Boolean): List<Entry>? {
        if (total < 0x10 || !src.has(base, 0x10)) return null
        val head = src.bytes(base, 16) ?: return null
        val magic = String(head, 0, 4, Charsets.ISO_8859_1)
        if (magic != (if (hfs0) "HFS0" else "PFS0")) return null
        val count = u32(head, 4)
        val strSize = u32(head, 8)
        if (count <= 0 || count > MAX_ENTRIES || strSize <= 0 || strSize > MAX_TABLE) return null
        val entrySize = if (hfs0) 0x40 else 0x18
        val entriesLen = count * entrySize
        val tableLen = 0x10 + entriesLen + strSize
        if (tableLen > total || tableLen > (MAX_TABLE + 0x20000)) return null
        val tab = src.bytes(base + 0x10, (entriesLen + strSize).toInt()) ?: return null
        val stringsOff = entriesLen.toInt()
        val dataStart = base + tableLen
        val out = ArrayList<Entry>(count.toInt())
        for (i in 0 until count.toInt()) {
            val e = i * entrySize.toInt()
            val off = u64(tab, e)
            val size = u64(tab, e + 8)
            val nameOff = u32(tab, e + 16)
            if (nameOff < 0 || nameOff >= strSize) continue
            val start = stringsOff + nameOff.toInt()
            val limit = stringsOff + strSize.toInt()
            var end = start
            while (end < limit && tab[end] != 0.toByte()) end++
            if (end <= start) continue
            val name = String(tab, start, end - start, Charsets.UTF_8)
            val abs = dataStart + off
            if (off < 0 || size < 0 || abs < base || abs > base + total || size > base + total - abs) continue
            out.add(Entry(name, abs, size))
        }
        return if (out.isEmpty()) null else out
    }

    /** XCI：HEAD 头 → 根 HFS0 → secure 分区 HFS0 → 成员表（.nca 等）。 */
    private fun xciEntries(src: Src): List<Entry>? {
        var base = -1L
        for (cand in longArrayOf(0L, 0x1000L)) {
            val m = src.bytes(cand + 0x100, 4) ?: continue
            if (String(m, 0, 4, Charsets.ISO_8859_1) == "HEAD") {
                base = cand
                break
            }
        }
        if (base < 0) return null
        val h = src.bytes(base, 0x200) ?: return null
        val hfs0Off = u64(h, 0x130)
        val hfs0Size = u64(h, 0x138)
        if (hfs0Off <= 0 || hfs0Size <= 0 || hfs0Size > MAX_TABLE) return null
        var root = table(src, base + hfs0Off, src.len - (base + hfs0Off), hfs0 = true)
        if (root == null) root = table(src, hfs0Off, src.len - hfs0Off, hfs0 = true)
        if (root == null) return null
        val secure = root.firstOrNull { it.name.equals("secure", ignoreCase = true) } ?: return null
        return table(src, secure.offset, secure.size, hfs0 = true)
    }

    /** RomFS（明文）：从根目录递归列出所有文件（offset 已换算成绝对偏移）。 */
    private fun romfsFiles(src: Src, base: Long, total: Long): List<Entry>? {
        if (total < 0x50) return null
        val h = src.bytes(base, 0x50) ?: return null
        if (u64(h, 0) != 0x50L) return null
        val dirMetaOff = u64(h, 0x18)
        val dirMetaSize = u64(h, 0x20)
        val fileMetaOff = u64(h, 0x38)
        val fileMetaSize = u64(h, 0x40)
        val dataOff = u64(h, 0x48)
        if (dirMetaSize <= 0 || dirMetaSize > (4 shl 20) || fileMetaSize <= 0 || fileMetaSize > (4 shl 20)) return null
        if (dirMetaOff + dirMetaSize > total || fileMetaOff + fileMetaSize > total || dataOff > total) return null
        val dmeta = src.bytes(base + dirMetaOff, dirMetaSize.toInt()) ?: return null
        val fmeta = src.bytes(base + fileMetaOff, fileMetaSize.toInt()) ?: return null
        val out = ArrayList<Entry>()
        val visited = HashSet<Int>()
        fun walkDir(dirOff: Int, depth: Int) {
            if (depth > 8 || dirOff < 0 || dirOff + 0x18 > dmeta.size || !visited.add(dirOff)) return
            var f = u32(dmeta, dirOff + 12)
            var guard = 0
            while (f != 0xFFFFFFFFL && f >= 0 && f + 0x20 <= fmeta.size && guard++ < 4096) {
                val fi = f.toInt()
                val dataRel = u64(fmeta, fi + 8)
                val dataSize = u64(fmeta, fi + 16)
                val nameLen = u32(fmeta, fi + 28)
                if (nameLen in 0..0x1000 && fi + 32 + nameLen <= fmeta.size) {
                    val name = String(fmeta, fi + 32, nameLen.toInt(), Charsets.UTF_8)
                    val abs = base + dataOff + dataRel
                    if (dataRel >= 0 && dataSize >= 0 && abs >= base &&
                        abs <= base + total && dataSize <= base + total - abs
                    ) {
                        out.add(Entry(name, abs, dataSize))
                    }
                }
                f = u32(fmeta, fi + 4)
            }
            var c = u32(dmeta, dirOff + 8)
            var g = 0
            while (c != 0xFFFFFFFFL && c >= 0 && c + 0x18 <= dmeta.size && g++ < 1024) {
                val ci = c.toInt()
                walkDir(ci, depth + 1)
                c = u32(dmeta, ci + 4)
            }
        }
        walkDir(0, 0)
        return if (out.isEmpty()) null else out
    }

    private class Src(val raf: RandomAccessFile, val len: Long) {
        fun has(off: Long, n: Long): Boolean = off >= 0 && n >= 0 && off <= len && n <= len - off

        fun bytes(off: Long, n: Int): ByteArray? {
            if (n < 0 || !has(off, n.toLong())) return null
            val b = ByteArray(n)
            raf.seek(off)
            var got = 0
            while (got < n) {
                val r = raf.read(b, got, n - got)
                if (r <= 0) return null
                got += r
            }
            return b
        }
    }

    private fun u16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun u32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)

    private fun u64(b: ByteArray, o: Int): Long = u32(b, o) or (u32(b, o + 4) shl 32)
}
