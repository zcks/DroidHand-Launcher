package app.droidhand.launcher.data

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.max
import kotlin.math.min

/**
 * "游戏详情会自动搜刮介绍": look the title up on the open web and bring back one short blurb.
 *
 * 只用公开渠道：Steam 商店中文简介，以及百度/必应搜索结果里的一句干净描述。
 * 只用通用公开搜索接口。
 */
object GameIntro {

    data class Result(val text: String, val source: String)

    /** Bump when the parser changes: cached blurbs from older builds are ignored, not shown. */
    const val VERSION = 13
    fun encode(text: String): String = "v$VERSION|$text"
    fun decode(raw: String?): String? =
        raw?.takeIf { it.startsWith("v$VERSION|") }?.substringAfter('|')

    private const val UA_PC =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Safari/537.36"
    private const val UA_PHONE =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    private val INTRO_WORDS = listOf(
        "是一款", "由", "开发", "发行", "讲述", "系列", "玩家", "故事", "背景",
        "发售", "推出", "动作", "冒险", "角色", "主机", "移植", "画面", "世界",
    )

    private val CHROME_WORDS = listOf(
        "百度一下", "综合", "AI搜索", "笔记", "视频", "图片", "资源", "筛选", "问答",
        "资讯", "文档", "商品", "采购", "小说", "音乐", "排序方式", "发布时间",
        "24小时", "1周内", "1月内", "1年内", "重置", "javascript", "www.", "http",
        "订阅", "次播放", "哔哩哔哩", "下载", "安装", "贴吧", "登录", "注册",
        "网友", "评论", "扫码", "本站", "版权", "备案", "网盘", "破解", "在线观看",
        "立即下载", "点击进入", "百度安全验证", "cookie", "攻略", "博物馆", "收录",
        "天之前", "小时前", "天前", "周前", "月前", "年前",
    )

    private val SITE_WORDS = listOf(
        "网易订阅", "网易新闻", "百家号", "搜狐网", "腾讯网", "新浪网", "B站精选",
        "百度百科", "知乎", "游民星空", "3DM", "篝火营地", "IT之家", "手游之家",
    )

    /** 兼容旧调用：此前用于加载本地介绍库，现已无本地库。 */
    fun init(ctx: Context) {
        // 保留空函数，避免调用方改动。
    }

    fun fetch(name: String, alt: String? = null): Result? {
        // 只用备注/文件名：NUP 内部标题（alt）解析会串位（有用户实际遇到所有游戏都
        // 变成"合金装备崛起复仇"），不可靠，彻底不用。
        val candidates = listOf(name).filter { it.isNotBlank() }
        // 备注/中文名先走；dump 原始标题（多为英文，Steam 搜索秒回）兜底。
        for (cand in candidates) {
            val title = cleanTitle(cand)
            if (title.length < 2) continue
            // Steam 商店中文简介（appdetails l=schinese）：直连国内可用、发行商中文文案，
            // 质量远超网页抓段落——命中即返回。
            steamDetails(title)?.let { return Result(it, "Steam中文简介") }
        }
        val title = cleanTitle(name)
        if (title.length < 2) return null
        // Steam's search is English-oriented; asking it about a Chinese-only title just adds
        // a slow, certain-to-miss round trip.
        if (Regex("[A-Za-z]{4,}").containsMatchIn(title)) {
            steam(title)?.let { return Result(it, "Steam") }
        }
        baidu(title)?.let { return Result(it, "百度") }
        bing(title)?.let { return Result(it, "必应") }
        return null
    }

    /** Drop release junk so "侠盗猎车手 V ns特供版" searches as a title, not a filename. */
    private fun cleanTitle(name: String): String {
        var s = name.substringBefore('[').substringBefore('(')
            .replace(Regex("[._]+"), " ")
            .replace(Regex("\\bv?\\d+(\\.\\d+)+\\b", RegexOption.IGNORE_CASE), " ")
        for (tag in listOf(
            "ns特供版", "ns版", "简体中文", "中文版", "汉化版", "整合版",
            "特供版", "完全版", "豪华版", "简体", "汉化", "整合", "ns", "NSP", "XCI",
        )) {
            s = s.replace(Regex("[-_ \\[（]?" + Regex.escape(tag) + "[-_ \\]）]?", RegexOption.IGNORE_CASE), " ")
        }
        return s.trim().trim('-', '·', ':', '_').replace(Regex("\\s+"), " ").take(60)
    }

