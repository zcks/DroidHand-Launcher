package app.droidhand.launcher.ui

import android.content.Context
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.ThemeMode
import app.droidhand.launcher.data.Wallpaper
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import org.json.JSONArray
import org.json.JSONObject

internal enum class ThemeCtrlKind { SWITCH, SEG, SLIDER, ACTION, COLOR }

internal data class ThemeCtrl(
    val id: String,
    val label: String,
    val sub: String? = null,
    val kind: ThemeCtrlKind,
    val value: String = "",
    val options: List<String> = emptyList(),
    val optionIndex: Int = 0,
    val checked: Boolean = false,
    /** 细节调参项：默认折叠，由分类底部「高级选项」开关展开。 */
    val advanced: Boolean = false,
)

/** 主题中心列表底部的「高级选项」折叠开关 id。 */
internal const val THEME_ADV_ID = "show_advanced"

/** 主题中心两行页签（5 + 5）。 */
internal val THEME_TAB_ROWS: List<List<String>> = listOf(
    listOf("外观", "壁纸与蒙版", "颜色", "Dock", "音量"),
    listOf("锁屏与启动", "材质与动效", "磁贴与图标", "状态与提示", "主题方案"),
)
internal const val THEME_SECTION_COUNT = 10

/** 主题色预设（0 = 默认蓝，随浅/深主题取内置蓝；其余固定 ARGB 起止）。 */
internal data class AccentPreset(val name: String, val start: Int, val end: Int)
internal val ACCENT_PRESETS = listOf(
    AccentPreset("蓝", 0, 0),
    AccentPreset("青", 0xFF12A6A0.toInt(), 0xFF5BD6C8.toInt()),
    AccentPreset("紫", 0xFF7C5CE6.toInt(), 0xFFB39CFF.toInt()),
    AccentPreset("绿", 0xFF2FB964.toInt(), 0xFF7AE39A.toInt()),
    AccentPreset("橙", 0xFFE98A2B.toInt(), 0xFFFFC36B.toInt()),
    AccentPreset("红", 0xFFE2554D.toInt(), 0xFFFF9C8A.toInt()),
    AccentPreset("粉", 0xFFE06AA0.toInt(), 0xFFFFA8C8.toInt()),
    AccentPreset("金", 0xFFC79A2E.toInt(), 0xFFEBC96B.toInt()),
)
internal val DOCK_CLASSIC_COLORS = listOf(
    0xFF3FA96B.toInt(), 0xFFD9A03C.toInt(), 0xFFE2544C.toInt(), 0xFF3468E6.toInt(),
    0xFFE8873C.toInt(), 0xFF35B0AE.toInt(), 0xFF8B6CE6.toInt(),
)
internal val DOCK_ICON_NAMES = listOf("全部游戏", "商店", "更新", "相册", "手柄", "设置", "电源")

internal fun dockIconColor(s: Settings, i: Int): Int =
    s.dockIconColors.getOrNull(i) ?: DOCK_CLASSIC_COLORS[i % DOCK_CLASSIC_COLORS.size]

internal fun presetAccentIndex(s: Settings): Int {
    if (s.accentColor == 0) return 0
    return ACCENT_PRESETS.indexOfFirst { it.start == s.accentColor }.takeIf { it >= 0 } ?: -1
}

