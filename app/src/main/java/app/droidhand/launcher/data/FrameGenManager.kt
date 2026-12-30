package app.droidhand.launcher.data

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Environment
import android.os.Process
import android.view.Display
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * 前端插帧（Peanuts 进程内 Vulkan hook + Hexagon NPU）。
 *
 * 启动 Peanuts 游戏前：
 *  - 把 hook 库 / libthorflow_skel.so / 着色器缓存 / Lossless.dll 放到 /data/local/tmp/dhfg；
 *  - 预生成 NPU 参数（按「插帧适配画面」预设选 flow 尺寸）；
 *  - 关闭 Peanuts 自带插帧（fg_choice=0）；
 *  - 设置 wrap.<pkg> 与 wrap.<pkg>:game 的 LD_PRELOAD 属性并 force-stop，随后正常启动游戏。
 * 全局开启插帧时，即使某游戏单独设为「关闭」也会预加载 hook（config 写 mult=1 透传），
 * 让局内快速设置可以随时热切换到 补帧到 60 / 2x；返回桌面 / 熄屏 / 关闭开关时清理 wrap 属性。
 */
object FrameGenManager {
    private const val TAG = "FrameGenManager"
    const val PEANUTS_PKG = "dev.nxnative.android.peanuts"
    private const val STAGE = "/data/local/tmp/dhfg"

    /** 用户自备的 Lossless.dll 候选路径（与启动准备时的查找顺序一致）。 */
    fun losslessCandidates(): List<File> = listOf(
        "/sdcard/DroidHand/Lossless.dll",
        File(Environment.getExternalStorageDirectory(), "DroidHand/Lossless.dll").absolutePath,
        "/sdcard/Download/Lossless.dll",
    ).distinctBy { File(it).absolutePath }.map { File(it) }

    /** 设置里「导入 Lossless.dll」的落盘位置：DroidHand/Lossless.dll。 */
    fun losslessTarget(): File =
        File(Environment.getExternalStorageDirectory(), "DroidHand/Lossless.dll")

    fun losslessFound(): File? = losslessCandidates().firstOrNull { it.isFile && it.length() > 0L }

    fun losslessStatusLabel(): String {
        val f = losslessFound() ?: return "未找到（点 A 导入）"
        val mb = f.length() / 1048576.0
        return if (mb >= 0.1) "已找到 · ${String.format(Locale.US, "%.1f", mb)} MB"
        else "已找到 · ${(f.length() / 1024)} KB"
    }

    /** 「插帧适配画面」预设：只改 flow 运动估算尺寸，不改游戏运行模式或画面分辨率。 */
    data class FlowPreset(val scale: Float, val flowW: Int, val flowH: Int)

    /** 顺序与设置里的档位一致：0 预设（默认）/ 1 720p 游戏 / 2 900p 游戏 / 3 1080p 游戏。 */
    private val PRESETS = listOf(
        FlowPreset(0.8f, 864, 1536),
        FlowPreset(0.6667f, 720, 1280),
        FlowPreset(0.8334f, 900, 1600),
        FlowPreset(1.0f, 1080, 1920),
    )
    const val PRESET_COUNT = 4
    const val DEFAULT_PRESET = 0

    internal fun presets(): List<FlowPreset> = PRESETS

    internal fun presetFor(index: Int): FlowPreset = PRESETS[index.coerceIn(0, PRESETS.lastIndex)]

    fun presetLabel(preset: Int): String = when (preset.coerceIn(0, PRESETS.lastIndex)) {
        1 -> "720p 游戏"
        2 -> "900p 游戏"
        3 -> "1080p 游戏"
        else -> "预设（默认）"
    }

    fun presetDesc(preset: Int): String = when (preset.coerceIn(0, PRESETS.lastIndex)) {
        1 -> "游戏内部以 720p 渲染时选它"
        2 -> "游戏内部以 900p 渲染时选它"
        3 -> "游戏内部以 1080p 渲染时选它"
        else -> "平衡性能与画质（默认，不确定选它）"
    }

    /** 生效预设：该游戏的单独覆盖优先，缺省跟随全局。 */
    fun resolvePreset(s: Settings, gameKey: String?): Int {
        val override = gameKey?.let { s.frameGenPresetByGame[it]?.trim()?.toIntOrNull() }
        return (override ?: s.frameGenPreset).coerceIn(0, PRESETS.lastIndex)
    }

    const val MODE_OFF = 0
    const val MODE_TARGET = 1
    const val MODE_FIXED = 2

    fun modeLabel(mode: Int): String = when (mode.coerceIn(0, 2)) {
        1 -> "补帧到 60"
        2 -> "2x"
        else -> "关闭"
    }

