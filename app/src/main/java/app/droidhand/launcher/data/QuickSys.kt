package app.droidhand.launcher.data

import android.app.Activity
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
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
data class SavedNetwork(val ssid: String, val security: String)

data class WifiDetail(
    val enabled: Boolean = false,
    val connected: Boolean = false,
    val ssid: String? = null,
    val ip: String? = null,
    val rssi: Int? = null,
    val freqMhz: Int? = null,
    val linkSpeed: Int? = null,
    val security: String? = null,
    val saved: List<SavedNetwork> = emptyList(),
    val error: String? = null,
)

data class BleDeviceInfo(val name: String, val address: String, val kind: String)

data class BleDetail(
    val permissionOk: Boolean = true,
    val enabled: Boolean = false,
    val deviceName: String? = null,
    val bonded: List<BleDeviceInfo> = emptyList(),
    val connected: List<BleDeviceInfo> = emptyList(),
)


/** 解析 `cmd wifi list-networks` 表格：前 12 列是 Network Id，最后一段是 security，中间是 SSID。 */
internal fun parseWifiSavedNetworks(out: String): List<SavedNetwork> {
    val order = ArrayList<String>()
    val secs = HashMap<String, LinkedHashSet<String>>()
    for (raw in out.lineSequence()) {
        val line = raw.trimEnd()
        if (line.isBlank() || line.startsWith("Network Id")) continue
        val idStr = line.take(12).trim()
        idStr.toIntOrNull() ?: continue
        val rest = line.drop(12)
        val secRaw = rest.trimEnd().substringAfterLast(' ', "").trim()
        if (secRaw.isEmpty()) continue
        val ssid = rest.trimEnd().removeSuffix(secRaw).trim()
        if (ssid.isEmpty()) continue
        val set = secs.getOrPut(ssid) { linkedSetOf<String>().also { order.add(ssid) } }
        set.add(secRaw)
    }
    return order.map { ssid ->
        val labels = secs.getValue(ssid).map { wifiSecurityText(it) }.distinct()
        SavedNetwork(ssid, labels.joinToString(" / "))
    }
}

internal fun wifiSecurityText(raw: String): String {
    val key = raw.trimEnd('^').lowercase()
    return when {
        key == "open" -> "开放"
        key == "owe" -> "OWE"
        key.startsWith("wpa3-sae") -> "WPA3"
        key.startsWith("wpa2-psk") -> "WPA2"
        key.startsWith("wpa-psk") -> "WPA"
        key.contains("enterprise") && key.contains("wpa3") -> "WPA3-企业"
        key.contains("enterprise") -> "WPA2-企业"
        key == "wep" -> "WEP"
        key.isEmpty() -> "未知"
        else -> raw.trimEnd('^').uppercase()
    }
}

internal fun wifiSecurityLabel(type: Int?): String = when (type) {
    0 -> "开放"
    1 -> "WEP"
    2 -> "WPA2-PSK"
    3 -> "WPA2-企业"
    4 -> "WPA3"
    5 -> "OWE"
    6 -> "WAPI-PSK"
    7 -> "WAPI-CERT"
    8 -> "WPA2 / WPA3"
    else -> "--"
}

object QuickSys {

