package app.droidhand.launcher.data

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 按键层的轻量滚动日志：只在生命周期/异常事件（界面重建、handler 丢失、兜底重建）写盘，
 * 方便事后离线排查「手柄突然失灵」这种间歇性问题，不用连着电脑抓 logcat。
 *
 * 路径：/sdcard/Android/data/<包名>/files/logs/keys.log（超过 256KB 滚成 keys.1.log）。
 */
object KeyLog {
    private const val MAX_BYTES = 256 * 1024

    @Volatile
    private var dir: File? = null

    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun init(ctx: Context) {
        if (dir != null) return
        val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        val d = File(base, "logs")
        if (!d.isDirectory && !d.mkdirs()) return
        dir = d
    }

    fun write(line: String) {
        Log.i("DHKEY", line)
        val d = dir ?: return
        try {
            val f = File(d, "keys.log")
            if (f.length() > MAX_BYTES) {
                val old = File(d, "keys.1.log")
                if (old.exists()) old.delete()
                f.renameTo(old)
            }
            f.appendText(fmt.format(Date()) + " " + line + "\n")
        } catch (e: Exception) {
            // 日志写失败不能影响启动/按键
        }
    }

    /** 日志文件（keys.log）；传给分享/查看用，文件还没写出来时返回 null。 */
    fun file(ctx: Context): File? {
        init(ctx)
        return dir?.let { File(it, "keys.log") }
    }

    /**
     * 按键日志弹层要显示的内容：keys.1.log（旧）与 keys.log（新）拼起来，只留最近 [maxLines] 行。
     * 读失败就当没有日志，不向调用方抛异常。
     */
    fun readText(maxLines: Int = 400): String {
        val d = dir ?: return ""
        val out = ArrayList<String>()
        for (name in listOf("keys.1.log", "keys.log")) {
            val f = File(d, name)
            if (!f.isFile) continue
            try {
                f.bufferedReader().useLines { seq -> seq.forEach { out.add(it) } }
            } catch (e: Exception) {
                // 读失败忽略这一份
            }
        }
        return out.takeLast(maxLines).joinToString("\n")
    }

    /** 清空按键日志（含滚动备份）。 */
    fun clear() {
        val d = dir ?: return
        try {
            File(d, "keys.log").delete()
            File(d, "keys.1.log").delete()
        } catch (e: Exception) {
            // 清不掉不影响使用
        }
    }
}
