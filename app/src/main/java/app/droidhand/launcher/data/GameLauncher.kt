package app.droidhand.launcher.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * The one thing this app exists for: hand a game file to whatever app can actually run it.
 *
 * Banana and Peanuts are frontends and take `--es game <path>`. The yuzu family (Eden, Suyu,
 * Lemon, Sudachi, yuzu) takes a content URI as the intent's data with a read grant; the Ryujinx one
 * (Kenji-NX) takes the same URI in a `bootPath` extra.
 */
object GameLauncher {

    /**
     * 上一次 [launch] 失败的可读原因；成功、尚未启动或正在启动时为 null。
     * 失败原因区分：没有应用接住（附尝试过的类名与异常）、文件不存在/无法生成 content URI、
     * grantUriPermission 失败、以及具体 activity 启动异常。UI 可直接展示或写进 [ScanLog]。
     */
    @Volatile
    var lastError: String? = null

    fun installed(ctx: Context, host: Host): Boolean = Host.installed(ctx).any { it.id == host.id }

    fun version(ctx: Context, host: Host): String? = try {
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageInfo(host.pkg, 0).versionName
    } catch (e: Exception) {
        null
    }

    /**
     * [userArgs] 是用户敲的参数串（[Args] 的写法），合成后放在启动器自己的 extras 之后
     * 注入——顺序保证用户开关要取值时取到的是他敲的词，永远不会是游戏路径。
     */
    fun launch(ctx: Context, entry: GameEntry, host: Host, userArgs: String = ""): Boolean {
        lastError = null
        val extras = Args.parse(userArgs, ownKeys = Args.OWN_KEYS + (host.extra ?: "game"))
        val ok = when (host.handoff) {
            Handoff.PATH_EXTRA -> launchPath(ctx, entry, host, extras)
            Handoff.URI_DATA -> launchUri(ctx, entry, host, extras)
            Handoff.URI_EXTRA -> launchUri(ctx, entry, host, extras)
        }
        if (ok) {
            // Hand-off succeeded: remember the host so returning to HOME can reap its processes.
            lastError = null
            SessionGuard.mark(ctx, host.packages, "emu")
        }
        // 成功/失败都记一行诊断日志；失败原因就是最后一条失败路径写下的 lastError。
        ScanLog.logLaunch(ctx, entry, host, ok, lastError ?: "")
        return ok
    }

    /** `--es game <path>`: the frontends' own contract (`FRONTENDS.md`), and they accept folders. */
    private fun launchPath(ctx: Context, entry: GameEntry, host: Host, extras: List<Args.Extra>): Boolean {
        val fails = ArrayList<String>(2)
        for (cls in listOf(host.activity) + host.fallbacks) {
            val intent = Args.apply(
                Intent(host.action)
                    .setClassName(host.pkg, cls)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(host.extra ?: "game", entry.path),
                extras,
            )
            val err = startForLaunch(ctx, intent, cls)
            if (err == null) return true
            fails.add(err)
        }
        // banana 的主/备类是同一个名字，重复的尝试不必在原因里写两遍；尝试次数不变。
        lastError = "没有应用接住：" + fails.distinct().joinToString("；")
        return false
    }

    /**
     * 宿主库模式：游戏文件不在这个手机的共享目录里（在宿主自己的私有目录），只能把标题 ID
     * 交给宿主，由宿主自己去找游戏。
     *
     * 只有 [Host.titleIdExtra] 非空的宿主才试；失败原因与 [launch] 一样写进 [lastError]
     * 和启动日志。
     */
    fun launchTitleId(ctx: Context, host: Host, titleId: String, userArgs: String = ""): Boolean {
        lastError = null
        val key = host.titleIdExtra
        if (key == null) {
            lastError = "${host.label} 还不支持按标题 ID 启动"
            return false
        }
        val tid = titleId.uppercase()
        val extras = Args.parse(userArgs, ownKeys = Args.OWN_KEYS + key)
        val fails = ArrayList<String>(2)
        for (cls in listOf(host.activity) + host.fallbacks) {
            val intent = Args.apply(
                Intent(host.action)
                    .setClassName(host.pkg, cls)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(key, tid),
                extras,
            )
            val err = startForLaunch(ctx, intent, cls)
            if (err == null) {
                lastError = null
                SessionGuard.mark(ctx, host.packages, "emu")
                ScanLog.write(ctx, "launch", "launch TID $tid -> ${host.label}（宿主库）")
                return true
            }
            fails.add(err)
        }
        lastError = "没有应用接住：" + fails.distinct().joinToString("；")
        ScanLog.write(ctx, "launch", "launch TID $tid -> ${host.label} FAILED | $lastError")
        return false
    }