    /** 该游戏的插帧模式覆盖（null = 跟随全局）。 */
    fun modeOverride(s: Settings, gameKey: String?): Int? =
        gameKey?.let { s.frameGenModeByGame[it]?.trim()?.toIntOrNull() }?.takeIf { it in 0..2 }

    /** 生效插帧模式：游戏覆盖优先，缺省跟随全局。 */
    fun resolveMode(s: Settings, gameKey: String?): Int =
        modeOverride(s, gameKey) ?: s.frameGenMode.coerceIn(0, 2)

    /** 管理栏显示：覆盖值，或「跟随全局（当前全局模式）」。 */
    fun modeOverrideLabel(s: Settings, gameKey: String?): String =
        modeOverride(s, gameKey)?.let { modeLabel(it) } ?: "跟随全局（${modeLabel(s.frameGenMode)}）"

    /** 插帧引擎：0 = LSFG 3.1（NPU + GPU）/ 1 = LSFG 4.0（GPU）。 */
    const val ENGINE_LSFG3 = 0
    const val ENGINE_LSFG4 = 1
    const val ENGINE_COUNT = 2

    fun engineLabel(engine: Int): String = when (engine.coerceIn(0, ENGINE_COUNT - 1)) {
        ENGINE_LSFG4 -> "LSFG 4.0（GPU）"
        else -> "LSFG 3.1（NPU）"
    }

    fun engineDesc(engine: Int): String = when (engine.coerceIn(0, ENGINE_COUNT - 1)) {
        ENGINE_LSFG4 -> "GPU 全流程；块状色块更少，但画面更软、帧率更低、更费电；需 Lossless.dll 支持 LSFG4，不支持时自动退回 3.1；4.0 下画面预设固定为最低档"
        else -> "Hexagon NPU 算运动、GPU 生成；帧率更高、画面更锐（默认）"
    }

    /** 该游戏的插帧引擎覆盖（null = 跟随全局）。 */
    fun engineOverride(s: Settings, gameKey: String?): Int? =
        gameKey?.let { s.frameGenEngineByGame[it]?.trim()?.toIntOrNull() }
            ?.takeIf { it in 0 until ENGINE_COUNT }

    /** 生效插帧引擎：游戏覆盖优先，缺省跟随全局。 */
    fun resolveEngine(s: Settings, gameKey: String?): Int =
        engineOverride(s, gameKey) ?: s.frameGenEngine.coerceIn(0, ENGINE_COUNT - 1)

    /** 管理栏显示：覆盖值，或「跟随全局（当前全局引擎）」。 */
    fun engineOverrideLabel(s: Settings, gameKey: String?): String =
        engineOverride(s, gameKey)?.let { engineLabel(it) }
            ?: "跟随全局（${engineLabel(s.frameGenEngine)}）"

    internal fun configFor(mode: Int, preset: Int, engine: Int = ENGINE_LSFG3, refreshHz: Float? = null): String {
        val flow = String.format(Locale.US, "flow=%.4f\n", presetFor(preset).scale)
        val model = if (engine == ENGINE_LSFG4) 4 else 3
        val refresh = refreshHz?.let { String.format(Locale.US, "refresh=%.2f\n", it) } ?: ""
        val modeLine = when (mode) {
            1 -> "mode=target\ntarget=$TARGET_FPS\n"
            0 -> "mode=fixed\nmult=1\n"
            else -> "mode=fixed\nmult=2\n"
        }
        return modeLine + flow + "model=$model\n" + refresh
    }

    /** 当前默认显示屏刷新率（Hz）；拿不到时退回 120。 */
    private fun refreshRateHz(ctx: Context): Float = runCatching {
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val d = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val hz = d?.refreshRate ?: 0f
        if (hz in 30f..240f) hz else 120f
    }.getOrDefault(120f)

    // ---- Peanuts 自带插帧开关备份/恢复 --------------------------------------
    private const val PEANUTS_FG_BACKUP = "peanuts_fg_backup"

    private fun fgIntRegex(name: String) =
        Regex("""<int\s+name="${Regex.escape(name)}"\s+value="([^"]*)"\s*/>""")