internal fun hexColor(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

internal fun colorValueLabel(argb: Int, fallback: String = "默认"): String =
    if (argb == 0) fallback else hexColor(argb)

internal fun pctLabel(v: Float): String = "${(v * 100).toInt()}%"

/** 一个分类下的所有控件（顺序即焦点顺序）。细节项默认折叠，由列表底部「高级选项」开关展开。 */
internal fun themeControls(section: Int, s: Settings, showAdvanced: Boolean = false): List<ThemeCtrl> {
    val list = ArrayList<ThemeCtrl>()
    fun sw(id: String, label: String, checked: Boolean, sub: String? = null, advanced: Boolean = false) =
        list.add(ThemeCtrl(id, label, sub, ThemeCtrlKind.SWITCH, checked = checked, advanced = advanced))
    fun seg(id: String, label: String, options: List<String>, idx: Int, sub: String? = null, advanced: Boolean = false) =
        list.add(ThemeCtrl(id, label, sub, ThemeCtrlKind.SEG, options = options, optionIndex = idx, advanced = advanced))
    fun slide(id: String, label: String, value: String, sub: String? = null, advanced: Boolean = false) =
        list.add(ThemeCtrl(id, label, sub, ThemeCtrlKind.SLIDER, value = value, advanced = advanced))
    fun action(id: String, label: String, value: String, sub: String? = null, internalAction: Boolean = false, advanced: Boolean = false) =
        list.add(ThemeCtrl(id, label, sub, if (internalAction) ThemeCtrlKind.ACTION else ThemeCtrlKind.COLOR, value = value, advanced = advanced))
    fun act(id: String, label: String, value: String, sub: String? = null, advanced: Boolean = false) =
        list.add(ThemeCtrl(id, label, sub, ThemeCtrlKind.ACTION, value = value, advanced = advanced))

    when (section) {
        0 -> {
            seg("theme_mode", "主题模式", listOf("浅色", "深色", "跟随系统"), s.themeMode, "跟随系统随设备夜间模式实时切换")
            sw("pure_black", "AMOLED 纯黑", s.pureBlack, "深色主题下背景改为纯黑，卡片保留极暗层次")
            seg("home_fx", "主页动效", listOf("新动效", "经典"), if (s.homeFx) 0 else 1)
            slide("ui_scale", "界面缩放", pctLabel(s.uiScale))
            slide("font_scale", "字体缩放", pctLabel(s.fontScale))
            act("font_path", "界面字体", s.fontPath?.let { java.io.File(it).name } ?: "内置 MiSans", advanced = true)
            if (s.fontPath != null) action("font_clear", "恢复内置字体", "重置", internalAction = true, advanced = true)
        }
        1 -> {
            act("wallpaper_shared", "共用壁纸", Wallpaper.label(s.wallpaperKind, s.wallpaperId))
            act("wallpaper_light", "浅色主题壁纸", Wallpaper.overrideLabel(s.wallpaperLightKind, s.wallpaperLightId))
            act("wallpaper_dark", "深色主题壁纸", Wallpaper.overrideLabel(s.wallpaperDarkKind, s.wallpaperDarkId))
            seg("wallpaper_fit", "填充方式", listOf("铺满裁切", "适应"), s.wallpaperFit)
            slide("wallpaper_blur", "壁纸模糊", "${s.wallpaperBlur}")
            slide("wallpaper_bright", "壁纸亮度", "${s.wallpaperBright}%")
            seg("wallpaper_scope", "显示范围", listOf("仅主页", "全局"), s.wallpaperScope, "全局时资料库/设置/商店等页面也铺壁纸")
            sw("pure_black_wallpaper", "AMOLED 纯黑时显示壁纸", s.pureBlackWallpaper, "默认关闭；打开后纯黑背景仍铺壁纸")
            slide("mask_light", "浅色蒙版透明度", "${s.wallpaperMaskLight}%")
            slide("mask_dark", "深色蒙版透明度", "${s.wallpaperMaskDark}%")
            sw("mask_dark_uniform", "深色均匀蒙版", s.wallpaperMaskDarkUniform, "关闭 = 渐变遮罩（顶部/底部加深）")
            slide("wallpaper_crop_x", "水平裁切", "${s.wallpaperCropX}%", advanced = true)
            slide("wallpaper_crop_y", "垂直裁切", "${s.wallpaperCropY}%", advanced = true)
            action("mask_light_color", "浅色蒙版颜色", colorValueLabel(s.wallpaperMaskLightColor, "白"), advanced = true)
            action("mask_dark_color", "深色蒙版颜色", colorValueLabel(s.wallpaperMaskDarkColor, "黑"), advanced = true)
            slide("mask_gradient", "深色渐变强度", "${s.wallpaperMaskGradient}", advanced = true)
            sw("wallpaper_carousel", "定时轮播", s.wallpaperCarousel, advanced = true)
            seg("carousel_interval", "轮播间隔", listOf("15 分钟", "1 小时", "1 天"), s.wallpaperCarouselInterval, advanced = true)
            seg("carousel_source", "轮播来源", listOf("内置壁纸", "相册自选"), s.wallpaperCarouselSource, advanced = true)
            sw("wallpaper_parallax", "切换视差", s.wallpaperParallax, advanced = true)
            slide("parallax_strength", "视差强度", "${s.wallpaperParallaxStrength}", advanced = true)
        }
        2 -> {
            seg("accent_preset", "主题色", ACCENT_PRESETS.map { it.name }, presetAccentIndex(s))
            act("accent_custom", "自定义主题色", colorValueLabel(s.accentColor, "默认蓝"))
            act("accent_end", "渐变终点色", colorValueLabel(s.accentColorEnd, "自动派生"), advanced = true)
            act("light_bg", "浅色 · 背景色", colorValueLabel(s.lightBgColor), advanced = true)
            act("light_surface", "浅色 · 卡片色", colorValueLabel(s.lightSurfaceColor), advanced = true)
            act("light_text", "浅色 · 文字色", colorValueLabel(s.lightTextColor), advanced = true)
            act("dark_bg", "深色 · 背景色", colorValueLabel(s.darkBgColor), advanced = true)
            act("dark_surface", "深色 · 卡片色", colorValueLabel(s.darkSurfaceColor), advanced = true)
            act("dark_text", "深色 · 文字色", colorValueLabel(s.darkTextColor), advanced = true)
            act("pure_bg", "纯黑 · 背景色", colorValueLabel(s.pureBgColor), advanced = true)
            act("pure_surface", "纯黑 · 卡片色", colorValueLabel(s.pureSurfaceColor), advanced = true)
            act("pure_text", "纯黑 · 文字色", colorValueLabel(s.pureTextColor), advanced = true)
            action("reset_colors", "恢复默认配色", "全部重置", internalAction = true)
        }
        3 -> {
            seg("dock_style", "背景模式", listOf("液态玻璃", "实色", "透明"), s.dockStyle)
            slide("dock_alpha", "背景不透明度", "${s.dockAlpha}%")
            seg("dock_icon_scheme", "图标配色", listOf("跟随主题", "经典彩色（以前）", "逐键自定义"), s.dockIconScheme)
            sw("dock_labels", "Dock 图标下方名称", s.dockLabels)
            action("dock_bg", "背景色", colorValueLabel(s.dockBgColor, "跟随表面色"), advanced = true)
            slide("dock_blur", "玻璃浓度", "${s.dockBlur}", advanced = true)
            slide("dock_scale", "Dock 缩放", "${s.dockScale}%", advanced = true)
            for (i in 0 until 7) {
                action("dock_icon_$i", "${DOCK_ICON_NAMES[i]} 图标色", hexColor(dockIconColor(s, i)), advanced = true)
            }
        }
        4 -> {
            sw("vol_hud_enabled", "接管系统音量面板", s.volHudEnabled, "关闭后交回 Android 原生音量面板（仅影响外观与接管，不改按键映射）")
            seg("vol_hud_pos", "HUD 位置", listOf("顶部", "中部", "底部"), s.volHudPos)
            seg("vol_hud_hide", "自动隐藏", listOf("1 秒", "2 秒", "3 秒", "5 秒"), hideIndex(s.volHudHideSec))
            sw("vol_hud_pct", "显示百分比", s.volHudPct)
            sw("vol_hud_icon", "显示音量图标", s.volHudIcon)
            slide("vol_hud_scale", "宽度缩放", "${s.volHudScale}%", advanced = true)
            action("vol_hud_bg", "HUD 背景色", colorValueLabel(s.volHudBgColor, "跟随表面"), advanced = true)
            slide("vol_hud_alpha", "背景不透明度", "${s.volHudAlpha}%", advanced = true)
            action("vol_hud_accent", "强调色", colorValueLabel(s.volHudAccentColor, "跟随主题色"), advanced = true)
            seg("vol_hud_shape", "HUD 形状", listOf("胶囊", "圆角矩形", "直角矩形"), s.volHudShape, advanced = true)
            sw("vol_hud_ticks", "显示刻度", s.volHudTicks, advanced = true)
            seg("vol_hud_anim", "出现动效", listOf("弹出", "淡入", "无"), s.volHudAnim, advanced = true)
        }
        5 -> {
            seg("lock_bg", "锁屏背景", listOf("跟随壁纸", "纯色", "主题底色", "自定义图"), s.lockBgMode)
            if (s.lockBgMode == 3) act("lock_bg_path", "选择锁屏图片", if (s.lockBgPath != null) "已选择" else "未选择")
            seg("lock_icon", "解锁图标", listOf("太阳", "月亮", "手柄", "无"), s.lockIcon)
            sw("lock_clock", "锁屏显示时钟", s.lockClock)
            sw("lock_date", "锁屏显示日期", s.lockDate)
            seg("launch_bg", "启动遮罩背景", listOf("封面模糊", "深色玻璃", "跟随主题", "纯色"), s.launchBgMode)
            slide("launch_radius", "封面圆角", "${s.launchRadius}")
            sw("launch_name", "显示游戏名", s.launchName)
            sw("launch_host", "显示宿主名", s.launchHost)
            sw("launch_cancel", "显示取消提示", s.launchCancel)
            sw("launch_ring", "显示进度环", s.launchRing)
            action("lock_dot_color", "解锁圆点颜色", colorValueLabel(s.lockDotColor, "跟随主题色"), advanced = true)
            slide("lock_fade", "淡出动画时长", "${s.lockFadeMs} ms", advanced = true)
            slide("launch_blur", "背景模糊强度", "${s.launchBlur}", advanced = true)
        }
        6 -> {
            slide("glass_strength", "玻璃浓度", "${s.glassStrength}%")
            slide("card_opacity", "卡片不透明度", "${s.cardOpacity}%")
            slide("ui_radius", "圆角尺度", "${s.uiRadius}")
            seg("motion_mode", "动效强度", listOf("流畅", "快速", "减弱动效"), s.motionMode)
            seg("focus_style", "焦点扫光", listOf("蓝紫扫光", "跟随主题色", "单色细线", "关闭"), s.focusStyle)
            seg("page_transition", "页面过渡", listOf("滑动", "淡入", "无"), s.pageTransition)
            seg("capsule_pos", "胶囊提示位置", listOf("顶部", "底部"), s.capsulePos)
            seg("capsule_duration", "胶囊停留时长", listOf("1.5 秒", "2.5 秒", "4 秒"), capsuleDurIndex(s.capsuleDurationMs))
            slide("focus_speed", "扫光速度", "%.1fs".format(s.focusSpeed / 10f), advanced = true)
            sw("capsule_icon", "胶囊显示图标", s.capsuleIcon, advanced = true)
            slide("capsule_alpha", "胶囊背景不透明度", "${s.capsuleAlpha}%", advanced = true)
            slide("quick_glass", "快速设置玻璃透明度", "${s.quickGlass}%", advanced = true)
            seg("quick_width", "快速设置宽度", listOf("标准", "宽", "全屏"), s.quickWidth, advanced = true)
            seg("quick_side", "快速设置滑出侧", listOf("右侧", "左侧"), s.quickSide, advanced = true)
            sw("quick_icons", "快速设置显示图标", s.quickIcons, advanced = true)
        }
        7 -> {
            seg("tile_ring_style", "选中焦点环", listOf("渐变扫光", "主题色", "细线", "关闭"), s.tileRingStyle)
            slide("tile_ring_width", "焦点环粗细", "${s.tileRingWidth}")
            slide("tile_radius", "磁贴圆角", "${s.tileRadius}")
            seg("running_badge_style", "正在游玩徽标", listOf("胶囊", "圆角方", "仅文字"), s.runningBadgeStyle)
            slide("glyph_width", "图标线宽", "%.1f".format(s.glyphWidth / 10f), advanced = true)
            seg("glyph_round", "图标圆角感", listOf("圆润", "标准", "硬朗"), s.glyphRound, advanced = true)
            act("symbol_font", "自定义符号字体", s.symbolFontPath?.let { java.io.File(it).name } ?: "内置", advanced = true)
        }
        8 -> {
            seg("status_time_format", "时间格式", listOf("24 小时", "12 小时", "显示秒"), s.statusTimeFormat)
            sw("status_clock", "顶部显示时钟", s.statusClock)
            sw("status_bt", "顶部显示蓝牙", s.statusBt)
            sw("status_wifi", "顶部显示 WiFi", s.statusWifi)
            sw("status_battery", "顶部显示电池图标", s.statusBattery)
            sw("status_pct", "顶部显示电量百分比", s.statusPct)
            sw("hint_show", "主页显示提示栏", s.hintShow)
            slide("hint_alpha", "提示栏透明度", "${s.hintAlpha}%")
            sw("perf_hud_follow_theme", "性能 HUD 跟随主题", s.perfHudFollowTheme, "关闭时保持固定深色高对比胶囊")
            sw("hint_ctrl", "提示栏显示控制器图标", s.hintCtrl, advanced = true)
            sw("hint_icon_only", "提示栏仅显示按键图标", s.hintIconOnly, advanced = true)
        }
        9 -> {
            for (p in THEME_PRESETS) {
                act("preset_${p.id}", "方案 · ${p.name}", p.desc)
            }
            for (cp in parseCustomPresets(s.themePresetsJson)) {
                act("custom_preset_${cp.first}", "方案 · ${cp.second}", "我的")
            }
            action("save_preset", "保存当前为主题方案", "新建方案", internalAction = true)
            action("export_presets", "导出主题方案", "写入 DroidHand/theme-presets.json", internalAction = true)
            action("import_presets", "导入主题方案", "从 .json 合并", internalAction = true)
            seg("preset_auto_mode", "自动切换规则", listOf("关闭", "跟随系统", "日出日落"), s.presetAutoMode, "日出日落按本地时间 06:30 / 18:30 自动套用浅色/深色内置方案")
            action("reset_theme", "恢复全部主题默认", "重置", internalAction = true)
        }
    }
    val out = ArrayList<ThemeCtrl>(list.size + 1)
    for (c in list) if (!c.advanced || showAdvanced) out.add(c)
    if (section in 0..8) {
        out.add(
            ThemeCtrl(
                id = THEME_ADV_ID,
                label = "高级选项",
                sub = if (showAdvanced) "已展开全部细节调参，关闭后收起" else "展开更多细节调参（裁切、逐键配色、形状与动效等）",
                kind = ThemeCtrlKind.SWITCH,
                checked = showAdvanced,
            )
        )
    }
    return out
}

private fun hideIndex(sec: Int): Int = when (sec) {
    1 -> 0; 2 -> 1; 3 -> 2; else -> 3
}
private fun hideSec(idx: Int): Int = when (idx) { 0 -> 1; 1 -> 2; 2 -> 3; else -> 5 }
private fun capsuleDurIndex(ms: Int): Int = when {
    ms <= 1800 -> 0; ms <= 3000 -> 1; else -> 2
}
private fun capsuleDurMs(idx: Int): Int = when (idx) { 0 -> 1500; 1 -> 2500; else -> 4000 }

internal data class ThemePreset(
    val id: String,
    val name: String,
    val tag: String,
    val desc: String,
    val apply: (Settings) -> Settings,
)

internal val THEME_PRESETS: List<ThemePreset> = listOf(
    ThemePreset("light", "默认浅色", "内置", "浅色 + 深蓝夜幕 + 玻璃 Dock") { s ->
        s.copy(
            themeMode = ThemeMode.LIGHT, dark = false, pureBlack = false, pureBlackWallpaper = false,
            accentColor = 0, accentColorEnd = 0,
            wallpaperKind = 1, wallpaperId = "night", wallpaperPath = null,
            wallpaperLightKind = -1, wallpaperLightId = null, wallpaperLightPath = null,
            wallpaperDarkKind = -1, wallpaperDarkId = null, wallpaperDarkPath = null,
            wallpaperMaskLight = 50, wallpaperMaskDark = 38,
            dockStyle = 0, dockIconScheme = 0, volHudPos = 0,
            activePresetId = "light",
        )
    },
    ThemePreset("dark", "暗夜深蓝", "内置", "深色 + 深蓝夜幕 + 主题色 Dock") { s ->
        s.copy(
            themeMode = ThemeMode.DARK, dark = true, pureBlack = false, pureBlackWallpaper = false,
            accentColor = 0, accentColorEnd = 0,
            wallpaperKind = 1, wallpaperId = "night", wallpaperPath = null,
            wallpaperLightKind = -1, wallpaperLightId = null, wallpaperLightPath = null,
            wallpaperDarkKind = -1, wallpaperDarkId = null, wallpaperDarkPath = null,
            wallpaperMaskLight = 50, wallpaperMaskDark = 38,
            dockStyle = 0, dockIconScheme = 0, volHudPos = 0,
            activePresetId = "dark",
        )
    },
    ThemePreset("amoled", "AMOLED 纯黑", "内置", "纯黑背景 + 无壁纸 + 跟随主题 Dock") { s ->
        s.copy(
            themeMode = ThemeMode.DARK, dark = true, pureBlack = true, pureBlackWallpaper = false,
            accentColor = 0, accentColorEnd = 0,
            wallpaperKind = Wallpaper.KIND_NONE, wallpaperId = null, wallpaperPath = null,
            wallpaperLightKind = -1, wallpaperLightId = null, wallpaperLightPath = null,
            wallpaperDarkKind = -1, wallpaperDarkId = null, wallpaperDarkPath = null,
            wallpaperMaskLight = 50, wallpaperMaskDark = 38,
            dockStyle = 0, dockIconScheme = 0, volHudPos = 0,
            activePresetId = "amoled",
        )
    },
    ThemePreset("neon", "紫霞霓虹", "我的", "深色 + 紫霞暮色 + 紫色主题色") { s ->
        s.copy(
            themeMode = ThemeMode.DARK, dark = true, pureBlack = false,
            accentColor = 0xFF7C5CE6.toInt(), accentColorEnd = 0xFFB39CFF.toInt(),
            wallpaperKind = 1, wallpaperId = "dusk", wallpaperPath = null,
            wallpaperLightKind = -1, wallpaperLightId = null, wallpaperLightPath = null,
            wallpaperDarkKind = -1, wallpaperDarkId = null, wallpaperDarkPath = null,
            wallpaperMaskDark = 30,
            dockStyle = 0, dockIconScheme = 2,
            dockIconColors = listOf(0xFF12A6A0.toInt(), 0xFFC79A2E.toInt(), 0xFFE06AA0.toInt(), 0xFF3468E6.toInt(), 0xFF12A6A0.toInt(), 0xFF7C5CE6.toInt(), 0xFFE2554D.toInt()),
            volHudPos = 0,
            activePresetId = "neon",
        )
    },
    ThemePreset("retro", "复古暖阳", "我的", "浅色 + 暖阳山峦 + 金色 + 经典彩色 Dock") { s ->
        s.copy(
            themeMode = ThemeMode.LIGHT, dark = false, pureBlack = false,
            accentColor = 0xFFC79A2E.toInt(), accentColorEnd = 0xFFEBC96B.toInt(),
            wallpaperKind = 1, wallpaperId = "sunset", wallpaperPath = null,
            wallpaperLightKind = -1, wallpaperLightId = null, wallpaperLightPath = null,
            wallpaperDarkKind = -1, wallpaperDarkId = null, wallpaperDarkPath = null,
            wallpaperMaskLight = 42,
            dockStyle = 1, dockIconScheme = 1, volHudPos = 2,
            activePresetId = "retro",
        )
    },
    ThemePreset("mint", "薄荷清爽", "我的", "浅色 + 青绿极光 + 青色主题色") { s ->
        s.copy(
            themeMode = ThemeMode.LIGHT, dark = false, pureBlack = false,
            accentColor = 0xFF12A6A0.toInt(), accentColorEnd = 0xFF5BD6C8.toInt(),
            wallpaperKind = 1, wallpaperId = "aurora", wallpaperPath = null,
            wallpaperLightKind = -1, wallpaperLightId = null, wallpaperLightPath = null,
            wallpaperDarkKind = -1, wallpaperDarkId = null, wallpaperDarkPath = null,
            wallpaperMaskLight = 40,
            dockStyle = 0, dockIconScheme = 2,
            dockIconColors = listOf(0xFF12A6A0.toInt(), 0xFFC79A2E.toInt(), 0xFFE06AA0.toInt(), 0xFF3468E6.toInt(), 0xFF12A6A0.toInt(), 0xFF7C5CE6.toInt(), 0xFFE2554D.toInt()),
            volHudPos = 0,
            activePresetId = "mint",
        )
    },
)

internal fun parseCustomPresets(json: String): List<Pair<String, String>> {
    if (json.isBlank()) return emptyList()
    return try {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id", "").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            id to o.optString("name", "我的主题")
        }
    } catch (_: Exception) { emptyList() }
}

