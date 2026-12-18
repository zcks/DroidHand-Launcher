package app.droidhand.launcher.data

/**
 * 容器文件的统一读取视图：`.nup` 与 `.nx` 各自的 [Info] 都实现它，
 * 扫描逻辑据此处理两种容器，不必关心内部结构差异。
 */
interface PackedDump {
    /** 游戏标题 ID（大写 16 位十六进制）。 */
    val titleId: String

    /** 装了本体或更新包才算游戏；纯 DLC 文件不单独成卡。 */
    val game: Boolean

    /** 容器自己标注的展示版本（如 "1.1.1"），可为空。 */
    val versionText: String?

    /** 容器内标注的游戏名，可为空。 */
    val name: String?

    /** 发行商（NACP / 元数据），可为空。 */
    val publisher: String? get() = null

    /** 容器里带的追加内容（DLC）包数量；0 = 没有或读不出。 */
    val addonCount: Int get() = 0

    /** 图标原始字节（JPEG 或 PNG，256x256），可为空。 */
    val icon: ByteArray?

    /** 图标扩展名：JPEG 头给 "jpg"，其余按 "png"。 */
    val iconExt: String
}
