package app.droidhand.launcher.data

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.json.JSONObject
import java.io.File

/**
 * Steam 游戏（DroidDeck 宿主）。
 *
 * DroidDeck 有个「前端文件 / Frontend files」功能：它把**已安装的每款游戏**写成一个
 * 小文本文件放到用户指定的文件夹里——文件名是游戏名，内容是 DroidDeck 内部 id。这个功能
 * 是给 ES-DE、Daijisho、Cocoon 这类第三方前端用的（见 DroidDeck 仓库 docs/frontend-
 * integration.md），所以不涉及任何账号、也不需要读它的私有目录。
 *
 * 我们只读那个文件夹：
 * ```
 * /sdcard/DroidHand/DroidDeck/
 *   Neon Abyss.steam            → 788100
 *   .droiddeck-sync.json        → {"format":"droiddeck-game-files-v1","games":{...}}
 *   images/neon-abyss-icon.jpg  → 32px 兜底图标
 * ```
 * 优先读共享目录里的 DroidHand/DroidDeck，同时兼容旧约定目录 /sdcard/DroidHandSteam。
 *
 * 启动走 DroidDeck 导出的 FrontEndActivity；文档特别提醒不要用 `.MainActivity`（那是个
 * 可被禁用的图标别名）。app_id 必须用字符串传：DroidDeck 的 id 是 unsigned 64 位，
 * `--ei` 会在超过 2^31-1 时溢出。
 */
object SteamList {

    /** 「前端文件」同步目录：默认放在 DroidHand 共享目录的 DroidDeck 子目录。 */
    const val DIR = "/sdcard/DroidHand/DroidDeck"
    /** 旧版约定目录，仍作兼容扫描。 */
    const val LEGACY_DIR = "/sdcard/DroidHandSteam"

    /** 扫描顺序即优先级：同一 id 以靠前目录为准。 */
    val DIRS = listOf(DIR, LEGACY_DIR)

    /** DroidDeck 标准版包名；另外三个变体（PUBG/安兔兔/鲁大师）包名不同但类名一致。 */
    private val HOST_PKGS = listOf(
        "com.droiddeck.launcher",
        "com.tencent.ig",
        "com.antutu.benchmark.full",
        "com.ludashi.benchmark",
    )

    private const val ACTION = "com.droiddeck.launcher.LAUNCH_GAME"
    private const val ACTIVITY = "com.droiddeck.launcher.FrontEndActivity"

    /** 扩展名 → DroidDeck 的 game_source。 */
    private val SOURCES = linkedMapOf(
        "steam" to "STEAM",
        "epic" to "EPIC",
        "gog" to "GOG",
        "amazon" to "AMAZON",
        "xbox" to "XBOX",
        "ubisoft" to "UBISOFT",
        "ea" to "EA",
        "rockstar" to "ROCKSTAR",
        "battlenet" to "BATTLENET",
        "itch" to "ITCH",
        "gamejolt" to "GAMEJOLT",
        "pcgame" to "CUSTOM_GAME",
        "droiddeck" to "CUSTOM_GAME",
    )

    data class SteamGame(
        val id: String,
        val name: String,
        val source: String,
        val iconPath: String?,
        val file: String,
        /** 这条索引来自哪个「前端文件」目录（用于软件信息显示）。 */
        val dir: String = DIR,
    )

    fun host(ctx: Context): String? = HOST_PKGS.firstOrNull { pkgInstalled(ctx, it) }

    /** 是否是 DroidDeck 的任一发布变体包名（用于单局拦截/外部冲突识别）。 */
    fun isHostPackage(pkg: String): Boolean = pkg in HOST_PKGS

    /**
     * 目录指纹：文件名 + 大小 + 修改时间。只有变了才重新扫描应用列表，
     * 这样 DroidDeck 那边装/删游戏后，桌面上的卡片能自己长出来/消失。
     */
    fun signature(): String {
        val sb = StringBuilder()
        for (path in DIRS) {
            val dir = File(path)
            if (!dir.isDirectory) continue
            sb.append(path).append('@')
            val entries = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList()
            for (f in entries) {
                sb.append(f.name).append(':').append(f.length()).append(':').append(f.lastModified()).append(';')
            }
            val images = File(dir, "images").listFiles()?.size ?: 0
            sb.append("img=").append(images).append('|')
        }
        return sb.toString()
    }

    fun installed(ctx: Context): List<SteamGame> {
        host(ctx) ?: return emptyList()
        val byId = LinkedHashMap<String, SteamGame>()
        for (path in DIRS) {
            val dir = File(path)
            if (dir.isDirectory) scanDir(ctx, dir, byId)
        }
        return byId.values.sortedBy { it.name.lowercase() }
    }