/** 颜色字段当前值（argb）。 */
internal fun themeColorOf(field: String, s: Settings): Int = when (field) {
    "accentColor" -> s.accentColor
    "accentColorEnd" -> s.accentColorEnd
    "wallpaperMaskLightColor" -> s.wallpaperMaskLightColor
    "wallpaperMaskDarkColor" -> s.wallpaperMaskDarkColor
    "lightBgColor" -> s.lightBgColor
    "lightSurfaceColor" -> s.lightSurfaceColor
    "lightTextColor" -> s.lightTextColor
    "darkBgColor" -> s.darkBgColor
    "darkSurfaceColor" -> s.darkSurfaceColor
    "darkTextColor" -> s.darkTextColor
    "pureBgColor" -> s.pureBgColor
    "pureSurfaceColor" -> s.pureSurfaceColor
    "pureTextColor" -> s.pureTextColor
    "dockBgColor" -> s.dockBgColor
    "volHudBgColor" -> s.volHudBgColor
    "volHudAccentColor" -> s.volHudAccentColor
    "lockDotColor" -> s.lockDotColor
    else -> if (field.startsWith("dockIcon_")) dockIconColor(s, field.removePrefix("dockIcon_").toIntOrNull() ?: 0) else 0
}

internal fun themeColorDefault(field: String): Int = when (field) {
    "wallpaperMaskLightColor" -> -1
    "wallpaperMaskDarkColor" -> 0
    else -> 0
}

