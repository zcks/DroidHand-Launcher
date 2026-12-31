package app.droidhand.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.InputDevice
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.droidhand.launcher.data.BackShotGesture
import app.droidhand.launcher.data.FrameGenManager
import app.droidhand.launcher.data.Liveness
import app.droidhand.launcher.data.LockGate
import app.droidhand.launcher.data.SessionGuard
import app.droidhand.launcher.data.HomeKeyMonitor
import app.droidhand.launcher.data.DiagLog
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.PadKeyCapture
import app.droidhand.launcher.data.KeyRouter
import app.droidhand.launcher.data.PadAxes
import app.droidhand.launcher.data.ScanLog
import app.droidhand.launcher.data.ScreenshotAccessibility
import app.droidhand.launcher.data.ScreenShot
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.effectiveDark
import app.droidhand.launcher.ui.toThemeSpec
import app.droidhand.launcher.data.StreamState
import app.droidhand.launcher.data.UiIdle
import app.droidhand.launcher.ui.LaunchCover
import app.droidhand.launcher.ui.DroidHandApp
import app.droidhand.launcher.ui.VolumeHud
import app.droidhand.launcher.ui.VolumeKeys
import app.droidhand.launcher.ui.screenWakeTick


class MainActivity : ComponentActivity() {


    /** 从一局游戏回到首页后的静默期：这段时间的按键直接吞掉，不往界面送。 */
    private var keyGuardUntil = 0L
    /**
     * 扳机模拟量输入模式（RP6 把 L2/R2 只报成轴事件、不发 KEYCODE_BUTTON_L2/R2）时，
     * 由轴越过阈值合成数字按键：0 = L2，1 = R2。
     * 迟滞锁存避免半按抖动；记录数字键状态/时间戳，兼容同时发数字键+轴的设备，避免双触发。
     */
    private val triggerLatched = BooleanArray(2)
    private val triggerSyntheticDown = BooleanArray(2)
    private val triggerDigitalDown = BooleanArray(2)
    private val triggerLastDigitalAt = LongArray(2) { 0L }
    /** 「正在游玩」的存活轮询（只在前端跑，见 onResume/onPause）。 */
    private var livePoll: Job? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        // 改名等输入框要用系统输入法：窗口必须能让输入法浮在上面并压缩布局（adjustResize）
        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
        )

        super.onCreate(savedInstanceState)
        val viaHomeLaunch = intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)
        val resumePadTest = viaHomeLaunch && PadKeyCapture.mounted
        if (resumePadTest) PadKeyCapture.requestHomeFlash()
        KeyLog.init(applicationContext)
        ScanLog.init(applicationContext)
        DiagLog.init(applicationContext)
        LockGate.init(applicationContext)
        aliveInstances.incrementAndGet()
        KeyLog.write("act onCreate handler=${KeyRouter.handler != null} armed=${KeyRouter.armed}")
        // 全局快速设置面板里点「系统设置」冷启动本页：先记下，前端组合起来后跳设置页。
        if (intent?.getBooleanExtra("open_settings", false) == true) {
            intent.removeExtra("open_settings")
            KeyRouter.pendingOpenSettings = true
        }
        Store.init(applicationContext)
        // 启动窗口不用固定白色：按持久化主题先给窗口铺上 bg 色，避免深色 / 纯黑冷启动闪白。
        run {
            val sc = Store.state.value
            val dark = sc.effectiveDark(applicationContext)
            val bg = app.droidhand.launcher.ui.droidHandColors(dark, dark && sc.pureBlack, sc.toThemeSpec()).bg
            window.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(bg.toArgb())
            )
        }
        // 冷启动 / 进程被系统回收后重建：直接按持久化设置恢复 HUD 服务，不等 Compose 组合与 Root 探测。
        PerfHudService.sync(applicationContext)
        // 蓝牙二级页（已配对设备 / 当前连接设备名）要读 BluetoothAdapter，Android 12+ 需要 BLUETOOTH_CONNECT 运行时授权。
        val needed = ArrayList<String>()
        val sdk = android.os.Build.VERSION.SDK_INT
        fun granted(perm: String): Boolean =
            checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (sdk >= 31 && !granted(android.Manifest.permission.BLUETOOTH_CONNECT)) {
            needed.add(android.Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (sdk >= 33) {
            if (!granted(android.Manifest.permission.POST_NOTIFICATIONS)) {
                needed.add(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            val imagesOk = granted(android.Manifest.permission.READ_MEDIA_IMAGES)
            val videoOk = granted(android.Manifest.permission.READ_MEDIA_VIDEO)
            // Android 14+ 用户选择「部分照片和视频」时只授予 READ_MEDIA_VISUAL_USER_SELECTED；
            // 不能因为细分权限是 denied 就在每次冷启动重复弹窗。
            val partial = sdk >= 34 &&
                granted(android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            if (!imagesOk && !partial) needed.add(android.Manifest.permission.READ_MEDIA_IMAGES)
            if (!videoOk && !partial) needed.add(android.Manifest.permission.READ_MEDIA_VIDEO)
            if (sdk >= 34 && !partial && (!imagesOk || !videoOk)) {
                needed.add(android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            }
        } else if (sdk >= 31) {
            // Android 12 还没有 READ_MEDIA_*，相册需要旧的 READ_EXTERNAL_STORAGE。
            if (!granted(android.Manifest.permission.READ_EXTERNAL_STORAGE)) {
                needed.add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (needed.isNotEmpty()) {
            runCatching { requestPermissions(needed.toTypedArray(), 1001) }
        }
        // HOME 长按/短按的旁路监听（getevent）：只复用此前用户主动操作得到的 root 缓存，启动时不探测权限。
        startHomeMonitor()
        // 背键服务：把本应用的无障碍按键过滤服务加入系统已启用列表（保留已有服务）。
        Thread({ ScreenshotAccessibility.ensureEnabled(applicationContext) }, "droidhand-a11y").apply { isDaemon = true }.start()
        // 让「字体缩放」在 >100% 时也按线性放大（Compose 默认走非线性表，大字号几乎不动）
        app.droidhand.launcher.ui.FontScaleLinear.install()

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            DroidHandApp(
                this,
                forcePadPage = resumePadTest,
            )
        }

        // 屏幕点亮时通知前端弹解锁屏。
        // 整个 Activity 生命周期都注册：熄屏时系统会先把 Activity 走到 onStop，
        // 若在 onStart/onStop 里注册注销，亮屏广播到达时接收器已经注销，锁屏永远弹不出来。
        // 必须用 RECEIVER_EXPORTED：ACTION_SCREEN_ON 是系统发出的保护广播，
        // Android 12 上 ContextCompat 的 NOT_EXPORTED 会附加一个发送方不具备的权限，直接被过滤。
        // 是否该锁由 LockGate 的显式 pending 状态决定（熄屏瞬间启动器 UI 是否在前台），
        // 不再依赖广播时序/暂停时间窗口猜测；pending 会持久化，Activity 重建也能补锁。
        screenOffReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_OFF) return
                // 只在启动器自己在前台时停：游戏/串流在前台时熄屏只是暂停，PEANUTS 进程里的 hook 仍然加载着，
                // 清掉活跃状态会让亮屏后的 HUD 失去「真实→总帧」且 wrap 清理也停不了正在跑的进程。
                if (resumed) FrameGenManager.stop("screen-off", context)
                LockGate.onScreenOff()
                KeyLog.write("act screen off resumed=$resumed pending=${LockGate.isPending()}")
            }
        }
        screenOnReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_ON) return
                KeyLog.write("act screen on pending=${LockGate.isPending()} resumed=$resumed")
                UiIdle.clearAutoSleep()
                if (LockGate.isPending()) screenWakeTick.value += 1
            }
        }
        try {
            ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_EXPORTED
            )
            ContextCompat.registerReceiver(
                this,
                screenOnReceiver,
                IntentFilter(Intent.ACTION_SCREEN_ON),
                ContextCompat.RECEIVER_EXPORTED
            )
            screenReceiverRegistered = true
        } catch (e: Exception) {
            KeyLog.write("act screen receiver register fail: ${e.message}")
        }
    }

    override fun onStop() {
        // 熄屏/切走都只清前台标记；是否待解锁已在 SCREEN_OFF 广播里由 LockGate 记下。
        KeyRouter.resetInput?.invoke()
        VolumeHud.dismissOwnedBy(this)
        LockGate.setMainResumed(false)
        if (!isChangingConfigurations) {
            // 进入游戏/切走后释放图片缓存，并给带 HUD 的进程降 oom 优先级，降低被 LMK 连带杀掉的概率。
            app.droidhand.launcher.data.Gallery.trimMemory(applicationContext)
            PerfHudService.protectForGame(applicationContext)
        }
        if (healPending) {
            watch.removeCallbacks(healCheck)
            healPending = false
        }
        SessionGuard.launcherResumed = false
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            app.droidhand.launcher.data.Gallery.trimMemory(applicationContext)
        }
    }

    private var screenOnReceiver: BroadcastReceiver? = null
    private var screenOffReceiver: BroadcastReceiver? = null
    private var screenReceiverRegistered = false
    /** 当前 Activity 是否处于前台（onResume~onPause）。 */
    private var resumed = false

    private fun isScreenInteractive(): Boolean =
        getSystemService(android.os.PowerManager::class.java)?.isInteractive ?: true

    private val watch = android.os.Handler(android.os.Looper.getMainLooper())
    private var healPending = false

    /** 确认键处理层真的丢失后才 rebuild；等待期间恢复的不扣配额。 */
    private val healCheck = Runnable {
        healPending = false
        if (isFinishing || isDestroyed) return@Runnable
        if (!KeyRouter.armed || KeyRouter.handler != null) {
            KeyLog.write("act heal skipped, handler back")
            return@Runnable
        }
        val now = SystemClock.uptimeMillis()
        if (now - healAt < 15_000L) return@Runnable
        if (now - healWindowAt > 600_000L) {
            healWindowAt = now
            healCount = 0
        }
        if (healCount >= 5) return@Runnable
        healAt = now
        healCount++
        KeyLog.write("act heal handler lost, recreate #$healCount")
        recreate()
    }

    /** 每 3 秒看一眼键处理层还在不在：界面被系统重建后组合断掉时，不按键也能自动恢复。 */
    private val watchdog = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            if (KeyRouter.armed && KeyRouter.handler == null) {
                KeyLog.write("watch handler lost")
                healKeyLayer()
            }
            watch.postDelayed(this, 3_000L)
        }
    }

    private companion object {
        // 进程级：重建界面兜底的次数与时间，跨 Activity 实例累计，防止来回重建。
        @Volatile
        private var healCount = 0

        @Volatile
        private var healAt = 0L

        @Volatile
        private var healWindowAt = 0L

        /** 1.0.283：存活的 MainActivity 实例数。多个实例并存时，销毁旧实例不能停掉全局的 HOME 监听。 */
        private val aliveInstances = java.util.concurrent.atomic.AtomicInteger(0)
    }

    /** 双击 BACK 截图（先吞后补版）：单按延迟补发返回，双击两下都不返回只截图。 */
    private val backShot = BackShotGesture(
        onSingleBack = { replaySingleBack() },
        onDoubleBack = { ScreenShot.capture(applicationContext, "act-back") },
        onEvent = { DiagLog.write("backshot-act", it) },
    )

    /** 把被吞掉的第一下 BACK 重新交给原键处理链（等价于用户按了一次 BACK）。 */
    private fun replaySingleBack() {
        val now = SystemClock.uptimeMillis()
        KeyLog.write("act BACK single -> replay")
        deliverNormalKey(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        deliverNormalKey(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
    }

    /** 前端键处理（不依赖 Compose 焦点）：弹层打开时焦点可能丢失；BACK 单按保持默认。 */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        DiagLog.key("act", event)
        // 模拟量模式已合成了 L2/R2 按下时，设备若又补发同一数字键的按下，吞掉避免一次按压触发两次。
        if (dropDuplicateTriggerKey(event)) return true
        UiIdle.poke()
        // 音量键兜底（无障碍服务关闭时）：同样替换为 DroidHand 音量 HUD；录制组合键期间不拦。
        if (VolumeKeys.isVolumeKey(event.keyCode) && !app.droidhand.launcher.data.QuickCombo.capturing) {
            if (VolumeKeys.handle(this, event)) return true
        }
        // 刚从上位机游戏退回来时，手柄上可能还排着按键（退回首页那一下，或者手指没松开）。
        // 这些事件落到主页上就会"点到背后的软件"、把游戏又启动一次，所以先静默 500ms。
        if (SystemClock.uptimeMillis() < keyGuardUntil) {
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (PadKeyCapture.active || app.droidhand.launcher.data.QuickCombo.capturing ||
                !Store.state.value.backShot ||
                app.droidhand.launcher.data.isGamepadFaceBack(event)
            ) {
                backShot.reset()
                return deliverNormalKey(event)
            }
            return backShot.handle(event)
        }
        return deliverNormalKey(event)
    }

    /** 原有的按键派发路径：Root 门禁 → 前端 handler → 系统。 */
    private fun deliverNormalKey(event: KeyEvent): Boolean {
        // HOME 键：只保留短按回前端主页 / 关闭面板；长按 HOME 不再呼出快速设置（已改为右背键 M2）。
        if (event.keyCode == KeyEvent.KEYCODE_HOME && event.action == KeyEvent.ACTION_UP) {
            if (PadKeyCapture.active) {
                PadKeyCapture.forward(KeyEvent.KEYCODE_HOME, false)
            } else {
                KeyLog.write("act HOME up -> home/close quick")
                KeyRouter.homeShortPress?.invoke()
            }
        }
        // Root 门禁页（未通过时）优先吃掉全部按键：A/Enter 重检，B/Back 退出，其余吞掉。
        KeyRouter.gate?.let { gate ->
            if (gate(event)) return true
        }
        val handler = KeyRouter.handler
        if (handler == null) {
            KeyLog.write("act NO HANDLER code=${event.keyCode}")
            // 键处理层掉了：来键就顺手重建一次界面，别让用户自己重启 app。
            if (KeyRouter.armed && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                healKeyLayer()
            }
        }
        handler?.let { h ->
            if (h(event)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }


    /**
     * 摇杆的模拟量：KeyEvent 里只有"按下 L3/R3"，真正的推杆方向在轴事件里。
     * 这里把两根摇杆的轴值持续喂给 PadAxes，按键测试页据此让摇杆朝推动方向倒。
     */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK) {
            when (event.action) {
                MotionEvent.ACTION_MOVE -> {
                    updatePadAxes(event)
                    syncTriggerKeys()
                    if (PadAxes.leftX != 0f || PadAxes.leftY != 0f ||
                        PadAxes.rightX != 0f || PadAxes.rightY != 0f ||
                        PadAxes.leftTrigger != 0f || PadAxes.rightTrigger != 0f
                    ) {
                        UiIdle.poke()
                    }
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> resetPadAxes()
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    /** 触摸/点按也算用户操作，用来重置无操作自动熄屏计时。 */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE) {
            UiIdle.poke()
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun updatePadAxes(event: MotionEvent) {
        val device = event.device
        val useRxRy = device?.let { d ->
            val rx = d.getMotionRange(MotionEvent.AXIS_RX)
            val ry = d.getMotionRange(MotionEvent.AXIS_RY)
            rx != null && ry != null && rx.min < 0f && ry.min < 0f
        } == true
        val useZRz = device?.let { d ->
            val z = d.getMotionRange(MotionEvent.AXIS_Z)
            val rz = d.getMotionRange(MotionEvent.AXIS_RZ)
            z != null && rz != null && z.min < 0f && rz.min < 0f
        } == true
        val (rxAxis, ryAxis) = when {
            useRxRy -> MotionEvent.AXIS_RX to MotionEvent.AXIS_RY
            useZRz -> MotionEvent.AXIS_Z to MotionEvent.AXIS_RZ
            else -> MotionEvent.AXIS_RX to MotionEvent.AXIS_RY
        }
        PadAxes.leftX = deadzone(event.getAxisValue(MotionEvent.AXIS_X))
        PadAxes.leftY = deadzone(event.getAxisValue(MotionEvent.AXIS_Y))
        PadAxes.rightX = deadzone(event.getAxisValue(rxAxis))
        PadAxes.rightY = deadzone(event.getAxisValue(ryAxis))
        // 扳机模拟量：优先 LTRIGGER/RTRIGGER，回退 BRAKE/GAS（RP6 的 Retroid Pocket Controller
        // 走 ABS_BRAKE / ABS_GAS，范围 0..32767）。
        PadAxes.leftTrigger = triggerAxis(event, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE)
        PadAxes.rightTrigger = triggerAxis(event, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS)
    }

    /** 读取扳机轴并归一化到 0..1；设备没有主用轴时退回备用轴（BRAKE/GAS）。 */
    private fun triggerAxis(event: MotionEvent, primary: Int, fallback: Int): Float {
        val device = event.device
        val hasPrimary = device?.getMotionRange(primary) != null || event.getAxisValue(primary) != 0f
        val axis = if (hasPrimary) primary else fallback
        val raw = event.getAxisValue(axis)
        val range = device?.getMotionRange(axis)
        val v = when {
            range == null || range.max <= range.min -> raw.coerceIn(0f, 1f)
            // 居中轴（-1..1）静止在 0：按单边 0..1 截断；单边轴按 min..max 归一化。
            range.min < 0f -> raw.coerceIn(0f, 1f)
            else -> ((raw - range.min) / (range.max - range.min)).coerceIn(0f, 1f)
        }
        return if (v < 0.03f) 0f else v
    }

    private fun deadzone(value: Float): Float =
        if (kotlin.math.abs(value) < 0.06f) 0f else value

    private fun triggerSide(code: Int): Int = when (code) {
        KeyEvent.KEYCODE_BUTTON_L2 -> 0
        KeyEvent.KEYCODE_BUTTON_R2 -> 1
        else -> -1
    }

    /**
     * 记录数字扳机键状态。返回 true 表示这是模拟量已合成按下之后补发的重复按下，应吞掉。
     * 模拟量模式下设备根本不会发这两个键，此处只做去重，不改变数字模式行为。
     */
    private fun dropDuplicateTriggerKey(event: KeyEvent): Boolean {
        val side = triggerSide(event.keyCode)
        if (side < 0) return false
        val now = SystemClock.uptimeMillis()
        triggerLastDigitalAt[side] = now
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (triggerSyntheticDown[side]) {
                    triggerDigitalDown[side] = true
                    KeyLog.write("act trigger dup digital down dropped side=$side")
                    return true
                }
                triggerDigitalDown[side] = true
            }
            KeyEvent.ACTION_UP -> {
                triggerDigitalDown[side] = false
                // 松开交给原始 KeyUp 走完整链路（清掉 handler 的 keyConsumed）；合成状态随之结束。
                if (triggerSyntheticDown[side]) triggerSyntheticDown[side] = false
            }
        }
        return false
    }

    /** 轴值越过阈值时合成 L2/R2 的数字键；按下 ≥0.5、松开 ≤0.3 的迟滞避免半按抖动。 */
    private fun syncTriggerKeys() {
        val now = SystemClock.uptimeMillis()
        val guard = now < keyGuardUntil
        val values = floatArrayOf(PadAxes.leftTrigger, PadAxes.rightTrigger)
        for (side in 0..1) {
            val v = values[side]
            if (!triggerLatched[side]) {
                if (v >= 0.5f) {
                    triggerLatched[side] = true
                    // 静默期里只锁存不合成，避免回到界面时把还按着的扳机误当成一次新操作。
                    if (guard) continue
                    val recentDigital = now - triggerLastDigitalAt[side] <= 120L
                    if (!triggerDigitalDown[side] && !recentDigital) {
                        triggerSyntheticDown[side] = true
                        KeyLog.write("act trigger analog down side=$side v=$v")
                        deliverSyntheticTrigger(side, true)
                    }
                }
            } else if (v <= 0.3f) {
                triggerLatched[side] = false
                if (triggerSyntheticDown[side]) {
                    triggerSyntheticDown[side] = false
                    KeyLog.write("act trigger analog up side=$side v=$v")
                    deliverSyntheticTrigger(side, false)
                }
            }
        }
    }

    private fun deliverSyntheticTrigger(side: Int, down: Boolean) {
        val code = if (side == 0) KeyEvent.KEYCODE_BUTTON_L2 else KeyEvent.KEYCODE_BUTTON_R2
        val now = SystemClock.uptimeMillis()
        val action = if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        deliverNormalKey(KeyEvent(now, now, action, code, 0))
    }

    private fun resetPadAxes() {
        for (side in 0..1) {
            triggerLatched[side] = false
            if (triggerSyntheticDown[side]) {
                triggerSyntheticDown[side] = false
                deliverSyntheticTrigger(side, false)
            }
        }
        PadAxes.reset()
    }

    /** Every return to the front closes a play session the launcher opened. */
    /**
     * 系统 HOME 键（本应用是默认桌面时）以 singleTask 新 intent 的形式回到这里：
     * 通知前端把当前页面/弹层收起、回到前端主页。
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        KeyLog.write("act onNewIntent action=${intent.action}")
        // 全局快速设置面板点「系统设置」带过来的请求：直接跳设置页。
        if (intent.getBooleanExtra("open_settings", false)) {
            intent.removeExtra("open_settings")
            val h = KeyRouter.openSettings
            if (h != null) h() else KeyRouter.pendingOpenSettings = true
        }
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            if (PadKeyCapture.mounted) {
                // 测试页优先：HOME 只点亮页面上的 HOME 键，不离开测试页。
                KeyLog.write("act HOME intent while pad test -> stay")
                val sink = PadKeyCapture.sink
                if (sink != null) {
                    sink(KeyEvent.KEYCODE_HOME, true)
                    window.decorView.postDelayed({ sink(KeyEvent.KEYCODE_HOME, false) }, 180)
                } else {
                    PadKeyCapture.requestHomeFlash()
                }
            } else {
                KeyRouter.homeShortPress?.invoke()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        LockGate.setMainResumed(true)
        StreamState.update(packageName, MainActivity::class.java.name)
        // 回到前端说明上一次启动已经结束/被用户取消，系统级遮罩不该还留着。
        LaunchCover.dismiss()
        FrameGenManager.stop("launcher-resume", applicationContext)
        PerfHudService.unprotect(applicationContext)
        PerfHudService.sync(applicationContext)
        UiIdle.foreground = true
        UiIdle.poke()
        // 亮屏后启动器回到前台（或进程/Activity 重建、快速设置面板关闭）：有待解锁标记就补弹锁屏。
        if (LockGate.isPending() && isScreenInteractive()) {

            screenWakeTick.value += 1
        }
        KeyLog.write("act onResume handler=${KeyRouter.handler != null} armed=${KeyRouter.armed}")
        // 1.0.283：每次回到前台都幂等确保 HOME 监听在跑（旧实例销毁误停、su 进程被杀都能自愈）。
        startHomeMonitor()
        // 1.0.285：通知前端静默重扫一次游戏库（Peanuts 里新 build 的游戏回到主页即可见）。
        KeyRouter.onForeground?.invoke()
        watch.removeCallbacks(watchdog)
        watch.postDelayed(watchdog, 3_000L)
        SessionGuard.launcherResumed = true
        Store.settleLaunch()
        // The emulator often keeps rendering in the background after the game is left; reap it.
        // 真的从一局游戏回来时，还要挡掉手柄上排队的残留按键（见 dispatchKeyEvent）。
        if (SessionGuard.settle(this, Store.state.value)) {
            keyGuardUntil = SystemClock.uptimeMillis() + 500
            KeyRouter.onReturnedFromGame?.invoke()
        }
        // P4-1：复核「正在游玩」的宿主是否还活着。记录不在这里消费，判死才清（见 Liveness）。
        lifecycleScope.launch { Liveness.refresh(applicationContext) }
        // 有人会在最近任务里顺手把宿主清掉，而我们一直停在前端、不会再走 onResume：
        // 低频轮询一次，判死就把徽标撤掉。有 root 时一次命令只要几毫秒。
        livePoll?.cancel()
        livePoll = lifecycleScope.launch {
            var fastRetries = 0
            while (isActive) {
                // 有运行记录但首轮还没判出结果（su 偶发超时/忙）时加快重试，避免徽标长时间不显示；
                // 最多快重试 5 次，之后退回 15s，避免基础模式下长期每 2s 起一次探测。
                val unresolved = Liveness.observed.value == null && Store.runningOrNull() != null
                if (!unresolved) fastRetries = 0
                val wait = if (unresolved && fastRetries < 5) {
                    fastRetries++
                    2_000L
                } else 15_000L
                delay(wait)
                Liveness.refresh(applicationContext)
            }
        }
    }

    override fun onPause() {
        VolumeKeys.cancelRepeat()
        KeyRouter.resetInput?.invoke()
        resumed = false
        LockGate.setMainResumed(false)
        UiIdle.foreground = false
        watch.removeCallbacks(watchdog)
        livePoll?.cancel()
        livePoll = null
        resetPadAxes()
        KeyLog.write("act onPause")
        // 离开启动器前就开始保护带 HUD 的进程：重游戏加载时 LMK 可能在 onStop 前动手。
        if (!isChangingConfigurations) PerfHudService.protectForGame(applicationContext)
        SessionGuard.launcherResumed = false
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        KeyLog.write("act focus=$hasFocus handler=${KeyRouter.handler != null} armed=${KeyRouter.armed}")
        if (hasFocus) {
            WindowInsetsControllerCompat(window, window.decorView)
                .hide(WindowInsetsCompat.Type.systemBars())
            if (KeyRouter.armed && KeyRouter.handler == null) healKeyLayer()
        }
    }

    /**
     * 键处理层掉了（界面还在、触摸也正常，但 KeyRouter.handler 是 null）时重建一次界面，
     * 把 handler 重新装回去。限制次数，避免极端情况下来回重建。
     */
    private fun healKeyLayer() {
        if (healPending || isFinishing || isDestroyed) return
        if (!KeyRouter.armed || KeyRouter.handler != null) return
        healPending = true
        watch.postDelayed(healCheck, 500)
    }

    override fun onDestroy() {
        if (screenReceiverRegistered) {
            screenOnReceiver?.let { try { unregisterReceiver(it) } catch (e: Exception) {} }
            screenOffReceiver?.let { try { unregisterReceiver(it) } catch (e: Exception) {} }
            screenReceiverRegistered = false
        }
        watch.removeCallbacks(watchdog)
        watch.removeCallbacks(healCheck)
        healPending = false
        // 1.0.283：只有最后一个存活的 MainActivity 实例销毁时才停监听（HOME 任务与普通任务可能并存）。
        val left = aliveInstances.decrementAndGet()
        if (left <= 0) HomeKeyMonitor.stop()
        KeyLog.write("act onDestroy handler=${KeyRouter.handler != null} alive=$left")
        super.onDestroy()
    }

    private fun startHomeMonitor() {
        HomeKeyMonitor.start(this, onShortPress = { KeyRouter.homeShortPress?.invoke() })
    }
}
