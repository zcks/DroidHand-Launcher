package app.droidhand.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 自更新：拉清单 → 比版本 → 下载 → 校验 sha256 → 拉起系统安装器。
 *
 * 服务端约定（见 update.json）：UTF-8 无 BOM、严格 JSON，字段 versionCode / versionName /
 * apk / sha256 / size / notes；apk 是完整 https 地址，不带查询参数。APK 同名覆盖且带
 * 一天缓存，所以这里每次都带 Cache-Control: no-cache，并且下载后必须核对 sha256。
 */
object Updater {

    /** 实际使用的清单地址：只认设置里手填的地址；空 = 未配置。 */
    fun resolveUrl(settings: Settings): String = settings.updateUrl.trim()

    data class Manifest(
        val versionCode: Long,
        val versionName: String,
        val apkUrl: String,
        val sha256: String,
        val size: Long,
        val notes: String,
    )

    class UpdateError(message: String) : Exception(message)

    /** 当前安装包的 versionCode；取不到时按 0 处理（服务端一定比它新）。 */
    fun currentVersionCode(ctx: Context): Long = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
    } catch (e: PackageManager.NameNotFoundException) {
        0L
    }

    suspend fun fetchManifest(url: String): Manifest = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://")) throw UpdateError("更新源地址必须以 https:// 开头")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 12_000
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code != 200) throw UpdateError("清单返回 HTTP $code")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                val sb = StringBuilder()
                val buf = CharArray(4096)
                while (true) {
                    val n = r.read(buf)
                    if (n < 0) break
                    sb.append(buf, 0, n)
                    if (sb.length > 8192) throw UpdateError("清单超过 8KB")
                }
                sb.toString()
            }
            val o = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw UpdateError("清单不是合法 JSON")
            }
            val vc = o.optLong("versionCode", 0)
            val apk = o.optString("apk").trim()
            val sha = o.optString("sha256").trim().lowercase()
            if (vc <= 0) throw UpdateError("清单缺少 versionCode")
            if (!apk.startsWith("https://")) throw UpdateError("apk 地址必须是 https")
            if (sha.length != 64) throw UpdateError("sha256 格式不对")
            Manifest(
                versionCode = vc,
                versionName = o.optString("versionName").trim().ifEmpty { vc.toString() },
                apkUrl = apk,
                sha256 = sha,
                size = o.optLong("size", 0),
                notes = o.optString("notes").trim(),
            )
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 下载到 cacheDir/update/。返回已校验的文件；progress 为 0..100（-1 表示大小未知）。
     * 取消时由调用方取消协程，循环里的 ensureActive 负责尽快退出。
     */
    suspend fun download(ctx: Context, m: Manifest, progress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() } // 同名旧包可能被 CDN 缓存，先清掉
            val file = File(dir, "DroidHand-latest.apk")
            val conn = (URL(m.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 30_000
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
            }
            try {
                val code = conn.responseCode
                if (code != 200) throw UpdateError("下载返回 HTTP $code")
                val total = if (conn.contentLength > 0) conn.contentLength.toLong() else m.size
                val maxBytes = if (m.size > 0) m.size else 256L * 1024 * 1024
                val digest = MessageDigest.getInstance("SHA-256")
                var done = 0L
                conn.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            done += n
                            if (done > maxBytes) throw UpdateError("下载文件过大")
                            if (total > 0) progress(((done * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
                if (m.size > 0 && done != m.size) {
                    file.delete()
                    throw UpdateError("大小不符：期望 ${m.size}，实际 $done")
                }
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                if (hex != m.sha256) {
                    file.delete()
                    throw UpdateError("sha256 不匹配，请重试")
                }
                file
            } catch (e: Exception) {
                file.delete()
                throw e
            } finally {
                conn.disconnect()
            }
        }

    /**
     * 已经下好且校验过的包：授权「未知来源」回来后会重新走 商店 → 检查 → 下载，
     * 有这个就不用再拖一遍 50MB。校验失败返回 null，让调用方重下。
     */
    suspend fun findCached(ctx: Context, m: Manifest): File? = withContext(Dispatchers.IO) {
        val f = File(File(ctx.cacheDir, "update"), "DroidHand-latest.apk")
        if (!f.isFile) return@withContext null
        if (m.size > 0 && f.length() != m.size) return@withContext null
        val hex = try {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            return@withContext null
        }
        if (hex == m.sha256) f else null
    }

    fun canInstall(ctx: Context): Boolean =
        ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(ctx: Context) {
        val i = Intent(
            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${ctx.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    /** 拉起系统安装器；返回 false 表示没装成（权限/无安装器）。 */
    fun install(ctx: Context, file: File): Boolean {
        if (!canInstall(ctx)) return false
        return try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.gamefiles", file)
            val i = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * root 静默安装：`pm install -r --dont-kill` 不弹任何窗口，直接覆盖安装（要求新包与本包同签名，
     * 自己的发布包都是同一 keystore）。下载前的 sha256 校验已在 download() 完成；
     * `pm install` 失败返回 false，由调用方回退 install() 走系统安装器。
     *
     * 不走 SessionGuard.su：它的 8 秒上限是按 du/df 这类快命令定的，而 50MB 包在慢设备上
     * `pm install` 能跑十几秒，8 秒就判失败会让静默安装形同虚设。这里单独等待（最多 3 分钟），
     * 以 `pm` 自己的退出码为准。
     *
     * redroid 实测的坑（Android 12 + setuid root 的 su）：
     * 1. app 进程的 capability bounding set 是 0，su 子进程只有 euid=0、没有任何 cap：
     *    写不了 app 私有目录里的新文件，也写不了 cgroup.procs（system 所有），
     *    所以「setsid + 迁 cgroup 逃逸」这条路走不通。
     * 2. 覆盖安装默认会 force-stop 并连 cgroup（/uid_<x>/pid_<pid>）一起杀，helper 活不过 pm，
     *    所以必须加 `--dont-kill`；装成功后主进程自己退出（root 无 CAP_KILL，杀不动自己），
     *    而主进程一死，它所在 cgroup 会被系统整组清掉（实测 setsid 也逃不掉）——
     *    同组的 helper 等不到 `am start`。
     *    因此「装完拉起」交给独立进程 `:upd` 的 UpdateHelperService（独立 cgroup，主进程
     *    退出后仍活着），由它用 root `am start` 把新版本主界面拉回来；
     * 3. 退出码走 stdout 的 `RC=<n>`，失败时 app 读到 RC=1 后回退系统安装器。
     */
    suspend fun installSilent(ctx: Context, file: File): Boolean = withContext(Dispatchers.IO) {
        // 关闭 Root 增强/未授权时不调用 su，直接回退系统安装器。
        if (!RootEnhance.active()) return@withContext false
        // 静默安装只负责「装」；装成功后主进程退出、由 :upd 进程里的助手 am start 拉起。
        val cmd = "pm install -r --dont-kill \"${file.absolutePath}\" >/dev/null 2>&1; rc=\$?; echo RC=\$rc"
        for (bin in arrayOf("su", "/system/bin/su")) {
            val p = try {
                Runtime.getRuntime().exec(arrayOf(bin, "-c", cmd))
            } catch (e: Exception) {
                continue
            }
            val q = java.util.concurrent.LinkedBlockingQueue<String>()
            try {
                // 逐行读 stdout：只在看到 RC=<n> 的时刻做决定，不等 helper 退出——成功时
                // helper 还在等本进程退出，之后才 am start。两个管道各自后台抽干。
                val t1 = Thread { try { p.inputStream.bufferedReader().forEachLine { q.offer(it) } } catch (e: Exception) {}; q.offer("__EOF__") }
                val t2 = Thread { try { p.errorStream.bufferedReader().readText() } catch (e: Exception) {} }
                t1.isDaemon = true
                t2.isDaemon = true
                t1.start()
                t2.start()
                var rc: Int? = null
                val deadline = System.currentTimeMillis() + 180_000L
                while (System.currentTimeMillis() < deadline) {
                    val line = q.poll(deadline - System.currentTimeMillis(), java.util.concurrent.TimeUnit.MILLISECONDS) ?: break
                    if (line == "__EOF__") break
                    val m = Regex("RC=(\\d+)").find(line)
                    if (m != null) {
                        rc = m.groupValues[1].toIntOrNull()
                        break
                    }
                }
                if (rc == null) {
                    // 超时/被拒：命令可能已经实际跑过，不再换另一个 su 重放 pm install。
                    try { p.destroy() } catch (e: Exception) {}
                    return@withContext false
                }
                if (rc == 0) {
                    // 先让独立进程 :upd 的助手真正就绪（写 marker），再退出自己；
                    // 没就绪就不杀主进程，避免“应用突然消失、桌面也拉不回来”。
                    val ready = File(ctx.cacheDir, "upd_helper_ready")
                    runCatching { ready.delete() }
                    val started = try {
                        ctx.startService(
                            android.content.Intent(ctx, app.droidhand.launcher.UpdateHelperService::class.java)
                                .putExtra("mainPid", android.os.Process.myPid())
                        ) != null
                    } catch (e: Exception) {
                        false
                    }
                    if (!started) return@withContext false
                    val waitUntil = System.currentTimeMillis() + 2_000L
                    while (System.currentTimeMillis() < waitUntil) {
                        if (ready.isFile) break
                        try { Thread.sleep(50) } catch (_: Exception) {}
                    }
                    return@withContext if (ready.isFile) {
                        try { Thread.sleep(150) } catch (_: Exception) {}
                        android.os.Process.killProcess(android.os.Process.myPid())
                        true // 正常情况下走不到这里（进程已退）
                    } else {
                        false
                    }
                }
                return@withContext false
            } catch (e: Exception) {
                try { p.destroy() } catch (e2: Exception) {}
                return@withContext false
            }
        }
        false
    }
}
