package app.droidhand.launcher.data

import java.io.File

/**
 * 前端自己维护的共享游戏目录：/storage/emulated/0/DroidHand。
 *
 * 下面按宿主/模拟器分好子目录，用户分别在各模拟器里把游戏目录设到对应子目录，互不打架：
 *   Peanuts/ Banana/ Eden/ Suyu/ Lemon/ Sudachi/ yuzu/ Kenji-NX/ Skyline/ Strato/
 * 根目录本身也照常扫描（兼容直接把文件放根目录的情况）。
 */
object SharedGames {
    const val DIR = "/storage/emulated/0/DroidHand"

    /** Host.id → 子目录名，顺序即创建顺序。 */
    private val SUBDIRS: List<Pair<String, String>> = listOf(
        "peanuts" to "Peanuts",
        "banana" to "Banana",
        "eden" to "Eden",
        "suyu" to "Suyu",
        "lemon" to "Lemon",
        "sudachi" to "Sudachi",
        "yuzu" to "yuzu",
        "kenjinx" to "Kenji-NX",
        "skyline" to "Skyline",
        "strato" to "Strato",
    )

    /** 该宿主在共享目录下的子目录名；未知宿主兜底用其 label。 */
    fun subdirOf(host: Host): String =
        SUBDIRS.firstOrNull { it.first == host.id }?.second ?: host.label.replace(' ', '_')

    /** 该宿主在共享目录下的子目录路径。 */
    fun dirFor(host: Host): File = File(DIR, subdirOf(host))

    /** 该路径是否已经在共享游戏目录下（含子目录）。 */
    fun isInside(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return path == DIR || path.startsWith("$DIR/")
    }

    /** 幂等创建共享目录及其子目录；没有存储权限/创建失败时静默返回（扫描时目录不存在会被跳过）。 */
    fun ensure(): File {
        val d = File(DIR)
        try {
            if (!d.isDirectory) d.mkdirs()
            for ((_, name) in SUBDIRS) {
                val sub = File(d, name)
                if (!sub.isDirectory) sub.mkdirs()
            }
        } catch (_: Exception) {
        }
        return d
    }
}
