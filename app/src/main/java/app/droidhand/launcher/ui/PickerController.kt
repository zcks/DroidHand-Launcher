package app.droidhand.launcher.ui

import android.content.Context
import android.net.Uri
import android.os.Environment
import app.droidhand.launcher.data.ConfigBackup
import app.droidhand.launcher.data.FrameGenManager
import app.droidhand.launcher.data.Sfx
import app.droidhand.launcher.data.Slot
import app.droidhand.launcher.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 内置文件/目录选择器控制器（替代系统 DocumentsUI，见 FilePickerOverlay.kt）。
 * 负责字体 / 封面 / 头像 / 配置导入导出 / 音效 / 扫描目录的选择与落盘。
 */
internal class PickerController(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val sfx: Sfx,
    private val picker: PickerUiState,
    private val overlays: OverlayUiState,
) {
    private fun pickModal(): OverlayState.Pick? = overlays.modal.value as? OverlayState.Pick

    fun saveCoverFromUri(key: String, uri: Uri) {
        val prefix = "cv" + Math.abs(key.hashCode()).toString(16) + "_"
        val name = prefix + System.currentTimeMillis()
        scope.launch {
            val path = withContext(Dispatchers.IO) {
                val p = Store.importImage(ctx, uri, "covers", name)
                if (p != null) {
                    // 清掉同一游戏的旧封面文件（新路径带时间戳，图片缓存才会刷新）
                    File(ctx.filesDir, "covers").listFiles()
                        ?.filter { it.isFile && it.name.startsWith(prefix) && it.name != File(p).name }
                        ?.forEach { it.delete() }
                }
                p
            }
            if (path != null) Store.update { it.copy(covers = it.covers + (key to path)) }
            else toast(ctx, "这张图读不出来，换一张试试")
        }
    }

    fun allowed(f: File, mode: String): Boolean = when (mode) {
        "font", "symbols" -> f.isFile && (f.name.lowercase().endsWith(".ttf") ||
            f.name.lowercase().endsWith(".otf") || f.name.lowercase().endsWith(".ttc"))
        "cover", "avatar" -> f.isFile && f.name.substringAfterLast('.', "").lowercase() in
            setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")
        "import_cfg" -> f.isFile && f.name.lowercase().endsWith(".zip")
        "theme_import" -> f.isFile && f.name.lowercase().endsWith(".json")
        "frame_dll" -> f.isFile && f.name.lowercase().endsWith(".dll")
        "export_cfg", "tree", "soundpack" -> f.isDirectory
        "sfx_move", "sfx_confirm", "sfx_back" ->
            f.isFile && f.name.substringAfterLast('.', "").lowercase() in setOf("wav", "ogg", "mp3", "m4a", "flac")
        else -> true
    }

    fun title(mode: String): String = when (mode) {
        "font" -> "选择字体文件"
        "symbols" -> "选择符号字体（symbols.ttf）"
        "cover" -> "选择封面图片"
        "avatar" -> "选择头像图片"
        "tree" -> "选择扫描目录"
        "export_cfg" -> "导出配置到目录"
        "import_cfg" -> "选择配置备份"
        "theme_import" -> "选择主题方案 JSON"
        "frame_dll" -> "选择 Lossless.dll"
        "soundpack" -> "选择音效包文件夹"
        "sfx_move" -> "选择移动音效"
        "sfx_confirm" -> "选择确认音效"
        "sfx_back" -> "选择返回音效"
        else -> "选择文件"
    }

    fun dirLabel(mode: String): String = when (mode) {
        "tree" -> "选此目录"
        "export_cfg" -> "导出到这里"
        "soundpack" -> "导入此文件夹"
        else -> "打开 / 确定"
    }

    /** 已挂载的存储卷根目录（内部存储 / TF 卡等），优先内部存储。 */
    private fun storageVolumeRoots(): List<File> {
        val out = LinkedHashSet<String>()
        try {
            val sm = ctx.getSystemService(android.os.storage.StorageManager::class.java)
            sm?.storageVolumes?.sortedByDescending { it.isPrimary }?.forEach { v ->
                val mounted = v.state == Environment.MEDIA_MOUNTED ||
                    v.state == Environment.MEDIA_MOUNTED_READ_ONLY
                if (!mounted) return@forEach
                val d = try { v.directory } catch (_: Exception) { null } ?: return@forEach
                if (d.isDirectory) out.add(d.absolutePath)
            }
        } catch (_: Exception) {
        }
        val primary = Environment.getExternalStorageDirectory()
        if (primary.isDirectory) out.add(primary.absolutePath)
        return out.map { File(it) }
    }

    /** /storage 与其中的 emulated / self 对普通应用不可列出（只能穿过），用存储卷列表代替。 */
    private fun isVirtualStorageDir(dir: File): Boolean {
        val p = dir.absolutePath
        return p == "/storage" || p == "/storage/emulated" || p == "/storage/self"
    }

    fun load(dir: File) {
        val mode = pickModal()?.mode ?: return
        val virtualRoot = isVirtualStorageDir(dir)
        val list = if (virtualRoot) {
            storageVolumeRoots()
        } else try {
            dir.listFiles()
                ?.filter { if (it.isDirectory) !it.name.startsWith(".") else allowed(it, mode) }
                ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        val dirMode = mode == "tree" || mode == "export_cfg" || mode == "soundpack"
        val idx = if (list.isEmpty() && dirMode) -1 else 0
        val err = if (list.isEmpty()) {
            if (Environment.isExternalStorageManager()) {
                // 选目录的模式只列子文件夹，所以「空」其实是「没有子文件夹」；别让用户以为目录里真没东西。
                if (dirMode) "这里没有子文件夹，可以直接点「${dirLabel(mode)}」" else "这个目录没有可用文件"
            } else {
                "无法读取目录：请先在「设置 → 所有文件访问权限」里授权"
            }
        } else {
            null
        }
        val shownDir = if (virtualRoot) File("/storage") else dir
        overlays.modal.value = OverlayState.Pick(mode = mode, dir = shownDir, entries = list, index = idx, error = err)
        if (!virtualRoot) Store.update { it.copy(recentDir = dir.absolutePath) }
    }

    fun open(mode: String) {
        sfx.play(Slot.CONFIRM)
        val recent = Store.state.value.recentDir?.let { File(it) }?.let { d ->
            // 之前的版本可能把 .thumbnails 之类隐藏目录记成最近目录，往上找到可见目录。
            var cur = d
            while (cur.name.startsWith(".") && cur.parentFile != null) cur = cur.parentFile!!
            cur.takeIf { it.isDirectory && it.canRead() }
        }
        val start = if (mode == "frame_dll") {
            // Lossless.dll 常见放置目录优先，找不到再退回 Download / 外部存储根 / 最近目录。
            listOf(
                File(Environment.getExternalStorageDirectory(), "DroidHand"),
                File(Environment.getExternalStorageDirectory(), "Download"),
                Environment.getExternalStorageDirectory(),
                recent,
            ).firstOrNull { it != null && it.isDirectory } ?: recent ?: Environment.getExternalStorageDirectory()
        } else {
            recent ?: Environment.getExternalStorageDirectory()
        }
        overlays.modal.value = OverlayState.Pick(mode = mode, dir = start, entries = emptyList())
        load(start)
    }

    fun goUp() {
        val dir = pickModal()?.dir ?: return
        // 已经在合成的存储卷根（/storage）时不再往上走。
        if (dir.absolutePath == "/storage") return
        val parent = dir.parentFile
        if (parent != null && parent.exists()) load(parent)
    }

    fun pickFile(mode: String, f: File) {
        val uri = Uri.fromFile(f)
        when (mode) {
            "font" -> scope.launch {
                val path = withContext(Dispatchers.IO) { Store.importFont(ctx, uri) }
                if (path == null) toast(ctx, "这个字体读不出来") else {
                    Store.update { it.copy(fontPath = path) }
                    toast(ctx, "字体已启用")
                }
            }
            "symbols" -> scope.launch {
                val path = withContext(Dispatchers.IO) { Store.importSymbolFont(ctx, uri) }
                if (path == null) toast(ctx, "这个符号字体读不出来") else {
                    Store.update { it.copy(symbolFontPath = path) }
                    toast(ctx, "符号字体已启用")
                }
            }
            "cover" -> {
                val key = picker.pendingCover.value
                picker.pendingCover.value = null
                if (key != null) saveCoverFromUri(key, uri)
            }
            "avatar" -> saveAvatarFromUri(ctx, scope, uri)
            "import_cfg" -> scope.launch {
                val r = withContext(Dispatchers.IO) { ConfigBackup.import(ctx, uri) }
                toast(ctx, r.message)
            }
            "theme_import" -> {
                try {
                    val text = f.readText()
                    val arr = org.json.JSONArray(text)
                    val cur = try { org.json.JSONArray(Store.state.value.themePresetsJson.ifBlank { "[]" }) } catch (_: Exception) { org.json.JSONArray() }
                    var added = 0
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        if (o.optString("id").isBlank()) o.put("id", "imp${System.currentTimeMillis()}_$i")
                        cur.put(o); added++
                    }
                    Store.update { it.copy(themePresetsJson = cur.toString()) }
                    toast(ctx, "已导入 $added 个主题方案")
                } catch (e: Exception) {
                    toast(ctx, "主题方案文件无效：${e.message}")
                }
            }
            "frame_dll" -> scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        val target = FrameGenManager.losslessTarget()
                        if (f.canonicalPath == target.canonicalPath) {
                            target.isFile && target.length() > 0L
                        } else {
                            target.parentFile?.mkdirs()
                            f.copyTo(target, overwrite = true)
                            target.length() > 0L
                        }
                    } catch (e: Exception) {
                        false
                    }
                }
                val target = FrameGenManager.losslessTarget()
                toast(ctx, if (ok) "已导入 Lossless.dll：${target.absolutePath}" else "导入失败：请检查所有文件访问权限和文件是否可读")
            }
            "sfx_move", "sfx_confirm", "sfx_back" -> {
                val slot = mode.removePrefix("sfx_")
                scope.launch {
                    val path = withContext(Dispatchers.IO) { Store.importSound(ctx, uri, slot) }
                    if (path == null) {
                        toast(ctx, "这个音频读不出来")
                    } else {
                        Store.update { s ->
                            when (slot) {
                                "move" -> s.copy(sfxMove = path)
                                "confirm" -> s.copy(sfxConfirm = path)
                                else -> s.copy(sfxBack = path)
                            }
                        }
                        toast(ctx, "音效已替换")
                    }
                }
            }
        }
    }

    fun confirm(f: File) {
        val cur = pickModal() ?: return
        if (f.isDirectory) {
            load(f)
        } else if (allowed(f, cur.mode)) {
            overlays.modal.value = null
            pickFile(cur.mode, f)
        }
    }

    fun chooseDir() {
        val cur = pickModal() ?: return
        val mode = cur.mode
        val dir = cur.dir
        when (mode) {
            "tree" -> {
                overlays.modal.value = null
                val path = dir.absolutePath
                Store.update { s -> if (s.roots.contains(path)) s else s.copy(roots = s.roots + path) }
                toast(ctx, "已添加扫描目录：$path")
            }
            "export_cfg" -> {
                overlays.modal.value = null
                val file = File(dir, "droidhand-config-${System.currentTimeMillis() / 1000}.zip")
                scope.launch {
                    val r = withContext(Dispatchers.IO) { ConfigBackup.export(ctx, Uri.fromFile(file)) }
                    toast(ctx, if (r.ok) "配置已导出：${file.absolutePath}" else r.message)
                }
            }
            "soundpack" -> {
                overlays.modal.value = null
                scope.launch {
                    val taken = withContext(Dispatchers.IO) { Store.importSoundPack(ctx, dir) }
                    toast(ctx, if (taken > 0) "已导入 $taken 个音效" else "没有找到 move / confirm / back 音效文件")
                }
            }
        }
    }
}