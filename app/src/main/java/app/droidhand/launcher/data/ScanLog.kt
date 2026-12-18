package app.droidhand.launcher.data

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 启动/扫描诊断日志：把「哪个宿主接住了哪个文件、为什么没接住」「这次扫描看了哪些根目录、
 * 见到多少文件、识别/跳过了多少」写成便于事后排查的滚动文本，不用连着电脑看 logcat。
 *
 * 路径：/sdcard/Android/data/<包名>/files/logs/scan.log（外置存储不可用时回退
 * /data/data/<包名>/files/logs/scan.log）；超过 256KB 滚成 scan.1.log，只保留一份旧日志。
 * 写盘失败一律吞掉：日志坏了不能影响启动与扫描。
 */
object ScanLog {
    private const val MAX_BYTES = 256 * 1024
    private const val LOG_NAME = "scan.log"
    private const val OLD_NAME = "scan.1.log"

    @Volatile
    private var dir: File? = null

    private val lock = Any()
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    /** 提前解析日志目录；不调用也没关系，[write] 等入口会自己初始化。 */
    fun init(ctx: Context) {
        ensureDir(ctx)
    }

    /**
     * 日志文件（scan.log）。优先外置 files/logs，建不出来回退内置 files/logs；
     * 两级目录都建不出来时返回 null。文件还没写过时也返回路径，调用方自行判断 isFile。
     */
    fun file(ctx: Context): File? = ensureDir(ctx)?.let { File(it, LOG_NAME) }

    /**
     * 追加一行：`MM-dd HH:mm:ss [tag] msg`。msg 里的换行替换为空格，整条日志始终单行。
     * 线程安全；未 init 时会自动初始化；IO 异常吞掉。
     */
    fun write(ctx: Context, tag: String, msg: String) {
        val d = ensureDir(ctx) ?: return
        synchronized(lock) {
            val line = fmt.format(Date()) + " [" +
                tag.replace('\n', ' ').replace('\r', ' ') + "] " +
                msg.replace('\n', ' ').replace('\r', ' ')
            try {
                Log.i("DHSCAN", line)
            } catch (e: Exception) {
            }
            try {
                val f = File(d, LOG_NAME)
                if (f.length() > MAX_BYTES) {
                    val old = File(d, OLD_NAME)
                    if (old.exists()) old.delete()
                    f.renameTo(old)
                }
                f.appendText(line + "\n")
            } catch (e: Exception) {
                // 日志写失败不能影响启动/扫描
            }
        }
    }

    /** 读出 scan.1.log（旧）+ scan.log（新）；两份都不存在时返回空串。 */
    fun readText(ctx: Context): String {
        val d = ensureDir(ctx) ?: return ""
        synchronized(lock) {
            val out = StringBuilder()
            for (name in listOf(OLD_NAME, LOG_NAME)) {
                val f = File(d, name)
                if (!f.isFile) continue
                try {
                    val text = f.readText()
                    if (text.isEmpty()) continue
                    val prev = out.length
                    if (prev > 0 && out[prev - 1] != '\n') out.append('\n')
                    out.append(text)
                } catch (e: Exception) {
                    // 读失败忽略这一份
                }
            }
            return out.toString()
        }
    }

    /** 清空扫描日志（含滚动备份）。 */
    fun clear(ctx: Context) {
        val d = ensureDir(ctx) ?: return
        synchronized(lock) {
            try {
                File(d, LOG_NAME).delete()
                File(d, OLD_NAME).delete()
            } catch (e: Exception) {
                // 清不掉不影响使用
            }
        }
    }

    /**
     * 记一次启动结果：
     * `launch OK  <游戏名> | host=<id> fmt=<格式> key=<路径>` 或
     * `launch FAIL <游戏名> | host=<id> fmt=<格式> | reason=<原因>`。
     * 失败原因通常就是 [GameLauncher.lastError]；游戏名里的换行/竖线会清掉，免得破坏行格式。
     */
    fun logLaunch(ctx: Context, entry: GameEntry, host: Host, ok: Boolean, reason: String = "") {
        val name = cleanField(entry.name).ifEmpty { "(未命名)" }
        val line = if (ok) {
            "launch OK  $name | host=${host.id} fmt=${entry.format} key=${entry.key}"
        } else {
            "launch FAIL $name | host=${host.id} fmt=${entry.format} | reason=${cleanField(reason)}"
        }
        write(ctx, "launch", line)
    }

    /** 单行字段：换行换成空格，竖线也换掉（它是日志行的分隔符），多余空白压成一个。 */
    private fun cleanField(s: String): String =
        s.replace('\n', ' ').replace('\r', ' ').replace('|', ' ').replace(Regex("\\s+"), " ").trim()

    /** 解析日志目录：优先外置 files/logs，建不出来再退内置 files/logs；成功结果缓存。 */
    private fun ensureDir(ctx: Context): File? {
        dir?.let { return it }
        synchronized(lock) {
            dir?.let { return it }
            val candidates = ArrayList<File>(2)
            try {
                ctx.getExternalFilesDir(null)?.let { candidates.add(File(it, "logs")) }
            } catch (e: Exception) {
            }
            try {
                ctx.filesDir?.let { candidates.add(File(it, "logs")) }
            } catch (e: Exception) {
            }
            for (d in candidates) {
                try {
                    if ((d.isDirectory || d.mkdirs()) && d.isDirectory) {
                        dir = d
                        return d
                    }
                } catch (e: Exception) {
                }
            }
            return null
        }
    }
}
