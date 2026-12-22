package app.droidhand.launcher.data

import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/**
 * Reads the head of a `.nup` dump: the packages it holds, and the meta block at its end (icon,
 * title, version, publisher). Format per Banana's `android/NUP.md` (SPEC 1.0-draft) — a 0x80
 * superblock, the TOC right after it, package records of 0x40 bytes in that TOC, then the blob.
 *
 * Only a few KiB are ever read: the superblock, the package records, and the meta block. The
 * 20-something GiB of game data in between is never touched.
 */
object Nup {

    const val BASE = 0
    const val UPDATE = 1
    const val ADDON = 2

    /** One package inside the dump: the base, the newest update, or one add-on. */
    class Part(
        /** [BASE], [UPDATE] or [ADDON]. */
        val kind: Int,
        val titleId: Long,
        val version: Long,
        /** Size of this package's meta block, which is all a header can tell without the NCM. */
        val size: Long,
    ) {
        /** "1.0.0" style, from the NCM version word. */
        val versionText: String
            get() {
                val major = (version shr 16) and 0xFFFF
                val minor = (version shr 8) and 0xFF
                val patch = version and 0xFF
                return if (version == 0L) "1.0.0" else "$major.$minor.$patch"
            }
    }

    /** What a `.nup` says about the game it holds. `icon` is a JPEG or PNG as stored (256x256). */
    class Info(
        /** The base package's title ID (upper case, 16 digits); an update-only file gives that ID. */
        override val titleId: String,
        /** [BASE], [UPDATE] or [ADDON] — the package the details came from. */
        val kind: Int,
        /** NCM version of that package: 0 for a base, 0x20000 for 2.0.0. */
        val version: Long,
        /** Holds a base or an update package, so it is a game; a file of add-ons only is not. */
        override val game: Boolean,
        /** The title as the dump spells it, when the block carries one. */
        override val name: String?,
        /** "1.1.1" as the block spells it (else derived from [version]). */
        override val versionText: String?,
        override val publisher: String?,
        override val icon: ByteArray?,
        /** Every package the dump carries, in header order: base, updates, add-ons. */
        val parts: List<Part> = emptyList(),
    ) : PackedDump {
        override val iconExt: String get() = if (icon != null && icon.size > 1 && icon[0] == 0xFF.toByte()) "jpg" else "png"
        override val addonCount: Int get() = parts.count { it.kind == ADDON }
    }

    /** A meta block over this is not something a card shows; the record is only trusted when it fits. */
    private const val MAX_META = 8 shl 20
    private const val NACP_SLOT = 0x300

    /** Why the last [read] gave nothing, for the scan's report. */
    var lastError: String? = null

