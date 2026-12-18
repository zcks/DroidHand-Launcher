package app.droidhand.launcher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/**
 * 首启开机动画占位：直接结束，首启直接进入向导。
 */
@Composable
fun BootIntroOverlay(onFinished: () -> Unit) {
    LaunchedEffect(Unit) { onFinished() }
}
