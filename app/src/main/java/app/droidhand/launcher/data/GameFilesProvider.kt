package app.droidhand.launcher.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import java.io.File
import java.io.FileNotFoundException

/**
 * 只读游戏文件 ContentProvider（给 Eden 这类按 DocumentsProvider 约定查询元数据的模拟器用）。
 *
 * Eden 的 SafDocuments / GameMetadata 会按 `document_id` / `_display_name` / `mime_type` / `_size`
 * 四列查询 content:// URI，而 FileProvider 只认识 `_display_name` / `_size` 两列，查询会错位。
 * 这里只暴露共享存储里的单个文件：URI 由 [GameLauncher] 生成，带一次性读授权，不对外导出。
 */
class GameFilesProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = MIME

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val file = fileFor(uri) ?: return null
        val cols = projection?.toList() ?: DEFAULT_COLUMNS
        val cursor = MatrixCursor(cols.toTypedArray(), 1)
        val row = cols.map { col ->
            when (col) {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID -> file.absolutePath
                DocumentsContract.Document.COLUMN_DISPLAY_NAME -> file.name
                DocumentsContract.Document.COLUMN_MIME_TYPE -> MIME
                DocumentsContract.Document.COLUMN_SIZE -> file.length()
                "_data" -> file.absolutePath
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = fileFor(uri) ?: throw FileNotFoundException(uri.toString())
        // 只读打开；写模式一律拒绝。
        if (mode != "r") throw SecurityException("read-only provider")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    private fun fileFor(uri: Uri): File? {
        val rel = uri.pathSegments.joinToString("/")
        if (rel.isEmpty()) return null
        val f = try {
            File("/$rel").canonicalFile
        } catch (_: Exception) {
            return null
        }
        if (!f.isFile) return null
        val p = f.absolutePath
        // 只允许共享存储里的真实文件，避免通过构造 URI 触达应用私有目录。
        if (!p.startsWith("/storage/") && !p.startsWith("/sdcard/")) return null
        return f
    }

    companion object {
        private const val MIME = "application/octet-stream"
        private val DEFAULT_COLUMNS = listOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
    }
}
