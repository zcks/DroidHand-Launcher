package app.droidhand.launcher.data

/**
 * Root 能力中心：统一检测 su 是否可用，并把底层 stderr 翻译成中文说明，
 * 避免把 `Cannot run program "su": error=13, Permission denied` 之类的原文直接弹给用户。
 *
 * 是否真正允许使用 Root 由 [RootEnhance] 的「Root 增强」开关 + su 授权共同决定。
 */
object RootCapability {

    fun available(): Boolean = try {
        RootEnhance.available()
    } catch (e: Exception) {
        false
    }

    /** 需要 Root 的功能失败时给用户的统一引导。 */
    fun requirement(): String =
        if (!RootEnhance.enabled) {
            "需要开启 Root 增强并授权（设置 → 系统与高级 → Root 增强）"
        } else {
            "需要 Root 授权（设置 → 系统与高级 → Root 授权状态）"
        }

    /** 把 su 的原始错误翻译成用户能看懂的中文说明（已包含动作名称）。 */
    fun friendly(raw: String?, action: String): String {
        if (!RootEnhance.enabled) {
            return "${action}失败：Root 增强已关闭。请到 设置 → 系统与高级 开启「Root 增强」并完成授权后重试。"
        }
        val t = raw.orEmpty().trim()
        return when {
            t.contains("Permission denied", ignoreCase = true) ||
                t.contains("error=13", ignoreCase = true) ||
                t.contains("not allowed", ignoreCase = true) ->
                "${action}失败：没有 Root 权限。请先在 Root 管理器（Magisk / KernelSU / APatch）里给「DroidHand」授权（或到 设置 → 系统与高级 → Root 授权状态 请求授权）；也可改用机身电源键或系统电源菜单。"
            t.contains("not found", ignoreCase = true) || t.contains("No such file", ignoreCase = true) ->
                "${action}失败：本机没有 su 命令（未安装 Root 管理器）。可继续使用基础功能，或改用机身电源键 / 系统电源菜单完成$action。"
            t.isBlank() -> "${action}失败：没有获得 Root 授权（或 Root 增强已关闭）。可到 设置 → 系统与高级 检查，或改用机身电源键 / 系统电源菜单。"
            else -> "${action}失败：$t"
        }
    }

    /** 设置页「Root 能力自检」的中文诊断结果（只读当前状态，不主动 spawn su）。 */
    fun diagnose(): String = when (RootEnhance.status.value) {
        RootEnhance.Status.DISABLED ->
            "Root 增强已关闭：应用不会调用 su，当前使用基础模式。\n" +
                "本地扫描、启动游戏、封面、用户与主题、亮度/音量、覆盖层与系统设置跳转等基础功能不受影响。\n" +
                "需要 Root 的增强功能（休眠/重启/关机、Wi-Fi/蓝牙/飞行直控、性能/风扇模式、性能 HUD、Moonlight 主机读取、宿主清理等）暂不可用。\n" +
                "可在上方打开「Root 增强」并请求授权。"
        RootEnhance.Status.GRANTED ->
            "Root 可用：su 命令可正常执行，Root 增强已生效。\n" +
                "休眠、重启、关机、Wi-Fi/蓝牙/飞行直控、性能与风扇模式、性能 HUD、Moonlight 主机读取、宿主清理等增强功能可用。"
        RootEnhance.Status.UNKNOWN ->
            "尚未检测 Root 权限。\n" +
                "可到上方「Root 授权状态」按 A 请求授权 / 重新检测；未授权也能正常使用基础模式。"
        RootEnhance.Status.DENIED ->
            "Root 不可用：本应用未获得 su 授权（或设备未 Root / 未安装 Root 管理器）。\n" +
                "应用会自动使用基础模式：本地扫描、启动游戏、封面、用户与主题、亮度/音量等仍可用；\n" +
                "休眠/重启/关机可能失败，Wi-Fi/蓝牙/飞行会改为打开系统设置，性能 HUD、Moonlight 主机读取、宿主清理等增强暂不可用。\n" +
                "如需增强功能：在 Root 管理器（Magisk / KernelSU / APatch）中允许本应用，或到上方「Root 授权状态」按 A 重新请求，然后点「检测」。"
    }
}
