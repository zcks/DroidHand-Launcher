package app.droidhand.launcher.data

import android.content.Context
import android.os.StatFs
import java.io.File
import java.nio.file.Files
import java.util.Locale

/** 存储面板的一行：key 决定 [StorageUsage.clear] 清哪一处；bytes 是这一行统计到的字节数。 */
data class StorageItem(
    val key: String,
    val title: String,
    val detail: String,
    val bytes: Long,
    val clearable: Boolean,
)

/** 存储与数据面板的一屏数据；items 固定 6 行（covers / steamart / icons / logs / roms / app）。 */
data class StorageReport(
    val totalBytes: Long,
    val freeBytes: Long,
    val appBytes: Long,
    val romBytes: Long,
    val romCount: Int,
    val items: List<StorageItem>,
)

/**
 * 存储占用统计与缓存清理。
 *
 * 只读与删除都限定在 filesDir / cacheDir / getExternalFilesDir 之内，且不跟随符号链接；
 * 清理只删各缓存目录里的常规文件（保留目录本身，下次联网/扫描会重建），
 * 绝不碰 filesDir/covers（用户手动设置的封面）和 filesDir 里的其它数据。
 */
object StorageUsage {
    /** 一次遍历同时拿到文件数与字节和。 */
    private data class Tally(val count: Int, val bytes: Long)

