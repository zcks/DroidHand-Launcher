package app.droidhand.launcher.data

import android.content.res.AssetManager
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/**
 * 内置的游戏名 ↔ 标题 ID 索引（title-names.json）。
 * - [resolve]：仅当手动导入的文件 / 文件夹自身没有标题 ID 时，按显示名补全标题 ID，便于匹配封面与元数据；
 *   为避免 `ai`、`fe`、`cat` 这类 1–3 字符短键误匹配，只有归一化后长度 ≥ [MIN_RESOLVE_KEY_LEN] 的名字参与；
 * - [nameFor]：反向查名字，文件/文件夹名只有 16 位标题 ID 时用来显示可读游戏名（完整表仍保留）。
 *
 * 索引里的名字带抓取遗留的 `™` 被转成的 `tm`（如 "landtm deluxe"）和平台后缀
 * （"nintendo switch 2 edition"），查询时统一做归一化/去后缀再匹配。
 */
object TitleIds {
    @Volatile
    private var index: Map<String, String>? = null

    @Volatile
    private var names: Map<String, String>? = null

    private const val TID = "[0-9a-fA-F]{16}"
    private const val MIN_RESOLVE_KEY_LEN = 4

    private val PLATFORM_SUFFIXES = listOf(
        " nintendo switch 2 edition",
        " nintendo switch edition",
        " for nintendo switch",
        " nintendo switch",
    )

    fun resolve(assets: AssetManager?, name: String): String? {
        if (assets == null) return null
        return resolveIn(loadedIndex(assets), name)
    }

    /** 纯查表版本，便于 JVM 单元测试；只接受归一化长度 ≥ [MIN_RESOLVE_KEY_LEN] 的键。 */
    internal fun resolveIn(map: Map<String, String>, name: String): String? {
        val key = normalize(name)
        if (key.length < MIN_RESOLVE_KEY_LEN) return null
        for (v in keyVariants(key)) {
            if (v.length >= MIN_RESOLVE_KEY_LEN) map[v]?.let { return it }
        }
        return null
    }

    /** 标题 ID → 可读名字（title-names.json 反向查表）；查不到返回 null。 */
    fun nameFor(assets: AssetManager?, titleId: String?): String? {
        val tid = titleId?.trim()?.uppercase(Locale.ROOT) ?: return null
        if (!Regex(TID).matches(tid)) return null
        if (assets == null) return null
        return loadedNames(assets)[tid]
    }

    /** 名字是否只是 16 位标题 ID（没有可读标题时用）。 */
    fun looksLikeTitleId(name: String): Boolean = Regex(TID).matches(name.trim())

    private fun loadedIndex(assets: AssetManager): Map<String, String> {
        index?.let { return it }
        synchronized(this) {
            index?.let { return it }
            val loaded = runCatching {
                val map = HashMap<String, String>(32768)
                for ((rawKey, tid) in readPairs(assets)) {
                    val base = normalize(rawKey)
                    if (base.length < MIN_RESOLVE_KEY_LEN) continue
                    for (v in keyVariants(base)) {
                        if (v.length >= MIN_RESOLVE_KEY_LEN) map.putIfAbsent(v, tid)
                    }
                }
                map
            }.getOrNull() ?: emptyMap()
            index = loaded
            return loaded
        }
    }

    private fun loadedNames(assets: AssetManager): Map<String, String> {
        names?.let { return it }
        synchronized(this) {
            names?.let { return it }
            val loaded = runCatching {
                val map = HashMap<String, String>(24576)
                for ((rawKey, tid) in readPairs(assets)) {
                    val disp = displayName(rawKey) ?: continue
                    map.putIfAbsent(tid.uppercase(Locale.ROOT), disp)
                }
                map
            }.getOrNull() ?: emptyMap()
            names = loaded
            return loaded
        }
    }

    private fun readPairs(assets: AssetManager): List<Pair<String, String>> {
        val obj = JSONObject(
            assets.open("title-names.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        )
        val out = ArrayList<Pair<String, String>>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optString(k)
            if (v.isNotBlank() && Regex(TID).matches(v.trim())) out.add(k to v.trim())
        }
        return out
    }

    /** 归一化后的整名 + 去掉主机平台后缀后的变体，两个都进索引。 */
    private fun keyVariants(base: String): List<String> {
        if (PLATFORM_SUFFIXES.none { base.endsWith(it) }) return listOf(base)
        val out = ArrayList<String>(2)
        out.add(base)
        for (suf in PLATFORM_SUFFIXES) {
            if (base.endsWith(suf)) {
                val trimmed = base.removeSuffix(suf).trim()
                if (trimmed.isNotEmpty()) out.add(trimmed)
            }
        }
        return out
    }

    private fun normalize(s: String): String {
        var t = Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase(Locale.ROOT)
        // 名单里撇号被转成了 "s" 连写，查询侧也去掉撇号再统一成空格分词。
        t = t.replace(Regex("['’`]"), "")
        t = t.replace(Regex("[^a-z0-9]+"), " ").trim()
        // 抓取时 ™ 变成了跟在词尾的 tm（"zeldatm" / " landtm" / 单独 "tm"），匹配前去掉。
        t = t.replace(Regex("\\btm\\b"), " ")
        t = t.replace(Regex("([a-z]{2,})tm(?=\\s|$)"), "$1 ")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    /** 反向查表用的显示名：去掉 tm 与平台后缀，简单的标题式大小写。 */
    private fun displayName(rawKey: String): String? {
        // 先去掉抓取时 ™ 变成的 tm，否则 "switchtm 2 edition" 认不出平台后缀。
        var t = rawKey.lowercase(Locale.ROOT).replace(Regex("['’`]"), "").trim()
        t = t.replace(Regex("\\btm\\b"), " ")
        t = t.replace(Regex("([a-z]{2,})tm(?=\\s|$)"), "$1 ")
        t = t.replace(Regex("\\s+"), " ").trim()
        for (suf in PLATFORM_SUFFIXES) {
            if (t.endsWith(suf)) t = t.removeSuffix(suf).trim()
        }
        if (t.length < 2) return null
        val small = setOf("a", "an", "and", "at", "for", "in", "of", "on", "or", "the", "to", "with")
        return t.split(' ').mapIndexed { i, w ->
            if (i > 0 && w in small) w else w.replaceFirstChar { it.uppercase(Locale.ROOT) }
        }.joinToString(" ")
    }
}
