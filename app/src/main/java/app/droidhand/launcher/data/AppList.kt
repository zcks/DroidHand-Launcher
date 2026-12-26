package app.droidhand.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build

/** One installed app that can be launched by its package name. */
data class AppInfo(
    val pkg: String,
    val label: String,
    val icon: Drawable?,
    val system: Boolean,
    /** Android's own declaration: the Play Store marks games with this category/flag. */
    val isGame: Boolean = false,
    /**
     * 非空表示这不是普通安卓包，而是 DroidDeck 里的 Steam/商店游戏；
     * 此时 [pkg] 形如 `steam:<id>`，启动要交给 DroidDeck 的 FrontEndActivity。
     */
    val steamId: String? = null,
    val steamSource: String? = null,
    /** 「前端文件」索引所在目录（DroidDeck 游戏用于软件信息显示）。 */
    val steamDir: String? = null,
    /** Steam 游戏 / Moonlight 串流游戏的封面文件（竖版海报/boxart 缓存）。普通应用为 null。 */
    val artPath: String? = null,
    /** Moonlight（原版 / 衍生版）串流游戏：真正的 Moonlight 包名。 */
    val moonlightPkg: String? = null,
    val moonlightHostUuid: String? = null,
    val moonlightHostName: String? = null,
    val moonlightAppId: Int? = null,
    val moonlightHdr: Boolean = false,
) {
    val key: String get() = "app:$pkg"

    val isSteam: Boolean get() = steamId != null

    val isMoonlight: Boolean get() = moonlightAppId != null
}

/**
 * Every app installed on the device, not just the ones with a desktop icon.
 *
 * `queryIntentActivities(MAIN/LAUNCHER)` alone misses a lot on a handheld: emulators and tools
 * often hide their icon, ship only a leanback launcher entry, or are filtered out by Android 11+
 * package visibility. So the drawer is built from the full installed-application list and the
 * launcher query is only used for its nicer labels and icons.
 */
object AppList {

    fun installed(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        val out = LinkedHashMap<String, AppInfo>()

        // 1. Apps the desktop itself would show: best labels, best icons, and a known entry point.
        val mainLauncher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val resolved = try {
            pm.queryIntentActivities(mainLauncher, PackageManager.MATCH_ALL)
        } catch (e: Exception) {
            emptyList()
        }
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == ctx.packageName) continue
            val info = applicationInfo(pm, pkg) ?: continue
            out[pkg] = AppInfo(
                pkg = pkg,
                label = label(pm, ri.loadLabel(pm)?.toString(), pkg),
                icon = try { ri.loadIcon(pm) } catch (e: Exception) { null },
                system = isSystem(info),
                isGame = isGame(info, pkg, label(pm, ri.loadLabel(pm)?.toString(), pkg)),
            )
        }

        // 2. Everything else that is installed. Third-party packages are kept even without a
        //    launcher icon (the drawer can still open them); system services without any activity
        //    are noise and are dropped.
        val all = try {
            pm.getInstalledApplications(0)
        } catch (e: Exception) {
            emptyList()
        }
        for (info in all) {
            val pkg = info.packageName ?: continue
            if (pkg == ctx.packageName || out.containsKey(pkg) || !info.enabled) continue
            val system = isSystem(info)
            val hasLeanback = try {
                pm.getLeanbackLaunchIntentForPackage(pkg) != null
            } catch (e: Exception) {
                false
            }
            val hasActivity = try {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities?.isNotEmpty() == true
            } catch (e: Exception) {
                false
            }
            // A system package without a home-screen entry is an internal screen (ctsshim,
            // backupconfirm, "Android 系统"…): listing 60 of those buries the real apps.
            // Third-party packages are kept even when their icon is hidden.
            val hasLauncher = try {
                pm.getLaunchIntentForPackage(pkg) != null
            } catch (e: Exception) {
                false
            }
            if (system && !hasLauncher && !hasLeanback) continue
            if (!hasLeanback && !hasActivity) continue
            val name = try { info.loadLabel(pm).toString() } catch (e: Exception) { pkg.substringAfterLast('.') }
            out[pkg] = AppInfo(
                pkg = pkg,
                label = label(pm, name, pkg),
                icon = try { info.loadIcon(pm) } catch (e: Exception) { null },
                system = system,
                isGame = isGame(info, pkg, name),
            )
        }

        // DroidDeck 的游戏：读它「前端文件」同步出来的小文本（文件名是游戏名，内容是 id）。
        // 放在这里而不是另一条链路，是为了复用现有卡片、封面占位、键位与选中逻辑。
        for (g in SteamList.installed(ctx)) {
            val key = "steam:${g.id}"
            out[key] = AppInfo(
                pkg = key,
                label = g.name,
                icon = SteamList.drawable(g.iconPath),
                system = false,
                isGame = true,
                steamId = g.id,
                steamSource = g.source,
                steamDir = g.dir,
                artPath = g.iconPath,
            )
        }

        return out.values.sortedWith(compareBy({ it.system }, { it.label.lowercase() }, { it.pkg }))
    }

    private fun applicationInfo(pm: PackageManager, pkg: String): ApplicationInfo? = try {
        pm.getApplicationInfo(pkg, 0)
    } catch (e: Exception) {
        null
    }

    private fun isSystem(info: ApplicationInfo): Boolean =
        (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0

    private fun isGame(info: ApplicationInfo, pkg: String, name: String): Boolean {
        val declared = (info.flags and ApplicationInfo.FLAG_IS_GAME) != 0 ||
            (Build.VERSION.SDK_INT >= 26 && info.category == ApplicationInfo.CATEGORY_GAME)
        if (declared) return true
        // Plenty of Android games/arcade frontends never set the Play category. A conservative
        // name check picks those up without turning ordinary tools into "games".
        val s = (name + " " + pkg).lowercase()
        return listOf("game", "emu", "游戏", "模拟器").any { s.contains(it) }
    }

    private fun label(pm: PackageManager, raw: String?, pkg: String): String =
        raw?.takeIf { it.isNotBlank() && it != pkg } ?: pkg.substringAfterLast('.')

    /**
     * Starts an app the way the home screen does. Hidden-icon apps get a second and third chance:
     * a leanback entry, then any exported MAIN activity from the package.
     */
    fun launch(ctx: Context, pkg: String): Boolean {
        // DroidDeck 的游戏没有普通启动入口，整条交给它的 FrontEndActivity。
        if (pkg.startsWith("steam:")) {
            val id = pkg.removePrefix("steam:")
            val g = SteamList.installed(ctx).firstOrNull { it.id == id } ?: return false
            return SteamList.launch(ctx, g.id, g.source)
        }
        return try {
            val pm = ctx.packageManager
        var intent = pm.getLaunchIntentForPackage(pkg)
        if (intent == null) intent = try {
            pm.getLeanbackLaunchIntentForPackage(pkg)
        } catch (e: Exception) {
            null
        }
        if (intent == null) {
            @Suppress("DEPRECATION")
            val candidates = pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).setPackage(pkg), PackageManager.MATCH_ALL
            )
            val act = candidates.firstOrNull()?.activityInfo
            if (act != null) intent = Intent(Intent.ACTION_MAIN).setComponent(ComponentName(pkg, act.name))
        }
        if (intent == null) {
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
            val act = info.activities?.firstOrNull { it.exported } ?: info.activities?.firstOrNull()
            if (act != null) intent = Intent(Intent.ACTION_MAIN).setComponent(ComponentName(pkg, act.name))
        }
        intent ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        SessionGuard.mark(ctx, listOf(pkg), "app")
            true
        } catch (e: Exception) {
            false
        }
    }
}
