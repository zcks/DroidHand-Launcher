package app.droidhand.launcher.data

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 存档备份/还原：Peanuts / Banana 的存档放在
 * `/storage/emulated/0/Android/data/<pkg>/files/saves/<标题ID>/`（旁边还有 `<标题ID>.work`）；
 * Eden 的存档放在 `/storage/emulated/0/Android/data/<pkg>/files/nand/user/save/<用户ID>/<标题ID>/`
 * 与 `.../files/nand/system/save/<标题ID>/`（标题 ID 大小写不敏感）。
 *
 * 备份把存档目录打成 zip 放到 `/storage/emulated/0/DroidHandSaves/<标题ID>-<时间>.zip`
 * （Eden 条目相对 `files/`，如 `nand/user/save/<用户ID>/<标题ID>/...`）；
 * 还原取该标题最新的一份备份先校验并解压到临时目录，确认有效后才替换现有存档
 * （由界面二次确认）。
 */
object SaveBackup {
    const val BACKUP_DIR = "/storage/emulated/0/DroidHandSaves"
    private const val MAX_RESTORE_BYTES = 4L * 1024 * 1024 * 1024

    private fun storages(): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        fun add(path: String) {
            val f = File(path)
            val key = try {
                f.canonicalPath
            } catch (_: Exception) {
                f.absolutePath
            }
            if (seen.add(key)) out.add(path)
        }
        add("/storage/emulated/0")
        add("/sdcard")
        try {
            File("/storage").listFiles()?.forEach { f ->
                val n = f.name
                if (f.isDirectory && n != "emulated" && n != "self" && n != "sdcard") add(f.absolutePath)
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun savesRoots(host: Host): List<File> {
        val out = ArrayList<File>()
        val seen = HashSet<String>()
        for (pkg in host.packages) {
            for (st in storages()) {
                val d = File(st, "Android/data/$pkg/files/saves")
                val key = try {
                    d.canonicalPath
                } catch (_: Exception) {
                    d.absolutePath
                }
                if (d.isDirectory && seen.add(key)) out.add(d)
            }
        }
        return out
    }

    private fun dirsFor(host: Host, tid: String): List<Pair<File, File>> {
        val out = ArrayList<Pair<File, File>>()
        val seen = HashSet<String>()
        for (root in savesRoots(host)) {
            for (name in listOf(tid, "$tid.work")) {
                val d = File(root, name)
                val key = try {
                    d.canonicalPath
                } catch (_: Exception) {
                    d.absolutePath
                }
                if (d.isDirectory && seen.add(key)) out.add(root to d)
            }
        }
        return out
    }

    private fun dirSize(f: File): Long {
        var total = 0L
        try {
            f.walkTopDown().forEach { if (it.isFile) total += it.length() }
        } catch (_: Exception) {
        }
        return total
    }

    // ---- Eden：nand/user/save/<uid>/<TID> 与 nand/system/save/<TID> ----

    private fun isEden(host: Host): Boolean = host.id == Host.EDEN.id

    private fun pathKey(f: File): String = try {
        f.canonicalPath
    } catch (_: Exception) {
        f.absolutePath
    }

    /** 各宿主包名对应且已存在的 `files` 根（Eden 存档在其下的 `nand/...`）。 */
    private fun edenFilesRoots(host: Host): List<File> {
        val out = ArrayList<File>()
        val seen = HashSet<String>()
        for (pkg in host.packages) {
            for (st in storages()) {
                val d = File(st, "Android/data/$pkg/files")
                if (d.isDirectory && seen.add(pathKey(d))) out.add(d)
            }
        }
        return out
    }

    /** 在 Eden 的 `nand/user/save` 或 `nand/system/save` 下递归找名为标题 ID 的存档目录（层级因 Eden 版本不同可能不同）。 */
    private fun findTidDirs(start: File, tid: String, depth: Int = 0): List<File> {
        val out = ArrayList<File>()
        if (!start.isDirectory || depth > 6) return out
        try {
            start.listFiles()?.forEach { f ->
                if (f.isDirectory) {
                    if (f.name.equals(tid, ignoreCase = true)) out.add(f)
                    else out.addAll(findTidDirs(f, tid, depth + 1))
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    /** 某个 `files` 根下属于该标题 ID 的 Eden 存档目录（user/save 与 system/save 下所有层级，大小写不敏感）。 */
    private fun edenMatchesInRoot(root: File, tid: String): List<File> {
        val out = ArrayList<File>()
        out.addAll(findTidDirs(File(root, "nand/user/save"), tid))
        out.addAll(findTidDirs(File(root, "nand/system/save"), tid))
        return out
    }

    /** Eden 存档目录（`root` 为 `files` 根，便于备份时以它为基准算相对路径）。 */
    private fun edenDirsFor(host: Host, tid: String): List<Pair<File, File>> {
        val out = ArrayList<Pair<File, File>>()
        val seen = HashSet<String>()
        for (root in edenFilesRoots(host)) {
            for (d in edenMatchesInRoot(root, tid)) {
                if (seen.add(pathKey(d))) out.add(root to d)
            }
        }
        return out
    }

    /** 是否为 Eden 存档目录相对 `files` 根的路径（目录本身以标题 ID 结尾，位于 user/save 或 system/save 下）。 */
    private fun edenOwnerRel(rel: String, tid: String): Boolean {
        val p = rel.split('/')
        if (p.any { it.isEmpty() || it == "." || it == ".." }) return false
        val prefixOk = p.size >= 4 && p[0] == "nand" && p[2] == "save" && (p[1] == "user" || p[1] == "system")
        val minDepth = if (p.getOrNull(1) == "user") 5 else 4
        return prefixOk && p.size >= minDepth && p.last().equals(tid, ignoreCase = true)
    }

    /** zip 条目是否允许解压：落在当前标题的 Eden 存档目录下（user/save 或 system/save，任意中间层级），拒绝非法路径与其它标题。 */
    private fun edenEntryAllowed(rel: String, tid: String): Boolean {
        val p = rel.split('/')
        if (p.any { it.isEmpty() || it == "." || it == ".." }) return false
        if (p.size < 4 || p[0] != "nand" || p[2] != "save" || (p[1] != "user" && p[1] != "system")) return false
        return p.drop(3).any { it.equals(tid, ignoreCase = true) }
    }

    fun size(host: Host, tid: String): Long =
        if (isEden(host)) {
            edenDirsFor(host, tid.uppercase()).sumOf { dirSize(it.second) }
        } else {
            dirsFor(host, tid).sumOf { dirSize(it.second) }
        }

    fun sizeText(bytes: Long): String = when {
        bytes <= 0L -> "无存档"
        bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", bytes / 1024f / 1024f / 1024f)
        bytes >= 1024L * 1024 -> String.format(Locale.US, "%.2f MB", bytes / 1024f / 1024f)
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
        else -> "$bytes B"
    }

    /** 新格式备份文件名：`<hostId>--<TID>-<时间>.zip`；旧格式 `<TID>-<时间>.zip` 仍可兜底读取。 */
    private fun backupPrefix(host: Host, id: String): String = "${host.id.lowercase(Locale.ROOT)}--$id-"

    fun latestBackup(host: Host?, tid: String?): File? {
        val id = tid?.uppercase()?.takeIf { it.isNotBlank() } ?: return null
        val d = File(BACKUP_DIR)
        if (!d.isDirectory) return null
        return try {
            val all = d.listFiles { f -> f.isFile && f.name.endsWith(".zip") } ?: return null
            val typed = if (host != null) {
                val prefix = backupPrefix(host, id)
                all.filter { it.name.startsWith(prefix) }
            } else {
                emptyList()
            }
            // 有带宿主标记的新备份就只用新备份；没有时兼容旧版未带宿主的备份。
            val pool = typed.ifEmpty {
                all.filter { it.name.startsWith("$id-") }
            }
            pool.maxByOrNull { it.lastModified() }
        } catch (_: Exception) {
            null
        }
    }

    /** 备份该游戏存档到 DroidHandSaves；返回 (成功?, 提示文案)。 */
    fun backup(host: Host, tid: String?): Pair<Boolean, String> {
        val id = tid?.uppercase()?.takeIf { it.isNotBlank() } ?: return false to "这个游戏没有标题 ID，无法定位存档"
        val dirs = if (isEden(host)) edenDirsFor(host, id) else dirsFor(host, id)
        if (dirs.isEmpty()) return false to "没有找到 ${host.label} 的存档"
        val outDir = File(BACKUP_DIR)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val target = File(outDir, "${backupPrefix(host, id)}$stamp.zip")
        val tmp = File(outDir, "${target.name}.tmp")
        try {
            if (!outDir.isDirectory) outDir.mkdirs()
            ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
                val added = HashSet<String>()
                for ((root, dir) in dirs) {
                    dir.walkTopDown().forEach { f ->
                        if (f.isFile) {
                            val rel = f.relativeTo(root).path.replace('\\', '/')
                            // 同一路径只写一次，避免重复 entry 让 ZipOutputStream 抛异常。
                            if (added.add(rel)) {
                                zip.putNextEntry(ZipEntry(rel))
                                f.inputStream().use { it.copyTo(zip) }
                                zip.closeEntry()
                            }
                        }
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return false to "备份失败：无法写入存档备份文件"
            }
            val mb = sizeText(dirs.sumOf { dirSize(it.second) })
            return true to "已备份（$mb）：$BACKUP_DIR/${target.name}"
        } catch (e: Exception) {
            tmp.delete()
            return false to "备份失败：${e.message ?: e.javaClass.simpleName}"
        }
    }

    /** 用 DroidHandSaves 里该游戏最新的一份备份覆盖现有存档；返回 (成功?, 提示文案)。 */
    fun restoreLatest(host: Host, tid: String?): Pair<Boolean, String> {
        val id = tid?.uppercase()?.takeIf { it.isNotBlank() } ?: return false to "这个游戏没有标题 ID"
        if (isEden(host)) return restoreLatestEden(host, id)
        val zipFile = latestBackup(host, id) ?: return false to "DroidHandSaves 里没有这个游戏的备份"
        val roots = savesRoots(host)
        val base: File = roots.firstOrNull() ?: run {
            val pkg = host.packages.firstOrNull() ?: return false to "未知宿主"
            File("/storage/emulated/0/Android/data/$pkg/files/saves").also {
                try {
                    it.mkdirs()
                } catch (_: Exception) {
                }
            }
        }
        if (!base.isDirectory) return false to "打不开存档目录"
        val tag = System.nanoTime()
        val staging = File(base, ".restore-$id-$tag")
        val old = File(base, ".old-$id-$tag")
        val movedOld = ArrayList<Pair<File, File>>()
        val movedNew = ArrayList<Pair<File, File>>()
        var committed = false
        try {
            if (!staging.mkdirs()) return false to "还原失败：无法创建临时目录"
            val stagingPath = staging.canonicalPath
            var files = 0
            var entries = 0
            var totalBytes = 0L
            ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name.replace('\\', '/')
                    if (name.contains("..") || name.startsWith("/")) continue
                    val first = name.split('/').firstOrNull() ?: continue
                    // 只接受属于当前标题的条目，防止坏包/伪造包写进别的游戏目录。
                    if (first != id && first != "$id.work") continue
                    val dest = File(staging, name)
                    if (!dest.canonicalPath.startsWith(stagingPath + File.separator)) continue
                    if (e.isDirectory) {
                        dest.mkdirs()
                    } else {
                        dest.parentFile?.mkdirs()
                        dest.outputStream().use { out ->
                            val buf = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val n = zip.read(buf)
                                if (n < 0) break
                                totalBytes += n
                                if (totalBytes > MAX_RESTORE_BYTES) throw IllegalArgumentException("备份包过大")
                                out.write(buf, 0, n)
                            }
                        }
                        files++
                    }
                    entries++
                    zip.closeEntry()
                }
            }
            if (entries == 0 || files == 0) {
                return false to "还原失败：备份包为空或损坏，现有存档未改动"
            }

            if (!old.mkdirs()) return false to "还原失败：无法创建临时目录"
            // 先把现有存档挪到一边，成功后再删；任何一步失败都尝试挪回去。
            for (name in listOf(id, "$id.work")) {
                val d = File(base, name)
                if (d.exists()) {
                    val dest = File(old, name)
                    if (!d.renameTo(dest)) {
                        rollbackMoves(movedNew, movedOld)
                        return false to "还原失败：无法移走现有存档"
                    }
                    movedOld.add(d to dest)
                }
            }
            var failed = false
            staging.listFiles()?.forEach { f ->
                val dest = File(base, f.name)
                if (dest.exists() || !f.renameTo(dest)) {
                    failed = true
                } else {
                    movedNew.add(f to dest)
                }
            }
            if (failed) {
                rollbackMoves(movedNew, movedOld)
                return false to "还原失败：无法写入存档目录，现有存档已保留"
            }
            committed = true
            old.deleteRecursively()
            return true to "已从 ${zipFile.name} 还原存档"
        } catch (e: Exception) {
            rollbackMoves(movedNew, movedOld)
            return false to "还原失败：${e.message ?: e.javaClass.simpleName}"
        } finally {
            staging.deleteRecursively()
            if (committed) old.deleteRecursively()
        }
    }

    /** Eden 存档还原：条目路径相对 `files/`，基准根优先已存在存档的根。 */
    private fun restoreLatestEden(host: Host, id: String): Pair<Boolean, String> {
        val zipFile = latestBackup(host, id) ?: return false to "DroidHandSaves 里没有这个游戏的备份"
        val existing = edenDirsFor(host, id)
        val filesRoots = edenFilesRoots(host)
        val base: File = existing.firstOrNull()?.first
            ?: filesRoots.firstOrNull { File(it, "nand").isDirectory }
            ?: filesRoots.firstOrNull()
            ?: run {
                val pkg = host.packages.firstOrNull() ?: return false to "未知宿主"
                File(storages().first(), "Android/data/$pkg/files")
            }
        try {
            File(base, "nand").mkdirs()
        } catch (_: Exception) {
        }
        if (!base.isDirectory) return false to "打不开存档目录"
        val tag = System.nanoTime()
        val staging = File(base, ".restore-$id-$tag")
        val old = File(base, ".old-$id-$tag")
        val movedOld = ArrayList<Pair<File, File>>()
        val movedNew = ArrayList<Pair<File, File>>()
        var committed = false
        try {
            if (!staging.mkdirs()) return false to "还原失败：无法创建临时目录"
            val stagingPath = staging.canonicalPath
            var files = 0
            var entries = 0
            var totalBytes = 0L
            ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name.replace('\\', '/')
                    if (name.contains("..") || name.startsWith("/")) continue
                    val rel = name.trimEnd('/')
                    // 只接受 nand/user/save/<uid>/<TID>/... 与 nand/system/save/<TID>/... 且属于当前标题的条目。
                    if (!edenEntryAllowed(rel, id)) continue
                    val dest = File(staging, rel)
                    if (!dest.canonicalPath.startsWith(stagingPath + File.separator)) continue
                    if (e.isDirectory) {
                        dest.mkdirs()
                    } else {
                        dest.parentFile?.mkdirs()
                        dest.outputStream().use { out ->
                            val buf = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val n = zip.read(buf)
                                if (n < 0) break
                                totalBytes += n
                                if (totalBytes > MAX_RESTORE_BYTES) throw IllegalArgumentException("备份包过大")
                                out.write(buf, 0, n)
                            }
                        }
                        files++
                    }
                    entries++
                    zip.closeEntry()
                }
            }
            if (entries == 0 || files == 0) {
                return false to "还原失败：备份包为空或损坏，现有存档未改动"
            }
            val staged = ArrayList<File>()
            staging.walkTopDown().forEach { f ->
                if (f != staging && f.isDirectory) {
                    val rel = f.relativeTo(staging).path.replace('\\', '/')
                    if (edenOwnerRel(rel, id)) staged.add(f)
                }
            }
            if (staged.isEmpty()) return false to "还原失败：备份包为空或损坏，现有存档未改动"

            if (!old.mkdirs()) return false to "还原失败：无法创建临时目录"
            // 先把基准根下现有匹配目录挪到一边，成功后再删；任何一步失败都尝试挪回去。
            for (d in edenMatchesInRoot(base, id)) {
                val rel = d.relativeTo(base).path.replace('\\', '/')
                val dest = File(old, rel)
                dest.parentFile?.mkdirs()
                if (!d.renameTo(dest)) {
                    rollbackMoves(movedNew, movedOld)
                    return false to "还原失败：无法移走现有存档"
                }
                movedOld.add(d to dest)
            }
            var failed = false
            for (f in staged) {
                val rel = f.relativeTo(staging).path.replace('\\', '/')
                val dest = File(base, rel)
                dest.parentFile?.mkdirs()
                if (dest.exists() || !f.renameTo(dest)) {
                    failed = true
                } else {
                    movedNew.add(f to dest)
                }
            }
            if (failed) {
                rollbackMoves(movedNew, movedOld)
                return false to "还原失败：无法写入存档目录，现有存档已保留"
            }
            committed = true
            old.deleteRecursively()
            return true to "已从 ${zipFile.name} 还原存档"
        } catch (e: Exception) {
            rollbackMoves(movedNew, movedOld)
            return false to "还原失败：${e.message ?: e.javaClass.simpleName}"
        } finally {
            staging.deleteRecursively()
            if (committed) old.deleteRecursively()
        }
    }

    private fun rollbackMoves(
        movedNew: List<Pair<File, File>>,
        movedOld: List<Pair<File, File>>,
    ) {
        for ((src, dst) in movedNew.asReversed()) {
            runCatching { if (dst.exists()) dst.renameTo(src) }
        }
        for ((orig, saved) in movedOld.asReversed()) {
            runCatching { if (saved.exists() && !orig.exists()) saved.renameTo(orig) }
        }
    }
}