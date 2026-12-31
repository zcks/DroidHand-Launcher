package app.droidhand.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidhand.launcher.data.Settings
import app.droidhand.launcher.data.Wallpaper
import app.droidhand.launcher.data.effectiveDark
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.io.File

/** 主题中心：左侧统一实时预览 + 右侧两行页签 + 10 个分类的控件列表。 */
@Composable
internal fun ThemeScreen(
    settings: Settings,
    themeUi: ThemeUiState,
    ctrl: ThemeController,
    modifier: Modifier = Modifier,
) {
    val c = LocalDroidHand.current
    val angle = sweepAngle()
    val section = themeUi.section.value.coerceIn(0, THEME_SECTION_COUNT - 1)
    val level = themeUi.level.value
    val showAdv = themeUi.showAdvanced.value
    val rows = remember(section, settings, showAdv) { themeControls(section, settings, showAdv) }
    val row = themeUi.row.value.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
    val listState = rememberLazyListState()

    LaunchedEffect(section, row, level, rows.size) {
        if (level == 1 && rows.isNotEmpty()) {
            val target = row.coerceIn(0, rows.lastIndex)
            val info = listState.layoutInfo
            val vis = info.visibleItemsInfo.firstOrNull { it.index == target }
            if (vis == null) {
                listState.scrollToItem(target)
            } else {
                val top = info.viewportStartOffset
                val bottom = info.viewportEndOffset
                if (vis.offset < top) listState.animateScrollBy((vis.offset - top).toFloat())
                else if (vis.offset + vis.size > bottom) listState.animateScrollBy((vis.offset + vis.size - bottom).toFloat())
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        // 页眉（与其他页面一致：127 高、左侧返回圆钮）
        Box(Modifier.fillMaxWidth().height(127.dp)) {
            Box(
                Modifier.padding(start = 70.dp, top = 52.dp).size(78.dp).clip(CircleShape)
                    .background(c.surface)
                    .clickable { if (themeUi.level.value == 1) themeUi.level.value = 0 else themeUi.level.value = 0 },
                contentAlignment = Alignment.Center,
            ) { Text("‹", color = c.text, fontSize = 44.sp, fontWeight = FontWeight.Light) }
            Column(Modifier.padding(start = 190.dp, top = 44.dp)) {
                Text("主题", color = c.text, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "壁纸、蒙版、颜色、Dock、音量、锁屏、材质、图标与方案都由你决定",
                    color = c.sub, fontSize = 21.sp,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))

        Row(
            Modifier.weight(1f).fillMaxWidth().padding(start = 70.dp, end = 70.dp, top = 18.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(30.dp),
        ) {
            // 左侧预览 + 摘要
            Column(Modifier.width(800.dp).fillMaxHeight()) {
                ThemePreviewCard(
                    settings = settings,
                    previewTheme = themeUi.previewTheme.value,
                    section = section,
                    lockStage = themeUi.lockStage.value,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                )
                Spacer(Modifier.height(12.dp))
                // 预览主题切换（只影响画稿/预览，不改实际设置）
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("预览效果", color = c.sub, fontSize = 18.sp)
                    val opts = listOf("跟随实际", "浅色", "深色", "纯黑")
                    val curPrev = when (themeUi.previewTheme.value) { 0 -> 1; 1 -> 2; 2 -> 3; else -> 0 }
                    opts.forEachIndexed { i, label ->
                        val on = i == curPrev
                        Box(
                            Modifier.height(34.dp).clip(RoundedCornerShape(999.dp))
                                .background(if (on) c.selectFill else c.surface)
                                .border(1.dp, if (on) c.name else c.divider, RoundedCornerShape(999.dp))
                                .clickable {
                                    themeUi.previewTheme.value = when (i) { 1 -> 0; 2 -> 1; 3 -> 2; else -> -1 }
                                }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(label, color = if (on) c.name else c.sub, fontSize = 16.sp) }
                    }
                    if (section == 5) {
                        Spacer(Modifier.width(8.dp))
                        val stageOpts = listOf("锁屏", "启动遮罩")
                        val curStage = themeUi.lockStage.value.coerceIn(0, 1)
                        stageOpts.forEachIndexed { i, label ->
                            val on = i == curStage
                            Box(
                                Modifier.height(34.dp).clip(RoundedCornerShape(999.dp))
                                    .background(if (on) c.selectFill else c.surface)
                                    .border(1.dp, if (on) c.name else c.divider, RoundedCornerShape(999.dp))
                                    .clickable { themeUi.lockStage.value = i }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(label, color = if (on) c.name else c.sub, fontSize = 16.sp) }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                // 摘要卡片
                val dark = settings.effectiveDark(isSystemInDarkTheme())
                val wall = Wallpaper.forTheme(settings, dark)
                val sum = listOf(
                    "主题模式" to ThemeModeLabel(settings),
                    "壁纸" to Wallpaper.label(wall.kind, wall.id),
                    "蒙版" to if (dark) "${if (settings.wallpaperMaskDarkUniform) "均匀" else "渐变"} ${settings.wallpaperMaskDark}%" else "柔化 ${settings.wallpaperMaskLight}%",
                    "Dock" to listOf("液态玻璃", "实色", "透明")[settings.dockStyle.coerceIn(0, 2)] +
                        when (settings.dockIconScheme) { 1 -> " · 经典彩色"; 2 -> " · 逐键配色"; else -> "" },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    sum.forEach { (k, v) ->
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.surface)
                                .border(1.dp, c.divider, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            Text(k, color = c.sub, fontSize = 13.sp)
                            Spacer(Modifier.height(3.dp))
                            Text(v, color = c.name, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                // 最近方案快捷条
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("最近方案", color = c.sub, fontSize = 16.sp)
                    THEME_PRESETS.take(3).forEach { p ->
                        Box(
                            Modifier.height(32.dp).clip(RoundedCornerShape(999.dp)).background(c.surface)
                                .border(1.dp, if (settings.activePresetId == p.id) c.name else c.divider, RoundedCornerShape(999.dp))
                                .clickable { StoreApplyPreset(ctrl, p.id) }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(p.name, color = if (settings.activePresetId == p.id) c.name else c.text, fontSize = 14.sp) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "左侧按当前设置实时渲染；预览切换只影响预览查看，不改实际主题。跟随系统时按设备夜间模式实时生效。",
                    color = c.sub, fontSize = 13.sp, lineHeight = 19.sp,
                )
            }

            // 右侧：两行页签 + 控件列表
            Column(Modifier.weight(1f).fillMaxHeight()) {
                THEME_TAB_ROWS.forEachIndexed { rIdx, rowTitles ->
                    Row(Modifier.fillMaxWidth().height(42.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowTitles.forEachIndexed { col, title ->
                            val idx = rIdx * 5 + col
                            val active = idx == section
                            val focus = level == 0 && active
                            val shape = RoundedCornerShape(999.dp)
                            Box(
                                Modifier.weight(1f).fillMaxHeight().clip(shape)
                                    .background(if (active) c.selectFill else c.surface)
                                    .border(1.dp, if (active) c.name else c.divider, shape)
                                    .then(if (focus) Modifier.dhSweepBorder(true, angle, radius = 999.dp, stroke = 3.dp) else Modifier)
                                    .clickable { ctrl.selectSection(idx) },
                                contentAlignment = Alignment.Center,
                            ) { Text(title, color = if (active) c.name else c.sub, fontSize = 17.sp, fontWeight = if (active) FontWeight.Medium else FontWeight.Normal) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Spacer(Modifier.height(4.dp))
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    itemsIndexed(rows, key = { _, r -> r.id }) { i, item ->
                        val focused = level == 1 && i == row
                        ThemeCtrlRow(
                            ctrl = item,
                            focused = focused,
                            angle = angle,
                            onClickRow = {
                                themeUi.row.value = i
                                themeUi.level.value = 1
                                if (item.kind == ThemeCtrlKind.SWITCH) ctrl.toggleCtrlPublic(item)
                                else if (item.kind == ThemeCtrlKind.COLOR || item.kind == ThemeCtrlKind.ACTION) ctrl.activateCtrl(item)
                                else ctrl.adjustCtrl(item, 1)
                            },
                            onSetSeg = { idx -> themeUi.row.value = i; ctrl.setSeg(item, idx) },
                            onToggle = { themeUi.row.value = i; ctrl.toggleCtrlPublic(item) },
                        )
                    }
                }
            }
        }
        HintBar(
            hints = listOf(
                HintAction("LB", "上一分类"),
                HintAction("RB", "下一分类"),
                HintAction("▲▼", "选择"),
                HintAction("◀▶", "调整"),
                HintAction("A", "确定"),
                HintAction("B", "返回"),
            ),
            trailing = "DroidHand · 主题中心",
        )
    }
}

private fun ThemeModeLabel(s: Settings): String = when (s.themeMode) {
    1 -> "深色"
    2 -> "跟随系统"
    else -> "浅色"
}

private fun StoreApplyPreset(ctrl: ThemeController, id: String) {
    // 通过公开控制器方法应用预设
    ctrl.applyPresetById(id)
}

@Composable
private fun ThemeCtrlRow(
    ctrl: ThemeCtrl,
    focused: Boolean,
    angle: Float,
    onClickRow: () -> Unit,
    onSetSeg: (Int) -> Unit,
    onToggle: () -> Unit,
) {
    val c = LocalDroidHand.current
    val shape = RoundedCornerShape(16.dp)
    val bg = if (focused) c.selectFill else c.surface
    Row(
        Modifier.fillMaxWidth().heightIn54().clip(shape).background(bg)
            .border(1.dp, if (focused) c.name else c.divider, shape)
            .then(if (focused) Modifier.dhSweepBorder(true, angle, radius = 16.dp, stroke = 3.dp) else Modifier)
            .clickable { onClickRow() }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(ctrl.label, color = if (focused) c.name else c.text, fontSize = 20.sp, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!ctrl.sub.isNullOrBlank()) {
                Text(ctrl.sub, color = c.sub, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(12.dp))
        when (ctrl.kind) {
            ThemeCtrlKind.SWITCH -> Box(Modifier.clickable { onToggle() }) {
                DhSwitch(on = ctrl.checked, width = 58.dp, height = 32.dp)
            }
            ThemeCtrlKind.SEG -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                ctrl.options.forEachIndexed { idx, opt ->
                    val on = idx == ctrl.optionIndex
                    val chipShape = RoundedCornerShape(999.dp)
                    Box(
                        Modifier.height(32.dp).clip(chipShape)
                            .background(if (on) c.selectFill else c.chipBg)
                            .border(1.dp, if (on) c.name else Color.Transparent, chipShape)
                            .clickable { onSetSeg(idx) }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(opt, color = if (on) c.name else c.sub, fontSize = 15.sp, maxLines = 1) }
                }
            }
            ThemeCtrlKind.SLIDER -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val frac = sliderFraction(ctrl.value)
                Box(Modifier.width(140.dp).height(8.dp).clip(RoundedCornerShape(999.dp)).background(c.chipBg)) {
                    Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(999.dp)).background(c.name))
                }
                Text("◀ ${ctrl.value} ▶", color = c.sub, fontSize = 16.sp, maxLines = 1)
            }
            ThemeCtrlKind.COLOR, ThemeCtrlKind.ACTION -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ctrl.kind == ThemeCtrlKind.COLOR) {
                    val col = colorBoxFor(ctrl)
                    Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(col).border(1.dp, c.divider, RoundedCornerShape(6.dp)))
                }
                Text(ctrl.value, color = if (focused) c.name else c.sub, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("›", color = c.sub, fontSize = 22.sp)
            }
        }
    }
}

private fun Modifier.heightIn54(): Modifier = this.then(Modifier.height(54.dp))

private fun sliderFraction(value: String): Float {
    val num = Regex("-?\\d+(\\.\\d+)?").find(value)?.value?.toFloatOrNull() ?: return 0.5f
    return when {
        value.endsWith("%") -> (num / 100f).coerceIn(0f, 1f)
        num > 100f -> 1f
        else -> (num / 100f).coerceIn(0f, 1f)
    }
}

private fun colorBoxFor(ctrl: ThemeCtrl): Color {
    // 从显示值里解析 #RRGGBB；否则用占位色
    val m = Regex("#([0-9A-Fa-f]{6})").find(ctrl.value)
    return if (m != null) {
        Color(("FF" + m.groupValues[1]).toLong(16).toInt())
    } else Color.Transparent
}

// ===== 实时预览 =====

@Composable
private fun ThemePreviewCard(
    settings: Settings,
    previewTheme: Int,
    section: Int,
    lockStage: Int,
    modifier: Modifier = Modifier,
) {
    val c = LocalDroidHand.current
    val systemDark = isSystemInDarkTheme()
    val actualDark = settings.effectiveDark(systemDark)
    val dark = when (previewTheme) { 0 -> false; 1 -> true; 2 -> true; else -> actualDark }
    val pure = when (previewTheme) { 0 -> false; 1 -> false; 2 -> true; else -> actualDark && settings.pureBlack }
    val pc = droidHandColors(dark, pure, settings.toThemeSpec())
    val wall = Wallpaper.forTheme(settings, dark)
    val shape = RoundedCornerShape(22.dp)

    Box(modifier.clip(shape).background(pc.bg).border(1.dp, pc.divider, shape)) {
        // 壁纸 + 蒙版
        val showWall = wall.kind != Wallpaper.KIND_NONE && (!pure || settings.pureBlackWallpaper)
        if (showWall) {
            val mod = Modifier.matchParentSize()
                .then(if (settings.wallpaperBlur > 0) Modifier.blur(settings.wallpaperBlur.dp) else Modifier)
            val align = BiasAlignment(
                (settings.wallpaperCropX.coerceIn(0, 100) / 50f) - 1f,
                (settings.wallpaperCropY.coerceIn(0, 100) / 50f) - 1f,
            )
            when (wall.kind) {
                Wallpaper.KIND_BUILTIN -> Wallpaper.builtin(wall.id)?.let { b ->
                    Image(
                        painter = painterResource(b.res),
                        contentDescription = null,
                        contentScale = if (settings.wallpaperFit == 1) ContentScale.Fit else ContentScale.Crop,
                        alignment = align,
                        modifier = mod,
                    )
                }
                Wallpaper.KIND_CUSTOM -> wall.path?.let { path ->
                    val f = File(path)
                    if (f.isFile) {
                        AsyncImage(
                            model = f,
                            contentDescription = null,
                            contentScale = if (settings.wallpaperFit == 1) ContentScale.Fit else ContentScale.Crop,
                            alignment = align,
                            modifier = mod,
                        )
                    }
                }
            }
            // 亮度补偿
            if (settings.wallpaperBright < 100) {
                Box(Modifier.matchParentSize().background(pc.shade.copy(alpha = ((100 - settings.wallpaperBright) / 100f) * 0.55f)))
            } else if (settings.wallpaperBright > 100) {
                Box(Modifier.matchParentSize().background(pc.mediaOn.copy(alpha = ((settings.wallpaperBright - 100) / 20f).coerceIn(0f, 1f) * 0.18f)))
            }
            // 蒙版
            if (dark) {
                val base = settings.wallpaperMaskDark.coerceIn(0, 100) / 100f
                val mcol = if (settings.wallpaperMaskDarkColor == 0) pc.shade else Color(settings.wallpaperMaskDarkColor)
                if (settings.wallpaperMaskDarkUniform) {
                    Box(Modifier.matchParentSize().background(mcol.copy(alpha = base)))
                } else {
                    val g = settings.wallpaperMaskGradient.coerceIn(0, 100) / 100f
                    val topA = (base * (1f + 0.55f * g)).coerceIn(0f, 0.95f)
                    val midA = (base * (1f - 0.35f * g)).coerceIn(0f, 0.8f)
                    val botA = (base * (1f + 0.25f * g)).coerceIn(0f, 0.95f)
                    Box(
                        Modifier.matchParentSize().background(
                            Brush.verticalGradient(
                                0f to mcol.copy(alpha = topA),
                                0.28f to mcol.copy(alpha = midA),
                                0.68f to mcol.copy(alpha = midA),
                                1f to mcol.copy(alpha = botA),
                            )
                        )
                    )
                }
            } else {
                val mcol = if (settings.wallpaperMaskLightColor == 0 || settings.wallpaperMaskLightColor == -1) pc.mediaOn else Color(settings.wallpaperMaskLightColor)
                Box(Modifier.matchParentSize().background(mcol.copy(alpha = settings.wallpaperMaskLight.coerceIn(0, 100) / 100f)))
            }
        }

        when {
            section == 5 && lockStage == 0 -> ThemeLockPreview(settings, pc, wall, dark, Modifier.matchParentSize())
            section == 5 -> ThemeLaunchPreview(settings, pc, wall, Modifier.matchParentSize())
            section == 6 -> ThemeMaterialPreview(settings, pc, Modifier.matchParentSize())
            else -> ThemeHomePreview(settings, pc, wall, dark, Modifier.matchParentSize())
        }
    }
}

@Composable
private fun ThemeHomePreview(settings: Settings, pc: DroidHandColors, wall: Wallpaper.Choice, dark: Boolean, modifier: Modifier) {
    Box(modifier) {
        // 头像
        Box(Modifier.padding(start = 26.dp, top = 24.dp).size(40.dp).clip(CircleShape).background(pc.surface))
        // 状态栏
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 26.dp, end = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val time = when (settings.statusTimeFormat) {
                1 -> "12:30 PM"; 2 -> "12:30:45"; else -> "12:30"
            }
            if (settings.statusClock) Text(time, color = pc.text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            if (settings.statusBt) Text("ᛒ", color = pc.text, fontSize = 16.sp)
            if (settings.statusWifi) Text("≋", color = pc.text, fontSize = 16.sp)
            if (settings.statusBattery) {
                Box(Modifier.width(22.dp).height(11.dp).clip(RoundedCornerShape(3.dp)).border(1.5.dp, pc.text, RoundedCornerShape(3.dp)))
            }
            if (settings.statusPct) Text("80%", color = pc.text, fontSize = 15.sp)
        }
        // 标题行
        Row(Modifier.padding(start = 66.dp, top = 112.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(16.dp).clip(RoundedCornerShape(5.dp)).background(pc.name))
            Text("The Legend of Zelda", color = pc.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        // 磁贴
        val ringW = settings.tileRingWidth.coerceIn(2, 12).dp
        val tileRadius = settings.tileRadius.coerceIn(8, 32).dp
        val sweep = sweepAngle()
        Row(Modifier.padding(start = 66.dp, top = 140.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val names = listOf("Monster Hunter Rise", "The Legend of Zelda", "Mario Wonder")
            names.forEachIndexed { i, name ->
                val sel = i == 1
                val baseCol = tileColorFor(name)
                val shape = RoundedCornerShape(tileRadius)
                Box(
                    Modifier.size(168.dp).clip(shape)
                        .background(Brush.linearGradient(listOf(baseCol, baseCol.copy(alpha = 0.65f), pc.surface.copy(alpha = 0.55f))))
                        .then(
                            when {
                                !sel -> Modifier
                                settings.tileRingStyle == 0 -> Modifier.dhSweepBorder(true, sweep, radius = tileRadius, stroke = ringW)
                                settings.tileRingStyle == 1 -> Modifier.border(ringW, pc.name, shape)
                                settings.tileRingStyle == 2 -> Modifier.border(2.dp, pc.name, shape)
                                else -> Modifier
                            }
                        ),
                ) {
                    Text(
                        name.uppercase(), color = pc.mediaOn, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.BottomStart).padding(10.dp), lineHeight = 13.sp,
                    )
                    if (sel && settings.runningBadgeStyle != 0) {
                        val bShape = when (settings.runningBadgeStyle) { 1 -> RoundedCornerShape(6.dp); else -> RoundedCornerShape(999.dp) }
                        Text(
                            "正在游玩", color = pc.bg, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(bShape).background(pc.text).padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    } else if (sel) {
                        Text("正在游玩", color = pc.mediaOn, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopStart).padding(8.dp))
                    }
                }
            }
        }
        // Dock
        val dockScale = settings.dockScale.coerceIn(80, 120) / 100f
        val dockBg = when {
            settings.dockStyle == 2 -> Color.Transparent
            settings.dockBgColor != 0 -> Color(settings.dockBgColor).copy(alpha = settings.dockAlpha / 100f)
            else -> pc.pill.copy(alpha = (settings.dockAlpha / 100f) * if (settings.dockStyle == 0) 0.72f else 1f)
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp)
                .graphicsLayer { scaleX = dockScale; scaleY = dockScale }
                .clip(RoundedCornerShape(999.dp))
                .background(dockBg)
                .border(1.5.dp, if (settings.dockStyle == 2) Color.Transparent else pc.divider, RoundedCornerShape(999.dp))
                .padding(horizontal = 22.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(17.dp),
        ) {
            HOME_BAR.forEachIndexed { i, item ->
                val tint = when {
                    settings.dockIconScheme == 1 -> Color(DOCK_CLASSIC_COLORS[i % DOCK_CLASSIC_COLORS.size])
                    settings.dockIconScheme == 2 -> Color(dockIconColor(settings, i))
                    item.danger -> pc.danger
                    i == 5 -> pc.name
                    else -> pc.icon
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph(item.glyph, tint, 27.dp)
                    if (settings.dockLabels) {
                        Text(item.label, color = pc.sub, fontSize = 8.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        // HintBar preview（状态提示页签显示）
        if (settings.hintShow && settings.hintIconOnly) {
            // 仅图标时保持简洁
        }
    }
}

@Composable
private fun ThemeLockPreview(settings: Settings, pc: DroidHandColors, wall: Wallpaper.Choice, dark: Boolean, modifier: Modifier) {
    Box(modifier) {
        // 背景
        when (settings.lockBgMode) {
            0 -> {
                when (wall.kind) {
                    Wallpaper.KIND_BUILTIN -> Wallpaper.builtin(wall.id)?.let { b ->
                        Image(painterResource(b.res), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                    }
                    Wallpaper.KIND_CUSTOM -> wall.path?.let { p ->
                        val f = File(p)
                        if (f.isFile) AsyncImage(model = f, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                    }
                    else -> Box(Modifier.matchParentSize().background(pc.bg))
                }
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(pc.shade.copy(alpha = .28f), pc.shade.copy(alpha = .15f), pc.shade.copy(alpha = .55f)))))
            }
            1 -> Box(Modifier.matchParentSize().background(pc.shade))
            2 -> Box(Modifier.matchParentSize().background(pc.bg))
            else -> {
                val f = settings.lockBgPath?.let { File(it) }
                if (f != null && f.isFile) {
                    AsyncImage(model = f, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(pc.shade.copy(alpha = .25f), pc.shade.copy(alpha = .5f)))))
                } else Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(tileColorFor("lock1"), tileColorFor("lock2")))))
            }
        }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            if (settings.lockClock) {
                Text("12:30", color = pc.mediaOn, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
            }
            if (settings.lockDate) {
                Text("12月31日 星期三", color = pc.mediaOn.copy(alpha = .85f), fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
            }
            when (settings.lockIcon) {
                0 -> Canvas(Modifier.size(58.dp)) {
                    val col = pc.mediaOn
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = size.minDimension * 0.15f
                    drawCircle(col, r, Offset(cx, cy), style = Stroke(size.minDimension * 0.055f))
                    for (k in 0 until 8) {
                        val a = Math.toRadians((k * 45).toDouble())
                        val r1 = size.minDimension * 0.27f
                        val r2 = size.minDimension * 0.42f
                        drawLine(
                            col,
                            Offset(cx + (Math.cos(a) * r1).toFloat(), cy + (Math.sin(a) * r1).toFloat()),
                            Offset(cx + (Math.cos(a) * r2).toFloat(), cy + (Math.sin(a) * r2).toFloat()),
                            strokeWidth = size.minDimension * 0.055f, cap = StrokeCap.Round,
                        )
                    }
                }
                1 -> Canvas(Modifier.size(58.dp)) {
                    val col = pc.mediaOn
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = size.minDimension * 0.32f
                    drawCircle(col, r, Offset(cx, cy))
                    drawCircle(pc.bg, r * 0.86f, Offset(cx + r * 0.42f, cy - r * 0.25f))
                }
                2 -> Glyph(Glyph.CONTROLLER, pc.mediaOn, 54.dp)
                else -> Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text("按同一按键或点击空白处 ${settings.unlockTaps.coerceIn(2, 5)} 次解锁", color = pc.mediaOn, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(10.dp))
            val dotCol = if (settings.lockDotColor != 0) Color(settings.lockDotColor) else pc.name
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) { i ->
                    Box(
                        Modifier.size(11.dp).clip(CircleShape)
                            .background(if (i == 0) dotCol else Color.Transparent)
                            .border(1.5.dp, if (i == 0) dotCol else pc.mediaOn.copy(alpha = .6f), CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeLaunchPreview(settings: Settings, pc: DroidHandColors, wall: Wallpaper.Choice, modifier: Modifier) {
    Box(modifier) {
        when (settings.launchBgMode) {
            0 -> {
                when (wall.kind) {
                    Wallpaper.KIND_BUILTIN -> Wallpaper.builtin(wall.id)?.let { b ->
                        Image(painterResource(b.res), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().blur(settings.launchBlur.dp))
                    }
                    Wallpaper.KIND_CUSTOM -> wall.path?.let { p ->
                        val f = File(p)
                        if (f.isFile) AsyncImage(model = f, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().blur(settings.launchBlur.dp))
                    }
                    else -> Box(Modifier.matchParentSize().background(pc.bg))
                }
                Box(Modifier.matchParentSize().background(pc.shade.copy(alpha = 0.55f)))
            }
            1 -> Box(Modifier.matchParentSize().background(pc.surface.copy(alpha = 0.78f)))
            2 -> Box(Modifier.matchParentSize().background(pc.bg))
            else -> Box(Modifier.matchParentSize().background(pc.shade))
        }
        Row(
            Modifier.align(Alignment.Center).padding(horizontal = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            val coverShape = RoundedCornerShape(settings.launchRadius.coerceIn(0, 40).dp)
            Box(
                Modifier.size(124.dp).clip(coverShape)
                    .background(Brush.linearGradient(listOf(tileColorFor("Monster Hunter Rise"), tileColorFor("Zelda"), pc.surface.copy(alpha = .4f)))),
            ) {
                Text("MONSTER HUNTER RISE", color = pc.mediaOn, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
            }
            Column(Modifier.weight(1f)) {
                if (settings.launchName) Text("Monster Hunter Rise", color = pc.mediaOn, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                if (settings.launchHost) {
                    Spacer(Modifier.height(5.dp))
                    Text("Peanuts Native", color = pc.mediaOn.copy(alpha = .8f), fontSize = 16.sp)
                }
                if (settings.launchRing) {
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth(0.78f).height(7.dp).clip(RoundedCornerShape(999.dp)).background(pc.mediaOn.copy(alpha = .22f))) {
                        Box(Modifier.fillMaxWidth(0.58f).height(7.dp).clip(RoundedCornerShape(999.dp)).background(pc.name))
                    }
                }
                if (settings.launchCancel) {
                    Spacer(Modifier.height(8.dp))
                    Text("按 B 取消启动", color = pc.mediaOn.copy(alpha = .72f), fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun ThemeMaterialPreview(settings: Settings, pc: DroidHandColors, modifier: Modifier) {
    Box(modifier.background(pc.shade.copy(alpha = 0.35f))) {
        // 弹窗卡片示例
        val dlgShape = RoundedCornerShape(settings.uiRadius.coerceIn(8, 32).dp)
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 26.dp, bottom = 56.dp).width(420.dp)
                .clip(dlgShape)
                .background(pc.surface.copy(alpha = settings.cardOpacity / 100f))
                .border(1.dp, pc.divider, dlgShape)
                .padding(16.dp),
        ) {
            Text("结束并继续？", color = pc.text, fontSize = 21.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text("同一时间只能运行一个游戏，未保存的进度将丢失。", color = pc.sub, fontSize = 14.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(999.dp)).background(pc.name), contentAlignment = Alignment.Center) {
                    Text("结束并继续", color = pc.onAccent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                Box(Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(999.dp)).background(pc.chipBg), contentAlignment = Alignment.Center) {
                    Text("返回原游戏", color = pc.text, fontSize = 14.sp)
                }
            }
        }
        // 胶囊提示示例
        val capShape = RoundedCornerShape(999.dp)
        Row(
            Modifier.align(if (settings.capsulePos == 0) Alignment.TopCenter else Alignment.BottomCenter)
                .padding(top = if (settings.capsulePos == 0) 18.dp else 0.dp, bottom = if (settings.capsulePos == 1) 18.dp else 0.dp)
                .clip(capShape)
                .background(pc.surface.copy(alpha = settings.capsuleAlpha / 100f))
                .border(1.dp, pc.divider, capShape)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (settings.capsuleIcon) {
                Box(Modifier.size(16.dp).clip(CircleShape).background(pc.name))
            }
            Text("已应用主题：示例", color = pc.text, fontSize = 14.sp)
        }
        // 快速设置面板示例
        val qsW = when (settings.quickWidth) { 1 -> 260.dp; 2 -> 380.dp; else -> 190.dp }
        Column(
            Modifier.align(if (settings.quickSide == 0) Alignment.TopEnd else Alignment.TopStart)
                .padding(16.dp).width(qsW)
                .clip(RoundedCornerShape(18.dp))
                .background(pc.surface.copy(alpha = settings.quickGlass / 100f))
                .border(1.dp, pc.divider, RoundedCornerShape(18.dp))
                .padding(14.dp),
        ) {
            Text("快速设置", color = pc.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            listOf("亮度", "音量", "性能 HUD").forEach { label ->
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, color = pc.sub, fontSize = 11.sp, modifier = Modifier.width(46.dp))
                    Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(999.dp)).background(pc.chipBg)) {
                        Box(Modifier.fillMaxWidth(0.6f).height(6.dp).clip(RoundedCornerShape(999.dp)).background(pc.name))
                    }
                }
            }
            if (settings.quickIcons) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    repeat(4) { Box(Modifier.size(20.dp).clip(CircleShape).background(pc.chipBg).border(1.dp, pc.divider, CircleShape)) }
                }
            }
        }
    }
}

/** 自定义颜色选择弹层：RGB 三通道滑条 + 预设色 + 恢复默认 / 应用。 */
@Composable
internal fun ColorPickerOverlay(
    field: String,
    argb: Int,
    sel: Int,
    onUpdate: (Int) -> Unit,
    onApply: (Int) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDroidHand.current
    val angle = sweepAngle()
    val label = themeColorFallback(field)
    val rgb = listOf((argb ushr 16) and 0xFF, (argb ushr 8) and 0xFF, argb and 0xFF)
    DialogShell(
        width = DWidth.dialog,
        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 28.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("自定义颜色", color = c.text, fontSize = 32.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(14.dp))
            Text("${fieldLabel(field)} · $label", color = c.sub, fontSize = 18.sp)
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(
                Modifier.size(width = 180.dp, height = 110.dp).clip(RoundedCornerShape(16.dp))
                    .background(Color(argb))
                    .border(1.dp, c.divider, RoundedCornerShape(16.dp))
            )
            Column {
                Text(hexColor(argb), color = c.text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("R ${rgb[0]} · G ${rgb[1]} · B ${rgb[2]}", color = c.sub, fontSize = 18.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF59B4FF.toInt(), 0xFF1E6FD9.toInt(),
                        0xFF7C5CE6.toInt(), 0xFF12A6A0.toInt(), 0xFF2FB964.toInt(), 0xFFE98A2B.toInt(),
                    ).forEach { sw ->
                        Box(
                            Modifier.size(26.dp).clip(CircleShape).background(Color(sw))
                                .border(1.dp, c.divider, CircleShape)
                                .clickable { onUpdate(sw) }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        val chNames = listOf("R", "G", "B")
        for (ch in 0 until 3) {
            val focused = sel == ch
            val shape = RoundedCornerShape(14.dp)
            Row(
                Modifier.fillMaxWidth().height(56.dp).clip(shape)
                    .background(if (focused) c.selectFill else c.bg)
                    .border(1.dp, if (focused) c.name else c.divider, shape)
                    .then(if (focused) Modifier.dhSweepBorder(true, angle, radius = 14.dp, stroke = 3.dp) else Modifier)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(chNames[ch], color = if (focused) c.name else c.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(22.dp))
                Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(999.dp)).background(c.chipBg)) {
                    Box(Modifier.fillMaxWidth(rgb[ch] / 255f).height(10.dp).clip(RoundedCornerShape(999.dp)).background(c.name))
                }
                Text("${rgb[ch]}", color = c.text, fontSize = 20.sp, modifier = Modifier.width(54.dp))
            }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val resetFocused = sel == 3
            val applyFocused = sel == 4
            Box(
                Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(999.dp))
                    .background(if (resetFocused) c.selectFill else c.chipBg)
                    .border(1.dp, if (resetFocused) c.name else c.divider, RoundedCornerShape(999.dp))
                    .clickable { onReset() },
                contentAlignment = Alignment.Center,
            ) { Text("恢复默认", color = if (resetFocused) c.name else c.text, fontSize = 20.sp) }
            Box(
                Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(999.dp))
                    .background(if (applyFocused) c.selectFill else c.name)
                    .border(1.dp, c.name, RoundedCornerShape(999.dp))
                    .clickable { onApply(argb) },
                contentAlignment = Alignment.Center,
            ) { Text("应用", color = if (applyFocused) c.name else c.onAccent, fontSize = 20.sp, fontWeight = FontWeight.Medium) }
        }
        Spacer(Modifier.height(12.dp))
        HintRow(
            hints = listOf(
                HintAction("▲▼", "选择"),
                HintAction("◀▶", "调整"),
                HintAction("A", "确定", onClick = { if (sel == 3) onReset() else onApply(argb) }),
                HintAction("B", "取消", onClick = onClose),
            ),
            modifier = Modifier.fillMaxWidth(),
            gap = 24.dp,
        )
    }
}

private fun fieldLabel(field: String): String = when (field) {
    "accentColor" -> "主题色"
    "accentColorEnd" -> "渐变终点色"
    "wallpaperMaskLightColor" -> "浅色蒙版颜色"
    "wallpaperMaskDarkColor" -> "深色蒙版颜色"
    "lightBgColor" -> "浅色 · 背景"
    "lightSurfaceColor" -> "浅色 · 卡片"
    "lightTextColor" -> "浅色 · 文字"
    "darkBgColor" -> "深色 · 背景"
    "darkSurfaceColor" -> "深色 · 卡片"
    "darkTextColor" -> "深色 · 文字"
    "pureBgColor" -> "纯黑 · 背景"
    "pureSurfaceColor" -> "纯黑 · 卡片"
    "pureTextColor" -> "纯黑 · 文字"
    "dockBgColor" -> "Dock 背景色"
    "volHudBgColor" -> "音量 HUD 背景色"
    "volHudAccentColor" -> "音量 HUD 强调色"
    "lockDotColor" -> "解锁圆点颜色"
    else -> if (field.startsWith("dockIcon_")) "Dock 图标色" else field
}
