package app.droidhand.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.droidhand.launcher.R
import java.io.File

/**
 * 内置预置头像：12 张自绘扁平小人。
 *
 * 头像在 Store 里就是一个 String，用伪路径表示内置头像，不需要改数据层与配置备份格式：
 *  - `preset:01`..`preset:12` 自绘头像
 *  - 其它非空字符串 = 用户自选图片的本地绝对路径
 *  - null / 空串 = 未设置，画灰剪影
 *  - 旧配置里的 `official:NNN` 由 Store 迁移到 `preset:NN`
 */

/** 自绘头像在 Store 里的前缀；后面跟两位序号（01..12）。 */
const val PRESET_AVATAR_PREFIX = "preset:"

// ---- 自绘头像（12 张） ----

/** 12 个自绘头像的资源 id，顺序与 dh_avatar_01..12.png 一致。 */
private val PRESET_AVATAR_RES = intArrayOf(
    R.drawable.dh_avatar_01, R.drawable.dh_avatar_02, R.drawable.dh_avatar_03,
    R.drawable.dh_avatar_04, R.drawable.dh_avatar_05, R.drawable.dh_avatar_06,
    R.drawable.dh_avatar_07, R.drawable.dh_avatar_08, R.drawable.dh_avatar_09,
    R.drawable.dh_avatar_10, R.drawable.dh_avatar_11, R.drawable.dh_avatar_12,
)

/** 自绘头像数量。 */
val presetAvatarCount: Int get() = PRESET_AVATAR_RES.size

/** 第 index 个（0 基）自绘头像写进 Store 的字符串。 */
fun presetAvatarKey(index: Int): String =
    PRESET_AVATAR_PREFIX + (index.coerceIn(0, presetAvatarCount - 1) + 1).toString().padStart(2, '0')

/** 自绘头像序号（0 基）；不是自绘头像返回 -1。 */
fun presetAvatarIndex(avatar: String?): Int {
    if (avatar == null || !avatar.startsWith(PRESET_AVATAR_PREFIX)) return -1
    val n = avatar.removePrefix(PRESET_AVATAR_PREFIX).toIntOrNull() ?: return -1
    return if (n in 1..presetAvatarCount) n - 1 else -1
}

/** 自绘头像对应的 drawable 资源 id；不是自绘头像返回 0。 */
fun presetAvatarRes(avatar: String?): Int {
    val i = presetAvatarIndex(avatar)
    return if (i >= 0) PRESET_AVATAR_RES[i] else 0
}

// ---- 通用 ----

/** 当前头像对应的 drawable 资源 id（预置头像）；未设置/自定义图片返回 0。 */
fun avatarRes(avatar: String?): Int = presetAvatarRes(avatar)

/** 头像选择弹层里「从相册选择」的位置（网格之后第一个）。 */
val avatarPickAlbumIndex: Int get() = presetAvatarCount

/** 头像选择弹层里「取消」的位置。 */
val avatarPickCancelIndex: Int get() = avatarPickAlbumIndex + 1

/** 打开头像弹层时，当前头像落在哪个格子上（预置头像 → 网格；自定义图片 → 从相册选择；未设置 → 0）。 */
fun avatarPickIndex(avatar: String?): Int {
    val p = presetAvatarIndex(avatar)
    return when {
        p >= 0 -> p
        !avatar.isNullOrEmpty() -> avatarPickAlbumIndex
        else -> 0
    }
}

/** 用户页/设置里显示的头像状态短文案。 */
fun avatarSummary(avatar: String?): String = when {
    presetAvatarIndex(avatar) >= 0 -> "自绘头像"
    !avatar.isNullOrEmpty() -> "已自定义"
    else -> "未设置"
}

/**
 * 头像统一渲染：自绘头像 / 自定义图片（本地文件）/ 未设置时的灰色剪影。
 *
 * 调用方负责外层尺寸、裁剪与底色（主页是圆形 90dp、用户页是 112dp）。
 */
@Composable
fun AvatarImage(
    avatar: String?,
    name: String,
    modifier: Modifier = Modifier,
    letterColor: Color = Color.Unspecified,
    letterSize: TextUnit = 38.sp,
) {
    val res = avatarRes(avatar)
    val file = remember(avatar) {
        if (res == 0 && !avatar.isNullOrEmpty()) File(avatar) else null
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            res != 0 -> Image(
                painter = painterResource(res),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            file != null && file.isFile -> AsyncImage(
                model = file,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            else -> UnsetAvatarSilhouette(color = letterColor)
        }
    }
}

/**
 * 「未设置头像」的灰剪影：圆头 + 圆肩，用当前主题文字色画，暗色界面上比首字母更自然。
 */
@Composable
private fun UnsetAvatarSilhouette(color: Color) {
    val ink = if (color == Color.Unspecified) LocalDroidHand.current.text else color
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val headR = w * 0.155f
        val headCx = w * 0.5f
        val headCy = w * 0.335f
        drawCircle(ink, headR, Offset(headCx, headCy))
        val bodyW = w * 0.44f
        val bodyH = w * 0.32f
        val bodyTop = headCy + headR + w * 0.035f
        drawRoundRect(
            color = ink,
            topLeft = Offset(headCx - bodyW / 2f, bodyTop),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(w * 0.22f, w * 0.22f)
        )
    }
}
