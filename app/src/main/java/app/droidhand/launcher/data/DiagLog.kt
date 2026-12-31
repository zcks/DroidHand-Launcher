package app.droidhand.launcher.data

import android.content.Context
import android.view.KeyEvent
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/**
 * 设备诊断行为日志：滚动记录按键/手势等元数据，随诊断包上传到云端并回传 NAS。
 *
 * - 只记元数据（键值、扫描码、来源、设备名、手势分支），不记文字/画面/文件内容；
 * - 本地滚动，单文件上限 256KB，超出滚成 events.1.log；
 * - 受设置「诊断日志」开关控制（默认开）；关闭后不再写新记录。
 */
object DiagLog {
    private const val MAX_BYTES = 256 * 1024
    private val LOCK = Any()
    private val fmt = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile
    private var dir: File? = null

    fun init(ctx: Context) {
        if (dir != null) return
        synchronized(LOCK) {
            if (dir != null) return
            val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
            val d = File(base, "logs")
            runCatching {
                if (!d.isDirectory) d.mkdirs()
                if (d.isDirectory) dir = d
            }
        }
    }

    fun logsDir(ctx: Context): File? {
        init(ctx)
        return dir
    }

    private fun enabled(): Boolean = try {
        Store.state.value.diagEnabled
    } catch (_: Throwable) {
        true
    }

    /** 追加一行；任何异常都吞掉，日志不能影响主流程。 */
    fun write(route: String, msg: String) {
        if (!enabled()) return
        val d = dir ?: return
        val cleanRoute = route.replace('\n', ' ').replace('\r', ' ')
        val cleanMsg = msg.replace('\n', ' ').replace('\r', ' ')
        synchronized(LOCK) {
            try {
                val f = File(d, "events.log")
                if (f.length() > MAX_BYTES) {
                    val old = File(d, "events.1.log")
                    if (old.exists()) old.delete()
                    f.renameTo(old)
                }
                val stamp = java.time.LocalDateTime.now().format(fmt)
                f.appendText("$stamp [$cleanRoute] $cleanMsg\n")
            } catch (_: Throwable) {
            }
        }
    }

    /** 记录一个原始按键事件（启动器 Activity / 无障碍服务两路都调用）。 */
    fun key(route: String, ev: KeyEvent) {
        if (!enabled()) return
        try {
            val action = when (ev.action) {
                KeyEvent.ACTION_DOWN -> "DOWN"
                KeyEvent.ACTION_UP -> "UP"
                else -> "ACT${ev.action}"
            }
            val kcName = try { KeyEvent.keyCodeToString(ev.keyCode).removePrefix("KEYCODE_") } catch (_: Throwable) { "" }
            val devName = try { android.view.InputDevice.getDevice(ev.deviceId)?.name ?: "" } catch (_: Throwable) { "" }
            val dev = if (devName.isNotEmpty()) "${ev.deviceId}[${devName.replace(' ', '_')}]" else ev.deviceId.toString()
            write(
                route,
                "key $action code=${ev.keyCode}($kcName) scan=${ev.scanCode} " +
                    "src=0x${ev.source.toString(16)}(${sourceNames(ev.source)}) dev=$dev " +
                    "repeat=${ev.repeatCount} flags=0x${ev.flags.toString(16)}",
            )
        } catch (_: Throwable) {
        }
    }

    private fun sourceNames(source: Int): String {
        if (source == 0) return "NONE"
        val out = ArrayList<String>(2)
        if (source and android.view.InputDevice.SOURCE_GAMEPAD == android.view.InputDevice.SOURCE_GAMEPAD) out += "GAMEPAD"
        if (source and android.view.InputDevice.SOURCE_JOYSTICK == android.view.InputDevice.SOURCE_JOYSTICK) out += "JOYSTICK"
        if (source and android.view.InputDevice.SOURCE_DPAD == android.view.InputDevice.SOURCE_DPAD) out += "DPAD"
        if (source and android.view.InputDevice.SOURCE_KEYBOARD == android.view.InputDevice.SOURCE_KEYBOARD) out += "KEYBOARD"
        if (source and android.view.InputDevice.SOURCE_TOUCHSCREEN == android.view.InputDevice.SOURCE_TOUCHSCREEN) out += "TOUCH"
        if (source and android.view.InputDevice.SOURCE_MOUSE == android.view.InputDevice.SOURCE_MOUSE) out += "MOUSE"
        if (source and android.view.InputDevice.SOURCE_TOUCHPAD == android.view.InputDevice.SOURCE_TOUCHPAD) out += "TOUCHPAD"
        if (out.isEmpty()) out += "OTHER"
        return out.joinToString("+")
    }

    /** 读某个日志文件末尾最多 [maxBytes] 字节（UTF-8，丢弃可能被截断的首行残片）。 */
    fun readTail(ctx: Context, name: String, maxBytes: Int = 32 * 1024): String {
        val d = logsDir(ctx) ?: return ""
        val f = File(d, name)
        if (!f.isFile) return ""
        return try {
            RandomAccessFile(f, "r").use { raf ->
                val len = raf.length()
                val want = minOf(len, maxBytes.toLong()).toInt()
                raf.seek(len - want)
                val buf = ByteArray(want)
                raf.readFully(buf)
                val text = String(buf, Charsets.UTF_8)
                if (want.toLong() < len) text.substringAfter('\n', text) else text
            }
        } catch (_: Throwable) {
            ""
        }
    }

    /** 诊断页「行为日志」页签用：events + keys + scan 的尾部合并。 */
    fun screenText(ctx: Context): String {
        val sb = StringBuilder()
        fun add(title: String, name: String, limit: Int) {
            val t = readTail(ctx, name, limit).trim()
            if (t.isNotEmpty()) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append("=== $title ===\n").append(t).append("\n")
            }
        }
        add("events.log（按键/手势）", "events.log", 24 * 1024)
        add("keys.log（按键层）", "keys.log", 12 * 1024)
        add("scan.log（扫描/启动）", "scan.log", 12 * 1024)
        return sb.toString().trim().ifEmpty { "暂无行为日志；按一下手柄按键后再回来查看。" }
    }
}
