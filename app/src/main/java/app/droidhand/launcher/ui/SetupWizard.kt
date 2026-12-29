package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 首次启动的 3 步向导：欢迎 / 联网与隐私 / 准备就绪。
 * 纯展示：不持有业务状态、不接按键、不抢焦点；步骤、选中项、开关值和确认动作全由 App.kt 传入并分发。
 *
 * sel / onPick / onToggle 按步约定：
 * - step 0：[sel]=0 下一步 / 1 跳过；onPick(0) / onPick(1)
 * - step 1：[sel]=0 联网获取封面 / 1 联网获取游戏简介 / 2 上一步 / 3 下一步；
 *           onPick(2) / onPick(3)；点开关行走 onToggle(true = 联网获取封面, false = 联网获取游戏简介)
 * - step 2：[sel]=0 开始使用 / 1 查看使用说明；onPick(0) / onPick(1)
 */
@Composable
fun SetupWizardOverlay(
    step: Int,
    sel: Int,
    netCover: Boolean,
    netIntro: Boolean,
    onPick: (Int) -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val c = LocalDroidHand.current
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC000000))
            .blockTouches(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(1060.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(c.bg)
                .border(1.dp, c.divider, RoundedCornerShape(24.dp))
                .padding(horizontal = 44.dp, vertical = 36.dp),
        ) {
            WizardHeader(step)
            Spacer(Modifier.height(18.dp))
            when (step) {
                0 -> WelcomeStep(sel, onPick)
                1 -> NetworkStep(sel, netCover, netIntro, onPick, onToggle)
                else -> ReadyStep(sel, onPick)
            }
        }
    }
}

@Composable
private fun WizardHeader(step: Int) {
    val c = LocalDroidHand.current
    val title = when (step) {
        0 -> "欢迎使用 DroidHand"
        1 -> "联网与隐私"
        else -> "准备就绪"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            repeat(3) { i ->
                val on = i == step
                Box(
                    Modifier
                        .padding(horizontal = 3.dp)
                        .width(if (on) 22.dp else 8.dp)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(if (on) c.name else c.divider),
                )
            }
            Spacer(Modifier.width(14.dp))
            Text("${(step + 1).coerceIn(1, 3)} / 3", color = c.sub, fontSize = 20.sp)
        }
    }
}