internal fun themeColorFallback(field: String): String = when (field) {
    "wallpaperMaskLightColor" -> "白"
    "wallpaperMaskDarkColor" -> "黑"
    "accentColor", "accentColorEnd" -> "默认蓝"
    "dockBgColor" -> "跟随表面色"
    "volHudBgColor" -> "跟随表面"
    "volHudAccentColor", "lockDotColor" -> "跟随主题色"
    else -> "默认"
}

/** 应用颜色选择结果；argb 0（或蒙版浅色 -1）表示恢复默认。 */
internal fun applyThemeColor(field: String, argb: Int, ifChanged: () -> Unit = {}) {
    Store.update { s ->
        when (field) {
            "accentColor" -> s.copy(accentColor = argb)
            "accentColorEnd" -> s.copy(accentColorEnd = argb)
            "wallpaperMaskLightColor" -> s.copy(wallpaperMaskLightColor = if (argb == 0) -1 else argb)
            "wallpaperMaskDarkColor" -> s.copy(wallpaperMaskDarkColor = argb)
            "lightBgColor" -> s.copy(lightBgColor = argb)
            "lightSurfaceColor" -> s.copy(lightSurfaceColor = argb)
            "lightTextColor" -> s.copy(lightTextColor = argb)
            "darkBgColor" -> s.copy(darkBgColor = argb)
            "darkSurfaceColor" -> s.copy(darkSurfaceColor = argb)
            "darkTextColor" -> s.copy(darkTextColor = argb)
            "pureBgColor" -> s.copy(pureBgColor = argb)
            "pureSurfaceColor" -> s.copy(pureSurfaceColor = argb)
            "pureTextColor" -> s.copy(pureTextColor = argb)
            "dockBgColor" -> s.copy(dockBgColor = argb)
            "volHudBgColor" -> s.copy(volHudBgColor = argb)
            "volHudAccentColor" -> s.copy(volHudAccentColor = argb)
            "lockDotColor" -> s.copy(lockDotColor = argb)
            else -> if (field.startsWith("dockIcon_")) {
                val i = field.removePrefix("dockIcon_").toIntOrNull()
                if (i != null && i in 0..6) {
                    val cur = s.dockIconColors.toMutableList()
                    while (cur.size < 7) cur.add(DOCK_CLASSIC_COLORS[cur.size])
                    cur[i] = argb
                    s.copy(dockIconColors = cur, dockIconScheme = 2)
                } else s
            } else s
        }
    }
    ifChanged()
}

