package app.droidhand.launcher.ui

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import app.droidhand.launcher.data.AppInfo
import app.droidhand.launcher.data.FrontendExport
import app.droidhand.launcher.data.GameEntry
import app.droidhand.launcher.data.LibItem
import app.droidhand.launcher.data.RootEnhance
import app.droidhand.launcher.data.Settings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 软件信息的五个一级栏目。 */
val INFO_MENUS = listOf("软件信息", "更新软件", "数据管理", "保管保存数据", "其他信息")

/** 一级栏目：五个常规栏目 + 本机新增的「从主页移除 / 添加到主页」（直接改主页游戏栏）。 */
fun infoMenus(onHome: Boolean): List<String> =
    INFO_MENUS + listOf(if (onHome) "从主页移除" else "添加到主页")

/** One focusable row of the right-hand column. The id is what App.kt acts on when A is pressed. */
data class InfoRow(val id: String, val label: String, val value: String? = null, val off: Boolean = false)

private fun sizeText(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", bytes / 1024f / 1024f / 1024f)
    bytes > 0 -> String.format(Locale.US, "%.0f MB", bytes / 1024f / 1024f)
    else -> "未知"
}

/** 原生宿主（Peanuts / Banana）读到的准备状态；没有清单来源时返回 null。 */
private fun hostPrepareRow(g: GameEntry): String? = when (g.readyState) {
    FrontendExport.State.READY -> "已准备（${g.exportSource?.label ?: g.host.label}）"
    FrontendExport.State.PREPARING -> "准备中"
    FrontendExport.State.NEEDS_SETUP -> "需要先在宿主里准备"
    FrontendExport.State.UNKNOWN -> null
}

/** Both columns read from the same list, so keys and taps can never disagree about indices. */
fun infoRows(
    menu: Int,
    g: GameEntry,
    settings: Settings,
    intro: String?,
    introBusy: Boolean,
    onHome: Boolean = true,
    saveSize: String? = null,
    saveHasBackup: Boolean = false,
): List<InfoRow> =
    when (menu) {
        0 -> listOf(
            InfoRow("name", "软件名称", g.name),
            InfoRow("intro", "重新搜刮介绍", if (introBusy) "搜刮中…" else if (intro == null) "未找到" else "已取得"),
            InfoRow("cover", "设置封面"),
            InfoRow("detail", "游戏详情（本体 / 更新 / 追加内容）"),
            InfoRow("eshop", "在线搜索游戏资料"),
            InfoRow("vcard", "游戏卡信息", "本版本不支持", off = true),
            InfoRow("support", "咨询窗口", "本版本不支持", off = true),
            InfoRow("important", "重要信息", "本版本不支持", off = true),
        )
        1 -> buildList {
            add(InfoRow("update_check", "更新软件", "本版本不支持", off = true))
            add(InfoRow("version", "当前版本", g.version ?: "1.0.0"))
            g.publisher?.takeIf { it.isNotBlank() }?.let { add(InfoRow("publisher", "发行商", it)) }
            if (g.addonCount > 0) add(InfoRow("dlc", "追加内容", "${g.addonCount} 个"))
        }
        2 -> buildList {
            add(InfoRow("size", "软件大小", sizeText(g.sizeBytes)))
            add(InfoRow("path", "游戏文件位置", g.path))
            hostPrepareRow(g)?.let { add(InfoRow("prepare", "准备状态", it)) }
        }
        3 -> listOf(
            InfoRow("save", "保管保存数据", saveSize ?: "查看"),
            InfoRow("backup", "备份到本机", "DroidHandSaves"),
            InfoRow("restore", "从备份还原", if (saveHasBackup) "最近一次" else "无备份", off = !saveHasBackup),
        )
        5 -> listOf(
            InfoRow(
                "home_toggle",
                if (onHome) "从主页移除" else "添加到主页",
                if (onHome) "仍保留在「全部游戏」" else "放回主页游戏栏"
            ),
            InfoRow("order_top", "移到最前"),
            InfoRow("order_up", "上移"),
            InfoRow("order_down", "下移"),
        )
        else -> listOf(
            InfoRow("points", "点数方案", "本版本不支持", off = true),
            InfoRow("eshop", "在线搜索游戏资料"),
        )
    }

