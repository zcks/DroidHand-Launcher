package app.droidhand.launcher.data

import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 掌机 + DroidHand 诊断数据采集与上传。
 *
 * 上传到云服务器 `https://droidhand.lifang.bond/diag/upload`，服务端落盘后由 NAS 定时同步回
 * `/vol1/1000/Share/DroidHand Launcher/diag/<编号>/`，本地排查直接读 NAS，不用连云。
 *
 * 只收元数据：设备/输入/软件配置/自检/日志；不打包商店/唤醒 token、序列号、游戏文件或画面。
 */
object DeviceDiag {
    const val UPLOAD_URL = "https://droidhand.lifang.bond/diag/upload"
    const val SCHEMA = 1

    data class Snapshot(
        val capturedAt: String,
        val metaJson: String,
        val deviceJson: String,
        val droidhandJson: String,
        val selfcheckJson: String,
        val deviceText: String,
        val droidhandText: String,
        val selfcheckText: String,
        val eventsText: String,
    )

    data class UploadResult(
        val ok: Boolean,
        val id: String?,
        val error: String?,
        val savedPath: String? = null,
    )

    // ───────────────────────── 采集 ─────────────────────────

    fun collect(ctx: Context): Snapshot {
        val capturedAt = iso(System.currentTimeMillis())
        val device = collectDevice(ctx)
        val droidhand = collectDroidhand(ctx)
        val selfcheck = collectSelfcheck(ctx)
        val meta = JSONObject()
            .put("schema", SCHEMA)
            .put("capturedAt", capturedAt)
            .put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL)
            .put("deviceLabel", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            .put("locale", Locale.getDefault().toLanguageTag())
        val deviceText = formatDevice(device)
        val dhText = formatDroidhand(droidhand)
        val scText = formatSelfcheck(selfcheck)
        return Snapshot(
            capturedAt = capturedAt,
            metaJson = meta.toString(2),
            deviceJson = device.toString(2),
            droidhandJson = droidhand.toString(2),
            selfcheckJson = selfcheck.toString(2),
            deviceText = deviceText,
            droidhandText = dhText,
            selfcheckText = scText,
            eventsText = DiagLog.screenText(ctx),
        )
    }

