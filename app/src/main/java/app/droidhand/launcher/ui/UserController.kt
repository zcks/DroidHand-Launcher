package app.droidhand.launcher.ui

import android.content.Context
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.Store
import app.droidhand.launcher.data.User
import app.droidhand.launcher.data.UserSave
import kotlinx.coroutines.CoroutineScope

/**
 * 用户管理控制器：选人、新增、改名、删除、预置头像选择。
 * 用户列表以 Store.state.value 为准，改名输入框的关闭由组合层刷新 hideIme 回调。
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
        // 头像弹层可能叠在用户卡片上（UserProfile.avatar），也可能独立打开（UserAvatar）。
        fun closeAvatarOnly() {
            when (val cur = overlays.modal.value) {
                is OverlayState.UserAvatar -> overlays.modal.value = null
                is OverlayState.UserProfile -> overlays.modal.value = cur.copy(avatar = null)
                else -> Unit
            }
        }
        when {
            pickedKey != null -> {
                Store.update { s ->
                    if (s.current in s.users.indices) {
                        s.withUser(s.current, s.users[s.current].copy(avatar = pickedKey))
                    } else s
                }
                closeAvatarOnly()
                toast(ctx, "头像已更新")
            }
            i == avatarPickAlbumIndex -> {
                // 进相册选头像时连用户卡片一起关掉，否则卡片会盖在相册上，还得先取消。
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

    /** 重命名当前用户 / 新增用户（Rename.field == "user_rename" / "user_add"）。 */
    fun saveUserField() {
        sfx.play(Slot.CONFIRM)
        val cur = overlays.modal.value as? OverlayState.Rename
        val field = cur?.field ?: ""
        val text = cur?.draft?.trim().orEmpty()
        overlays.modal.value = cur?.under
        hideIme()
        if (text.isEmpty()) return
        when (field) {
            "user_add" -> {
                Store.update { s ->
                    val users = s.users + User("u" + System.currentTimeMillis(), text.take(20))
                    s.copy(users = users).switchTo(users.size - 1)
                }
                toast(ctx, "已添加「$text」")
            }
            "user_rename" -> {
                Store.update { it.withUser(it.current, it.users[it.current].copy(name = text.take(20))) }
                toast(ctx, "已改名为「$text」")
            }
            else -> Unit
        }
    }

    /** 选人弹层里选定某个用户：不同才切换，然后关闭弹层。 */
    fun pickUser(idx: Int) {
        val s = Store.state.value
        val u = s.users.getOrNull(idx) ?: return
        if (idx != s.current) {
            sfx.play(Slot.CONFIRM)
            Store.update { it.switchTo(idx) }
            toast(ctx, "已切换到「${u.name}」")
        }
        if (overlays.modal.value is OverlayState.UserPick) overlays.modal.value = null
    }

    /** 选人弹层 → 新增用户：走改名输入框。 */
    fun openAddUser() {
        overlays.modal.value = OverlayState.Rename(field = "user_add", draft = "")
    }

    /** 选人弹层（Y 切换用户 / 头像）：打开时停当前用户。 */
    fun openUserPick() {
        sfx.play(Slot.CONFIRM)
        overlays.modal.value = OverlayState.UserPick(sel = Store.state.value.current)
    }

    /** 打开当前用户的人像弹层（改名 / 换头像 / 删除）。 */
    fun openUserProfile() {
        overlays.modal.value = OverlayState.UserProfile(sel = 0)
    }

    /** 删除当前用户（确认后）：连同其当前快照丢掉，并切到剩余用户里的相邻一位。 */
    fun confirmDeleteUser() {
        val idx = (overlays.modal.value as? OverlayState.UserDel)?.user ?: return
        overlays.modal.value = null
        val cur = Store.state.value
        if (idx !in cur.users.indices || cur.users.size <= 1 || idx != cur.current) return
        Store.update { s ->
            val uid = s.users[idx].id
            val prof = s.profiles - uid
            val rest = s.users.toMutableList().also { it.removeAt(idx) }
            val next = idx.coerceAtMost(rest.lastIndex)
            val save = prof[rest[next].id] ?: UserSave()
            s.restore(save).copy(users = rest, current = next, profiles = prof)
        }
        toast(ctx, "已删除用户「${cur.users[idx].name}」")
    }
}