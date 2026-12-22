package app.droidhand.launcher.data

import java.io.File

/**
 * 前端自己维护的共享游戏目录：/storage/emulated/0/DroidHand。
 *
 * 只给使用共享目录约定的原生前端宿主创建子目录：Peanuts/ Banana/ DroidDeck/。
 * 模拟器宿主各自管理游戏列表，统一扫描 DroidHand 根目录（含用户自建子目录），不再预建空目录；
 * Moonlight 串流也不创建游戏子目录。根目录本身照常扫描（兼容直接把文件放根目录的情况）。
 */
object SharedGames {
    const val DIR = "/storage/emulated/0/DroidHand"

    /** Host.id → 子目录名，顺序即创建顺序（仅共享目录宿主；模拟器不预建子目录）。 */
    private val SUBDIRS: List<Pair<String, String>> = listOf(
        "peanuts" to "Peanuts",
        "banana" to "Banana",
        "droiddeck" to "DroidDeck",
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

    /** 幂等创建共享目录及其共享宿主子目录；模拟器不再预建目录。没有存储权限/创建失败时静默返回。 */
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
