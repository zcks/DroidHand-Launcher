package app.droidhand.launcher.data

import android.os.IBinder
import android.os.Parcel
import android.util.Base64
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** 执行特权命令的后端类型（探测顺序由 RootEnhance 决定）。 */
enum class PrivilegeKind {
    NONE,
    /** Retroid / 奥丁固件自带的 PServerBinder（无需用户 Root，uid=0）。 */
    PSERVER,
    /** 部分固件自带的 /product/bin/xsu（探测口，失败自动跳过）。 */
    XSU,
    /** 标准 su（Magisk / KernelSU / APatch）。 */
    SU,
}

/**
 * 统一特权命令执行层：把「固件通道 / su」的差异挡在 RootEnhance 之下。
 *
 * PServerBinder 是固件里的原生服务（/system/bin/pservice，uid=0）：
 * - 调用协议：Parcel.writeStringArray([cmd, "1"]) → transact(0, ...) → 返回 stdout 首行字节；
 * - **命令长度上限约 255 字节**（超过会被截断/返回空，4096 字节会让 pservice 重启）；
 *   因此普通命令走紧凑包装（< 240 字节），长命令/脚本先分块写 base64 到 /data/local/tmp 再执行；
 * - **只返回 stdout 第一行**，且并发调用会互相干扰：本类串行化所有 PServer 事务，
 *   并用「空格 + 单行 base64」把命令输出与退出码带回；
 * - 二进制输出同样走 base64，避免 NUL 截断。
 */
object Privilege {
    private const val TAG = "Privilege"
    private const val PSERVER_NAME = "PServerBinder"
    private const val INLINE_MAX = 150
    private const val CHUNK = 170
    private const val XSU_BIN = "/product/bin/xsu"
    private val SU_BINS = arrayOf("su", "/system/bin/su", "/product/bin/su")

