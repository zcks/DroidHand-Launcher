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
 * 还原取该标题最新的一份备份解压回 saves 目录（先清掉现有存档，由界面二次确认）。
 */
object SaveBackup {
    const val BACKUP_DIR = "/storage/emulated/0/DroidHandSaves"

    private fun storages(): List<String> {
        val out = LinkedHashSet<String>()
        out.add("/storage/emulated/0")
        out.add("/sdcard")
        try {
            File("/storage").listFiles()?.forEach { f ->
                val n = f.name
                if (f.isDirectory && n != "emulated" && n != "self" && n != "sdcard") out.add(f.absolutePath)
            }
        } catch (_: Exception) {
        }
        return out.toList()
    }

    private fun savesRoots(host: Host): List<File> {
        val out = ArrayList<File>()
        for (pkg in host.packages) {
            for (st in storages()) {
                val d = File(st, "Android/data/$pkg/files/saves")
                if (d.isDirectory && d !in out) out.add(d)
            }
        }
        return out
    }

    private fun dirsFor(host: Host, tid: String): List<Pair<File, File>> {
        val out = ArrayList<Pair<File, File>>()
        for (root in savesRoots(host)) {
            for (name in listOf(tid, "$tid.work")) {
                val d = File(root, name)
                if (d.isDirectory) out.add(root to d)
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
        try {
            if (!outDir.isDirectory) outDir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val target = File(outDir, "$id-$stamp.zip")
            ZipOutputStream(target.outputStream().buffered()).use { zip ->
                for ((root, dir) in dirs) {
                    dir.walkTopDown().forEach { f ->
                        if (f.isFile) {
                            val rel = f.relativeTo(root).path.replace('\\', '/')
                            zip.putNextEntry(ZipEntry(rel))
                            f.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }
                }
            }
            val mb = sizeText(dirs.sumOf { dirSize(it.second) })
            return true to "已备份（$mb）：$BACKUP_DIR/${target.name}"
        } catch (e: Exception) {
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
        try {
            // 先清掉现有存档（主目录与 .work）
            for (name in listOf(id, "$id.work")) {
                val d = File(base, name)
                if (d.exists()) d.deleteRecursively()
            }
            val basePath = base.canonicalPath
            ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name
                    if (name.contains("..") || name.startsWith("/")) continue
                    val dest = File(base, name)
                    if (!dest.canonicalPath.startsWith(basePath + File.separator)) continue
                    if (e.isDirectory) {
                        dest.mkdirs()
                    } else {
                        dest.parentFile?.mkdirs()
                        dest.outputStream().use { zip.copyTo(it) }
                    }
                    zip.closeEntry()
                }
            }
            return true to "已从 ${zipFile.name} 还原存档"
        } catch (e: Exception) {
            return false to "还原失败：${e.message ?: e.javaClass.simpleName}"
        }
    }
}
