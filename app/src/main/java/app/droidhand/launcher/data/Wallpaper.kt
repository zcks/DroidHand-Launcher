package app.droidhand.launcher.data

import app.droidhand.launcher.R

/** 主题壁纸（仅主页）：内置原创壁纸或用户从相册选的图片。 */
object Wallpaper {
    const val KIND_NONE = 0
    const val KIND_BUILTIN = 1
    const val KIND_CUSTOM = 2

    /** 壁纸槽位：共用 / 浅色专属 / 深色专属。 */
    const val SLOT_SHARED = 0
    const val SLOT_LIGHT = 1
    const val SLOT_DARK = 2

    data class Builtin(val id: String, val label: String, val res: Int)

    /** 一个壁纸槽位选中的内容（kind: 0 无 / 1 内置 / 2 相册）。 */
    data class Choice(val kind: Int, val id: String? = null, val path: String? = null)

    val builtins: List<Builtin> = listOf(
        Builtin("night", "深蓝夜幕", R.drawable.dh_wallpaper_1),
        Builtin("dusk", "紫霞暮色", R.drawable.dh_wallpaper_2),
        Builtin("aurora", "青绿极光", R.drawable.dh_wallpaper_3),
        Builtin("sunset", "暖阳山峦", R.drawable.dh_wallpaper_4),
    )

    fun builtin(id: String?): Builtin? = builtins.firstOrNull { it.id == id }

    fun base(s: Settings): Choice = Choice(s.wallpaperKind, s.wallpaperId, s.wallpaperPath)

    /** 当前浅色 / 深色主题实际使用的壁纸：专属槽位优先，未单独设置（kind < 0）沿用共用壁纸。 */
    fun forTheme(s: Settings, dark: Boolean): Choice {
        if (dark) {
            if (s.wallpaperDarkKind >= 0) {
                return Choice(s.wallpaperDarkKind, s.wallpaperDarkId, s.wallpaperDarkPath)
            }
        } else {
            if (s.wallpaperLightKind >= 0) {
                return Choice(s.wallpaperLightKind, s.wallpaperLightId, s.wallpaperLightPath)
            }
        }
        return base(s)
    }

    /** 专属槽位已保存的选择；未单独设置时返回 null。 */
    fun saved(s: Settings, slot: Int): Choice? = when (slot) {
        SLOT_LIGHT -> if (s.wallpaperLightKind >= 0) {
            Choice(s.wallpaperLightKind, s.wallpaperLightId, s.wallpaperLightPath)
        } else null
        SLOT_DARK -> if (s.wallpaperDarkKind >= 0) {
            Choice(s.wallpaperDarkKind, s.wallpaperDarkId, s.wallpaperDarkPath)
        } else null
        else -> base(s)
    }

    /** 选择器条目数：共用槽位 = 无 + 内置 + 相册；专属槽位多一项「沿用主题壁纸」。 */
    fun itemCount(slot: Int): Int = builtins.size + 2 + if (slot == SLOT_SHARED) 0 else 1

    /** 选择器条目下标 → 对应壁纸选择（用于实时预览）。 */
    fun itemChoice(slot: Int, index: Int, s: Settings): Choice {
        val off = if (slot == SLOT_SHARED) 0 else 1
        if (slot != SLOT_SHARED && index == 0) return base(s)
        val j = index - off
        return when {
            j == 0 -> Choice(KIND_NONE)
            j <= builtins.size -> Choice(KIND_BUILTIN, builtins[j - 1].id)
            else -> {
                val cur = saved(s, slot)
                if (cur?.kind == KIND_CUSTOM && cur.path != null) cur
                else base(s).takeIf { it.kind == KIND_CUSTOM && it.path != null }
                    ?: Choice(KIND_NONE)
            }
        }
    }

    /** 当前槽位已保存的选择在弹层里的下标（焦点初始位置）。 */
    fun savedIndex(s: Settings, slot: Int): Int {
        val cur = saved(s, slot)
        val off = if (slot == SLOT_SHARED) 0 else 1
        if (slot != SLOT_SHARED && cur == null) return 0
        return when (cur?.kind) {
            KIND_BUILTIN -> off + 1 + (builtins.indexOfFirst { it.id == cur.id }.coerceAtLeast(0))
            KIND_CUSTOM -> off + 1 + builtins.size
            else -> off
        }.coerceIn(0, itemCount(slot) - 1)
    }

    fun label(kind: Int, id: String?): String = when (kind) {
        KIND_BUILTIN -> "内置 · ${builtin(id)?.label ?: "壁纸"}"
        KIND_CUSTOM -> "相册图片"
        else -> "无"
    }

    /** 专属槽位的显示文案：-1 表示未单独设置（沿用共用壁纸）。 */
    fun overrideLabel(kind: Int, id: String?): String =
        if (kind < 0) "沿用主题壁纸" else label(kind, id)

    fun slotTitle(slot: Int): String = when (slot) {
        SLOT_LIGHT -> "浅色主题壁纸"
        SLOT_DARK -> "深色主题壁纸"
        else -> "主题壁纸"
    }
}