    private data class Result(val rc: Int, val out: ByteArray, val err: ByteArray)

    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "dh-priv").apply { isDaemon = true }
    }
    private val seq = AtomicLong(0L)
    private val binderRef = AtomicReference<IBinder?>(null)
    private val pserverLock = Any()

    // ---- 探测 ---------------------------------------------------------------

    fun probePserver(timeoutMs: Long): Boolean {
        val r = pserverExec("id -u", timeoutMs.coerceAtMost(4_000L)) ?: return false
        return r.rc == 0 && String(r.out, Charsets.UTF_8).trim() == "0"
    }

    fun probeXsu(timeoutMs: Long): Boolean {
        if (!File(XSU_BIN).exists()) return false
        val r = processExec(PrivilegeKind.XSU, "id -u", timeoutMs.coerceAtMost(4_000L)) ?: return false
        return r.rc == 0 && String(r.out, Charsets.UTF_8).trim() == "0"
    }

    fun probeSu(timeoutMs: Long): Boolean {
        val r = processExec(PrivilegeKind.SU, "id -u", timeoutMs) ?: return false
        return r.rc == 0 && String(r.out, Charsets.UTF_8).trim() == "0"
    }

    // ---- 业务执行 -----------------------------------------------------------

    /** 执行命令并返回 stdout；rc 非 0 / 失败 / 超时返回 null。 */
    fun execAs(kind: PrivilegeKind, command: String, timeoutMs: Long = 8_000L): String? {
        if (kind == PrivilegeKind.NONE) return null
        val res = when (kind) {
            PrivilegeKind.PSERVER -> pserverExec(command, timeoutMs)
            PrivilegeKind.XSU, PrivilegeKind.SU -> processExec(kind, command, timeoutMs)
            else -> null
        } ?: return null
        val out = String(res.out, Charsets.UTF_8)
        val err = String(res.err, Charsets.UTF_8)
        val denied = err.contains("Permission denied", true) ||
            out.contains("Permission denied", true) ||
            err.contains("not allowed", true)
        if (res.rc == 0 && out.isNotBlank()) return out.trim()
        if (res.rc == 0 && !denied) return out
        return null
    }

    /** 返回原始 stdout 字节（二进制安全：PServer 路径用文件 + base64 取回）。 */
    fun execBytesAs(kind: PrivilegeKind, command: String, timeoutMs: Long = 8_000L): ByteArray? {
        if (kind == PrivilegeKind.NONE) return null
        val res = when (kind) {
            PrivilegeKind.PSERVER -> pserverExec(command, timeoutMs)
            PrivilegeKind.XSU, PrivilegeKind.SU -> processExec(kind, command, timeoutMs)
            else -> null
        } ?: return null
        return if (res.rc == 0) res.out else null
    }

    /** 长驻命令（getevent 等）只有进程类后端能直接 spawn；PServer 走 launchBackground。 */
    fun spawnAs(kind: PrivilegeKind, command: String): Process? {
        if (kind != PrivilegeKind.SU && kind != PrivilegeKind.XSU) return null
        val argvList = when (kind) {
            PrivilegeKind.XSU -> listOf(arrayOf(XSU_BIN, "-c", command))
            else -> SU_BINS.map { arrayOf(it, "-c", command) }
        }
        for (args in argvList) {
            try {
                return ProcessBuilder(*args).redirectErrorStream(true).start()
            } catch (_: Throwable) {
            }
        }
        return null
    }

    /**
     * PServer 专用的后台脚本：app 先把脚本写进自己的 files 目录并建好输出文件，
     * 再让 pservice 用短命令后台运行（重定向到 app 文件，app 可直接 tail 读取）。
     * 返回后台进程 pid（失败返回 null）。
     */
    fun launchBackground(
        kind: PrivilegeKind,
        script: String,
        scriptFile: File,
        outFile: File,
        timeoutMs: Long = 5_000L,
    ): Int? {
        if (kind != PrivilegeKind.PSERVER) return null
        return try {
            scriptFile.parentFile?.mkdirs()
            outFile.parentFile?.mkdirs()
            // 看门狗：app 进程被杀/重装后旧后台脚本不会再残留（每 2 秒检查一次 app pid）。
            val watchdog = "A=${android.os.Process.myPid()};(while kill -0 \$A 2>/dev/null&&kill -0 \$\$ 2>/dev/null; do sleep 2; done;kill \$\$ 2>/dev/null)>/dev/null 2>&1 &\n"
            scriptFile.writeText(watchdog + script)
            outFile.writeText("")
            val dir = scriptFile.parentFile?.absolutePath ?: return null
            // 直接后台起 sh（不要套子 shell），返回的 $! 就是脚本/exec 后进程的 pid，kill 才杀得掉。
            val cmd = "P='${dir}';cd \"\$P\";sh '${scriptFile.name}' > '${outFile.name}' 2>&1 </dev/null& echo \$!"
            val out = execAs(kind, cmd, timeoutMs) ?: return null
            out.trim().lineSequence().firstOrNull()?.trim()?.toIntOrNull()
        } catch (e: Throwable) {
            Log.w(TAG, "launchBackground: ${e.message}")
            null
        }
    }

    fun killPid(kind: PrivilegeKind, pid: Int) {
        if (pid <= 0 || kind == PrivilegeKind.NONE) return
        try {
            execAs(kind, "kill $pid 2>/dev/null; true", 2_000L)
        } catch (_: Throwable) {
        }
    }

    // ---- PServer ------------------------------------------------------------

    private fun pserverBinder(): IBinder? {
        binderRef.get()?.let { if (it.isBinderAlive) return it }
        val b = try {
            val sm = Class.forName("android.os.ServiceManager")
            val m = sm.getDeclaredMethod("getService", String::class.java)
            m.isAccessible = true
            m.invoke(null, PSERVER_NAME) as? IBinder
        } catch (e: Throwable) {
            null
        }
        binderRef.set(b)
        return b
    }

    /** 单次 binder 事务：返回 pservice 读到的第一行字节；超时返回 null。 */
    private fun pserverTransact(command: String, timeoutMs: Long): ByteArray? {
        val b = pserverBinder() ?: return null
        val fut = pool.submit(Callable<ByteArray?> {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeStringArray(arrayOf(command, "1"))
                if (!b.transact(0, data, reply, 0)) return@Callable null
                reply.createByteArray()
            } catch (t: Throwable) {
                binderRef.compareAndSet(b, null)
                null
            } finally {
                try { data.recycle() } catch (_: Throwable) {}
                try { reply.recycle() } catch (_: Throwable) {}
            }
        })
        return try {
            fut.get(timeoutMs.coerceAtLeast(200L), TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            fut.cancel(true)
            Log.w(TAG, "pserver timeout: ${command.take(80)}")
            null
        } catch (e: Throwable) {
            null
        }
    }

    private fun pserverToken(): String {
        // 短且唯一的临时前缀（/data/local/tmp/dh<hex>），pservice 命令长度有限。
        val n = (seq.incrementAndGet() and 0xFFFFF).toInt()
        val pid = android.os.Process.myPid() and 0xFFF
        return "/data/local/tmp/dh" + Integer.toHexString((pid * 0x100000) xor n)    }

    private fun pserverExec(command: String, timeoutMs: Long): Result? {
        synchronized(pserverLock) {
            val base = pserverToken()
            val longScript = command.length > INLINE_MAX
            var body: String
            var cleanup: String
            if (longScript) {
                val b64 = Base64.encodeToString(command.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                val b64Path = "$base.b"
                var i = 0
                var first = true
                while (i < b64.length) {
                    val chunk = b64.substring(i, minOf(i + CHUNK, b64.length))
                    val redirect = if (first) ">" else ">>"
                    val cmd = "printf '%s' '$chunk'$redirect$b64Path&&echo K"
                    val line = pserverTransact(cmd, timeoutMs.coerceAtMost(5_000L))
                        ?.let { String(it, Charsets.UTF_8).substringBefore('\n').trim() }
                    if (line != "K") {
                        runCatching { pserverTransact("rm -f $b64Path ${base}.s", 2_000L) }
                        Log.w(TAG, "pserver chunk write failed at $i/${b64.length} cmdlen=${cmd.length}")
                        return null
                    }
                    first = false
                    i += CHUNK
                }
                body = "base64 -d \$D.b>\$D.s;sh \$D.s"
                cleanup = "\$D.o \$D.b \$D.s"
            } else {
                body = command
                cleanup = "\$D.o"
            }
            val wrapper = "D=$base;($body)>\$D.o 2>&1;R=\$?;echo \$R \$(base64 \$D.o|tr -d '\\n');rm -f $cleanup"
            if (wrapper.length > 250) {
                Log.w(TAG, "pserver wrapper too long: ${wrapper.length}")
                return null
            }
            val raw = pserverTransact(wrapper, timeoutMs) ?: return null
            val line = String(raw, Charsets.UTF_8).substringBefore('\n').trimEnd('\r')
            val sp = line.indexOf(' ')
            val rcStr = if (sp < 0) line.trim() else line.substring(0, sp).trim()
            val b64Out = if (sp < 0) "" else line.substring(sp + 1).trim()
            val rc = rcStr.toIntOrNull()
            if (rc == null) {
                Log.w(TAG, "pserver bad reply: ${line.take(120)} cmd=${command.take(80)}")
                return null
            }
            val out = if (b64Out.isEmpty()) ByteArray(0) else try {
                Base64.decode(b64Out, Base64.DEFAULT)
            } catch (_: Throwable) {
                Log.w(TAG, "pserver bad base64 len=${b64Out.length}")
                return null
            }
            return Result(rc, out, ByteArray(0))
        }
    }

    // ---- su / xsu -----------------------------------------------------------

    private fun processExec(kind: PrivilegeKind, command: String, timeoutMs: Long): Result? {
        val argvList = when (kind) {
            PrivilegeKind.XSU -> listOf(arrayOf(XSU_BIN, "-c", command))
            PrivilegeKind.SU -> SU_BINS.map { arrayOf(it, "-c", command) }
            else -> return null
        }
        for (args in argvList) {
            val p = try {
                ProcessBuilder(*args).start()
            } catch (_: Throwable) {
                continue
            }
            try {
                val outF = pool.submit(Callable { readAll(p.inputStream) })
                val errF = pool.submit(Callable { readAll(p.errorStream) })
                val finished = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
                if (!finished) {
                    outF.cancel(true)
                    errF.cancel(true)
                    runCatching { p.inputStream.close() }
                    runCatching { p.errorStream.close() }
                    runCatching { p.destroyForcibly() }
                    return null
                }
                val code = p.exitValue()
                val out = try { outF.get(2, TimeUnit.SECONDS) } catch (_: Throwable) { ByteArray(0) }
                val err = try { errF.get(2, TimeUnit.SECONDS) } catch (_: Throwable) { ByteArray(0) }
                return Result(code, out, err)
            } catch (_: Throwable) {
                return null
            } finally {
                runCatching { p.destroy() }
            }
        }
        return null
    }

    private fun readAll(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        try {
            input.use {
                while (true) {
                    val n = it.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 16 * 1024 * 1024) break // 防御性上限
                }
            }
        } catch (_: Throwable) {
        }
        return out.toByteArray()
    }
}
