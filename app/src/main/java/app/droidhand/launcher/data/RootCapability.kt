package app.droidhand.launcher.data

/**
 * Root 能力中心：统一检测 su 是否可用，并把底层 stderr 翻译成中文说明，
 * 避免把 `Cannot run program "su": error=13, Permission denied` 之类的原文直接弹给用户。
 */
object RootCapability {

    fun available(): Boolean = try {
        QuickSys.hasRoot()
    } catch (e: Exception) {
        false
    }

    /** 把 su 的原始错误翻译成用户能看懂的中文说明（已包含动作名称）。 */
    fun friendly(raw: String?, action: String): String {
        val t = raw.orEmpty().trim()
        return when {
            t.contains("Permission denied", ignoreCase = true) ||
                t.contains("error=13", ignoreCase = true) ||
                t.contains("not allowed", ignoreCase = true) ->
                "${action}失败：没有 Root 权限。请先在 Root 管理器（Magisk / KernelSU 等）里给「DroidHand」授权；没有 Root 的设备可改用系统电源键或系统电源菜单。"
            t.contains("not found", ignoreCase = true) || t.contains("No such file", ignoreCase = true) ->
                "${action}失败：本机没有 su 命令（未安装 Root 管理器）。可改用系统电源键或系统电源菜单完成$action。"
            t.isBlank() -> "${action}失败：系统没有返回原因，请重试或使用系统电源键。"
            else -> "${action}失败：$t"
        }
    }

    /** 设置页「Root 能力自检」的中文诊断结果。 */
    fun diagnose(): String =
        if (available()) {
            "Root 可用：su 命令可正常执行。休眠、重启、关机以及部分系统开关会通过 Root 完成。"
        } else {
            "Root 不可用：su 命令无法执行（可能是设备未 Root，或本应用未获得授权）。此时休眠、重启、关机会失败并提示；请改用系统电源键/系统电源菜单，或在 Root 管理器里给本应用授权后重试。"
        }
}
