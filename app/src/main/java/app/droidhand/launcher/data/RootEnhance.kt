package app.droidhand.launcher.data

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * 增强功能总开关 + 特权后端探测。
 *
 * - [enabled]：用户在「设置 → 系统与高级 → 增强功能」里的选择；关闭后应用完全不执行任何特权命令。
 * - [available]：本机是否有可用的特权后端（固件通道或 su，只探测一次并缓存；关闭增强时不会探测）。
 * - [backend]：当前选中的后端：
 *   1. [PrivilegeKind.PSERVER]：Retroid / 奥丁固件自带的 PServerBinder（uid=0，用户无需 Root）；
 *   2. [PrivilegeKind.XSU]：部分固件自带的 /product/bin/xsu（探测口）；
 *   3. [PrivilegeKind.SU]：标准 su（Magisk / KernelSU / APatch）；
 *   4. [PrivilegeKind.NONE]：不可用，残留基础模式。
 * - [active]：enabled && available，只有这时 [suOut] / [execBytes] / [spawn] 才会真正执行。
 * - [status]：给设置页展示的状态流，探测结果变化时 UI 会跟着刷新。
 *
 * 业务代码统一走这里（或走被它包住的 [SessionGuard.suOut]），不要自己拼 `su` 命令；
 * 这样基础模式下不会误弹 Root 授权框，也不会在每次操作时白等一个不存在的 su。
 *
 * 注意：探测可能耗时数秒，只允许在 IO 线程调用 [available]/[active]/[request]/[recheck]；
 * [setEnabled]/[cached]/[activeCached]/[uiReady] 永远不阻塞（可在主线程调用）。
 */
object RootEnhance {
    private const val TAG = "RootEnhance"

    enum class Status {
        /** 开关已关闭：基础模式，不调用任何特权通道。 */
        DISABLED,
        /** 开关开着但还没探测（或刚重新探测）。 */
        UNKNOWN,
        /** 有可用后端（固件通道或 su），增强功能生效。 */
        GRANTED,
        /** 没有可用后端，自动降级到基础模式。 */
        DENIED,
    }

    @Volatile
    private var enabledState: Boolean = true

    /** 每次开关变化自增，用来丢弃开关切换期间完成的过期探测结果。 */
    private val generation = AtomicLong(0L)

    /** 只串行化真正执行探测/授权线程，绝不与主线程的 setEnabled/cached 抢锁。 */
    private val probeLock = Any()

    private val availableState = AtomicReference<Boolean?>(null)
    private val backendState = AtomicReference<PrivilegeKind?>(null)

    private val _status = MutableStateFlow(Status.UNKNOWN)
    val status: StateFlow<Status> = _status

    private val _backend = MutableStateFlow(PrivilegeKind.NONE)
    val backend: StateFlow<PrivilegeKind> = _backend

    val enabled: Boolean get() = enabledState

    fun backendNow(): PrivilegeKind =
        if (!enabledState) PrivilegeKind.NONE else (backendState.get() ?: PrivilegeKind.NONE)

    /**
     * UI 用：开关开着，并且还没被确认不可用（未知视为可用，避免启动探测完成前误隐藏入口）。
     * 真正执行前仍应走 [active] / [suOut]，不能拿这个值代替权限判断。
     */
    fun uiReady(): Boolean = enabledState && availableState.get() != false

    /** 只读缓存：null = 还没探过，false = 关闭或已确认不可用。 */
    fun cached(): Boolean? = if (!enabledState) false else availableState.get()

    /** 只读缓存（严格版）：没有确认可用就是 false。 */
    fun activeCached(): Boolean = enabledState && availableState.get() == true

    fun setEnabled(on: Boolean) {
        if (enabledState == on) return
        enabledState = on
        generation.incrementAndGet()
        availableState.set(null)
        backendState.set(null)
        _backend.value = PrivilegeKind.NONE
        _status.value = if (on) Status.UNKNOWN else Status.DISABLED
    }

    /**
     * 探测可用后端（IO 线程）。关闭增强时直接返回 false，不会启动任何 su/PServer 调用。
     * 结果缓存；需要重新探测用 [recheck]。
     */
    fun available(): Boolean {
        if (!enabledState) {
            _status.value = Status.DISABLED
            _backend.value = PrivilegeKind.NONE
            return false
        }
        availableState.get()?.let {
            publish(it)
            return it
        }
        synchronized(probeLock) {
            while (true) {
                if (!enabledState) {
                    _status.value = Status.DISABLED
                    _backend.value = PrivilegeKind.NONE
                    return false
                }
                availableState.get()?.let {
                    publish(it)
                    return it
                }
                val gen = generation.get()
                val kind = probeBackend(8_000L)
                if (!enabledState) {
                    _status.value = Status.DISABLED
                    _backend.value = PrivilegeKind.NONE
                    return false
                }
                // 探测期间用户切换过开关：丢弃这次结果，按当前开关状态重新探测。
                if (generation.get() != gen) continue
                backendState.set(kind)
                _backend.value = kind
                val ok = kind != PrivilegeKind.NONE
                availableState.set(ok)
                publish(ok)
                Log.i(TAG, "probe -> kind=$kind ok=$ok")
                return ok
            }
        }
    }

