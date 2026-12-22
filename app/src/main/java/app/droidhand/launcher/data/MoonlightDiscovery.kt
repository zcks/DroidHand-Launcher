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
    private val pending = ArrayDeque<NsdServiceInfo>()
    private val found = LinkedHashMap<String, Discovered>()

    fun start(ctx: Context) {
        synchronized(lock) {
            if (discovering) return
            val mgr = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            val l = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    synchronized(lock) { discovering = false }
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    synchronized(lock) {
                        pending.addLast(serviceInfo)
                    }
                    resolveNext()
                }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    val key = serviceInfo.serviceName + "|" + (serviceInfo.host?.hostAddress ?: "") + ":" + serviceInfo.port
                    synchronized(lock) {
                        if (found.remove(key) != null) _hosts.value = found.values.toList()
                    }
                }
            }
            nsd = mgr
            listener = l
            discovering = true
            found.clear()
            _hosts.value = emptyList()
            try {
                mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
            } catch (_: Throwable) {
                discovering = false
                nsd = null
                listener = null
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            val mgr = nsd
            val l = listener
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

    private fun resolveNext() {
        val info: NsdServiceInfo
        synchronized(lock) {
            if (resolving) return
            val next = pending.removeFirstOrNull() ?: return
            info = next
            resolving = true
        }
        val mgr = nsd ?: run {
            synchronized(lock) { resolving = false }
            return
        }
        try {
            @Suppress("DEPRECATION")
            mgr.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    synchronized(lock) { resolving = false }
                    resolveNext()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    try {
                        val host = serviceInfo.host?.hostAddress ?: ""
                        if (host.isNotEmpty()) {
                            val d = Discovered(
                                name = serviceInfo.serviceName.ifBlank { host },
                                host = host,
                                port = serviceInfo.port,
                            )
                            synchronized(lock) {
                                found[d.name + "|" + d.host + ":" + d.port] = d
                                _hosts.value = found.values.toList()
                            }
                        }
                    } finally {
                        synchronized(lock) { resolving = false }
                    }
                    resolveNext()
                }
            })
        } catch (_: Throwable) {
            synchronized(lock) { resolving = false }
        }
    }
}
