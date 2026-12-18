package app.droidhand.launcher.data

import android.content.Context
import android.graphics.BitmapFactory
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/** Title-ID art from the cover source the user configured. Downloads are cached locally and never block the scan. */
object AutoCovers {
    /** 规范化封面源基址：去空白、确保以 / 结尾；空串或非 https 地址返回 null（= 不联网下载）。 */
    fun baseOf(raw: String?): String? {
        val b = raw?.trim().orEmpty()
        if (!b.startsWith("https://")) return null
        return b.trimEnd('/') + "/"
    }
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val CONCURRENCY = 4
    // 1.0.286：失败/404 标记从 24h 缩短到 1h，封面库补齐后回到前端重扫就能较快重试。
    private const val MISS_TTL_MS = 60L * 60 * 1000
    private val TITLE_ID = Regex("^[0-9a-f]{16}$")

    private fun norm(titleId: String?): String? =
        titleId?.trim()?.lowercase()?.takeIf { TITLE_ID.matches(it) }

    private fun dir(ctx: Context): File = File(ctx.filesDir, "auto-covers").apply { mkdirs() }

    private fun isCached(file: File): Boolean {
        if (!file.isFile || file.length() < 4096) return false
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return opts.outWidth >= 256 && opts.outHeight >= 256
    }

    fun cached(ctx: Context, titleId: String?): File? {
        val id = norm(titleId) ?: return null
        return File(dir(ctx), "$id.jpg").takeIf(::isCached)
    }

    /** 丢掉指定 titleId 的自动封面缓存（含失败标记），供「刷新封面」强制重下。 */
    fun invalidate(ctx: Context, titleIds: List<String>) {
        val d = dir(ctx)
        titleIds.mapNotNull(::norm).distinct().forEach { id ->
            File(d, "$id.jpg").delete()
            File(d, "$id.miss").delete()
            File(d, "$id.tmp").delete()
        }
    }

    private fun recentMiss(dir: File, id: String): Boolean {
        val miss = File(dir, "$id.miss")
        return miss.isFile && System.currentTimeMillis() - miss.lastModified() < MISS_TTL_MS
    }

    /** Returns true if at least one new cover was saved. Network failures are retried on later scans. */
    suspend fun fetchMissing(ctx: Context, titleIds: List<String>, rawBase: String): Boolean = withContext(Dispatchers.IO) {
        val base = baseOf(rawBase) ?: return@withContext false
        val d = dir(ctx)
        val missing = titleIds.mapNotNull(::norm).distinct().filter { id ->
            !isCached(File(d, "$id.jpg")) && !recentMiss(d, id)
        }
        if (missing.isEmpty()) return@withContext false
        val changed = AtomicBoolean(false)
        val gate = Semaphore(CONCURRENCY)
        coroutineScope {
            missing.map { id ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        if (downloadOne(d, id, base)) changed.set(true)
                    }
                }
            }.awaitAll()
        }
        changed.get()
    }

    private fun downloadOne(dir: File, id: String, base: String): Boolean {
        val target = File(dir, "$id.jpg")
        if (isCached(target)) return false
        val tmp = File(dir, "$id.tmp")
        try {
            val connection = (URL(base + id + ".jpg").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "DroidHand")
            }
            try {
                val code = connection.responseCode
                if (code == 404) {
                    File(dir, "$id.miss").writeText("404")
                    return false
                }
                if (code !in 200..299) return false
                var total = 0
                connection.inputStream.use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_BYTES) return false
                            output.write(buf, 0, n)
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
            if (!isCached(tmp)) return false
            // 同目录 rename 覆盖旧文件是原子操作；失败时旧封面仍在。
            if (runCatching { Os.rename(tmp.absolutePath, target.absolutePath) }.isFailure) return false
            File(dir, "$id.miss").delete()
            if (target.length() < 1) return false
            return true
        } catch (_: Exception) {
            return false
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
