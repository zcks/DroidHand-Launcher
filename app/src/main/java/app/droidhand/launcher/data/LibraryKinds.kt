package app.droidhand.launcher.data

/** The two columns of the library page: 我的游戏 / 安卓软件. */
enum class LibTab { GAMES, APPS }

/** Which column an item sits in. A manual choice beats the automatic one. */
enum class LibKind { GAME, APP }

/** Android 应用在资料库里的分类标签。游戏的显示标签直接用宿主名（见 [subtitleFor]）。 */
enum class Platform(val label: String) {
    ANDROID_GAME("安卓游戏"),
    ANDROID_APP("安卓软件"),
}

/**
 * One tile in either column. Rendering follows the item, not the column: a ROM moved into
 * 安卓软件 keeps its cover, and an app moved into 我的游戏 keeps its icon.
 */
sealed class LibItem {
    abstract val key: String
    abstract val name: String
    abstract val subtitle: String

    /** 资料库副标题：游戏用实际宿主的显示名（Peanuts Native / Banana Native…），应用用平台标签。 */
    fun subtitleFor(settings: Settings): String = when (this) {
        is Game -> settings.hostOf(e).label + (e.version?.let { " · v$it" } ?: "")
        is App -> subtitle
    }

    /** A-Z, or "#" for digits, CJK titles and anything else. */
    val letter: String
        get() {
            val ch = name.trim().firstOrNull()?.uppercaseChar() ?: return "#"
            return if (ch in 'A'..'Z') ch.toString() else "#"
        }

    // Steam 游戏（DroidDeck）与 Moonlight 串流游戏默认进「我的游戏」，安卓应用才进「安卓软件」；
    // 手动改过分类的以用户为准。
    val defaultKind: LibKind
        get() = if (this is Game || (this is App && (a.isSteam || a.isMoonlight))) LibKind.GAME else LibKind.APP

    data class Game(val e: GameEntry) : LibItem() {
        override val key: String get() = e.key
        override val name: String get() = e.name
        // 宿主标签统一用 subtitleFor(settings) 读取 hostOf 覆盖；这里保留旧属性作兼容兜底。
        override val subtitle: String get() = e.host.label + (e.version?.let { " · v$it" } ?: "")
    }

    data class App(val a: AppInfo) : LibItem() {
        override val key: String get() = a.key
        override val name: String get() = a.label
        val platform: Platform
            get() = if (a.isGame) Platform.ANDROID_GAME else Platform.ANDROID_APP
        override val subtitle: String get() = when {
            a.isSteam -> "Steam"
            a.isMoonlight -> listOfNotNull("Moonlight", a.moonlightHostName?.takeIf { it.isNotBlank() })
                .joinToString(" · ")
            else -> platform.label
        }
    }
}

fun Settings.kindOf(item: LibItem): LibKind = when (kindOverride[item.key]?.uppercase()) {
    "GAME" -> LibKind.GAME
    "APP" -> LibKind.APP
    else -> item.defaultKind
}

/** 资料库排序方式的数量：0 名称 / 1 最近游玩 / 2 游玩时长 / 3 宿主。 */
const val LIB_SORT_COUNT = 4

/** 排序方式的显示名（页眉 pill 与 Y 菜单共用）。 */
fun libSortLabel(mode: Int): String = when (mode) {
    1 -> "最近游玩"
    2 -> "游玩时长"
    3 -> "宿主"
    else -> "名称"
}

/** 下一个排序方式，循环回 0。 */
fun nextLibSort(mode: Int): Int = (mode + 1) % LIB_SORT_COUNT

/** 排序主键：游戏按宿主标签，应用按平台标签（安卓游戏 / 安卓软件）。 */
private fun sortKey(item: LibItem, settings: Settings): String = when (item) {
    is LibItem.Game -> settings.hostOf(item.e).label
    is LibItem.App -> if (item.a.isMoonlight) "Moonlight" else item.platform.label
}

private fun sortItems(items: List<LibItem>, settings: Settings): List<LibItem> {
    val byName = compareBy<LibItem> { it.name.lowercase() }.thenBy { it.key }
    return when (settings.libSort) {
        1 -> items.sortedWith(
            compareByDescending<LibItem> {
                (it as? LibItem.Game)?.let { g -> settings.statsFor(g.e).second ?: 0L }
                    ?: (settings.lastPlayed[it.key] ?: 0L)
            }.then(byName)
        )
        2 -> items.sortedWith(
            compareByDescending<LibItem> {
                (it as? LibItem.Game)?.let { g -> settings.statsFor(g.e).first }
                    ?: (settings.playtime[it.key] ?: 0L)
            }.then(byName)
        )
        3 -> items.sortedWith(
            compareBy<LibItem> { sortKey(it, settings).lowercase() }.then(byName)
        )
        // 默认按名称，字母条和 LT/RT 与屏幕一致。
        else -> items.sortedWith(byName)
    }
}

/** Both columns, in the order picked in [Settings.libSort] (default: by name). */
fun libraryColumns(
    games: List<GameEntry>,
    apps: List<AppInfo>,
    settings: Settings,
): Pair<List<LibItem>, List<LibItem>> {
    val mine = ArrayList<LibItem>()
    val android = ArrayList<LibItem>()
    // 用户在「重命名」里起过的名字（gameNames 同时管游戏和应用），列表与主页都用它。
    val renamed = apps.map { a ->
        settings.gameNames[a.key]?.takeIf { it.isNotBlank() }?.let { a.copy(label = it) } ?: a
    }
    for (item in games.map { LibItem.Game(it) } + renamed.map { LibItem.App(it) }) {
        if (item.key in settings.libHidden) continue
        if (settings.kindOf(item) == LibKind.GAME) mine.add(item) else android.add(item)
    }
    return sortItems(mine, settings) to sortItems(android, settings)
}

/**
 * 资料库「我的游戏」的展示顺序：本地游戏在前、Moonlight 串流游戏在后；
 * 视图与键盘选中列表必须用同一个顺序，避免光标和磁贴对不上。
 */
fun List<LibItem>.libraryOrder(tab: LibTab): List<LibItem> {
    if (tab != LibTab.GAMES) return this
    val (moon, local) = partition { it is LibItem.App && it.a.isMoonlight }
    return local + moon
}

/** null = 全部, then A-Z, then "#" for everything else. */
val LIB_LETTERS: List<String?> = listOf(null) + ('A'..'Z').map { it.toString() } + listOf("#")

fun List<LibItem>.byLetter(letter: String?): List<LibItem> =
    if (letter == null) this else filter { it.letter == letter }

/** 资料库搜索：名称/包名或路径包含，或中文名称的拼音首字母包含查询串。 */
fun LibItem.matchesSearch(query: String): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    if (name.contains(q, ignoreCase = true) || key.contains(q, ignoreCase = true)) return true
    val ql = q.lowercase()
    return ql.all { it in 'a'..'z' } && Pinyin.initials(name).contains(ql)
}
