package app.droidhand.launcher.data

/**
 * 游戏文件怎么交给宿主：原生前端收明文路径（PATH_EXTRA），
 * 模拟器（Eden）收 content:// URI 作为 intent data（URI_DATA）。
 */
enum class Handoff { URI_DATA, PATH_EXTRA }

/** Host family: 原生前端（Peanuts / Banana）还是 Switch 模拟器（Eden）。 */
enum class Family { NATIVE, YUZU }

/**
 * One thing a game can be started in: package names, the activity that runs a game, the action
 * it is declared with, and where it reads the game from.
 */
data class Host(
    val id: String,
    val label: String,
    val short: String,
    /** Published package names, best first: several flavours of one host may exist. */
    val packages: List<String>,
    val activity: String,
    val action: String,
    val extra: String? = null,
    val handoff: Handoff = Handoff.PATH_EXTRA,
    val family: Family = Family.NATIVE,
    /** The app's own home screen, for the "go and press Prepare" detour. */
    val home: String,
    /** Older builds published a differently named entry point. */
    val fallbacks: List<String> = emptyList(),
    /**
     * 宿主导出的「前端清单」格式，见 [FrontendExport]；null 表示未声明。
     */
    val exportFormat: String? = null,
) {
    val pkg: String get() = packages.first()

    val launchComponent: String get() = "$pkg/$activity"

    val mainComponent: String get() = "$pkg/$home"

    companion object {
        /**
         * 原生前端宿主：接收 `--es game <路径>`，由宿主自己准备游戏。
         * Banana 处理二代转储，Peanuts 处理一代转储。
         */
        val BANANA = Host(
            id = "banana",
            label = "Banana Native",
            short = "BAN",
            packages = listOf("dev.bananative.android"),
            activity = "dev.bananative.android.Launch",
            action = "android.intent.action.MAIN",
            extra = "game",
            handoff = Handoff.PATH_EXTRA,
            family = Family.NATIVE,
            home = "dev.nxnative.android.MainActivity",
            fallbacks = listOf("dev.bananative.android.Launch"),
        )

        val PEANUTS = Host(
            id = "peanuts",
            label = "Peanuts Native",
            short = "PEA",
            packages = listOf("dev.nxnative.android.peanuts"),
            activity = "dev.nxnative.android.peanuts.Launch",
            action = "android.intent.action.MAIN",
            extra = "game",
            handoff = Handoff.PATH_EXTRA,
            family = Family.NATIVE,
            home = "dev.nxnative.android.MainActivity",
            fallbacks = listOf("dev.peanuts.launch.LaunchActivity"),
            // 通用前端清单（frontend）；宿主准备状态由 HostLibrary 只读扫描。
            exportFormat = "frontend",
        )

        private const val YUZU_EMULATION = "org.yuzu.yuzu_emu.activities.EmulationActivity"

        /**
         * Eden（Switch 模拟器，yuzu 衍生）：通过 content:// URI 把游戏交给 EmulationActivity。
         * 包名对应 mainline / nightly / legacy 三个正式风味；genshinSpoof 风味伪装成
         * com.miHoYo.Yuanshen，刻意不在支持列表里。
         */
        val EDEN = Host(
            id = "eden",
            label = "Eden",
            short = "EDN",
            packages = listOf(
                "dev.eden.eden_emulator",
                "dev.eden.eden_emulator.nightly",
                "dev.legacy.eden_emulator",
            ),
            activity = YUZU_EMULATION,
            // EmulationActivity 声明了 ACTION_VIEW + application/octet-stream + content scheme。
            action = "android.intent.action.VIEW",
            handoff = Handoff.URI_DATA,
            family = Family.YUZU,
            home = "org.yuzu.yuzu_emu.ui.main.MainActivity",
        )

        val ALL = listOf(BANANA, PEANUTS, EDEN)

        /**
         * 未指定宿主时的默认归属：二代标题 ID 以 04 开头，一代以 01 开头；
         * 两款原生前端分别对应这两类转储。
         */
        fun guess(titleId: String?): Host? = when {
            titleId == null -> null
            titleId.startsWith("04", ignoreCase = true) -> BANANA
            titleId.startsWith("01", ignoreCase = true) -> PEANUTS
            else -> null
        }

        fun ofOrNull(name: String?): Host? =
            name?.let { ALL.firstOrNull { h -> h.id.equals(name, true) || h.label.equals(name, true) } }

        fun of(name: String?): Host = ofOrNull(name) ?: BANANA

        fun byPackage(pkg: String): Host? = ALL.firstOrNull { pkg in it.packages }

        // ---- what is actually on the device ------------------------------------

        @Volatile
        private var cached: List<Host>? = null

        /**
         * The subset whose exported activity really answers, each pinned to the package name it was
         * found under. An app that only borrows a package name (the `com.miHoYo.Yuanshen` spoof
         * builds) fails the activity check and stays out.
         */
        fun installed(ctx: android.content.Context, fresh: Boolean = false): List<Host> {
            val hit = cached
            if (hit != null && !fresh) return hit
            val pm = ctx.packageManager
            val found = ArrayList<Host>(4)
            for (h in ALL) {
                for (pkg in h.packages) {
                    val candidates = listOf(h.activity) + h.fallbacks
                    val act = candidates.firstOrNull { activity ->
                        try {
                            pm.getActivityInfo(android.content.ComponentName(pkg, activity), 0)
                            true
                        } catch (e: Exception) {
                            false
                        }
                    }
                    if (act != null) {
                        found.add(
                            h.copy(
                                packages = listOf(pkg) + h.packages.filter { it != pkg },
                                activity = act,
                            )
                        )
                        break
                    }
                }
            }
            cached = found
            return found
        }

        /**
         * An installed host to start a game in when the one it wants is missing.
         * 只接受同一宿主：Peanuts（一代）与 Banana（二代）不互相顶替。
         */
        fun fallbackFor(ctx: android.content.Context, wanted: Host): Host? {
            val have = installed(ctx)
            if (have.isEmpty()) return null
            return have.firstOrNull { it.id == wanted.id }
        }
    }
}

