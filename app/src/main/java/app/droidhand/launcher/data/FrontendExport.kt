package app.droidhand.launcher.data

/**
 * 宿主准备状态的数据类型。
 *
 * 早期版本在这里解析用户选择的「前端清单」（`.nutshell` / `droidhand-frontend.json`）；
 * 现在准备状态统一由 [HostLibrary] 只读扫描宿主目录得到，这里只保留共用的状态枚举与条目模型。
 */
object FrontendExport {

    /** 一个游戏在宿主那边的准备状态。 */
    enum class State { READY, PREPARING, NEEDS_SETUP, UNKNOWN }

    data class Item(
        val titleId: String,
        val name: String? = null,
        val state: State = State.UNKNOWN,
        val version: String? = null,
        /** 清单里写了归属宿主时用它；没写就沿用读清单的那个宿主。 */
        val host: Host? = null,
        val note: String? = null,
    )
}