package app.droidhand.launcher.data

import app.droidhand.launcher.R

/** 主题壁纸（仅主页）：内置原创壁纸或用户从相册选的图片。 */
object Wallpaper {
    const val KIND_NONE = 0
    const val KIND_BUILTIN = 1
    const val KIND_CUSTOM = 2

    data class Builtin(val id: String, val label: String, val res: Int)

    val builtins: List<Builtin> = listOf(
        Builtin("night", "深蓝夜幕", R.drawable.dh_wallpaper_1),
        Builtin("dusk", "紫霞暮色", R.drawable.dh_wallpaper_2),
        Builtin("aurora", "青绿极光", R.drawable.dh_wallpaper_3),
        Builtin("sunset", "暖阳山峦", R.drawable.dh_wallpaper_4),
    )

    fun builtin(id: String?): Builtin? = builtins.firstOrNull { it.id == id }

    fun label(kind: Int, id: String?): String = when (kind) {
        KIND_BUILTIN -> "内置 · ${builtin(id)?.label ?: "壁纸"}"
        KIND_CUSTOM -> "相册图片"
        else -> "无"
    }
}
