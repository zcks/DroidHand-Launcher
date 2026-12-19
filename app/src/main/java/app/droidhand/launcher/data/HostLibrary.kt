package app.droidhand.launcher.data

import java.io.File

/**
 * 自动读取原生宿主（Peanuts / Banana）已准备好的游戏（只用来看“这个游戏 build 好没有”）。
 *
 * 只读宿主 external files 目录里本来就可读的痕迹，不碰宿主私有数据库、不改宿主：
 *  - `readiness-<TID>.txt`：宿主启动自检报告（READY），头几行有 `Game: <名字> <TID>`；
 *  - `packs/<TID>/`：宿主为这个游戏生成过运行包（READY）；
 *  - `build-logs/<TID>.log`：构建日志（READY）；
 *  - `saves/<TID>/`、`temp/<TID>/`、`logs/`、`reports/`：只用来补游戏名，不代表准备好
 *    （否则删掉的游戏会留下“幽灵卡片”）。
 *
 * 不再生成“宿主库条目”：不在规定扫描目录里的游戏一律不显示。
 */
object HostLibrary {
    private val TID = Regex("[0-9a-fA-F]{16}")
    private val GAME_LINE = Regex("""Game:\s*(.+?)\s+([0-9a-fA-F]{16})\b""")

    fun collect(hosts: List<Host>): List<Pair<Host, FrontendExport.Item>> {
        if (hosts.isEmpty()) return emptyList()
        val storages = LinkedHashSet<String>()
        storages.add("/storage/emulated/0")
        storages.add("/sdcard")
        try {
            File("/storage").listFiles()?.forEach { f ->
                val n = f.name
                if (f.isDirectory && n != "emulated" && n != "self" && n != "sdcard") storages.add(f.absolutePath)
            }
        } catch (_: Exception) {
        }

        val out = ArrayList<Pair<Host, FrontendExport.Item>>()
        val rooted = RootCapability.available()
        for (h in hosts) {
            if (h.family != Family.NATIVE) continue
            val found = LinkedHashMap<String, MutableItem>()
            var readable = false
            for (pkg in h.packages) {
                for (storage in storages) {
                    val files = File(storage, "Android/data/$pkg/files")
                    if (files.isDirectory && runCatching { files.listFiles() }.getOrNull() != null) {
                        readable = true
                        scanHostDir(files, found)
                    }
                }
            }
            // Android 11+ 普通应用（包括有 MANAGE_EXTERNAL_STORAGE 的）读不到别的应用的
            // Android/data：listFiles() 可能返回 null，也可能返回空数组（FUSE 过滤掉子项），
            // 有时只列得出 saves/temp 却列不出 packs/readiness；所以只要 root 可用，且还没
            // 拿到任何 READY 条目，就用 root 只读兜底再扫一遍 packs/readiness/build-logs。
            if (rooted && (!readable || found.values.none { it.state == FrontendExport.State.READY })) {
                rootScanHost(h, storages, found)
            }
            for ((tid, it) in found) {
                out.add(
                    h to FrontendExport.Item(
                        titleId = tid,
                        name = it.name,
                        state = it.state,
                        host = h,
                    )
                )
            }
        }
        return out
    }

    /**
     * 用 root 只读列原生宿主的 external files 目录：
     * 只取 packs/<TID>/、readiness-<TID>.txt、build-logs/<TID>.log（且日志末段显示 ready）三条准备痕迹。
     */
    private fun rootScanHost(host: Host, storages: Collection<String>, found: LinkedHashMap<String, MutableItem>) {
        val dirs = ArrayList<String>()
        for (pkg in host.packages) for (storage in storages) {
            val d = "$storage/Android/data/$pkg/files"
            if (d !in dirs) dirs.add(d)
        }
        if (dirs.isEmpty()) return
        val script = buildString {
            for (d in dirs) {
                // 目录名是包名/存储路径，不含引号与空格，直接用双引号包裹即可。
                // 注意：这里是顶层脚本，不能用 continue（sh 里循环外的 continue 会直接报错退出）。
                append("D=\"$d\"; if [ -d \"\$D\" ]; then\n")
                append("for x in \"\$D\"/packs/*/; do [ -d \"\$x\" ] && echo \"P:\$(basename \"\$x\")\"; done 2>/dev/null\n")
                append("for x in \"\$D\"/readiness-*.txt; do [ -f \"\$x\" ] && echo \"R:\$(basename \"\$x\")\"; done 2>/dev/null\n")
                append("for x in \"\$D\"/build-logs/*.log; do [ -f \"\$x\" ] || continue; tail -c 4096 \"\$x\" 2>/dev/null | grep -qE '\\[end\\] ready|is ready to play' && echo \"L:\$(basename \"\$x\")\"; done 2>/dev/null\n")
                append("fi\n")
            }
        }
        val res = SessionGuard.suOut(script, 8_000L) ?: return
        fun put(tid: String, ready: Boolean) {
            val t = tid.uppercase()
            if (!TID.matches(t)) return
            val cur = found[t] ?: MutableItem().also { found[t] = it }
            if (ready) cur.state = FrontendExport.State.READY
        }
        for (line in res.lineSequence()) {
            val s = line.trim()
            when {
                s.startsWith("P:") -> TID.find(s.removePrefix("P:"))?.value?.let { put(it, true) }
                s.startsWith("R:") -> {
                    val n = s.removePrefix("R:")
                    if (n.startsWith("readiness-") && n.endsWith(".txt")) {
                        TID.find(n)?.value?.let { put(it, true) }
                    }
                }
                s.startsWith("L:") -> {
                    val n = s.removePrefix("L:")
                    if (n.endsWith(".log")) TID.find(n)?.value?.let { put(it, true) }
                }
            }
        }
    }

