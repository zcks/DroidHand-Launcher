package app.droidhand.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.io.File

/**
 * HOME → ⓧ "关闭软件"。结束正在运行的软件前先确认；右
 * 关闭 button starts focused and wears the same travelling sweep as a selected cover.
 */
@Composable
fun CloseSoftwareDialog(
    title: String?,
    cover: String?,
    index: Int,
    onPick: (Int) -> Unit,
) {
    val angle = sweepAngle()
    val c = LocalDroidHand.current
    DialogShell(
        width = DWidth.dialog,
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 36.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val file = cover?.let { File(it) }
            Box(
                Modifier.size(236.dp).clip(RoundedCornerShape(14.dp)).background(c.placeholder),
                contentAlignment = Alignment.Center
            ) {
                if (file != null && file.isFile) {
                    AsyncImage(
                        model = file,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(236.dp)
                    )
                } else {
                    Text(title?.take(1) ?: "●", color = c.sub, fontSize = 76.sp)
                }
            }
            Spacer(Modifier.width(48.dp))
            Column(Modifier.weight(1f)) {
                Text("将关闭正在游玩的软件。", color = c.text, fontSize = 30.sp, fontWeight = FontWeight.Normal)
                Spacer(Modifier.height(16.dp))
                Text("未保存的内容将会丢失。", color = c.sub, fontSize = 25.sp)
            }
        }
        Spacer(Modifier.height(28.dp))
        DhDivider()
        Spacer(Modifier.height(24.dp))
        DialogButtons(
            labels = listOf("取消", "关闭"),
            selected = index,
            angle = angle,
            primaryIndex = 1,
            onPick = onPick,
        )
    }
}
