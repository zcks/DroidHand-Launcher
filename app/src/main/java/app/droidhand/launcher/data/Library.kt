package app.droidhand.launcher.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * 一次库扫描的采样，只用于诊断（写扫描日志 / 回答「为什么这个游戏没显示」），
 * 不影响 [Library.scan] 的结果。
 *
 * [roots] 本次扫描的根目录（按传入顺序）；[filesSeen] 扫描时见到的普通文件数（含不支持的扩展名，
 * 不算目录与封面/图标类图片）加解包文件夹数；[matched] 最终入库的游戏数（与 [Library.scan] 返回条数一致）；
 * [skipped] 没进库的原因计数，键如 `扩展名:.zip`、`更新/DLC`、`更新包`、`重复`、`未识别(.nx)`；
 * [durationMs] 扫描耗时（毫秒）。
 */
data class ScanStats(
    val roots: List<String>,
    val filesSeen: Int,
    val matched: Int,
    val skipped: Map<String, Int>,
    val durationMs: Long,
)

/** Finds what can be played, by walking the folders the user pointed at. Nothing is copied or moved. */
object Library {

    private val EXTS = setOf("nup", "nsp", "xci", "nsz", "xcz", "nx")
    /** 根目录里常见的封面/图标图片不算候选文件，统计时直接忽略，免得把诊断数字灌满。 */
    private val IGNORED_EXTS = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "ico", "svg", "heic", "avif")
    private val TITLE_ID = Regex("[0-9a-fA-F]{16}")
    private const val MAX_DEPTH = 5
    private const val MAX_ENTRIES = 3000

    /** 最近一次 [scan] 的采样（根目录 / 见到文件 / 识别 / 跳过 / 耗时）；App 用来写扫描诊断日志。 */
    @Volatile
    var lastScan: ScanStats? = null

    suspend fun scan(
        roots: List<String>,
        overrides: Map<String, String>,
        iconDir: File? = null,
        assets: android.content.res.AssetManager? = null,
        /** 已安装宿主列表：用来自动同步宿主自己认识/准备好的游戏（1.0.286）。 */
        hosts: List<Host> = emptyList(),
    ): List<GameEntry> =
        withContext(Dispatchers.IO) {
            val startedAt = System.nanoTime()
            val out = ArrayList<GameEntry>(64)
            val counters = Counters()
            val notes = ArrayList<String>(8)
            var matched = 0
            try {
                for (root in roots) {
                    if (out.size >= MAX_ENTRIES) break
                    val dir = File(root)
                    if (dir.isDirectory) walk(dir, 0, out, iconDir, assets, counters, notes)
                }
                val autoItems = if (hosts.isEmpty()) emptyList() else HostLibrary.collect(hosts)
                val found = mergeExports(dedupe(out, overrides, hosts), autoItems, counters, hosts.map { it.id }.toSet())
                matched = found.size
                if (iconDir != null) {
                    try {
                        File(iconDir.parentFile, "scan.txt").writeText(
                            (notes + found.map {
                                "${it.titleId} | ${it.format.label} | icon=${it.iconPath?.substringAfterLast('/')} | v=${it.version} | ${it.name} | ${it.path}"
                            }).joinToString("\n")
                        )
                    } catch (e: Exception) {
                    }
                }
                found
            } finally {
                // 只做采样，不改 scan 的结果与返回；异常时也留下已经看到的数字。
                lastScan = ScanStats(
                    roots = roots.toList(),
                    filesSeen = counters.filesSeen,
                    matched = matched,
                    skipped = counters.snapshot(),
                    durationMs = (System.nanoTime() - startedAt) / 1_000_000,
                )
            }
        }

    /**
     * 把宿主准备记录并进扫描结果：给本机有文件的同标题条目补上 `readyState`/`exportSource`。
     * 只合并本机已有文件的条目；读不到宿主记录（基础模式）时状态未知，保留游戏不隐藏。
     */
    private fun mergeExports(
        games: List<GameEntry>,
        autoItems: List<Pair<Host, FrontendExport.Item>>,
        counters: Counters,
        installedHostIds: Set<String>,
    ): List<GameEntry> {
        // 1.0.289：不再生成“宿主库条目”（不在规定扫描目录里的游戏一律不显示）。
        // 宿主记录只用来：
        //  1) 判断原生宿主（Peanuts/Banana）需要 build 的游戏是否已准备好——没 build 好的不显示；
        //  2) 给已准备好的条目补 readyState / 来源。
        val state = HashMap<String, Pair<Host, FrontendExport.State>>()
        for ((srcHost, item) in autoItems) {
            val tid = item.titleId.uppercase()
            val prev = state[tid]
            if (prev == null || rankState(item.state) > rankState(prev.second)) {
                state[tid] = srcHost to item.state
            }
        }
        val merged = ArrayList<GameEntry>(games.size)
        for (g in games) {
            // 原生宿主（Peanuts/Banana）要 build 好才显示；但只有确认读到宿主记录且明确
            // 未准备好时才隐藏。读不到宿主目录（基础模式/无 Root）时状态未知，必须放行，
            // 否则非 Root 用户的主页会被整个清空。
            val needsBuild = g.host.family == Family.NATIVE && g.host.id in installedHostIds
            val tid = g.titleId?.uppercase()
            val st = if (tid != null) state[tid] else null
            if (needsBuild && st != null && st.second != FrontendExport.State.READY) {
                counters.skip("未构建")
                continue
            }
            if (st != null) {
                merged.add(g.copy(readyState = st.second, exportSource = st.first))
            } else {
                merged.add(g)
            }
        }
        return merged
    }

    private fun rankState(s: FrontendExport.State): Int = when (s) {
        FrontendExport.State.READY -> 3
        FrontendExport.State.PREPARING -> 2
        FrontendExport.State.NEEDS_SETUP -> 1
        FrontendExport.State.UNKNOWN -> 0
    }

    private fun walk(
        dir: File,
        depth: Int,
        out: MutableList<GameEntry>,
        iconDir: File?,
        assets: android.content.res.AssetManager?,
        counters: Counters,
        notes: MutableList<String>,
    ) {
        if (depth > MAX_DEPTH || out.size >= MAX_ENTRIES) return
        val children = try {
            dir.listFiles()
        } catch (e: Exception) {
            null
        } ?: return
        for (f in children) {
            if (out.size >= MAX_ENTRIES) return
            val n = f.name
            if (n.startsWith(".")) continue
            if (f.isDirectory) {
                if (depth == 0 && (n.equals("Android", true) || n.equals("DCIM", true))) continue
                if (isDump(f)) {
                    counters.seen()
                    entryOf(f, true, depth, iconDir, assets, counters, notes)?.let { out.add(it) }
                } else {
                    walk(f, depth + 1, out, iconDir, assets, counters, notes)
                }
            } else {
                val ext = n.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext in EXTS) {
                    counters.seen()
                    entryOf(f, false, depth, iconDir, assets, counters, notes)?.let { out.add(it) }
                } else if (ext !in IGNORED_EXTS) {
                    counters.seen()
                    counters.skip("扩展名:" + (if (ext.isEmpty()) "(无)" else ".$ext"))
                }
            }
        }
    }

    /** A dump folder: what `Add game` in either host accepts beside a single file. */
    private fun isDump(dir: File): Boolean =
        File(dir, "exefs/main.npdm").isFile || File(dir, "base/exefs/main.npdm").isFile

    /**
     * A title ID ends in 000 for the game, 800 for an update and 001+ for add-on content. Only the
     * game itself belongs on a home screen; an update or a DLC sitting beside it is not a tile.
     */
    /** 名字或目录里明说是"更新/补丁/DLC"的，一律不当游戏条目。 */
    /** 目录名里出现这些词，说明这层是"更新/补丁/追加内容"（包含即算，如「升级档v1.4.3（需要21以上系统）」）。 */
    private val UPDATE_DIR_WORDS = listOf(
        "升级档", "升级包", "更新档", "更新包", "补丁", "追加内容", "dlc内容",
        "update", "updates", "patch", "dlc", "addon", "add-on"
    )
    private val UPDATE_TAGS = listOf(
        "[upd]", "[update]", "[patch]", "[dlc]", "[addon]", "[add-on]",
        " update", "update ", "(update)", "更新版", "更新", "升级", "补丁", "追加内容", " dlc", "dlc "
    )

    /**
     * 升级包（UPD）/补丁/DLC 不该出现在主页：
     * 1) 路径里有一级目录叫 updates / patch / dlc / 更新 …；
     * 2) 文件名里带 [UPD] / update / 更新 / 补丁 / DLC 这类字样。
     * 带 16 位 TitleID 的走 isBaseGame（尾号 800 = 更新、001+ = DLC），这里只兜住"没写 ID"的包。
     */
    private fun looksLikeUpdate(f: File): Boolean {
        var p = f.parentFile
        var hops = 0
        while (p != null && hops < 4) {
            val dn = p.name.lowercase(Locale.ROOT)
            if (UPDATE_DIR_WORDS.any { dn.contains(it) }) return true
            p = p.parentFile
            hops++
        }
        val n = f.name.substringBeforeLast('.').lowercase(Locale.ROOT)
        return UPDATE_TAGS.any { n.contains(it) }
    }

    private fun isBaseGame(titleId: String?): Boolean {
        if (titleId == null) return true
        return try {
            (titleId.toLong(16) and 0xFFF) == 0L
        } catch (e: NumberFormatException) {
            true
        }
    }

    private fun entryOf(
        f: File,
        folder: Boolean,
        depth: Int,
        iconDir: File?,
        assets: android.content.res.AssetManager?,
        counters: Counters,
        notes: MutableList<String>,
    ): GameEntry? {
        val raw = if (folder) f.name else f.name.substringBeforeLast('.')
        val format = DumpFormat.of(f.name, folder)
        // 容器文件自带标题 ID 和图标，文件名只在猜。`.nx` 按内容判断：两页头部都不是
        // NXFormat 的文件（别的程序恰好叫 .nx 的）静默放过，连日志都不留。
        val packed: PackedDump? = when {
            folder -> null
            format == DumpFormat.NUP -> Nup.read(f)
            format == DumpFormat.NX -> Nx.read(f)
            // 明文 NSP / XCI 免密钥读元数据（标题/图标/版本/包清单）；零售加密包返回 null，走文件名兜底。
            format == DumpFormat.NSP || format == DumpFormat.XCI -> Nsp.read(f)
            else -> null
        }
        if (packed == null && format == DumpFormat.NUP) {
            notes.add("! ${Nup.lastError ?: "unread"} | ${f.absolutePath}")
        }
        if (packed == null && format == DumpFormat.NX) {
            counters.skip("未识别(.nx)")
            return null
        }
        if (packed != null && (format == DumpFormat.NSP || format == DumpFormat.XCI)) {
            notes.add(
                "+ ${format.label} 元数据 | ${packed.titleId} | ${packed.name ?: "-"} | " +
                    "v=${packed.versionText ?: "-"} | icon=${packed.icon != null} | pub=${packed.publisher ?: "-"}"
            )
        }
        // A dump of add-ons alone (no base, no update) is DLC, not a tile of its own.
        if (packed != null && !packed.game) {
            counters.skip("更新/DLC")
            return null
        }
        var tid = packed?.titleId
            ?: when (format) {
                DumpFormat.NSP, DumpFormat.NSZ -> Sniff.pfs0TitleIds(f).let { ids ->
                    ids.firstOrNull { isBaseGame(it) } ?: ids.firstOrNull()
                }
                else -> null
            }
            ?: TITLE_ID.find(f.name)?.value
            ?: f.parentFile?.name?.let { TITLE_ID.find(it)?.value }
        if (!isBaseGame(tid)) {
            notes.add("- 跳过非本体（更新/DLC） | ${f.absolutePath} | tid=$tid")
            counters.skip("更新/DLC")
            return null
        }
        // 没写 TitleID 的更新包 / 补丁 / DLC：按目录名和文件名兜住，别当游戏列出来
        // （容器文件自带 ID 和包表，不走这条兜底）。
        if (packed == null && looksLikeUpdate(f)) {
            notes.add("- 跳过更新包 | ${f.absolutePath}")
            counters.skip("更新包")
            return null
        }
        var name = cleanName(raw, f.name)
        // 例：`Roms/二代/咚奇刚 焦力全开/x.nup`——用户建的文件夹名就是游戏名，里面的文件
        // 通常只是目录标记；根目录下一级（如 `Roms/一代`）是分类而不是游戏标题。
        if (!folder && depth >= 2) {
            val parent = f.parentFile?.name
            if (parent != null && TITLE_ID.find(parent) == null && !isStructural(parent)) {
                val pn = cleanName(parent, parent)
                if (pn.length >= 2) name = pn
            }
        }
        // A name that came out as a language tag ("简繁中文") says nothing; the dump's own title does.
        val alt = packed?.name
        // 1.0.286：容器元数据里的标题优先（NACP 按系统语言取槽：中文系统有中文名就中文，
        // 没有就英文，跟系统语言偏好一致）；文件夹/文件名只在读不出元数据时兜底。
        val metaName = alt?.trim()?.takeIf { it.length >= 2 }
        if (metaName != null) name = metaName
        else if (alt != null && (name.length < 2 || isLanguageTag(name))) name = alt
        // 手动导入的游戏（改过名的 NSP/XCI 或转储文件夹）文件名里没有标题 ID 时，
        // 从内置的名称索引补全，方便后续按标题 ID 匹配封面。
        if (tid == null) tid = TitleIds.resolve(assets, name)
        // 文件名/目录名只有 16 位标题 ID（或名字读不出来）时，反向查表补成可读游戏名。
        if (metaName == null && tid != null) {
            val bareId = TitleIds.looksLikeTitleId(name) ||
                name.replace(" ", "").replace("_", "").replace("-", "").equals(tid, true)
            if (bareId || name.length < 2 || isLanguageTag(name)) {
                TitleIds.nameFor(assets, tid)?.let { name = it }
            }
        }
        return GameEntry(
            path = f.absolutePath,
            name = name,
            titleId = tid?.uppercase(Locale.ROOT),
            host = Host.guess(tid) ?: Host.BANANA,
            isFolder = folder,
            sizeBytes = if (folder) 0 else f.length(),
            format = format,
            iconPath = packed?.let { saveIcon(iconDir, it.titleId, it.icon, it.iconExt) },
            // 1.0.286：优先元数据里的展示版本（NUP record 4，如 16.0.2 / 1.9.0）。
            version = packed?.versionText,
            publisher = packed?.publisher,
            addonCount = packed?.addonCount ?: 0,
            altName = alt,
        )
    }

    /** Writes the icon the dump carries to app storage once, so the tile can just load a file. */
    private fun saveIcon(dir: File?, titleId: String, bytes: ByteArray?, ext: String): String? {
        if (dir == null || bytes == null) return null
        val out = File(dir, titleId.lowercase(Locale.ROOT) + "." + ext)
        if (out.isFile && out.length() == bytes.size.toLong()) return out.absolutePath
        return try {
            dir.mkdirs()
            val tmp = File(dir, out.name + ".tmp")
            tmp.writeBytes(bytes)
            if (tmp.renameTo(out) || tmp.copyTo(out, overwrite = true).let { tmp.delete(); true }) {
                out.absolutePath
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun isLanguageTag(s: String): Boolean {        val t = s.trim()
        return t in setOf("简繁中文", "繁体中文", "简体中文", "中文", "日文", "英文", "多语言") ||
                t.matches(Regex("(?i)(zh|en|ja|ko|fr|de|es|it|ru|pt)[-_][A-Za-z]{2,4}"))
    }

    /**
     * `[0100…]`, `[v0]`, `[UPD]` are catalogue noise and go; a bracket that carries a real word
     * (`[整合包v6.9.42]`) keeps it, because a dump folder often has nothing else.
     */
    private fun cleanName(raw: String, fallback: String): String {
        val keep = StringBuilder()
        Regex("\\[([^\\]]*)]").findAll(raw).forEach { m ->
            val inner = m.groupValues[1].trim()
            val noise = TITLE_ID.containsMatchIn(inner) ||
                    inner.matches(Regex("(?i)v\\d+.*")) ||
                    inner.uppercase(Locale.ROOT) in setOf("UPD", "DLC", "BASE", "NSP", "XCI", "NUP")
            if (!noise && inner.isNotEmpty()) keep.append(' ').append(inner)
        }
        var s = raw.replace(Regex("\\[[^\\]]*]"), " ")
        s = (s + keep.toString())
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim(' ', '-', '.', '【', '】')
        if (s.length < 2) {
            s = fallback.substringBeforeLast('.').trim()
        }
        return s.ifEmpty { fallback }
    }

    private fun norm(s: String): String = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    /** Folder names that say where a file sits, not what it is. */
    private fun isStructural(name: String): Boolean = name.lowercase(Locale.ROOT).trim() in setOf(
        "base", "romfs", "exefs", "updates", "dlc", "update", "rom", "roms", "nsp", "xci", "nup",
        "本体", "更新", "升级档", "dlc内容", "xci本体", "nsp本体", "游戏本体"
    )

    private fun dedupe(list: List<GameEntry>, overrides: Map<String, String>, installed: List<Host>): List<GameEntry> {
        // a title ID known from one copy of a game belongs to its other copies too
        val byName = list.filter { it.titleId != null }.associateBy { norm(it.name) }
        val merged = list.map { e ->
            if (e.titleId != null) e else byName[norm(e.name)]?.let {
                e.copy(
                    titleId = it.titleId,
                    host = Host.defaultFor(e.path, it.titleId, e.format, installed),
                )
            } ?: e
        }
        val best = LinkedHashMap<String, GameEntry>()
        for (e in merged) {
            val id = e.titleId ?: norm(e.name).ifEmpty { e.path }
            val prev = best[id]
            if (prev == null) {
                best[id] = e
            } else {
                // 优先级链：同一游戏多形态并存时 本体 > 压缩 > .nup > .nx（与装了什么宿主无关）；
                // 其次带图标的胜出，然后真文件胜过空壳文件夹，最后大文件胜出。
                val take = if (prev.format != e.format) {
                    e.format.rank < prev.format.rank
                } else if ((prev.iconPath == null) != (e.iconPath == null)) {
                    // one copy read its icon out of the dump and the other did not: show the picture
                    e.iconPath != null
                } else {
                    (!e.isFolder && prev.isFolder) || (e.isFolder == prev.isFolder && e.sizeBytes > prev.sizeBytes)
                }
                if (take) best[id] = e
            }
        }
        return best.values.map { e ->
            val o = overrides[e.key]
            val host = o?.let { Host.ofOrNull(it) }
            if (host != null) e.copy(host = host)
            else e.copy(host = Host.defaultFor(e.path, e.titleId, e.format, installed))
        }
    }

    /** 一次扫描内部的采样计数；只在 [scan] 的调用链里传递，不跨扫描共享。 */
    private class Counters {
        var filesSeen = 0
            private set
        private val skipped = LinkedHashMap<String, Int>()

        fun seen() {
            filesSeen++
        }

        fun skip(key: String, n: Int = 1) {
            skipped[key] = (skipped[key] ?: 0) + n
        }

        fun snapshot(): Map<String, Int> = LinkedHashMap(skipped)
    }
}
