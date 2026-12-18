package app.droidhand.launcher.data

import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Context
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 快速设置面板背后的真实系统动作。
 *
 * 读状态走框架 API（便宜、不需要 root）；改状态优先走 `su`（本机是 KernelSU，launcher 在
 * allowlist 里，沿用 [PowerCtl]/[SessionGuard] 那条 root 路径），拿不到 root 就退回公开 API，
 * 最后**以再次读到的真实状态为准**——面板不显示假值，改不动就返回 false 让调用方提示。
 *
 * 设备侧的取舍（真机验证时注意）：
 * - 亮度：先改本窗口亮度（立即见效、无需权限），再尝试持久化到 Settings.System；持久化失败也
 *   不影响本窗口观感（launcher 常驻前台）。
 * - 音量：AudioManager 直连，一般不需要 root。
 * - Wi-Fi / 蓝牙 / 飞行模式：targetSdk 35 下公开 API 已不可用，必须 root；改完等一会儿再读回验证。
 * - 本机没有光线传感器、没有 NFC 硬件：面板里不再提供「自动亮度」「使用NFC」（用户确认删掉）。
 *
 * 非 root 机器（公开发行版）的规则：亮度持久化走 [Settings.System.putInt] + [canWriteSettings]；
 * 改系统开关那三项（Wi-Fi/蓝牙/飞行）在没有 WRITE_SECURE_SETTINGS 的普通应用里根本做不到，
 * [hasRoot] 一次探明后直接返回 false，由调用方跳系统面板兜底，不再每次白 spawn 一条 `su`。
 */
object QuickSys {

    data class State(
        val bright: Int = 70,
        val volume: Int = 50,
        val flight: Boolean = false,
        val bluetooth: Boolean = false,
        val wifi: Boolean = false,
    )

    /** 是否已授予「修改系统设置」（`WRITE_SETTINGS`，用户在系统设置里手动开）。 */
    fun canWriteSettings(ctx: Context): Boolean =
        runCatching { Settings.System.canWrite(ctx) }.getOrDefault(false)

    /**
     * 本机能不能拿到 root。只在第一次调用时问一次，之后缓存：非 root 机器上后续所有写操作
     * 都直接失败返回，不会每条命令都去 spawn 一个不存在的 `su` 白等 8 秒。
     */
    fun hasRoot(): Boolean {
        rootState.get()?.let { return it }
        val ok = SessionGuard.suOut("id -u")?.trim() == "0"
        rootState.set(ok)
        return ok
    }

    /** 清掉缓存重新探测（Root 门禁的「重新检测」用：授权后不用重启 App）。 */
    fun recheckRoot(): Boolean {
        rootState.set(null)
        return hasRoot()
    }

    /**
     * 主动发起 Root 授权请求：给用户留足在 KernelSU/Magisk 弹框里点「允许」的时间（30s），
     * 成功/失败都会更新缓存。与 hasRoot 的 8s 普通探测分开。
     */
    fun requestRoot(): Boolean {
        rootState.set(null)
        val ok = SessionGuard.suOut("id -u", 30_000L)?.trim() == "0"
        rootState.set(ok)
        return ok
    }

    private val rootState = java.util.concurrent.atomic.AtomicReference<Boolean?>(null)

    /** 只看缓存：null=还没探过（不要在 UI 主线程序列里为它主动跑 `su`）。 */
    fun hasRootCached(): Boolean? = rootState.get()

    // ── 读状态 ────────────────────────────────────────────────────────────

