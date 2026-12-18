package app.droidhand.launcher.data

/**
 * 游戏文件的形态。扫描只看扩展名；同一游戏多种形态并存时按 [rank] 决定启动哪一份
 * （数字越小越优先）：本体 > 压缩 > .nup > .nx > 文件夹。这个顺序只取决于文件本身，
 * 与装了哪些宿主无关——哪怕只有 .nup 能启动，本体仍在列表里排在前面。
 */
enum class DumpFormat(val label: String, val rank: Int) {
    NSP("NSP", 0),
    XCI("XCI", 0),
    NSZ("NSZ", 1),
    XCZ("XCZ", 1),
    NUP("NUP", 2),
    NX("NX", 3),
    FOLDER("文件夹", 4),
    ;

    val isPlain: Boolean get() = this == NSP || this == XCI
    val isCompressed: Boolean get() = this == NSZ || this == XCZ
    val isPacked: Boolean get() = this == NUP || this == NX

    companion object {
        fun of(fileName: String, isFolder: Boolean): DumpFormat {
            if (isFolder) return FOLDER
            return when (fileName.substringAfterLast('.', "").lowercase()) {
                "xci" -> XCI
                "nsz" -> NSZ
                "xcz" -> XCZ
                "nup" -> NUP
                "nx" -> NX
                else -> NSP
            }
        }
    }
}

/** 一个宿主能不能打开某种形态：确定支持、确定不支持、未知（放行，让它自己试）。 */
enum class Support(val label: String) {
    YES("支持"),
    NO("不支持"),
    UNKNOWN("未知"),
    ;
}

/**
 * 宿主 × 文件形态的能力表。
 *
 * 依据：NUP 是 Banana/Peanuts 原生前端的自有格式，确定支持；yuzu 系与 Ryujinx 系
 * （Kenji-NX）读不了压缩转储；Eden 加了分块压缩支持（`.xcz` 的默认压缩方式，`.nsz` 的
 * 单流/分块两种无法从文件名区分，故按未知放行）；其余家系（Sudachi、Lemon、
 * Skyline、Strato、原生前端对压缩/容器）没有可靠依据，一律未知放行——宁可让宿主自己
 * 报错，也不替用户武断拦下一个可能跑得起来的游戏。
 */
object Caps {

    fun support(host: Host, format: DumpFormat): Support = when (format) {
        DumpFormat.NSP, DumpFormat.XCI, DumpFormat.FOLDER -> Support.YES
        DumpFormat.NUP -> when (host.family) {
            Family.NATIVE -> Support.YES
            else -> Support.UNKNOWN
        }
        DumpFormat.NX -> Support.UNKNOWN
        DumpFormat.XCZ -> when (host.id) {
            "eden" -> Support.YES
            "yuzu", "suyu", "kenjinx" -> Support.NO
            else -> Support.UNKNOWN
        }
        DumpFormat.NSZ -> when (host.id) {
            "yuzu", "suyu", "kenjinx" -> Support.NO
            else -> Support.UNKNOWN
        }
    }

    /** 这个游戏在该宿主上能不能启动（未知也算能，交给宿主自己判断）。 */
    fun canLaunch(entry: GameEntry, host: Host): Boolean = support(host, entry.format) != Support.NO

    /** 该宿主确定支持这个形态吗（用于给条目标注"推荐"）。 */
    fun prefers(entry: GameEntry, host: Host): Boolean = support(host, entry.format) == Support.YES
}