    /**
     * Everything but the frontends reads the game through a content URI. Our own provider serves it,
     * so no SAF folder grant is needed; the emulator gets a one-shot read permission on it.
     */
    private fun launchUri(ctx: Context, entry: GameEntry, host: Host, extras: List<Args.Extra>): Boolean {
        val uri = uriFor(ctx, entry.path)
        if (uri == null) {
            // 文件不存在，或 FileProvider 不给这个路径授权：对用户是同一个可读原因。
            lastError = "文件不存在或无法授权：${entry.path}"
            return false
        }
        val intent = Args.apply(
            Intent(host.action)
                .setClassName(host.pkg, host.activity)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
            extras,
        )
        if (host.handoff == Handoff.URI_EXTRA) {
            intent.putExtra(host.extra ?: "bootPath", uri.toString())
            // A read grant only travels with an intent's data or clip, never with an extra alone.
            intent.clipData = ClipData.newRawUri("game", uri)
        } else {
            intent.setDataAndType(uri, "application/octet-stream")
        }
        try {
            ctx.grantUriPermission(host.pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            lastError = "grantUriPermission 失败：${host.packages}"
            return false
        }
        val err = startForLaunch(ctx, intent, host.launchComponent)
        if (err != null) {
            lastError = "启动失败：$err"
            return false
        }
        return true
    }

    /** A `content://` URI for a file on shared storage that another app can be granted to read. */
    private fun uriFor(ctx: Context, path: String): Uri? {
        val f = File(path)
        if (!f.exists()) return null
        return try {
            FileProvider.getUriForFile(ctx, ctx.packageName + ".gamefiles", f)
        } catch (e: Exception) {
            null
        }
    }

    /** Opens the host's own home screen, for the "go and press Prepare" detour. */
    fun openHome(ctx: Context, host: Host): Boolean {
        val intent = Intent(Intent.ACTION_MAIN)
            .setClassName(host.pkg, host.home)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = tryStart(ctx, intent)
        if (ok) SessionGuard.mark(ctx, host.packages, "emu")
        return ok
    }

    /** `--es add_game <path>`: what the host's own Add game button does, without the picker. */
    fun addGame(ctx: Context, entry: GameEntry, host: Host): Boolean {
        if (host.family != Family.NATIVE) return openHome(ctx, host)
        val intent = Intent(Intent.ACTION_MAIN)
            .setClassName(host.pkg, host.home)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("add_game", entry.path)
        val ok = tryStart(ctx, intent)
        if (ok) SessionGuard.mark(ctx, host.packages, "emu")
        return ok
    }

    private fun tryStart(ctx: Context, intent: Intent): Boolean = try {
        ctx.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    /**
     * 给 [launch] 的各条路径用：成功返回 null，失败返回可读原因（异常类型 + 具体组件）。
     * 与 [tryStart] 的差别是多带出原因、并兜住其它启动异常；[openHome]/[addGame] 仍走 [tryStart]。
     */
    private fun startForLaunch(ctx: Context, intent: Intent, component: String): String? = try {
        ctx.startActivity(intent)
        null
    } catch (e: ActivityNotFoundException) {
        "ActivityNotFoundException：$component"
    } catch (e: SecurityException) {
        "SecurityException：$component" + (e.message?.let { "（$it）" } ?: "")
    } catch (e: Exception) {
        e.javaClass.simpleName + "：$component" + (e.message?.let { "（$it）" } ?: "")
    }
}