    fun read(ctx: Context): State {
        val res = ctx.contentResolver
        val bright = runCatching {
            val raw = Settings.System.getInt(res, Settings.System.SCREEN_BRIGHTNESS)
            (raw * 100 / 255).coerceIn(0, 100)
        }.getOrDefault(70)
        val volume = runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
        }.getOrDefault(50)
        val flight = runCatching {
            Settings.Global.getInt(res, Settings.Global.AIRPLANE_MODE_ON) == 1
        }.getOrDefault(false)
        val wifi = runCatching {
            (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
        }.getOrDefault(false)
        // Android 13 起 isEnabled 要 BLUETOOTH_CONNECT；没授权时退回系统设置值。
        val bluetooth = runCatching {
            (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.isEnabled == true
        }.getOrElse { bluetoothFromSettings(ctx) }
        return State(bright, volume, flight, bluetooth, wifi)
    }

    fun isWifiOn(ctx: Context): Boolean = runCatching {
        (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
    }.getOrDefault(false)

    fun isBluetoothOn(ctx: Context): Boolean = runCatching {
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.isEnabled == true
    }.getOrElse { bluetoothFromSettings(ctx) }

    /**
     * 蓝牙开关的系统真实值：`isEnabled` 在没给 BLUETOOTH_CONNECT 时抛 SecurityException，
     * 非 root 机器读不到就退到 `Settings.Global.bluetooth_on`（普通应用可读）；只复用已缓存的 root 状态。
     */
    private fun bluetoothFromSettings(ctx: Context): Boolean {
        val bySetting = runCatching {
            Settings.Global.getInt(ctx.contentResolver, "bluetooth_on") == 1
        }.getOrNull()
        if (bySetting != null) return bySetting
        return if (hasRootCached() == true) su("settings get global bluetooth_on")?.trim() == "1" else false
    }

    fun isFlightOn(ctx: Context): Boolean = runCatching {
        Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON) == 1
    }.getOrDefault(false)

    // ── 改状态 ────────────────────────────────────────────────────────────

    /** 亮度：窗口级立即生效（必须在主线程调用，Window 只能在创建它的线程改）。 */
    fun applyWindowBrightness(activity: Activity, percent: Int) {
        val p = percent.coerceIn(0, 100)
        runCatching {
            activity.window.attributes = activity.window.attributes.apply {
                // 0 在 Android 里等于「跟系统」，给个最小值避免屏幕变黑。
                screenBrightness = (p / 100f).coerceIn(0.01f, 1f)
            }
        }
    }

    /**
     * 撤销窗口级亮度覆盖，把亮度交还系统。**自动亮度必须靠这个才看得见效果**：
     * 只要窗口设了 `screenBrightness`，它会一直压住系统亮度（含自动亮度传感器结果）。
     */
    fun clearWindowBrightness(activity: Activity) {
        runCatching {
            activity.window.attributes = activity.window.attributes.apply {
                screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }

    /** 亮度持久化到系统（IO 线程）；失败也不影响当前窗口观感，返回 false 只用于排队提示。 */
    suspend fun persistBrightness(activity: Activity, percent: Int): Boolean = withContext(Dispatchers.IO) {
        val raw = percent.coerceIn(0, 100) * 255 / 100
        val res = activity.contentResolver
        // 非 root 正路：WRITE_SETTINGS 已授予时 putInt 就是全局+持久。
        if (canWriteSettings(activity)) {
            val ok = runCatching {
                Settings.System.putInt(res, Settings.System.SCREEN_BRIGHTNESS, raw)
            }.getOrDefault(false)
            if (ok) return@withContext true
        }
        if (!hasRoot()) return@withContext false
        su("settings put system screen_brightness $raw") != null
    }

    /** 音量滑条（只动媒体流）。 */
    suspend fun setVolume(ctx: Context, percent: Int): Boolean = withContext(Dispatchers.IO) {
        val p = percent.coerceIn(0, 100)
        runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, p * max / 100, 0)
            true
        }.getOrElse {
            val max = 15
            su("media volume --stream 3 --set ${p * max / 100}") != null
        }
    }

    /** Wi-Fi：targetSdk 35 公开 API 已失效，走 `svc wifi`，再读回验证。 */
    suspend fun setWifi(ctx: Context, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (isWifiOn(ctx) == on) return@withContext true
        if (!hasRoot()) return@withContext false
        su("svc wifi ${if (on) "enable" else "disable"}")
        await(2500) { isWifiOn(ctx) == on }
    }

    /** 蓝牙：`cmd bluetooth_manager`（Android 13+）优先，老实现退回 `svc bluetooth`。 */
    suspend fun setBluetooth(ctx: Context, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (isBluetoothOn(ctx) == on) return@withContext true
        if (!hasRoot()) return@withContext false
        val word = if (on) "enable" else "disable"
        if (su("cmd bluetooth_manager $word") == null) su("svc bluetooth $word")
        await(2500) { isBluetoothOn(ctx) == on }
    }

    /** 飞行模式：`cmd connectivity airplane-mode`（Android 12+），失败退回 settings+broadcast。 */
    suspend fun setFlight(ctx: Context, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (isFlightOn(ctx) == on) return@withContext true
        if (!hasRoot()) return@withContext false
        val v = if (on) 1 else 0
        val b = if (on) "true" else "false"
        if (su("cmd connectivity airplane-mode ${if (on) "enable" else "disable"}") == null) {
            su("settings put global airplane_mode_on $v")
            su("am broadcast -a android.intent.action.AIRPLANE_MODE --ez state $b")
        }
        await(2500) { isFlightOn(ctx) == on }
    }

    // ── 系统里「已保存的 Wi-Fi」──
    //
    // 设置页的 Wi-Fi 诊断只需要统计已保存网络；`cmd wifi list-networks` 在部分 ROM 上
    // 不存在/格式不同，因此直接读系统的 WifiConfigStore.xml（需要 root）。
    // 只做内存缓存，不落盘、不打印密码。

    @Volatile
    private var savedCache: Map<String, String?>? = null

    @Volatile
    private var savedCacheAt = 0L

    private val CONFIG_STORE_PATHS = arrayOf(
        "/data/misc/apexdata/com.android.wifi/WifiConfigStore.xml",
        "/data/misc/wifi/WifiConfigStore.xml",
    )

    /** 已保存网络条数（内存缓存；还没读过时是 0）。 */
    fun savedCount(): Int = savedCache?.size ?: 0

    /**
     * Wi-Fi 诊断文本：排查「系统里存过的网络还弹密码框」用。
     * 只输出短摘要（读没读到、几条、命令有没有输出），**绝不输出密码、也不输出 XML 内容**。
     */
    suspend fun wifiDiag(ctx: Context): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val uid = su("id -u")?.trim()
        sb.appendLine("root：" + if (uid == "0") "uid=0 可用" else "不可用（${uid ?: "无响应"}）")
        CONFIG_STORE_PATHS.forEachIndexed { i, path ->
            val read = su("cat $path >/dev/null 2>&1 && echo READ_OK || echo READ_FAIL")?.trim()
            val size = su("stat -c %s $path 2>/dev/null")?.trim()?.ifBlank { null }
            sb.appendLine(
                "xml$i：" + when {
                    read == "READ_OK" -> "可读 ${size ?: "?"}B"
                    read == "READ_FAIL" -> "读不了（${size ?: "文件不存在"}B）"
                    else -> "探测无响应"
                }
            )
        }
        invalidateSaved()
        refreshSaved()
        val cache = savedCache
        sb.appendLine("已保存：" + "${cache?.size ?: 0} 个，其中有密码 ${cache?.values?.count { it != null } ?: 0} 个")
        val ln = su("cmd wifi list-networks 2>&1; true")?.trim()
        val lines = ln?.lines()?.filter { it.isNotBlank() } ?: emptyList()
        sb.appendLine("list-networks：" + if (lines.isEmpty()) "无输出" else "${lines.size} 行")
        lines.take(1).forEach { sb.appendLine("  首行：" + it.take(56)) }
        val st = su("cmd wifi status 2>&1; true")?.lines()?.firstOrNull { it.isNotBlank() }?.take(56)
        sb.appendLine("status：" + (st ?: "无输出"))
        sb.appendLine("dumpsys SSID 行：" + ((su("dumpsys wifi 2>/dev/null | grep -c SSID; true")?.trim()) ?: "null"))
        sb.toString().trim()
    }

