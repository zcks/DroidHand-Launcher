package app.droidhand.launcher.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 局域网里没配对到 Moonlight 的 Sunshine 主机（mDNS `_nvstream._tcp`）。
 *
 * 只做发现与提示，不写 Moonlight 的配对数据库（不改宿主）：宿主管理页把已配对主机和
 * 这里发现的新主机并排显示，新主机仍需在 Moonlight 里完成 PIN 配对。
 */
object MoonlightDiscovery {
    private const val SERVICE_TYPE = "_nvstream._tcp."

    data class Discovered(
        val name: String,
        val host: String,
        val port: Int,
    ) {
        val address: String get() = "$host:$port"
    }

    private val _hosts = MutableStateFlow<List<Discovered>>(emptyList())
    val hosts: StateFlow<List<Discovered>> = _hosts

    private val lock = Any()
    private var nsd: NsdManager? = null
    private var listener: NsdManager.DiscoveryListener? = null
    private var discovering = false
    private var resolving = false
    /** 每次 start/stop 自增，用来丢弃上一轮迟到的 resolve/discovery 回调。 */
    private var generation = 0
    private val pending = ArrayDeque<NsdServiceInfo>()
    private val found = LinkedHashMap<String, Discovered>()

    fun start(ctx: Context) {
        synchronized(lock) {
            if (discovering) return
            val mgr = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            val gen = ++generation
            val l = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    synchronized(lock) {
                        if (gen == generation) discovering = false
                    }
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    synchronized(lock) {
                        if (gen != generation || !discovering) return
                        pending.addLast(serviceInfo)
                    }
                    resolveNext(gen)
                }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    synchronized(lock) {
                        if (gen != generation) return
                        val sName = serviceInfo.serviceName.orEmpty()
                        val lostHost = serviceInfo.host?.hostAddress ?: ""
                        // resolve 之后存的是解析到的 IP，lost 回调通常只有 serviceName/port（没有 host），
                        // 所以按 服务名/端口 或 相同 IP/端口 匹配，不能拿解析后的 IP 当唯一键。
                        val keys = found.entries.filter { (_, d) ->
                            d.port == serviceInfo.port && (
                                (sName.isNotBlank() && d.name == sName) ||
                                    (lostHost.isNotBlank() && d.host == lostHost) ||
                                    (sName.isBlank() && lostHost.isBlank())
                                )
                        }.map { it.key }
                        if (keys.isNotEmpty()) {
                            keys.forEach { found.remove(it) }
                            _hosts.value = found.values.toList()
                        }
                    }
                }
            }
            nsd = mgr
            listener = l
            discovering = true
            resolving = false
            pending.clear()
            found.clear()
            _hosts.value = emptyList()
            try {
                mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
            } catch (_: Throwable) {
                if (gen == generation) {
                    discovering = false
                    nsd = null
                    listener = null
                }
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            val mgr = nsd
            val l = listener
            generation++
            discovering = false
            pending.clear()
            resolving = false
            nsd = null
            listener = null
            found.clear()
            _hosts.value = emptyList()
            if (mgr != null && l != null) {
                try { mgr.stopServiceDiscovery(l) } catch (_: Throwable) {}
            }
        }
    }

    private fun resolveNext(gen: Int) {
        val info: NsdServiceInfo
        val mgr: NsdManager
        synchronized(lock) {
            if (gen != generation) return
            if (resolving || !discovering) return
            val next = pending.removeFirstOrNull() ?: return
            val current = nsd ?: return
            info = next
            mgr = current
            resolving = true
        }
        try {
            @Suppress("DEPRECATION")
            mgr.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    synchronized(lock) { if (gen == generation) resolving = false }
                    resolveNext(gen)
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    try {
                        if (gen != generation) return
                        val host = serviceInfo.host?.hostAddress ?: ""
                        if (host.isNotEmpty()) {
                            val d = Discovered(
                                name = serviceInfo.serviceName.ifBlank { host },
                                host = host,
                                port = serviceInfo.port,
                            )
                            synchronized(lock) {
                                if (gen == generation) {
                                    found["${d.name}:${d.port}"] = d
                                    _hosts.value = found.values.toList()
                                }
                            }
                        }
                    } finally {
                        synchronized(lock) { if (gen == generation) resolving = false }
                    }
                    resolveNext(gen)
                }
            })
        } catch (_: Throwable) {
            synchronized(lock) { if (gen == generation) resolving = false }
            resolveNext(gen)
        }
    }
}