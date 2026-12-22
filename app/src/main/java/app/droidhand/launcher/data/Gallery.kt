package app.droidhand.launcher.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 相册数据源：直接查系统 MediaStore（external），图片 + 视频一起读，按添加时间倒序。
 * 以前走文件系统扫 DCIM / Pictures 这几个固定目录、只认图片；现在按系统相册的口径来：
 * 相机、截图、下载、录屏、聊天软件存下来的图/视频都能看到。
 */
object Gallery {

    data class Shot(
        /** 直接拿 content:// 给 Coil 加载（图片），视频另走缩略图。 */
        val uri: Uri,
        val isVideo: Boolean,
        /** 视频时长（毫秒），图片为 0。 */
        val durationMs: Long,
        val taken: Long,
        val name: String,
        /** 是否在可移除的外接卷（SD 卡 / U 盘）上；内部存储为 false。 */
        val external: Boolean = false,
    )

    private const val IMAGE = MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
    private const val VIDEO = MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO

    /** 新的在前，最多 [limit] 条（够翻就行，太多只会拖慢首屏）。 */
    suspend fun load(ctx: Context, limit: Int = 500): List<Shot> = withContext(Dispatchers.IO) {
        val out = ArrayList<Shot>(128)
        try {
            val collection = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.MEDIA_TYPE,
                MediaStore.Files.FileColumns.DATE_ADDED,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.DURATION,
                MediaStore.MediaColumns.VOLUME_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH,
            )
            val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN ($IMAGE,$VIDEO)"
            val order = "${MediaStore.Files.FileColumns.DATE_ADDED} DESC"
            ctx.contentResolver.query(collection, projection, selection, null, order)?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val typeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val dateCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val durCol = c.getColumnIndex(MediaStore.Files.FileColumns.DURATION)
                val volCol = c.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME)
                val relCol = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                while (c.moveToNext() && out.size < limit) {
                    val id = c.getLong(idCol)
                    val type = c.getInt(typeCol)
                    // VOLUME_NAME 为 external_primary 是内部存储；其余卷名（如 1234-5678）是 SD 卡 / U 盘。
                    // 个别 ROM 不给 VOLUME_NAME 时退回 RELATIVE_PATH：不在 /storage/emulated 下视为外接。
                    val vol = if (volCol >= 0 && !c.isNull(volCol)) c.getString(volCol).orEmpty() else ""
                    val rel = if (relCol >= 0 && !c.isNull(relCol)) c.getString(relCol).orEmpty() else ""
                    val external = when {
                        vol.isNotEmpty() -> vol != MediaStore.VOLUME_EXTERNAL_PRIMARY
                        // RELATIVE_PATH 是相对路径（如 DCIM/Camera/），不能用来区分内部/外接卷；
                        // ROM 不给 VOLUME_NAME 时按内部存储处理。
                        else -> false
                    }
                    out.add(
                        Shot(
                            uri = android.content.ContentUris.withAppendedId(collection, id),
                            isVideo = type == VIDEO,
                            durationMs = if (durCol >= 0 && !c.isNull(durCol)) c.getLong(durCol) else 0L,
                            // DATE_ADDED 是秒，乘 1000 换成毫秒，和界面上的时间格式化对齐
                            taken = c.getLong(dateCol) * 1000L,
                            name = c.getString(nameCol) ?: "",
                            external = external,
                        )
                    )
                }
            }
        } catch (e: Exception) {
            // 权限被拒 / ROM 限制 MediaStore 时留空，页面会显示"相册里还没有内容"
        }
        out
    }

    /**
     * 删除一条媒体：Android 11+ 必须走系统确认弹窗（createDeleteRequest），
     * 这里返回它的 IntentSender，调用方用 launcher.launch(IntentSenderRequest) 发起。
     */
    fun deleteRequest(ctx: Context, shot: Shot): android.content.IntentSender? = try {
        MediaStore.createDeleteRequest(ctx.contentResolver, listOf(shot.uri)).intentSender
    } catch (e: Exception) {
        null
    }

    private val thumbCache = object : android.util.LruCache<String, android.graphics.Bitmap>(48) {}

    /** 系统相册里的视频缩略图（API 29+ 的 loadThumbnail），失败返回 null；带简单 LRU 缓存。 */
    suspend fun videoThumb(ctx: Context, shot: Shot): android.graphics.Bitmap? {
        val key = shot.uri.toString()
        thumbCache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                ctx.contentResolver.loadThumbnail(shot.uri, android.util.Size(480, 270), null)
                    ?.also { thumbCache.put(key, it) }
            } catch (e: Exception) {
                null
            }
        }
    }
}
