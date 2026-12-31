package app.droidhand.launcher.ui

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.provider.Settings as SysSettings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.droidhand.launcher.MainActivity
import app.droidhand.launcher.PerfHudService
import app.droidhand.launcher.QuickPanelActivity
import app.droidhand.launcher.isPanelKey
import app.droidhand.launcher.ScreenshotAccessibilityService
import app.droidhand.launcher.data.HudConfig
import app.droidhand.launcher.data.ShortcutActions
import app.droidhand.launcher.data.MoonlightList
import app.droidhand.launcher.data.PowerCtl
import app.droidhand.launcher.data.QuickRowConfig
import app.droidhand.launcher.data.ScreenShot
import app.droidhand.launcher.data.SteamGuide
import app.droidhand.launcher.data.StreamState
import app.droidhand.launcher.data.QuickSys
import app.droidhand.launcher.data.RootCapability
import app.droidhand.launcher.data.RootEnhance
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.WifiDetail
import app.droidhand.launcher.data.BleDetail
import app.droidhand.launcher.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

private fun clockText(): String {
    val c = Calendar.getInstance()
    return String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
}

/**
 * 面板销毁后仍需跑完的持久化任务作用域（亮度 180ms 防抖不能绑在 rememberCoroutineScope 上，
 * 否则关闭面板会取消任务、丢失亮度）。SupervisorJob + Main.immediate，不随组合取消。
 */
private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

/**
 * 全局快速设置面板内容：复用启动器内的 [QuickSettings]（同样的 8 行 / 二级页 / 按键规则），
 * 状态和动作在面板 Activity 自己的组合里维护（不依赖启动器主页是否还活着）。
 */