// 软件信息弹层跟随主题明暗。
// 跟随主题：深色主题下弹层变深、浅色主题下保持浅色（getter 形式，引用点零改动）。
private val Ink: Color @Composable get() = LocalDroidHand.current.text
private val SubInk: Color @Composable get() = LocalDroidHand.current.sub
private val Line: Color @Composable get() = LocalDroidHand.current.divider
private val Sheet: Color @Composable get() = LocalDroidHand.current.surface
private val Card: Color @Composable get() = LocalDroidHand.current.surface
private val Blue: Color @Composable get() = LocalDroidHand.current.name

/**
 * HOME → + on a selected game. 软件信息弹层：
 * a dimmed home screen, the game's icon/name/version on top, five categories on the left, and
 * the focused column's rows on the right, with the same travelling sweep as a selected cover.
 */
@Composable
fun SoftwareInfoSheet(
    game: GameEntry,
    cover: String?,
    settings: Settings,
    intro: String?,
    introBusy: Boolean,
    /** 这个游戏当前是否在主屏游戏栏里：决定第 6 栏是「从主页移除」还是「添加到主页」。 */
    onHome: Boolean = true,
    saveSize: String? = null,
    saveHasBackup: Boolean = false,
    menuIndex: Int,
    rowIndex: Int,
    level: Int,
    onMenu: (Int) -> Unit,
    onRow: (Int) -> Unit,
    onClose: () -> Unit,
    onBack: () -> Unit = {},
) {
    val angle = sweepAngle()
    val menus = infoMenus(onHome)
    val rows = infoRows(menuIndex, game, settings, intro, introBusy, onHome, saveSize, saveHasBackup)
    val rightState = rememberLazyListState()

    LaunchedEffect(menuIndex, rowIndex, level) {
        if (level == 1 && rows.isNotEmpty()) {
            rightState.animateScrollToItem(rowIndex.coerceIn(0, rows.lastIndex))
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(1640.dp)
                .height(940.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Sheet)
        ) {
            // ---- header -------------------------------------------------
            Row(
                Modifier.fillMaxWidth().height(128.dp).padding(horizontal = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val file = cover?.let { File(it) }
                Box(
                    Modifier.size(88.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFE2E2E2)),
                    contentAlignment = Alignment.Center
                ) {
                    if (file != null && file.isFile) {
                        AsyncImage(
                            model = file,
                            contentDescription = game.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(88.dp)
                        )
                    } else {
                        Text(game.name.take(1), color = SubInk, fontSize = 34.sp)
                    }
                }
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        game.name,
                        color = Ink,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        buildString {
                            append("Ver. ")
                            append(game.version ?: "1.0.0")
                            game.titleId?.let { append("  ·  ID ").append(it) }
                        },
                        color = SubInk,
                        fontSize = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 48.dp).height(1.dp).background(Line))

            // ---- body ---------------------------------------------------
            Row(Modifier.weight(1f).padding(top = 18.dp, bottom = 10.dp)) {
                // Left: the five categories.
                Column(
                    Modifier.width(500.dp).fillMaxHeight().padding(horizontal = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    menus.forEachIndexed { i, title ->
                        val on = i == menuIndex
                        val card = Card
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(82.dp)
                                .drawBehind {
                                    if (on && level == 0) {
                                        drawRoundRect(card, cornerRadius = CornerRadius(12.dp.toPx()))
                                        drawRoundRect(
                                            brush = sweepBrush(size.width, size.height, angle),
                                            cornerRadius = CornerRadius(12.dp.toPx()),
                                            style = Stroke(4.dp.toPx())
                                        )
                                    }
                                }
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) Card else Color.Transparent)
                                .then(
                                    if (on && level == 1) Modifier.border(
                                        2.dp, Color(0xFFB9B9B9), RoundedCornerShape(12.dp)
                                    ) else Modifier
                                )
                                .clickable { onMenu(i) }
                                .padding(horizontal = 22.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (on) {
                                    Box(
                                        Modifier.width(5.dp).height(38.dp)
                                            .clip(RoundedCornerShape(3.dp)).background(Blue)
                                    )
                                    Spacer(Modifier.width(16.dp))
                                }
                                Text(
                                    title,
                                    color = if (on) Blue else Ink,
                                    fontSize = 25.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Box(Modifier.width(1.dp).fillMaxHeight().background(Line))

                // Right: the two info cards stay put; only the rows scroll.
                Column(
                    Modifier.weight(1f).fillMaxHeight().padding(horizontal = 56.dp, vertical = 4.dp)
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Card)
                            .padding(horizontal = 28.dp, vertical = 20.dp)
                    ) {
                        Text("软件种类", color = SubInk, fontSize = 21.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            settings.hostOf(game).label + " 软件",
                            color = Ink,
                            fontSize = 26.sp
                        )
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                        Text("游戏介绍", color = SubInk, fontSize = 21.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            when {
                                introBusy -> "正在联网搜刮介绍…"
                                intro != null -> intro
                                else -> localInfo(game, settings.hostOf(game).label)
                            },
                            color = Ink,
                            fontSize = 21.sp,
                            lineHeight = 30.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    LazyColumn(
                        state = rightState,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        items(rows.size) { i ->
                            val r = rows[i]
                            val focused = level == 1 && i == rowIndex
                            Column {
                                val card = Card
                                Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(84.dp)
                                        .drawBehind {
                                            if (focused) {
                                                drawRoundRect(card, cornerRadius = CornerRadius(12.dp.toPx()))
                                                drawRoundRect(
                                                    brush = sweepBrush(size.width, size.height, angle),
                                                    cornerRadius = CornerRadius(12.dp.toPx()),
                                                    style = Stroke(4.dp.toPx())
                                                )
                                            }
                                        }
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (focused) Card else Color.Transparent)
                                        .clickable { onRow(i) }
                                        .padding(horizontal = 22.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            r.label,
                                            color = if (r.off) SubInk.copy(alpha = 0.45f) else Ink,
                                            fontSize = 25.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (r.value != null) {
                                            Spacer(Modifier.width(20.dp))
                                            Text(
                                                r.value,
                                                color = if (r.off) SubInk.copy(alpha = 0.45f) else SubInk,
                                                fontSize = 20.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item { Box(Modifier.fillMaxWidth().height(1.dp).background(Line)) }
                    }
                }
            }

            // ---- footer -------------------------------------------------
            Row(
                Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "关闭",
                    color = SubInk,
                    fontSize = 20.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onClose() }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Spacer(Modifier.weight(1f))
                SheetKeyHint("B", "返回", onClick = onBack)
                Spacer(Modifier.width(30.dp))
                SheetKeyHint(
                    "A", "确定",
                    onClick = {
                        if (level == 0) {
                            onMenu(menuIndex)
                        } else if (rows.isNotEmpty()) {
                            val i = rowIndex.coerceIn(0, rows.lastIndex)
                            onRow(i)
                        }
                    },
                    enabled = if (level == 0) {
                        infoMenus(onHome).isNotEmpty()
                    } else rows.isNotEmpty(),
                )
            }
        }
    }
}

/** What to show when the web has nothing: the facts in this ROM, plainly labelled as local. */
private fun localInfo(g: GameEntry, hostLabel: String): String = buildString {
    append("《").append(g.name).append("》")
    append(" · ")
    append(hostLabel + " 软件")
    append(" · 版本 ").append(g.version ?: "1.0.0")
    g.titleId?.let { append(" · ID ").append(it) }
    append("。联网没有搜到可用的介绍，以上是本机文件信息；选中「重新搜刮介绍」可重试。")
}

@Composable
private fun SheetKeyHint(
    button: String,
    text: String,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = enabled, onClick = onClick)
                        .alpha(if (enabled) 1f else 0.38f)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                } else Modifier
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).border(2.dp, Ink, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(button, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.width(12.dp))
        Text(text, color = Ink, fontSize = 21.sp)
    }
}

/**
 * 输入弹层：标题在左上，草稿居中带底线，下半屏是手柄键盘面板。
 * 按键全在 handleKey 的键盘导航块里处理（方向键移动、A 按键、B 退格、X 退出、
 * Y 空格、OK/换行确认），触摸也可以直接点键盘上的键。
 */
@Composable
fun RenameDialog(
    draft: String,
    title: String,
    subtitle: String,
    maxLen: Int?,
    onDraft: (String) -> Unit,
    /** 输入法"完成"键触发保存；不给这个回调的话弹层只能取消，存不了东西。 */
    onSave: (() -> Unit)? = null,
    /** 密码类输入：显示成圆点（Wi-Fi 密码用）。 */
    mask: Boolean = false,
    /** 是否允许保存空内容（启动参数清空 = 删除，允许；用户/游戏名不允许）。 */
    allowEmpty: Boolean = false,
    /** 触屏可见的「取消」按钮回调；为空则不画取消按钮。 */
    onCancel: (() -> Unit)? = null,
) {
    val valid = (allowEmpty || draft.isNotBlank()) && (maxLen == null || draft.length <= maxLen)
    Box(
        Modifier.fillMaxSize().background(Color(0xD9000000)).blockTouches(),
        contentAlignment = Alignment.BottomCenter
    ) {
        // 系统输入法弹出时把内容整体顶到键盘上方，输入框不再被键盘盖住。
        Column(Modifier.fillMaxSize().imePadding()) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 48.dp)) {
                Spacer(Modifier.height(52.dp))
                Text(title, color = Color.White, fontSize = 52.sp, fontWeight = FontWeight.Medium)
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        subtitle,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 24.sp,
                        lineHeight = 32.sp,
                    )
                }
                Spacer(Modifier.weight(1f))
                // 输入行：草稿大字 + 蓝色光标 + 白色下划线，右端字数计数
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {

                    // 系统输入法模式：TextField 拿焦点弹拼音键盘，中文直接打进草稿
                    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        try {
                            fr.requestFocus()
                        } catch (e: Exception) {
                        }
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = draft,
                        onValueChange = { v ->
                            onDraft(if (maxLen != null) v.take(maxLen) else v)
                        },
                        singleLine = true,
                        visualTransformation = if (mask) {
                            androidx.compose.ui.text.input.PasswordVisualTransformation()
                        } else {
                            androidx.compose.ui.text.input.VisualTransformation.None
                        },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            imeAction = androidx.compose.ui.text.input.ImeAction.Done
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onDone = { onSave?.invoke() }
                        ),
                        textStyle = androidx.compose.ui.text.TextStyle(
                            color = Color.White,
                            fontSize = 52.sp,
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFF1E6FD9)),
                        modifier = Modifier
                            .width(830.dp)
                            .focusRequester(fr)
                    )
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.width(830.dp).height(3.dp).background(Color.White.copy(alpha = 0.9f)))
                    maxLen?.let { m ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${draft.length}/$m",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 36.sp,
                            modifier = Modifier.width(830.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.End
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                    // 触屏没有手柄确定键：把「取消 / 保存」做成可见按钮，并做空名与长度校验。
                    Row(
                        Modifier.width(830.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onCancel != null) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .clickable { onCancel() }
                                    .padding(horizontal = 34.dp, vertical = 16.dp)
                            ) {
                                Text("取消", color = Color.White, fontSize = 28.sp)
                            }
                            Spacer(Modifier.width(20.dp))
                        }
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (valid) Color(0xFF1E6FD9) else Color.White.copy(alpha = 0.22f)
                                )
                                .clickable(enabled = valid) { onSave?.invoke() }
                                .padding(horizontal = 40.dp, vertical = 16.dp)
                        ) {
                            Text(
                                "保存",
                                color = if (valid) Color.White else Color.White.copy(alpha = 0.5f),
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    if (!valid && !allowEmpty && draft.isBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "名称不能为空",
                            color = Color(0xFFFFB4A8),
                            fontSize = 22.sp,
                            modifier = Modifier.width(830.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                        )
                    }
                }
                // 原来这里是手柄键盘的位置；现在弹的是系统输入法，留白收小，
                // 让输入行贴近键盘上沿（不然草稿会被 IME 盖住）。
                Spacer(Modifier.weight(0.45f))
            }
        }
    }
}