internal fun colorFieldForCtrl(id: String): String? = when (id) {
    "accent_custom", "accentColor" -> "accentColor"
    "accent_end", "accentColorEnd" -> "accentColorEnd"
    "mask_light_color", "wallpaperMaskLightColor" -> "wallpaperMaskLightColor"
    "mask_dark_color", "wallpaperMaskDarkColor" -> "wallpaperMaskDarkColor"
    "light_bg", "lightBgColor" -> "lightBgColor"
    "light_surface", "lightSurfaceColor" -> "lightSurfaceColor"
    "light_text", "lightTextColor" -> "lightTextColor"
    "dark_bg", "darkBgColor" -> "darkBgColor"
    "dark_surface", "darkSurfaceColor" -> "darkSurfaceColor"
    "dark_text", "darkTextColor" -> "darkTextColor"
    "pure_bg", "pureBgColor" -> "pureBgColor"
    "pure_surface", "pureSurfaceColor" -> "pureSurfaceColor"
    "pure_text", "pureTextColor" -> "pureTextColor"
    "dock_bg", "dockBgColor" -> "dockBgColor"
    "vol_hud_bg", "volHudBgColor" -> "volHudBgColor"
    "vol_hud_accent", "volHudAccentColor" -> "volHudAccentColor"
    "lock_dot_color", "lockDotColor" -> "lockDotColor"
    else -> if (id.startsWith("dock_icon_")) "dockIcon_" + id.removePrefix("dock_icon_")
    else if (id.startsWith("dockIcon_")) id else null
}

internal fun isThemeColorField(id: String): Boolean = colorFieldForCtrl(id) != null