    private fun scanDir(ctx: Context, dir: File, byId: LinkedHashMap<String, SteamGame>) {
        val dirPath = dir.absolutePath
        // 1. 索引文件（有就用它，名字更准）
        val index = File(dir, ".droiddeck-sync.json")
        if (index.isFile) {
            runCatching {
                val games = JSONObject(index.readText()).optJSONObject("games")
                if (games != null) {
                    for (file in games.keys()) {
                        val id = games.optString(file).trim()
                        if (!validId(id) || byId.containsKey(id)) continue
                        val ext = file.substringAfterLast('.', "").lowercase()
                        val source = SOURCES[ext] ?: continue
                        val name = file.substringBeforeLast('.').trim().ifBlank { id }
                        val fallback = iconFor(dir, file, name)
                        val art = if (source == "STEAM") artFor(ctx, id, fallback) else fallback
                        byId[id] = SteamGame(id, name, source, art, file, dirPath)
                    }
                }
            }
        }
        // 2. 目录里直接扫（索引缺失或过期时的兜底）
        dir.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            val ext = f.extension.lowercase()
            val source = SOURCES[ext] ?: return@forEach
            val id = runCatching { f.readText().trim() }.getOrNull() ?: return@forEach
            if (!validId(id) || byId.containsKey(id)) return@forEach
            val name = f.nameWithoutExtension.trim().ifBlank { id }
            val fallback = iconFor(dir, f.name, name)
            val art = if (source == "STEAM") artFor(ctx, id, fallback) else fallback
            byId[id] = SteamGame(id, name, source, art, f.name, dirPath)
        }
    }

    private fun validId(id: String): Boolean = id.isNotEmpty() && id.length <= 20 && id.all { it.isDigit() }

    /** images/<slug>-icon.jpg：DroidDeck 同步时顺手写的 32px 图标，作离线兜底。 */
    private fun iconFor(dir: File, fileName: String, name: String): String? {
        val slug = slugOf(name)
        val candidates = listOf(
            "$slug-icon.jpg", "$slug-icon.png",
            "${slugOf(fileName.substringBeforeLast('.'))}-icon.jpg",
        )
        for (c in candidates) {
            val f = File(dir, "images/$c")
            if (f.isFile) return f.absolutePath
        }
        return null
    }

    private fun slugOf(raw: String): String =
        raw.lowercase().map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
            .replace(Regex("-+"), "-").trim('-')

    /**
     * 卡片封面：优先用 Steam CDN 的 460x215 头图（按 appid 拼，不需登录），下载一次放进
     * 应用缓存；离线或失败就用 DroidDeck 同步过来的 32px 小图标。
     */
    /** 后台下载完成时回调（UI 收到后重新扫一次，卡片就从图标换成海报）。 */
    @Volatile
    var onArtReady: (() -> Unit)? = null

    private val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
    private val inflight = java.util.Collections.synchronizedSet(HashSet<String>())

    /** 联网总开关（来自设置「联网获取封面」）：关掉时不再排队下载海报；显式选图仍会联网。 */
    @Volatile
    var netEnabled: Boolean = true

    private fun cacheFile(ctx: Context, id: String) = File(ctx.cacheDir, "steamart/v3/$id.jpg")

    /** 只读缓存；没有就排进后台队列，本次先用图标顶上——网络绝不在主线程上跑。 */
    private fun artFor(ctx: Context, id: String, fallback: String?): String? {
        val hit = cacheFile(ctx, id)
        if (hit.isFile && hit.length() > 2048) return hit.absolutePath
        schedule(ctx, id)
        return fallback
    }

    private fun schedule(ctx: Context, id: String) {
        if (!netEnabled) return
        if (!inflight.add(id)) return
        val app = ctx.applicationContext
        pool.execute {
            var ok = false
            try {
                ok = downloadPoster(app, id)
            } catch (e: Throwable) {
                android.util.Log.w("SteamList", "poster $id failed: ${e.message}")
            } finally {
                inflight.remove(id)
            }
            if (ok) {
                android.os.Handler(android.os.Looper.getMainLooper()).post { onArtReady?.invoke() }
            }
        }
    }

    /**
     * 抓封面，按清晰度从高到低试：
     * `library_600x900_2x`（竖版 2 倍图，方形裁切后仍锐利）→ `library_600x900` → `header`
     * （460x215 长条，只是兜底）。都没有就交回调用方的 32px 图标。
     */
    private fun downloadPoster(ctx: Context, id: String): Boolean {
        val f = cacheFile(ctx, id)
        val urls = listOf(
            "https://cdn.cloudflare.steamstatic.com/steam/apps/$id/library_600x900_2x.jpg",
            "https://cdn.cloudflare.steamstatic.com/steam/apps/$id/library_600x900.jpg",
            "https://cdn.cloudflare.steamstatic.com/steam/apps/$id/header.jpg",
        )
        for (url in urls) {
            val done = runCatching {
                f.parentFile?.mkdirs()
                val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 15000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "DroidHand")
                }
                if (conn.responseCode != 200) {
                    conn.disconnect()
                    return@runCatching false
                }
                val tmp = File(f.parentFile, "$id.part")
                conn.inputStream.use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
                conn.disconnect()
                val ok = tmp.length() > 4096 && runCatching {
                    BitmapFactory.decodeFile(tmp.absolutePath) != null
                }.getOrDefault(false)
                if (ok) tmp.renameTo(f) else {
                    tmp.delete()
                    false
                }
            }.getOrDefault(false)
            if (done) return true
        }
        return false
    }

    fun drawable(path: String?): Drawable? {
        if (path == null) return null
        val bmp = runCatching { BitmapFactory.decodeFile(path) }.getOrNull() ?: return null
        return BitmapDrawable(null, bmp)
    }

    /** 站内启动：把 id 交给 DroidDeck，它自己去自己的存储里找本体。 */
    fun launch(ctx: Context, id: String, source: String): Boolean {
        val pkg = host(ctx) ?: return false
        val intent = Intent(ACTION)
            .setClassName(pkg, ACTIVITY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("app_id", id)          // 文档要求字符串，别用 --ei
            .putExtra("game_source", source)
        return try {
            ctx.startActivity(intent)
            true
        } catch (e: Exception) {
            // 少数版本只认 VIEW + droiddeck://game/<id>
            try {
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setClassName(pkg, ACTIVITY)
                        .setData(android.net.Uri.parse("droiddeck://game/$id"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            } catch (e2: Exception) {
                false
            }
        }
    }

    private fun pkgInstalled(ctx: Context, pkg: String): Boolean = try {
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: Exception) {
        false
    }
}
