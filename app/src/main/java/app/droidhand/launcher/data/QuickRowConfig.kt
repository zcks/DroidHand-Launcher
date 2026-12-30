package app.droidhand.launcher.data

/**
 * 快速设置行的稳定 id、默认顺序与默认隐藏项。
 * 放在 data 层以便 Store 持久化和 UI 共用；新增行时在这里追加 id/默认顺序即可。
 */
object QuickRowConfig {
    const val BRIGHT = 0
    const val VOLUME = 1
    const val BLUETOOTH = 2
    const val WIFI = 3
    const val PERF = 4
    const val HUD = 5
    const val SLEEP = 6
    const val ALL = 7
    const val STREAM_EXIT = 8
    const val AIRPLANE = 9
    const val PERF_MODE = 10
    const val FAN_MODE = 11
    const val HUD_TOGGLE = 12
    const val SCREENSHOT = 13
    const val STEAM_MENU = 14
    const val BACK = 15
    const val FRAME_GEN_MODE = 16
    const val FRAME_GEN_ENGINE = 17

    val ALL_IDS: List<Int> = listOf(
        BRIGHT, VOLUME, BLUETOOTH, WIFI, PERF, HUD, SLEEP, ALL,
        STREAM_EXIT, AIRPLANE, PERF_MODE, FAN_MODE, HUD_TOGGLE, SCREENSHOT, STEAM_MENU,
        BACK, FRAME_GEN_MODE, FRAME_GEN_ENGINE,
    )

    /** 配置列表默认顺序：现有 8 行相对顺序保持不变，可选行穿插在相关位置，串流行在末尾。 */
    val DEFAULT_ORDER: List<Int> = listOf(
        BRIGHT, VOLUME, PERF_MODE, FAN_MODE, HUD_TOGGLE, SCREENSHOT,
        BLUETOOTH, WIFI, PERF, HUD, BACK, FRAME_GEN_MODE, FRAME_GEN_ENGINE,
        SLEEP, ALL, AIRPLANE, STEAM_MENU, STREAM_EXIT,
    )

    /** 可选行默认隐藏；退出串流 / Steam 菜单键默认显示但只在串流时出现。 */
    val DEFAULT_HIDDEN: List<Int> = listOf(
        AIRPLANE, PERF_MODE, FAN_MODE, HUD_TOGGLE, SCREENSHOT,
    )

    val STREAM_ONLY_IDS: Set<Int> = setOf(STEAM_MENU, STREAM_EXIT)
    val BASE_IDS: Set<Int> = ALL_IDS.filter { it !in STREAM_ONLY_IDS }.toSet()

    fun normalizeOrder(stored: List<Int>): List<Int> {
        val valid = stored.filter { it in ALL_IDS }.distinct()
        return if (valid.isEmpty()) DEFAULT_ORDER else valid + ALL_IDS.filter { it !in valid }
    }

    /** 校验隐藏列表；如果所有非串流行都被隐藏，强制显示第一项（亮度）。 */
    fun normalizeHidden(stored: List<Int>): List<Int> {
        val hidden = stored.filter { it in ALL_IDS }.distinct()
        val visibleBase = BASE_IDS.filter { it !in hidden }
        return if (visibleBase.isEmpty()) hidden - BRIGHT else hidden
    }

    /** 返回新的隐藏列表；若试图隐藏最后一个非串行可见项则返回 null。 */
    fun toggleHidden(order: List<Int>, hidden: List<Int>, id: Int): List<Int>? {
        val cur = normalizeHidden(hidden).toSet()
        return if (id in cur) {
            (cur - id).toList()
        } else {
            if (id in BASE_IDS && BASE_IDS.none { it !in cur && it != id }) return null
            (cur + id).toList()
        }
    }

    fun moveOrder(order: List<Int>, from: Int, to: Int): List<Int> {
        val list = normalizeOrder(order).toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return list
        val item = list.removeAt(from)
        list.add(to, item)
        return list
    }
}
