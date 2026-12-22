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
 * `/storage/emulated/0/Android/data/<pkg>/files/saves/<标题ID>/`（旁边还有 `<标题ID>.work`）。
 *
 * 备份把这两个目录打成 zip 放到 `/storage/emulated/0/DroidHandSaves/<标题ID>-<时间>.zip`；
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

    fun size(host: Host, tid: String): Long = dirsFor(host, tid).sumOf { dirSize(it.second) }

    fun sizeText(bytes: Long): String = when {
        bytes <= 0L -> "无存档"
        bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", bytes / 1024f / 1024f / 1024f)
        bytes >= 1024L * 1024 -> String.format(Locale.US, "%.2f MB", bytes / 1024f / 1024f)
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
        else -> "$bytes B"
    }

    fun latestBackup(tid: String?): File? {
        val id = tid?.uppercase()?.takeIf { it.isNotBlank() } ?: return null
        val d = File(BACKUP_DIR)
        if (!d.isDirectory) return null
        return try {
            d.listFiles { f -> f.isFile && f.name.startsWith("$id-") && f.name.endsWith(".zip") }
                ?.maxByOrNull { it.lastModified() }
        } catch (_: Exception) {
            null
        }
    }

    /** 备份该游戏存档到 DroidHandSaves；返回 (成功?, 提示文案)。 */
    fun backup(host: Host, tid: String?): Pair<Boolean, String> {
        val id = tid?.uppercase()?.takeIf { it.isNotBlank() } ?: return false to "这个游戏没有标题 ID，无法定位存档"
        val dirs = dirsFor(host, id)
        if (dirs.isEmpty()) return false to "没有找到 ${host.label} 的存档"
        val outDir = File(BACKUP_DIR)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val target = File(outDir, "$id-$stamp.zip")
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
        val zipFile = latestBackup(id) ?: return false to "DroidHandSaves 里没有这个游戏的备份"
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