    /** 清掉缓存重新探测（设置页「检测」/ 用户授权后刷新；IO 线程）。 */
    fun recheck(): Boolean {
        if (!enabledState) {
            _status.value = Status.DISABLED
            _backend.value = PrivilegeKind.NONE
            return false
        }
        availableState.set(null)
        backendState.set(null)
        _backend.value = PrivilegeKind.NONE
        _status.value = Status.UNKNOWN
        return available()
    }

    /**
     * 主动发起授权/探测（IO 线程）：固件通道可直接通过；需要 su 时留足 30s 给
     * Magisk/KernelSU 弹框点「允许」。关闭增强时不会请求。
     */
    fun request(): Boolean {
        if (!enabledState) {
            _status.value = Status.DISABLED
            _backend.value = PrivilegeKind.NONE
            return false
        }
        synchronized(probeLock) {
            if (!enabledState) {
                _status.value = Status.DISABLED
                _backend.value = PrivilegeKind.NONE
                return false
            }
            val gen = generation.get()
            availableState.set(null)
            backendState.set(null)
            _backend.value = PrivilegeKind.NONE
            _status.value = Status.UNKNOWN
            val kind = probeBackend(30_000L)
            if (!enabledState) {
                _status.value = Status.DISABLED
                _backend.value = PrivilegeKind.NONE
                return false
            }
            if (generation.get() != gen) return false
            backendState.set(kind)
            _backend.value = kind
            val ok = kind != PrivilegeKind.NONE
            availableState.set(ok)
            publish(ok)
            Log.i(TAG, "request -> kind=$kind ok=$ok")
            return ok
        }
    }

    /** enabled && available；仅在开关开着时才可能探测（IO 线程）。 */
    fun active(): Boolean = enabledState && available()

    /** 唯一允许执行业务特权命令的文本入口：未开启增强或没有后端时返回 null。 */
    fun suOut(command: String, timeoutMillis: Long = 8_000L): String? {
        if (!active()) return null
        val kind = backendState.get() ?: return null
        return Privilege.execAs(kind, command, timeoutMillis)
    }

    fun su(command: String): Boolean = suOut(command) != null

    /** 二进制安全的 stdout 读取（Moonlight 数据库/证书等）。 */
    fun execBytes(command: String, timeoutMillis: Long = 8_000L): ByteArray? {
        if (!active()) return null
        val kind = backendState.get() ?: return null
        return Privilege.execBytesAs(kind, command, timeoutMillis)
    }

    /** 长驻命令（getevent 等）：仅 su/xsu 支持直接返回 Process；PServer 返回 null。 */
    fun spawn(command: String): Process? {
        if (!active()) return null
        val kind = backendState.get() ?: return null
        return Privilege.spawnAs(kind, command)
    }

    /** PServer 后台脚本：仅固件通道实现；返回 pid（调用方读输出文件并负责 kill）。 */
    fun launchBackground(script: String, scriptFile: File, outFile: File, timeoutMs: Long = 5_000L): Int? {
        if (!active()) return null
        val kind = backendState.get() ?: return null
        if (kind != PrivilegeKind.PSERVER) return null
        return Privilege.launchBackground(kind, script, scriptFile, outFile, timeoutMs)
    }

    fun killBackground(pid: Int) {
        if (pid <= 0) return
        val kind = backendState.get() ?: return
        Privilege.killPid(kind, pid)
    }

    fun backendLabel(): String = when (backendNow()) {
        PrivilegeKind.PSERVER -> "本机系统通道（无需 Root）"
        PrivilegeKind.XSU -> "本机系统通道（无需 Root）"
        PrivilegeKind.SU -> "Root 授权"
        PrivilegeKind.NONE -> "未授权 / 基础模式"
    }

    private fun publish(ok: Boolean) {
        _status.value = if (ok) Status.GRANTED else Status.DENIED
    }

    private fun probeBackend(timeoutMs: Long): PrivilegeKind {
        // 免 Root 优先：固件通道 → xsu → 标准 su。
        try {
            if (Privilege.probePserver(minOf(timeoutMs, 4_000L))) return PrivilegeKind.PSERVER
        } catch (_: Throwable) {
        }
        try {
            if (Privilege.probeXsu(minOf(timeoutMs, 4_000L))) return PrivilegeKind.XSU
        } catch (_: Throwable) {
        }
        try {
            if (Privilege.probeSu(timeoutMs)) return PrivilegeKind.SU
        } catch (_: Throwable) {
        }
        return PrivilegeKind.NONE
    }
}
