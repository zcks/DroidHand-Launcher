package app.droidhand.launcher.data

/**
 * How a game file reaches an emulator. The yuzu family (Eden, Suyu, Lemon, Sudachi, yuzu)
 * takes a content URI on its `EmulationActivity`; Ryujinx-based Android apps (Kenji-NX) take the
 * same URI in a string extra; Banana/Peanuts, which are frontends rather than emulators, take a
 * plain path in `game`.
 */
enum class Handoff { URI_DATA, URI_EXTRA, PATH_EXTRA }

/** Which line of emulators an app comes from: it changes how a game is handed over. */
enum class Family { NATIVE, YUZU, RYUJINX, SKYLINE }

/**
 * One thing a game can be started in: package names, the activity that runs a game, the action
 * it is declared with, and where it reads the game from.
 */
data class Host(
    val id: String,
    val label: String,
    val short: String,
    /** Published package names, best first: several flavours of one emulator exist. */
    val packages: List<String>,
    val activity: String,
    val action: String,
    val extra: String? = null,
    val handoff: Handoff = Handoff.URI_DATA,
    val family: Family = Family.YUZU,
    /** The app's own home screen, for the "go and press Prepare" detour. */
    val home: String,
    /** Older builds published a differently named entry point. */
    val fallbacks: List<String> = emptyList(),
    /**
     * 宿主导出的「前端清单」格式，见 [FrontendExport]；null 表示还不支持。
     * v1：Peanuts 用 `nutshell`，Banana 待查。
     */
    val exportFormat: String? = null,
    /**
     * 按标题 ID 启动时放的 extra 键；null = 这个宿主还不支持。
     * Peanuts 的契约是 `-e title_id <标题ID>`（FRONTENDS.md「What the app accepts」）。
     */
    val titleIdExtra: String? = null,
) {
    val pkg: String get() = packages.first()

    val launchComponent: String get() = "$pkg/$activity"

    val mainComponent: String get() = "$pkg/$home"

    companion object {
        /**
         * A frontend, not an emulator: it takes `--es game <路径>` and does its own preparing.
         * Banana runs NS2 dumps, Peanuts NS1 ones.
         */
        val BANANA = Host(
            id = "banana",
            label = "Banana Native",
            short = "NS2",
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
            short = "NS1",
            packages = listOf("dev.nxnative.android.peanuts"),
            activity = "dev.nxnative.android.peanuts.Launch",
            action = "android.intent.action.MAIN",
            extra = "game",
            handoff = Handoff.PATH_EXTRA,
            family = Family.NATIVE,
            home = "dev.nxnative.android.MainActivity",
            fallbacks = listOf("dev.peanuts.launch.LaunchActivity"),
            // .nutshell 是现状；通用 JSON 清单先于它被尝试，方便宿主以后换格式。
            exportFormat = "frontend",
            titleIdExtra = "title_id",
        )

        private const val YUZU_EMULATION = "org.yuzu.yuzu_emu.activities.EmulationActivity"
        private const val NFC = "android.nfc.action.TECH_DISCOVERED"

        val EDEN = Host(
            id = "eden",
            label = "Eden",
            short = "EDN",
            packages = listOf(
                "dev.eden.eden_emulator", "dev.eden.eden_emulator.nightly", "dev.legacy.eden_emulator",
            ),
            activity = YUZU_EMULATION,
            action = NFC,
            home = "org.yuzu.yuzu_emu.ui.main.MainActivity",
        )

        val SUYU = Host(
            id = "suyu",
            label = "Suyu",
            short = "SUY",
            packages = listOf("org.suyu.suyu_emu", "org.suyu.suyu_legacy"),
            activity = YUZU_EMULATION,
            action = NFC,
            home = "org.yuzu.yuzu_emu.ui.main.MainActivity",
        )

        val LEMON = Host(
            id = "lemon",
            label = "Lemon",
            short = "LEM",
            packages = listOf("dev.lemon.lemon_emulator", "dev.lemon.lemon_emulator.lite", "dev.legacy.lemon_emulator"),
            activity = "dev.lemon.lemon_emu.activities.EmulationActivity",
            action = NFC,
            home = "dev.lemon.lemon_emu.ui.main.MainActivity",
        )

        val SUDACHI = Host(
            id = "sudachi",
            label = "Sudachi",
            short = "SUD",
            packages = listOf("org.sudachi.sudachi_emu", "org.sudachi.sudachi_emu.ea"),
            activity = "org.sudachi.sudachi_emu.activities.EmulationActivity",
            action = NFC,
            home = "org.sudachi.sudachi_emu.ui.main.MainActivity",
        )

        val YUZU = Host(
            id = "yuzu",
            label = "yuzu",
            short = "YZU",
            packages = listOf("org.yuzu.yuzu_emu", "org.yuzu.yuzu_emu.ea"),
            activity = YUZU_EMULATION,
            action = NFC,
            home = "org.yuzu.yuzu_emu.ui.main.MainActivity",
        )

        /** Ryujinx on Android: the game goes in a `bootPath` extra, not in the intent's data. */
        val KENJI = Host(
            id = "kenjinx",
            label = "Kenji-NX",
            short = "KNJ",
            packages = listOf("org.kenjinx.android"),
            activity = "org.kenjinx.android.MainActivity",
            action = "org.kenjinx.android.LAUNCH_GAME",
            extra = "bootPath",
            handoff = Handoff.URI_EXTRA,
            family = Family.RYUJINX,
            home = "org.kenjinx.android.MainActivity",
        )

        val SKYLINE = Host(
            id = "skyline",
            label = "Skyline",
            short = "SKY",
            packages = listOf("skyline.emu"),
            activity = "emu.skyline.EmulationActivity",
            action = "android.intent.action.VIEW",
            family = Family.SKYLINE,
            home = "emu.skyline.MainActivity",
        )

        val STRATO = Host(
            id = "strato",
            label = "Strato",
            short = "STR",
            packages = listOf("org.stratoemu.strato", "org.stratoemu.strato.dev"),
            activity = "org.stratoemu.strato.EmulationActivity",
            action = "android.intent.action.VIEW",
            family = Family.SKYLINE,
            home = "org.stratoemu.strato.MainActivity",
        )

        val ALL = listOf(BANANA, PEANUTS, EDEN, SUYU, LEMON, SUDACHI, YUZU, KENJI, SKYLINE, STRATO)

        /**
         * The host a game belongs to before anyone says otherwise. NS2 title IDs start with 04
         * and NS1 with 01; the two native frontends are the ones meant for those dumps.
         */
        fun guess(titleId: String?): Host? = when {
            titleId == null -> null
            titleId.startsWith("04", ignoreCase = true) -> BANANA
            titleId.startsWith("01", ignoreCase = true) -> PEANUTS
            else -> null
        }

        fun of(name: String?): Host =
            ALL.firstOrNull { it.id.equals(name, true) || it.label.equals(name, true) } ?: BANANA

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
                    val ok = try {
                        pm.getActivityInfo(android.content.ComponentName(pkg, h.activity), 0)
                        true
                    } catch (e: Exception) {
                        false
                    }
                    if (ok) {
                        found.add(h.copy(packages = listOf(pkg) + h.packages.filter { it != pkg }))
                        break
                    }
                }
            }
            // 用户填包名添加的自定义宿主：和内置条目一样参与绑定、兜底与 ROM 扫描。
            found.addAll(customInstalled(ctx))
            cached = found
            return found
        }

        /** An installed host to start a game in when the one it wants is missing. */
        fun fallbackFor(ctx: android.content.Context, wanted: Host): Host? {
            val have = installed(ctx)
            if (have.isEmpty()) return null
            if (have.any { it.id == wanted.id }) return have.first { it.id == wanted.id }
            // Same family first: a yuzu fork behaves like the one the game was picked for.
            return have.firstOrNull { it.family == wanted.family } ?: have.first()
        }

        // ---- 用户自定义宿主：设置里填包名，运行时探测，不用重新编译 ----------------

        /** 家族 id 的缺省传参方式；自定义宿主只填包名，其余照同家族的内置条目抄。 */
        private fun buildCustom(pkg: String, fam: String, activity: String, home: String, label: String): Host {
            val short = label.filter { it.isLetterOrDigit() }.take(3).uppercase().ifEmpty { "APP" }
            return when (fam) {
                "native" -> Host(
                    id = pkg, label = label, short = short, packages = listOf(pkg),
                    activity = activity, action = "android.intent.action.MAIN", extra = "game",
                    handoff = Handoff.PATH_EXTRA, family = Family.NATIVE, home = home,
                )
                "ryujinx" -> Host(
                    id = pkg, label = label, short = short, packages = listOf(pkg),
                    activity = activity, action = "$pkg.LAUNCH_GAME", extra = "bootPath",
                    handoff = Handoff.URI_EXTRA, family = Family.RYUJINX, home = home,
                )
                "skyline" -> Host(
                    id = pkg, label = label, short = short, packages = listOf(pkg),
                    activity = activity, action = "android.intent.action.VIEW",
                    handoff = Handoff.URI_DATA, family = Family.SKYLINE, home = home,
                )
                else -> Host(
                    id = pkg, label = label, short = short, packages = listOf(pkg),
                    activity = activity, action = "android.nfc.action.TECH_DISCOVERED",
                    handoff = Handoff.URI_DATA, family = Family.YUZU, home = home,
                )
            }
        }

        /**
         * 填包名自动探测：确认包已安装，找出最像"跑游戏"的 exported Activity
         * （名字带 Emulation 的优先，native 家族找 Launch），包名查不到或找不到返回 null。
         */
        fun detectCustom(ctx: android.content.Context, pkg: String, fam: String): Host? {
            if (pkg.isBlank()) return null
            val pm = ctx.packageManager
            val ai = try {
                pm.getApplicationInfo(pkg, 0)
            } catch (e: Exception) {
                return null
            }
            val label = try {
                pm.getApplicationLabel(ai).toString().ifBlank { pkg }
            } catch (e: Exception) {
                pkg
            }
            val acts = try {
                pm.getPackageInfo(pkg, android.content.pm.PackageManager.GET_ACTIVITIES)
                    .activities?.toList().orEmpty()
            } catch (e: Exception) {
                emptyList()
            }
            val launch = try {
                pm.getLaunchIntentForPackage(pkg)?.component?.className
            } catch (e: Exception) {
                null
            }
            val usable = acts.filter { it.exported || it.name == launch }
            // yuzu/skyline 系必须有名字带 Emulation 的 Activity 才算模拟器——
            // 否则随便一个 app（文件管理器等）都会被当成宿主。ryujinx 系的入口本来就
            // 叫 MainActivity（Kenji-NX），native 系叫 Launch，允许用启动 Activity 兜底。
            val pick = usable
                .firstOrNull { it.name.substringAfterLast('.').equals("EmulationActivity", true) }
                ?: usable.firstOrNull { it.name.contains("Emulation", true) }
                ?: (if (fam == "native") usable.firstOrNull { it.name.substringAfterLast('.').equals("Launch", true) } else null)
                ?: (if (fam == "ryujinx") launch?.let { l -> usable.firstOrNull { it.name == l } } else null)
                ?: return null
            val home = launch ?: acts.firstOrNull()?.name ?: return null
            return buildCustom(pkg, fam, pick.name, home, label)
        }

        /** 设置里存的自定义宿主列表（"包名|家族id"），逐个探测后返回可用条目。 */
        private fun customInstalled(ctx: android.content.Context): List<Host> {
            val entries = try {
                Store.state.value.customHosts
            } catch (e: Exception) {
                emptyList()
            }
            if (entries.isEmpty()) return emptyList()
            val out = ArrayList<Host>(entries.size)
            for (e in entries) {
                val pkg = e.substringBefore('|').trim()
                val fam = e.substringAfter('|', "yuzu").trim().ifEmpty { "yuzu" }
                if (out.any { it.pkg == pkg } || ALL.any { pkg in it.packages }) continue
                detectCustom(ctx, pkg, fam)?.let { out.add(it) }
            }
            return out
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
    /**
     * 只有清单条目、本机没有游戏文件（path 为空）：不能读文件、不能打开文件详情，
     * 启动时只能把标题 ID 交给宿主，由宿主自己找游戏（宿主库模式）。
     */
    val exportOnly: Boolean = false,
) {
    val key: String get() = if (path.isEmpty()) "tid:$titleId" else path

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
