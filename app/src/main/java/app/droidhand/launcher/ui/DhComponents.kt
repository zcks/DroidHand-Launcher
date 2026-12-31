package app.droidhand.launcher.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ───────────────────────────────────────────────────────────────────────────
// DroidHand 统一公共组件（v0.2 设计语言）
//   表面角色：页面实底（bg）/ 玻璃悬浮面板（快速设置）/ 居中弹层（DialogShell，surface）
//             胶囊层（CapsuleNotify / VolumeHud / PerfHud / LaunchCover）
//   焦点：蓝→紫渐变扫光（DFocus.sweep），统一由 sweepBrush / dhSweepBorder 渲染
//   组件：DialogShell / DialogButtons / DhButton / DhSwitch / DhRow / DhProgress /
//         DhTag / DhEmptyState / HintBar / HintRow / KeyHint
// 尺寸与布局沿用 1920×1080 设计空间（1dp = 1px）；本轮只统一视觉语言，不改页面坐标。
// ───────────────────────────────────────────────────────────────────────────

/** 焦点扫光描边（画在内容上层）：圆角矩形。 */
fun Modifier.dhSweepBorder(
    focused: Boolean,
    angle: Float,
    radius: Dp = DRadius.m,
    stroke: Dp = 4.dp,
    inset: Dp = 0.dp,
): Modifier = if (!focused) this else drawWithContent {
    drawContent()
    val i = inset.toPx()
    val w = size.width - i * 2f
    val h = size.height - i * 2f
    if (w > 0f && h > 0f) {
        drawRoundRect(
            brush = sweepBrush(w, h, angle),
            topLeft = Offset(i, i),
            size = Size(w, h),
            cornerRadius = CornerRadius(radius.toPx()),
            style = Stroke(stroke.toPx()),
        )
    }
}

/** 焦点扫光描边：圆形（头像 / 圆钮）。 */
fun Modifier.dhSweepCircle(
    focused: Boolean,
    angle: Float,
    stroke: Dp = 4.dp,
    inset: Dp = 3.dp,
): Modifier = if (!focused) this else drawWithContent {
    drawContent()
    val r = size.minDimension / 2f - inset.toPx()
    if (r > 0f) {
        drawCircle(
            brush = sweepBrush(size.width, size.height, angle),
            radius = r,
            style = Stroke(stroke.toPx()),
        )
    }
}

/** 统一弹层外壳：全屏 scrim + 居中实色卡片（22 圆角 / 1dp divider 描边）。 */
@Composable
fun DialogShell(
    width: Dp = DWidth.dialog,
    modifier: Modifier = Modifier,
    outerPadding: Dp = 0.dp,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onScroll: ((Int) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalDroidHand.current
    val shape = RoundedCornerShape(LocalUiRadius.current.dp)
    val scrollNow = rememberUpdatedState(onScroll)
    val scrollMod = if (onScroll != null) Modifier.pointerInput(Unit) {
        var acc = 0f
        detectVerticalDragGestures(onDragStart = { acc = 0f }) { change, dragAmount ->
            change.consume()
            acc += dragAmount
            val step = 72.dp.toPx()
            while (acc < -step) {
                acc += step
                scrollNow.value?.invoke(1)
            }
            while (acc > step) {
                acc -= step
                scrollNow.value?.invoke(-1)
            }
        }
    } else Modifier
    Box(
        Modifier.fillMaxSize().background(c.scrim).blockTouches().padding(outerPadding),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier
                .width(width)
                .clip(shape)
                .background(c.surface.copy(alpha = 0.72f + 0.28f * (LocalCardOpacity.current.coerceIn(55, 100) / 100f)))
                .border(1.dp, c.divider, shape)
                .then(scrollMod)
                .padding(contentPadding),
            content = content,
        )
    }
}

/** 弹层 / 页面标题行：标题 32sp + 可选右侧说明；分隔线统一走 [DhDivider]。 */
@Composable
fun DialogTitle(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    titleSize: TextUnit = DType.title,
) {
    val c = LocalDroidHand.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = c.text, fontSize = titleSize, fontWeight = FontWeight.Medium)
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            Text(trailing, color = c.sub, fontSize = DType.caption, maxLines = 1)
        }
    }
}

@Composable
fun DhDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(LocalDroidHand.current.divider))
}

enum class DhButtonKind { Primary, Secondary, Danger }

