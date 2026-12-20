package app.droidhand.launcher.data

/**
 * 性能监控 HUD 的显示配置（HUD 自绘视图与快速设置二级页共用）。
 *
 * 8 个栏位按位掩码保存（顺序即横条从左到右的顺序）：
 * bit0 FPS / bit1 CPU(占用+温度) / bit2 GPU(占用+温度) / bit3 内存 / bit4 风速 / bit5 功耗 / bit6 电池 / bit7 时间
 *
 * 「时间」栏位标签随充电状态切换：离电显示「剩余」，充电显示「需充」（量不出来时值为 --）；
 * 插电已停充（Full / Not charging）或状态未知时显示「时间 --」。
 */
object HudConfig {
    const val ITEM_COUNT = 8
    const val ITEMS_ALL = 0xFF

    const val ALPHA_MIN = 0
    const val ALPHA_MAX = 80
    const val ALPHA_STEP = 5
    const val ALPHA_DEFAULT = 55

    /** 0 自动吸附（顶部横条 / 贴边竖条）；1 固定横条；2 固定竖条。 */
    const val LAYOUT_AUTO = 0
    const val LAYOUT_H = 1
    const val LAYOUT_V = 2

    val itemLabels = listOf("FPS", "CPU", "GPU", "内存", "风速", "功耗", "电池", "时间")
    /**
     * 显示顺序（HUD 从左到右 / 竖条从上到下 / 设置页复选框从左到右、从上到下）。
     * 值为 bit id：FPS(0) / CPU(1) / GPU(2) / 风速(4) / 内存(3) / 功耗(5) / 电池(6) / 时间(7)。
     * bit id 本身保持不变，已保存的 perfHudItems 掩码不需要迁移。
     */
    val displayOrder = intArrayOf(0, 1, 2, 4, 3, 5, 6, 7)
    /** 固定按最宽值估算宽度，避免读数每秒变化导致 HUD 宽度抖动；CPU/GPU 值含「占用% 温度°C」，功耗带 +/- 号。 */
    val itemTemplates = listOf("120", "100% 99°C", "100% 99°C", "100%", "100%", "-99.9W", "100%", "12h34m")
    /** 时间栏位的动态标签（2 个汉字，宽度与「时间」一致）。 */
    const val TIME_LABEL_DISCHARGE = "剩余"
    const val TIME_LABEL_CHARGE = "需充"
    const val TIME_LABEL_NONE = "时间"

    fun clampAlpha(v: Int): Int = v.coerceIn(ALPHA_MIN, ALPHA_MAX)
    fun clampLayout(v: Int): Int = v.coerceIn(LAYOUT_AUTO, LAYOUT_V)
    fun hasItem(mask: Int, id: Int): Boolean = (mask and (1 shl id)) != 0
    /** 至少保留一项；空掩码按全选处理。 */
    fun effectiveMask(mask: Int): Int = (mask and ITEMS_ALL).let { if (it == 0) ITEMS_ALL else it }

    /**
     * v1（7 项：FPS/CPU/GPU/温度/内存/风速/功耗）→ v3（8 项：FPS/CPU/GPU/内存/风速/功耗/电池/时间）。
     * CPU 与温度合并为 CPU 一项；电池 / 时间默认开。
     */
    fun migrateV1Mask(old: Int): Int {
        val o = old and 0x7F
        var n = 0
        if (o and (1 shl 0) != 0) n = n or (1 shl 0)
        if (o and (1 shl 1) != 0 || o and (1 shl 3) != 0) n = n or (1 shl 1) // CPU / 温度 → CPU
        if (o and (1 shl 2) != 0) n = n or (1 shl 2)                              // GPU
        if (o and (1 shl 4) != 0) n = n or (1 shl 3)                              // 内存
        if (o and (1 shl 5) != 0) n = n or (1 shl 4)                              // 风速
        if (o and (1 shl 6) != 0) n = n or (1 shl 5)                              // 功耗
        n = n or (1 shl 6) or (1 shl 7)                                           // 电池 / 时间默认开
        return effectiveMask(n)
    }

    /**
     * v2（9 项：FPS/CPU/CPU温度/GPU/内存/风速/功耗/电池/剩余）→ v3（8 项）。
     * CPU 与 CPU温度合并、GPU 温度并入 GPU 项、剩余改名时间。
     */
    fun migrateV2Mask(old: Int): Int {
        val o = old and 0x1FF
        var n = 0
        if (o and (1 shl 0) != 0) n = n or (1 shl 0)
        if (o and (1 shl 1) != 0 || o and (1 shl 2) != 0) n = n or (1 shl 1) // CPU / CPU温度 → CPU
        if (o and (1 shl 3) != 0) n = n or (1 shl 2)                          // GPU
        if (o and (1 shl 4) != 0) n = n or (1 shl 3)                          // 内存
        if (o and (1 shl 5) != 0) n = n or (1 shl 4)                          // 风速
        if (o and (1 shl 6) != 0) n = n or (1 shl 5)                          // 功耗
        if (o and (1 shl 7) != 0) n = n or (1 shl 6)                          // 电池
        if (o and (1 shl 8) != 0) n = n or (1 shl 7)                          // 剩余 → 时间
        return effectiveMask(n)
    }
}