internal class ThemeController(
    private val ctx: Context,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val sfx: Sfx,
    private val pageState: MutableState<Page>,
    private val themeUi: ThemeUiState,
    private val settingsUi: SettingsUiState,
    private val overlays: OverlayUiState,
) {
    var pickWallpaper: (Int) -> Unit = {}
    var openPick: (String) -> Unit = {}
    var toast: (String) -> Unit = {}

    private fun controls(): List<ThemeCtrl> = themeControls(themeUi.section.value, Store.state.value, themeUi.showAdvanced.value)

    fun moveSection(delta: Int) {
        val n = THEME_SECTION_COUNT
        themeUi.section.value = ((themeUi.section.value + delta) % n + n) % n
        themeUi.row.value = 0
    }

    fun moveRow(delta: Int) {
        val rows = controls().size
        if (rows <= 0) return
        val cur = themeUi.row.value.coerceIn(0, rows - 1)
        val n = (cur + delta).coerceIn(0, rows - 1)
        if (n != cur) {
            themeUi.row.value = n
            sfx.play(Slot.MOVE)
        }
    }

    fun selectSection(index: Int) {
        themeUi.section.value = index.coerceIn(0, THEME_SECTION_COUNT - 1)
        themeUi.row.value = 0
        themeUi.level.value = 1
    }

    fun setSeg(ctrl: ThemeCtrl, index: Int) {
        if (ctrl.kind != ThemeCtrlKind.SEG || ctrl.options.isEmpty()) return
        val count = ctrl.options.size
        val target = index.coerceIn(0, count - 1)
        val cur = ctrl.optionIndex
        cycleSeg(ctrl.id, if (cur < 0) target else cur, count, if (cur < 0) 0 else target - cur)
        sfx.play(Slot.MOVE)
        validateRow()
    }

    fun toggleCtrlPublic(ctrl: ThemeCtrl) {
        if (ctrl.kind == ThemeCtrlKind.SWITCH) {
            toggleCtrl(ctrl.id)
            sfx.play(Slot.MOVE)
            validateRow()
        }
    }

    /** 左右调整当前控件；返回是否消费了按键。 */
    fun adjust(dir: Int) {
        val rows = controls()
        val ctrl = rows.getOrNull(themeUi.row.value.coerceIn(0, rows.lastIndex.coerceAtLeast(0))) ?: return
        adjustCtrl(ctrl, dir)
    }

    fun activate() {
        val rows = controls()
        val ctrl = rows.getOrNull(themeUi.row.value.coerceIn(0, rows.lastIndex.coerceAtLeast(0))) ?: return
        activateCtrl(ctrl)
    }

    fun adjustCtrl(ctrl: ThemeCtrl, dir: Int) {
        val s = Store.state.value
        when (ctrl.kind) {
            ThemeCtrlKind.SWITCH -> toggleCtrl(ctrl.id)
            ThemeCtrlKind.SEG -> cycleSeg(ctrl.id, ctrl.optionIndex, ctrl.options.size, dir)
            ThemeCtrlKind.SLIDER -> stepSlider(ctrl.id, dir)
            ThemeCtrlKind.COLOR -> openColorPicker(colorFieldForCtrl(ctrl.id) ?: ctrl.id)
            ThemeCtrlKind.ACTION -> if (dir != 0) activateCtrl(ctrl)
        }
        sfx.play(Slot.MOVE)
        validateRow()
    }

    fun activateCtrl(ctrl: ThemeCtrl) {
        when (ctrl.kind) {
            ThemeCtrlKind.SWITCH -> toggleCtrl(ctrl.id)
            ThemeCtrlKind.SEG -> cycleSeg(ctrl.id, ctrl.optionIndex, ctrl.options.size, 1)
            ThemeCtrlKind.SLIDER -> stepSlider(ctrl.id, 1)
            ThemeCtrlKind.COLOR -> openColorPicker(colorFieldForCtrl(ctrl.id) ?: ctrl.id)
            ThemeCtrlKind.ACTION -> when (ctrl.id) {
                "wallpaper_shared" -> openWallpaper(Wallpaper.SLOT_SHARED)
                "wallpaper_light" -> openWallpaper(Wallpaper.SLOT_LIGHT)
                "wallpaper_dark" -> openWallpaper(Wallpaper.SLOT_DARK)
                "font_path" -> openPick("font")
                "font_clear" -> { Store.update { it.copy(fontPath = null) }; toast("已回到内置 MiSans") }
                "symbol_font" -> openPick("symbols")
                "reset_colors" -> { Store.update { it.copy(accentColor = 0, accentColorEnd = 0, lightBgColor = 0, lightSurfaceColor = 0, lightTextColor = 0, darkBgColor = 0, darkSurfaceColor = 0, darkTextColor = 0, pureBgColor = 0, pureSurfaceColor = 0, pureTextColor = 0) }; toast("已恢复默认配色") }
                "save_preset" -> saveCurrentPreset()
                "reset_theme" -> { resetThemeDefaults(); toast("已恢复主题默认设置") }
                "export_presets" -> exportPresets()
                "import_presets" -> openPick("theme_import")
                else -> {
                    if (isThemeColorField(ctrl.id)) openColorPicker(colorFieldForCtrl(ctrl.id) ?: ctrl.id)
                    else if (ctrl.id.startsWith("preset_")) applyPreset(ctrl.id.removePrefix("preset_"))
                    else if (ctrl.id.startsWith("custom_preset_")) applyCustomPreset(ctrl.id.removePrefix("custom_preset_"))
                    else if (ctrl.id == "lock_bg_path") openWallpaper(3)
                }
            }
        }
        sfx.play(if (ctrl.kind == ThemeCtrlKind.ACTION) Slot.CONFIRM else Slot.MOVE)
        validateRow()
        // pure_black 联动：开启时强制深色
        if (ctrl.id == "pure_black" && Store.state.value.pureBlack) {
            Store.update { it.copy(themeMode = ThemeMode.DARK, dark = true) }
        }
        if (ctrl.id == "theme_mode") {
            val ns = Store.state.value
            val d = ns.themeMode == ThemeMode.DARK || (ns.themeMode == ThemeMode.SYSTEM && app.droidhand.launcher.data.isSystemDark(ctx))
            Store.update { it.copy(dark = d, pureBlack = if (ns.themeMode == ThemeMode.LIGHT) false else it.pureBlack) }
        }
    }

    private fun validateRow() {
        val n = controls().size
        if (themeUi.row.value > (n - 1).coerceAtLeast(0)) themeUi.row.value = (n - 1).coerceAtLeast(0)
    }

    private fun openWallpaper(slot: Int) {
        settingsUi.wallpaperTarget.value = slot
        if (slot == 3) { pickWallpaper(3); return }
        val s = Store.state.value
        overlays.modal.value = OverlayState.WallpaperPick(index = Wallpaper.savedIndex(s, slot), slot = slot)
    }

    private fun openColorPicker(field: String) {
        val s = Store.state.value
        val cur = themeColorOf(field, s)
        val start = when {
            cur != 0 -> cur
            field == "wallpaperMaskLightColor" -> -1
            field == "wallpaperMaskDarkColor" -> 0xFF000000.toInt()
            field == "dockBgColor" -> s.dockBgColor
            else -> 0xFF59B4FF.toInt()
        }
        overlays.modal.value = OverlayState.ColorPicker(field = field, argb = start, sel = 0)
    }

    private fun toggleCtrl(id: String) {
        if (id == THEME_ADV_ID) {
            themeUi.showAdvanced.value = !themeUi.showAdvanced.value
            // 展开/收起后行数变化，焦点仍停在「高级选项」开关上。
            val rows = controls()
            themeUi.row.value = rows.indexOfFirst { it.id == THEME_ADV_ID }.coerceAtLeast(0)
            return
        }
        Store.update { s ->
            when (id) {
                "pure_black" -> {
                    val on = !s.pureBlack
                    s.copy(pureBlack = on, themeMode = if (on && s.themeMode == ThemeMode.LIGHT) ThemeMode.DARK else s.themeMode, dark = if (on) true else s.dark)
                }
                "home_fx" -> s.copy(homeFx = !s.homeFx)
                "pure_black_wallpaper" -> s.copy(pureBlackWallpaper = !s.pureBlackWallpaper)
                "mask_dark_uniform" -> s.copy(wallpaperMaskDarkUniform = !s.wallpaperMaskDarkUniform)
                "wallpaper_carousel" -> s.copy(wallpaperCarousel = !s.wallpaperCarousel)
                "wallpaper_parallax" -> s.copy(wallpaperParallax = !s.wallpaperParallax)
                "dock_labels" -> s.copy(dockLabels = !s.dockLabels)
                "vol_hud_enabled" -> s.copy(volHudEnabled = !s.volHudEnabled)
                "vol_hud_pct" -> s.copy(volHudPct = !s.volHudPct)
                "vol_hud_icon" -> s.copy(volHudIcon = !s.volHudIcon)
                "vol_hud_ticks" -> s.copy(volHudTicks = !s.volHudTicks)
                "lock_clock" -> s.copy(lockClock = !s.lockClock)
                "lock_date" -> s.copy(lockDate = !s.lockDate)
                "launch_name" -> s.copy(launchName = !s.launchName)
                "launch_host" -> s.copy(launchHost = !s.launchHost)
                "launch_cancel" -> s.copy(launchCancel = !s.launchCancel)
                "launch_ring" -> s.copy(launchRing = !s.launchRing)
                "capsule_icon" -> s.copy(capsuleIcon = !s.capsuleIcon)
                "quick_icons" -> s.copy(quickIcons = !s.quickIcons)
                "status_clock" -> s.copy(statusClock = !s.statusClock)
                "status_bt" -> s.copy(statusBt = !s.statusBt)
                "status_wifi" -> s.copy(statusWifi = !s.statusWifi)
                "status_battery" -> s.copy(statusBattery = !s.statusBattery)
                "status_pct" -> s.copy(statusPct = !s.statusPct)
                "hint_show" -> s.copy(hintShow = !s.hintShow)
                "hint_ctrl" -> s.copy(hintCtrl = !s.hintCtrl)
                "hint_icon_only" -> s.copy(hintIconOnly = !s.hintIconOnly)
                "perf_hud_follow_theme" -> s.copy(perfHudFollowTheme = !s.perfHudFollowTheme)
                else -> s
            }
        }
    }

    private fun cycleSeg(id: String, cur: Int, count: Int, dir: Int) {
        if (count <= 0) return
        val nxt = if (cur < 0) (if (dir >= 0) 0 else count - 1) else ((cur + dir) % count + count) % count
        Store.update { s ->
            when (id) {
                "theme_mode" -> {
                    val mode = nxt.coerceIn(0, 2)
                    val d = when (mode) { ThemeMode.DARK -> true; ThemeMode.SYSTEM -> app.droidhand.launcher.data.isSystemDark(ctx); else -> false }
                    s.copy(themeMode = mode, dark = d, pureBlack = if (mode == ThemeMode.LIGHT) false else s.pureBlack)
                }
                "dock_style" -> s.copy(dockStyle = nxt, glassOn = nxt == 0)
                "home_fx" -> s.copy(homeFx = nxt == 0)
                "wallpaper_fit" -> s.copy(wallpaperFit = nxt)
                "wallpaper_scope" -> s.copy(wallpaperScope = nxt)
                "carousel_interval" -> s.copy(wallpaperCarouselInterval = nxt)
                "carousel_source" -> s.copy(wallpaperCarouselSource = nxt)
                "accent_preset" -> {
                    val p = ACCENT_PRESETS[nxt.coerceIn(0, ACCENT_PRESETS.lastIndex)]
                    s.copy(accentColor = p.start, accentColorEnd = p.end)
                }
                "dock_icon_scheme" -> s.copy(dockIconScheme = nxt)
                "vol_hud_pos" -> s.copy(volHudPos = nxt)
                "vol_hud_hide" -> s.copy(volHudHideSec = hideSec(nxt))
                "vol_hud_shape" -> s.copy(volHudShape = nxt)
                "vol_hud_anim" -> s.copy(volHudAnim = nxt)
                "lock_bg" -> s.copy(lockBgMode = nxt)
                "lock_icon" -> s.copy(lockIcon = nxt)
                "launch_bg" -> s.copy(launchBgMode = nxt)
                "motion_mode" -> s.copy(motionMode = nxt)
                "focus_style" -> s.copy(focusStyle = nxt)
                "page_transition" -> s.copy(pageTransition = nxt)
                "capsule_pos" -> s.copy(capsulePos = nxt)
                "capsule_duration" -> s.copy(capsuleDurationMs = capsuleDurMs(nxt))
                "quick_width" -> s.copy(quickWidth = nxt)
                "quick_side" -> s.copy(quickSide = nxt)
                "tile_ring_style" -> s.copy(tileRingStyle = nxt)
                "running_badge_style" -> s.copy(runningBadgeStyle = nxt)
                "glyph_round" -> s.copy(glyphRound = nxt)
                "status_time_format" -> s.copy(statusTimeFormat = nxt)
                "preset_auto_mode" -> s.copy(presetAutoMode = nxt)
                else -> s
            }
        }
    }

    private fun stepSlider(id: String, dir: Int) {
        fun step(v: Int, d: Int, min: Int, max: Int): Int = (v + d).coerceIn(min, max)
        Store.update { s ->
            when (id) {
                "mask_light" -> s.copy(wallpaperMaskLight = step(s.wallpaperMaskLight, dir * 5, 0, 100))
                "mask_dark" -> s.copy(wallpaperMaskDark = step(s.wallpaperMaskDark, dir * 5, 0, 100))
                "ui_scale" -> {
                    val steps = floatArrayOf(0.85f, 0.9f, 0.95f, 1.0f, 1.05f, 1.1f, 1.15f)
                    val i = steps.indexOfFirst { kotlin.math.abs(it - s.uiScale) < 0.001f }.coerceAtLeast(0)
                    s.copy(uiScale = steps[(i + dir).coerceIn(0, steps.lastIndex)])
                }
                "font_scale" -> {
                    val steps = floatArrayOf(0.85f, 0.9f, 0.95f, 1.0f, 1.05f, 1.1f, 1.15f)
                    val i = steps.indexOfFirst { kotlin.math.abs(it - s.fontScale) < 0.001f }.coerceAtLeast(0)
                    s.copy(fontScale = steps[(i + dir).coerceIn(0, steps.lastIndex)])
                }
                "wallpaper_blur" -> s.copy(wallpaperBlur = step(s.wallpaperBlur, dir, 0, 30))
                "wallpaper_bright" -> s.copy(wallpaperBright = step(s.wallpaperBright, dir * 5, 40, 120))
                "wallpaper_crop_x" -> s.copy(wallpaperCropX = step(s.wallpaperCropX, dir * 5, 0, 100))
                "wallpaper_crop_y" -> s.copy(wallpaperCropY = step(s.wallpaperCropY, dir * 5, 0, 100))
                "mask_gradient" -> s.copy(wallpaperMaskGradient = step(s.wallpaperMaskGradient, dir * 5, 0, 100))
                "parallax_strength" -> s.copy(wallpaperParallaxStrength = step(s.wallpaperParallaxStrength, dir, 0, 10))
                "dock_alpha" -> s.copy(dockAlpha = step(s.dockAlpha, dir * 5, 0, 100))
                "dock_blur" -> s.copy(dockBlur = step(s.dockBlur, dir, 0, 30))
                "dock_scale" -> s.copy(dockScale = step(s.dockScale, dir * 5, 80, 120))
                "vol_hud_scale" -> s.copy(volHudScale = step(s.volHudScale, dir * 5, 80, 120))
                "vol_hud_alpha" -> s.copy(volHudAlpha = step(s.volHudAlpha, dir * 5, 30, 100))
                "lock_fade" -> s.copy(lockFadeMs = step(s.lockFadeMs, dir * 50, 150, 1200))
                "launch_radius" -> s.copy(launchRadius = step(s.launchRadius, dir * 2, 0, 40))
                "launch_blur" -> s.copy(launchBlur = step(s.launchBlur, dir, 0, 30))
                "glass_strength" -> s.copy(glassStrength = step(s.glassStrength, dir * 5, 0, 100))
                "card_opacity" -> s.copy(cardOpacity = step(s.cardOpacity, dir * 5, 55, 100))
                "ui_radius" -> s.copy(uiRadius = step(s.uiRadius, dir, 8, 32))
                "focus_speed" -> s.copy(focusSpeed = step(s.focusSpeed, dir, 8, 30))
                "capsule_alpha" -> s.copy(capsuleAlpha = step(s.capsuleAlpha, dir * 5, 40, 100))
                "quick_glass" -> s.copy(quickGlass = step(s.quickGlass, dir * 5, 30, 100))
                "tile_ring_width" -> s.copy(tileRingWidth = step(s.tileRingWidth, dir, 2, 12))
                "tile_radius" -> s.copy(tileRadius = step(s.tileRadius, dir, 8, 32))
                "glyph_width" -> s.copy(glyphWidth = step(s.glyphWidth, dir, 22, 46))
                "hint_alpha" -> s.copy(hintAlpha = step(s.hintAlpha, dir * 5, 0, 100))
                else -> s
            }
        }
    }

    private fun applyCustomPreset(id: String) {
        val s = Store.state.value
        val obj = try {
            val arr = JSONArray(s.themePresetsJson)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { it.optString("id") == id }
        } catch (_: Exception) { null } ?: return
        Store.update { applyCustomPresetJson(it, obj).copy(activePresetId = id) }
        toast("已应用主题方案：${obj.optString("name", "我的主题")}")
    }

    private fun exportPresets() {
        try {
            val dir = java.io.File(android.os.Environment.getExternalStorageDirectory(), "DroidHand")
            dir.mkdirs()
            val f = java.io.File(dir, "theme-presets.json")
            f.writeText(Store.state.value.themePresetsJson.ifBlank { "[]" })
            toast("已导出主题方案：${f.absolutePath}")
        } catch (e: Exception) {
            toast("导出失败：${e.message}")
        }
    }

    fun applyPresetById(id: String) { applyPreset(id) }

    private fun applyPreset(id: String) {
        val p = THEME_PRESETS.firstOrNull { it.id == id } ?: return
        Store.update { p.apply(it) }
        toast("已应用主题方案：${p.name}")
    }

    private fun resetThemeDefaults() {
        Store.update {
            it.copy(
                themeMode = ThemeMode.LIGHT, dark = false, pureBlack = false, pureBlackWallpaper = false,
                accentColor = 0, accentColorEnd = 0,
                lightBgColor = 0, lightSurfaceColor = 0, lightTextColor = 0,
                darkBgColor = 0, darkSurfaceColor = 0, darkTextColor = 0,
                pureBgColor = 0, pureSurfaceColor = 0, pureTextColor = 0,
                wallpaperFit = 0, wallpaperBlur = 0, wallpaperBright = 100, wallpaperCropX = 50, wallpaperCropY = 50,
                wallpaperScope = 0, wallpaperCarousel = false, wallpaperParallax = false,
                wallpaperMaskLight = 50, wallpaperMaskDark = 38, wallpaperMaskLightColor = -1,
                wallpaperMaskDarkColor = 0, wallpaperMaskDarkUniform = false, wallpaperMaskGradient = 70,
                dockStyle = 0, dockBgColor = 0, dockAlpha = 92, dockBlur = 14, dockScale = 100,
                dockIconScheme = 0, dockIconColors = emptyList(), dockLabels = false,
                volHudEnabled = true, volHudPos = 0, volHudScale = 100, volHudBgColor = 0, volHudAlpha = 95,
                volHudAccentColor = 0, volHudPct = true, volHudIcon = true, volHudHideSec = 2,
                volHudShape = 0, volHudTicks = false, volHudAnim = 0,
                lockBgMode = 0, lockBgPath = null, lockIcon = 0, lockDotColor = 0, lockFadeMs = 500,
                lockClock = false, lockDate = false,
                launchBgMode = 0, launchRadius = 24, launchName = true, launchHost = true, launchCancel = true,
                launchRing = true, launchBlur = 10,
                glassStrength = 62, cardOpacity = 90, uiRadius = 22, motionMode = 0, focusStyle = 0,
                focusSpeed = 18, pageTransition = 0, capsulePos = 1, capsuleDurationMs = 2500,
                capsuleIcon = true, capsuleAlpha = 92, quickGlass = 75, quickWidth = 0, quickSide = 0, quickIcons = true,
                tileRingStyle = 0, tileRingWidth = 6, tileRadius = 18, runningBadgeStyle = 0,
                glyphWidth = 32, glyphRound = 0, symbolFontPath = null,
                statusTimeFormat = 0, statusClock = true, statusBt = true, statusWifi = true,
                statusBattery = true, statusPct = true, hintShow = true, hintCtrl = true,
                hintIconOnly = false, hintAlpha = 100, perfHudFollowTheme = false,
                activePresetId = "", presetAutoMode = 0,
            )
        }
    }

    /** 保存当前主题相关设置为一条自定义方案（存 JSON）。 */
    private fun saveCurrentPreset() {
        val s = Store.state.value
        val arr = try { JSONArray(s.themePresetsJson.ifBlank { "[]" }) } catch (_: Exception) { JSONArray() }
        val n = arr.length() + 1
        val obj = JSONObject()
        obj.put("id", "my$n")
        obj.put("name", "我的主题 $n")
        obj.put("desc", "保存自当前设置")
        obj.put("mode", s.themeMode)
        obj.put("pure", s.pureBlack)
        obj.put("accent", s.accentColor)
        obj.put("accentEnd", s.accentColorEnd)
        obj.put("wpKind", s.wallpaperKind)
        obj.put("wpId", s.wallpaperId ?: "")
        obj.put("wpPath", s.wallpaperPath ?: "")
        obj.put("maskLight", s.wallpaperMaskLight)
        obj.put("maskDark", s.wallpaperMaskDark)
        obj.put("dockStyle", s.dockStyle)
        obj.put("dockScheme", s.dockIconScheme)
        obj.put("dockColors", JSONArray(s.dockIconColors))
        arr.put(obj)
        Store.update { it.copy(themePresetsJson = arr.toString(), activePresetId = "my$n") }
        toast("已保存为主题方案：我的主题 $n")
    }
}

