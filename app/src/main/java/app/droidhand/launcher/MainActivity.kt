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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.droidhand.launcher.data.Liveness
import app.droidhand.launcher.data.SessionGuard
import app.droidhand.launcher.data.HomeKeyMonitor
import app.droidhand.launcher.data.KeyLog
import app.droidhand.launcher.data.KeyRouter
import app.droidhand.launcher.data.PadAxes
import app.droidhand.launcher.data.ScanLog
import app.droidhand.launcher.data.ScreenShot
import app.droidhand.launcher.data.ScreenshotAccessibility
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.UiIdle
import app.droidhand.launcher.ui.LaunchCover
import app.droidhand.launcher.ui.DroidHandApp
import app.droidhand.launcher.ui.screenWakeTick

/** 长按判定：按住 BACK 超过这个时长就算长按（约 0.5s）。 */
private const val LONG_PRESS_MS = 500L
/** 长按 BACK 呼出快速设置的时长（与无障碍服务一致）。 */
private const val BACK_LONG_MS = 500L
/** 双击 BACK（两次短按）判定的间隔（与无障碍服务一致）。 */
private const val BACK_DOUBLE_MS = 300L

class MainActivity : ComponentActivity() {


    /** 从一局游戏回到首页后的静默期：这段时间的按键直接吞掉，不往界面送。 */
    private var keyGuardUntil = 0L
    /** 「正在游玩」的存活轮询（只在前端跑，见 onResume/onPause）。 */
    private var livePoll: Job? = null
    /** 这次创建是不是按 HOME 回到前端（进程里已有过 Activity，但被放进了新的 home task）：跳过初始锁屏直接进主页。 */
    private var skipInitialLock = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // 改名等输入框要用系统输入法：窗口必须能让输入法浮在上面并压缩布局（adjustResize）
        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
        )

        super.onCreate(savedInstanceState)
        val viaHomeLaunch = intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)
        skipInitialLock = viaHomeLaunch && processHadAnyActivity
        processHadAnyActivity = true
        KeyLog.init(applicationContext)
        ScanLog.init(applicationContext)
        aliveInstances.incrementAndGet()
        KeyLog.write("act onCreate handler=${KeyRouter.handler != null} armed=${KeyRouter.armed}")
        // 全局快速设置面板里点「全部设置」冷启动本页：先记下，前端组合起来后跳设置页。
        if (intent?.getBooleanExtra("open_settings", false) == true) {
            intent.removeExtra("open_settings")
            KeyRouter.pendingOpenSettings = true
        }
        Store.init(applicationContext)
        // 蓝牙二级页（已配对设备 / 当前连接设备名）要读 BluetoothAdapter，Android 12+ 需要 BLUETOOTH_CONNECT 运行时授权。
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 1001) }
        }
        // HOME 长按/短按的旁路监听（getevent）：只复用此前用户主动操作得到的 root 缓存，启动时不探测权限。
        startHomeMonitor()
        // 全局长按返回键截图：把本应用的无障碍按键过滤服务加入系统已启用列表（保留已有服务）。
        Thread({ ScreenshotAccessibility.ensureEnabled(applicationContext) }, "droidhand-a11y").apply { isDaemon = true }.start()
        // 让「字体缩放」在 >100% 时也按线性放大（Compose 默认走非线性表，大字号几乎不动）
        app.droidhand.launcher.ui.FontScaleLinear.install()

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent { DroidHandApp(this, skipInitialLock) }

        // 屏幕点亮时通知前端弹解锁屏。
        // 整个 Activity 生命周期都注册：熄屏时系统会先把 Activity 走到 onStop，
        // 若在 onStart/onStop 里注册注销，亮屏广播到达时接收器已经注销，锁屏永远弹不出来。
        // 必须用 RECEIVER_EXPORTED：ACTION_SCREEN_ON 是系统发出的保护广播，
        // Android 12 上 ContextCompat 的 NOT_EXPORTED 会附加一个发送方不具备的权限，直接被过滤。
        // 用 screenOffWhileForeground 区分：从游戏里熄屏亮屏（游戏在前台）回来时不弹锁屏。
        // 熄屏瞬间记下“熄屏前我们在前台”，亮屏广播据此决定弹不弹锁屏。
        // 不能在 onPause/onStop 里靠 isInteractive() 判断：RP6 上 onPause/onStop 都发生在系统
        // 真正进入 Sleeping 之前，isInteractive() 还是 true，screenOffWhileForeground 永远不置位。
        // 改在 ACTION_SCREEN_OFF 到达时判断：熄屏导致的 onPause 就在 SCREEN_OFF 广播前几百毫秒
        // （本机约 0.2s）；从游戏/别的应用切走时的 onPause 早已过去，不会误置位。
        screenOffReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_OFF) return
                val sincePause = SystemClock.uptimeMillis() - lastPauseAt
                KeyLog.write("act screen off sincePause=$sincePause resumed=$resumed")
                if (resumed || sincePause in 0..2000L) {
                    screenOffWhileForeground = true
                }
            }
        }
        screenOnReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_ON) return
                if (resumed || screenOffWhileForeground) {
                    screenWakeTick.value += 1
                }
                screenOffWhileForeground = false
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
        // 熄屏让 Activity 走到 onStop：记下“熄屏前我们在前台”，亮屏广播据此决定弹不弹锁屏。
        // 从游戏/其他应用切走发生在亮屏状态，不置位，回来时不会误弹。
        // 主路径是 ACTION_SCREEN_OFF 接收器；这里保留作兜底。
        if (!isScreenInteractive()) screenOffWhileForeground = true
        if (healPending) {
            watch.removeCallbacks(healCheck)
            healPending = false
        }
        SessionGuard.launcherResumed = false
        super.onStop()
    }

    private var screenOnReceiver: BroadcastReceiver? = null
    private var screenOffReceiver: BroadcastReceiver? = null
    private var screenReceiverRegistered = false
    /** 当前 Activity 是否处于前台（onResume~onPause）。 */
    private var resumed = false
    /** 熄屏发生时我们在前台；亮屏后弹锁屏并清掉。 */
    private var screenOffWhileForeground = false
    /** 最近一次 onPause 的时刻（uptimeMillis）；SCREEN_OFF 广播据此判断熄屏前是否在前台。 */
    private var lastPauseAt = 0L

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

        /** 进程里是否已经创建过 MainActivity；用于区分冷启动和 HOME 键拉起的新 home task。 */
        @Volatile
        private var processHadAnyActivity = false

        /** 1.0.283：存活的 MainActivity 实例数。多个实例并存时，销毁旧实例不能停掉全局的 HOME 监听。 */
        private val aliveInstances = java.util.concurrent.atomic.AtomicInteger(0)
    }

    /**
     * 前端键处理（不依赖 Compose 焦点）：弹层打开时焦点可能丢失。
     * 系统返回键在这里不再特殊拦截——控制中心已移除，BACK 交还给系统默认处理。
     */
    /**
     * 返回键手势（启动器前台）：长按 ≥500ms 呼出快速设置；双击（两次短按 ≤300ms）截图；
     * 单击等双击窗口后再把原按下/抬起重放给系统（约 300ms 延迟）。
     */
    private var backDownAt = 0L
    private var backLongFired = false
    private var backWaitingSecond = false
    private var backDoubleFired = false
    private var backFirstDown: KeyEvent? = null
    private var backFirstUp: KeyEvent? = null
    private val backLongRunnable = Runnable {
        if (backDownAt > 0L && !backLongFired && !backDoubleFired) {
            backLongFired = true
            KeyLog.write("act BACK long -> quick")
            KeyRouter.homeLongPress?.invoke()
        }
    }
    private val backSingleRunnable = Runnable {
        backWaitingSecond = false
        val down = backFirstDown
        val up = backFirstUp
        backFirstDown = null
        backFirstUp = null
        if (down != null && up != null) {
            KeyLog.write("act BACK single -> forward")
            deliverNormalKey(down)
            deliverNormalKey(up)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        UiIdle.poke()
        // 刚从上位机游戏退回来时，手柄上可能还排着按键（退回首页那一下，或者手指没松开）。
        // 这些事件落到主页上就会"点到背后的软件"、把游戏又启动一次，所以先静默 500ms。
        if (SystemClock.uptimeMillis() < keyGuardUntil) {
            return true
        }
        // 返回键手势：长按 ≥500ms 呼出快速设置；双击（两次短按 ≤300ms）截图；
        // 单击松手 → 等 300ms 双击窗口后把原按下/抬起重放给系统，照常走原有返回链路（弹层/页面/IME 不变）。
        if (event.keyCode == KeyEvent.KEYCODE_BACK && resumed) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (backWaitingSecond && !backDoubleFired) {
                        watch.removeCallbacks(backSingleRunnable)
                        backWaitingSecond = false
                        backDoubleFired = true
                        backDownAt = SystemClock.uptimeMillis()
                        KeyLog.write("act BACK double -> shot")
                        ScreenShot.capture(applicationContext, "act")
                        return true
                    }
                    if (!backDoubleFired && event.repeatCount == 0) {
                        backDownAt = SystemClock.uptimeMillis()
                        backLongFired = false
                        backFirstDown = KeyEvent(event)
                        backFirstUp = null
                        watch.removeCallbacks(backLongRunnable)
                        watch.postDelayed(backLongRunnable, BACK_LONG_MS)
                    }
                    return true
                }
                KeyEvent.ACTION_UP -> {
                    watch.removeCallbacks(backLongRunnable)
                    if (backDoubleFired) {
                        backDoubleFired = false
                        backDownAt = 0L
                        backFirstDown = null
                        backFirstUp = null
                        return true
                    }
                    val fired = backLongFired
                    backDownAt = 0L
                    backLongFired = false
                    if (fired) {
                        backFirstDown = null
                        backFirstUp = null
                        return true
                    }
                    backFirstUp = KeyEvent(event)
                    backWaitingSecond = true
                    watch.removeCallbacks(backSingleRunnable)
                    watch.postDelayed(backSingleRunnable, BACK_DOUBLE_MS)
                    return true
                }
            }
        }
        return deliverNormalKey(event)
    }

    /** 原有的按键派发路径：Root 门禁 → 前端 handler → 系统。 */
    private fun deliverNormalKey(event: KeyEvent): Boolean {
        // HOME 键：短按回前端主页/关快速设置，长按（≥500ms）呼出快速设置。
        if (event.keyCode == KeyEvent.KEYCODE_HOME) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) homeDownAt = SystemClock.uptimeMillis()
                }
                KeyEvent.ACTION_UP -> {
                    val held = SystemClock.uptimeMillis() - homeDownAt
                    if (homeDownAt > 0L) {
                        if (held >= LONG_PRESS_MS) {
                            if (resumed) {
                                KeyRouter.lastHomeLongAt = SystemClock.uptimeMillis()
                                KeyLog.write("act HOME up(long) -> open quick")
                                KeyRouter.homeLongPress?.invoke()
                            }
                        } else {
                            KeyLog.write("act HOME up(short) -> home/close quick")
                            KeyRouter.homeShortPress?.invoke()
                        }
                    }
                    homeDownAt = 0L
                }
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

    private var homeDownAt = 0L

    /**
     * 摇杆的模拟量：KeyEvent 里只有"按下 L3/R3"，真正的推杆方向在轴事件里。
     * 这里把两根摇杆的轴值持续喂给 PadAxes，按键测试页据此让摇杆朝推动方向倒。
     */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK) {
            when (event.action) {
                MotionEvent.ACTION_MOVE -> {
                    updatePadAxes(event)
                    if (PadAxes.leftX != 0f || PadAxes.leftY != 0f ||
                        PadAxes.rightX != 0f || PadAxes.rightY != 0f
                    ) {
                        UiIdle.poke()
                    }
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> resetPadAxes()
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    /** 触摸/点按也算用户操作，用来重置空闲屏保/自动熄屏计时。 */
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
    }

    private fun deadzone(value: Float): Float =
        if (kotlin.math.abs(value) < 0.06f) 0f else value

    private fun resetPadAxes() {
        PadAxes.leftX = 0f
        PadAxes.leftY = 0f
        PadAxes.rightX = 0f
        PadAxes.rightY = 0f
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
        // 全局快速设置面板点「全部设置」带过来的请求：直接跳设置页。
        if (intent.getBooleanExtra("open_settings", false)) {
            intent.removeExtra("open_settings")
            val h = KeyRouter.openSettings
            if (h != null) h() else KeyRouter.pendingOpenSettings = true
        }
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            // 长按 HOME 松手后系统同样会发 HOME intent；此时不要当作短按去 reset，否则刚呼出的快速设置会被关掉。
            val sinceLong = SystemClock.uptimeMillis() - KeyRouter.lastHomeLongAt
            if (sinceLong in 0..1000L) {
                KeyLog.write("act onNewIntent HOME skip (long pressed ${sinceLong}ms ago)")
            } else {
                KeyRouter.homeShortPress?.invoke()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        // 回到前端说明上一次启动已经结束/被用户取消，系统级遮罩不该还留着。
        LaunchCover.dismiss()
        UiIdle.foreground = true
        UiIdle.poke()
        // 兜底：个别 ROM 不投递亮屏广播时，回到前台发现刚才就是熄屏停的，也补弹锁屏。
        if (screenOffWhileForeground) {
            screenOffWhileForeground = false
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
        }
        // P4-1：复核「正在游玩」的宿主是否还活着。记录不在这里消费，判死才清（见 Liveness）。
        lifecycleScope.launch { Liveness.refresh(applicationContext) }
        // 有人会在最近任务里顺手把宿主清掉，而我们一直停在前端、不会再走 onResume：
        // 低频轮询一次，判死就把徽标撤掉。有 root 时一次命令只要几毫秒。
        livePoll?.cancel()
        livePoll = lifecycleScope.launch {
            while (isActive) {
                delay(15_000L)
                Liveness.refresh(applicationContext)
            }
        }
    }

    override fun onPause() {
        resumed = false
        lastPauseAt = SystemClock.uptimeMillis()
        UiIdle.foreground = false
        if (!isScreenInteractive()) screenOffWhileForeground = true
        watch.removeCallbacks(watchdog)
        livePoll?.cancel()
        livePoll = null
        resetPadAxes()
        KeyLog.write("act onPause")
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
        HomeKeyMonitor.start(
            onLongPress = { KeyRouter.homeLongPress?.invoke() },
            onShortPress = { KeyRouter.homeShortPress?.invoke() },
        )
    }
}
