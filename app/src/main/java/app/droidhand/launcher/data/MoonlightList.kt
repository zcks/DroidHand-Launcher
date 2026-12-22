package app.droidhand.launcher.data

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.util.Xml
import app.droidhand.launcher.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.KeyFactory
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Moonlight（月光·阿西西版）串流主机管理。
 *
 * 一台主机对应主页一块「串流设备磁贴」：读取 computers4.db 的配对主机、在线 / RTT / 当前运行应用，
 * 以及 applist XML 里的 Desktop AppId（只用于点击后直接进串流，不再展开成每个游戏一块磁贴）。
 * 不修改 Moonlight 数据；配对 / 改地址仍通过打开 Moonlight 完成。
 */
object MoonlightList {
    private const val TAG = "MoonlightList"

    private val HOST_PKGS = listOf("com.limelight.unofficialA", "com.limelight")
    private const val ACTIVITY = "com.limelight.ShortcutTrampoline"
    private const val DB_NAME = "computers4.db"
    private const val WAKE_TIMEOUT_MS = 90_000L
    private const val SESSION_PREFS = "droidhand_moonlight_session"
    private const val STREAM_UNIQUE_ID = "0123456789ABCDEF"

    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "moonlight-su").apply { isDaemon = true }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wakeJobs = ConcurrentHashMap<String, Job>()
    private val refreshMutex = Mutex()
    private val appNames = ConcurrentHashMap<String, Map<Int, String>>()
    private val lastRttProbe = AtomicLong(0L)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val UUID_RE = Regex("[0-9A-Fa-f-]{1,64}")

    data class Address(val host: String, val port: Int)

    data class Host(
        val uuid: String,
        val name: String,
        val addresses: List<Address> = emptyList(),
        val mac: String? = null,
        val online: Boolean = false,
        val rttMs: Long? = null,
        val activeAddress: String? = null,
        /** 当前走通的连接方式：LOCAL / FRP / IPV6（离线时 null）。 */
        val connectionKind: String? = null,
        /** 从 /applist 解析出的 Desktop 应用 ID；null = 未识别。 */
        val desktopAppId: Int? = null,
        val waking: Boolean = false,
        val wakeDeadline: Long = 0L,
        val runningAppName: String? = null,
        val runningAppId: Int? = null,
        val wakeError: String? = null,
    ) {
        val key: String get() = "moonlight-host:$uuid"
        val label: String get() = name.ifBlank { uuid.take(8) }
        val hasDesktop: Boolean get() = desktopAppId != null
        fun primaryAddress(): String = activeAddress ?: addresses.firstOrNull()?.let { "${it.host}:${it.port}" } ?: "—"
    }

    @Volatile
    var lastError: String? = null
        private set

    /** 主机服务器证书（computers4.db 的 ServerCert blob），给 mTLS 请求用。 */
    @Volatile
    private var hostCerts: Map<String, ByteArray> = emptyMap()

    private val _hosts = MutableStateFlow<List<Host>>(emptyList())
    val hosts: StateFlow<List<Host>> = _hosts

    /** 清空内存里的主机列表并给出提示（关闭 Root 增强/未授权时用；不删任何 Moonlight 数据）。 */
    fun clearHosts(reason: String? = null) {
        if (_hosts.value.isNotEmpty()) _hosts.value = emptyList()
        appNames.clear()
        hostCerts = emptyMap()
        lastError = reason
    }

    fun findHost(uuid: String?): Host? = _hosts.value.firstOrNull { it.uuid == uuid }

    fun isInstalled(ctx: Context): Boolean = hostPkg(ctx) != null

    fun installedPackage(ctx: Context): String? = hostPkg(ctx)

    /** 当前在线主机的最小探测 RTT，给串流 HUD 的「延迟」栏用。 */
    fun currentLatencyMs(): Long? =
        _hosts.value.filter { it.online && it.rttMs != null }.minOfOrNull { it.rttMs!! }

    private fun hostPkg(ctx: Context): String? = HOST_PKGS.firstOrNull { installed(ctx, it) }

    private fun installed(ctx: Context, pkg: String): Boolean = try {
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: Exception) {
        false
    }

    /**
     * 重新读取 Moonlight 配对数据与 applist 缓存（解析 Desktop AppId），再探测主机在线状态。
     * preferHostUuid：刚直连同步过的主机优先用 DroidHand 自己的缓存。
     */
    suspend fun refresh(ctx: Context, preferHostUuid: String? = null): Boolean = withContext(Dispatchers.IO) {
        refreshMutex.withLock { refreshLocked(ctx, preferHostUuid) }
    }

    private suspend fun refreshLocked(ctx: Context, preferHostUuid: String? = null): Boolean = withContext(Dispatchers.IO) {
        if (!RootEnhance.enabled) {
            clearHosts("需要开启 Root 增强（设置 → 系统与高级）后读取 Moonlight 主机")
            return@withContext false
        }
        val pkg = hostPkg(ctx)
        if (pkg == null) {
            if (_hosts.value.isNotEmpty()) _hosts.value = emptyList()
            appNames.clear()
            lastError = null
            return@withContext false
        }
        if (!RootEnhance.active()) {
            clearHosts("需要 Root 授权（设置 → 系统与高级 → Root 授权状态）后读取 Moonlight 主机")
            return@withContext false
        }
        var dataRoot: String? = null
        var dbBytes: ByteArray? = null
        for (candidate in listOf("/data/user/0/$pkg", "/data/data/$pkg")) {
            val b = suBytes("cat '${sq("$candidate/databases/$DB_NAME")}'", 6_000L)
            if (b != null && b.isNotEmpty()) {
                dataRoot = candidate
                dbBytes = b
                break
            }
        }
        val root = dataRoot
        if (root == null || dbBytes == null) {
            lastError = "读取 Moonlight 数据失败：需要 Root 授权，或 Moonlight 还没有配对数据"
            Log.w(TAG, "read $DB_NAME failed")
            return@withContext false
        }
        val dbCopy = File(ctx.cacheDir, "moonlight/$DB_NAME")
        try {
            dbCopy.parentFile?.mkdirs()
            dbCopy.writeBytes(dbBytes)
        } catch (e: Exception) {
            lastError = "写入临时数据失败：${e.message}"
            return@withContext false
        }
        val rows = readHosts(dbCopy)
        try { dbCopy.delete() } catch (_: Exception) {}
        if (rows == null) {
            lastError = "解析 Moonlight 主机数据失败"
            return@withContext false
        }
        hostCerts = rows.mapNotNull { r -> r.cert?.let { r.uuid to it } }.toMap()

        val oldHosts = _hosts.value.associateBy { it.uuid }
        val nextHosts = ArrayList<Host>(rows.size)
        for (row in rows) {
            val moonPath = "$root/cache/applist/${row.uuid}"
            val moonXml = suText("cat '${sq(moonPath)}'", 6_000L)?.takeIf { it.isNotBlank() }
            val moonMtime = if (moonXml != null) {
                suText("stat -c %Y '${sq(moonPath)}' 2>/dev/null", 1_500L)?.trim()?.toLongOrNull()?.times(1000L) ?: 0L
            } else 0L
            val ourFile = appListCacheFile(ctx, row.uuid)
            val ourXml = readCachedAppList(ctx, row.uuid)
            val ourMtime = if (ourXml != null) ourFile.lastModified() else 0L
            val xml = when {
                preferHostUuid == row.uuid && ourXml != null -> ourXml
                ourXml != null && (moonXml == null || ourMtime > moonMtime) -> ourXml
                else -> moonXml ?: ourXml
            }
            val xmlApps = xml?.let { parseAppList(it) } ?: emptyList()
            val desktopId = findDesktopId(xmlApps)
            if (xmlApps.isNotEmpty()) appNames[row.uuid] = xmlApps.associate { it.id to it.title }
            else appNames.remove(row.uuid)
            val prev = oldHosts[row.uuid]
            nextHosts.add(
                Host(
                    uuid = row.uuid,
                    name = row.name,
                    addresses = parseAddresses(row.addresses),
                    mac = row.mac?.takeIf { validMac(it) } ?: prev?.mac,
                    online = prev?.online ?: false,
                    rttMs = prev?.rttMs,
                    activeAddress = prev?.activeAddress,
                    connectionKind = prev?.connectionKind,
                    desktopAppId = desktopId,
                    waking = prev?.waking ?: false,
                    wakeDeadline = prev?.wakeDeadline ?: 0L,
                    runningAppName = prev?.runningAppName,
                    runningAppId = prev?.runningAppId,
                    wakeError = prev?.wakeError,
                )
            )
        }
        if (!RootEnhance.enabled) {
            clearHosts("需要开启 Root 增强（设置 → 系统与高级）后读取 Moonlight 主机")
            return@withContext false
        }
        val sortedHosts = nextHosts.sortedWith(compareBy({ it.name.lowercase() }, { it.uuid }))
        _hosts.value = sortedHosts
        lastError = null
        probeHosts(ctx)
        true
    }

    private fun findDesktopId(apps: List<XmlApp>): Int? {
        val exact = apps.firstOrNull { it.title.equals("desktop", true) }
        if (exact != null) return exact.id
        val loose = apps.firstOrNull {
            val t = it.title.lowercase()
            t.contains("desktop") || t.contains("桌面")
        }
        return loose?.id
    }

    /** 轻量探测每台主机：无活跃网络直接全部离线；否则并发 TCP 连接候选地址，并读取 /serverinfo。 */
    suspend fun probeHosts(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        val hosts = _hosts.value
        if (hosts.isEmpty()) return@withContext false
        val (hasNet, _) = networkState(ctx)
        if (!hasNet) {
            val updated = hosts.map {
                if (it.online || it.rttMs != null) it.copy(
                    online = false, rttMs = null, activeAddress = null, connectionKind = null, runningAppName = null, runningAppId = null,
                ) else it
            }
            val changed = updated != hosts
            if (changed) _hosts.value = updated
            return@withContext changed
        }
        val results = coroutineScope {
            hosts.map { h -> async { probeOne(h) } }.awaitAll()
        }
        val byId = results.associateBy { it.uuid }
        var hostsChanged = false
        _hosts.update { list ->
            list.map { h ->
                val r = byId[h.uuid] ?: return@map h
                val nr = h.copy(
                    online = r.online,
                    rttMs = r.rttMs,
                    activeAddress = if (r.online) r.activeAddress else null,
                    connectionKind = if (r.online) r.connectionKind else null,
                    mac = h.mac ?: r.mac,
                    runningAppName = if (r.online) r.runningApp else null,
                    runningAppId = if (r.online) r.runningAppId else null,
                    wakeError = if (r.online) null else h.wakeError,
                )
                if (nr != h) hostsChanged = true
                nr
            }
        }
        hostsChanged
    }

    private data class ProbeResult(
        val uuid: String,
        val online: Boolean,
        val rttMs: Long?,
        val runningApp: String?,
        val runningAppId: Int?,
        val mac: String? = null,
        val activeAddress: String? = null,
        val connectionKind: String? = null,
    )

    private suspend fun probeOne(host: Host): ProbeResult {
        // 必须 /serverinfo 真正返回 200 才算在线：frp 隧道在后端 Sunshine 停止时
        // TCP 仍可能连上（frps 先 accept 再断开），单看 TCP 会把离线主机误判成在线。
        val probed = coroutineScope {
            host.addresses.map { addr ->
                async {
                    val ms = tcpProbe(addr) ?: return@async null
                    val info = fetchServerInfo(addr) ?: return@async null
                    Triple(addr, ms, info)
                }
            }.awaitAll().filterNotNull()
        }
        val best = probed.minByOrNull { it.second }
        val bestAddr = best?.first
        val resolvedMac = if (host.mac == null) {
            val lan = (bestAddr?.takeIf { isLanIpv4(it.host) }
                ?: host.addresses.firstOrNull { isLanIpv4(it.host) })
            lan?.host?.let { arpMac(it) }
        } else null
        if (best == null || bestAddr == null) return ProbeResult(host.uuid, false, null, null, null, resolvedMac, null, null)
        val runningId = best.third.currentGame
        val runningName = runningId?.let { id ->
            appNames[host.uuid]?.get(id) ?: if (id == host.desktopAppId) "Desktop" else "App $id"
        }
        return ProbeResult(
            host.uuid, true, best.second, runningName, runningId, resolvedMac,
            "${bestAddr.host}:${bestAddr.port}", classifyConnection(bestAddr.host),
        )
    }

    /** 当前可用地址类型：局域网 IPv4 = LOCAL；IPv6 字面量 = IPV6；域名/公网地址 = FRP。 */
    private fun classifyConnection(host: String): String {
        val h = host.trim().removeSurrounding("[", "]")
        if (isLanIpv4(h)) return "LOCAL"
        if (h.contains(':')) return "IPV6"
        return "FRP"
    }

    private fun isLanIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val nums = parts.map { it.toIntOrNull() ?: return false }
        if (nums.any { it !in 0..255 }) return false
        return nums[0] == 10 || (nums[0] == 192 && nums[1] == 168) ||
            (nums[0] == 172 && nums[1] in 16..31)
    }

    private fun arpMac(ip: String): String? {
        if (!isLanIpv4(ip)) return null
        val one = suText("ip neigh show ${sq(ip)}", 1_500L).orEmpty()
        Regex("(?i)lladdr\\s+([0-9a-f]{2}(?::[0-9a-f]{2}){5})").find(one)?.groupValues?.get(1)?.let {
            if (validMac(it)) return it
        }
        val table = suText("cat /proc/net/arp", 1_500L).orEmpty()
        for (line in table.lineSequence()) {
            val cols = line.trim().split(Regex("\\s+"))
            if (cols.size >= 4 && cols[0] == ip && validMac(cols[3])) return cols[3]
        }
        return null
    }

    private fun tcpProbe(addr: Address): Long? {
        val started = System.nanoTime()
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(addr.host, addr.port), 800)
            }
            (System.nanoTime() - started) / 1_000_000L
        } catch (e: Exception) {
            null
        }
    }

    private data class ServerInfo(val currentGame: Int?, val httpsPort: Int)

    private fun fetchCurrentGame(addr: Address): Int? = fetchServerInfo(addr)?.currentGame

    private fun fetchServerInfo(addr: Address): ServerInfo? {
        val host = if (addr.host.contains(':') && !addr.host.startsWith("[")) "[${addr.host}]" else addr.host
        val url = "http://$host:${addr.port}/serverinfo?uniqueid=$STREAM_UNIQUE_ID&uuid=11111111-1111-1111-1111-111111111111"
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 800
            c.readTimeout = 900
            c.requestMethod = "GET"
            try {
                if (c.responseCode != 200) return null
                val text = c.inputStream.use { it.readTextCapped(256 * 1024) }
                val state = Regex("<state>\\s*([^<]+?)\\s*</state>").find(text)?.groupValues?.get(1)?.trim()
                val rawId = Regex("<currentgame>\\s*(\\d+)\\s*</currentgame>").find(text)?.groupValues?.get(1)?.toIntOrNull()
                val id = if (state != null && state.endsWith("_SERVER_BUSY")) rawId?.takeIf { it > 0 } else null
                val hp = Regex("<HttpsPort>\\s*(\\d+)\\s*</HttpsPort>").find(text)?.groupValues?.get(1)?.toIntOrNull()
                    ?.takeIf { it in 1..65535 } ?: 47984
                ServerInfo(id, hp)
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun pickServerInfo(host: Host): Pair<Address, ServerInfo>? = coroutineScope {
        val all = host.addresses.mapIndexed { idx, addr -> async { idx to fetchServerInfo(addr) } }.awaitAll()
        val hit = all.firstOrNull { it.second != null } ?: return@coroutineScope null
        host.addresses[hit.first] to hit.second!!
    }

    private fun networkState(ctx: Context): Pair<Boolean, Boolean> {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val net = cm?.activeNetwork ?: return false to false
            val caps = cm.getNetworkCapabilities(net)
            val mobile = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            true to mobile
        } catch (e: Exception) {
            true to false
        }
    }

    /** 串流期间 HUD 的延迟读数：按 5 秒节流重测在线主机的 TCP RTT。 */
    fun refreshLatencyIfDue() {
        val now = SystemClock.elapsedRealtime()
        val last = lastRttProbe.get()
        if (now - last < 5_000L) return
        if (!lastRttProbe.compareAndSet(last, now)) return
        val online = _hosts.value.filter { it.online }
        if (online.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val rtts = coroutineScope {
                online.map { h ->
                    async {
                        val ms = h.addresses.map { addr -> async { tcpProbe(addr) } }.awaitAll().filterNotNull().minOrNull()
                        h.uuid to ms
                    }
                }.awaitAll().toMap()
            }
            _hosts.update { list ->
                list.map { h ->
                    if (!rtts.containsKey(h.uuid)) return@map h
                    val r = rtts[h.uuid]
                    if (h.online && h.rttMs != r) h.copy(rttMs = r) else h
                }
            }
        }
    }

    private fun clearRunningState() {
        Store.clearRunning()
        Liveness.observed.value = false
    }

    // ---- 退出串流 -----------------------------------------------------------

    fun hasActiveSession(ctx: Context): Boolean =
        ctx.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE).getString("hostUuid", null) != null

    data class QuitResult(
        val ok: Boolean,
        val message: String? = null,
        val skipped: Boolean = false,
    )

    /**
     * 仅当存在 DroidHand 启动的 Moonlight 串流会话、且 Moonlight 进程仍在运行时，
     * 才通过 Sunshine /cancel（mTLS）退出 PC 上的串流；被系统清理时不发 /cancel。
     */
    suspend fun quitActiveStream(ctx: Context): QuitResult = withContext(Dispatchers.IO) {
        val sp = ctx.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)
        val prefUuid = sp.getString("hostUuid", null)
        val pkg = hostPkg(ctx)
        if (pkg == null) {
            sp.edit().clear().apply()
            clearRunningState()
            return@withContext QuitResult(true, skipped = true)
        }
        if (!RootEnhance.active()) {
            return@withContext QuitResult(false, "退出串流：${RootCapability.requirement()}")
        }
        val pids = SessionGuard.suOut("pidof ${sq(pkg)}", 2_000L)?.trim().orEmpty()
        if (pids.isEmpty()) {
            sp.edit().clear().apply()
            clearRunningState()
            return@withContext QuitResult(true, "Moonlight 已被系统清理，未退出 PC 游戏", skipped = true)
        }
        var host = prefUuid?.let { findHost(it) }
        if (host == null) {
            probeHosts(ctx)
            host = _hosts.value.firstOrNull { it.online && it.runningAppId != null }
                ?: prefUuid?.let { findHost(it) }
        }
        if (host == null) {
            sp.edit().clear().apply()
            clearRunningState()
            return@withContext QuitResult(true, "没有检测到正在进行的串流", skipped = true)
        }
        val serverCertDer = hostCerts[host.uuid]
            ?: return@withContext QuitResult(false, "缺少主机证书，无法退出串流")

        val picked = pickServerInfo(host)
        if (picked == null) {
            if (prefUuid != null) return@withContext QuitResult(false, "主机离线，无法退出串流")
            sp.edit().clear().apply()
            clearRunningState()
            return@withContext QuitResult(true, "主机离线，没有正在进行的串流", skipped = true)
        }
        val addr = picked.first
        val info = picked.second
        val httpsPort = info.httpsPort
        if (info.currentGame == null) {
            sp.edit().clear().apply()
            clearRunningState()
            return@withContext QuitResult(true, "PC 上没有正在运行的串流", skipped = true)
        }
        val creds = readClientCreds(pkg)
            ?: return@withContext QuitResult(false, "读取 Moonlight 客户端证书失败（需要 Root 增强）")
        val factory = try {
            buildMutualTls(creds.first, creds.second, serverCertDer)
        } catch (e: Exception) {
            Log.w(TAG, "tls build failed: ${e.message}")
            null
        } ?: return@withContext QuitResult(false, "解析 Moonlight 证书/私钥失败")

        val urlHost = if (addr.host.contains(':') && !addr.host.startsWith("[")) "[${addr.host}]" else addr.host
        val url = "https://$urlHost:$httpsPort/cancel?uniqueid=$STREAM_UNIQUE_ID&uuid=${UUID.randomUUID()}"
        return@withContext try {
            val conn = URL(url).openConnection() as HttpsURLConnection
            conn.sslSocketFactory = factory
            conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
            conn.connectTimeout = 3_000
            conn.readTimeout = 5_000
            conn.requestMethod = "GET"
            conn.useCaches = false
            conn.setRequestProperty("Connection", "close")
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readTextCapped(64 * 1024) }.orEmpty()
            conn.disconnect()
            if (code == 200 && Regex("<cancel>\\s*1\\s*</cancel>").containsMatchIn(body)) {
                sp.edit().clear().apply()
                clearRunningState()
                QuitResult(true)
            } else {
                QuitResult(false, "PC 未确认退出（HTTP $code）")
            }
        } catch (e: Exception) {
            Log.w(TAG, "cancel failed: ${e.message}")
            QuitResult(false, "退出 PC 游戏失败：${e.message?.take(80) ?: "网络错误"}")
        }
    }

    private fun readClientCreds(pkg: String): Pair<ByteArray, ByteArray>? {
        for (candidate in listOf("/data/user/0/$pkg", "/data/data/$pkg")) {
            val crt = suBytes("cat '${sq("$candidate/files/client.crt")}'", 4_000L)
            if (crt != null && crt.isNotEmpty()) {
                val key = suBytes("cat '${sq("$candidate/files/client.key")}'", 4_000L)
                if (key != null && key.isNotEmpty()) return crt to key
            }
        }
        return null
    }

    /** 串流中快速面板「退出串流」：取消 PC 会话 → 立刻结束 Moonlight（防自动重连）→ 回主页。 */
    fun exitStreamAndReturn(ctx: Context, onResult: (QuitResult) -> Unit) {
        val appCtx = ctx.applicationContext
        scope.launch {
            val qr = quitActiveStream(appCtx)
            // 用户明确点了「退出串流」：即使 PC 侧 /cancel 失败/主机离线，也结束本地 Moonlight
            // 并回主页，避免被卡在串流画面里反复自动重连。
            if (qr.ok || RootEnhance.active()) {
                try {
                    val pkg = hostPkg(appCtx)
                    if (pkg != null) {
                        val pids = SessionGuard.suOut("pidof ${sq(pkg)}", 2_000L)?.trim().orEmpty()
                        if (pids.isNotEmpty()) SessionGuard.su("am force-stop $pkg")
                    }
                } catch (_: Exception) {
                }
                appCtx.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
                clearRunningState()
                val finalResult = if (qr.ok) qr else QuitResult(
                    ok = true,
                    message = qr.message?.let { "已结束本地串流（$it）" } ?: "已结束本地串流",
                )
                mainHandler.post {
                    runCatching {
                        appCtx.startActivity(
                            Intent(appCtx, MainActivity::class.java).addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                            )
                        )
                    }
                    onResult(finalResult)
                }
            } else {
                mainHandler.post { onResult(qr) }
            }
        }
    }

    // ---- /applist 直连同步（只解析 Desktop AppId） ---------------------------

    private fun appListCacheFile(ctx: Context, uuid: String): File {
        val safe = if (UUID_RE.matches(uuid)) uuid else uuid.replace(Regex("[^0-9A-Fa-f-]"), "_")
        val dir = File(ctx.cacheDir, "moonlight/applist").apply { mkdirs() }
        val f = File(dir, "$safe.xml")
        return f
    }

    private fun readCachedAppList(ctx: Context, uuid: String): String? = try {
        appListCacheFile(ctx, uuid).takeIf { it.isFile && it.length() > 0L }
            ?.inputStream()?.use { it.readTextCapped(2 * 1024 * 1024) }
    } catch (_: Exception) {
        null
    }

    private fun saveCachedAppList(ctx: Context, uuid: String, xml: String): Boolean = try {
        val f = appListCacheFile(ctx, uuid)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "${f.name}.${System.nanoTime()}.tmp")
        tmp.writeText(xml)
        if (tmp.renameTo(f)) true else {
            tmp.copyTo(f, overwrite = true)
            tmp.delete()
            true
        }
    } catch (e: Exception) {
        Log.w(TAG, "save applist cache failed: ${e.message}")
        false
    }

    /** 用 Moonlight 已配对的客户端证书向 Sunshine 请求 /applist，缓存 XML 供解析 Desktop AppId。 */
    suspend fun syncAppList(ctx: Context, uuid: String): Boolean = withContext(Dispatchers.IO) {
        val host = findHost(uuid) ?: run { lastError = "找不到这台主机"; return@withContext false }
        val pkg = hostPkg(ctx) ?: run { lastError = "未安装 Moonlight"; return@withContext false }
        val serverCertDer = hostCerts[uuid] ?: run { lastError = "缺少主机证书，无法直连同步"; return@withContext false }
        val picked = pickServerInfo(host) ?: run {
            lastError = "主机离线，无法直接同步串流信息"
            return@withContext false
        }
        val target = picked.first
        val httpsPort = picked.second.httpsPort
        val creds = readClientCreds(pkg) ?: run {
            lastError = "读取 Moonlight 客户端证书失败（需要 Root 增强）"
            return@withContext false
        }
        val factory = try {
            buildMutualTls(creds.first, creds.second, serverCertDer)
        } catch (e: Exception) {
            Log.w(TAG, "applist tls build failed: ${e.message}")
            null
        } ?: run { lastError = "解析 Moonlight 证书/私钥失败"; return@withContext false }

        val urlHost = if (target.host.contains(':') && !target.host.startsWith("[")) "[${target.host}]" else target.host
        val url = "https://$urlHost:$httpsPort/applist?uniqueid=$STREAM_UNIQUE_ID&uuid=${UUID.randomUUID()}"
        try {
            val conn = URL(url).openConnection() as HttpsURLConnection
            conn.sslSocketFactory = factory
            conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
            conn.connectTimeout = 3_000
            conn.readTimeout = 6_000
            conn.requestMethod = "GET"
            conn.useCaches = false
            conn.setRequestProperty("Connection", "close")
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readTextCapped(2 * 1024 * 1024) }.orEmpty()
            conn.disconnect()
            if (code == 200 && body.contains("<App")) {
                if (!saveCachedAppList(ctx, uuid, body)) {
                    lastError = "写入应用列表缓存失败"
                    return@withContext false
                }
                lastError = null
                true
            } else {
                lastError = "主机 /applist 返回 HTTP $code 或格式不对"
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "applist sync failed: ${e.message}")
            lastError = "直接同步失败：${e.message?.take(80) ?: "网络错误"}"
            false
        }
    }

    suspend fun syncOrRefresh(ctx: Context, host: Host?): String = withContext(Dispatchers.IO) {
        var direct = false
        var syncErr: String? = null
        if (host != null && host.online) {
            direct = syncAppList(ctx, host.uuid)
            if (!direct) syncErr = lastError
        }
        val ok = refresh(ctx, preferHostUuid = if (direct) host?.uuid else null)
        when {
            direct -> "已刷新串流信息（Desktop 已识别）"
            ok && syncErr != null -> "已读 Moonlight 缓存（直连失败：$syncErr）"
            ok -> "已刷新串流主机信息"
            else -> syncErr ?: lastError ?: "刷新失败"
        }
    }

    private fun buildMutualTls(clientCertPem: ByteArray, keyPem: ByteArray, serverCertDer: ByteArray): SSLSocketFactory {
        val cf = CertificateFactory.getInstance("X.509")
        val clientCert = cf.generateCertificate(ByteArrayInputStream(clientCertPem)) as X509Certificate
        val keyText = String(keyPem, Charsets.US_ASCII)
        var keyDer: ByteArray = if (keyPem.isNotEmpty() && (keyPem[0].toInt() and 0xFF) == 0x30) {
            keyPem
        } else {
            pemDer(keyText) ?: throw IllegalArgumentException("bad private key PEM/DER")
        }
        if (keyText.contains("BEGIN RSA PRIVATE KEY")) keyDer = wrapPkcs1(keyDer)
        val privateKey = try {
            KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyDer))
        } catch (e: Exception) {
            KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(keyDer))
        }
        val serverCert = cf.generateCertificate(ByteArrayInputStream(serverCertDer)) as X509Certificate
        val ks = KeyStore.getInstance(KeyStore.getDefaultType())
        ks.load(null, null)
        ks.setKeyEntry("client", privateKey, CharArray(0), arrayOf(clientCert))
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, CharArray(0))
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
                val c = chain?.firstOrNull() ?: throw CertificateException("empty server chain")
                if (!c.encoded.contentEquals(serverCert.encoded)) throw CertificateException("server cert mismatch")
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf(serverCert)
        }
        val sc = SSLContext.getInstance("TLS")
        sc.init(kmf.keyManagers, arrayOf(tm), SecureRandom())
        return sc.socketFactory
    }

    private fun pemDer(text: String): ByteArray? {
        val m = Regex("-----BEGIN [^-]+-----([\\s\\S]*?)-----END [^-]+-----").find(text) ?: return null
        return Base64.decode(m.groupValues[1].replace(Regex("\\s+"), ""), Base64.DEFAULT)
    }

    private fun wrapPkcs1(der: ByteArray): ByteArray {
        val algId = byteArrayOf(
            0x30, 0x0d, 0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(),
            0xf7.toByte(), 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00,
        )
        val version = byteArrayOf(0x02, 0x01, 0x00)
        val octet = derWrap(0x04, der)
        return derWrap(0x30, version + algId + octet)
    }

    private fun derWrap(tag: Int, content: ByteArray): ByteArray {
        val len = content.size
        val lenBytes = when {
            len < 128 -> byteArrayOf(len.toByte())
            len < 256 -> byteArrayOf(0x81.toByte(), len.toByte())
            else -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), (len and 0xff).toByte())
        }
        return byteArrayOf(tag.toByte()) + lenBytes + content
    }

    // ---- 启动 / 唤醒 -------------------------------------------------------

    /** 点击设备磁贴：把主机与 Desktop AppId 交给 Moonlight 的 ShortcutTrampoline。 */
    fun launchDesktop(ctx: Context, host: Host, appId: Int): Boolean {
        val pkg = hostPkg(ctx) ?: return false
        val intent = Intent(Intent.ACTION_MAIN)
            .setClassName(pkg, ACTIVITY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("UUID", host.uuid)
            .putExtra("AppId", appId.toString())
            .putExtra("AppName", "Desktop")
            .putExtra("HDR", false)
        host.name.takeIf { it.isNotBlank() }?.let { intent.putExtra("Name", it) }
        return try {
            ctx.startActivity(intent)
            ctx.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE).edit()
                .putString("hostUuid", host.uuid)
                .putInt("appId", appId)
                .putLong("at", System.currentTimeMillis())
                .apply()
            true
        } catch (e: Exception) {
            Log.w(TAG, "launchDesktop failed: ${e.message}")
            false
        }
    }

    /** 只打开 Moonlight 的该主机应用库（AppView），给想直接挑 PC 上某个游戏的人。 */
    suspend fun openLibrary(ctx: Context, uuid: String): Boolean = withContext(Dispatchers.IO) {
        val host = findHost(uuid) ?: return@withContext false
        val pkg = hostPkg(ctx) ?: return@withContext false
        val out = suText(
            "am start -n ${pkg}/com.limelight.AppView --es UUID '${sq(uuid)}' --es Name '${sq(host.name)}' 2>&1",
            5_000L,
        )
        val ok = out != null &&
            (out.contains("Starting:") || out.contains("intent has been delivered")) &&
            !out.contains("Error", true) && !out.contains("Exception", true)
        if (!ok) Log.w(TAG, "openLibrary failed: ${out?.take(200)}")
        ok
    }

    /** 打开 Moonlight 主界面（配对、取消配对、重命名 / 改地址）。 */
    fun openApp(ctx: Context): Boolean {
        val pkg = hostPkg(ctx) ?: return false
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            ctx.startActivity(i)
            true
        } catch (e: Exception) {
            Log.w(TAG, "openApp failed: ${e.message}")
            false
        }
    }

    /** 远程唤醒：GET 配置的 HTTPS 地址，带 token 与 MAC 请求头；返回 null = 成功，否则错误文案。 */
    private fun remoteWakeRequest(url: String, token: String, mac: String): String? {
        if (url.isBlank()) return "未配置远程唤醒地址"
        if (!url.startsWith("https://")) return "远程唤醒地址必须以 https:// 开头"
        return try {
            val sep = if (url.contains("?")) "&" else "?"
            val full = url + sep + "_wake=1&_=${System.currentTimeMillis()}"
            val c = URL(full).openConnection() as HttpURLConnection
            c.connectTimeout = 5_000
            c.readTimeout = 6_000
            c.requestMethod = "GET"
            c.useCaches = false
            c.instanceFollowRedirects = false
            c.setRequestProperty("X-DroidHand-Wake-Token", token)
            c.setRequestProperty("X-DroidHand-Wake-Mac", mac)
            c.setRequestProperty("Connection", "close")
            try {
                val code = c.responseCode
                val body = (if (code in 200..299) c.inputStream else c.errorStream)
                    ?.use { it.readTextCapped(64 * 1024) }.orEmpty()
                val ok = try {
                    JSONObject(body).optBoolean("ok", false)
                } catch (_: Exception) {
                    false
                }
                if (code in 200..299 && ok) {
                    null
                } else if (code == 401) {
                    "远程唤醒失败：密钥不正确（401）"
                } else {
                    "远程唤醒失败：HTTP $code"
                }
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            "远程唤醒失败：${e.message?.take(60) ?: "网络错误"}"
        }
    }

    /** 设置页「测试远程唤醒」：只发送一次远程请求，不启动唤醒倒计时。 */
    suspend fun testRemoteWake(ctx: Context, url: String, token: String, mac: String?): String? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext "还没设置远程唤醒地址"
        val m = mac?.takeIf { validMac(it) } ?: return@withContext "这台主机没有记录 MAC，无法测试远程唤醒"
        remoteWakeRequest(url, token, m)
    }

    /** 发唤醒包并每 2 秒探测，最多 90 秒。返回 null 表示已开始，否则是失败原因。 */
    fun wakeHost(ctx: Context, uuid: String, remoteUrl: String = "", remoteToken: String = ""): String? {
        val host = findHost(uuid) ?: return "找不到这台主机"
        if (host.online) return "主机已在线"
        if (wakeJobs.containsKey(uuid)) return null
        val mac = host.mac?.takeIf { validMac(it) } ?: return "未记录 MAC，无法远程唤醒"
        val (hasNet, _) = networkState(ctx)
        if (!hasNet) return "当前没有网络"
        var sent = false
        var remoteErr: String? = null
        if (remoteUrl.isNotBlank()) {
            remoteErr = remoteWakeRequest(remoteUrl, remoteToken, mac)
            if (remoteErr == null) sent = true
        }
        if (!sent && sendWol(mac)) sent = true
        if (!sent) return remoteErr ?: "发送 Wake-on-LAN 失败"
        val deadline = System.currentTimeMillis() + WAKE_TIMEOUT_MS
        updateHost(uuid) { it.copy(waking = true, wakeDeadline = deadline, wakeError = null) }
        val appCtx = ctx.applicationContext
        wakeJobs[uuid] = scope.launch {
            try {
                while (isActive) {
                    delay(2000)
                    val cur = findHost(uuid) ?: return@launch
                    if (!cur.waking) return@launch
                    if (System.currentTimeMillis() >= deadline) {
                        updateHost(uuid) {
                            it.copy(
                                waking = false,
                                wakeDeadline = 0L,
                                wakeError = "主机未响应，请检查电源 / 网线 / WoL 设置",
                            )
                        }
                        return@launch
                    }
                    val r = probeOne(cur)
                    if (r.online) {
                        updateHost(uuid) {
                            it.copy(
                                online = true,
                                rttMs = r.rttMs,
                                activeAddress = r.activeAddress,
                                connectionKind = r.connectionKind,
                                runningAppName = r.runningApp,
                                runningAppId = r.runningAppId,
                                waking = false,
                                wakeDeadline = 0L,
                                wakeError = null,
                            )
                        }
                        refresh(appCtx)
                        return@launch
                    }
                }
            } finally {
                wakeJobs.remove(uuid)
            }
        }
        return null
    }

    fun cancelWake(uuid: String) {
        wakeJobs.remove(uuid)?.cancel()
        updateHost(uuid) { it.copy(waking = false, wakeDeadline = 0L) }
    }

    fun resendWake(ctx: Context, uuid: String, remoteUrl: String = "", remoteToken: String = ""): String? {
        val h = findHost(uuid) ?: return "找不到这台主机"
        val mac = h.mac?.takeIf { validMac(it) } ?: return "未记录 MAC，无法远程唤醒"
        if (remoteUrl.isNotBlank()) {
            val err = remoteWakeRequest(remoteUrl, remoteToken, mac)
            if (err == null) return null
            if (sendWol(mac)) return null
            return err
        }
        return if (sendWol(mac)) null else "发送 Wake-on-LAN 失败"
    }

    private fun updateHost(uuid: String, block: (Host) -> Host) {
        _hosts.update { list -> list.map { if (it.uuid == uuid) block(it) else it } }
    }

    private fun sendWol(mac: String): Boolean {
        val parts = mac.trim().split(':', '-', '.')
        if (parts.size != 6) return false
        val bytes = ByteArray(6)
        for (i in 0 until 6) {
            val v = parts[i].toIntOrNull(16) ?: return false
            if (v !in 0..255) return false
            bytes[i] = v.toByte()
        }
        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) packet[i] = 0xFF.toByte()
        for (i in 0 until 16) {
            System.arraycopy(bytes, 0, packet, 6 + i * 6, 6)
        }
        return try {
            DatagramSocket().use { sock ->
                sock.broadcast = true
                val addr = InetAddress.getByName("255.255.255.255")
                for (port in intArrayOf(9, 7)) {
                    repeat(3) {
                        sock.send(DatagramPacket(packet, packet.size, addr, port))
                    }
                }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "sendWol failed: ${e.message}")
            false
        }
    }

    private fun validMac(mac: String?): Boolean {
        if (mac.isNullOrBlank()) return false
        val parts = mac.trim().split(':', '-', '.')
        if (parts.size != 6) return false
        if (parts.all { it.trim().toIntOrNull(16) == 0 }) return false
        return parts.all { p -> p.length <= 2 && p.toIntOrNull(16) != null }
    }

    // ---- readers -----------------------------------------------------------

    private data class HostRow(
        val uuid: String,
        val name: String,
        val addresses: String?,
        val mac: String?,
        val cert: ByteArray?,
    )

    private data class XmlApp(val id: Int, val title: String, val hdr: Boolean)

    private fun readHosts(db: File): List<HostRow>? = try {
        val out = ArrayList<HostRow>()
        val sql = SQLiteDatabase.openDatabase(db.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            sql.rawQuery("SELECT UUID, ComputerName, Addresses, MacAddress, ServerCert FROM Computers", null).use { c ->
                while (c.moveToNext()) {
                    val uuid = c.getString(0)?.trim().orEmpty()
                    if (uuid.isEmpty() || !UUID_RE.matches(uuid)) continue
                    val name = c.getString(1)?.trim().orEmpty()
                    val cert = try { if (c.columnCount > 4) c.getBlob(4) else null } catch (_: Throwable) { null }
                    out.add(HostRow(uuid, name, c.getString(2), c.getString(3), cert))
                }
            }
        } finally {
            sql.close()
        }
        out
    } catch (e: Exception) {
        Log.w(TAG, "parse db failed: ${e.message}")
        null
    }

    private fun parseAddresses(json: String?): List<Address> {
        if (json.isNullOrBlank()) return emptyList()
        val out = LinkedHashMap<String, Address>()
        fun add(o: JSONObject?) {
            if (o == null) return
            val host = o.optString("address").trim()
            if (host.isEmpty()) return
            val port = o.optInt("port", 47989).let { if (it in 1..65535) it else 47989 }
            out.putIfAbsent("$host:$port", Address(host, port))
        }
        try {
            val root = JSONObject(json)
            for (k in listOf("preferred", "local", "manual", "remote", "ipv6")) add(root.optJSONObject(k))
            val hist = root.optJSONArray("manualHistory")
            if (hist != null) {
                for (i in 0 until hist.length()) add(hist.optJSONObject(i))
            }
        } catch (e: Exception) {
            Log.w(TAG, "parse addresses failed: ${e.message}")
        }
        return out.values.toList()
    }

    private fun parseAppList(xml: String): List<XmlApp> {
        val out = ArrayList<XmlApp>()
        try {
            val p = Xml.newPullParser()
            p.setInput(StringReader(xml))
            var event = p.eventType
            var id = -1
            var title = ""
            var hdr = false
            var inApp = false
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (p.name) {
                        "App" -> {
                            inApp = true
                            id = -1
                            title = ""
                            hdr = false
                        }
                        "AppTitle" -> if (inApp) title = p.nextText().trim()
                        "ID" -> if (inApp) id = p.nextText().trim().toIntOrNull() ?: -1
                        "IsHdrSupported" -> if (inApp) {
                            val v = p.nextText().trim()
                            hdr = v == "1" || v.equals("true", true)
                        }
                    }
                    XmlPullParser.END_TAG -> if (p.name == "App") {
                        if (inApp && id >= 0) {
                            out.add(XmlApp(id, title.ifBlank { "App $id" }, hdr))
                        }
                        inApp = false
                    }
                }
                event = p.next()
            }
        } catch (e: Exception) {
            Log.w(TAG, "parse applist failed: ${e.message}")
        }
        return out
    }

    private fun sq(s: String): String = s.replace("'", "'\\''")

    private fun InputStream.readTextCapped(limit: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = read(buf)
            if (n < 0) break
            total += n
            if (total > limit) throw IllegalStateException("响应过大")
            out.write(buf, 0, n)
        }
        return out.toString("UTF-8")
    }

    private fun InputStream.readBytesCapped(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = read(buf)
            if (n < 0) break
            total += n
            if (total > limit) throw IllegalStateException("输出过大")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    // ---- root --------------------------------------------------------------

    private fun suText(cmd: String, timeoutMs: Long): String? =
        suBytes(cmd, timeoutMs)?.toString(Charsets.UTF_8)

    private fun suBytes(cmd: String, timeoutMs: Long): ByteArray? {
        if (!RootEnhance.enabled || !RootEnhance.active()) return null
        val bins = arrayOf("su", "/system/bin/su", "/product/bin/su")
        for (bin in bins) {
            for (args in listOf(arrayOf(bin, "-t", "0", "-c", cmd), arrayOf(bin, "-c", cmd))) {
                val p = try {
                    Runtime.getRuntime().exec(args)
                } catch (e: Exception) {
                    continue
                }
                try {
                    val outF = pool.submit(Callable {
                        p.inputStream.use { it.readBytesCapped(8 * 1024 * 1024) }
                    })
                    val errF = pool.submit(Callable {
                        p.errorStream.use { it.readBytesCapped(1 * 1024 * 1024) }
                    })
                    if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                        outF.cancel(true)
                        errF.cancel(true)
                        try { p.inputStream.close() } catch (_: Exception) {}
                        try { p.errorStream.close() } catch (_: Exception) {}
                        try { p.destroyForcibly() } catch (_: Exception) {}
                        return null
                    }
                    val code = p.exitValue()
                    val out = try { outF.get(2, TimeUnit.SECONDS) } catch (e: Exception) { ByteArray(0) }
                    val err = try { errF.get(2, TimeUnit.SECONDS) } catch (e: Exception) { ByteArray(0) }
                    val errText = String(err, Charsets.UTF_8)
                    val outText = if (out.size <= 4096) String(out, Charsets.UTF_8) else ""
                    val denied = errText.contains("Permission denied", true) ||
                        errText.contains("not allowed", true) ||
                        outText.contains("Permission denied", true)
                    if (code == 0 && !denied) return out
                    Log.w(TAG, "su[$bin ${args.getOrNull(1) ?: ""}] exit=$code err=${errText.take(120)}")
                } catch (e: Exception) {
                    Log.w(TAG, "su[$bin] failed: ${e.message}")
                } finally {
                    try { p.destroy() } catch (_: Exception) {}
                }
            }
        }
        return null
    }
}