    /** 统计目录下的常规文件：递归子目录、跳过符号链接，异常吞掉。 */
    private fun tally(root: File?): Tally {
        if (root == null || !isRealDir(root)) return Tally(0, 0L)
        var count = 0
        var bytes = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = try {
                dir.listFiles()
            } catch (_: Exception) {
                null
            } ?: continue
            for (f in children) {
                try {
                    if (isLink(f)) continue
                    if (f.isDirectory) {
                        stack.addLast(f)
                    } else if (f.isFile) {
                        count++
                        bytes += f.length().coerceAtLeast(0L)
                    }
                } catch (_: Exception) {
                }
            }
        }
        return Tally(count, bytes)
    }

    /** 删除目录里的常规文件（递归、跳过符号链接、保留目录本身），返回实际删掉的字节和。 */
    private fun deleteFiles(root: File): Long {
        if (!isRealDir(root)) return 0L
        var freed = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = try {
                dir.listFiles()
            } catch (_: Exception) {
                null
            } ?: continue
            for (f in children) {
                try {
                    if (isLink(f)) continue
                    if (f.isDirectory) {
                        stack.addLast(f)
                    } else if (f.isFile) {
                        // 长度必须在 delete() 之前取，删完就变 0 了。
                        val len = f.length().coerceAtLeast(0L)
                        if (f.delete()) freed += len
                    }
                } catch (_: Exception) {
                }
            }
        }
        return freed
    }

    /** 只有真实目录才算；符号链接目录不跟进去。 */
    private fun isRealDir(dir: File): Boolean = try {
        dir.isDirectory && !Files.isSymbolicLink(dir.toPath())
    } catch (_: Exception) {
        false
    }

    /** 判不出来时按符号链接处理：宁可不统计、不删除。 */
    private fun isLink(f: File): Boolean = try {
        Files.isSymbolicLink(f.toPath())
    } catch (_: Exception) {
        true
    }

    /** 日志目录：内置 files/logs + 外置 files/logs，按绝对路径去重（KeyLog / ScanLog 两处都可能写）。 */
    private fun logDirs(ctx: Context): List<File> {
        val out = ArrayList<File>(2)
        out.add(File(ctx.filesDir, "logs"))
        try {
            ctx.getExternalFilesDir(null)?.let { out.add(File(it, "logs")) }
        } catch (_: Exception) {
        }
        return out.distinctBy { it.absolutePath }
    }

    /**
     * 统计一屏存储数据。
     * [games] 是已扫描出来的游戏列表（大小取 [GameEntry.sizeBytes]，不重新扫盘）；
     * [roots] 保留在签名里供调用方传入扫描目录，当前统计口径不依赖它（以 games 为准）。
     */
    @Suppress("UNUSED_PARAMETER")
    fun measure(ctx: Context, games: List<GameEntry>, roots: List<String>): StorageReport {
        val filesDir = ctx.filesDir
        val cacheDir = ctx.cacheDir
        var totalBytes = 0L
        var freeBytes = 0L
        try {
            val stat = StatFs(filesDir.path)
            totalBytes = stat.totalBytes.coerceAtLeast(0L)
            freeBytes = stat.availableBytes.coerceAtLeast(0L)
        } catch (_: Exception) {
        }

        val appBytes = tally(filesDir).bytes
        val romBytes = games.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val romCount = games.size

        val covers = tally(File(filesDir, "auto-covers"))
        val steamart = tally(File(cacheDir, "steamart"))
        val icons = tally(File(filesDir, "icons"))
        var logCount = 0
        var logBytes = 0L
        for (d in logDirs(ctx)) {
            val t = tally(d)
            logCount += t.count
            logBytes += t.bytes
        }

        // 固定顺序与文案：与设置页「存储与数据」面板一一对应。
        val items = listOf(
            StorageItem(
                key = "covers",
                title = "自动封面缓存",
                detail = "${covers.count} 张 · 清理后联网会重新下载",
                bytes = covers.bytes,
                clearable = true,
            ),
            StorageItem(
                key = "steamart",
                title = "Steam 封面缓存",
                detail = "${steamart.count} 张 · 清理后联网会重新下载",
                bytes = steamart.bytes,
                clearable = true,
            ),
            StorageItem(
                key = "icons",
                title = "宿主图标缓存",
                detail = "${icons.count} 个 · 清理后重新扫描会重建",
                bytes = icons.bytes,
                clearable = true,
            ),
            StorageItem(
                key = "logs",
                title = "运行日志",
                detail = "$logCount 个文件 · 按键日志与启动/扫描日志，清理后继续记录",
                bytes = logBytes,
                clearable = true,
            ),
            StorageItem(
                key = "roms",
                title = "游戏文件",
                detail = "$romCount 款，来自扫描目录",
                bytes = romBytes,
                clearable = false,
            ),
            StorageItem(
                key = "app",
                title = "启动器数据",
                detail = "设置、封面、壁纸、字体、音效与存档快照",
                bytes = appBytes,
                clearable = false,
            ),
        )
        return StorageReport(
            totalBytes = totalBytes,
            freeBytes = freeBytes,
            appBytes = appBytes,
            romBytes = romBytes,
            romCount = romCount,
            items = items,
        )
    }

    /**
     * 清理指定的缓存项，返回实际释放的字节数；不认识的 key 与不可清理项返回 0。
     * 只清 covers / steamart / icons / logs 四个缓存目录，不碰 games 与用户数据。
     */
    @Suppress("UNUSED_PARAMETER")
    fun clear(ctx: Context, key: String, games: List<GameEntry>): Long = when (key) {
        "covers" -> deleteFiles(File(ctx.filesDir, "auto-covers"))
        "steamart" -> deleteFiles(File(ctx.cacheDir, "steamart"))
        "icons" -> deleteFiles(File(ctx.filesDir, "icons"))
        "logs" -> logDirs(ctx).fold(0L) { acc, d -> acc + deleteFiles(d) }
        else -> 0L
    }

    /**
     * 人类可读的字节数（1024 进制，整数单位，GB 保留 1 位小数，数值与单位之间一个空格）：
     * 0 B / 512 B / 12 KB / 345 MB / 1.2 GB。负数按 0 处理。
     */
    fun fmtBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        if (b < 1024L) return "$b B"
        // 先取整再判断是否该进到下一档：1048575 字节显示 1 MB 而不是 1024 KB。
        val kb = Math.round(b / 1024.0)
        if (kb < 1024L) return "$kb KB"
        val mb = Math.round(b / (1024.0 * 1024.0))
        if (mb < 1024L) return "$mb MB"
        return String.format(Locale.US, "%.1f GB", b / (1024.0 * 1024.0 * 1024.0))
    }
}