@Composable
private fun WelcomeStep(sel: Int, onPick: (Int) -> Unit) {
    val c = LocalDroidHand.current
    val lines = listOf(
        "把装在宿主 App 里的游戏，集中成一张磁贴桌面，按 A 直接启动。",
        "启动器本身不运行游戏，也不改动游戏文件；游戏由你装好的宿主（Peanuts Native、Banana Native、DroidDeck、Eden 等）或 Moonlight 串流实际运行。",
        "游戏文件统一放在共享目录 DroidHand（可自建子目录）；封面、简介、游玩时长都记在本机，可随时卸载。",
    )
    Column(Modifier.fillMaxWidth()) {
        lines.forEachIndexed { i, line ->
            if (i > 0) Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .padding(top = 12.dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(c.name),
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    line,
                    color = c.sub,
                    fontSize = 24.sp,
                    lineHeight = 35.sp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        WizardActions {
            WizardButton("下一步", focused = sel == 0, primary = true) { onPick(0) }
            Spacer(Modifier.width(16.dp))
            WizardButton("跳过", focused = sel == 1) { onPick(1) }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "跳过后保留当前选择（默认均为开启），之后可在 设置 → 联网与更新 修改。",
            color = c.sub,
            fontSize = 18.sp,
            lineHeight = 26.sp,
        )
        Spacer(Modifier.height(12.dp))
        WizardHints(
            listOf(
                HintAction("◀▶", "选择"),
                HintAction("A", "确定"),
                HintAction("B", "跳过"),
            )
        )
    }
}

@Composable
private fun NetworkStep(
    sel: Int,
    netCover: Boolean,
    netIntro: Boolean,
    onPick: (Int) -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val c = LocalDroidHand.current
    Column(Modifier.fillMaxWidth()) {
        Text(
            "下面两项联网默认开启，只发送游戏名称 / 标题 ID，用于匹配封面和简介；不会上传游戏文件或个人信息。关闭后对应功能不再联网，已缓存的封面和简介照常显示。",
            color = c.sub,
            fontSize = 21.sp,
            lineHeight = 31.sp,
        )
        Spacer(Modifier.height(16.dp))
        ToggleRow(
            label = "联网获取封面",
            hint = "按标题 ID 从封面源匹配、Steam 封面 CDN；清理缓存后重新联网下载",
            on = netCover,
            focused = sel == 0,
            onClick = { onToggle(true) },
        )
        Spacer(Modifier.height(10.dp))
        ToggleRow(
            label = "联网获取游戏简介",
            hint = "游戏名查到简介后缓存在本机；可在游戏信息里手动重新获取",
            on = netIntro,
            focused = sel == 1,
            onClick = { onToggle(false) },
        )
        Spacer(Modifier.height(20.dp))
        WizardActions {
            WizardButton("上一步", focused = sel == 2) { onPick(2) }
            Spacer(Modifier.width(16.dp))
            WizardButton("下一步", focused = sel == 3, primary = true) { onPick(3) }
        }
        Spacer(Modifier.height(14.dp))
        WizardHints(
            listOf(
                HintAction("▲▼", "选择"),
                HintAction("◀▶", "开关/切换"),
                HintAction("A", "确定"),
                HintAction("B", "上一步"),
            )
        )
    }
}

@Composable
private fun ReadyStep(sel: Int, onPick: (Int) -> Unit) {
    val c = LocalDroidHand.current
    val items = listOf(
        "先安装并打开一次宿主（如 Peanuts Native、Banana Native、DroidDeck、Eden；串流用 Moonlight）——启动器只负责把游戏交给它启动。",
        "把游戏放进共享目录 DroidHand（如 DroidHand/Peanuts，也可自建子目录），启动器会自动识别。",
        "回到主页，用十字键选游戏、按 A 开始；在资料库按 + 打开软件信息可换封面、移动到其他分类。",
        "完整说明随时可看：设置 → 关于与帮助 → 使用说明书。",
    )
    Column(Modifier.fillMaxWidth()) {
        items.forEachIndexed { i, line ->
            if (i > 0) Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .padding(top = 1.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(c.surface)
                        .border(1.dp, c.name, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${i + 1}", color = c.name, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.width(16.dp))
                Text(
                    line,
                    color = c.sub,
                    fontSize = 24.sp,
                    lineHeight = 34.sp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        WizardActions {
            WizardButton("开始使用", focused = sel == 0, primary = true) { onPick(0) }
            Spacer(Modifier.width(16.dp))
            WizardButton("查看使用说明", focused = sel == 1, primary = true) { onPick(1) }
        }
        Spacer(Modifier.height(14.dp))
        WizardHints(
            listOf(
                HintAction("◀▶", "选择"),
                HintAction("A", "确定"),
                HintAction("B", "上一步"),
            )
        )
    }
}

/** 一行开关：[on] 为当前值，[focused] 时整行描边高亮；整行可点，点按即切换。 */
@Composable
private fun ToggleRow(
    label: String,
    hint: String,
    on: Boolean,
    focused: Boolean,
    onClick: () -> Unit,
) {
    val c = LocalDroidHand.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .border(if (focused) 2.dp else 1.dp, if (focused) c.name else c.divider, shape)
            .clickable { onClick() }
            .padding(horizontal = 24.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                color = c.text,
                fontSize = 24.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (on) "开" else "关",
                color = if (on) c.name else c.sub,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.width(12.dp))
            WizardSwitch(on)
        }
        Spacer(Modifier.height(4.dp))
        Text(hint, color = c.sub, fontSize = 17.sp, lineHeight = 24.sp)
    }
}

/** 胶囊开关：开 = c.name 填充 + 圆点在右；关 = c.divider 填充 + 圆点在左。 */
@Composable
private fun WizardSwitch(on: Boolean) {
    val c = LocalDroidHand.current
    Box(
        Modifier
            .width(58.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (on) c.name else c.divider),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(horizontal = 4.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/** 按钮行：始终靠右，按钮之间留 16dp。 */
@Composable
private fun WizardActions(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

/** 底部按键提示行：右下角对齐。 */
@Composable
private fun WizardHints(hints: List<HintAction>) {
    HintRow(hints = hints, modifier = Modifier.fillMaxWidth(), gap = 26.dp)
}

/**
 * 向导按钮：高 62、圆角 31、最小宽 220，文字 25sp Medium。
 * 聚焦时反色填充（深色主题白底深字 / 浅色主题近黑底白字）；未聚焦时透明底 + 2dp 描边
 * （主按钮描边 c.name，次按钮描边 c.divider）。
 */
@Composable
private fun WizardButton(
    text: String,
    focused: Boolean,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LocalDroidHand.current
    val shape = RoundedCornerShape(31.dp)
    val bg = when {
        focused -> if (c.dark) Color.White else Color(0xFF101010)
        else -> Color.Transparent
    }
    val fg = when {
        focused -> if (c.dark) Color(0xFF101010) else Color.White
        else -> c.text
    }
    val edge = when {
        focused -> Color.Transparent
        primary -> c.name
        else -> c.divider
    }
    Box(
        Modifier
            .height(62.dp)
            .widthIn(min = 220.dp)
            .clip(shape)
            .background(bg)
            .border(2.dp, edge, shape)
            .clickable { onClick() }
            .padding(horizontal = 34.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 25.sp, fontWeight = FontWeight.Medium)
    }
}