/** 统一按钮：主按钮（主题蓝 + onAccent）/ 次按钮（divider 底 + text）/ 危险（danger 底 + 白字）。 */
@Composable
fun DhButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: DhButtonKind = DhButtonKind.Primary,
    focused: Boolean = false,
    angle: Float = 0f,
    enabled: Boolean = true,
    fontSize: TextUnit = 26.sp,
    horizontalPadding: Dp = 36.dp,
    verticalPadding: Dp = 14.dp,
) {
    val c = LocalDroidHand.current
    val shape = RoundedCornerShape(DRadius.m)
    val bg = when (kind) {
        DhButtonKind.Primary -> if (enabled) c.name else c.divider
        DhButtonKind.Secondary -> c.divider
        DhButtonKind.Danger -> if (enabled) c.danger else c.danger.copy(alpha = 0.45f)
    }
    val fg = when (kind) {
        DhButtonKind.Primary -> if (enabled) c.onAccent else c.sub
        DhButtonKind.Secondary -> if (enabled) c.text else c.sub
        DhButtonKind.Danger -> c.mediaOn
    }
    Box(
        modifier
            .clip(shape)
            .background(bg)
            .then(
                if (focused && enabled) {
                    Modifier.dhSweepBorder(true, angle, DRadius.m, stroke = 3.dp, inset = 1.dp)
                } else Modifier
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = fg, fontSize = fontSize, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** 统一弹层底部按钮行：右对齐，主/次/危险由 [primaryIndex] / [dangerIndex] 指定。 */
@Composable
fun DialogButtons(
    labels: List<String>,
    selected: Int,
    angle: Float,
    modifier: Modifier = Modifier,
    primaryIndex: Int = labels.lastIndex,
    dangerIndex: Int = -1,
    enabled: (Int) -> Boolean = { true },
    onPick: (Int) -> Unit,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { i, label ->
            if (i > 0) Spacer(Modifier.width(16.dp))
            DhButton(
                label = label,
                onClick = { onPick(i) },
                kind = when (i) {
                    dangerIndex -> DhButtonKind.Danger
                    primaryIndex -> DhButtonKind.Primary
                    else -> DhButtonKind.Secondary
                },
                focused = i == selected,
                angle = angle,
                enabled = enabled(i),
            )
        }
    }
}

/** 统一开关：设置页 74×41（33dp 圆钮）为基准，可缩放用于向导等紧凑位置。 */
@Composable
fun DhSwitch(
    on: Boolean,
    modifier: Modifier = Modifier,
    width: Dp = 74.dp,
    height: Dp = 41.dp,
    onColor: Color? = null,
    offColor: Color? = null,
    knobColor: Color? = null,
) {
    val c = LocalDroidHand.current
    val progress by animateFloatAsState(
        targetValue = if (on) 1f else 0f,
        animationSpec = tween(DMotion.fastMs),
        label = "dhSwitch",
    )
    val knob = height * 0.804f
    val pad = (height - knob) / 2f
    Box(
        modifier
            .size(width, height)
            .drawBehind {
                val p = progress
                drawRoundRect(
                    color = lerp(offColor ?: c.controlOff, onColor ?: c.name, p),
                    cornerRadius = CornerRadius(size.height / 2f),
                )
                val r = knob.toPx() / 2f
                val x = pad.toPx() + r + (size.width - knob.toPx() - pad.toPx() * 2f) * p
                drawCircle(c.shade.copy(alpha = 0.18f), r, Offset(x, size.height / 2f + 1.5.dp.toPx()))
                drawCircle(knobColor ?: c.mediaOn, r, Offset(x, size.height / 2f))
            }
    )
}

/** 统一行：标题（可带副标题）+ 可选右侧值 / 尾随控件；选中时实色卡片 + 蓝紫扫光描边。 */
@Composable
fun DhRow(
    label: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    selected: Boolean = false,
    angle: Float = 0f,
    enabled: Boolean = true,
    height: Dp? = 84.dp,
    labelSize: TextUnit = 26.sp,
    valueSize: TextUnit = 22.sp,
    valueFill: Boolean = false,
    selectedBg: Color? = null,
    rowBg: Color? = null,
    labelColor: Color? = null,
    valueColor: Color? = null,
    horizontalPadding: Dp = 22.dp,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = LocalDroidHand.current
    val shape = RoundedCornerShape(DRadius.m)
    Row(
        modifier
            .fillMaxWidth()
            .then(if (height != null) Modifier.height(height) else Modifier)
            .clip(shape)
            .background(if (selected) selectedBg ?: c.surface else rowBg ?: Color.Transparent)
            .then(if (selected) Modifier.dhSweepBorder(true, angle, DRadius.m, 4.dp, 2.dp) else Modifier)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        if (subtitle != null) {
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    color = labelColor ?: if (enabled) c.text else c.sub.copy(alpha = 0.55f),
                    fontSize = labelSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    color = c.sub,
                    fontSize = DType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Text(
                label,
                color = labelColor ?: if (enabled) c.text else c.sub.copy(alpha = 0.55f),
                fontSize = labelSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (value != null) {
            Spacer(Modifier.width(16.dp))
            Text(
                value,
                color = valueColor ?: if (enabled) c.sub else c.sub.copy(alpha = 0.55f),
                fontSize = valueSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (valueFill) TextAlign.End else TextAlign.Start,
                modifier = if (valueFill) Modifier.weight(1f) else Modifier,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/** 统一进度条：8dp 圆角轨道（divider）+ 主题蓝填充。 */
@Composable
fun DhProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
    color: Color? = null,
    trackColor: Color? = null,
) {
    val c = LocalDroidHand.current
    val p = progress.coerceIn(0f, 1f)
    val shape = RoundedCornerShape(height / 2)
    Box(modifier.height(height).clip(shape).background(trackColor ?: c.divider)) {
        if (p > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(p)
                    .height(height)
                    .clip(shape)
                    .background(color ?: c.name)
            )
        }
    }
}

/** 统一标签 / 状态胶囊：默认用前景色 14% 透明度作底。 */
@Composable
fun DhTag(
    text: String,
    fg: Color,
    modifier: Modifier = Modifier,
    bg: Color? = null,
    fontSize: TextUnit = DType.caption,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(DRadius.pill))
            .background(bg ?: fg.copy(alpha = 0.14f))
            .padding(horizontal = 14.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = fontSize, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** 统一空状态：可选线稿图标 + 标题 + 说明。 */
@Composable
fun DhEmptyState(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    glyph: Glyph? = null,
    glyphSize: Dp = 64.dp,
    titleSize: TextUnit = DType.bodySm,
    messageSize: TextUnit = DType.caption,
) {
    val c = LocalDroidHand.current
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (glyph != null) {
            Glyph(glyph, c.sub, glyphSize)
            Spacer(Modifier.height(18.dp))
        }
        Text(title, color = c.text, fontSize = titleSize, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        if (message != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                message,
                color = c.sub,
                fontSize = messageSize,
                lineHeight = (messageSize.value * 1.5f).sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 统一芯片 / 胶囊按钮：筛选、操作、图例通用；选中态主题蓝 + onAccent，未选中 pill 底 + text。 */
@Composable
fun DhChip(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    fontSize: TextUnit = 20.sp,
    horizontalPadding: Dp = 14.dp,
    verticalPadding: Dp = 8.dp,
    corner: Dp = DRadius.m,
    selectedBg: Color? = null,
    unselectedBg: Color? = null,
    selectedFg: Color? = null,
    unselectedFg: Color? = null,
) {
    val c = LocalDroidHand.current
    val bg = if (selected) selectedBg ?: c.name else unselectedBg ?: c.pill
    val fg = if (selected) selectedFg ?: c.onAccent else unselectedFg ?: c.text
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (enabled) fg else c.sub,
            fontSize = fontSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** 统一文本输入框：大字号输入 + 主题下划线 + 光标；系统输入法「完成」触发 onDone。 */
@Composable
fun DhTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    mask: Boolean = false,
    valid: Boolean = true,
    fontSize: TextUnit = 52.sp,
    autoFocus: Boolean = true,
    imeAction: ImeAction = ImeAction.Done,
    onDone: () -> Unit = {},
) {
    val c = LocalDroidHand.current
    val fr = remember { FocusRequester() }
    if (autoFocus) {
        LaunchedEffect(Unit) {
            runCatching { fr.requestFocus() }
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            visualTransformation = if (mask) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            textStyle = TextStyle(
                color = c.text,
                fontSize = fontSize,
                fontFamily = LocalTextStyle.current.fontFamily,
            ),
            cursorBrush = SolidColor(c.name),
            modifier = Modifier.fillMaxWidth().focusRequester(fr),
        )
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(3.dp).background(if (valid) c.divider else c.danger))
    }
}
