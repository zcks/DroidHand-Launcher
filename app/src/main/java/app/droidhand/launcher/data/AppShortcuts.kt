package app.droidhand.launcher.data

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process

/** 一个应用声明的快捷方式（静态 / 动态）。 */
data class AppShortcut(val id: String, val label: String)

/**
 * 安卓应用快捷方式（App Shortcuts）：通过系统 LauncherApps 读取静态/动态快捷方式并在本机启动。
 * 只有当前默认桌面（HOME role）才有权限读取/启动；非默认桌面返回空并在界面降级提示。
 */
object AppShortcuts {
    private data class Cached(val at: Long, val list: List<AppShortcut>)
    private val cache = HashMap<String, Cached>()
    private const val CACHE_TTL_MS = 10_000L

    private fun launcherApps(ctx: Context): LauncherApps? =
        ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps

    /** 当前是否具备读取/启动应用快捷方式的权限（默认桌面）。 */
    fun hasPermission(ctx: Context): Boolean = runCatching {
        launcherApps(ctx)?.hasShortcutHostPermission() == true
    }.getOrDefault(false)

    /** 该包当前可用的静态 + 动态快捷方式；无权限/无快捷方式返回空。 */
    fun list(ctx: Context, pkg: String): List<AppShortcut> {
        if (pkg.isBlank() || pkg.startsWith("steam:")) return emptyList()
        val la = launcherApps(ctx) ?: return emptyList()
        if (!runCatching { la.hasShortcutHostPermission() }.getOrDefault(false)) return emptyList()
        val now = System.currentTimeMillis()
        synchronized(cache) {
            cache[pkg]?.let { c ->
                if (now - c.at in 0..CACHE_TTL_MS) return c.list
            }
        }
        val out = runCatching {
            val q = LauncherApps.ShortcutQuery()
                .setPackage(pkg)
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                )
            la.getShortcuts(q, Process.myUserHandle()).orEmpty().mapNotNull { si ->
                val id = si.id ?: return@mapNotNull null
                val label = (si.shortLabel ?: si.longLabel)?.toString()?.trim().orEmpty().ifEmpty { id }
                AppShortcut(id, label)
            }
        }.getOrDefault(emptyList())
        synchronized(cache) { cache[pkg] = Cached(now, out) }
        return out
    }

    /** 启动快捷方式；失败返回 false（例如快捷方式已失效）。 */
    fun start(ctx: Context, pkg: String, shortcutId: String): Boolean = runCatching {
        val la = launcherApps(ctx) ?: return false
        if (!la.hasShortcutHostPermission()) return false
        la.startShortcut(pkg, shortcutId, null, null, Process.myUserHandle())
        true
    }.getOrDefault(false)
}