@Composable
fun GlobalQuickPanel(activity: QuickPanelActivity, openHud: Boolean = false) {
    val ctx = LocalContext.current
    val settings by Store.state.collectAsState()
    val rootStatus by RootEnhance.status.collectAsState()
    LaunchedEffect(Unit) {
        if (RootEnhance.enabled && RootEnhance.cached() == null) {
            withContext(Dispatchers.IO) { RootEnhance.available() }
        }
    }
    val fg by StreamState.foreground.collectAsState()
    val streaming = StreamState.isMoonlightGame(fg.first, fg.second)
    val rowOrder = QuickRowConfig.normalizeOrder(settings.quickRowOrder)
    val rowHidden = QuickRowConfig.normalizeHidden(settings.quickRowHidden)
    val quickRows = QuickItems.rowsFor(streaming, rowOrder, rowHidden)
    val quickCount = quickRows.size
    val scope = rememberCoroutineScope()
    // 与启动器内面板共用同一套按键音效。
    val sfx = remember { Sfx(ctx) }
    DisposableEffect(sfx) { onDispose { sfx.release() } }
    LaunchedEffect(settings.sfxOn, settings.sfxMove, settings.sfxConfirm, settings.sfxBack) {
        sfx.reload(settings)
    }

    var index by remember {
        mutableStateOf(if (openHud) QuickItems.HUD else (quickRows.firstOrNull()?.id ?: QuickItems.BRIGHT))
    }
    // streaming 切换会改变一级行列表，把焦点收敛到当前可见行。
    // 首次组合不重置，保留从设置页「性能监控 HUD」入口指定的初始行。
    var prevStreaming by remember { mutableStateOf(streaming) }
    LaunchedEffect(streaming) {
        if (streaming != prevStreaming) {
            prevStreaming = streaming
            index = quickRows.firstOrNull()?.id ?: QuickItems.BRIGHT
        }
    }
    val safeIndex = if (quickRows.any { it.id == index }) index else (quickRows.firstOrNull()?.id ?: QuickItems.BRIGHT)
    var bright by remember { mutableStateOf(70) }
    var volume by remember { mutableStateOf(50) }
    var flight by remember { mutableStateOf(false) }
    var bluetooth by remember { mutableStateOf(false) }
    var wifi by remember { mutableStateOf(true) }
    var perfMode by remember { mutableStateOf(0) }
    var fanMode by remember { mutableStateOf(1) }
    var clock by remember { mutableStateOf(clockText()) }
    var battery by remember { mutableStateOf(50) }
    var charging by remember { mutableStateOf(false) }
    var hudSub by remember { mutableStateOf(openHud) }
    var hudIndex by remember { mutableStateOf(0) }
    var perfSub by remember { mutableStateOf(false) }
    var perfIndex by remember { mutableStateOf(0) }
    var wifiSub by remember { mutableStateOf(false) }
    var wifiIndex by remember { mutableStateOf(0) }
    var bleSub by remember { mutableStateOf(false) }
    var bleIndex by remember { mutableStateOf(0) }
    var wifiDetail by remember { mutableStateOf(WifiDetail()) }
    var bleDetail by remember { mutableStateOf(BleDetail()) }
    // 亮度/音量左右键无级调节的按住方向（0 / -1 / 1）。
    var slideDir by remember { mutableStateOf(0) }
    // 十字键上下长按连续滚动的方向（0 / -1 / 1）。
    var navDir by remember { mutableStateOf(0) }
    var confirmAirplane by remember { mutableStateOf(false) }
    // 乐观显示中的开关行 + 亮度持久化防抖任务。
    val pending = remember { mutableSetOf<Int>() }
    var brightSaveJob by remember { mutableStateOf<Job?>(null) }

    fun toast(msg: String) = CapsuleNotify.show(ctx, msg)

    fun applyBattery(i: Intent?) {
        if (i == null) return
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scaleB = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level >= 0 && scaleB > 0) battery = level * 100 / scaleB
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        // 同 App.kt：RP6 上广播 status 不可靠，插着电（plugged != 0）即视为充电中（显示闪电）。
        charging = plugged != 0 || st == BatteryManager.BATTERY_STATUS_CHARGING ||
            st == BatteryManager.BATTERY_STATUS_FULL
    }

    LaunchedEffect(Unit) {
        while (true) {
            clock = clockText()
            delay(2000)
        }
    }
    suspend fun syncToggles() {
        val (w, b, f) = withContext(Dispatchers.IO) {
            Triple(QuickSys.isWifiOn(ctx), QuickSys.isBluetoothOn(ctx), QuickSys.isFlightOn(ctx))
        }
        if (QuickItems.WIFI !in pending) wifi = w
        if (QuickItems.BLUETOOTH !in pending) bluetooth = b
        flight = f
    }
    // Wi-Fi / 蓝牙 / 飞行模式状态：广播即时刷新 + 1 秒轮询兜底（RP6 上部分 ROM 不投递 WIFI_STATE_CHANGED）。
    LaunchedEffect(Unit) {
        while (true) {
            syncToggles()
            delay(1000)
        }
    }
    DisposableEffect(Unit) {
        val recv = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_BATTERY_CHANGED -> applyBattery(intent)
                    WifiManager.WIFI_STATE_CHANGED_ACTION,
                    BluetoothAdapter.ACTION_STATE_CHANGED,
                    Intent.ACTION_AIRPLANE_MODE_CHANGED -> scope.launch { syncToggles() }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
        }
        try {
            ContextCompat.registerReceiver(
                ctx, recv, filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Throwable) {
        }
        try { applyBattery(ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))) } catch (_: Throwable) {}
        onDispose { runCatching { ctx.unregisterReceiver(recv) } }
    }

    fun sync() {
        scope.launch {
            val s = withContext(Dispatchers.IO) { QuickSys.read(ctx) }
            bright = s.bright
            volume = s.volume
            flight = s.flight
            if (QuickItems.BLUETOOTH !in pending) bluetooth = s.bluetooth
            if (QuickItems.WIFI !in pending) wifi = s.wifi
            perfMode = s.perfMode
            fanMode = s.fanMode
        }
    }
    LaunchedEffect(Unit) { sync() }

    suspend fun refreshWifiDetail() {
        wifiDetail = withContext(Dispatchers.IO) { QuickSys.readWifiDetail(ctx) }
    }

    suspend fun refreshBleDetail() {
        bleDetail = withContext(Dispatchers.IO) { QuickSys.readBleDetail(ctx) }
    }

    // 面板打开期间刷新 Wi-Fi 连接详情 / 蓝牙设备：主页面 3 秒、Wi-Fi 二级页 2 秒（减少 su 调用）。
    LaunchedEffect(wifiSub) {
        while (true) {
            refreshBleDetail()
            refreshWifiDetail()
            delay(if (wifiSub) 2000 else 3000)
        }
    }

    fun setHudAlpha(v: Int) {
        val nv = HudConfig.clampAlpha(v)
        if (nv == settings.perfHudAlpha) return
        Store.update { it.copy(perfHudAlpha = nv) }
    }

    fun toggleHudItem(id: Int) {
        val cur = HudConfig.effectiveMask(settings.perfHudItems)
        val bit = 1 shl id
        val next = if (cur and bit != 0) cur and bit.inv() else cur or bit
        if (next == 0) {
            toast("至少保留 1 项")
            return
        }
        Store.update { it.copy(perfHudItems = next and HudConfig.ITEMS_ALL) }
    }

    fun setHudLayout(v: Int) {
        val nv = ((v % 3) + 3) % 3
        Store.update { it.copy(perfHudLayout = nv) }
    }

    fun setPerfMode(v: Int) {
        val nv = v.coerceIn(0, 2)
        perfMode = nv
        scope.launch {
            val ok = QuickSys.setPerfMode(ctx, nv)
            sync()
            if (!ok) toast("性能模式：没能切换（${RootCapability.requirement()}）")
        }
    }

    fun setFanMode(v: Int) {
        val nv = v.coerceIn(0, 4)
        fanMode = nv
        scope.launch {
            val ok = QuickSys.setFanMode(ctx, nv)
            sync()
            if (!ok) toast("风扇模式：没能切换（${RootCapability.requirement()}）")
        }
    }

    /** 性能 HUD 开关：需要 Root 增强；未开启/未授权时给引导，不假装打开。 */
    fun setPerfHud(want: Boolean) {
        if (!want) {
            Store.update { it.copy(perfHud = false) }
            PerfHudService.stop(ctx)
            return
        }
        if (!RootEnhance.enabled) {
            toast("性能 HUD：${RootCapability.requirement()}")
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { RootEnhance.active() }
            if (!ok) {
                toast("性能 HUD：${RootCapability.requirement()}")
                return@launch
            }
            Store.update { it.copy(perfHud = true) }
            PerfHudService.start(ctx)
        }
    }

    fun startSystemQuick(item: Int): Boolean {
        val direct: Intent? = when (item) {
            QuickItems.WIFI -> Intent(SysSettings.Panel.ACTION_INTERNET_CONNECTIVITY)
            QuickItems.BLUETOOTH -> Intent(SysSettings.ACTION_BLUETOOTH_SETTINGS)
            else -> null
        }
        // WIFI 面板不存在时退回系统 Wi-Fi 设置页（与 App.kt openSystemQuick 同口径）。
        val fallback: Intent? = when (item) {
            QuickItems.WIFI -> Intent(SysSettings.ACTION_WIFI_SETTINGS)
            else -> null
        }
        val target = listOfNotNull(direct, fallback).firstOrNull {
            runCatching { it.resolveActivity(ctx.packageManager) != null }.getOrDefault(false)
        } ?: return false
        return runCatching {
            ctx.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            activity.closePanel()
            true
        }.getOrDefault(false)
    }

    /** 蓝牙权限被拒时：关面板并跳系统应用详情页。 */
    fun startAppPermissionSettings(): Boolean = runCatching {
        activity.closePanel()
        val i = Intent(
            SysSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.fromParts("package", ctx.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        true
    }.getOrDefault(false)

    fun performToggle(item: Int, want: Boolean) {
        if (item != QuickItems.BLUETOOTH && item != QuickItems.WIFI && item != QuickItems.AIRPLANE) return
        if (!pending.add(item)) return   // 上一次切换还没落定，忽略连按
        // 乐观显示：开关立刻翻过去；真实值回来后由 sync() 校正。
        when (item) {
            QuickItems.BLUETOOTH -> bluetooth = want
            QuickItems.WIFI -> wifi = want
            QuickItems.AIRPLANE -> flight = want
        }
        scope.launch {
            val ok = when (item) {
                QuickItems.BLUETOOTH -> QuickSys.setBluetooth(ctx, want)
                QuickItems.WIFI -> QuickSys.setWifi(ctx, want)
                QuickItems.AIRPLANE -> QuickSys.setFlight(ctx, want)
                else -> true
            }
            pending.remove(item)
            sync()
            if (item == QuickItems.WIFI) refreshWifiDetail()
            if (item == QuickItems.BLUETOOTH) refreshBleDetail()
            if (ok) return@launch
            if (item == QuickItems.AIRPLANE) {
                toast("飞行模式：没能切换（${RootCapability.requirement()}）")
                return@launch
            }
            val opened = startSystemQuick(item)
            val hint = when {
                !opened -> "打不开系统设置"
                QuickSys.hasRootCached() == false ->
                    "系统限制：应用不能直接切换，已打开系统设置，请在这里切换"
                else -> "没能直接切换，已打开系统设置，请在那里操作"
            }
            toast("${QuickItems.labels[item]}：$hint")
        }
    }

    fun toggleQuick(item: Int, want: Boolean) {
        if (item != QuickItems.BLUETOOTH && item != QuickItems.WIFI && item != QuickItems.AIRPLANE) return
        if (item == QuickItems.AIRPLANE && want && streaming) {
            // 串流中开启飞行模式会断开 Wi-Fi/PC 串流，先弹确认。
            confirmAirplane = true
            return
        }
        performToggle(item, want)
    }

    fun cycleQuickValue(item: Int, dir: Int) {
        when (item) {
            QuickItems.PERF_MODE -> setPerfMode(((perfMode + dir) % 3 + 3) % 3)
            QuickItems.FAN_MODE -> setFanMode(((fanMode + dir) % 5 + 5) % 5)
            QuickItems.FRAME_GEN_MODE -> ShortcutActions.cycleFrameGenMode(ctx, dir)
            QuickItems.FRAME_GEN_ENGINE -> ShortcutActions.cycleFrameGenEngine(ctx, dir)
        }
    }

    fun slideQuick(item: Int, value: Int) {
        when (item) {
            QuickItems.BRIGHT -> {
                bright = value.coerceIn(0, 100)
                val v = bright
                QuickSys.applyWindowBrightness(activity, v)
                brightSaveJob?.cancel()
                brightSaveJob = persistScope.launch {
                    delay(180)
                    val ok = QuickSys.persistBrightness(activity, v)
                    if (ok) QuickSys.clearWindowBrightness(activity)
                    else toast("亮度：没有系统写入权限（需要开启增强功能或「修改系统设置」）")
                }
            }
            QuickItems.VOLUME -> {
                volume = value.coerceIn(0, 100)
                val v = volume
                if (QuickSys.applyVolume(ctx, v)) return
                scope.launch { QuickSys.setVolume(ctx, v) }
            }
        }
    }

    fun nudgeQuickSlider(item: Int, dir: Int) {
        val cur = if (item == QuickItems.BRIGHT) bright else volume
        val nv = (cur + dir * 2).coerceIn(0, 100)
        if (nv != cur) slideQuick(item, nv)
    }

    /** 快速设置面板上下移动一步（长按 ticker 与首次按下共用）。 */
    fun stepQuickNav(d: Int) {
        fun wrap(i: Int, n: Int): Int = ((i % n) + n) % n
        when {
            wifiSub -> wifiIndex = wrap(wifiIndex + d, QuickWifi.ROW_COUNT)
            bleSub -> bleIndex = wrap(bleIndex + d, QuickBle.ROW_COUNT)
            perfSub -> perfIndex = wrap(perfIndex + d, QuickPerf.ROW_COUNT)
            hudSub -> hudIndex = wrap(hudIndex + d, QuickHud.ROW_COUNT)
            else -> {
                slideDir = 0
                if (quickRows.isNotEmpty()) {
                    val pos = quickRows.indexOfFirst { it.id == index }.let { if (it < 0) 0 else it }
                    index = quickRows[wrap(pos + d, quickRows.size)].id
                }
            }
        }
    }

    // 十字键上下长按：按下立即走一步 + 启动 job ticker（不依赖 LaunchedEffect 状态同步）；
    // 约 0.42 秒后每 70ms 连续滚动，松手/关闭面板立即取消。
    var navJob by remember { mutableStateOf<Job?>(null) }
    var slideJob by remember { mutableStateOf<Job?>(null) }
    fun cancelNav() {
        navJob?.cancel(); navJob = null; navDir = 0
    }
    fun startNav(d: Int) {
        navJob?.cancel()
        navDir = d
        navJob = scope.launch {
            delay(420L)
            while (true) {
                delay(70L)
                sfx.play(Slot.MOVE)
                stepQuickNav(d)
            }
        }
    }
    fun cancelSlide() {
        slideJob?.cancel(); slideJob = null; slideDir = 0
    }
    fun startSlide(dir: Int) {
        slideJob?.cancel()
        slideDir = dir
        val item = safeIndex
        slideJob = scope.launch {
            var acc = 0f
            var heldMs = 0
            val tickMs = 32L
            while (true) {
                delay(tickMs)
                heldMs += tickMs.toInt()
                val rate = if (heldMs < 550) 50f else 115f
                acc += dir * rate * (tickMs / 1000f)
                val step = acc.toInt()
                if (step != 0) {
                    acc -= step
                    val cur = if (item == QuickItems.BRIGHT) bright else volume
                    val nv = (cur + step).coerceIn(0, 100)
                    if (nv != cur) slideQuick(item, nv)
                }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { navJob?.cancel(); slideJob?.cancel() }
    }

    fun openLauncherSettings() {
        activity.closePanel()
        runCatching {
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    .putExtra("open_settings", true)
            )
        }
    }

    /** 串流中「退出串流」：取消 Sunshine 会话、结束 Moonlight、回到 DroidHand 主页。 */
    fun exitStream() {
        sfx.play(Slot.CONFIRM)
        activity.closePanel()
        MoonlightList.exitStreamAndReturn(ctx) { qr ->
            val msg = if (qr.ok) {
                if (qr.skipped) (qr.message ?: "已返回 DroidHand 主页") else "已退出串流"
            } else qr.message ?: "退出串流失败"
            CapsuleNotify.show(ctx, msg)
        }
    }

    /** 「休眠」：立即休眠屏幕（与电源菜单同口径：先关面板，失败 toast 原因）。 */
    fun sleepNow() {
        activity.closePanel()
        // 用不随面板销毁取消的 persistScope，避免关面板后 su 命令被取消。
        persistScope.launch {
            val r = PowerCtl.sleep(ctx)
            if (r.isFailure) CapsuleNotify.show(ctx, r.exceptionOrNull()?.message ?: "休眠失败")
        }
    }

    fun activateQuick(i: Int) {
        if (quickRows.none { it.id == i }) return
        sfx.play(Slot.CONFIRM)
        cancelSlide()
        cancelNav()
        index = i
        when (i) {
            QuickItems.BRIGHT, QuickItems.VOLUME -> Unit
            QuickItems.BLUETOOTH -> {
                perfSub = false
                hudSub = false
                wifiSub = false
                bleSub = true
                bleIndex = 0
            }
            QuickItems.WIFI -> {
                perfSub = false
                hudSub = false
                bleSub = false
                wifiSub = true
                wifiIndex = 0
            }
            QuickItems.PERF -> {
                wifiSub = false
                bleSub = false
                perfSub = true
                perfIndex = 0
            }
            QuickItems.HUD -> {
                wifiSub = false
                bleSub = false
                hudSub = true
                hudIndex = 0
            }
            QuickItems.SLEEP -> sleepNow()
            QuickItems.ALL -> openLauncherSettings()
            QuickItems.STREAM_EXIT -> exitStream()
            QuickItems.AIRPLANE -> toggleQuick(QuickItems.AIRPLANE, !flight)
            QuickItems.PERF_MODE -> cycleQuickValue(QuickItems.PERF_MODE, 1)
            QuickItems.FAN_MODE -> cycleQuickValue(QuickItems.FAN_MODE, 1)
            QuickItems.HUD_TOGGLE -> setPerfHud(!settings.perfHud)
            QuickItems.SCREENSHOT -> {
                activity.closePanel()
                persistScope.launch {
                    delay(180)
                    ScreenShot.capture(ctx, "quick-panel")
                }
            }
            QuickItems.STEAM_MENU -> {
                if (!StreamState.isStreaming) {
                    toast("仅在 Moonlight 串流中可用")
                } else {
                    activity.closePanel()
                    SteamGuide.sendSteamMenuKey()
                }
            }
            QuickItems.BACK -> {
                activity.closePanel()
                persistScope.launch {
                    delay(150)
                    if (!ScreenshotAccessibilityService.performBack()) {
                        CapsuleNotify.show(ctx, "返回失败：请开启无障碍服务")
                    }
                }
            }
            QuickItems.FRAME_GEN_MODE -> ShortcutActions.cycleFrameGenMode(ctx, 1)
            QuickItems.FRAME_GEN_ENGINE -> ShortcutActions.cycleFrameGenEngine(ctx, 1)
        }
    }

    // 按键规则与启动器内快速设置一致：上下选行、左右调滑条/档位、A 确认、B 返回/关闭。
    val keyHolder = remember { object { var h: ((KeyEvent) -> Boolean)? = null } }
    keyHolder.h = handler@{ ev ->
        val code = ev.keyCode
        val owned = isPanelKey(code)
        val left = code == KeyEvent.KEYCODE_DPAD_LEFT
        val right = code == KeyEvent.KEYCODE_DPAD_RIGHT
        val up = code == KeyEvent.KEYCODE_DPAD_UP
        val down = code == KeyEvent.KEYCODE_DPAD_DOWN
        if (confirmAirplane) {
            if (ev.action == KeyEvent.ACTION_DOWN) {
                when {
                    code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER ||
                        code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        confirmAirplane = false
                        sfx.play(Slot.CONFIRM)
                        performToggle(QuickItems.AIRPLANE, true)
                    }
                    code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE ||
                        code == KeyEvent.KEYCODE_BACK -> {
                        confirmAirplane = false
                        sfx.play(Slot.BACK)
                    }
                    else -> Unit
                }
            }
            return@handler true
        }
        // 一级页亮度/音量行：按住左右键无级调节（按下先走 2%，按住由 ticker 连续加速）。
        if (!hudSub && !perfSub && !wifiSub && !bleSub && (safeIndex == QuickItems.BRIGHT || safeIndex == QuickItems.VOLUME) && (left || right)) {
            val dir = if (right) 1 else -1
            when (ev.action) {
                KeyEvent.ACTION_UP -> {
                    if (slideDir == dir) cancelSlide()
                    return@handler true
                }
                KeyEvent.ACTION_DOWN -> {
                    if (slideDir != dir) {
                        sfx.play(Slot.MOVE)
                        nudgeQuickSlider(safeIndex, dir)
                        startSlide(dir)
                    }
                    return@handler true
                }
                else -> return@handler false
            }
        }
        val curRow = QuickItems.rowOf(safeIndex)
        if (!hudSub && !perfSub && !wifiSub && !bleSub && curRow?.kind == QuickRowKind.CYCLE && (left || right)) {
            if (ev.action == KeyEvent.ACTION_DOWN) {
                sfx.play(Slot.MOVE)
                cycleQuickValue(safeIndex, if (right) 1 else -1)
            }
            return@handler true
        }
        if (ev.action == KeyEvent.ACTION_UP) {
            if (up || down) cancelNav()
            // 面板打开时按键可能已经按着（长按 BACK 呼出）：配对 DOWN 没经过面板也不能放给系统，
            // 否则 BACK 的 UP 可能触发一次多余返回；自己的按键全部吞掉。
            return@handler owned
        }
        if (ev.action != KeyEvent.ACTION_DOWN) return@handler false
        if (!owned) return@handler false
        if (!up && !down) cancelNav()
        // 按住产生的重复 DOWN 只吞掉：长按连续滚动由应用内 ticker 驱动，不依赖系统重复事件。
        if (ev.repeatCount > 0) return@handler true
        val ok = code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER ||
            code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER ||
            code == KeyEvent.KEYCODE_SPACE
        val back = code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE ||
            code == KeyEvent.KEYCODE_BUTTON_X || code == KeyEvent.KEYCODE_BACK
        val step = if (right) 5 else -5
        if (wifiSub) {
            when {
                up || down -> {
                    sfx.play(Slot.MOVE)
                    val d = if (down) 1 else -1
                    stepQuickNav(d)
                    startNav(d)
                }
                ok -> {
                    sfx.play(Slot.CONFIRM)
                    when (wifiIndex) {
                        QuickWifi.SWITCH_ROW -> toggleQuick(QuickItems.WIFI, !wifi)
                        QuickWifi.OPEN_ROW -> if (!startSystemQuick(QuickItems.WIFI)) toast("打不开系统设置")
                        else -> Unit
                    }
                }
                back -> {
                    sfx.play(Slot.BACK)
                    wifiSub = false
                }
                else -> Unit
            }
            return@handler true
        }
        if (bleSub) {
            when {
                up || down -> {
                    sfx.play(Slot.MOVE)
                    val d = if (down) 1 else -1
                    stepQuickNav(d)
                    startNav(d)
                }
                ok -> {
                    sfx.play(Slot.CONFIRM)
                    when (bleIndex) {
                        QuickBle.SWITCH_ROW -> toggleQuick(QuickItems.BLUETOOTH, !bluetooth)
                        QuickBle.OPEN_ROW -> if (bleDetail.permissionOk) startSystemQuick(QuickItems.BLUETOOTH) else startAppPermissionSettings()
                        else -> Unit
                    }
                }
                back -> {
                    sfx.play(Slot.BACK)
                    bleSub = false
                }
                else -> Unit
            }
            return@handler true
        }
        if (perfSub) {
            val pNow = perfMode.coerceIn(0, 2)
            val fNow = fanMode.coerceIn(0, 4)
            when {
                up || down -> {
                    sfx.play(Slot.MOVE)
                    val d = if (down) 1 else -1
                    stepQuickNav(d)
                    startNav(d)
                }
                left || right -> {
                    sfx.play(Slot.MOVE)
                    val dir = if (right) 1 else -1
                    when (perfIndex) {
                        QuickPerf.PERF_ROW -> setPerfMode((pNow + dir + 3) % 3)
                        QuickPerf.FAN_ROW -> setFanMode((fNow + dir + 5) % 5)
                    }
                }
                ok -> {
                    sfx.play(Slot.CONFIRM)
                    when (perfIndex) {
                        QuickPerf.PERF_ROW -> setPerfMode((pNow + 1) % 3)
                        QuickPerf.FAN_ROW -> setFanMode((fNow + 1) % 5)
                    }
                }
                back -> {
                    sfx.play(Slot.BACK)
                    perfSub = false
                }
            }
            return@handler true
        }
        if (hudSub) {
            val layoutNow = HudConfig.clampLayout(settings.perfHudLayout)
            when {
                up || down -> {
                    sfx.play(Slot.MOVE)
                    val d = if (down) 1 else -1
                    stepQuickNav(d)
                    startNav(d)
                }
                left || right -> {
                    sfx.play(Slot.MOVE)
                    when (hudIndex) {
                        QuickHud.ALPHA_ROW -> setHudAlpha(settings.perfHudAlpha + step)
                        QuickHud.LAYOUT_ROW -> setHudLayout(layoutNow + (if (right) 1 else -1))
                        else -> Unit
                    }
                }
                ok -> {
                    sfx.play(Slot.CONFIRM)
                    when {
                        hudIndex == QuickHud.PERF_ROW -> setPerfHud(!settings.perfHud)
                        hudIndex == QuickHud.ALPHA_ROW -> Unit
                        hudIndex == QuickHud.LAYOUT_ROW -> setHudLayout(layoutNow + 1)
                        hudIndex in QuickHud.ITEM_BASE until QuickHud.LAYOUT_ROW -> {
                            val pos = hudIndex - QuickHud.ITEM_BASE
                            val id = HudConfig.displayOrder.getOrElse(pos) { pos }
                            toggleHudItem(id)
                        }
                    }
                }
                back -> {
                    sfx.play(Slot.BACK)
                    hudSub = false
                }
            }
            return@handler true
        }
        when {
            up || down -> {
                sfx.play(Slot.MOVE)
                val d = if (down) 1 else -1
                stepQuickNav(d)
                startNav(d)
            }
            left || right -> Unit   // 亮度/音量行在上面已按「按住无级调节」处理
            ok -> activateQuick(safeIndex)
            back -> {
                sfx.play(Slot.BACK)
                cancelSlide()
                cancelNav()
                activity.closePanel()
            }
        }
        true
    }
    DisposableEffect(Unit) {
        val installed: (KeyEvent) -> Boolean = { ev -> keyHolder.h?.invoke(ev) ?: false }
        QuickPanelActivity.keyHandler = installed
        onDispose {
            QuickPanelActivity.clearKeyHandler(installed)
        }
    }

    // 系统返回 / 手势返回：二级页先逐级退回一级页，一级页才关闭面板（与 keyHandler 的 B 行为一致）。
    BackHandler {
        when {
            hudSub -> hudSub = false
            perfSub -> perfSub = false
            wifiSub -> wifiSub = false
            bleSub -> bleSub = false
            else -> {
                slideDir = 0
                activity.closePanel()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
    QuickSettings(
        index = safeIndex,
        st = QuickState(
            clock = clock,
            battery = battery,
            charging = charging,
            brightness = bright,
            volume = volume,
            flight = flight,
            bluetooth = bluetooth,
            wifi = wifi,
            perfHud = settings.perfHud && rootStatus == RootEnhance.Status.GRANTED,
            hudAlpha = settings.perfHudAlpha,
            hudItems = settings.perfHudItems,
            hudLayout = settings.perfHudLayout,
            perfMode = perfMode,
            fanMode = fanMode,
            frameGenMode = app.droidhand.launcher.data.FrameGenManager.currentMode(settings, ctx),
            frameGenEngine = app.droidhand.launcher.data.FrameGenManager.currentEngine(settings, ctx),
            wifiDetail = wifiDetail,
            bleDetail = bleDetail,
        ),
        onPick = { activateQuick(it) },
        onSlide = { item, v -> slideQuick(item, v) },
        onClose = { activity.closePanel() },
        hudSubOpen = hudSub,
        hudSubIndex = hudIndex,
        onHudSubPick = { hudIndex = it },
        onHudSubClose = { hudSub = false },
        onHudAlpha = { setHudAlpha(it) },
        onHudPerf = { want -> setPerfHud(want) },
        onHudItem = { id, wantOn ->
            val cur = HudConfig.effectiveMask(settings.perfHudItems)
            if (HudConfig.hasItem(cur, id) != wantOn) toggleHudItem(id)
        },
        onHudLayout = { setHudLayout(it) },
        perfSubOpen = perfSub,
        perfSubIndex = perfIndex,
        onPerfSubPick = { perfIndex = it },
        onPerfSubClose = { perfSub = false },
        onPerfMode = { setPerfMode(it) },
        onFanMode = { setFanMode(it) },
        wifiSubOpen = wifiSub,
        wifiSubIndex = wifiIndex,
        onWifiSubPick = { wifiIndex = it },
        onWifiSubClose = { wifiSub = false },
        onWifiToggle = { want -> toggleQuick(QuickItems.WIFI, want) },
        onOpenWifiSettings = { if (!startSystemQuick(QuickItems.WIFI)) toast("打不开系统设置") },
        onWifiRefresh = { scope.launch { refreshWifiDetail() } },
        bleSubOpen = bleSub,
        bleSubIndex = bleIndex,
        onBleSubPick = { bleIndex = it },
        onBleSubClose = { bleSub = false },
        onBleToggle = { want -> toggleQuick(QuickItems.BLUETOOTH, want) },
        streaming = streaming,
        rowOrder = rowOrder,
        rowHidden = rowHidden,
        onOpenBleSettings = {
            if (bleDetail.permissionOk) startSystemQuick(QuickItems.BLUETOOTH) else startAppPermissionSettings()
        },
    )
        if (confirmAirplane) {
            QuickConfirmDialog(
                title = "开启飞行模式？",
                message = "当前正在串流，开启飞行模式会断开 Wi-Fi 和 PC 串流。",
                confirmLabel = "仍要开启",
                onCancel = { confirmAirplane = false },
                onConfirm = {
                    confirmAirplane = false
                    performToggle(QuickItems.AIRPLANE, true)
                },
            )
        }
    }
}

@Composable
private fun QuickConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val c = LocalDroidHand.current
    DialogShell(
        width = DWidth.dialog,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 34.dp, vertical = 28.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, color = c.text, fontSize = DType.title, fontWeight = FontWeight.Medium)
            Text(message, color = c.sub, fontSize = DType.body)
            DialogButtons(
                labels = listOf("取消 (B)", confirmLabel + " (A)"),
                selected = 1,
                angle = 0f,
                primaryIndex = 1,
                onPick = { i -> if (i == 1) onConfirm() else onCancel() },
            )
        }
    }
}
