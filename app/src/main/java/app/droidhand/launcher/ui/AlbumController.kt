package app.droidhand.launcher.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.data.Gallery
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 相册页动作控制器。
 *
 * 只持有稳定依赖（ctx / scope / sfx / pageState / AlbumUiState）和组合层刷新的一次性
 * 系统删除发射入口，不捕获会随重组过期的 settings 值；后续按域拆 controller 沿用这一模式。
 */
internal class AlbumController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val pageState: MutableState<Page>,
    private val album: AlbumUiState,
    private val overlays: OverlayUiState,
) {
    /** 由组合层在 rememberLauncherForActivityResult 之后刷新：退回合系统删除确认弹窗。 */
    var launchSystemDelete: (android.content.IntentSender) -> Unit = {}

    /** 关掉选项菜单，回到它底下的预览（或网格）。 */
    private fun closeMenuToView(menu: OverlayState.AlbumMenu?) {
        if (overlays.modal.value is OverlayState.AlbumMenu) overlays.modal.value = menu?.viewing
    }

    /** 相册：分享 / 删除 / 取消。 */
    fun action(action: String) {
        val menu = overlays.modal.value as? OverlayState.AlbumMenu ?: return
        val shots = album.albumShots.value
        val shotIndex = menu.viewing?.index ?: album.albumIndex.value
        val shot = shots.getOrNull(shotIndex) ?: return
        sfx.play(Slot.BACK)
        when (action) {
            "share" -> {
                closeMenuToView(menu)
                try {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = if (shot.isVideo) "video/*" else "image/*"
                        putExtra(Intent.EXTRA_STREAM, shot.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(Intent.createChooser(send, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    toast(ctx, "这台机器没有可用的分享应用")
                }
            }
            "delete" -> {
                closeMenuToView(menu)
                scope.launch {
                    // 已经拿到「所有文件访问」时直接删；删不动再退回系统的删除确认弹窗。
                    val deleted = withContext(Dispatchers.IO) {
                        try {
                            ctx.contentResolver.delete(shot.uri, null, null) > 0
                        } catch (e: Exception) {
                            false
                        }
                    }
                    if (deleted) {
                        removeShot(shot.uri)
                        toast(ctx, "已删除")
                    } else {
                        val sender = Gallery.deleteRequest(ctx, shot)
                        if (sender == null) {
                            toast(ctx, "这张删不了（系统相册没给权限）")
                        } else {
                            album.albumPendingDeleteUri.value = shot.uri
                            launchSystemDelete(sender)
                        }
                    }
                }
            }
            "cancel" -> {
                closeMenuToView(menu)
            }
        }
    }

    /** 视频：交给系统播放器（内置 WebView 播不了文件）。 */
    fun play(shot: Gallery.Shot) {
        sfx.play(Slot.CONFIRM)
        try {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(shot.uri, "video/*")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            toast(ctx, "这台机器没有能播视频的应用")
        }
    }

    /** 系统删除确认的结果：成功就把这张从列表里拿掉。 */
    fun onDeleteResult(ok: Boolean) {
        val targetUri = album.albumPendingDeleteUri.value
        album.albumPendingDeleteUri.value = null
        if (!ok) return
        val victim = if (targetUri != null) {
            album.albumShots.value.firstOrNull { it.uri == targetUri }
        } else {
            album.albumShots.value.getOrNull(album.albumIndex.value)
        }
        val uri = victim?.uri ?: targetUri
        if (uri != null) {
            removeShot(uri)
            toast(ctx, "已删除")
        }
    }

    /** 排序 / 筛选（相册页眉「新到舊 ▾｜全部（14）」）：重排可见列表并把光标收回第一格。 */
    fun applyView() {
        val pickAvatar = overlays.modal.value.albumPickAvatarMode()
        val filter = album.albumFilter.value
        val storage = album.albumStorage.value
        val list = album.albumRaw.value.filter {
            (pickAvatar || filter == 0 || (filter == 1 && !it.isVideo) || (filter == 2 && it.isVideo)) &&
                (storage == 0 || (storage == 1 && !it.external) || (storage == 2 && it.external)) &&
                (!pickAvatar || !it.isVideo)
        }
        album.albumShots.value = if (album.albumSortNewest.value) {
            list.sortedByDescending { it.taken }
        } else {
            list.sortedBy { it.taken }
        }
        album.albumIndex.value = 0
        val last = album.albumShots.value.lastIndex
        when (val cur = overlays.modal.value) {
            is OverlayState.AlbumViewing -> if (cur.index > last) {
                overlays.modal.value = if (cur.pickAvatar) OverlayState.AlbumPickAvatar else null
            }
            is OverlayState.AlbumMenu -> {
                val v = cur.viewing
                if (v != null && v.index > last) {
                    overlays.modal.value = cur.copy(viewing = null)
                }
            }
            else -> Unit
        }
    }

    /** 选择面板的 8 行：0/1 排序，2/3/4 类型，5/6/7 存储；A 或点行应用后关闭。 */
    fun pickSel(i: Int) {
        sfx.play(Slot.CONFIRM)
        when (i) {
            0 -> album.albumSortNewest.value = true
            1 -> album.albumSortNewest.value = false
            2 -> album.albumFilter.value = 0
            3 -> album.albumFilter.value = 1
            4 -> album.albumFilter.value = 2
            5 -> album.albumStorage.value = 0
            6 -> album.albumStorage.value = 1
            7 -> album.albumStorage.value = 2
        }
        val cur = overlays.modal.value as? OverlayState.AlbumSelect
        if (cur != null) {
            overlays.modal.value = if (cur.pickAvatar) OverlayState.AlbumPickAvatar else null
        }
        applyView()
    }

    fun open(pickAvatar: Boolean = false) {
        val cur = overlays.modal.value
        val albumModal = cur == null || cur is OverlayState.AlbumPickAvatar || cur is OverlayState.AlbumSelect ||
            cur is OverlayState.AlbumViewing || cur is OverlayState.AlbumMenu
        if (albumModal) {
            overlays.modal.value = if (pickAvatar) OverlayState.AlbumPickAvatar else null
        }
        pageState.value = Page.ALBUM
        album.albumLoading.value = true
        album.albumIndex.value = 0
        scope.launch {
            album.albumRaw.value = Gallery.load(ctx)
            applyView()
            album.albumLoading.value = false
        }
    }

    /** 相册选头像模式的确认：把当前预览的图片设为头像并回到主页。 */
    fun confirmAvatarShot(shot: Gallery.Shot?) {
        if (shot == null || shot.isVideo) return
        sfx.play(Slot.CONFIRM)
        saveAvatarFromUri(ctx, scope, shot.uri)
        val cur = overlays.modal.value
        if (cur is OverlayState.AlbumViewing || cur is OverlayState.AlbumPickAvatar) {
            overlays.modal.value = null
        }
        pageState.value = Page.HOME
    }

    private fun removeShot(uri: android.net.Uri) {
        val remaining = album.albumShots.value.filterNot { it.uri == uri }
        album.albumShots.value = remaining
        album.albumRaw.value = album.albumRaw.value.filterNot { it.uri == uri }
        if (album.albumIndex.value > remaining.lastIndex) {
            album.albumIndex.value = remaining.lastIndex.coerceAtLeast(0)
        }
        val last = remaining.lastIndex
        when (val cur = overlays.modal.value) {
            is OverlayState.AlbumViewing -> if (cur.index > last) {
                overlays.modal.value = if (cur.pickAvatar) OverlayState.AlbumPickAvatar else null
            }
            is OverlayState.AlbumMenu -> {
                val v = cur.viewing
                if (v != null && v.index > last) {
                    overlays.modal.value = if (last >= 0) cur.copy(viewing = v.copy(index = last)) else cur.copy(viewing = null)
                }
            }
            else -> Unit
        }
    }
}