/** 把自定义方案 JSON 应用到 Settings。 */
@Suppress("unused")
internal fun applyCustomPresetJson(s: Settings, obj: JSONObject): Settings {
    fun arrColors(a: JSONArray?): List<Int> {
        if (a == null) return emptyList()
        val out = ArrayList<Int>()
        for (i in 0 until a.length()) out.add(a.optInt(i))
        return out
    }
    return s.copy(
        themeMode = obj.optInt("mode", s.themeMode),
        pureBlack = obj.optBoolean("pure", s.pureBlack),
        accentColor = obj.optInt("accent", s.accentColor),
        accentColorEnd = obj.optInt("accentEnd", s.accentColorEnd),
        wallpaperKind = obj.optInt("wpKind", s.wallpaperKind),
        wallpaperId = obj.optString("wpId", s.wallpaperId ?: "").ifBlank { null },
        wallpaperPath = obj.optString("wpPath", s.wallpaperPath ?: "").ifBlank { null },
        wallpaperMaskLight = obj.optInt("maskLight", s.wallpaperMaskLight),
        wallpaperMaskDark = obj.optInt("maskDark", s.wallpaperMaskDark),
        dockStyle = obj.optInt("dockStyle", s.dockStyle),
        dockIconScheme = obj.optInt("dockScheme", s.dockIconScheme),
        dockIconColors = arrColors(obj.optJSONArray("dockColors")),
    )
}

/** 颜色选择器：调整 argb 的 R/G/B 单通道（channel 0..2），返回新的 argb。 */
internal fun colorPickerAdjust(argb: Int, channel: Int, delta: Int): Int {
    val a = (argb ushr 24) and 0xFF
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    val nr = if (channel == 0) (r + delta).coerceIn(0, 255) else r
    val ng = if (channel == 1) (g + delta).coerceIn(0, 255) else g
    val nb = if (channel == 2) (b + delta).coerceIn(0, 255) else b
    return (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
}