    private fun loadPeanutsFgBackup(c: Context): MutableMap<String, String?> {
        val raw = prefs(c).getString(PEANUTS_FG_BACKUP, null) ?: return LinkedHashMap()
        return try {
            val o = JSONObject(raw)
            val out = LinkedHashMap<String, String?>()
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                out[k] = if (o.isNull(k)) null else o.optString(k)
            }
            out
        } catch (_: Throwable) {
            LinkedHashMap()
        }
    }

    private fun savePeanutsFgBackup(c: Context, m: Map<String, String?>) {
        if (m.isEmpty()) {
            prefs(c).edit().remove(PEANUTS_FG_BACKUP).commit()
            return
        }
        val o = JSONObject()
        for ((k, v) in m) o.put(k, v ?: JSONObject.NULL)
        prefs(c).edit().putString(PEANUTS_FG_BACKUP, o.toString()).commit()
    }

    /** 开发调试：/sdcard/DroidHand/fg_tuning.conf 里的白名单键值会追加到注入 config（正式版不依赖）。 */
    private const val TUNING_FILE = "/sdcard/DroidHand/fg_tuning.conf"
    private val TUNING_ALLOWED = setOf("hud", "backend", "model")

    private fun tuningSuffix(): String {
        val txt = root("cat ${shq(TUNING_FILE)} 2>/dev/null", 2_000L)?.trim().orEmpty()
        if (txt.isEmpty()) return ""
        val lines = txt.lineSequence().map { it.trim() }.filter { l ->
            val k = l.substringBefore('=').trim()
            k in TUNING_ALLOWED && l.contains('=') && l.length <= 64 &&
                l.all { it.isLetterOrDigit() || it == '=' || it == '_' || it == '.' || it == '-' }
        }.toList()
        if (lines.isEmpty()) return ""
        KeyLog.write("fg tuning: ${lines.joinToString(",")}")
        return lines.joinToString("\n", postfix = "\n")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active
    @Volatile private var multiplier = 2
    @Volatile private var prepared = false
    @Volatile private var appCtx: Context? = null
    @Volatile private var lastGameKey: String? = null
    @Volatile private var lastEffectivePreset = 0
    @Volatile private var lastRefreshHz = 120f
    @Volatile private var lastPresetKnown = false
    @Volatile private var sessionActive = false
    /** 每次 prepare / 清理会话的代号：旧 stop 的异步清理不能清掉后一次 prepare 新设的 wrap。 */
    @Volatile private var sessionGen = 0L
    private val lock = Any()
    private const val PREFS = "droidhand_fg_session"
    private const val STATS = "$STAGE/stats"
    private const val CONFIG_FILE = "config"
    private const val TARGET_FPS = 60

    fun supports(packages: List<String>): Boolean = packages.any { it == PEANUTS_PKG }

    private fun shq(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    private fun root(cmd: String, timeout: Long = 8_000L): String? =
        runCatching { RootEnhance.suOut(cmd, timeout) }.getOrNull()

    private fun File.readTextOrNull(): String? = runCatching { if (isFile) readText() else null }.getOrNull()

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun isActive(c: Context): Boolean {
        if (_active.value) return true
        val p = prefs(c)
        if (!p.getBoolean("active", false)) return false
        val since = p.getLong("since", 0L)
        val age = System.currentTimeMillis() - since
        return since > 0L && age in 0..(12L * 3600_000L)
    }

    private data class HostStats(val real: Float, val gen: Float)

    private fun readStats(): HostStats? {
        val f = File(STATS)
        if (!f.isFile) return null
        val age = System.currentTimeMillis() - f.lastModified()
        if (age !in 0..4_000L) return null
        val txt = f.readTextOrNull() ?: return null
        val real = Regex("""real=([0-9]+(?:\.[0-9]+)?)""").find(txt)?.groupValues?.get(1)?.toFloatOrNull()
            ?: return null
        val gen = Regex("""gen=([0-9]+(?:\.[0-9]+)?)""").find(txt)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
        return HostStats(real, gen)
    }

    /** 启动前在 IO 线程调用。返回是否已准备好注入。 */
    /** 是否需要在本次启动预加载 hook：当前生效模式开启，或全局开启（游戏单独设了关闭也要预加载以便局内热切回开启）。 */
    fun shouldPrepare(packages: List<String>, gameKey: String?, s: Settings = Store.state.value): Boolean {
        if (!supports(packages)) return false
        return resolveMode(s, gameKey) != 0 || s.frameGenMode.coerceIn(0, 2) != 0
    }

    fun prepareForLaunch(ctx: Context, packages: List<String>, titleId: String?, gameKey: String? = null): Boolean {
        val s = Store.state.value
        val mode = resolveMode(s, gameKey)
        val engine = resolveEngine(s, gameKey)
        if (!supports(packages)) return false
        if (!shouldPrepare(packages, gameKey, s)) return false
        if (!RootEnhance.active()) {
            if (mode != 0) KeyLog.write("fg skip: enhanced mode not active")
            return false
        }
        val app = ctx.applicationContext
        appCtx = app
        synchronized(lock) {
            sessionGen += 1
            // 先清掉上次可能残留的 wrap / 恢复上次改过的 Peanuts prefs：本次若在设置 wrap 前失败，
            // 也不会让旧注入配置继续生效。
            clearWrapPropsLocked()
            restorePeanutsHostFrameGen(app)
            try {
                val work = File(app.filesDir, "dhfg").apply { mkdirs() }
                val hookLocal = File(work, "h.so")
                val skelLocal = File(work, "libthorflow_skel.so")
                val dll = File(work, "Lossless.dll")
                val cache = File(work, "shaders.cache")
                val stampFile = File(work, "dll.stamp")
                val configLocal = File(work, CONFIG_FILE)

                val hookSrc = File(app.applicationInfo.nativeLibraryDir, "libdh_fghook.so")
                if (!hookSrc.isFile) {
                    KeyLog.write("fg hook missing: ${hookSrc.absolutePath}")
                    return false
                }
                hookSrc.copyTo(hookLocal, overwrite = true)
                app.assets.open("framegen/libthorflow_skel.so").use { input ->
                    skelLocal.outputStream().use { input.copyTo(it) }
                }

                val dllCandidates = listOf(
                    "/sdcard/DroidHand/Lossless.dll",
                    "/storage/emulated/0/DroidHand/Lossless.dll",
                    "/sdcard/Download/Lossless.dll",
                )
                val found = dllCandidates.firstOrNull { path ->
                    root("[ -f ${shq(path)} ] && echo Y", 3_000L)?.trim() == "Y"
                }
                if (found != null) {
                    val my = Process.myUid()
                    root(
                        "cp ${shq(found)} ${shq(dll.absolutePath)} && " +
                            "chown $my:$my ${shq(dll.absolutePath)} && chmod 600 ${shq(dll.absolutePath)}",
                        8_000L,
                    )
                }
                if (!dll.isFile) {
                    KeyLog.write("fg Lossless.dll missing (put it in DroidHand/Lossless.dll)")
                    return false
                }
                val stamp = "${dll.length()}:${dll.lastModified()}"
                if (!cache.isFile || stampFile.readTextOrNull() != stamp) {
                    val rc = runCatching {
                        FrameGenNative.nativeBuildCache(dll.absolutePath, cache.absolutePath, true)
                    }.getOrDefault(-1)
                    if (rc != 0 || !cache.isFile) {
                        KeyLog.write("fg cache build fail rc=$rc")
                        return false
                    }
                    stampFile.writeText(stamp)
                }

                root(
                    "mkdir -p ${shq("$STAGE/npu/params")} && " +
                        "chmod 755 ${shq(STAGE)} ${shq("$STAGE/npu")} && " +
                        "chmod 777 ${shq("$STAGE/npu/params")} && " +
                        "chmod 777 ${shq("$STAGE/npu/params")} && " +
                        "find ${shq("$STAGE/npu/params")} -mindepth 1 -type d -exec chmod 777 {} + && " +
                        "find ${shq("$STAGE/npu/params")} -type f -exec chmod 644 {} + && " +
                        "rm -f ${shq(STATS)} && touch ${shq(STATS)} && chmod 666 ${shq(STATS)}",
                    5_000L,
                )
                // 先停掉可能还占着 DSP VTCM 的旧 Peanuts 进程，NPU 参数 selftest 才能拿到 VTCM。
                root("am force-stop $PEANUTS_PKG", 5_000L)
                Thread.sleep(250)
                var preset = resolvePreset(s, gameKey)
                var flow = presetFor(preset)
                val tuning = tuningSuffix()
                val refreshHz = refreshRateHz(app)
                configLocal.writeText(configFor(mode, preset, engine, refreshHz) + tuning)
                root(
                    "cp ${shq(hookLocal.absolutePath)} ${shq("$STAGE/h.so")} && " +
                        "cp ${shq(skelLocal.absolutePath)} ${shq("$STAGE/npu/libthorflow_skel.so")} && " +
                        "cp ${shq(dll.absolutePath)} ${shq("$STAGE/Lossless.dll")} && " +
                        "cp ${shq(cache.absolutePath)} ${shq("$STAGE/shaders.cache")} && " +
                        "cp ${shq(configLocal.absolutePath)} ${shq("$STAGE/config")} && " +
                        "chmod 644 ${shq("$STAGE/h.so")} ${shq("$STAGE/npu/libthorflow_skel.so")} " +
                        "${shq("$STAGE/Lossless.dll")} ${shq("$STAGE/shaders.cache")} ${shq("$STAGE/config")} && " +
                        "chcon u:object_r:apk_data_file:s0 ${shq("$STAGE/h.so")}",
                    8_000L,
                )
                // LSFG 4 只有 DLL/cache 真的带 LSFG4 着色器时才会走 GPU 链；否则 hook 会自动退回
                // 3.1 + NPU，这时必须按 3.1 流程预生成 NPU 参数，不能在 Peanuts 启动时现算。
                val lsfg4Ready = engine == ENGINE_LSFG4 && runCatching {
                    FrameGenNative.nativeCacheHasLsfg4(cache.absolutePath)
                }.getOrDefault(false)
                if (lsfg4Ready) {
                    KeyLog.write("fg engine=LSFG4 (GPU) preset=$preset flow=${flow.flowW}x${flow.flowH}, skip NPU prepare")
                    // 仍准备 NPU 参数：局内从 4.0 切回 3.1 时直接可用。
                    val liveNpuRc = runCatching {
                        FrameGenNative.nativePrepareNpu(
                            "$STAGE/npu", "$STAGE/npu/params", "$STAGE/Lossless.dll", flow.flowW, flow.flowH,
                        )
                    }.getOrDefault(-1)
                    KeyLog.write("fg npu prepare for live switch rc=$liveNpuRc preset=$preset flow=${flow.flowW}x${flow.flowH}")
                } else {
                    if (engine == ENGINE_LSFG4) {
                        KeyLog.write("fg engine=LSFG4 requested but cache has no LSFG4 shaders; preparing 3.1 NPU fallback")
                    }
                    var npuRc = runCatching {
                        FrameGenNative.nativePrepareNpu(
                            "$STAGE/npu", "$STAGE/npu/params", "$STAGE/Lossless.dll", flow.flowW, flow.flowH,
                        )
                    }.getOrDefault(-1)
                    if (npuRc != 0 && preset != DEFAULT_PRESET) {
                        KeyLog.write("fg npu preset=$preset flow=${flow.flowW}x${flow.flowH} rc=$npuRc, fallback to preset=$DEFAULT_PRESET")
                        preset = DEFAULT_PRESET
                        flow = presetFor(preset)
                        configLocal.writeText(configFor(mode, preset, engine, refreshHz) + tuning)
                        root(
                            "cp ${shq(configLocal.absolutePath)} ${shq("$STAGE/config")} && " +
                                "chmod 644 ${shq("$STAGE/config")}",
                            5_000L,
                        )
                        npuRc = runCatching {
                            FrameGenNative.nativePrepareNpu(
                                "$STAGE/npu", "$STAGE/npu/params", "$STAGE/Lossless.dll", flow.flowW, flow.flowH,
                            )
                        }.getOrDefault(-1)
                    }
                    KeyLog.write("fg npu prepare rc=$npuRc preset=$preset flow=${flow.flowW}x${flow.flowH}")
                }
                // 参数目录保持对 DroidHand 可写、对 Peanuts 可读（不把属主改成宿主 uid）。
                root(
                    "chmod 777 ${shq("$STAGE/npu/params")} && " +
                        "find ${shq("$STAGE/npu/params")} -mindepth 1 -type d -exec chmod 777 {} + && " +
                        "find ${shq("$STAGE/npu/params")} -type f -exec chmod 644 {} +",
                    5_000L,
                )

                disablePeanutsHostFrameGen(app, titleId)

                val wrapVal = "LD_PRELOAD=$STAGE/h.so DH_FG_DIR=$STAGE"
                root(
                    "setprop wrap.$PEANUTS_PKG ${shq(wrapVal)}; " +
                        "setprop wrap.$PEANUTS_PKG:game ${shq(wrapVal)}; " +
                        "am force-stop $PEANUTS_PKG",
                    8_000L,
                )
                prepared = true
                lastGameKey = gameKey
                lastEffectivePreset = preset
                lastRefreshHz = refreshHz
                lastPresetKnown = true
                sessionActive = true
                KeyLog.write("fg prepared mode=$mode preset=$preset engine=$engine flow=${flow.flowW}x${flow.flowH}")
                return true
            } catch (t: Throwable) {
                KeyLog.write("fg prepare error: ${t.message}")
                return false
            }
        }
    }

    /** 当前活跃的 Peanuts 游戏 key（即使该游戏帧生成设为关闭也算，便于快速设置显示/保存游戏单独设置）。 */
    fun activeGameKey(ctx: Context? = null): String? {
        if (sessionActive) return lastGameKey
        val c = ctx?.applicationContext ?: appCtx ?: return null
        val p = prefs(c)
        if (!p.getBoolean("active", false)) return null
        return p.getString("game", null)
    }

    /** 当前是否有可热更新的活跃帧生成会话（hook 已加载；进程重建后按 prefs + 启动时 hook 记录恢复）。 */
    fun canLiveUpdate(ctx: Context? = null): Boolean {
        if (prepared) return true
        val c = ctx?.applicationContext ?: appCtx ?: return false
        val p = prefs(c)
        return p.getBoolean("active", false) && p.getBoolean("hook", false)
    }

    fun currentMode(s: Settings, ctx: Context? = null): Int = resolveMode(s, activeGameKey(ctx))

    fun currentEngine(s: Settings, ctx: Context? = null): Int = resolveEngine(s, activeGameKey(ctx))

    /** 局内热更新 config：快速设置/设置页切换模式或引擎时改 /data/local/tmp/dhfg/config，hook 会热重载。 */
    /** 从现有 /data/local/tmp/dhfg/config 找回 flow 预设与刷新率（进程被重建后恢复用）。 */
    private fun recoverPresetFromConfig() {
        val txt = root("cat ${shq("$STAGE/config")}", 2_000L) ?: return
        txt.lineSequence().firstOrNull { it.startsWith("flow=") }
            ?.substringAfter("=")?.trim()?.toFloatOrNull()?.let { flow ->
            if (flow > 0f) {
                val best = PRESETS.indices.minByOrNull { kotlin.math.abs(PRESETS[it].scale - flow) }
                if (best != null) lastEffectivePreset = best
            }
        }
        txt.lineSequence().firstOrNull { it.startsWith("refresh=") }
            ?.substringAfter("=")?.trim()?.toFloatOrNull()?.let { hz ->
            if (hz in 30f..240f) lastRefreshHz = hz
        }
        lastPresetKnown = true
    }

    fun applyLiveConfig(ctx: Context) {
        val app = ctx.applicationContext
        val hp = prefs(app)
        val hookLoaded = prepared || (hp.getBoolean("active", false) && hp.getBoolean("hook", false))
        if (!hookLoaded) return
        try {
            val s = Store.state.value
            val key = lastGameKey ?: hp.getString("game", null)
            if (!key.isNullOrBlank()) lastGameKey = key
            val mode = resolveMode(s, key)
            val engine = resolveEngine(s, key)
            if (!lastPresetKnown) recoverPresetFromConfig()
            val preset = lastEffectivePreset
            val cfg = configFor(mode, preset, engine, lastRefreshHz) + tuningSuffix()
            val local = File(app.filesDir, "dhfg").apply { mkdirs() }.let { File(it, CONFIG_FILE) }
            local.writeText(cfg)
            val out = root(
                "cp ${shq(local.absolutePath)} ${shq("$STAGE/config")} && chmod 644 ${shq("$STAGE/config")}",
                5_000L,
            )
            if (out != null) {
                multiplier = mode
                _active.value = mode != 0
            }
            KeyLog.write("fg live config mode=$mode engine=$engine preset=$preset key=$key ok=${out != null}")
        } catch (t: Throwable) {
            KeyLog.write("fg live config error: ${t.message}")
        }
    }

    /** 游戏启动成功后调用，让 HUD 显示「真实→总帧」。 */
    fun onGameLaunched(
        ctx: Context,
        packages: List<String>,
        titleId: String? = null,
        resumed: Boolean = false,
        gameKey: String? = null,
        /** 继续游戏时重新探测到的 hook 存活状态；null = 沿用 prepareForLaunch 的结果。 */
        hookAlive: Boolean? = null,
    ) {
        if (!supports(packages)) return
        // Peanuts 游戏会话：即使该游戏帧生成为「关闭」也记录当前游戏，
        // 快速设置才能显示/保存该游戏的单独设置；hook 已加载时局内切换立即生效。
        sessionActive = true
        if (!gameKey.isNullOrBlank()) lastGameKey = gameKey
        if (hookAlive != null) prepared = hookAlive
        val key = lastGameKey
        val mode = resolveMode(Store.state.value, key)
        multiplier = mode
        appCtx = ctx.applicationContext
        _active.value = prepared || mode != 0
        prefs(ctx).edit()
            .putBoolean("active", true)
            .putBoolean("hook", prepared)
            .putString("game", key)
            .putLong("since", System.currentTimeMillis())
            .putInt("mult", multiplier)
            .commit()
        KeyLog.write("fg active mult=$multiplier mode=$mode hook=$prepared resumed=$resumed key=$key")
    }

    private fun clearWrapPropsLocked(): Boolean = runCatching {
        RootEnhance.suOut(
            "setprop wrap.$PEANUTS_PKG ''; setprop wrap.$PEANUTS_PKG:game ''",
            4_000L,
        ) != null
    }.getOrDefault(false)

    private fun resetActiveState(c: Context?): Pair<Boolean, Long> {
        val p = c?.let { prefs(it) }
        val persisted = p?.getBoolean("active", false) ?: false
        val was = _active.value || prepared || persisted
        val gen = sessionGen
        _active.value = false
        prepared = false
        sessionActive = false
        lastGameKey = null
        if (p != null) {
            p.edit()
                .putBoolean("active", false)
                .putBoolean("hook", false)
                .remove("game")
                .commit()
        }
        return was to gen
    }

    /** 返回桌面 / 熄屏 / 取消启动 / 关闭开关：清理 wrap 属性与活跃状态。 */
    fun stop(reason: String, ctx: Context? = null) {
        val c = ctx?.applicationContext ?: appCtx
        val (was, gen) = resetActiveState(c)
        val backupPending = c != null && loadPeanutsFgBackup(c).isNotEmpty()
        if (!was && !backupPending) return
        KeyLog.write("fg stop reason=$reason")
        scope.launch {
            runCatching {
                synchronized(lock) {
                    // 若期间已经开始了新的 prepare/active 会话，旧清理不能覆盖新 wrap。
                    if (sessionGen == gen && !prepared && !_active.value) {
                        clearWrapPropsLocked()
                        if (c != null) restorePeanutsHostFrameGen(c)
                    }
                }
            }
        }
    }

    /**
     * 同步清理版本：给「关闭增强功能」这类必须先清 wrap、再禁用特权后端的入口用（调用方需在 IO 线程）。
     * 返回值表示 wrap / Peanuts prefs 是否已清理（或没有需要清理的会话）。
     */
    fun stopBlocking(reason: String, ctx: Context? = null): Boolean {
        val c = ctx?.applicationContext ?: appCtx
        val (was, gen) = resetActiveState(c)
        KeyLog.write("fg stop reason=$reason blocking=$was")
        return synchronized(lock) {
            if (sessionGen != gen || prepared || _active.value) true
            else {
                val wrapOk = clearWrapPropsLocked()
                val prefsOk = c == null || restorePeanutsHostFrameGen(c)
                wrapOk && prefsOk
            }
        }
    }

    /** 启动器进程启动时清理可能残留的 wrap 属性与 Peanuts prefs（上次异常退出等）。 */
    fun clearStaleWrap(ctx: Context? = null) {
        val c = ctx?.applicationContext ?: appCtx
        synchronized(lock) {
            if (!prepared && !_active.value) {
                clearWrapPropsLocked()
                if (c != null) restorePeanutsHostFrameGen(c)
            }
        }
    }

    fun decorateHud(ctx: Context, snap: PerfSnapshot): PerfSnapshot {
        val c = ctx.applicationContext
        if (!canLiveUpdate(c)) return snap
        val stats = readStats() ?: return snap
        // 没有实际生成帧（例如补帧到 60 时源本身已 60fps）不要显示真实→总帧。
        if (stats.gen < 0.5f) return snap
        val real = Math.round(stats.real).coerceAtLeast(0)
        val total = Math.round(stats.real + stats.gen)
        if (total - real < 2) return snap
        return snap.copy(fps = "$real→$total")
    }

    /**
     * 「继续游戏」把宿主任务提到前台后调用（IO 线程）：若原进程仍带着 hook 在渲染，
     * hook 会在约 0.5s 内刷新 stats 文件；如果任务只是重新拉起的无 hook 进程，stats 不会更新。
     */
    fun hookRenderingAfterResume(waitMs: Long = 2_000L): Boolean {
        val f = File(STATS)
        val before = if (f.isFile) f.lastModified() else 0L
        val deadline = System.currentTimeMillis() + waitMs
        while (System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(150L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
            if (f.isFile) {
                val after = f.lastModified()
                if (after > before || (before == 0L && after > 0L)) return true
            }
        }
        // 游戏退后台可能暂停渲染（stats 不刷新），但 hook 仍在进程里：查 /proc/<pid>/maps，
        // 避免「继续游戏」把还在运行的游戏误判成无 hook 而结束重启。
        return runCatching {
            val out = root(
                "grep -q dhfg/h.so /proc/\$(pidof $PEANUTS_PKG:game)/maps&&echo Y",
                2_000L,
            )
            out?.trim() == "Y"
        }.getOrDefault(false)
    }

    private fun disablePeanutsHostFrameGen(app: Context, titleId: String?) {
        val uid = runCatching {
            app.packageManager.getApplicationInfo(PEANUTS_PKG, 0).uid
        }.getOrNull() ?: return
        val path = "/data/data/$PEANUTS_PKG/shared_prefs/launcher.xml"
        // 每次用独立临时文件，进程在 cp 后被杀留下的旧 tmp 不会被下一次误读。
        val tmp = File(app.cacheDir, "peanuts_launcher_${System.nanoTime()}.xml")
        try {
            root(
                "cp ${shq(path)} ${shq(tmp.absolutePath)} 2>/dev/null; " +
                    "chown ${Process.myUid()}:${Process.myUid()} ${shq(tmp.absolutePath)} 2>/dev/null; " +
                    "chmod 600 ${shq(tmp.absolutePath)} 2>/dev/null",
                5_000L,
            )
            val cur = tmp.readTextOrNull() ?: return
            val names = ArrayList<String>().apply {
                add("fg_choice")
                titleId?.trim()?.takeIf { it.isNotEmpty() }?.let { tid ->
                    add("fg_choice@$tid")
                    if (tid.uppercase() != tid) add("fg_choice@${tid.uppercase()}")
                }
            }.distinct()
            // 第一次改之前记下原值（含“原本没有这个键”）；多次启动同一/不同游戏时保留最早的原值。
            val backup = loadPeanutsFgBackup(app)
            var added = false
            for (name in names) {
                if (backup.containsKey(name)) continue
                backup[name] = fgIntRegex(name).find(cur)?.groupValues?.get(1)
                added = true
            }
            if (added) savePeanutsFgBackup(app, backup)

            var xml = cur
            fun setInt(name: String, value: Int) {
                val re = fgIntRegex(name)
                xml = if (re.containsMatchIn(xml)) {
                    re.replace(xml, """<int name="$name" value="$value" />""")
                } else if (xml.contains("</map>")) {
                    xml.replace("</map>", """    <int name="$name" value="$value" />
</map>""")
                } else xml
            }
            for (name in names) setInt(name, 0)
            tmp.writeText(xml)
            root(
                "cp ${shq(tmp.absolutePath)} ${shq(path)} && chown $uid:$uid ${shq(path)} && chmod 660 ${shq(path)}",
                5_000L,
            )
        } finally {
            tmp.delete()
        }
    }

    /** 把 disablePeanutsHostFrameGen 改过的 Peanuts prefs 恢复为原值。 */
    private fun restorePeanutsHostFrameGen(app: Context): Boolean {
        val backup = loadPeanutsFgBackup(app)
        if (backup.isEmpty()) return true
        val uid = runCatching {
            app.packageManager.getApplicationInfo(PEANUTS_PKG, 0).uid
        }.getOrNull() ?: run {
            savePeanutsFgBackup(app, emptyMap())
            return true
        }
        val path = "/data/data/$PEANUTS_PKG/shared_prefs/launcher.xml"
        val tmp = File(app.cacheDir, "peanuts_restore_${System.nanoTime()}.xml")
        return try {
            root(
                "cp ${shq(path)} ${shq(tmp.absolutePath)} 2>/dev/null; " +
                    "chown ${Process.myUid()}:${Process.myUid()} ${shq(tmp.absolutePath)} 2>/dev/null; " +
                    "chmod 600 ${shq(tmp.absolutePath)} 2>/dev/null",
                5_000L,
            )
            val cur = tmp.readTextOrNull() ?: return false
            var xml = cur
            for ((name, orig) in backup) {
                val re = Regex("""<int\s+name="${Regex.escape(name)}"\s+value="[^"]*"\s*/>[ \t]*\r?\n?""")
                xml = if (orig == null) {
                    re.replace(xml, "")
                } else {
                    val single = fgIntRegex(name)
                    if (single.containsMatchIn(xml)) {
                        single.replace(xml, """<int name="$name" value="$orig" />""")
                    } else if (xml.contains("</map>")) {
                        xml.replace("</map>", """    <int name="$name" value="$orig" />
</map>""")
                    } else xml
                }
            }
            tmp.writeText(xml)
            val ok = root(
                "cp ${shq(tmp.absolutePath)} ${shq(path)} && chown $uid:$uid ${shq(path)} && chmod 660 ${shq(path)}",
                5_000L,
            ) != null
            if (ok) savePeanutsFgBackup(app, emptyMap())
            ok
        } catch (_: Throwable) {
            false
        } finally {
            tmp.delete()
        }
    }
}
