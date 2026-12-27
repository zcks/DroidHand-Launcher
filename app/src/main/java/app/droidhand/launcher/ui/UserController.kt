package app.droidhand.launcher.ui

import android.content.Context
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.Store
import kotlinx.coroutines.CoroutineScope

/**
 * 个人资料控制器：单资料（昵称 + 头像）的修改与预置头像选择。
 * 多用户切换/添加/删除已移除；昵称与头像跟着配置备份导出/导入。
 */
internal class UserController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val albumCtrl: AlbumController,
    private val overlays: OverlayUiState,
) {
    /** 由组合层在 LocalSoftwareKeyboardController 可用后刷新。 */
    var hideIme: () -> Unit = {}

    /** 头像选择弹层里的确定动作：0..11 预置头像，12 转到系统相册，13 取消。 */
    fun chooseAvatar(i: Int) {
        val pickedKey = if (i in 0 until presetAvatarCount) presetAvatarKey(i) else null
        fun closeAvatarOnly() {
            when (val cur = overlays.modal.value) {
                is OverlayState.UserAvatar -> overlays.modal.value = null
                is OverlayState.UserProfile -> overlays.modal.value = cur.copy(avatar = null)
                else -> Unit
            }
        }
        when {
            pickedKey != null -> {
                Store.update { it.copy(userAvatar = pickedKey) }
                closeAvatarOnly()
                toast(ctx, "头像已更新")
            }
            i == avatarPickAlbumIndex -> {
                // 进相册选头像时连资料卡片一起关掉，否则卡片会盖在相册上，还得先取消。
                val cur = overlays.modal.value
                if (cur is OverlayState.UserAvatar || cur is OverlayState.UserProfile) {
                    overlays.modal.value = null
                }
                albumCtrl.open(pickAvatar = true)
            }
            else -> {
                closeAvatarOnly()
            }
        }
    }

    /** 保存昵称（Rename.field == "user_rename"）。 */
    fun saveUserField() {
        sfx.play(Slot.CONFIRM)
        val cur = overlays.modal.value as? OverlayState.Rename
        val field = cur?.field ?: ""
        val text = cur?.draft?.trim().orEmpty()
        overlays.modal.value = cur?.under
        hideIme()
        if (text.isEmpty()) return
        if (field == "user_rename") {
            val saved = text.take(20)
            Store.update { it.copy(userName = saved) }
            toast(ctx, "昵称已改为「$saved」")
        }
    }

    /** 打开个人资料弹层（改名 / 换头像 / 游玩记录）。 */
    fun openUserProfile() {
        overlays.modal.value = OverlayState.UserProfile(sel = 0)
    }
}