    private class MutableItem(
        var name: String? = null,
        var state: FrontendExport.State = FrontendExport.State.UNKNOWN,
    )

    private fun scanHostDir(files: File, found: LinkedHashMap<String, MutableItem>) {
        fun put(tid: String, name: String? = null, ready: Boolean = false) {
            val t = tid.uppercase()
            if (!TID.matches(t)) return
            val cur = found[t] ?: MutableItem().also { found[t] = it }
            if (name != null && cur.name == null) cur.name = name
            if (ready) cur.state = FrontendExport.State.READY
        }
        // 1) readiness-<TID>.txt（含游戏名，是宿主跑过启动自检的标题 → 已准备）
        try {
            files.listFiles()?.forEach { f ->
                val n = f.name
                if (n.startsWith("readiness-") && n.endsWith(".txt")) {
                    val tid = TID.find(n.removePrefix("readiness-"))?.value ?: return@forEach
                    var name: String? = null
                    try {
                        val text = f.readText().take(4096)
                        GAME_LINE.find(text)?.let { m ->
                            name = m.groupValues[1].trim().takeIf { it.isNotEmpty() }
                        }
                    } catch (_: Exception) {
                    }
                    put(tid, name, ready = true)
                }
            }
        } catch (_: Exception) {
        }
        // 2) packs/<TID>/（运行包 → 已准备）
        subdirs(files, "packs") { TID.matches(it) }.forEach { put(it, ready = true) }
        // 3) build-logs/<TID>.log：只有构建成功（日志末尾有 [end] ready / ready to play）才算已准备，
        //    失败或还在构建中的日志不算（1.0.293）。
        try {
            val bl = File(files, "build-logs")
            if (bl.isDirectory) bl.listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".log") && buildLogReady(f)) {
                    TID.find(f.name)?.value?.let { put(it, ready = true) }
                }
            }
        } catch (_: Exception) {
        }
        // 以下只补名字，不代表 prepared（避免幽灵卡片）：
        // 4) saves/<TID>/
        subdirs(files, "saves") { TID.matches(it.removeSuffix(".work")) }
            .forEach { put(it.removeSuffix(".work")) }
        // 5) temp/<TID>/
        subdirs(files, "temp") { TID.matches(it) }.forEach { put(it) }
        // 6) logs/<TID>-<时间>.log
        try {
            val lg = File(files, "logs")
            if (lg.isDirectory) lg.listFiles()?.forEach { f ->
                val n = f.name
                TID.find(n)?.value?.let { tid -> if (n.startsWith(tid, true)) put(tid) }
            }
        } catch (_: Exception) {
        }
        // 7) reports/*<TID>*
        try {
            val rp = File(files, "reports")
            if (rp.isDirectory) rp.listFiles()?.forEach { f ->
                TID.find(f.name)?.value?.let { put(it) }
            }
        } catch (_: Exception) {
        }
    }

    private fun buildLogReady(f: File): Boolean = try {
        val len = f.length()
        if (len <= 0L) false else {
            java.io.RandomAccessFile(f, "r").use { raf ->
                val start = maxOf(0L, len - 4096L)
                raf.seek(start)
                val buf = ByteArray((len - start).toInt())
                raf.readFully(buf)
                val tail = String(buf, Charsets.UTF_8)
                tail.contains("[end] ready") || tail.contains("is ready to play")
            }
        }
    } catch (_: Exception) {
        false
    }

    private fun subdirs(parent: File, child: String, accept: (String) -> Boolean): List<String> {
        val d = File(parent, child)
        if (!d.isDirectory) return emptyList()
        return try {
            d.listFiles()?.filter { it.isDirectory && accept(it.name) }?.map { it.name } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }
}
