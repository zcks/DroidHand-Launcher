package app.droidhand.launcher.data

import java.util.Locale

/**
 * 游戏文件怎么交给宿主：原生前端收明文路径（PATH_EXTRA），
 * 模拟器（Eden）收 content:// URI 作为 intent data（URI_DATA）。
 */
enum class Handoff { URI_DATA, PATH_EXTRA }

/** Host family: 原生前端（Peanuts / Banana）还是 Switch 模拟器（Eden）。 */
enum class Family { NATIVE, YUZU }

/** 系统级启动遮罩如何判断宿主已出画面：读宿主日志里的首帧标记，或查 SurfaceFlinger 图层帧。 */
enum class FirstFrameProbe { LOG, SURFACE }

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
    /** 目录归属用的文件夹别名（不区分大小写、忽略空格/标点）；id 与 label 也会自动参与匹配。 */
    val folderAliases: List<String> = emptyList(),
    /** 系统级启动遮罩的首帧判定方式。 */
    val firstFrameProbe: FirstFrameProbe = FirstFrameProbe.LOG,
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
            folderAliases = listOf("banana"),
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
            folderAliases = listOf("peanut", "peanuts"),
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
            folderAliases = listOf("eden"),
            firstFrameProbe = FirstFrameProbe.SURFACE,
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

        /** 标准 Switch 容器（NSP/XCI/NSZ/XCZ）：装了 Eden 时默认交给 Eden。 */
        fun isStandardContainer(format: DumpFormat): Boolean = when (format) {
            DumpFormat.NSP, DumpFormat.XCI, DumpFormat.NSZ, DumpFormat.XCZ -> true
            else -> false
        }

        private fun normFolder(raw: String): String =
            raw.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

        /** 目录名对应的宿主（不区分大小写，忽略空格/标点；匹配 id、label 或 folderAliases）。 */
        fun forFolder(name: String): Host? {
            val n = normFolder(name)
            if (n.isEmpty()) return null
            return ALL.firstOrNull { h ->
                n == normFolder(h.id) || n == normFolder(h.label) || n in h.folderAliases
            }
        }

        /**
         * 路径里最近的祖先目录名对应的宿主：`DroidHand/Eden/...` → Eden，
         * `DroidHand/Peanuts/...` → Peanuts，`DroidHand/Banana/...` → Banana。
         * 只检查目录层级，不把游戏文件/游戏文件夹自己的名字当宿主目录。
         */
        fun forPath(path: String): Host? {
            val parts = path.split('/', '\\').filter { it.isNotBlank() }
            for (i in parts.lastIndex - 1 downTo 0) {
                forFolder(parts[i])?.let { return it }
            }
            return null
        }

        /**
         * 未手动指定宿主时的默认归属（优先级）：
         * 1. 路径在宿主目录里（Peanuts / Banana / Eden）→ 该宿主；
         * 2. 标准 Switch 容器且已安装 Eden → Eden；
         * 3. 旧规则：04→Banana、01→Peanuts，其余兜底 Banana。
         */
        fun defaultFor(path: String, titleId: String?, format: DumpFormat, installed: List<Host>): Host {
            forPath(path)?.let { return it }
            if (isStandardContainer(format) && installed.any { it.id == EDEN.id }) return EDEN
            return guess(titleId) ?: BANANA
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