    fun read(f: File): Info? {
        lastError = null
        return try {
            RandomAccessFile(f, "r").use { raf ->
                val len = raf.length()
                if (len < 0x80) {
                    lastError = "short"
                    null
                } else {
                    val sb = ByteArray(0x80)
                    raf.readFully(sb)
                    if (sb[0] != 'N'.code.toByte() || sb[1] != 'U'.code.toByte() || sb[2] != 'P'.code.toByte()) {
                        lastError = "no magic"
                        null
                    } else {
                        val tocOff = u64(sb, 8)
                        val tocSize = u64(sb, 0x10)
                        val count = u32(sb, 0x48).toInt()
                        // 1.0.285：带大量 DLC 的合集（如怪物猎人崛起 265 个包）会超过旧的 64 上限。
                        if (tocOff < 0x80 || tocOff > len || tocSize < 0x30 || tocSize > len - tocOff || count !in 1..4096) {
                            lastError = "toc off=$tocOff size=$tocSize count=$count len=$len"
                            null
                        } else {
                            // (len - tocOff) does not fit an Int for a dump over 2 GiB: clamp first.
                            val want = 0x30 + 0x40 * count
                            if (want > tocSize || want.toLong() > len - tocOff) {
                                lastError = "toc metadata overruns toc/len"
                                null
                            } else {
                                val head = ByteArray(want)
                                raf.seek(tocOff)
                                raf.readFully(head)
                                parse(raf, len, head, count)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message}"
            null
        }
    }

    private fun parse(raf: RandomAccessFile, len: Long, head: ByteArray, count: Int): Info? {
        var base: Pkg? = null
        var newest: Pkg? = null
        var first: Pkg? = null
        var game = false
        val parts = ArrayList<Part>(count)
        for (i in 0 until count) {
            val o = 0x30 + 0x40 * i
            val p = Pkg(
                titleId = u64(head, o),
                kind = head[o + 0x18].toInt() and 0xFF,
                version = u32(head, o + 0x14),
                metaOffset = u64(head, o + 0x20),
                metaSize = u32(head, o + 0x28),
            )
            if (p.kind > ADDON) continue
            parts.add(Part(kind = p.kind, titleId = p.titleId, version = p.version, size = p.metaSize.toLong()))
            if (first == null) first = p
            if (p.kind == BASE && base == null) base = p
            if (p.kind == UPDATE && (newest == null || p.version > newest.version)) newest = p
            if (p.kind == BASE || p.kind == UPDATE) game = true
        }
        val p = base ?: newest ?: first ?: return null
        // The icon and the title sit on the base package, the version on the newest update. A dump
        // can carry either without the other, so both blocks are read and merged.
        val appMeta = readMeta(raf, len, p)
        val updMeta = if (newest != null && newest !== p) readMeta(raf, len, newest) else ByteArray(0)
        if (appMeta.isEmpty() && updMeta.isEmpty()) {
            lastError = "no meta block (at ${p.metaOffset}, ${p.metaSize} bytes)"
        }
        var name: String? = null
        var nacpNameLocalized: String? = null
        var nacpPublisherLocalized: String? = null
        var versionText: String? = null
        var publisher: String? = null
        var icon: ByteArray? = null
        // The update's block names the version the dump is at; the base's names only 1.0.0.
        for ((block, isUpdate) in listOf(appMeta to false, updMeta to true)) {
            if (block.isEmpty()) continue
            val recs = records(block)
            // A packer between 2026-11-04 and 1d904e10 wrote every type number one too low.
            val shift = if (recs.any { it.first == 0 && it.second.isNotEmpty() }) 1 else 0
            for ((t, d) in recs) {
                when (t + shift) {
                    3 -> if (icon == null && isImage(d)) icon = d
                    4 -> versionString(d)?.let { if (versionText == null || isUpdate) versionText = it }
                    // 名字候选：多个记录都收，取"最像标题"的（长、含字母，优先中文）
                    // ——打包器类型号偏移时第一个候选可能是 publisher/其他文本。
                    5 -> text(d)?.let { if (name == null || scoreTitle(it) > scoreTitle(name)) name = it }
                    6 -> if (publisher == null) publisher = text(d)
                    1, 2 -> {
                        // 1.0.286：record 2 是 NACP 16 语言表（每槽 0x300：标题 0x200 + 发行商 0x100），
                        // 按系统语言取对应槽（中文系统有中文名就中文，没有就英文槽）。
                        if (t + shift == 2) {
                            nacpLocalized(d, isPublisher = false)?.let {
                                if (nacpNameLocalized == null || isUpdate) nacpNameLocalized = it
                            }
                            nacpLocalized(d, isPublisher = true)?.let {
                                if (nacpPublisherLocalized == null || isUpdate) nacpPublisherLocalized = it
                            }
                        }
                        nacpName(d)?.let { if (name == null || scoreTitle(it) > scoreTitle(name)) name = it }
                    }
                }
            }
            if (icon == null) icon = scanForImage(block)
        }
        // A block with no version record still knows its NCM version: 0x20000 is 2.0.0.
        val newestVersion = maxOf(p.version, newest?.version ?: 0)
        // 1.0.286：优先元数据里的展示版本（record 4，如 16.0.2 / 1.9.0）；
        // 没有展示版本时才退回包表里的版本字（之前显示 34.0.0 / 17.0.0 就是只读了版本字）。
        val v = versionText ?: if (newestVersion > 0) dotted(newestVersion) else null
        // An update-only dump carries the update's title ID (…800); the game's own ends in …000.
        val gameId = if (p.kind == UPDATE) (p.titleId ushr 12) shl 12 else p.titleId
        return Info(
            titleId = String.format(Locale.ROOT, "%016X", gameId),
            kind = p.kind,
            version = newestVersion,
            game = game,
            name = nacpNameLocalized ?: name,
            versionText = v,
            publisher = nacpPublisherLocalized ?: publisher,
            icon = icon,
            parts = parts,
        )
    }

    private class Pkg(val titleId: Long, val kind: Int, val version: Long, val metaOffset: Long, val metaSize: Long)

    private fun readMeta(raf: RandomAccessFile, len: Long, p: Pkg): ByteArray {
        if (p.metaSize <= 0 || p.metaSize > MAX_META || p.metaOffset <= 0 ||
            p.metaOffset > len || p.metaSize > len - p.metaOffset
        ) {
            return ByteArray(0)
        }
        return ByteArray(p.metaSize.toInt()).also {
            raf.seek(p.metaOffset)
            raf.readFully(it)
        }
    }

    /**
     * The block is a run of `type:u16, 0:u16, size:u32` records. Some dumps start three bytes early
     * or late, so a length that runs past the block moves on one byte instead of giving up.
     */
    private fun records(b: ByteArray): List<Pair<Int, ByteArray>> {
        val out = ArrayList<Pair<Int, ByteArray>>(8)
        if (b.isEmpty()) return out
        var o = 0
        while (o + 8 <= b.size) {
            val type = u16(b, o)
            val size = u32(b, o + 4)
            // 尾部对齐零填充不是 type=0 的旧打包器记录，跳过，别让它触发 shift=1 误判。
            if (type == 0 && size == 0L) {
                o += 8
                continue
            }
            if (type > 64 || size > b.size - o - 8) {
                o++
                continue
            }
            out.add(type to b.copyOfRange(o + 8, o + 8 + size.toInt()))
            o += 8 + size.toInt()
        }
        return out
    }

    /** 标题可信度打分：含中文 > 含空格 > 更长（防止把 publisher 当标题）。 */
    private fun scoreTitle(s: String): Int {
        var sc = s.length
        if (s.any { it.code in 0x4E00..0x9FFF }) sc += 60
        if (s.contains(' ')) sc += 20
        return sc
    }

    private fun isImage(d: ByteArray): Boolean =
        d.size > 8 && ((d[0] == 0xFF.toByte() && d[1] == 0xD8.toByte()) ||
                (d[0] == 0x89.toByte() && d[1] == 'P'.code.toByte()))

    /** Last resort: a record whose header we cannot trust still leaves its image bytes findable. */
    private fun scanForImage(b: ByteArray): ByteArray? {
        for (i in 0 until b.size - 3) {
            if (b[i] == 0xFF.toByte() && b[i + 1] == 0xD8.toByte() && b[i + 2] == 0xFF.toByte()) {
                return b.copyOfRange(i, b.size)
            }
            if (b[i] == 0x89.toByte() && b[i + 1] == 'P'.code.toByte() && b[i + 2] == 'N'.code.toByte() && b[i + 3] == 'G'.code.toByte()) {
                return b.copyOfRange(i, b.size)
            }
        }
        return null
    }

    /** 像游戏标题的文本：能被展示、不会是版本号/路径/URL/纯符号垃圾。 */
    private fun looksLikeTitle(s: String): Boolean {
        if (s.length < 2 || s.length > 120) return false
        if (s.any { it.code < 0x20 && it != '\n' }) return false
        // 版本号（1.0.0/6.9.420）、纯数字、纯符号
        if (Regex("^[vV]?\\d+([.\\-_]\\d+)*$").matches(s)) return false
        if (s.none { it.isLetter() }) return false
        // URL / 路径
        if (s.startsWith("http") || s.startsWith("/") || s.contains("\\\\")) return false
        if (s.contains(".nsp") || s.contains(".xci") || s.contains(".nup")) return false
        return true
    }

    private fun text(d: ByteArray): String? {
        val s = String(d, Charsets.UTF_8).trim().trim('\u0000')
        if (!looksLikeTitle(s)) return null
        return s
    }

    /**
     * 容器元数据（types 1 and 2）是扁平表：标题以 UTF-8 存放在偏移 0，
     * then a per-language table. Only the first slot is read, as a fallback for blocks that carry
     * no title record of their own.
     */
    private fun nacpName(d: ByteArray): String? {
        if (d.size < 16) return null
        var end = 0
        while (end < d.size && end < 512 && d[end] != 0.toByte()) end++
        if (end < 2) return null
        val s = String(d, 0, end, Charsets.UTF_8).trim()
        return if (s.isEmpty() || s.any { it.code < 0x20 || it == '\uFFFD' }) null else s
    }

    /** NACP 语言槽顺序（标准 16 槽）：0 en-US,1 en-GB,2 ja,3 fr,4 de,5 es-419,6 es,7 it,
     *  8 nl,9 fr-CA,10 pt,11 ru,12 ko,13 zh-Hant,14 zh-Hans,15 pt-BR。 */
    internal fun localeSlots(): List<Int> {
        val loc = Locale.getDefault()
        val lang = loc.language.lowercase(Locale.ROOT)
        val country = loc.country.uppercase(Locale.ROOT)
        val script = loc.script
        val primary = when {
            lang == "zh" -> if (country in setOf("TW", "HK", "MO") || script.equals("Hant", true)) 13 else 14
            lang == "ja" -> 2
            lang == "ko" -> 12
            lang == "en" -> if (country == "GB") 1 else 0
            lang == "fr" -> if (country == "CA") 9 else 3
            lang == "de" -> 4
            lang == "es" -> if (country in setOf("MX", "AR", "CL", "CO", "PE")) 5 else 6
            lang == "it" -> 7
            lang == "nl" -> 8
            lang == "pt" -> if (country == "BR") 15 else 10
            lang == "ru" -> 11
            else -> 0
        }
        return if (primary == 0) listOf(0) else listOf(primary, 0)
    }

    /** 从 NACP 16 语言表按系统语言取标题（isPublisher=false）或发行商（true）；读不出返回 null。 */
    internal fun nacpLocalized(d: ByteArray, isPublisher: Boolean): String? {
        if (d.size < NACP_SLOT) return null
        val off = if (isPublisher) 0x200 else 0
        val len = if (isPublisher) 0x100 else 0x200
        for (slot in localeSlots()) {
            val start = slot * NACP_SLOT + off
            val limit = minOf(d.size, start + len)
            if (start < 0 || start + 2 > limit) continue
            var end = start
            while (end < limit && d[end] != 0.toByte()) end++
            if (end - start < 2) continue
            val s = String(d, start, end - start, Charsets.UTF_8).trim()
            if (s.isEmpty()) continue
            if (s.any { it.code < 0x20 || it.code == 0x7F || it == '\uFFFD' }) continue
            if (s.none { it.isLetter() }) continue
            return s
        }
        return null
    }

    /** 展示版本记录（如 "16.0.2"）只接受数字和点，避免把别的文本字段当版本。 */
    private fun versionString(d: ByteArray): String? {
        val s = String(d, Charsets.UTF_8).trim().trim('\u0000')
        if (s.isEmpty() || s.length > 24) return null
        if (!Regex("""^\d{1,3}(\.\d{1,3}){0,3}$""").matches(s)) return null
        return s
    }

    internal fun dotted(v: Long): String =
        "${v shr 16}.${(v shr 8) and 0xFF}.${v and 0xFF}"

    private fun u16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun u32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
                ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)

    private fun u64(b: ByteArray, o: Int): Long = u32(b, o) or (u32(b, o + 4) shl 32)
}