    private fun collectDevice(ctx: Context): JSONObject {
        val o = JSONObject()
        runCatching {
            o.put("manufacturer", Build.MANUFACTURER)
            o.put("brand", Build.BRAND)
            o.put("model", Build.MODEL)
            o.put("device", Build.DEVICE)
            o.put("product", Build.PRODUCT)
            o.put("board", Build.BOARD)
            o.put("hardware", Build.HARDWARE)
            o.put("socManufacturer", Build.SOC_MANUFACTURER)
            o.put("socModel", Build.SOC_MODEL)
            o.put("androidRelease", Build.VERSION.RELEASE)
            o.put("sdkInt", Build.VERSION.SDK_INT)
            o.put("securityPatch", Build.VERSION.SECURITY_PATCH)
            o.put("supportedAbis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            o.put("fingerprint", Build.FINGERPRINT)
            o.put("buildTags", Build.TAGS ?: "")
            o.put("buildType", Build.TYPE ?: "")
            o.put("kernel", System.getProperty("os.version") ?: "")
            val se = execOut("getenforce")
            o.put(
                "selinux",
                if (se.contains("Permission denied", true) || se.contains("Couldn't", true) || se.contains("error", true)) "" else se,
            )
            o.put("cpuCores", Runtime.getRuntime().availableProcessors())
        }
        // 系统属性白名单（getprop 不可用时留空）
        runCatching {
            val props = JSONObject()
            listOf(
                "ro.board.platform", "ro.hardware", "ro.hardware.vulkan", "ro.soc.model",
                "ro.soc.manufacturer", "ro.build.characteristics", "ro.product.first_api_level",
                "ro.boot.hardware", "ro.product.cpu.abilist",
            ).forEach { k ->
                val v = execOut("getprop", k)
                if (v.isNotEmpty()) props.put(k, v)
            }
            o.put("props", props)
        }
        // 内存 / CPU 频率
        runCatching {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mi)
            o.put("ramTotalMb", mi.totalMem / (1024 * 1024))
            o.put("ramAvailMb", mi.availMem / (1024 * 1024))
            o.put("lowRam", mi.lowMemory)
        }
        runCatching {
            val cores = Runtime.getRuntime().availableProcessors().coerceIn(1, 32)
            val freqs = JSONArray()
            for (i in 0 until cores) {
                val s = readFileText("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").trim()
                if (s.isNotEmpty()) freqs.put(s.toLongOrNull() ?: 0L)
            }
            if (freqs.length() > 0) o.put("cpuMaxFreqKhz", freqs)
        }
        // 屏幕
        runCatching {
            val dm = ctx.resources.displayMetrics
            val display = (ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
            val d = JSONObject()
                .put("widthPx", dm.widthPixels)
                .put("heightPx", dm.heightPixels)
                .put("densityDpi", dm.densityDpi)
                .put("density", dm.density.toDouble())
            if (display != null) {
                d.put("refreshRate", display.refreshRate.toDouble())
                d.put("rotation", display.rotation)
                runCatching {
                    val modes = JSONArray()
                    display.supportedModes?.forEach { m ->
                        modes.put(
                            JSONObject()
                                .put("width", m.physicalWidth)
                                .put("height", m.physicalHeight)
                                .put("refreshRate", m.refreshRate.toDouble())
                        )
                    }
                    d.put("modes", modes)
                }
                runCatching {
                    val hdr = JSONArray()
                    display.hdrCapabilities?.supportedHdrTypes?.forEach { t ->
                        hdr.put(
                            when (t) {
                                1 -> "DOLBY_VISION"
                                2 -> "HDR10"
                                3 -> "HLG"
                                4 -> "HDR10_PLUS"
                                else -> t.toString()
                            }
                        )
                    }
                    d.put("hdrTypes", hdr)
                }
            }
            o.put("display", d)
        }
        // GPU（EGL/GLES，自绘探测；失败留空）
        runCatching { o.put("gpu", gpuInfo()) }
        // 输入设备
        runCatching { o.put("inputDevices", inputDevices(ctx)) }
        // 宿主 + Moonlight 包
        runCatching { o.put("hosts", hostPackages(ctx)) }
        return o
    }

    private fun gpuInfo(): JSONObject {
        val out = JSONObject()
        var dpy = EGL14.EGL_NO_DISPLAY
        var ctx = EGL14.EGL_NO_CONTEXT
        var surf = EGL14.EGL_NO_SURFACE
        try {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val ver = IntArray(2)
            EGL14.eglInitialize(dpy, ver, 0, ver, 1)
            val attribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val num = IntArray(1)
            EGL14.eglChooseConfig(dpy, attribs, 0, configs, 0, 1, num, 0)
            val cfg = configs[0]
            if (cfg != null) {
                ctx = EGL14.eglCreateContext(
                    dpy, cfg, EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
                )
                surf = EGL14.eglCreatePbufferSurface(
                    dpy, cfg,
                    intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
                )
                if (ctx != EGL14.EGL_NO_CONTEXT && surf != EGL14.EGL_NO_SURFACE &&
                    EGL14.eglMakeCurrent(dpy, surf, surf, ctx)
                ) {
                    out.put("vendor", GLES20.glGetString(GLES20.GL_VENDOR) ?: "")
                    out.put("renderer", GLES20.glGetString(GLES20.GL_RENDERER) ?: "")
                    out.put("version", GLES20.glGetString(GLES20.GL_VERSION) ?: "")
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching {
                if (dpy != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, surf)
                    if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx)
                    EGL14.eglTerminate(dpy)
                }
            }
        }
        return out
    }

    private fun inputDevices(ctx: Context): JSONArray {
        val out = JSONArray()
        val idm = ctx.getSystemService(Context.INPUT_SERVICE) as? InputManager ?: return out
        for (id in idm.inputDeviceIds) {
            val d = InputDevice.getDevice(id) ?: continue
            val j = JSONObject()
            j.put("id", d.id)
            j.put("name", d.name ?: "")
            j.put("descriptor", d.descriptor ?: "")
            j.put("sources", d.sources)
            j.put("sourcesHex", "0x" + d.sources.toString(16))
            j.put("sourceNames", JSONArray(sourceNames(d.sources)))
            j.put("vendorId", d.vendorId)
            j.put("productId", d.productId)
            j.put("keyboardType", d.keyboardType)
            j.put("controllerNumber", d.controllerNumber)
            runCatching { j.put("isExternal", d.isExternal) }
            runCatching { j.put("isVirtual", d.isVirtual) }
            runCatching { j.put("hasVibrator", d.vibrator?.hasVibrator() == true) }
            runCatching {
                val axes = JSONArray()
                d.motionRanges?.forEach { r ->
                    val axis = r.getAxis()
                    axes.put(
                        JSONObject()
                            .put("axis", axis)
                            .put("axisName", runCatching { MotionEvent.axisToString(axis) }.getOrDefault(axis.toString()))
                            .put("min", r.getMin().toDouble())
                            .put("max", r.getMax().toDouble())
                            .put("range", r.getRange().toDouble())
                            .put("flat", r.getFlat().toDouble())
                            .put("fuzz", r.getFuzz().toDouble())
                            .put("resolution", r.getResolution().toDouble())
                    )
                }
                j.put("motionRanges", axes)
            }
            out.put(j)
        }
        return out
    }

    private fun sourceNames(source: Int): List<String> {
        if (source == 0) return listOf("NONE")
        val out = ArrayList<String>(2)
        if (source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD) out += "GAMEPAD"
        if (source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK) out += "JOYSTICK"
        if (source and InputDevice.SOURCE_DPAD == InputDevice.SOURCE_DPAD) out += "DPAD"
        if (source and InputDevice.SOURCE_KEYBOARD == InputDevice.SOURCE_KEYBOARD) out += "KEYBOARD"
        if (source and InputDevice.SOURCE_TOUCHSCREEN == InputDevice.SOURCE_TOUCHSCREEN) out += "TOUCHSCREEN"
        if (source and InputDevice.SOURCE_MOUSE == InputDevice.SOURCE_MOUSE) out += "MOUSE"
        if (source and InputDevice.SOURCE_TOUCHPAD == InputDevice.SOURCE_TOUCHPAD) out += "TOUCHPAD"
        if (out.isEmpty()) out += "OTHER"
        return out
    }

    private fun hostPackages(ctx: Context): JSONArray {
        val out = JSONArray()
        val pm = ctx.packageManager
        fun add(label: String, id: String, packages: List<String>) {
            val arr = JSONArray()
            for (pkg in packages) {
                val item = JSONObject().put("package", pkg)
                val pi = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull()
                if (pi != null) {
                    item.put("installed", true)
                    item.put("versionName", pi.versionName ?: "")
                    item.put("versionCode", pi.longVersionCode)
                    item.put("firstInstallTime", iso(pi.firstInstallTime))
                    item.put("lastUpdateTime", iso(pi.lastUpdateTime))
                } else {
                    item.put("installed", false)
                }
                arr.put(item)
            }
            out.put(JSONObject().put("id", id).put("label", label).put("packages", arr))
        }
        for (h in Host.ALL) add(h.label, h.id, h.packages)
        add("DroidDeck", "droiddeck", listOf("com.droiddeck.launcher"))
        add(
            "Moonlight",
            "moonlight",
            listOf("com.limelight", "com.limelight.unofficialA", "com.limelight.qiin"),
        )
        return out
    }

    private fun collectDroidhand(ctx: Context): JSONObject {
        val o = JSONObject()
        val s = Store.state.value
        val pkg = ctx.packageName
        runCatching {
            val pi = ctx.packageManager.getPackageInfo(pkg, 0)
            val install = JSONObject()
                .put("packageName", pkg)
                .put("versionName", pi.versionName ?: "")
                .put("versionCode", pi.longVersionCode)
                .put("firstInstallTime", iso(pi.firstInstallTime))
                .put("lastUpdateTime", iso(pi.lastUpdateTime))
            runCatching {
                val src = ctx.packageManager.getInstallSourceInfo(pkg)
                install.put("installerPackage", src.installingPackageName ?: "")
            }
            o.put("install", install)
        }
        runCatching {
            o.put(
                "paths",
                JSONObject()
                    .put("sharedDir", SharedGames.DIR)
                    .put("filesDir", ctx.filesDir.absolutePath)
                    .put("externalFilesDir", ctx.getExternalFilesDir(null)?.absolutePath ?: "")
                    .put("logsDir", DiagLog.logsDir(ctx)?.absolutePath ?: ""),
            )
        }
        runCatching {
            val cfg = JSONObject()
            cfg.put("themeMode", s.themeMode)
            cfg.put("dark", s.dark)
            cfg.put("pureBlack", s.pureBlack)
            cfg.put("uiScale", s.uiScale.toDouble())
            cfg.put("fontScale", s.fontScale.toDouble())
            cfg.put("glassOn", s.glassOn)
            cfg.put("lockOnWake", s.lockOnWake)
            cfg.put("lockFadeMs", s.lockFadeMs)
            cfg.put("backShot", s.backShot)
            cfg.put("wallpaperKind", s.wallpaperKind)
            cfg.put("wallpaperScope", s.wallpaperScope)
            cfg.put("pureBlackWallpaper", s.pureBlackWallpaper)
            cfg.put("accentColor", s.accentColor)
            cfg.put("dockStyle", s.dockStyle)
            cfg.put("dockIconScheme", s.dockIconScheme)
            cfg.put("volHudEnabled", s.volHudEnabled)
            cfg.put("volHudPos", s.volHudPos)
            cfg.put("volHudScale", s.volHudScale)
            cfg.put("launchBgMode", s.launchBgMode)
            cfg.put("launchRadius", s.launchRadius)
            cfg.put("glassStrength", s.glassStrength)
            cfg.put("cardOpacity", s.cardOpacity)
            cfg.put("uiRadius", s.uiRadius)
            cfg.put("motionMode", s.motionMode)
            cfg.put("focusStyle", s.focusStyle)
            cfg.put("pageTransition", s.pageTransition)
            cfg.put("perfHud", s.perfHud)
            cfg.put("perfHudFollowTheme", s.perfHudFollowTheme)
            cfg.put("frameGenMode", s.frameGenMode)
            cfg.put("frameGenPreset", s.frameGenPreset)
            cfg.put("frameGenEngine", s.frameGenEngine)
            cfg.put("homeFx", s.homeFx)
            cfg.put("netCover", s.netCover)
            cfg.put("netIntro", s.netIntro)
            cfg.put("autoKillHost", s.autoKillHost)
            cfg.put("rootEnhance", s.rootEnhance)
            cfg.put("rootCount", s.roots.size)
            cfg.put("homePins", s.homePins.size)
            cfg.put("homeHidden", s.homeHidden.size)
            cfg.put("libHidden", s.libHidden.size)
            cfg.put("shortcutBindings", JSONObject(s.shortcutBindings))
            cfg.put("comboKeys1", JSONArray(s.comboKeys1))
            cfg.put("comboKeys2", JSONArray(s.comboKeys2))
            cfg.put("diagEnabled", s.diagEnabled)
            o.put("settings", cfg)
        }
        runCatching {
            o.put(
                "urls",
                JSONObject()
                    .put("updateUrl", s.updateUrl)
                    .put("coverBase", s.coverBase)
                    .put("remoteWakeUrl", s.remoteWakeUrl)
                    .put("storeUrlConfigured", s.storeUrl.isNotBlank()),
            )
        }
        runCatching {
            o.put(
                "diag",
                JSONObject()
                    .put("lastId", s.diagLastId)
                    .put("eventsPath", DiagLog.logsDir(ctx)?.let { File(it, "events.log").absolutePath } ?: ""),
            )
        }
        return o
    }

    private fun collectSelfcheck(ctx: Context): JSONObject {
        val checks = JSONArray()
        fun add(id: String, name: String, status: String, detail: String) {
            checks.put(JSONObject().put("id", id).put("name", name).put("status", status).put("detail", detail))
        }
        // 无障碍服务
        runCatching {
            val raw = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            val on = raw.split(':').any { it.startsWith(ctx.packageName) && it.contains("ScreenshotAccessibilityService") }
            add(
                "accessibility", "无障碍服务",
                if (on) "PASS" else "WARN",
                if (on) "ScreenshotAccessibilityService 已启用" else "未启用；双击 BACK 截图 / 音量接管 / 背键不可用",
            )
        }
        runCatching {
            val on = Settings.canDrawOverlays(ctx)
            add("overlay", "悬浮窗权限", if (on) "PASS" else "WARN", if (on) "已授权" else "未授权；启动遮罩 / HUD / 胶囊不可用")
        }
        runCatching {
            val on = if (Build.VERSION.SDK_INT >= 33) {
                ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            add("notification", "通知权限", if (on) "PASS" else "WARN", if (on) "已授权" else "未授权；下载/更新通知可能不显示")
        }
        runCatching {
            val rm = ctx.getSystemService(RoleManager::class.java)
            val held = runCatching { rm?.isRoleHeld(RoleManager.ROLE_HOME) == true }.getOrDefault(false)
            val homePkg = runCatching {
                val it = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                ctx.packageManager.resolveActivity(it, 0)?.activityInfo?.packageName ?: ""
            }.getOrDefault("")
            val ok = held || homePkg == ctx.packageName
            add(
                "default_home", "默认桌面", if (ok) "PASS" else "INFO",
                if (ok) "DroidHand 为默认桌面" else "当前默认桌面：${homePkg.ifEmpty { "未知" }}",
            )
        }
        runCatching {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val on = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
            add("battery_opt", "电池优化", if (on) "PASS" else "INFO", if (on) "已加入白名单" else "未加入白名单（可能被后台限制）")
        }
        runCatching {
            val envOk = Environment.isExternalStorageManager()
            add(
                "storage", "文件访问", if (envOk) "PASS" else "INFO",
                if (envOk) "已授予所有文件访问权限" else "未授予所有文件访问权限（共享目录写入可能受限）",
            )
        }
        runCatching {
            val d = File(SharedGames.DIR)
            val ok = d.isDirectory && d.canWrite()
            add("shared_dir", "DroidHand 共享目录", if (ok) "PASS" else "WARN", "${SharedGames.DIR} · ${if (ok) "可写" else "不存在或不可写"}")
        }
        runCatching {
            val status = RootEnhance.status.value
            val backend = RootEnhance.backendNow()
            val detail = when (status) {
                RootEnhance.Status.GRANTED -> "已启用：${RootEnhance.backendLabel()}（${backend.name}）"
                RootEnhance.Status.DISABLED -> "增强功能已关闭（基础模式）"
                RootEnhance.Status.DENIED -> "未检测到系统通道或 Root 授权（基础模式）"
                RootEnhance.Status.UNKNOWN -> "尚未检测授权方式"
            }
            val st = when (status) {
                RootEnhance.Status.GRANTED -> "PASS"
                RootEnhance.Status.DENIED -> "WARN"
                else -> "INFO"
            }
            val extra = buildString {
                if (File("/product/bin/xsu").exists()) append(" · /product/bin/xsu 存在")
                if (File("/system/bin/pservice").exists()) append(" · /system/bin/pservice 存在")
            }
            add("privilege", "增强功能后端", st, detail + extra)
        }
        runCatching {
            val hosts = Host.installed(ctx)
            val names = hosts.joinToString(" / ") { it.label }
            add("hosts", "已装宿主", if (hosts.isEmpty()) "WARN" else "PASS", if (hosts.isEmpty()) "未检测到 Peanuts / Banana / Eden" else names)
        }
        runCatching {
            val n = (ctx.getSystemService(Context.INPUT_SERVICE) as? InputManager)?.inputDeviceIds?.size ?: 0
            add("input_devices", "输入设备", if (n > 0) "PASS" else "WARN", "系统可见 $n 个输入设备")
        }
        runCatching {
            val s = Store.state.value
            val mode = when (s.frameGenMode) { 1 -> "补帧到 60"; 2 -> "2x"; else -> "关闭" }
            val engine = if (s.frameGenEngine == 1) "LSFG 4.0（GPU）" else "LSFG 3.1（NPU）"
            val hookPresent = File("/data/local/tmp/dhfg/h.so").exists()
            add(
                "frame_gen", "前端插帧", if (s.frameGenMode == 0) "OFF" else "INFO",
                "设置：$mode · $engine；/data/local/tmp/dhfg/h.so ${if (hookPresent) "存在" else "未检测到"}（以 Peanuts 游戏内实际表现为准）",
            )
        }
        runCatching {
            val s = Store.state.value
            add(
                "diag_log", "诊断日志", if (s.diagEnabled) "PASS" else "OFF",
                if (s.diagEnabled) "本地滚动记录按键/手势元数据（可关闭）" else "已关闭，不记录行为日志",
            )
        }
        runCatching {
            add(
                "capture", "本机采集", "PASS",
                "${checks.length()} 项数据 · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}",
            )
        }
        return JSONObject()
            .put("schema", SCHEMA)
            .put("capturedAt", iso(System.currentTimeMillis()))
            .put("checks", checks)
    }

    // ───────────────────────── 文本格式化（诊断页展示） ─────────────────────────

    private fun formatDevice(o: JSONObject): String {
        val sb = StringBuilder()
        fun line(s: String) { sb.append(s).append('\n') }
        line("【掌机】${o.optString("manufacturer")} ${o.optString("model")}")
        line("标识：device=${o.optString("device")} · product=${o.optString("product")} · board=${o.optString("board")} · hardware=${o.optString("hardware")}")
        line("系统：Android ${o.optString("androidRelease")}（SDK ${o.optInt("sdkInt")}）· 安全补丁 ${o.optString("securityPatch")}")
        val abis = o.optJSONArray("supportedAbis")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        line("ABI：${abis.joinToString(", ")}")
        line("SoC：${o.optString("socManufacturer")} ${o.optString("socModel")}")
        line("内核：${o.optString("kernel")} · SELinux：${o.optString("selinux").ifBlank { "未知" }}")
        line("构建指纹：${o.optString("fingerprint")}")
        line("内存：${o.optInt("ramTotalMb")} MB（可用 ${o.optInt("ramAvailMb")} MB）· CPU：${o.optInt("cpuCores")} 核")
        val freqs = o.optJSONArray("cpuMaxFreqKhz")
        if (freqs != null && freqs.length() > 0) {
            line("CPU 最高频：${(0 until freqs.length()).joinToString(" / ") { "${freqs.optLong(it) / 1000} MHz" }}")
        }
        val props = o.optJSONObject("props")
        if (props != null && props.length() > 0) {
            line("系统属性：" + props.keys().asSequence().joinToString(" · ") { "$it=${props.optString(it)}" })
        }
        val d = o.optJSONObject("display")
        if (d != null) {
            line("屏幕：${d.optInt("widthPx")}×${d.optInt("heightPx")} @ ${d.optInt("densityDpi")}dpi · ${fmtRate(d.optDouble("refreshRate", 0.0))}Hz")
            val modes = d.optJSONArray("modes")
            if (modes != null && modes.length() > 0) {
                val ms = (0 until modes.length()).map { i ->
                    val m = modes.optJSONObject(i)
                    "${m?.optInt("width")}×${m?.optInt("height")}@${fmtRate(m?.optDouble("refreshRate", 0.0) ?: 0.0)}"
                }.distinct()
                line("刷新率模式：" + ms.joinToString(" / "))
            }
            val hdr = d.optJSONArray("hdrTypes")
            if (hdr != null && hdr.length() > 0) {
                line("HDR：" + (0 until hdr.length()).joinToString(" / ") { hdr.optString(it) })
            }
        }
        val gpu = o.optJSONObject("gpu")
        if (gpu != null && gpu.length() > 0) {
            line("GPU：${gpu.optString("renderer")} · ${gpu.optString("vendor")} · ${gpu.optString("version")}")
        }
        val devs = o.optJSONArray("inputDevices")
        if (devs != null) {
            line("")
            line("【输入设备】${devs.length()} 个")
            for (i in 0 until devs.length()) {
                val dev = devs.optJSONObject(i) ?: continue
                val sn = dev.optJSONArray("sourceNames")?.let { a -> (0 until a.length()).joinToString("+") { a.optString(it) } } ?: ""
                line("▸ #${dev.optInt("id")} ${dev.optString("name")}")
                line("   sources=${sn} (${dev.optString("sourcesHex")}) · vendor=${dev.optInt("vendorId")} product=${dev.optInt("productId")} · kb=${dev.optInt("keyboardType")} · ctrl=${dev.optInt("controllerNumber")}")
                line("   振动=${dev.optBoolean("hasVibrator")} · 外接=${dev.optBoolean("isExternal")} · 虚拟=${dev.optBoolean("isVirtual")} · ${dev.optString("descriptor")}")
                val axes = dev.optJSONArray("motionRanges")
                if (axes != null && axes.length() > 0) {
                    val ax = (0 until axes.length()).map { j ->
                        val r = axes.optJSONObject(j)
                        "${r?.optString("axisName")?.removePrefix("AXIS_") ?: "?"}[${r?.optDouble("min", 0.0)}..${r?.optDouble("max", 0.0)}]"
                    }
                    line("   轴(${axes.length()})：${ax.joinToString(" ")}")
                }
            }
        }
        val hosts = o.optJSONArray("hosts")
        if (hosts != null) {
            line("")
            line("【宿主 / 相关应用】")
            for (i in 0 until hosts.length()) {
                val h = hosts.optJSONObject(i) ?: continue
                val pkgs = h.optJSONArray("packages")
                val parts = ArrayList<String>()
                if (pkgs != null) {
                    for (j in 0 until pkgs.length()) {
                        val p = pkgs.optJSONObject(j) ?: continue
                        if (p.optBoolean("installed")) {
                            parts += "${p.optString("package")} ${p.optString("versionName")} (${p.optLong("versionCode")})"
                        }
                    }
                }
                line("▸ ${h.optString("label")}：${if (parts.isEmpty()) "未安装" else parts.joinToString(" / ")}")
            }
        }
        return sb.toString().trimEnd()
    }

    private fun formatDroidhand(o: JSONObject): String {
        val sb = StringBuilder()
        fun line(s: String) { sb.append(s).append('\n') }
        val ins = o.optJSONObject("install")
        if (ins != null) {
            line("DroidHand ${ins.optString("versionName")}（${ins.optLong("versionCode")}）· ${ins.optString("packageName")}")
            line("首次安装：${ins.optString("firstInstallTime")} · 最近更新：${ins.optString("lastUpdateTime")}")
            if (ins.optString("installerPackage").isNotBlank()) line("安装来源：${ins.optString("installerPackage")}")
        }
        val paths = o.optJSONObject("paths")
        if (paths != null) {
            line("共享目录：${paths.optString("sharedDir")}")
            line("日志目录：${paths.optString("logsDir")}")
        }
        val urls = o.optJSONObject("urls")
        if (urls != null) {
            line("")
            line("【接口地址】")
            line("更新源：${urls.optString("updateUrl").ifBlank { "未配置" }}")
            line("封面源：${urls.optString("coverBase").ifBlank { "未配置" }}")
            line("远程唤醒：${urls.optString("remoteWakeUrl").ifBlank { "未配置" }}")
        }
        val cfg = o.optJSONObject("settings")
        if (cfg != null) {
            line("")
            line("【配置快照】（token 等敏感字段不打包）")
            line("主题：模式=${cfg.optInt("themeMode")} 深色=${cfg.optBoolean("dark")} 纯黑=${cfg.optBoolean("pureBlack")} 缩放=${cfg.optDouble("uiScale")}/${cfg.optDouble("fontScale")}")
            line("壁纸：kind=${cfg.optInt("wallpaperKind")} scope=${cfg.optInt("wallpaperScope")} 纯黑壁纸=${cfg.optBoolean("pureBlackWallpaper")}")
            line("按键：双击 BACK 截图=${cfg.optBoolean("backShot")} 快捷绑定=${cfg.optJSONObject("shortcutBindings")?.length() ?: 0} 组合键=${cfg.optJSONArray("comboKeys1")?.length() ?: 0}/${cfg.optJSONArray("comboKeys2")?.length() ?: 0}")
            line("声音与显示：音量 HUD=${cfg.optBoolean("volHudEnabled")} 启动遮罩模式=${cfg.optInt("launchBgMode")} 玻璃=${cfg.optBoolean("glassOn")} 动效=${cfg.optInt("motionMode")} 焦点=${cfg.optInt("focusStyle")} 转场=${cfg.optInt("pageTransition")}")
            line("性能：性能 HUD=${cfg.optBoolean("perfHud")}（跟随主题=${cfg.optBoolean("perfHudFollowTheme")}） · 插帧模式=${cfg.optInt("frameGenMode")} 引擎=${cfg.optInt("frameGenEngine")} 预设=${cfg.optInt("frameGenPreset")}")
            line("其他：增强功能=${cfg.optBoolean("rootEnhance")} 回前端结束宿主=${cfg.optBoolean("autoKillHost")} 联网封面=${cfg.optBoolean("netCover")} 联网简介=${cfg.optBoolean("netIntro")}")
            line("库：扫描目录=${cfg.optInt("rootCount")} 主页固定=${cfg.optInt("homePins")} 主页隐藏=${cfg.optInt("homeHidden")} 库隐藏=${cfg.optInt("libHidden")}")
        }
        val diag = o.optJSONObject("diag")
        if (diag != null && diag.optString("lastId").isNotBlank()) {
            line("")
            line("最近上传编号：${diag.optString("lastId")}")
        }
        return sb.toString().trimEnd()
    }

    private fun formatSelfcheck(o: JSONObject): String {
        val sb = StringBuilder()
        val checks = o.optJSONArray("checks") ?: return "暂无自检结果"
        for (i in 0 until checks.length()) {
            val c = checks.optJSONObject(i) ?: continue
            val st = c.optString("status")
            val mark = when (st) {
                "PASS" -> "✓ PASS"
                "WARN" -> "! WARN"
                "FAIL" -> "✗ FAIL"
                "OFF" -> "· OFF"
                else -> "· INFO"
            }
            sb.append("$mark  ${c.optString("name")}\n      ${c.optString("detail")}\n")
        }
        return sb.toString().trimEnd()
    }

    // ───────────────────────── 打包 + 上传 ─────────────────────────

    fun upload(ctx: Context, snap: Snapshot): UploadResult {
        val tmp = File(ctx.cacheDir, "diag-upload-${System.currentTimeMillis()}.zip")
        try {
            ZipOutputStream(FileOutputStream(tmp)).use { zos ->
                fun put(name: String, text: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(text.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                put("meta.json", snap.metaJson)
                put("device.json", snap.deviceJson)
                put("droidhand.json", snap.droidhandJson)
                put("selfcheck.json", snap.selfcheckJson)
                val events = buildString {
                    val old = DiagLog.readTail(ctx, "events.1.log", 64 * 1024)
                    if (old.isNotBlank()) append(old)
                    val cur = DiagLog.readTail(ctx, "events.log", 128 * 1024)
                    if (cur.isNotBlank()) append(cur)
                    if (isEmpty()) append("(no events)\n")
                }
                put("events.log", events.take(200 * 1024))
                val keys = DiagLog.readTail(ctx, "keys.log", 160 * 1024)
                if (keys.isNotBlank()) put("keys.log", keys)
                val scan = DiagLog.readTail(ctx, "scan.log", 160 * 1024)
                if (scan.isNotBlank()) put("scan.log", scan)
                put("logcat.txt", tryLogcat())
            }
            val bytes = tmp.readBytes()
            val err = postZip(bytes)
            if (err == null) {
                val id = parseResponseId(lastUploadBody) ?: ""
                tmp.delete()
                if (id.isBlank()) return UploadResult(false, null, "服务器未返回编号", saveOffline(ctx, tmp))
                Store.update { it.copy(diagLastId = id) }
                return UploadResult(true, id, null)
            }
            val saved = saveOffline(ctx, tmp)
            tmp.delete()
            return UploadResult(false, null, err, saved)
        } catch (e: Exception) {
            val saved = saveOffline(ctx, tmp)
            runCatching { tmp.delete() }
            return UploadResult(false, null, e.message?.take(80) ?: e.javaClass.simpleName, saved)
        }
    }

    @Volatile
    private var lastUploadBody: String = ""

    /** 返回 null 表示成功，否则返回错误文案。 */
    private fun postZip(bytes: ByteArray): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(UPLOAD_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 30_000
                doOutput = true
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/zip")
                setRequestProperty("X-DroidHand-Diag", "1")
                setRequestProperty("X-DroidHand-Diag-Schema", SCHEMA.toString())
                setRequestProperty("Connection", "close")
                setFixedLengthStreamingMode(bytes.size)
            }
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8).take(64 * 1024) }
                .orEmpty()
            lastUploadBody = body
            if (code in 200..299) {
                val jo = runCatching { JSONObject(body) }.getOrNull()
                if (jo?.optBoolean("ok", false) == true && jo.optString("id").isNotBlank()) null
                else "响应异常（HTTP $code）"
            } else {
                val err = runCatching { JSONObject(body).optString("error") }.getOrNull().orEmpty()
                "HTTP $code${if (err.isNotBlank()) "：$err" else ""}"
            }
        } catch (e: Exception) {
            "上传失败：${e.message?.take(60) ?: e.javaClass.simpleName}"
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun parseResponseId(body: String): String? =
        runCatching { JSONObject(body).optString("id").takeIf { it.isNotBlank() } }.getOrNull()

    private fun saveOffline(ctx: Context, tmp: File): String? {
        if (!tmp.isFile) return null
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val candidates = listOf(
            File(SharedGames.DIR, "logs"),
            File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "logs"),
        )
        for (d in candidates) {
            try {
                if (!d.isDirectory) d.mkdirs()
                if (d.isDirectory) {
                    val f = File(d, "diag-$stamp.zip")
                    tmp.copyTo(f, overwrite = true)
                    return f.absolutePath
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun tryLogcat(): String {
        return try {
            val p = ProcessBuilder(
                "logcat", "-d", "-t", "200", "-s", "DHKEY:I", "DHSCAN:I", "AndroidRuntime:E",
            ).redirectErrorStream(true).start()
            val done = p.waitFor(1500, TimeUnit.MILLISECONDS)
            if (!done) p.destroy()
            val out = p.inputStream.bufferedReader().use { it.readText() }
            out.take(128 * 1024).ifBlank { "(logcat 不可用或为空)\n" }
        } catch (e: Exception) {
            "(logcat 不可用: ${e.javaClass.simpleName})\n"
        }
    }

    // ───────────────────────── 小工具 ─────────────────────────

    private fun execOut(vararg cmd: String, timeoutMs: Long = 400): String = try {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!done) {
            p.destroy()
            ""
        } else {
            p.inputStream.bufferedReader().use { it.readText().trim().take(240) }
        }
    } catch (_: Throwable) {
        ""
    }

    private fun readFileText(path: String): String = try {
        val f = File(path)
        if (f.isFile && f.length() <= 4096) f.readText() else ""
    } catch (_: Throwable) {
        ""
    }

    private fun fmtRate(v: Double): String {
        if (v <= 0.0) return "0"
        return String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
    }

    private fun iso(ms: Long): String = try {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date(ms))
    } catch (_: Throwable) {
        ""
    }
}
