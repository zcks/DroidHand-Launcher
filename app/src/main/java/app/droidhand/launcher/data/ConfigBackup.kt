package app.droidhand.launcher.data

import android.content.Context
import android.net.Uri
import android.util.Xml
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 换机用的配置导出/导入。
 *
 * 这个 launcher 的个性化数据：SharedPreferences（`droidhand.xml`：主页 pin、用户名/头像路径、封面
 * 路径、启动参数、分类覆盖…）、`filesDir/covers/` 里的封面图、`filesDir/avatars/` 里的
 * 用户头像、`filesDir/sounds/` 里的自定义音效、`filesDir/fonts/` 里的自定义字体
 * （prefs 里存的是绝对路径，文件不跟着走的话换机后这些都会退化）。
 * 导入时会把 prefs 里的旧 files 路径前缀改写成新设备的 filesDir，跨包名/跨设备也能用。
 * ROM、Steam 游戏都是从设备里重新扫出来的，不需要备份。
 */
object ConfigBackup {

    private const val PREFS = "shared_prefs/droidhand.xml"
    private const val COVERS = "covers/"
    private const val AVATARS = "avatars/"
    private const val SOUNDS = "sounds/"
    private const val FONTS = "fonts/"
    private val EXTRA_DIRS = listOf(SOUNDS to "sounds", FONTS to "fonts")

    data class Result(val ok: Boolean, val message: String)