/** Categories of the app sheet: an Android app is simpler than a ROM, two groups are enough. */
val APP_INFO_MENUS = listOf("软件信息", "数据管理", "封面")

/** The right-hand rows of the app sheet, indexed like [infoRows]. [size] is the du-read footprint. */
fun appInfoRows(menu: Int, a: AppInfo, onHome: Boolean, ctx: Context, size: String? = null): List<InfoRow> {
    // Moonlight 串流游戏：和 Steam 游戏共用六栏布局，信息来自 Moonlight 的配对主机。
    if (a.isMoonlight) {
        return when (menu) {
            0 -> listOf(
                InfoRow("open", "开始串流"),
                InfoRow("name", "游戏名称", a.label),
                InfoRow("rename", "重命名"),
                InfoRow("cover", "设置封面"),
                InfoRow("cover_clear", "恢复自动封面"),
                InfoRow("pkg", "Moonlight 应用 ID", a.moonlightAppId?.toString() ?: "-"),
                InfoRow("host", "串流主机", a.moonlightHostName?.takeIf { it.isNotBlank() } ?: (a.moonlightHostUuid ?: "-")),
            )
            1 -> listOf(
                InfoRow("open", "打开 Moonlight 应用列表", "在 Moonlight 里刷新该主机的库"),
                InfoRow("version", "应用列表来源", "Moonlight 缓存（由主机提供）"),
            )
            2 -> listOf(
                InfoRow("size", "数据管理", "由 Moonlight 管理"),
                InfoRow("path", "缓存来源", "Moonlight 应用列表缓存（只读）"),
            )
            3 -> listOf(
                InfoRow("save", "保管保存数据", "游戏存档在 PC 上，由 PC / 主机管理"),
            )
            4 -> listOf(
                InfoRow("hdr", "HDR 支持", if (a.moonlightHdr) "是" else "否"),
                InfoRow("pc_uuid", "主机 UUID", a.moonlightHostUuid ?: "-"),
                InfoRow("stream_note", "串流说明", "离开 Moonlight 或断网后会话结束，再点磁贴重新连接"),
            )
            else -> listOf(
                InfoRow("pin", if (onHome) "从主页移除" else "添加到主页", if (onHome) "当前已在主页" else "未添加"),
            )
        }
    }
    // Steam 游戏（DroidDeck）用和普通游戏一样的六栏布局，只是内容换成 DroidDeck 那边的信息。
    if (a.isSteam) {
        return when (menu) {
            0 -> listOf(
                InfoRow("open", "开始游戏"),
                InfoRow("name", "游戏名称", a.label),
                InfoRow("rename", "重命名"),
                InfoRow("cover", "设置封面"),
                InfoRow("cover_clear", "恢复自动封面"),
                InfoRow("pkg", "DroidDeck id", a.steamId ?: "-"),
            )
            1 -> listOf(
                InfoRow("open", "更新游戏", "在 DroidDeck / Steam 里更新"),
                InfoRow("version", "版本", "由 DroidDeck 管理"),
            )
            2 -> listOf(
                InfoRow("size", "数据管理", "由 DroidDeck 管理"),
                InfoRow("path", "存放位置", "/sdcard/DroidHandSteam（仅索引）"),
            )
            3 -> listOf(
                InfoRow("save", "保管保存数据", "Steam 云存档（由 Steam 客户端管理）"),
            )
            4 -> listOf(
                InfoRow("points", "点数方案", "不适用"),
            )
            else -> listOf(
                InfoRow("pin", if (onHome) "从主页移除" else "添加到主页", if (onHome) "当前已在主页" else "未添加"),
            )
        }
    }
    val pm = ctx.packageManager
    val pi = try {
        pm.getPackageInfo(a.pkg, 0)
    } catch (e: Exception) {
        null
    }
    val ver = pi?.versionName?.takeIf { it.isNotBlank() } ?: "未知"
    val installed = pi?.let {
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(it.firstInstallTime))
    } ?: "未知"
    val rootReady = RootEnhance.uiReady()
    return when (menu) {
        0 -> listOf(
            InfoRow("open", "打开软件"),
            InfoRow("name", "软件名称", a.label),
            InfoRow("version", "版本", ver),
            InfoRow("pkg", "包名", a.pkg),
            InfoRow("pin", "加入主页", if (onHome) "已添加" else "未添加"),
            InfoRow("installed", "安装时间", installed),
        )
        2 -> listOf(
            InfoRow("cover", "更换封面", "从相册选图"),
            InfoRow("cover_clear", "恢复应用图标", "清除自定义封面"),
        )
        else -> buildList {
            add(InfoRow("size", "软件大小", size ?: "计算中…"))
            if (rootReady) {
                add(InfoRow("data", "清除数据"))
                add(InfoRow("uninstall", "卸载软件", "系统弹窗确认"))
            } else {
                add(InfoRow("root_only", "清除数据 / 卸载软件", "需要 Root 增强", off = true))
            }
        }
    }
}