data class GameEntry(
    val path: String,
    val name: String,
    val titleId: String?,
    val host: Host,
    val isFolder: Boolean,
    val sizeBytes: Long,
    /** 文件形态（NSP/XCI/NSZ/XCZ/NUP/NX/文件夹）：能力表与去重优先级都看它（见 [Caps]）。 */
    val format: DumpFormat = DumpFormat.NSP,
    /** The icon the dump carries, saved to app storage by the scan (`Nup.Info.icon`). */
    val iconPath: String? = null,
    /** "1.1.1" as the dump spells it; null when unknown or when it is a plain 1.0.0 base. */
    val version: String? = null,
    /** 发行商（NUP/NX 元数据），null = 读不出。 */
    val publisher: String? = null,
    /** 容器里带的追加内容（DLC）包数量；0 = 没有或读不出。 */
    val addonCount: Int = 0,
    /** The title as the dump spells it, when that differs from what the file name says. */
    val altName: String? = null,
    /** 宿主清单里说的准备状态；UNKNOWN = 没读清单、或清单没说。 */
    val readyState: FrontendExport.State = FrontendExport.State.UNKNOWN,
    /** 这条状态是从哪个宿主的清单读到的；null = 不是外部读来的。 */
    val exportSource: Host? = null,
) {
    val key: String get() = path

    /** Two letters for the placeholder tile. */
    val initials: String
        get() {
            val t = name.trim()
            if (t.isEmpty()) return "?"
            val first = t.first()
            val second = t.drop(1).firstOrNull { !it.isWhitespace() && it != ':' }
            return if (second != null) "$first$second".uppercase() else first.uppercase()
        }
}