    private fun keyword(title: String): String {
        val latin = Regex("[A-Za-z0-9]{3,}").find(title)?.value
        if (latin != null) return latin.lowercase()
        return title.filter { it.code > 0x2E7F }.take(3).ifEmpty { title.take(3) }
    }

    /** One clean sentence: names the game, reads like a description, no search chrome. */
    private fun usable(s: String, key: String): Boolean {
        if (s.length !in 22..170) return false
        if (!s.contains(key, true)) return false
        if (!INTRO_WORDS.any { s.contains(it) }) return false
        if (CHROME_WORDS.any { s.contains(it, true) }) return false
        if (SITE_WORDS.any { s.contains(it) }) return false
        if (s.contains('…') || s.contains("阅读更多") || s.count { it == '《' } > 1) return false
        if (Regex("\\d{1,2}月\\d{1,2}日").containsMatchIn(s)) return false
        // "是……的一款……" is the shape of a real blurb; a bare "游戏" caption is not.
        return s.contains("是一款") || s.contains("发行") || s.contains("开发") ||
            s.contains("是由") || s.contains("讲述")
    }

    private fun score(s: String): Int =
        (if (s.contains("是一款")) 30 else 0) +
            (if (s.contains("发行") || s.contains("开发")) 10 else 0) +
            (if (s.contains("玩家")) 4 else 0) + s.length / 10

    private fun tidy(s: String): String {
        var t = s.trim()
        for (w in SITE_WORDS) t = t.replace(w, " ")
        t = t.replace(Regex("\\d{4}年\\d{1,2}月\\d{1,2}日"), " ")
        t = t.replace(Regex("\\d+次播放"), " ")
        // Baidu stitches several result captions together: "… 阅读更多 《下一个游戏》…".
        // Keep the last caption, which is the one that usually carries the full description.
        t = t.replace(Regex("^.*?(阅读更多|查看更多|更多内容)\\s*"), "")
        if (t.contains('…')) t = t.substringAfterLast('…')
        val first = t.indexOf('《')
        val last = t.lastIndexOf('《')
        if (first >= 0 && last > first) t = t.substring(last)
        t = t.replace(Regex("^[^\\p{L}\\p{N}《]+"), "")
        t = Regex("\\s+").replace(t, " ")
        return t.trim('，', ',', ' ', '·', '_', '|', '>')
    }

    /**
     * Search-result pages put navigation right in front of a caption, with no full stop between
     * them. Looking at a short window around each mention of the game cuts that prefix off, so
     * the real descriptive sentence is short enough to pass [usable].
     */
    private fun bestSentence(text: String, key: String): String? {
        val found = LinkedHashMap<String, String>()
        var pos = 0
        var guard = 0
        while (guard++ < 60 && found.size < 12) {
            val at = text.indexOf(key, pos, ignoreCase = true)
            if (at < 0) break
            val window = text.substring(max(0, at - 40), min(text.length, at + 220))
            for (m in Regex("[^。！？!?]{20,170}[。！？!?]").findAll(window)) {
                val s = tidy(m.value)
                if (usable(s, key)) found.putIfAbsent(s.take(20), s)
            }
            pos = at + key.length
        }
        return found.values.sortedByDescending { score(it) }.firstOrNull()?.take(150)
    }

    private fun baidu(title: String): String? {
        val q = URLEncoder.encode("$title 简介", "UTF-8")
        val html = get("https://m.baidu.com/s?word=$q", UA_PHONE) ?: return null
        return bestSentence(plain(html), keyword(title))
    }

