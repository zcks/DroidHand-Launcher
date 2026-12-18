package app.droidhand.launcher.data

import android.content.Context
import android.util.Log
import java.io.File
import org.json.JSONObject

/**
 * 宿主「前端清单」的只读解析：把 Peanuts Native 导出的 `.nutshell`（每游戏一个文本文件）
 * 或通用 `droidhand-frontend.json` 读成一张「标题 ID → 就绪状态」的表。
 *
 * 这里只读用户选中的共享文件夹，
 * 不访问宿主进程、不写任何东西；文件缺失或损坏一律返回 null，调用方保持原状。
 */
object FrontendExport {

    /** 一个游戏在宿主那边的准备状态。 */
    enum class State { READY, PREPARING, NEEDS_SETUP, UNKNOWN }

    data class Item(
        val titleId: String,
        val name: String? = null,
        val state: State = State.UNKNOWN,
        val version: String? = null,
        /** 清单里写了归属宿主时用它；没写就沿用读清单的那个宿主。 */
        val host: Host? = null,
        val note: String? = null,
    )

    data class Result(val items: List<Item>, val host: Host, val note: String? = null)

    private const val TAG = "FrontendExport"
    private val TITLE_ID = Regex("[0-9a-fA-F]{16}")
    private val JSON_NAMES = listOf("droidhand-frontend.json", "droidhand_library.json", "ns2-frontend.json", "ns2_library.json")
    private const val NUTSHELL_MAX = 4096L
    private const val JSON_MAX = 256L * 1024
    private const val MAX_DEPTH = 3
    private const val MAX_ITEMS = 2000

    /**
     * 读 [dir] 里属于 [host] 的清单。格式由 `host.exportFormat` 决定（`nutshell` /
     * 或 `frontend` 两种都试）。目录不存在、格式没配或文件读不了时返回 null。
     */
    fun scan(dir: File?, host: Host): Result? {
        val format = host.exportFormat ?: return null
        if (dir == null || !dir.isDirectory) return null
        return try {
            when (format) {
                "nutshell" -> readNutshell(dir, host)
                "frontend" -> readJson(dir, host) ?: readNutshell(dir, host)
                else -> null
            }
        } catch (e: Exception) {
            Log.w(TAG, "读取清单失败：${dir.path}", e)
            null
        }
    }

    /**
     * 该不该把这个目录当成「已经代表全部游戏」的来源：目录里确实有可解析的文件。
     * 目前只给设置页做提示用。
     */
    fun readable(dir: File?, host: Host): Boolean = scan(dir, host) != null

    // ---- Peanuts Native：*.nutshell ---------------------------------------------------

    /**
     * Peanuts 的格式：每个标题一个 `<名字> [16位标题ID].nutshell` 文本文件，内容
     * `Peanuts Native <包名>` + 一行标题 ID（最多 512 字节）。它能出现在共享文件夹里，
     * 是因为 Peanuts 设置里的「Add folder › Frontend」会写它。
     */
    fun readNutshell(dir: File, host: Host): Result? {
        val files = ArrayList<File>(16)
        collect(dir, 0, files) { f -> f.name.endsWith(".nutshell", ignoreCase = true) }
        if (files.isEmpty()) return null
        val items = ArrayList<Item>(files.size)
        val seen = HashSet<String>(files.size)
        for (f in files) {
            if (items.size >= MAX_ITEMS) break
            if (f.length() <= 0L || f.length() > NUTSHELL_MAX) continue
            val text = try {
                f.readText()
            } catch (e: Exception) {
                continue
            }
            val base = f.nameWithoutExtension
            val tid = TITLE_ID.find(text)?.value?.uppercase()
                ?: TITLE_ID.findAll(base).lastOrNull()?.value?.uppercase()
                ?: continue
            // 文件名形如「Super Mario Odyssey [0100000000010000].nutshell」；没写名字就用标题 ID。
            val name = base.substringBeforeLast('[').trim().ifBlank { null }
            if (seen.add(tid)) items.add(Item(tid, name, State.READY, host = host))
        }
        if (items.isEmpty()) return null
        return Result(items, host)
    }

    // ---- 通用清单：droidhand-frontend.json --------------------------------------------

    /**
     * v1 规格（§5.2）：`{"schemaVersion":1, "host":"peanuts", "entries":[{titleId,name,state,
     * version,note}]}`。未知字段忽略；titleId 必须是 16 位十六进制；最多读 [MAX_ITEMS] 条。
     */
    fun readJson(dir: File, host: Host): Result? {
        val file = JSON_NAMES.map { File(dir, it) }.firstOrNull { it.isFile } ?: return null
        if (file.length() > JSON_MAX) return Result(emptyList(), host, "清单太大，未读取")
        val root = JSONObject(file.readText())
        val schema = root.optInt("schemaVersion", 0)
        if (schema > 1) return Result(emptyList(), host, "清单版本 $schema 比这个前端新")
        val arr = root.optJSONArray("entries") ?: root.optJSONArray("games") ?: return null
        val items = ArrayList<Item>(minOf(arr.length(), MAX_ITEMS))
        val seen = HashSet<String>()
        for (i in 0 until minOf(arr.length(), MAX_ITEMS)) {
            val o = arr.optJSONObject(i) ?: continue
            val tid = (o.optString("titleId").ifBlank { o.optString("tid") }).trim().uppercase()
            if (!TITLE_ID.matches(tid)) continue
            if (!seen.add(tid)) continue
            val hostId = o.optString("host").ifBlank { null }
            items.add(
                Item(
                    titleId = tid,
                    name = (o.optString("name").ifBlank { o.optString("title") }).trim().ifBlank { null },
                    state = stateOf(o.optString("state").ifBlank { o.optString("status") }),
                    version = o.optString("version").trim().removePrefix("v").ifBlank { null },
                    host = hostId?.let { h -> Host.ALL.firstOrNull { it.id.equals(h, ignoreCase = true) } },
                    note = o.optString("note").trim().ifBlank { null },
                ),
            )
        }
        return Result(items, host)
    }

    // ---- 内部 -------------------------------------------------------------------------

    private fun stateOf(raw: String): State = when (raw.trim().lowercase()) {
        "ready", "prepared", "packed", "ok" -> State.READY
        "preparing", "inflight", "working" -> State.PREPARING
        "needs_setup", "needs-keys", "needs_keys", "missing_keys", "not_ready", "error" -> State.NEEDS_SETUP
        else -> State.UNKNOWN
    }

    /** 目录树里按扩展名收集文件；跳过隐藏目录，深度与条目数都有上限。 */
    private fun collect(dir: File, depth: Int, out: MutableList<File>, accept: (File) -> Boolean) {
        if (depth > MAX_DEPTH || out.size >= MAX_ITEMS * 2) return
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (out.size >= MAX_ITEMS * 2) return
            if (f.isDirectory) {
                if (!f.name.startsWith(".")) collect(f, depth + 1, out, accept)
            } else if (accept(f)) {
                out.add(f)
            }
        }
    }

    /**
     * 「宿主接入」设置里选中的导出目录（host id → 目录路径），只去掉空路径。
     * 不按「宿主装没装」过滤：目录是用户自己选的，装了又卸的情况也让他能看到旧清单。
     */
    fun dirsFor(@Suppress("UNUSED_PARAMETER") ctx: Context, configured: Map<String, String>): Map<String, String> =
        configured.filterValues { it.isNotBlank() }
}
