package app.droidhand.launcher.data

/**
 * 统一动作/命令表：按键（手柄）与触屏点击最终都调用同一组命令函数，
 * 这里集中登记跨界面共享的动作名，避免同一个动作在不同地方写不同字符串。
 */
object DroidHandActions {
    // 设置行 action（App.kt activateSetting 消费）
    const val FONT = "font"
    const val USER_AVATAR = "user_avatar"
    const val ADD_ROOT = "add_root"
    const val EXPORT_CFG = "export_cfg"
    const val IMPORT_CFG = "import_cfg"
    const val ALL_FILES = "allfiles"
    const val WRITE_SETTINGS = "write_settings"
    const val ROOT_CHECK = "root_check"
    const val LOCK_ON_WAKE = "lock_on_wake"
    const val UNLOCK_TAPS = "unlock_taps"
    const val TOUCH_HINTS = "touch_hints"

    // 相册选项（AlbumScreen.albumMenuItems 生成，App.kt albumAction 消费）
    const val ALBUM_WALLPAPER = "wallpaper"
    const val ALBUM_SHARE = "share"
    const val ALBUM_DELETE = "delete"
    const val ALBUM_CANCEL = "cancel"

    // 电源菜单
    const val POWER_SLEEP = "sleep"
    const val POWER_REBOOT = "reboot"
    const val POWER_SHUTDOWN = "shutdown"

    val SETTINGS_ACTIONS: Set<String> = setOf(
        FONT, USER_AVATAR, ADD_ROOT, EXPORT_CFG, IMPORT_CFG, ALL_FILES,
        WRITE_SETTINGS, ROOT_CHECK, LOCK_ON_WAKE, UNLOCK_TAPS, TOUCH_HINTS,
    )

    val ALBUM_ACTIONS: Set<String> = setOf(ALBUM_WALLPAPER, ALBUM_SHARE, ALBUM_DELETE, ALBUM_CANCEL)

    fun isAlbumAction(action: String): Boolean = action in ALBUM_ACTIONS
}
