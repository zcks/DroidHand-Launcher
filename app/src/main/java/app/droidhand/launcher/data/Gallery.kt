package app.droidhand.launcher.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
        /** 排序/显示时间（毫秒）：优先 DATE_TAKEN，缺失回退 DATE_ADDED。 */
        val taken: Long,
        val name: String,
        /** 是否在可移除的外接卷（SD 卡 / U 盘）上；内部存储为 false。 */
        val external: Boolean = false,
        /** 所属文件夹的稳定 key：VOLUME_NAME|RELATIVE_PATH（已去首尾斜杠）。 */
        val bucketKey: String = "",
        /** 文件夹显示名（相对路径最后一级；根目录为「其他」）。 */
        val bucketName: String = "",
        /** 相对路径（如 DCIM/Camera），用于文件夹管理副标题。 */
        val relativePath: String = "",
    )

    const val PERM_NONE = 0
    const val PERM_PARTIAL = 1
    const val PERM_FULL = 2

    /** 相册媒体读取权限状态：0 未授权 / 1 仅部分照片（Android 14 部分访问或只授权图片/视频之一）/ 2 完整。 */
    fun permissionState(ctx: Context): Int {
        fun ok(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT >= 34 -> {
                val img = ok(Manifest.permission.READ_MEDIA_IMAGES)
                val vid = ok(Manifest.permission.READ_MEDIA_VIDEO)
                val sel = ok(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                when {
                    img && vid -> PERM_FULL
                    img || vid || sel -> PERM_PARTIAL
                    else -> PERM_NONE
                }
            }
            Build.VERSION.SDK_INT >= 33 -> {
                val img = ok(Manifest.permission.READ_MEDIA_IMAGES)
                val vid = ok(Manifest.permission.READ_MEDIA_VIDEO)
                when {
                    img && vid -> PERM_FULL
                    img || vid -> PERM_PARTIAL
                    else -> PERM_NONE
                }
            }
            else -> if (ok(Manifest.permission.READ_EXTERNAL_STORAGE)) PERM_FULL else PERM_NONE
        }
    }

    private const val IMAGE = MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
    private const val VIDEO = MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO

    /** 读取 MediaStore 里全部图片/视频（不截断；图片由 Coil 懒加载，元数据本身很轻）。 */
    suspend fun load(ctx: Context): List<Shot> = withContext(Dispatchers.IO) {
        val out = ArrayList<Shot>(256)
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
                "datetaken",
            )
            val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN ($IMAGE,$VIDEO)"
            val order = "${MediaStore.Files.FileColumns.DATE_ADDED} DESC"
            ctx.contentResolver.query(collection, projection, selection, null, order)?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val typeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val dateCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
                val takenCol = c.getColumnIndex("datetaken")
                val nameCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val durCol = c.getColumnIndex(MediaStore.Files.FileColumns.DURATION)
                val volCol = c.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME)
                val relCol = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val type = c.getInt(typeCol)
                    // VOLUME_NAME 为 external_primary 是内部存储；其余卷名（如 1234-5678）是 SD 卡 / U 盘。
                    // 个别 ROM 不给 VOLUME_NAME 时按内部存储处理。
                    val vol = if (volCol >= 0 && !c.isNull(volCol)) c.getString(volCol).orEmpty() else ""
                    val rel = if (relCol >= 0 && !c.isNull(relCol)) c.getString(relCol).orEmpty() else ""
                    val external = vol.isNotEmpty() && vol != MediaStore.VOLUME_EXTERNAL_PRIMARY
                    val relClean = rel.trim('/')
                    val folderName = relClean.substringAfterLast('/').ifBlank {
                        if (relClean.isBlank()) "其他" else relClean
                    }
                    val dateAdded = c.getLong(dateCol) * 1000L
                    val dateTakenRaw = if (takenCol >= 0 && !c.isNull(takenCol)) c.getLong(takenCol) else 0L
                    // 大多数 ROM 的 DATE_TAKEN 是毫秒；个别设备按秒存，做一次量级兜底。
                    val dateTaken = if (dateTakenRaw in 1 until 10_000_000_000L) dateTakenRaw * 1000L else dateTakenRaw
                    out.add(
                        Shot(
                            uri = android.content.ContentUris.withAppendedId(collection, id),
                            isVideo = type == VIDEO,
                            durationMs = if (durCol >= 0 && !c.isNull(durCol)) c.getLong(durCol) else 0L,
                            taken = if (dateTaken > 0) dateTaken else dateAdded,
                            name = c.getString(nameCol) ?: "",
                            external = external,
                            bucketKey = "$vol|$relClean",
                            bucketName = folderName,
                            relativePath = relClean,
                        )
                    )
                }
            }
        } catch (e: Exception) {
            // 权限被拒 / ROM 限制 MediaStore 时留空，页面会显示权限/空状态提示
        }
        out
    }

    /**
     * 删除一条媒体：Android 11+ 必须走系统确认弹窗（createDeleteRequest），
     * 这里返回它的 IntentSender，调用方用 launcher.launch(IntentSenderRequest) 发起。
     */
    fun deleteRequest(ctx: Context, shot: Shot): android.content.IntentSender? =
        deleteRequest(ctx, listOf(shot.uri))

    /** 批量删除：一次系统确认框可列出多个 URI。 */
    fun deleteRequest(ctx: Context, uris: List<Uri>): android.content.IntentSender? = try {
        if (uris.isEmpty()) null
        else MediaStore.createDeleteRequest(ctx.contentResolver, uris).intentSender
    } catch (e: Exception) {
        null
    }

    private val thumbCache = object : android.util.LruCache<String, android.graphics.Bitmap>(48) {}

    /** 内存吃紧 / 界面退到后台时释放缩略图与 Coil 内存缓存，降低被 LMK 选中的概率。 */
    fun trimMemory(ctx: Context) {
        try { thumbCache.evictAll() } catch (_: Throwable) {}
        try { coil.Coil.imageLoader(ctx.applicationContext).memoryCache?.clear() } catch (_: Throwable) {}
    }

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
