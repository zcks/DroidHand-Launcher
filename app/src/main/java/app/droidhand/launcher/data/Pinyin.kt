package app.droidhand.launcher.data

import android.content.Context

/**
 * 名称拼音首字母辅助：assets/pinyin_initials.txt 存 U+4E00..U+9FA5 每个字的拼音首字母
 * （单字节 a-z，无映射为 '?'），共 20902 个字符。用于资料库中文名称的首字母搜索。
 */
object Pinyin {
    private const val START = 0x4E00
    private const val COUNT = 0x9FA6 - 0x4E00

    @Volatile
    private var table: String = ""

    fun ensure(ctx: Context) {
        if (table.isNotEmpty()) return
        synchronized(this) {
            if (table.isNotEmpty()) return
            table = try {
                ctx.assets.open("pinyin_initials.txt").bufferedReader(Charsets.UTF_8).use {
                    it.readText().trim()
                }
            } catch (e: Exception) {
                ""
            }
        }
    }

    /** 文本的拼音首字母串；非中文字符保留字母/数字原样（小写）。 */
    fun initials(text: String): String {
        val t = table
        if (t.isEmpty()) return ""
        return buildString(text.length) {
            for (ch in text) {
                when {
                    ch.code in START until START + COUNT -> {
                        val l = t.getOrNull(ch.code - START)
                        if (l != null && l != '?') append(l)
                    }
                    ch.isLetterOrDigit() -> append(ch.lowercaseChar())
                }
            }
        }
    }
}
