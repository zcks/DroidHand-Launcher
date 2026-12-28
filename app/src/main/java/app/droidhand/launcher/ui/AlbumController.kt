package app.droidhand.launcher.ui

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import androidx.compose.runtime.MutableState
import app.droidhand.launcher.data.Gallery
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    // ---- 内置视频播放（MediaPlayer + TextureView） ----
    private var videoMp: MediaPlayer? = null
    private var videoSurface: Surface? = null
    private var videoShot: Gallery.Shot? = null
    private var videoTicker: Job? = null
    private var videoHideJob: Job? = null
    private var videoAutoPlay = false

    fun setVideoSurface(surface: Surface?) {
        videoSurface = surface
        val mp = videoMp ?: return
        try {
            if (surface == null) mp.setSurface(null) else mp.setSurface(surface)
        } catch (_: Exception) {
        }
    }

    private fun resetVideoState() {
        videoTicker?.cancel(); videoTicker = null
        videoHideJob?.cancel(); videoHideJob = null
        album.videoUri.value = null
        album.videoPrepared.value = false
        album.videoPlaying.value = false
        album.videoEnded.value = false
        album.videoControlsVisible.value = true
        album.videoPositionMs.value = 0L
        album.videoDurationMs.value = 0L
        album.videoAspect.value = 16f / 9f
    }

    private fun startVideoTicker() {
        videoTicker?.cancel()
        videoTicker = scope.launch {
            while (true) {
                delay(250L)
                val mp = videoMp ?: break
                if (!album.videoPlaying.value) continue
                try {
                    album.videoPositionMs.value = mp.currentPosition.toLong().coerceAtLeast(0L)
                } catch (_: Exception) {
                    break
                }
            }
        }
    }

    private fun scheduleHideVideoControls() {
        videoHideJob?.cancel()
        if (!album.videoPlaying.value || album.videoEnded.value) return
        videoHideJob = scope.launch {
            delay(3_000L)
            if (album.videoPlaying.value && album.videoPrepared.value && !album.videoEnded.value) {
                album.videoControlsVisible.value = false
            }
        }
    }

    fun showVideoControls() {
        album.videoControlsVisible.value = true
        if (album.videoPlaying.value && !album.videoEnded.value) scheduleHideVideoControls()
    }

    fun toggleVideoControls() {
        if (album.videoControlsVisible.value) {
            videoHideJob?.cancel()
            album.videoControlsVisible.value = false
        } else {
            showVideoControls()
        }
    }

    /** 开始内置播放（先显示封面，按 A 后由这里准备并自动起播）。 */
    fun startVideo(shot: Gallery.Shot) {
        if (shot.isVideo) {
            videoMp?.let { runCatching { it.reset(); it.release() } }
            videoMp = null
            resetVideoState()
            album.videoUri.value = shot.uri
            album.videoDurationMs.value = shot.durationMs
            videoShot = shot
            videoAutoPlay = true
            val mp = MediaPlayer()
            videoMp = mp
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                mp.setDataSource(ctx, shot.uri)
                videoSurface?.let { runCatching { mp.setSurface(it) } }
                mp.setOnPreparedListener { player ->
                    if (videoMp !== player) return@setOnPreparedListener
                    album.videoPrepared.value = true
                    val d = runCatching { player.duration }.getOrDefault(0)
                    if (d > 0) album.videoDurationMs.value = d.toLong()
                    val w = runCatching { player.videoWidth }.getOrDefault(0)
                    val h = runCatching { player.videoHeight }.getOrDefault(0)
                    if (w > 0 && h > 0) album.videoAspect.value = w.toFloat() / h.toFloat()
                    videoSurface?.let { s -> runCatching { player.setSurface(s) } }
                    if (videoAutoPlay) {
                        videoAutoPlay = false
                        runCatching { player.start() }.onSuccess {
                            album.videoPlaying.value = true
                            album.videoEnded.value = false
                            startVideoTicker()
                            scheduleHideVideoControls()
                        }.onFailure {
                            album.videoPlaying.value = false
                            album.videoControlsVisible.value = true
                        }
                    }
                }
                mp.setOnCompletionListener { player ->
                    if (videoMp !== player) return@setOnCompletionListener
                    album.videoPlaying.value = false
                    album.videoEnded.value = true
                    album.videoPositionMs.value = album.videoDurationMs.value
                    album.videoControlsVisible.value = true
                    videoHideJob?.cancel()
                }
                mp.setOnErrorListener { player, _, _ ->
                    if (videoMp !== player) return@setOnErrorListener true
                    val failed = videoShot
                    stopVideo()
                    if (failed != null) {
                        toast(ctx, "内置播放器无法播放，改用系统播放器")
                        playExternal(failed)
                    }
                    true
                }
                mp.prepareAsync()
            } catch (e: Exception) {
                stopVideo()
                toast(ctx, "内置播放器打不开，改用系统播放器")
                playExternal(shot)
            }
        }
    }

    fun toggleVideoPlay() {
        val mp = videoMp ?: return
        if (!album.videoPrepared.value) return
        if (album.videoEnded.value) {
            runCatching { mp.seekTo(0); mp.start() }.onSuccess {
                album.videoEnded.value = false
                album.videoPlaying.value = true
                album.videoPositionMs.value = 0L
                album.videoControlsVisible.value = true
                startVideoTicker()
                scheduleHideVideoControls()
            }
        } else if (album.videoPlaying.value) {
            runCatching { mp.pause() }
            album.videoPlaying.value = false
            album.videoControlsVisible.value = true
            videoHideJob?.cancel()
        } else {
            runCatching { mp.start() }.onSuccess {
                album.videoPlaying.value = true
                album.videoControlsVisible.value = true
                startVideoTicker()
                scheduleHideVideoControls()
            }
        }
    }

    fun pauseVideo() {
        val mp = videoMp ?: return
        if (album.videoPlaying.value) {
            runCatching { mp.pause() }
            album.videoPlaying.value = false
            album.videoControlsVisible.value = true
            videoHideJob?.cancel()
        }
    }

    fun seekVideoBy(deltaMs: Long) {
        val mp = videoMp ?: return
        if (!album.videoPrepared.value) return
        val dur = album.videoDurationMs.value
        val cur = runCatching { mp.currentPosition.toLong() }.getOrDefault(album.videoPositionMs.value)
        val max = if (dur > 0) dur else (cur + deltaMs).coerceAtLeast(0L)
        val target = (cur + deltaMs).coerceIn(0L, max)
        runCatching { mp.seekTo(target.toInt()) }
        album.videoPositionMs.value = target
        if (album.videoEnded.value && target < dur) album.videoEnded.value = false
        album.videoControlsVisible.value = true
        if (album.videoPlaying.value) scheduleHideVideoControls()
    }

    fun seekVideoTo(ms: Long) {
        val mp = videoMp ?: return
        if (!album.videoPrepared.value) return
        val dur = album.videoDurationMs.value
        val target = if (dur > 0) ms.coerceIn(0L, dur) else ms.coerceAtLeast(0L)
        runCatching { mp.seekTo(target.toInt()) }
        album.videoPositionMs.value = target
        if (album.videoEnded.value && target < dur) album.videoEnded.value = false
        album.videoControlsVisible.value = true
        if (album.videoPlaying.value) scheduleHideVideoControls()
    }

    fun stopVideo() {
        videoTicker?.cancel(); videoTicker = null
        videoHideJob?.cancel(); videoHideJob = null
        val mp = videoMp
        videoMp = null
        if (mp != null) {
            runCatching {
                mp.setOnPreparedListener(null)
                mp.setOnCompletionListener(null)
                mp.setOnErrorListener(null)
                mp.reset()
                mp.release()
            }
        }
        videoShot = null
        videoAutoPlay = false
        resetVideoState()
    }

    /** 关掉选项菜单，回到它底下的预览（或网格）。 */
    private fun closeMenuToView(menu: OverlayState.AlbumMenu?) {
        if (overlays.modal.value is OverlayState.AlbumMenu) overlays.modal.value = menu?.viewing
    }

    // ---- 相册多选：−（SELECT / MENU）或页眉「多选」进入 ----

    fun enterAlbumSelect() {
        if (overlays.modal.value.albumPickAvatarMode()) return
        album.albumSelect.value = true
        album.albumSel.value = emptySet()
        album.albumRailFocused.value = false
        sfx.play(Slot.MOVE)
    }

    /** 触屏长按卡片：直接进入多选并勾选该项。 */
    fun enterAlbumSelectWith(shot: Gallery.Shot) {
        if (overlays.modal.value.albumPickAvatarMode()) return
        album.albumSelect.value = true
        album.albumSel.value = setOf(shot.uri.toString())
        album.albumRailFocused.value = false
        sfx.play(Slot.MOVE)
    }

    fun exitAlbumSelect() {
        if (!album.albumSelect.value && album.albumSel.value.isEmpty()) return
        album.albumSelect.value = false
        album.albumSel.value = emptySet()
        album.albumRailFocused.value = false
        sfx.play(Slot.BACK)
    }

    fun toggleAlbumSelect(shot: Gallery.Shot) {
        val key = shot.uri.toString()
        val sel = album.albumSel.value
        album.albumSel.value = if (key in sel) sel - key else sel + key
        sfx.play(Slot.MOVE)
    }

    /** 全选当前可见项；已经全选时再按则清空选择。 */
    fun selectAllAlbum() {
        val all = album.albumShots.value.map { it.uri.toString() }.toSet()
        album.albumSel.value = if (all.isNotEmpty() && album.albumSel.value == all) emptySet() else all
        sfx.play(Slot.MOVE)
    }

    private fun selectedShots(): List<Gallery.Shot> {
        val sel = album.albumSel.value
        return album.albumShots.value.filter { it.uri.toString() in sel }
    }

    /** 批量分享所选：混选图片/视频时用通配类型，纯图片/纯视频时给出对应类型。 */
    fun batchShare() {
        val shots = selectedShots()
        if (shots.isEmpty()) {
            toast(ctx, "先选要分享的项目")
            return
        }
        val type = when {
            shots.all { !it.isVideo } -> "image/*"
            shots.all { it.isVideo } -> "video/*"
            else -> "*/*"
        }
        try {
            val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                this.type = type
                putParcelableArrayListExtra(
                    Intent.EXTRA_STREAM,
                    ArrayList(shots.map { it.uri })
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(send, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            exitAlbumSelect()
        } catch (e: Exception) {
            toast(ctx, "这台机器没有可用的分享应用")
        }
    }

    /** 批量删除所选：有权限的直接删，其余合并进一次系统删除确认弹窗。 */
    fun batchDelete() {
        val shots = selectedShots()
        if (shots.isEmpty()) {
            toast(ctx, "先选要删除的项目")
            return
        }
        scope.launch {
            val direct = withContext(Dispatchers.IO) {
                shots.mapNotNull { shot ->
                    val ok = try {
                        ctx.contentResolver.delete(shot.uri, null, null) > 0
                    } catch (e: Exception) {
                        false
                    }
                    if (ok) shot.uri else null
                }.toSet()
            }
            val failed = shots.filter { it.uri !in direct }
            if (direct.isNotEmpty()) {
                removeShots(direct)
                toast(ctx, "已删除 ${direct.size} 项")
            }
            if (failed.isEmpty()) {
                if (album.albumSelect.value && album.albumSel.value.isEmpty()) exitAlbumSelect()
                return@launch
            }
            val sender = Gallery.deleteRequest(ctx, failed.map { it.uri })
            if (sender == null) {
                toast(ctx, "还有 ${failed.size} 项删不了（系统相册没给权限）")
                if (album.albumSelect.value && album.albumSel.value.isEmpty()) exitAlbumSelect()
            } else {
                album.albumPendingDeleteUris.value = failed.map { it.uri }.toSet()
                launchSystemDelete(sender)
            }
        }
    }

    /** 相册：分享 / 删除 / 取消；多选时是批量分享 / 批量删除 / 全选 / 取消。 */
    fun action(action: String) {
        val menu = overlays.modal.value as? OverlayState.AlbumMenu ?: return
        if (menu.batch) {
            when (action) {
                "share_many" -> {
                    closeMenuToView(menu)
                    sfx.play(Slot.CONFIRM)
                    batchShare()
                }
                "delete_many" -> {
                    closeMenuToView(menu)
                    sfx.play(Slot.CONFIRM)
                    batchDelete()
                }
                "select_all" -> {
                    closeMenuToView(menu)
                    selectAllAlbum()
                }
                "cancel" -> {
                    closeMenuToView(menu)
                    sfx.play(Slot.BACK)
                }
            }
            return
        }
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
                        removeShots(setOf(shot.uri))
                        toast(ctx, "已删除")
                    } else {
                        val sender = Gallery.deleteRequest(ctx, shot)
                        if (sender == null) {
                            toast(ctx, "这张删不了（系统相册没给权限）")
                        } else {
                            album.albumPendingDeleteUris.value = setOf(shot.uri)
                            launchSystemDelete(sender)
                        }
                    }
                }
            }
            "play_external" -> {
                closeMenuToView(menu)
                stopVideo()
                playExternal(shot)
            }
            "cancel" -> {
                closeMenuToView(menu)
            }
        }
    }

    /** 视频：交给系统播放器（内置播放失败或用户从选项菜单选择时使用）。 */
    fun playExternal(shot: Gallery.Shot) {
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

    /** 系统删除确认的结果：成功就把目标从列表里拿掉。 */
    fun onDeleteResult(ok: Boolean) {
        val targets = album.albumPendingDeleteUris.value
        album.albumPendingDeleteUris.value = emptySet()
        if (!ok) return
        val victims = if (targets.isNotEmpty()) {
            targets
        } else {
            setOfNotNull(album.albumShots.value.getOrNull(album.albumIndex.value)?.uri)
        }
        if (victims.isNotEmpty()) {
            removeShots(victims)
            toast(ctx, if (victims.size == 1) "已删除" else "已删除 ${victims.size} 项")
            if (album.albumSelect.value && album.albumSel.value.isEmpty()) exitAlbumSelect()
        }
    }

    /** 排序 / 筛选（相册页眉「新到舊 ▾｜全部（14）」）：重排可见列表；keepUri 保留光标位置。 */
    fun applyView(keepUri: android.net.Uri? = null, keepViewingUri: android.net.Uri? = null) {
        val pickAvatar = overlays.modal.value.albumPickAvatarMode()
        val filter = album.albumFilter.value
        val storage = album.albumStorage.value
        val base = album.albumRaw.value.filter {
            (pickAvatar || filter == 0 || (filter == 1 && !it.isVideo) || (filter == 2 && it.isVideo)) &&
                (storage == 0 || (storage == 1 && !it.external) || (storage == 2 && it.external)) &&
                (!pickAvatar || !it.isVideo)
        }
        val hidden = Store.state.value.albumHiddenFolders.toSet()
        val folderMap = LinkedHashMap<String, AlbumFolder>()
        for (shot in base) {
            val key = shot.bucketKey
            val existing = folderMap[key]
            if (existing == null) {
                folderMap[key] = AlbumFolder(
                    key = key,
                    name = shot.bucketName,
                    path = shot.relativePath,
                    external = shot.external,
                    count = 1,
                    hidden = key in hidden,
                )
            } else {
                folderMap[key] = existing.copy(count = existing.count + 1)
            }
        }
        album.albumFolders.value = folderMap.values.sortedWith(
            compareBy<AlbumFolder>({ it.name.lowercase() }, { it.path.lowercase() }, { it.external })
        )
        val visibleList = base.filterNot { it.bucketKey in hidden }
        val sorted = if (album.albumSortNewest.value) {
            visibleList.sortedByDescending { it.taken }
        } else {
            visibleList.sortedBy { it.taken }
        }
        album.albumShots.value = sorted
        // 多选选择只保留仍在当前可见列表里的项（筛选/媒体库刷新后不留幽灵选择）。
        val visible = sorted.map { it.uri.toString() }.toSet()
        if (album.albumSel.value.any { it !in visible }) {
            album.albumSel.value = album.albumSel.value intersect visible
        }
        val keepIdx = if (keepUri != null) sorted.indexOfFirst { it.uri == keepUri } else -1
        album.albumIndex.value = if (keepIdx >= 0) keepIdx else 0
        when (val cur = overlays.modal.value) {
            is OverlayState.AlbumViewing -> {
                val idx = if (keepViewingUri != null) sorted.indexOfFirst { it.uri == keepViewingUri } else cur.index
                if (idx in sorted.indices) {
                    if (idx != cur.index) overlays.modal.value = cur.copy(index = idx)
                } else {
                    overlays.modal.value = if (cur.pickAvatar) OverlayState.AlbumPickAvatar else null
                }
            }
            is OverlayState.AlbumMenu -> {
                val v = cur.viewing
                if (v != null) {
                    val idx = if (keepViewingUri != null) sorted.indexOfFirst { it.uri == keepViewingUri } else v.index
                    if (idx in sorted.indices) {
                        if (idx != v.index) overlays.modal.value = cur.copy(viewing = v.copy(index = idx))
                    } else {
                        overlays.modal.value = cur.copy(viewing = null)
                    }
                }
            }
            else -> Unit
        }
    }

    /** MediaStore 变化 / 权限变化后的刷新：保留当前光标与预览中的媒体（按 URI 重新定位）。 */
    fun refreshFromStore(preserve: Boolean = true) {
        val curUri = album.albumShots.value.getOrNull(album.albumIndex.value)?.uri
        val viewingUri = when (val cur = overlays.modal.value) {
            is OverlayState.AlbumViewing -> album.albumShots.value.getOrNull(cur.index)?.uri
            is OverlayState.AlbumMenu -> cur.viewing?.let { album.albumShots.value.getOrNull(it.index)?.uri }
            else -> null
        }
        scope.launch {
            val fresh = Gallery.load(ctx)
            album.albumPermission.value = Gallery.permissionState(ctx)
            album.albumRaw.value = fresh
            applyView(
                keepUri = if (preserve) curUri else null,
                keepViewingUri = if (preserve) viewingUri else null,
            )
            album.albumLoading.value = false
        }
    }

    // ---- 左侧选项栏 ----

    fun expandRail(row: Int? = null) {
        if (row != null) album.albumRailIndex.value = row.coerceIn(0, ALBUM_RAIL_ROWS - 1)
        if (Store.state.value.albumRailCollapsed) {
            Store.update { it.copy(albumRailCollapsed = false) }
        }
        album.albumRailFocused.value = true
    }

    fun collapseRail() {
        if (!Store.state.value.albumRailCollapsed) {
            Store.update { it.copy(albumRailCollapsed = true) }
        }
        album.albumRailFocused.value = false
    }

    /** 选项栏 A / 点按：打开文件夹面板、循环值、进多选/选项。 */
    fun activateRailRow(row: Int) {
        album.albumRailIndex.value = row.coerceIn(0, ALBUM_RAIL_ROWS - 1)
        album.albumRailFocused.value = true
        when (row) {
            0 -> openFolders()
            1 -> cycleFilter(1)
            2 -> cycleStorage(1)
            3 -> toggleSort()
            4 -> cycleAlbumCols(1)
            5 -> {
                if (album.albumSelect.value) exitAlbumSelect() else enterAlbumSelect()
            }
            6 -> openOptionsMenu()
        }
    }

    /** 选项栏 ◀▶ / 值两侧箭头：调整当前行值（类型/存储/排序/每行数量）。 */
    fun cycleRailRow(row: Int, dir: Int) {
        when (row) {
            1 -> cycleFilter(dir)
            2 -> cycleStorage(dir)
            3 -> toggleSort()
            4 -> cycleAlbumCols(dir)
            else -> Unit
        }
    }

    fun cycleFilter(dir: Int) {
        val next = ((album.albumFilter.value + dir) % 3 + 3) % 3
        album.albumFilter.value = next
        sfx.play(Slot.MOVE)
        val keep = album.albumShots.value.getOrNull(album.albumIndex.value)?.uri
        applyView(keepUri = keep)
    }

    fun cycleStorage(dir: Int) {
        val next = ((album.albumStorage.value + dir) % 3 + 3) % 3
        album.albumStorage.value = next
        sfx.play(Slot.MOVE)
        val keep = album.albumShots.value.getOrNull(album.albumIndex.value)?.uri
        applyView(keepUri = keep)
    }

    fun openFolders() {
        val pa = overlays.modal.value.albumPickAvatarMode()
        sfx.play(Slot.CONFIRM)
        overlays.modal.value = OverlayState.AlbumSelect(
            sel = 0,
            pickAvatar = pa,
            page = 1,
            folderIndex = 0,
        )
    }

    /** 关闭文件夹面板，回到左侧选项栏。 */
    fun closeFolders() {
        val cur = overlays.modal.value as? OverlayState.AlbumSelect ?: return
        sfx.play(Slot.BACK)
        overlays.modal.value = if (cur.pickAvatar) OverlayState.AlbumPickAvatar else null
        album.albumRailFocused.value = true
    }

    fun openOptionsMenu() {
        if (overlays.modal.value.albumPickAvatarMode()) return
        if (album.albumShots.value.isEmpty()) return
        sfx.play(Slot.MOVE)
        overlays.modal.value = OverlayState.AlbumMenu(
            index = 0,
            viewing = null,
            batch = album.albumSelect.value,
        )
        album.albumRailFocused.value = false
    }

    /** 每行数量 3 / 4 / 5 / 6 循环（dir=-1 反向）。 */
    fun cycleAlbumCols(dir: Int = 1) {
        val cur = Store.state.value.albumCols.coerceIn(3, 6)
        val at = ALBUM_COL_STEPS.indexOf(cur).let { if (it < 0) 0 else it }
        val next = ALBUM_COL_STEPS[((at + dir) % ALBUM_COL_STEPS.size + ALBUM_COL_STEPS.size) % ALBUM_COL_STEPS.size]
        Store.update { it.copy(albumCols = next) }
        sfx.play(Slot.CONFIRM)
        toast(ctx, "每行 $next 列")
    }

    fun toggleSort() {
        album.albumSortNewest.value = !album.albumSortNewest.value
        sfx.play(Slot.MOVE)
        val keep = album.albumShots.value.getOrNull(album.albumIndex.value)?.uri
        applyView(keepUri = keep)
    }

    fun toggleFolder(folder: AlbumFolder) {
        val hidden = Store.state.value.albumHiddenFolders
        val next = if (folder.key in hidden) hidden - folder.key else hidden + folder.key
        Store.update { it.copy(albumHiddenFolders = next) }
        sfx.play(Slot.MOVE)
        val keep = album.albumShots.value.getOrNull(album.albumIndex.value)?.uri
        applyView(keepUri = keep)
    }

    fun showAllFolders() {
        if (Store.state.value.albumHiddenFolders.isEmpty()) return
        Store.update { it.copy(albumHiddenFolders = emptyList()) }
        sfx.play(Slot.CONFIRM)
        val keep = album.albumShots.value.getOrNull(album.albumIndex.value)?.uri
        applyView(keepUri = keep)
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
        album.albumSelect.value = false
        album.albumSel.value = emptySet()
        album.albumRailFocused.value = false
        album.albumPermission.value = Gallery.permissionState(ctx)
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

    private fun removeShots(uris: Set<android.net.Uri>) {
        if (uris.isEmpty()) return
        if (videoShot?.uri in uris) stopVideo()
        val remaining = album.albumShots.value.filterNot { it.uri in uris }
        album.albumShots.value = remaining
        album.albumRaw.value = album.albumRaw.value.filterNot { it.uri in uris }
        val keys = uris.map { it.toString() }.toSet()
        if (album.albumSel.value.any { it in keys }) {
            album.albumSel.value = album.albumSel.value - keys
        }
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
        // 同步文件夹数量/可见列表（保持当前光标）。
        applyView(keepUri = remaining.getOrNull(album.albumIndex.value)?.uri)
    }
}
