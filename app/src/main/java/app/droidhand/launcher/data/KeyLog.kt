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

    private val lock = Any()
    private val fmt = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS", Locale.US)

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
        synchronized(lock) {
            try {
                val f = File(d, "keys.log")
                if (f.length() > MAX_BYTES) {
                    val old = File(d, "keys.1.log")
                    if (old.exists()) old.delete()
                    f.renameTo(old)
                }
                val stamp = java.time.LocalDateTime.now().format(fmt)
                f.appendText("$stamp $line\n")
            } catch (e: Exception) {
                // 日志写失败不能影响启动/按键
            }
        }
    }

    }
