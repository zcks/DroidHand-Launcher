package app.droidhand.launcher.data

import android.content.Intent

/**
 * 启动参数的合成引擎——把用户敲的参数串变成往宿主 Intent 里塞的 extras，规则移植自
 * NSW-Home 的命令行合成器（行为一致，实现为本项目自己的 Kotlin 代码）。
 *
 * Android 上没有命令行，对应物是 Intent extras。用户按 `am start` 的写法敲：
 * ```
 * --es some_key 文本值 --ez 全屏开 true --ei 画质档 2
 * ```
 * 支持的类型：`--es` 字符串、`--ez`/`--eb` 布尔、`--ei` 整数、`--el` 长整数。
 * 布尔可以省值（`--ez 全屏开` 即 true），也可以直接把值写在键上（`--ez 全屏开=true`）。
 *
 * 移植的两条安全规则：
 * 1. **去重**：键和启动器自己要放的（`game`/`bootPath`/`add_game`）撞了就丢——一件事不说两遍；
 *    位置上用户的 extras 也一律放在启动器自己的 extras **之后**，这样用户开关若要取值，
 *    取到的是他敲的值，永远不会是游戏路径。
 * 2. **防双游戏**：只有紧跟在类型开关后面的词才被当作它的值；光杆词一律丢弃——一个像
 *    .nsp/.xci/.nsz 的光杆词是"又指了一个游戏"，别的光杆词在 extras 语境里无法表达。
 *    解析不了的词静默跳过：宁缺毋滥，不让一个错词毁掉整次启动。
 */
object Args {

    /** 启动器自己会放的 extra 键；用户敲了同名键就是重复，丢。 */
    val OWN_KEYS = setOf("game", "bootPath", "add_game")

    /** 一个要放进 Intent 的 extra：`--es`→String、`--ez`/`--eb`→Boolean、`--ei`→Int、`--el`→Long。 */
    data class Extra(val type: Char, val key: String, val value: String)

    private val TYPES = setOf("es", "ez", "ei", "el", "eb")

    /** 把参数串按空格切成词，引号只管分组（引号外的空格才切词），引号本身不进结果。 */
    fun splitWords(s: String): List<String> {
        val out = mutableListOf<String>()
        var cur = StringBuilder()
        var quoted = false
        var any = false
        for (c in s) {
            if (c == '"') quoted = !quoted
            if (c == ' ' && !quoted) {
                if (any) out += cur.toString()
                cur = StringBuilder()
                any = false
                continue
            }
            cur.append(c)
            any = true
        }
        if (any) out += cur.toString()
        return out
    }

    private fun unquoted(w: String) = w.replace("\"", "")

    /**
     * 把用户敲的参数串解析成 extras 列表（保持书写顺序）。[ownKeys] 是本次启动启动器
     * 自己会放的键，撞名的用户键被丢掉。
     */
    fun parse(user: String, ownKeys: Set<String> = OWN_KEYS): List<Extra> {
        val words = splitWords(user)
        val out = mutableListOf<Extra>()
        var i = 0
        while (i < words.size) {
            val w = unquoted(words[i])
            val type = if (w.startsWith("--")) w.drop(2).lowercase() else ""
            if (type !in TYPES || i + 1 >= words.size) {
                i++
                continue
            }
            val keyWord = unquoted(words[i + 1])
            val key = keyWord.substringBefore('=')
            val inlineValue = if (keyWord.contains('=')) keyWord.substringAfter('=') else null
            val value: String? = when {
                // 值直接写在键上：--ez 开关=true
                inlineValue != null -> inlineValue
                // 字符串/数字必须跟一个值词
                type == "es" || type == "ei" || type == "el" ->
                    if (i + 2 < words.size) unquoted(words[i + 2]).also { i++ } else null
                // 布尔跟一个值词，但下一个词是别的开关时不吞（--ez a --es b c → a=true）
                type == "ez" || type == "eb" ->
                    if (i + 2 < words.size && !unquoted(words[i + 2]).startsWith("--")) {
                        unquoted(words[i + 2]).also { i++ }
                    } else {
                        "true"
                    }
                else -> null
            }
            if (key.isNotEmpty() && key !in ownKeys && value != null) {
                out += Extra(type.first(), key, value)
            }
            i += 2
        }
        return out
    }

    /** 把解析好的 extras 放进 Intent。类型不对的值能补救就补救，补不了就丢这一个。 */
    fun apply(intent: Intent, extras: List<Extra>): Intent {
        for (e in extras) {
            when (e.type) {
                's' -> intent.putExtra(e.key, e.value)
                'z', 'b' -> intent.putExtra(e.key, e.value.toBooleanStrictOrNull() ?: true)
                'i' -> e.value.toIntOrNull()?.let { intent.putExtra(e.key, it) }
                'l' -> e.value.toLongOrNull()?.let { intent.putExtra(e.key, it) }
            }
        }
        return intent
    }

    /** 合成结果：本游戏（若有覆盖）压过宿主级的参数串。 */
    fun resolve(gameArgs: String?, hostArgs: String?): String = when {
        !gameArgs.isNullOrBlank() -> gameArgs
        else -> hostArgs.orEmpty()
    }
}
