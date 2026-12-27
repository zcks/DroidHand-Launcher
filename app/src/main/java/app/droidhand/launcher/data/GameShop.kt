package app.droidhand.launcher.data

import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * 游戏商店：拉取用户手填的商店清单（JSON），把本地没有的已 build 包下载到共享目录
 * `DroidHand/<Host>/`。
 *
 * 清单地址与更新源 / 封面源一样不内置，由用户在 设置 → 联网与更新 → 商店源地址 手填：
 *  - 公网地址必须是 https；
 *  - 局域网 NAS（如 http://192.168.x.x:端口/store.json）允许 http，方便在家里直接下载大包。
 *
 * 只做「展示清单 + 下载安装 + 已安装判定」；下载只写共享目录，不改宿主，不自动执行。
 */
object GameShop {

    private const val MAX_MANIFEST_BYTES = 512 * 1024
    private const val MAX_ITEMS = 512
    private const val MAX_FILE_BYTES = 64L shl 30
    private const val MIN_FREE_MARGIN = 64L * 1024 * 1024
    private const val TMP_PREFIX = "."
    private const val TMP_SUFFIX = ".part"

    private val ALLOWED_HOSTS = setOf("peanuts", "banana")
    private val ALLOWED_FORMATS = setOf("nup", "nx", "nsp", "xci")
    private val TITLE_ID = Regex("^[0-9A-F]{16}$")
    private val SHA256 = Regex("^[0-9a-f]{64}$")

    /** 清单里的一条游戏。 */
    class Item(
        val id: String,
        /** 16 位大写十六进制标题 ID；可空（退化为按文件名匹配）。 */
        val titleId: String?,
        val title: String,
        val publisher: String?,
        val version: String?,
        /** peanuts / banana。 */
        val hostId: String,
        /** nup / nx / nsp / xci。 */
        val format: String,
        /** 落地到 DroidHand/<Host>/ 的文件名（已净化成 basename）。 */
        val file: String,
        val url: String,
        val size: Long,
        val sha256: String,
        val cover: String?,
        val description: String?,
    ) {
        val key: String get() = id
    }

    class Catalog(val name: String, val items: List<Item>)

    class ShopError(message: String) : Exception(message)

    /** 允许 https 任意地址；http 只允许局域网私有地址（NAS IP / localhost / .local），公网必须 https。 */
    fun urlAllowed(raw: String): Boolean {
        val u = try {
            URL(raw.trim())
        } catch (e: Exception) {
            return false
        }
        return when (u.protocol.lowercase(Locale.ROOT)) {
            "https" -> !u.host.isNullOrBlank()
            "http" -> isPrivateHost(u.host)
            else -> false
        }
    }

    internal fun isPrivateHost(host: String?): Boolean {
        val h = host?.lowercase(Locale.ROOT)?.trim('[', ']') ?: return false
        if (h == "localhost" || h.endsWith(".local")) return true
        val parts = h.split('.')
        if (parts.size != 4) return false
        val nums = parts.map { it.toIntOrNull() ?: return false }
        if (nums.any { it !in 0..255 }) return false
        return nums[0] == 10 || nums[0] == 127 ||
            (nums[0] == 192 && nums[1] == 168) ||
            (nums[0] == 172 && nums[1] in 16..31)
    }