    fun export(ctx: Context, dest: Uri): Result {
        return try {
        val prefs = File(ctx.filesDir.parentFile, PREFS)
        if (!prefs.isFile) return Result(false, "还没找到配置，先用一会儿再导出")
        val covers = File(ctx.filesDir, "covers")
        val stream = ctx.contentResolver.openOutputStream(dest) ?: return Result(false, "打不开目标文件")
        ZipOutputStream(stream.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(PREFS))
            prefs.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()

            covers.listFiles()?.filter { it.isFile }?.forEach { f ->
                zip.putNextEntry(ZipEntry(COVERS + f.name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }

            // 头像：prefs 里存 `files/avatars/u_<id>_<时间戳>.jpg` 的绝对路径，这个目录一起带走，
            // 导入时会按新设备 filesDir 改写路径前缀。
            val avatars = File(ctx.filesDir, "avatars")
            avatars.listFiles()?.filter { it.isFile }?.forEach { f ->
                zip.putNextEntry(ZipEntry(AVATARS + f.name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }

            // 自定义音效 / 字体：同样是 prefs 里存绝对路径，文件一并带走。
            val extraCounts = LinkedHashMap<String, Int>()
            for ((prefix, dirName) in EXTRA_DIRS) {
                val dir = File(ctx.filesDir, dirName)
                val files = dir.listFiles()?.filter { it.isFile } ?: emptyList()
                extraCounts[dirName] = files.size
                files.forEach { f ->
                    zip.putNextEntry(ZipEntry(prefix + f.name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }

            val meta = JSONObject()
                .put("app", "droidhand-launcher")
                .put("version", appVersion(ctx))
                .put("exportedAt", System.currentTimeMillis())
                .put("covers", covers.listFiles()?.count { it.isFile } ?: 0)
                .put("avatars", avatars.listFiles()?.count { it.isFile } ?: 0)
                .put("sounds", extraCounts["sounds"] ?: 0)
                .put("fonts", extraCounts["fonts"] ?: 0)
            zip.putNextEntry(ZipEntry("meta.json"))
            zip.write(meta.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        Result(true, "配置已导出")
        } catch (e: Exception) {
            Result(false, "导出失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun import(ctx: Context, src: Uri): Result {
        val staging = File(ctx.cacheDir, "config-import-" + System.nanoTime()).apply { mkdirs() }
        return try {
            val input = ctx.contentResolver.openInputStream(src) ?: return Result(false, "打不开这个文件")
            val prefsFile = File(staging, "droidhand.xml")
            val coverDir = File(staging, "covers").apply { mkdirs() }
            val avatarDir = File(staging, "avatars").apply { mkdirs() }
            val extraDirs = EXTRA_DIRS.associate { (prefix, dirName) ->
                prefix to File(staging, dirName).apply { mkdirs() }
            }
            var prefsOk = false
            var coverCount = 0
            var avatarCount = 0
            var entryCount = 0
            var totalBytes = 0L
            val extraCounts = LinkedHashMap<String, Int>()
            fun addBytes(n: Long) {
                totalBytes += n
                if (totalBytes > MAX_TOTAL_BYTES) throw IllegalArgumentException("配置包解压后过大")
            }
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (++entryCount > MAX_ENTRIES) return Result(false, "配置包条目过多")
                    when {
                        e.name == PREFS -> {
                            prefsFile.outputStream().use { copyEntry(zip, it, MAX_PREFS_BYTES) }
                            prefsOk = prefsFile.length() > 0
                            addBytes(prefsFile.length())
                        }
                        e.name.startsWith(COVERS) -> {
                            val name = e.name.removePrefix(COVERS)
                            if (validEntryName(name)) {
                                val target = File(coverDir, name)
                                target.outputStream().use { copyEntry(zip, it, MAX_IMAGE_BYTES) }
                                addBytes(target.length())
                                coverCount++
                            }
                        }
                        e.name.startsWith(AVATARS) -> {
                            val name = e.name.removePrefix(AVATARS)
                            if (validEntryName(name)) {
                                val target = File(avatarDir, name)
                                target.outputStream().use { copyEntry(zip, it, MAX_IMAGE_BYTES) }
                                addBytes(target.length())
                                avatarCount++
                            }
                        }
                        else -> {
                            val hit = EXTRA_DIRS.firstOrNull { e.name.startsWith(it.first) }
                            if (hit != null) {
                                val name = e.name.removePrefix(hit.first)
                                if (validEntryName(name)) {
                                    val target = File(extraDirs.getValue(hit.first), name)
                                    target.outputStream().use { copyEntry(zip, it, MAX_EXTRA_BYTES) }
                                    addBytes(target.length())
                                    extraCounts[hit.second] = (extraCounts[hit.second] ?: 0) + 1
                                }
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            if (!prefsOk) return Result(false, "包里没有 droidhand.xml，不是本启动器的配置")
            val values = parsePrefs(prefsFile) ?: return Result(false, "droidhand.xml 格式不合法")

            // 先把图片拷到正式目录，再一次性替换 SharedPreferences；这样任何一步失败都不会
            // 留下“磁盘已经换了、内存还是旧配置”的状态。
            val coversDir = File(ctx.filesDir, "covers").apply { mkdirs() }
            val avatarsDir = File(ctx.filesDir, "avatars").apply { mkdirs() }
            coverDir.listFiles()?.filter { it.isFile }?.forEach {
                it.copyTo(File(coversDir, it.name), overwrite = true)
            }
            avatarDir.listFiles()?.filter { it.isFile }?.forEach {
                it.copyTo(File(avatarsDir, it.name), overwrite = true)
            }
            for ((prefix, dirName) in EXTRA_DIRS) {
                val dstDir = File(ctx.filesDir, dirName).apply { mkdirs() }
                extraDirs.getValue(prefix).listFiles()?.filter { it.isFile }?.forEach {
                    it.copyTo(File(dstDir, it.name), overwrite = true)
                }
            }
            // 只改写明确存有应用内部路径的字段；不要动 roots 等外部目录。
            val filesDir = ctx.filesDir.absolutePath.trimEnd('/') + "/"
            val rebased = values.mapValues { (k, v) ->
                if (v is String && k in PATH_KEYS) rebasePath(v, filesDir) else v
            }
            if (!applyPrefs(ctx, rebased)) return Result(false, "写入配置失败")
            Store.init(ctx)
            val parts = mutableListOf("$coverCount 张封面", "$avatarCount 个头像")
            for ((_, dirName) in EXTRA_DIRS) {
                val n = extraCounts[dirName] ?: 0
                if (n > 0) {
                    val label = when (dirName) {
                        "sounds" -> "个音效"
                        else -> "个字体"
                    }
                    parts += "$n $label"
                }
            }
            Result(true, "已恢复配置（" + parts.joinToString("、") + "）")
        } catch (e: Exception) {
            Result(false, "导入失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            staging.deleteRecursively()
        }
    }

    private const val MAX_PREFS_BYTES = 4 * 1024 * 1024
    private const val MAX_IMAGE_BYTES = 32 * 1024 * 1024
    private const val MAX_EXTRA_BYTES = 32 * 1024 * 1024
    private const val MAX_ENTRIES = 4096
    private const val MAX_TOTAL_BYTES = 256L * 1024 * 1024

    /** 只有这些 prefs 字段可能包含应用内部 filesDir 的绝对路径。 */
    private val PATH_KEYS = setOf(
        "covers", "profiles", "users", "userAvatar", "fontPath", "sfxMove", "sfxConfirm", "sfxBack",
    )

    /** 把应用内部 filesDir 前缀（/data/data/<pkg>/files/ 或 /data/user/<n>/<pkg>/files/）换成新设备的 filesDir。 */
    internal fun rebasePath(text: String, filesDir: String): String {
        if (!text.contains("/files/")) return text
        return Regex("/data/(?:data|user/\\d+|user_de/\\d+)/[^/\"']+/files/").replace(text) { filesDir }
    }

    private fun copyEntry(input: java.io.InputStream, out: java.io.OutputStream, limit: Int) {
        val buf = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) throw IllegalArgumentException("文件过大")
            out.write(buf, 0, n)
        }
    }

    internal fun validEntryName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." &&
            !name.contains('/') && !name.contains('\\') && !name.contains("..")

    /** 只读取本 launcher 会写出的基础类型；未知/损坏节点直接判失败。 */
    private fun parsePrefs(file: File): Map<String, Any>? {
        val out = LinkedHashMap<String, Any>()
        return try {
            val parser = Xml.newPullParser()
            file.inputStream().use { input ->
                parser.setInput(input, null)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        val name = parser.getAttributeValue(null, "name")
                        when (parser.name) {
                            "string" -> if (name != null) out[name] = parser.nextText()
                            "boolean" -> {
                                val v = parser.getAttributeValue(null, "value")?.toBooleanStrictOrNull() ?: return null
                                if (name != null) out[name] = v
                            }
                            "int" -> {
                                val v = parser.getAttributeValue(null, "value")?.toIntOrNull() ?: return null
                                if (name != null) out[name] = v
                            }
                            "long" -> {
                                val v = parser.getAttributeValue(null, "value")?.toLongOrNull() ?: return null
                                if (name != null) out[name] = v
                            }
                            "float" -> {
                                val v = parser.getAttributeValue(null, "value")?.toFloatOrNull() ?: return null
                                if (name != null) out[name] = v
                            }
                            "set" -> return null
                        }
                    }
                    event = parser.next()
                }
            }
            out
        } catch (e: Exception) {
            null
        }
    }

    private fun applyPrefs(ctx: Context, values: Map<String, Any>): Boolean {
        val sp = ctx.getSharedPreferences("droidhand", Context.MODE_PRIVATE)
        val ed = sp.edit().clear()
        for ((k, v) in values) {
            when (v) {
                is String -> ed.putString(k, v)
                is Boolean -> ed.putBoolean(k, v)
                is Int -> ed.putInt(k, v)
                is Long -> ed.putLong(k, v)
                is Float -> ed.putFloat(k, v)
            }
        }
        return ed.commit()
    }

    private fun appVersion(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "unknown"
    } catch (e: Exception) {
        "unknown"
    }
}
