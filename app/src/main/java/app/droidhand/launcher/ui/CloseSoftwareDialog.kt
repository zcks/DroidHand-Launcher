package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.droidhand.launcher.data.GameEntry
import java.io.File

/**
 * HOME → ⓧ "关闭软件". The console asks before it reaps the running software; the right-hand
 * 关闭 button starts focused and wears the same travelling sweep as a selected cover.
 */
@Composable
fun CloseSoftwareDialog(
    game: GameEntry?,
    cover: String?,
    index: Int,
    onPick: (Int) -> Unit,
) {
    val angle = sweepAngle()
    val c = LocalNs2.current
    val shell = c.surface
    val ink = c.text
    val sub = c.sub
    val line = c.divider
    val blue = c.name

    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).blockTouches(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(1080.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(shell)
        ) {
            Row(
                Modifier.fillMaxWidth().height(350.dp).padding(horizontal = 56.dp, vertical = 44.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val file = cover?.let { File(it) }
                Box(
                    Modifier.size(236.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFE0E0E0)),
                    contentAlignment = Alignment.Center
                ) {
                    if (file != null && file.isFile) {
                        AsyncImage(
                            model = file,
                            contentDescription = game?.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(236.dp)
                        )
                    } else {
                        Text(game?.name?.take(1) ?: "●", color = Color(0xFF8A8A8A), fontSize = 76.sp)
                    }
                }
                Spacer(Modifier.width(48.dp))
                Column {
                    Text("将关闭正在游玩的软件。", color = ink, fontSize = 30.sp, fontWeight = FontWeight.Normal)
                    Spacer(Modifier.height(16.dp))
                    Text("未保存的内容将会丢失。", color = sub, fontSize = 25.sp)
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(line))

            Row(Modifier.fillMaxWidth().height(112.dp)) {
                ConfirmButton("取消", index == 0, angle, blue) { onPick(0) }
                Box(Modifier.width(1.dp).height(112.dp).background(line))
                ConfirmButton("关闭", index == 1, angle, blue) { onPick(1) }
            }
        }

        // No extra key hints here: the home screen's own hint bar is already behind the dim,
        // exactly as on the console, and a second strip would overlap it.
    }
}

@Composable
private fun RowScope.ConfirmButton(
    label: String,
    focused: Boolean,
    angle: Float,
    blue: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .weight(1f)
            .height(112.dp)
            .drawBehind {
                if (focused) {
                    drawRoundRect(
                        brush = sweepBrush(size.width, size.height, angle),
                        cornerRadius = CornerRadius(10.dp.toPx()),
                        style = Stroke(5.dp.toPx())
                    )
                }
            }
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = blue, fontSize = 28.sp)
    }
}