    suspend fun fetchCatalog(url: String): Catalog = withContext(Dispatchers.IO) {
        val u = url.trim()
        if (u.isEmpty()) throw ShopError("未配置商店源地址")
        if (!urlAllowed(u)) throw ShopError("商店源地址必须以 https:// 开头（局域网可用 http://192.168.x.x:端口）")
        val conn = (URL(u).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code != 200) throw ShopError("清单返回 HTTP $code")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                val sb = StringBuilder()
                val buf = CharArray(4096)
                while (true) {
                    val n = r.read(buf)
                    if (n < 0) break
                    sb.append(buf, 0, n)
                    if (sb.length > MAX_MANIFEST_BYTES) throw ShopError("清单超过 ${MAX_MANIFEST_BYTES / 1024}KB")
                }
                sb.toString()
            }
            parseCatalog(text)
        } finally {
            conn.disconnect()
        }
    }

    /** 解析商店清单；单条非法游戏跳过，不影响其余条目。 */
    internal fun parseCatalog(text: String): Catalog {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw ShopError("清单不是合法 JSON")
        }
        val arr = root.optJSONArray("games") ?: throw ShopError("清单缺少 games 列表")
        val name = root.optString("name").trim().ifEmpty { "游戏商店" }
        val out = ArrayList<Item>(minOf(arr.length(), MAX_ITEMS))
        val ids = HashSet<String>()
        for (i in 0 until minOf(arr.length(), MAX_ITEMS)) {
            val o = arr.optJSONObject(i) ?: continue
            val rawTid = o.optString("titleId").trim().uppercase(Locale.ROOT)
            val titleId = rawTid.takeIf { TITLE_ID.matches(it) }
            if (rawTid.isNotEmpty() && titleId == null) continue
            val title = o.optString("title").trim().ifEmpty { titleId ?: "" }
            if (title.isEmpty()) continue
            val hostId = o.optString("host").trim().lowercase(Locale.ROOT)
                .ifEmpty { Host.guess(titleId)?.id ?: "" }
            if (hostId.isEmpty() || hostId !in ALLOWED_HOSTS) continue
            val format = o.optString("format").trim().lowercase(Locale.ROOT).ifEmpty { "nup" }
            if (format !in ALLOWED_FORMATS) continue
            val file = sanitizeFileName(o.optString("file").trim(), format) ?: continue
            val url = o.optString("url").trim()
            if (!urlAllowed(url)) continue
            val sha = o.optString("sha256").trim().lowercase(Locale.ROOT)
            if (!SHA256.matches(sha)) continue
            val size = o.optLong("size", 0L)
            if (size <= 0L || size > MAX_FILE_BYTES) continue
            val cover = o.optString("cover").trim().takeIf { it.isNotEmpty() && urlAllowed(it) }
            var id = o.optString("id").trim().ifEmpty { titleId ?: "$hostId:$file" }
            if (!ids.add(id)) {
                var n = 2
                while (!ids.add("$id#$n")) n++
                id = "$id#$n"
            }
            out.add(
                Item(
                    id = id,
                    titleId = titleId,
                    title = title,
                    publisher = o.optString("publisher").trim().ifEmpty { null },
                    version = o.optString("version").trim().ifEmpty { null },
                    hostId = hostId,
                    format = format,
                    file = file,
                    url = url,
                    size = size,
                    sha256 = sha,
                    cover = cover,
                    description = o.optString("description").trim().ifEmpty { null },
                )
            )
        }
        return Catalog(name, out)
    }

    /** 只接受 basename；拒绝路径穿越 / 隐藏文件 / 非法字符，并补齐扩展名。 */
    internal fun sanitizeFileName(raw: String, format: String): String? {
        if (raw.isEmpty() || raw.length > 160) return null
        if (raw.contains('/') || raw.contains('\\') || raw.contains("..")) return null
        val base = raw.trim().trim('\u0000')
        if (base.isEmpty() || base.startsWith(".")) return null
        if (base.any { it.code < 0x20 || it == ':' || it == '*' || it == '?' || it == '"' || it == '<' || it == '>' || it == '|' }) {
            return null
        }
        val ext = format.lowercase(Locale.ROOT)
        return if (base.lowercase(Locale.ROOT).endsWith(".$ext")) base else "$base.$ext"
    }

    /** 已安装判定：有标题 ID 时只按标题 ID 匹配；没有 ID 时才退回文件名。 */
    fun isInstalled(item: Item, games: List<GameEntry>): Boolean {
        val tid = item.titleId
        if (tid != null) return games.any { it.titleId?.uppercase(Locale.ROOT) == tid }
        return games.any { File(it.path).name.equals(item.file, ignoreCase = true) }
    }

    /** 目标宿主在共享目录下的子目录；不支持的宿主返回 null。 */
    fun targetDir(hostId: String): File? {
        val host = Host.ofOrNull(hostId) ?: return null
        if (!host.id.equals(hostId, ignoreCase = true)) return null
        return SharedGames.dirFor(host)
    }

    fun freeBytes(dir: File): Long = try {
        StatFs(dir.absolutePath).availableBytes
    } catch (e: Exception) {
        0L
    }

    fun sizeText(bytes: Long): String {
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        if (gb >= 1.0) return String.format(Locale.ROOT, "%.2f GB", gb)
        val mb = bytes / (1024.0 * 1024.0)
        if (mb >= 1.0) return String.format(Locale.ROOT, "%.1f MB", mb)
        return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    }

    fun hasSpace(dir: File, need: Long): Boolean = freeBytes(dir) > need + MIN_FREE_MARGIN

    fun tmpFile(dir: File, fileName: String): File = File(dir, TMP_PREFIX + fileName + TMP_SUFFIX)

    /**
     * 下载并校验到 `targetDir/fileName`。先写隐藏临时文件（扫描器会跳过 `.` 开头），
     * 校验 size 与 sha256 后改名；失败/取消删除临时文件。
     */
    suspend fun download(item: Item, targetDir: File, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        if (!urlAllowed(item.url)) throw ShopError("下载地址不允许（需要 https 或局域网 http）")
        if (!targetDir.isDirectory && !targetDir.mkdirs()) throw ShopError("无法创建目录：${targetDir.absolutePath}")
        val target = File(targetDir, item.file)
        // 每次下载用唯一临时文件：取消后立刻重下时，旧任务不能删掉/覆盖新任务的 .part。
        val part = File(targetDir, "$TMP_PREFIX${item.file}.${System.nanoTime()}$TMP_SUFFIX")
        val conn = (URL(item.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 30_000
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = conn.responseCode
            if (code != 200) throw ShopError("下载返回 HTTP $code")
            val contentLen = conn.contentLength
            if (contentLen > 0 && contentLen.toLong() != item.size) {
                throw ShopError("服务端文件大小不符：期望 ${item.size}，实际 $contentLen")
            }
            val total = if (contentLen > 0) contentLen.toLong() else item.size
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            conn.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (done > MAX_FILE_BYTES) throw ShopError("下载文件过大")
                        if (total > 0) progress(((done * 100) / total).toInt().coerceIn(0, 99))
                    }
                    out.flush()
                }
            }
            if (done != item.size) throw ShopError("大小不符：期望 ${item.size}，实际 $done")
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (hex != item.sha256) throw ShopError("sha256 不匹配")
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            progress(100)
            target
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }
}