    /** 连过之后让缓存失效，下一次读取重新读系统配置。 */
    fun invalidateSaved() {
        savedCache = null
        savedCacheAt = 0L
    }

    private fun refreshSaved() {
        val now = System.currentTimeMillis()
        if (savedCache != null && now - savedCacheAt < 20_000) return
        val merged = LinkedHashMap<String, String?>()
        CONFIG_STORE_PATHS.forEach { path ->
            val xml = su("cat $path") ?: return@forEach
            if (xml.isNotBlank()) merged.putAll(parseConfigStore(xml))
            if (merged.isNotEmpty()) return@forEach
        }
        // 兜底：XML 读不到时至少把 list-networks 里的名字当「已保存」（密码未知）。
        (su("cmd wifi list-networks") ?: "").lineSequence().forEach { line ->
            val n = ssidOf(line)?.takeIf { it.isNotBlank() } ?: return@forEach
            if (!merged.containsKey(n)) merged[n] = null
        }
        savedCache = merged
        savedCacheAt = now
    }

    private fun parseConfigStore(xml: String): Map<String, String?> {
        val out = LinkedHashMap<String, String?>()
        Regex("<Network>(.*?)</Network>", RegexOption.DOT_MATCHES_ALL).findAll(xml).forEach { m ->
            val body = m.groupValues[1]
            // Android 11+ 的存储格式是「属性式」：
            //   <string name="SSID">&quot;家里&quot;</string>
            //   <string name="PreSharedKey">&quot;密码&quot;</string>
            //   <null name="PreSharedKey" />（开放网络 / 企业网没有 PSK）
            // 老格式则是 <SSID>…</SSID> / <PreSharedKey>…</PreSharedKey>。两种都认，
            // 之前只认老格式，结果 SSID 靠兜底能出来、密码一个都出不来（用户真机实测）。
            fun pick(tag: String): String? =
                Regex("<string name=\"$tag\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
                    .find(body)?.groupValues?.get(1)
                    ?: Regex("<$tag>(.*?)</$tag>", RegexOption.DOT_MATCHES_ALL)
                        .find(body)?.groupValues?.get(1)

            val rawSsid = pick("SSID") ?: return@forEach
            val ssid = decodeStoreValue(rawSsid)
            if (ssid.isBlank()) return@forEach
            val rawPsk = pick("PreSharedKey") ?: pick("SAEPassword")
            out[ssid] = rawPsk?.let { decodeStoreValue(it) }?.takeIf { it.isNotBlank() }
        }
        return out
    }

    /** `&quot;名称&quot;` → 名称；不带引号的十六进制（非 ASCII SSID）→ 解码成字符串。 */
    private fun decodeStoreValue(raw: String): String {
        var v = raw.trim()
        val quoted = v.startsWith("&quot;") || v.startsWith("\"")
        v = v.replace("&quot;", "\"").replace("&apos;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").trim()
        if (quoted) return v.trim('"')
        if (v.length >= 4 && v.length % 2 == 0 && v.matches(Regex("[0-9a-fA-F]+"))) {
            val bytes = runCatching {
                ByteArray(v.length / 2) { v.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            }.getOrNull()
            if (bytes != null) return String(bytes, Charsets.UTF_8)
        }
        return v
    }

    /** 从 `cmd wifi` 的一行里抠 SSID（带引号/不带引号两种格式都认）。 */
    private fun ssidOf(line: String): String? {
        val m = Regex("SSID: \"([^\"]*)\"").find(line)
            ?: Regex("SSID: ([^,}]+)").find(line)
            ?: return null
        return m.groupValues[1].trim()
    }

    // ── 内部 ──────────────────────────────────────────────────────────────

    /** 轮询等待系统状态跟上（svc/cmd 都是异步生效的，立刻读会读到旧值）。 */
    private suspend fun await(timeoutMs: Long, check: () -> Boolean): Boolean {
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < timeoutMs) {
            if (check()) return true
            delay(150)
        }
        return check()
    }

    /** 一条 root 命令；成功返回 stdout（可能为空），失败/无 root 返回 null。 */
    private fun su(cmd: String): String? = SessionGuard.suOut(cmd)
}