    data class State(
        val bright: Int = 70,
        val volume: Int = 50,
        val flight: Boolean = false,
        val bluetooth: Boolean = false,
        val wifi: Boolean = false,
        /** 性能模式：0 正常 / 1 性能 / 2 高性能（系统 settings performance_mode）。 */
        val perfMode: Int = 0,
        /** 风扇模式：0 关闭 / 1 安静 / 2 智能 / 3 运动 / 4 自定义（系统 settings fan_mode）。 */
        val fanMode: Int = 1,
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
            Math.round(raw * 100f / 255f).coerceIn(0, 100)
        }.getOrDefault(70)
        val volume = runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            Math.round(am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max)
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
        return State(bright, volume, flight, bluetooth, wifi, readPerfMode(ctx), readFanMode(ctx))
    }

    fun isWifiOn(ctx: Context): Boolean = runCatching {
        (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
    }.getOrDefault(false)

    // ── Wi-Fi / 蓝牙 二级页详情 ─────────────────────────────────────────────

    /**
     * Wi-Fi 详情：一次 root `su` 同时跑 `cmd wifi status` 和 `cmd wifi list-networks`。
     * 只读展示用；切网 / 输密码 / 附近扫描交给系统设置（RP6 Android 13 的 cmd wifi 不支持）。
     */
    fun readWifiDetail(ctx: Context): WifiDetail {
        val enabled = isWifiOn(ctx)
        if (!enabled) return WifiDetail(enabled = false)
        if (!hasRoot()) return WifiDetail(enabled = true, error = "需要 root 权限读取连接详情")
        val out = su("cmd wifi status; echo '===DHSEP==='; cmd wifi list-networks")
            ?: return WifiDetail(enabled = true, error = "读取 Wi-Fi 状态失败")
        val parts = out.split("===DHSEP===")
        val statusOut = parts.getOrNull(0).orEmpty()
        val listOut = parts.getOrNull(1).orEmpty()
        val ssid = Regex("Wifi is connected to\\s+\"([^\"]*)\"").find(statusOut)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
        val ip = Regex("IP:\\s*/([0-9.]+)").find(statusOut)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        val rssi = Regex("RSSI:\\s*(-?\\d+)").find(statusOut)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val freq = Regex("Frequency:\\s*(\\d+)\\s*MHz").find(statusOut)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val speed = Regex("Link speed:\\s*(\\d+)\\s*Mbps").find(statusOut)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val secType = Regex("Security type:\\s*(-?\\d+)").find(statusOut)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val connected = ssid != null
        return WifiDetail(
            enabled = true,
            connected = connected,
            ssid = ssid,
            ip = if (connected) ip else null,
            rssi = if (connected) rssi else null,
            freqMhz = if (connected) freq else null,
            linkSpeed = if (connected && speed != null && speed > 0) speed else null,
            security = if (connected) wifiSecurityLabel(secType) else null,
            saved = parseWifiSavedNetworks(listOut),
        )
    }

    /**
     * 蓝牙详情：已配对设备 + 当前通过 A2DP/HEADSET/GATT/HID 连接的设备名。
     * 需要 BLUETOOTH_CONNECT 运行时权限（MainActivity 启动时申请）；没授权时返回 permissionOk=false。
     */
    fun readBleDetail(ctx: Context): BleDetail {
        val granted = android.os.Build.VERSION.SDK_INT < 31 ||
            ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) return BleDetail(permissionOk = false, enabled = isBluetoothOn(ctx))
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bm?.adapter
        val enabled = runCatching { adapter?.isEnabled == true }.getOrElse { isBluetoothOn(ctx) }
        if (!enabled) return BleDetail(enabled = false)
        val deviceName = runCatching { adapter?.name?.takeIf { it.isNotBlank() } }.getOrNull()
        val bonded = runCatching {
            adapter?.bondedDevices.orEmpty().map { d ->
                BleDeviceInfo(
                    name = runCatching { d.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: (d.address ?: "蓝牙设备"),
                    address = runCatching { d.address }.getOrNull() ?: "",
                    kind = when (runCatching { d.bluetoothClass?.majorDeviceClass }.getOrNull()) {
                        0x0100 -> "电脑"
                        0x0200 -> "手机"
                        0x0400 -> "音频设备"
                        0x0500 -> "外设"
                        0x0700 -> "穿戴设备"
                        else -> "蓝牙设备"
                    },
                )
            }.distinctBy { it.address }
        }.getOrElse { emptyList() }
        val connected = runCatching {
            val profiles = listOf(
                BluetoothProfile.A2DP,
                BluetoothProfile.HEADSET,
                BluetoothProfile.GATT,
                11, // A2DP_SINK
                4, // HID / 输入设备（部分 ROM 公共常量未暴露）
            )
            val list = ArrayList<BleDeviceInfo>()
            for (p in profiles) {
                val devs = runCatching { bm?.getConnectedDevices(p) }.getOrNull().orEmpty()
                for (d in devs) {
                    val addr = runCatching { d.address }.getOrNull() ?: continue
                    list.add(
                        BleDeviceInfo(
                            name = runCatching { d.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: addr,
                            address = addr,
                            kind = "",
                        )
                    )
                }
            }
            list.distinctBy { it.address }
        }.getOrElse { emptyList() }
        return BleDetail(permissionOk = true, enabled = true, deviceName = deviceName, bonded = bonded, connected = connected)
    }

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

    /** RP6：performance_mode 0 正常 / 1 性能 / 2 高性能（实测写入后 persist.vendor.debug.mode 同步变化）。 */
    fun readPerfMode(ctx: Context): Int = runCatching {
        Settings.System.getInt(ctx.contentResolver, "performance_mode", 0)
    }.getOrDefault(0).coerceIn(0, 2)

    /** RP6：fan_mode 0 关闭 / 1 安静 / 2 智能 / 3 运动 / 4 自定义（GameAssistant 文案）。 */
    fun readFanMode(ctx: Context): Int = runCatching {
        Settings.System.getInt(ctx.contentResolver, "fan_mode", 1)
    }.getOrDefault(1).coerceIn(0, 4)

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
        val raw = Math.round(percent.coerceIn(0, 100) * 255f / 100f)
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

    /** 音量：同步直设媒体流（无挂起、不 spawn su），拖动/无级调节每帧调用；失败返回 false 走 [setVolume] 的 su 兜底。 */
    fun applyVolume(ctx: Context, percent: Int): Boolean = runCatching {
        val p = percent.coerceIn(0, 100)
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(p * max / 100f), 0)
        true
    }.getOrDefault(false)

    /** 音量滑条（只动媒体流）。 */
    suspend fun setVolume(ctx: Context, percent: Int): Boolean = withContext(Dispatchers.IO) {
        val p = percent.coerceIn(0, 100)
        runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(p * max / 100f), 0)
            true
        }.getOrElse {
            val max = 15
            su("media volume --stream 3 --set ${Math.round(p * max / 100f)}") != null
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

    /** 性能模式：root `settings put system performance_mode`，写完立刻读回核对。 */
    suspend fun setPerfMode(ctx: Context, mode: Int): Boolean = withContext(Dispatchers.IO) {
        val v = mode.coerceIn(0, 2)
        if (!hasRoot()) return@withContext false
        val out = su("settings put system performance_mode $v; settings get system performance_mode")?.trim()
        if (out == "$v") return@withContext true
        await(1200) { readPerfMode(ctx) == v }
    }

    /** 风扇模式：root `settings put system fan_mode`，写完立刻读回核对。 */
    suspend fun setFanMode(ctx: Context, mode: Int): Boolean = withContext(Dispatchers.IO) {
        val v = mode.coerceIn(0, 4)
        if (!hasRoot()) return@withContext false
        val out = su("settings put system fan_mode $v; settings get system fan_mode")?.trim()
        if (out == "$v") return@withContext true
        await(1200) { readFanMode(ctx) == v }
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