    private fun bing(title: String): String? {
        val q = URLEncoder.encode("\"$title\" 游戏 介绍", "UTF-8")
        val html = get("https://cn.bing.com/search?q=$q&setlang=zh-hans", UA_PC) ?: return null
        val snippets = Regex("<p[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
            .findAll(html).joinToString(" ") { plain(it.groupValues[1]) }
        return bestSentence(snippets, keyword(title))
    }

    /** Steam has clean structured copy for whatever it also sells; try that first. */
    private fun steam(title: String): String? {
        return try {
            val q = URLEncoder.encode(title, "UTF-8")
            val search = get("https://store.steampowered.com/api/storesearch/?term=$q&cc=cn&l=schinese", UA_PC)
                ?: return null
            val id = JSONObject(search).optJSONArray("items")?.optJSONObject(0)?.optInt("id") ?: 0
            if (id <= 0) return null
            val detail = get("https://store.steampowered.com/api/appdetails?appids=$id&l=schinese", UA_PC)
                ?: return null
            val data = JSONObject(detail).optJSONObject(id.toString())?.optJSONObject("data") ?: return null
            val raw = data.optString("short_description").ifEmpty { data.optString("about_the_game") }
            val t = tidy(plain(raw))
            if (CHROME_WORDS.any { t.contains(it, true) }) return null
            // Steam blurbs are one paragraph; the first sentence is enough for the sheet.
            val first = Regex("[^。！？!?]{20,180}[。！？!?]").find(t)?.value ?: t
            tidy(first).take(150).takeIf { it.length >= 20 }
        } catch (e: Exception) {
            null
        }
    }

    /** Tags and entities off, whitespace folded. Baidu uses private-area glyphs without a semicolon. */
    /**
     * Steam 商店中文简介：storesearch 拿 appid → appdetails(l=schinese) 拿
     * short_description。跳过原声带/试玩版条目；国内直连可达（无代理网络实测 200）。
     */
    /** 归一化（小写、只留字母数字汉字）——名字相似度比较用。 */
    private fun normKey(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9\u4e00-\u9fa5]+"), "")

    /** 名字相似度：exact 100 / 包含 85 / 字符重合按比例，<55 视为别的游戏。 */
    private fun nameSim(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        if (a == b) return 100
        if (a.contains(b) || b.contains(a)) return 85
        val short = if (a.length <= b.length) a else b
        val long = if (a.length <= b.length) b else a
        if (short.length < 4) return 0
        val common = short.count { long.contains(it) }
        val ratio = common.toFloat() / short.length
        return (ratio * 80).toInt()
    }

    private fun steamDetails(title: String): String? {
        // Steam 的搜索接口对中文关键词会挂起到超时——只搜纯 ASCII（英文）标题。
        if (title.any { it.code > 0x7F }) return null
        return try {
            val term = URLEncoder.encode(title, "UTF-8")
            val raw = get("https://store.steampowered.com/api/storesearch/?term=$term&cc=cn&l=schinese", UA_PC)
                ?: return null
            val items = JSONObject(raw).optJSONArray("items") ?: return null
            val key = normKey(title)
            // 相关度排序不保证第一就是本作（同名系列/相似名会插队）——全部候选按
            // 名字相似度选优，相似度不足的一律不用（宁缺毋滥，回落网页搜索链）。
            var bestId = 0
            var bestScore = 0
            for (i in 0 until items.length()) {
                val it = items.getJSONObject(i)
                val n = it.optString("name")
                if (Regex("(?i)soundtrack|ost|demo|dlc|pre-purchase|collector|artbook").containsMatchIn(n)) continue
                val score = nameSim(normKey(n), key)
                if (score > bestScore) {
                    bestScore = score
                    bestId = it.optInt("id", 0)
                }
            }
            if (bestId <= 0 || bestScore < 55) return null
            val raw2 = get("https://store.steampowered.com/api/appdetails?appids=$bestId&l=schinese&cc=cn", UA_PC)
                ?: return null
            val data = JSONObject(raw2)
                .optJSONObject(bestId.toString())?.optJSONObject("data") ?: return null
            val sd = data.optString("short_description").trim()
            if (sd.length < 20) null else tidy(sd)
        } catch (e: Exception) {
            null
        }
    }

    private fun plain(html: String): String {
        val blocks = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        var s = Regex("<script[^>]*>.*?</script>", blocks).replace(html, " ")
        s = Regex("<style[^>]*>.*?</style>", blocks).replace(s, " ")
        s = Regex("<[^>]+>").replace(s, " ")
        s = Regex("&#x?[0-9a-fA-F]+;?").replace(s, " ")
        s = s.replace("&nbsp;", " ").replace("&ensp;", " ").replace("&emsp;", " ")
            .replace("&quot;", "\"").replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&hellip;", "…").replace("&middot;", "·")
            .replace("&ldquo;", "“").replace("&rdquo;", "”")
        return Regex("\\s+").replace(s, " ")
    }

    private fun get(url: String, ua: String): String? {
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.requestMethod = "GET"
            c.connectTimeout = 8000
            c.readTimeout = 12000
            c.setRequestProperty("User-Agent", ua)
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6")
            c.instanceFollowRedirects = true
            if (c.responseCode !in 200..299) {
                c.disconnect()
                return null
            }
            val text = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            c.disconnect()
            text
        } catch (e: Exception) {
            null
        }
    }
}
