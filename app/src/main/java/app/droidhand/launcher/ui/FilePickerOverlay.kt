package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.Environment
import java.io.File

/**
 * 内置文件/目录选择器：替代系统 DocumentsUI（SAF），不依赖外部文件管理器，
 * 记忆上次目录，触屏点一下选中、再点一下进入/确定，手柄上下 + A/B/+ 操作。
 */
@Composable
fun FilePickerOverlay(
    title: String,
    mode: String,
    dir: File,
    entries: List<File>,
    sel: Int,
    error: String?,
    canChooseDir: Boolean,
    dirActionLabel: String,
    onPick: (Int) -> Unit,
    onConfirm: (File) -> Unit,
    onUp: () -> Unit,
    onChooseDir: () -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    val listState = rememberLazyListState()
    // 第 0 项固定是「.. 上一级」，entries[sel] 实际在列表 sel + 1 的位置。
    LaunchedEffect(sel, dir.absolutePath) {
        if (entries.isEmpty()) {
            listState.scrollToItem(0)
        } else {
            listState.animateScrollToItem((sel + 1).coerceIn(0, entries.size))
        }
    }
    // App.kt 在目录可读但没有子文件夹时会往 error 里放「可以直接点…」的提示（不是读取失败）；
    // 只有真正的读取错误才禁用选择当前目录，避免把「在空目录导出/选目录」拦死。
    val chooseBlocked = error != null && !error.startsWith("这里没有子文件夹")
    val chooseAllowed = canChooseDir && !chooseBlocked

    DialogShell(width = DWidth.picker) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 52.dp, vertical = 30.dp)) {
                Text(title, color = c.text, fontSize = DType.title, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(10.dp))
                Text(
                    dir.absolutePath,
                    color = c.sub,
                    fontSize = DType.bodySm,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    when (mode) {
                        "tree" -> "选择包含游戏的扫描目录；进入目标文件夹后点「$dirActionLabel」；按「.. 上一级」到存储根可切换内部存储 / TF 存储卡"
                        "export_cfg" -> "配置文件会存到当前目录，点「$dirActionLabel」即可开始导出"
                        "font" -> "只显示 .ttf / .otf / .ttc 字体文件"
                        "cover", "avatar" -> "只显示图片文件（jpg / png / webp / bmp / gif）"
                        "import_cfg" -> "只显示 .zip 配置备份文件"
                        "frame_dll" -> "只显示 .dll 文件（选择 Lossless.dll 后会复制到 DroidHand/Lossless.dll）"
                        "soundpack" -> "选择包含 move / confirm / back 音频的文件夹，点「$dirActionLabel」导入"
                        "sfx_move", "sfx_confirm", "sfx_back" -> "只显示音频文件（wav / ogg / mp3 / m4a / flac）"
                        else -> "点一下选中，再点一下打开 / 确定"
                    },
                    color = c.sub,
                    fontSize = 21.sp
                )
            }
            DhDivider()

            LazyColumn(Modifier.fillMaxWidth().height(600.dp)) {
                item {
                    Box(
                        Modifier.fillMaxWidth().height(70.dp)
                            .clickable { onUp() }
                            .padding(horizontal = 44.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(".. 上一级", color = c.sub, fontSize = 25.sp)
                    }
                }
                itemsIndexed(entries) { i, f ->
                    val focused = sel == i
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(70.dp)
                            .background(if (focused) c.selectFill else Color.Transparent)
                            .clickable { if (focused) onConfirm(f) else onPick(i) }
                            .padding(horizontal = 44.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (f.isDirectory) "目录" else "文件",
                            color = if (f.isDirectory) c.name else c.sub,
                            fontSize = 20.sp
                        )
                        Spacer(Modifier.width(18.dp))
                        val label = when {
                            f.absolutePath == Environment.getExternalStorageDirectory().absolutePath -> "内部存储"
                            f.parentFile?.absolutePath == "/storage" -> "存储卡 · ${f.name}"
                            else -> f.name
                        }
                        Text(
                            label,
                            color = c.text,
                            fontSize = 25.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (entries.isEmpty()) {
                    item {
                        Box(
                            Modifier.fillMaxWidth().height(140.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                error ?: "这个目录是空的",
                                color = if (chooseBlocked) c.danger else c.sub,
                                fontSize = DType.body
                            )
                        }
                    }
                }
            }

            DhDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 44.dp, vertical = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (canChooseDir) {
                    KeyHint(
                        "+", dirActionLabel, gap = 10.dp, compact = true,
                        enabled = chooseAllowed,
                        onClick = { if (chooseAllowed) onChooseDir() },
                    )
                }
                Spacer(Modifier.weight(1f))
                KeyHint("A", "打开 / 确定", gap = 10.dp, compact = true, onClick = {
                    if (sel == -1) {
                        if (chooseAllowed) onChooseDir()
                    } else {
                        entries.getOrNull(sel)?.let { onConfirm(it) }
                    }
                })
                KeyHint("B", "关闭", gap = 0.dp, compact = true, onClick = { onClose() })
            }
    }
}
