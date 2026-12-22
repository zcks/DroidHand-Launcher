package app.droidhand.launcher.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Root 增强总开关 + 能力缓存。
 *
 * - [enabled]：用户在「设置 → 系统与高级 → Root 增强」里的选择；关闭后应用完全不执行 su。
 * - [available]：本机 su 是否可用（只探测一次并缓存；关闭增强时不会探测）。
 * - [active]：enabled && available，只有这时 [suOut] / [su] 才会真正执行。
 * - [status]：给设置页展示的状态流，探测结果变化时 UI 会跟着刷新。
 *
 * 业务代码统一走这里（或走被它包住的 [SessionGuard.suOut]），不要自己拼 `su` 命令；
 * 这样基础模式下不会误弹 Root 授权框，也不会在每次操作时白等一个不存在的 su。
 *
 * 注意：探测 su 可能耗时数秒，只允许在 IO 线程调用 [available]/[active]/[request]/[recheck]；
 * [setEnabled]/[cached]/[activeCached]/[uiReady] 永远不阻塞（可在主线程调用）。
 */
object RootEnhance {

    enum class Status {
        /** 开关已关闭：基础模式，不调用 su。 */
        DISABLED,
        /** 开关开着但还没探测（或刚重新探测）。 */
        UNKNOWN,
        /** su 可用，增强功能生效。 */
        GRANTED,
        /** su 不可用或未授权，自动降级到基础模式。 */
        DENIED,
    }

    @Volatile
    private var enabledState: Boolean = true

    /** 每次开关变化自增，用来丢弃开关切换期间完成的过期探测结果。 */
    private val generation = AtomicLong(0L)

    /** 只串行化真正执行 su 的探测/授权线程，绝不与主线程的 setEnabled/cached 抢锁。 */
    private val probeLock = Any()

    private val availableState = AtomicReference<Boolean?>(null)

    private val _status = MutableStateFlow(Status.UNKNOWN)
    val status: StateFlow<Status> = _status

    val enabled: Boolean get() = enabledState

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
        _status.value = if (on) Status.UNKNOWN else Status.DISABLED
    }

    /**
     * 探测 su 是否可用（IO 线程）。关闭增强时直接返回 false，不会启动任何 su 进程。
     * 结果缓存；需要重新探测用 [recheck]。
     */
    fun available(): Boolean {
        if (!enabledState) {
            _status.value = Status.DISABLED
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
                    return false
                }
                availableState.get()?.let {
                    publish(it)
                    return it
                }
                val gen = generation.get()
                val ok = probe(8_000L)
                if (!enabledState) {
                    _status.value = Status.DISABLED
                    return false
                }
                // 探测期间用户切换过开关：丢弃这次结果，按当前开关状态重新探测。
                if (generation.get() != gen) continue
                availableState.set(ok)
                publish(ok)
                return ok
            }
        }
    }

    /** 清掉缓存重新探测（设置页「检测」/ 用户授权后刷新；IO 线程）。 */
    fun recheck(): Boolean {
        if (!enabledState) {
            _status.value = Status.DISABLED
            return false
        }
        availableState.set(null)
        _status.value = Status.UNKNOWN
        return available()
    }

    /**
     * 主动发起 Root 授权请求（IO 线程）：给用户留足在 KernelSU/Magisk 弹框里点「允许」的时间（30s）。
     * 关闭 Root 增强时不会请求。
     */
    fun request(): Boolean {
        if (!enabledState) {
            _status.value = Status.DISABLED
            return false
        }
        synchronized(probeLock) {
            if (!enabledState) {
                _status.value = Status.DISABLED
                return false
            }
            val gen = generation.get()
            availableState.set(null)
            _status.value = Status.UNKNOWN
            val ok = probe(30_000L)
            if (!enabledState) {
                _status.value = Status.DISABLED
                return false
            }
            if (generation.get() != gen) return false
            availableState.set(ok)
            publish(ok)
            return ok
        }
    }

    /** enabled && available；仅在开关开着时才可能探测 su（IO 线程）。 */
    fun active(): Boolean = enabledState && available()

    /** 唯一允许执行 su 的业务入口：未开启增强或未授权时返回 null，调用方走基础兜底/提示。 */
    fun suOut(command: String, timeoutMillis: Long = 8_000L): String? =
        if (!active()) null else SessionGuard.suOutRaw(command, timeoutMillis)

    fun su(command: String): Boolean = suOut(command) != null

    private fun publish(ok: Boolean) {
        _status.value = if (ok) Status.GRANTED else Status.DENIED
    }

    private fun probe(timeoutMs: Long): Boolean = try {
        SessionGuard.suOutRaw("id -u", timeoutMs)?.trim() == "0"
    } catch (_: Exception) {
        false
    }
}