/**
 * The same 软件信息 plate, for an Android app added with 加入主页. Reuses the game sheet's light
 * panel, focus ring and row layout; the header shows the app icon instead of a cover.
 */
@Composable
fun AppSoftwareSheet(
    app: AppInfo,
    cover: String? = null,
    onHome: Boolean,
    sizeLabel: String?,
    menuIndex: Int,
    rowIndex: Int,
    level: Int,
    onMenu: (Int) -> Unit,
    onRow: (Int) -> Unit,
    onClose: () -> Unit,
    onBack: () -> Unit = {},
) {
    val angle = sweepAngle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rows = appInfoRows(menuIndex, app, onHome, ctx, sizeLabel)
    val rightState = rememberLazyListState()

    LaunchedEffect(menuIndex, rowIndex, level) {
        if (level == 1 && rows.isNotEmpty()) {
            rightState.animateScrollToItem(rowIndex.coerceIn(0, rows.lastIndex))
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(1640.dp)
                .height(940.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Sheet)
        ) {
            // ---- header -------------------------------------------------
            Row(
                Modifier.fillMaxWidth().height(128.dp).padding(horizontal = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(88.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFE2E2E2)),
                    contentAlignment = Alignment.Center
                ) {
                    val icon = try {
                        app.icon?.toBitmap(96, 96)?.asImageBitmap()
                    } catch (e: Exception) {
                        null
                    }
                    val coverFile = cover?.let { java.io.File(it) }
                    val artFile = app.artPath?.let { java.io.File(it) }
                    if (coverFile != null && coverFile.isFile) {
                        coil.compose.AsyncImage(
                            model = coverFile,
                            contentDescription = app.label,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.size(88.dp)
                        )
                    } else if (app.isMoonlight && artFile != null && artFile.isFile) {
                        coil.compose.AsyncImage(
                            model = artFile,
                            contentDescription = app.label,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.size(88.dp)
                        )
                    } else if (icon != null) {
                        Image(icon, contentDescription = app.label, modifier = Modifier.size(88.dp))
                    } else {
                        Text(app.label.take(1), color = SubInk, fontSize = 34.sp)
                    }
                }
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        app.label,
                        color = Ink,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    val ver = try {
                        ctx.packageManager.getPackageInfo(app.pkg, 0).versionName
                    } catch (e: Exception) {
                        null
                    }
                    Text(
                        if (app.isSteam)
                            "由 DroidDeck 提供  |  Steam · id " + (app.steamId ?: "-")
                        else if (app.isMoonlight)
                            "Moonlight 串流  |  " + (app.moonlightHostName?.takeIf { it.isNotBlank() } ?: "PC") +
                                " · AppId " + (app.moonlightAppId?.toString() ?: "-")
                        else
                            "Ver. " + (ver?.takeIf { it.isNotBlank() } ?: "1.0.0") + "  |  Android · " + app.pkg,
                        color = SubInk,
                        fontSize = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 48.dp).height(1.dp).background(Line))

            // ---- body ---------------------------------------------------
            Row(Modifier.weight(1f).padding(top = 18.dp, bottom = 10.dp)) {
                Column(
                    Modifier.width(500.dp).fillMaxHeight().padding(horizontal = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (if (app.isSteam || app.isMoonlight) infoMenus(onHome) else APP_INFO_MENUS).forEachIndexed { i, title ->
                        val on = i == menuIndex
                        val card = Card
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(82.dp)
                                .drawBehind {
                                    if (on && level == 0) {
                                        drawRoundRect(card, cornerRadius = CornerRadius(12.dp.toPx()))
                                        drawRoundRect(
                                            brush = sweepBrush(size.width, size.height, angle),
                                            cornerRadius = CornerRadius(12.dp.toPx()),
                                            style = Stroke(4.dp.toPx())
                                        )
                                    }
                                }
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) Card else Color.Transparent)
                                .then(
                                    if (on && level == 1) Modifier.border(
                                        2.dp, Color(0xFFB9B9B9), RoundedCornerShape(12.dp)
                                    ) else Modifier
                                )
                                .clickable { onMenu(i) }
                                .padding(horizontal = 22.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (on) {
                                    Box(
                                        Modifier.width(5.dp).height(38.dp)
                                            .clip(RoundedCornerShape(3.dp)).background(Blue)
                                    )
                                    Spacer(Modifier.width(16.dp))
                                }
                                Text(
                                    title,
                                    color = if (on) Blue else Ink,
                                    fontSize = 25.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Box(Modifier.width(1.dp).fillMaxHeight().background(Line))

                Column(
                    Modifier.weight(1f).fillMaxHeight().padding(horizontal = 56.dp, vertical = 4.dp)
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Card)
                            .padding(horizontal = 28.dp, vertical = 20.dp)
                    ) {
                        Text("软件种类", color = SubInk, fontSize = 21.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            when {
                                app.isSteam -> "Steam 游戏（DroidDeck）"
                                app.isMoonlight -> "Moonlight 串流游戏"
                                app.isGame -> "安卓游戏"
                                else -> "安卓软件"
                            },
                            color = Ink,
                            fontSize = 26.sp
                        )
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                        Text("软件介绍", color = SubInk, fontSize = 21.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            when {
                                app.isSteam ->
                                    "由 DroidDeck 提供的 Steam 游戏，id ${app.steamId ?: "-"}。这里改的封面、名字只存在本机；" +
                                        "游戏本体和存档仍在 DroidDeck / Steam 那边。"
                                app.isMoonlight ->
                                    "由 Moonlight 串流 PC 上的应用（主机 ${app.moonlightHostName?.takeIf { it.isNotBlank() } ?: "PC"}）。" +
                                        "游戏运行在 PC 上；离开 Moonlight 或断网后串流会话会结束，再点磁贴重新连接即可。" +
                                        "这里改的封面、名字只存在本机。"
                                else ->
                                    "安装在本机上的安卓" + if (app.isGame) "游戏" else "软件" +
                                        "。可以直接打开；「加入主页」决定它是否出现在主页游戏行里。"
                            },
                            color = Ink,
                            fontSize = 21.sp,
                            lineHeight = 30.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    LazyColumn(
                        state = rightState,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        items(rows.size) { i ->
                            val r = rows[i]
                            val focused = level == 1 && i == rowIndex
                            Column {
                                val card = Card
                                Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(84.dp)
                                        .drawBehind {
                                            if (focused) {
                                                drawRoundRect(card, cornerRadius = CornerRadius(12.dp.toPx()))
                                                drawRoundRect(
                                                    brush = sweepBrush(size.width, size.height, angle),
                                                    cornerRadius = CornerRadius(12.dp.toPx()),
                                                    style = Stroke(4.dp.toPx())
                                                )
                                            }
                                        }
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (focused) Card else Color.Transparent)
                                        .clickable { onRow(i) }
                                        .padding(horizontal = 22.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            r.label,
                                            color = if (r.off) SubInk.copy(alpha = 0.45f) else Ink,
                                            fontSize = 25.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (r.value != null) {
                                            Spacer(Modifier.width(20.dp))
                                            Text(
                                                r.value,
                                                color = if (r.off) SubInk.copy(alpha = 0.45f) else SubInk,
                                                fontSize = 20.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item { Box(Modifier.fillMaxWidth().height(1.dp).background(Line)) }
                    }
                }
            }

            // ---- footer -------------------------------------------------
            Row(
                Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "关闭",
                    color = SubInk,
                    fontSize = 20.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onClose() }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Spacer(Modifier.weight(1f))
                SheetKeyHint("B", "返回", onClick = onBack)
                Spacer(Modifier.width(30.dp))
                SheetKeyHint(
                    "A", "确定",
                    onClick = {
                        if (level == 0) {
                            onMenu(menuIndex)
                        } else if (rows.isNotEmpty()) {
                            val i = rowIndex.coerceIn(0, rows.lastIndex)
                            onRow(i)
                        }
                    },
                    enabled = if (level == 0) {
                        (if (app.isSteam || app.isMoonlight) infoMenus(onHome) else APP_INFO_MENUS).isNotEmpty()
                    } else rows.isNotEmpty(),
                )
            }
        }
    }
}
